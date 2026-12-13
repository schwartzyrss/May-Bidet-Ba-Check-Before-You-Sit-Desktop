# May Bidet Ba? — Database Schema Documentation

This project uses an **offline-first dual-database architecture**:

1. **Local SQLite (`./data/maybidetba.db`)** — Powers the JavaFX desktop application with instant offline reads/writes, WAL concurrency, deterministic `cloud_id` UUID tracking, and automatic versioned migrations (`src/main/resources/db/migrations/`).
2. **Supabase PostgreSQL (Cloud Sync, Auth & Ingestion)** — Stores verified community restroom records, raw Facebook provenance posts, reviews, flags, favorites, audit logs, and unified Member profiles with Supabase Auth + Row Level Security (RLS) (`supabase/migrations/`).

---

## 1. Local SQLite Schema (`./data/maybidetba.db`)

Migrations applied automatically on startup by `DatabaseManager`:
- `src/main/resources/db/migrations/V1__init.sql`
- `src/main/resources/db/migrations/V2__indexes.sql`
- `src/main/resources/db/migrations/V3__favorites.sql`
- `src/main/resources/db/migrations/V4__source_posts.sql`
- `src/main/resources/db/migrations/V5__cloud_uuids_and_auth.sql`

### Entity-Relationship Diagram (SQLite)

```mermaid
erDiagram
    users ||--o{ restrooms : "created_by"
    users ||--o{ reviews : "user_id"
    users ||--o{ status_reports : "reported_by / resolved_by"
    users ||--o{ user_favorites : "user_id"
    users ||--o{ audit_logs : "actor_id"

    venues ||--o{ restrooms : "venue_id"
    restrooms ||--o{ reviews : "restroom_id"
    restrooms ||--o{ status_reports : "restroom_id"
    restrooms ||--o{ user_favorites : "restroom_id"
    restrooms ||--o{ source_posts : "restroom_id"

    users {
        INTEGER id PK
        TEXT username UK
        TEXT password_hash
        TEXT display_name
        TEXT role
        TEXT cloud_auth_id UK
        TEXT email UK
        TEXT created_at
    }

    venues {
        INTEGER id PK
        TEXT name
        TEXT category
        TEXT city_municipality
        TEXT province_region
        TEXT address_notes
        REAL latitude
        REAL longitude
        TEXT cloud_id UK
    }

    restrooms {
        INTEGER id PK
        INTEGER venue_id FK
        TEXT building_wing
        TEXT floor_level
        TEXT landmark_hint
        TEXT gender_access
        TEXT bidet_status
        TEXT bidet_type
        REAL access_fee_php
        INTEGER has_tissue
        INTEGER has_soap
        INTEGER has_working_lock
        INTEGER has_aircon
        INTEGER is_pwd_accessible
        TEXT photo_path
        TEXT verification_status
        TEXT last_verified_at
        INTEGER created_by FK
        TEXT cloud_id UK
        TEXT created_at
        TEXT updated_at
    }

    reviews {
        INTEGER id PK
        INTEGER restroom_id FK
        INTEGER user_id FK
        INTEGER water_pressure_rating
        INTEGER cleanliness_rating
        INTEGER poopability_rating
        TEXT crowd_level
        TEXT field_notes
        TEXT visited_date
        TEXT created_at
    }

    status_reports {
        INTEGER id PK
        INTEGER restroom_id FK
        INTEGER reported_by FK
        TEXT issue_type
        TEXT details
        TEXT status
        INTEGER resolved_by FK
        TEXT created_at
    }

    user_favorites {
        INTEGER user_id PK,FK
        INTEGER restroom_id PK,FK
        TEXT created_at
    }

    source_posts {
        INTEGER id PK
        TEXT post_hash UK
        INTEGER restroom_id FK
        TEXT source_url
        TEXT post_date
        TEXT raw_text
        TEXT extraction_confidence
        INTEGER needs_manual_review
        TEXT ingested_at
    }

    audit_logs {
        INTEGER id PK
        INTEGER actor_id FK
        TEXT action
        TEXT target_table
        INTEGER target_id
        TEXT summary
        TEXT created_at
    }

    sync_state {
        TEXT key PK
        TEXT value
        TEXT updated_at
    }
```

### SQLite Table Definitions

#### `schema_migrations`
Tracks applied SQLite migration scripts.
| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `version` | `TEXT` | `PRIMARY KEY` | Migration ID (`V1__init`, `V2__indexes`, `V3__favorites`, `V4__source_posts`, `V5__cloud_uuids_and_auth`) |
| `applied_at` | `TEXT` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | ISO-8601 application timestamp |

#### `users`
Local user accounts (PBKDF2-HMAC-SHA256 salted password hashes) plus cached links to unified Supabase Auth accounts (`V5__cloud_uuids_and_auth.sql`).
- **Partial Unique Indexes:** `idx_users_cloud_auth_id (cloud_auth_id) WHERE cloud_auth_id IS NOT NULL`, `idx_users_email (email) WHERE email IS NOT NULL`

| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Unique user ID |
| `username` | `TEXT` | `NOT NULL UNIQUE` | Login handle |
| `password_hash` | `TEXT` | `NOT NULL` | `base64(salt):base64(hash)` |
| `display_name` | `TEXT` | `NOT NULL` | Display name shown in UI & reviews |
| `role` | `TEXT` | `CHECK (IN 'VIEWER','CONTRIBUTOR','MODERATOR','ADMIN')` | Access tier (`VIEWER` = Guest, `CONTRIBUTOR` = Member) |
| `cloud_auth_id` | `TEXT` | Nullable, partial `UNIQUE` (`V5`) | Linked Supabase `auth.users.id` UUID |
| `email` | `TEXT` | Nullable, partial `UNIQUE` (`V5`) | Linked Supabase Auth email address |
| `created_at` | `TEXT` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Creation timestamp |

#### `venues`
Parent establishments (malls, expressway stops, cafes, campuses, terminals).
- **Unique Constraint:** `UNIQUE(name, city_municipality)`
- **Indexes:** `idx_venues_city (city_municipality, province_region)`, `idx_venues_cloud_id (cloud_id) WHERE cloud_id IS NOT NULL`

| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Unique venue ID |
| `name` | `TEXT` | `NOT NULL` | Establishment name (e.g., `SM Megamall`) |
| `category` | `TEXT` | `NOT NULL` | `MALL`, `CAFE`, `EXPRESSWAY`, `CAMPUS`, `HOTEL`, `TERMINAL`, `PUBLIC`, `OTHER` |
| `city_municipality` | `TEXT` | `NOT NULL` | City or municipality |
| `province_region` | `TEXT` | `NOT NULL` | Province or region (e.g., `Metro Manila`, `Batangas`) |
| `address_notes` | `TEXT` | Nullable | Optional street/highway reference |
| `latitude` / `longitude` | `REAL` | Nullable | Optional verified Philippine GPS coordinates |
| `cloud_id` | `TEXT` | Nullable, partial `UNIQUE` (`V5`) | Deterministic Supabase `public.venues.id` UUID for fast batched sync |

#### `restrooms`
Individual comfort rooms inside a venue.
- **Indexes:** `idx_restrooms_venue (venue_id)`, `idx_restrooms_status (verification_status, bidet_status)`, `idx_restrooms_cloud_id (cloud_id) WHERE cloud_id IS NOT NULL`

| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Unique restroom ID |
| `venue_id` | `INTEGER` | `NOT NULL REFERENCES venues(id) ON DELETE CASCADE` | Parent venue |
| `building_wing` | `TEXT` | Nullable | Building or wing (e.g., `Bldg. B`) |
| `floor_level` | `TEXT` | `NOT NULL` | Floor (`GF`, `2F`, `B1`, etc.) |
| `landmark_hint` | `TEXT` | `NOT NULL` | Nearby landmark (`Near Food Court`) |
| `gender_access` | `TEXT` | `CHECK (IN 'MALE','FEMALE','BOTH_SEPARATE','ALL_GENDER','PWD_ONLY')` | Access type |
| `bidet_status` | `TEXT` | `CHECK (IN 'WORKING','WEAK_PRESSURE','BROKEN','NONE','PAY_LOUNGE_ONLY')` | Current bidet availability |
| `bidet_type` | `TEXT` | `CHECK (IN 'STAINLESS_SPRAY','PLASTIC_SPRAY','JAPANESE_WASHLET','INTEGRATED','NONE')` | Hardware type |
| `access_fee_php` | `REAL` | `NOT NULL DEFAULT 0.0` | Entry fee in PHP (`0.0` = Free) |
| `has_tissue` | `INTEGER` | `NOT NULL DEFAULT 0` | `1` = Yes, `0` = No |
| `has_soap` | `INTEGER` | `NOT NULL DEFAULT 0` | `1` = Yes, `0` = No |
| `has_working_lock` | `INTEGER` | `NOT NULL DEFAULT 1` | `1` = Yes, `0` = No |
| `has_aircon` | `INTEGER` | `NOT NULL DEFAULT 0` | `1` = Yes, `0` = No |
| `is_pwd_accessible` | `INTEGER` | `NOT NULL DEFAULT 0` | `1` = Yes, `0` = No |
| `photo_path` | `TEXT` | Nullable | Relative path to locally attached photo |
| `verification_status` | `TEXT` | `CHECK (IN 'PENDING','VERIFIED','NEEDS_RECHECK','ARCHIVED')` | Freshness/verification state |
| `last_verified_at` | `TEXT` | Nullable | Refreshed on approval or `"Still Working ✓"` check-in (180-day sweep threshold) |
| `created_by` | `INTEGER` | `REFERENCES users(id)` | Submitting user |
| `cloud_id` | `TEXT` | Nullable, partial `UNIQUE` (`V5`) | Deterministic Supabase `public.restrooms.id` UUID for fast batched sync |
| `created_at` / `updated_at` | `TEXT` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Audit timestamps |

#### `reviews`
Community field reviews used to calculate weighted scores (`40% Poopability + 30% Cleanliness + 30% Water Pressure`).
- **Index:** `idx_reviews_restroom (restroom_id, created_at DESC)`

| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Unique review ID |
| `restroom_id` | `INTEGER` | `NOT NULL REFERENCES restrooms(id) ON DELETE CASCADE` | Target restroom |
| `user_id` | `INTEGER` | `REFERENCES users(id)` | Reviewer account |
| `water_pressure_rating` | `INTEGER` | `CHECK (BETWEEN 0 AND 5)` | `0` if no bidet |
| `cleanliness_rating` | `INTEGER` | `NOT NULL CHECK (BETWEEN 1 AND 5)` | Cleanliness score |
| `poopability_rating` | `INTEGER` | `NOT NULL CHECK (BETWEEN 1 AND 5)` | Overall comfort score |
| `crowd_level` | `TEXT` | `CHECK (IN 'QUIET','MODERATE','BUSY')` | Queue/crowd level |
| `field_notes` | `TEXT` | `NOT NULL` | Practical notes |
| `visited_date` | `TEXT` | `NOT NULL` | `YYYY-MM-DD` visit date |
| `created_at` | `TEXT` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Submission timestamp |

#### `status_reports`
Live issue flags (`2+` open `BIDET_BROKEN`/`NO_WATER` flags within 14 days auto-escalate the restroom to `NEEDS_RECHECK`).
- **Index:** `idx_reports_restroom_status (restroom_id, status, created_at)`

| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Unique flag ID |
| `restroom_id` | `INTEGER` | `NOT NULL REFERENCES restrooms(id) ON DELETE CASCADE` | Target restroom |
| `reported_by` | `INTEGER` | `REFERENCES users(id)` | Reporter |
| `issue_type` | `TEXT` | `CHECK (IN 'BIDET_BROKEN','NO_WATER','FEE_CHANGED','CLOSED_RENOVATION','FIXED_WORKING')` | Issue category |
| `details` | `TEXT` | Nullable | Optional description |
| `status` | `TEXT` | `CHECK (IN 'OPEN','RESOLVED','DISMISSED') DEFAULT 'OPEN'` | Resolution state |
| `resolved_by` | `INTEGER` | `REFERENCES users(id)` | Resolver |
| `created_at` | `TEXT` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Flag timestamp |

#### `user_favorites`
Per-user bookmarked restrooms (`V3__favorites.sql`).
- **Primary Key:** `(user_id, restroom_id)`
- **Index:** `idx_user_favorites_user (user_id)`

| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `user_id` | `INTEGER` | `NOT NULL REFERENCES users(id) ON DELETE CASCADE` | Account ID |
| `restroom_id` | `INTEGER` | `NOT NULL REFERENCES restrooms(id) ON DELETE CASCADE` | Bookmarked restroom |
| `created_at` | `TEXT` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Bookmark timestamp |

#### `source_posts`
Verified source provenance posts synced from Supabase `public.source_posts` (`V4__source_posts.sql`).
- **Unique Constraint:** `post_hash UNIQUE`
- **Indexes:** `idx_source_posts_restroom (restroom_id)`, `idx_source_posts_review (needs_manual_review)`

| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Unique local provenance ID |
| `post_hash` | `TEXT` | `NOT NULL UNIQUE` | SHA-256 of normalized source URL + raw text |
| `restroom_id` | `INTEGER` | `REFERENCES restrooms(id) ON DELETE SET NULL` | Linked restroom |
| `source_url` | `TEXT` | Nullable | Source URL or local dump reference |
| `post_date` | `TEXT` | Nullable | Original ISO-8601 post date |
| `raw_text` | `TEXT` | `NOT NULL` | Unmodified source post text |
| `extraction_confidence` | `TEXT` | `CHECK (IN 'HIGH','MEDIUM','LOW') DEFAULT 'MEDIUM'` | Parser confidence |
| `needs_manual_review` | `INTEGER` | `NOT NULL DEFAULT 0` | `1` = flagged for review |
| `ingested_at` | `TEXT` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Sync/ingestion timestamp |

#### `audit_logs`
System and member activity trail.
- **Index:** `idx_audit_created (created_at DESC)`

| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Unique log ID |
| `actor_id` | `INTEGER` | `REFERENCES users(id)` | Acting user (`NULL` = `SYSTEM`) |
| `action` | `TEXT` | `NOT NULL` | e.g., `SUBMIT_RESTROOM`, `SUBMIT_REVIEW`, `CONFIRM_WORKING`, `FLAG_ISSUE`, `FULL_SYNC_SUPABASE` |
| `target_table` | `TEXT` | `NOT NULL` | Affected table name |
| `target_id` | `INTEGER` | `NOT NULL` | Affected record ID |
| `summary` | `TEXT` | Nullable | Human-readable summary |
| `created_at` | `TEXT` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Event timestamp |

#### `sync_state`
Key-value metadata store for sync checkpoints (`V5__cloud_uuids_and_auth.sql`).
| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `key` | `TEXT` | `PRIMARY KEY` | Sync metadata key |
| `value` | `TEXT` | `NOT NULL` | Stored value |
| `updated_at` | `TEXT` | `NOT NULL` | ISO-8601 update timestamp |

---

## 2. Supabase PostgreSQL Cloud Schema (`public.*`)

Migrations located in `supabase/migrations/`:
- `supabase/migrations/001_maybidetba_schema.sql` — Core normalized ingestion tables (`venues`, `restrooms`, `source_posts`), triggers, indexes, and read-only RLS.
- `supabase/migrations/002_desktop_full_sync.sql` — Desktop metadata extensions + `reviews`, `status_reports`, `user_favorites`, `audit_logs`, and full-sync desktop RLS policies.
- `supabase/migrations/003_supabase_auth_and_rls.sql` — Unified Supabase Auth `profiles` table + `handle_new_auth_user()` auto-provisioning trigger, optional `auth_user_id` ownership columns & indexes on `restrooms`, `reviews`, `status_reports`, and `user_favorites`, ownership-aware `DELETE` RLS policies (`auth.uid() = auth_user_id`), and an optional strict-auth production lockdown SQL block.

### Entity-Relationship Diagram (Supabase PostgreSQL)

```mermaid
erDiagram
    profiles ||--o{ restrooms : "auth_user_id"
    profiles ||--o{ reviews : "auth_user_id"
    profiles ||--o{ status_reports : "auth_user_id"
    profiles ||--o{ user_favorites : "auth_user_id"

    venues ||--o{ restrooms : "venue_id"
    restrooms ||--o{ source_posts : "restroom_id"
    restrooms ||--o{ reviews : "restroom_id"
    restrooms ||--o{ status_reports : "restroom_id"
    restrooms ||--o{ user_favorites : "restroom_id"

    profiles {
        uuid id PK
        text username UK
        text display_name
        timestamptz created_at
        timestamptz updated_at
    }

    venues {
        uuid id PK
        text canonical_key UK
        text name
        text category
        text branch
        text city
        text province_or_region
        text address
        double latitude
        double longitude
        timestamptz created_at
        timestamptz updated_at
    }

    restrooms {
        uuid id PK
        uuid venue_id FK
        text location_detail
        text gender_access
        text bidet_status
        text water_pressure
        boolean has_tissue
        boolean has_soap
        boolean has_hand_dryer
        boolean is_paid
        numeric fee_php
        text cleanliness_note
        text building_wing
        text floor_level
        text landmark_hint
        text bidet_type
        boolean has_working_lock
        boolean has_aircon
        boolean is_pwd_accessible
        text verification_status
        uuid auth_user_id FK
        timestamptz last_verified_at
        timestamptz last_reported_at
        timestamptz created_at
        timestamptz updated_at
    }

    source_posts {
        uuid id PK
        text post_hash UK
        uuid restroom_id FK
        text source_url
        timestamptz post_date
        text raw_text
        text extraction_confidence
        boolean needs_manual_review
        timestamptz ingested_at
    }

    reviews {
        uuid id PK
        text review_key UK
        uuid restroom_id FK
        uuid auth_user_id FK
        text reviewer_username
        text reviewer_name
        integer water_pressure_rating
        integer cleanliness_rating
        integer poopability_rating
        text crowd_level
        text field_notes
        text visited_date
        timestamptz created_at
    }

    status_reports {
        uuid id PK
        text report_key UK
        uuid restroom_id FK
        uuid auth_user_id FK
        text reporter_username
        text reporter_name
        text issue_type
        text details
        text status
        timestamptz created_at
    }

    user_favorites {
        text username PK
        uuid restroom_id PK,FK
        uuid auth_user_id FK
        timestamptz created_at
    }

    audit_logs {
        uuid id PK
        text log_key UK
        text actor_name
        text action
        text target_table
        text target_ref
        text summary
        timestamptz created_at
    }
```

### Unique Idempotency Keys (Supabase Batched Upserts)

| Table | Unique / Conflict Key | Purpose |
| :--- | :--- | :--- |
| `public.profiles` | `id` (`auth.users.id`) | Auto-provisioned unified Member profile across Desktop & Mobile PWA |
| `public.venues` | `canonical_key` | Deterministic lowercase slug (`venue_name + branch + city`) |
| `public.restrooms` | `(venue_id, location_detail, gender_access)` | Prevents duplicate restroom rows while preserving multi-dated reports |
| `public.source_posts` | `post_hash` | SHA-256 of normalized source URL + raw text for exact provenance |
| `public.reviews` | `review_key` | SHA-256 of `(restroom_id \| reviewer \| visited_date \| field_notes)` |
| `public.status_reports` | `report_key` | SHA-256 of `(restroom_id \| reporter \| issue_type \| details)` |
| `public.user_favorites` | `(username, restroom_id)` | Composite primary key per Member account |
| `public.audit_logs` | `log_key` | SHA-256 of actor + action + target + summary + timestamp (inserted with `resolution=ignore-duplicates`) |

### Triggers & Indexes (PostgreSQL)
- **Auto-timestamp triggers:** `trg_venues_set_updated_at` and `trg_restrooms_set_updated_at` invoke `public.set_updated_at()` before updates.
- **Auth profile provisioning trigger (`003`):** `on_auth_user_created` invokes `public.handle_new_auth_user()` on `auth.users` insert to create/update `public.profiles`.
- **Indexes:**
  - `idx_venues_city` on `public.venues (city)`
  - `idx_restrooms_venue_id` on `public.restrooms (venue_id)`
  - `idx_restrooms_bidet_status` on `public.restrooms (bidet_status)`
  - `idx_source_posts_restroom_id` on `public.source_posts (restroom_id)`
  - `idx_source_posts_review` partial index on `public.source_posts (needs_manual_review) WHERE needs_manual_review = true`
  - `idx_reviews_restroom_id`, `idx_reviews_auth_user_id`, `idx_status_reports_restroom_id`, `idx_status_reports_status`, `idx_status_reports_auth_user_id`, `idx_user_favorites_username`, `idx_user_favorites_auth_user_id`, `idx_audit_logs_created_at`

### Row Level Security (RLS), Batched Sync & API Key Hygiene
- **RLS is enabled on all 8 tables** in `public` (`venues`, `restrooms`, `source_posts`, `reviews`, `status_reports`, `user_favorites`, `audit_logs`, `profiles`).
- **Desktop Client (`SupabaseSyncService` & `SupabaseAuthService`) & Mobile Web PWA (`web/supabaseClient.js`):**
  - Strictly accept only `SUPABASE_PUBLISHABLE_KEY` (`sb_publishable_...`) in `apikey` and reject `sb_secret_...` / `service_role`.
  - When signed in via **Supabase Auth** (Email/Password or passwordless Magic Link `/auth/v1/otp`), attach `Authorization: Bearer <user_jwt>` and `auth_user_id` on new writes, enabling ownership-enforced `DELETE` (`auth.uid() = auth_user_id`) on a member's own reviews and status flags.
  - Desktop `fullSync()` uses deterministic `cloud_id` UUID lookups and **batched PostgREST array upserts** (chunks of 100 rows) with consistent key sets to avoid `PGRST102`.
- **Python Ingestion & Geocoding (`pipeline/ingest_verified_batch.py`, `pipeline/seed_supabase.py`, `pipeline/geocode_venues.py`, `pipeline/push_sqlite_to_supabase.py`):** Uses `SUPABASE_SECRET_KEY` (`sb_secret_...`, bypasses RLS) loaded strictly from local `.env` / environment variables — never bundled into Desktop or Web clients.

---

## 3. SQLite <-> Supabase Enum Mapping

| Concept | Local SQLite Value | Supabase PostgreSQL Value |
| :--- | :--- | :--- |
| **Bidet Status** | `WORKING` | `YES` |
| | `WEAK_PRESSURE` | `YES` (with `water_pressure = 'WEAK'`) |
| | `PAY_LOUNGE_ONLY` | `PARTIAL` |
| | `BROKEN` | `BROKEN` |
| | `NONE` | `NO` / `TABO_ONLY` |
| **Gender Access** | `MALE` / `FEMALE` / `ALL_GENDER` | `MALE` / `FEMALE` / `ALL_GENDER` |
| | `PWD_ONLY` | `PWD` |
| | `BOTH_SEPARATE` | `UNKNOWN` |
| **Venue Category** | `EXPRESSWAY` | `GAS_STATION` |
| | `MALL`, `CAFE`, `HOTEL`, `TERMINAL`, `OTHER` | Same (`MALL`, `CAFE`, `HOTEL`, `TERMINAL`, `OTHER`) |
