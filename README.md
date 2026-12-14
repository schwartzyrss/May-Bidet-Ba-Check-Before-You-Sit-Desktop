# May Bidet Ba? : Check Before You Sit

A cross-platform public restroom & bidet finder for the Philippines — featuring a **Java 21 + JavaFX 21 Desktop App**, an installable **Mobile-First Web PWA**, a **Supabase (PostgreSQL) cloud backend** with offline-first SQLite caching, and a **verified Facebook post ingestion pipeline**.

> **Live Responsive Web PWA (`v17`):** [Vercel](https://may-bidet-ba-check-before-you-sit-d-six.vercel.app) · [GitHub Pages](https://schwartzyrss.github.io/May-Bidet-Ba-Check-Before-You-Sit-Desktop/)  
> **Windows Desktop & Android Mobile Downloads (`v1.1.5`):** [GitHub Releases](https://github.com/schwartzyrss/May-Bidet-Ba-Check-Before-You-Sit-Desktop/releases/tag/v1.1.5) (`MayBidetBa-Desktop-1.1.5-Windows-x64.zip` + signed `MayBidetBa-Mobile-1.1.5-Android.apk`)

---

## System Architecture

| Component | Stack | Location | Deployment |
| :--- | :--- | :--- | :--- |
| **Desktop App (`v1.1.5`)** | Java 21, JavaFX 21, SQLite (`sqlite-jdbc`), OpenPDF | [`src/`](src/), [`pom.xml`](pom.xml) | Self-contained Windows x64 `jpackage` bundle (`May Bidet Ba.exe` + portable ZIP) via GitHub Releases |
| **Android Mobile App (`v1.1.5`)** | Android SDK 35 (WebViewAssetLoader, Edge-to-Edge Insets, `maybidetba://` deep link, GPS & Downloads PDF bridge) | [`mobile-android/`](mobile-android/) | Signed Android `.apk` (`MayBidetBa-Mobile-1.1.5-Android.apk`) auto-built & attached to GitHub Releases via [`.github/workflows/release-mobile-android.yml`](.github/workflows/release-mobile-android.yml) |
| **Responsive Web PWA (`v17`)** | Vanilla JS (ES Modules), Leaflet, Network-First Service Worker, Web App Manifest | [`web/`](web/) | Auto-tested & deployed to **Vercel** ([`vercel.json`](vercel.json)) and **GitHub Pages** via [`.github/workflows/deploy-web-pwa.yml`](.github/workflows/deploy-web-pwa.yml) |
| **Cloud Database & Auth** | Supabase (PostgreSQL + PostgREST + Supabase Auth + RLS) | [`supabase/migrations/`](supabase/migrations/) | Live 8-table schema (`venues`, `restrooms`, `source_posts`, `reviews`, `status_reports`, `user_favorites`, `audit_logs`, `profiles`) — see [`SCHEMA.md`](SCHEMA.md) |
| **Data & Geocoding Pipeline** | Python 3.11+ | [`pipeline/`](pipeline/) | Verified Facebook photo-batch ingester + OpenStreetMap Nominatim Philippine geocoder |

---

## Live Dataset Highlights
- **270+ verified Philippine venues** (including **21 across Batangas** — SM City Batangas, SM City Lipa, SM City Sto Tomas, De La Salle Lipa, LPU Batangas, UB, BSU, FAITH Colleges, PUP Sto Tomas, and more)
- **273 live restrooms** & **261 SHA-256 verified provenance posts** (`data/raw/facebook_photos_batch_01..04.jsonl`)
- **170+ venues** with province-validated Philippine GPS coordinates powering interactive **Map View** pins and real-distance Mobile **"Near Me"** sorting

---

## Recent Highlights (`v1.1.1` – `v1.1.5` / Web PWA `v11` – `v17`)

- **Zero-API-Key Map Tiles, Auth/OTP & Android Edge-to-Edge Polish (`v1.1.5` / PWA `v17`):**
  - Replaced API-key-gated CARTO map tiles across **Desktop (`RestroomMapPane.java`), Web PWA (`web/mapView.js`), and Android** with **OpenStreetMap** standard tiles + automatic **Esri World Street Map** fallback and instant dark-mode tile rendering (in-memory lightness inversion on JavaFX; CSS tile-pane filter on Leaflet).
  - Added a persistent device-local overlay store (`mbb_local_overlays_v1`) merged onto live Supabase reads so local/demo accounts (`contributor`) can submit and delete reviews, flags, check-ins, and restrooms without weakening server-side RLS, while cloud sessions derive `auth_user_id` directly from the JWT `sub` claim with automatic refresh/retry on `401`/`403`.
  - Fixed Magic Link `localhost:3000` redirects with `getAuthRedirectUrl()` (`PUBLIC_WEB_URL` on Web, `maybidetba://auth-callback` Android deep link in `AndroidManifest.xml` / `MainActivity.java`) plus in-app **6-digit Email OTP verification** (`/auth/v1/verify`).
  - Added Android 15 (SDK 35) edge-to-edge `WindowInsets` padding (`systemBars | ime`) and improved mobile bottom-sheet scrolling/safe-area padding so submit buttons are never hidden behind the Android navigation bar.
  - Upgraded Service Worker (`web/sw.js` `maybidetba-pwa-v17`) to **network-first** for same-origin app shell files so web deployments activate immediately.

- **Native Android Mobile APK Release (`v1.1.4` / PWA `v14`):**
  - Added [`mobile-android/`](mobile-android/) — a signed Android wrapper app (Android 7.0+ / SDK 35) bundling `./web` via `WebViewAssetLoader` for instant offline startup, native Android GPS permission handling for **Near Me**, native Google Maps deep-linking, and a JS-to-Android bridge saving exported **PDF Field Guides** straight into device `Downloads/`.
  - Added [`.github/workflows/release-mobile-android.yml`](.github/workflows/release-mobile-android.yml) to automatically test, build, sign, and attach `MayBidetBa-Mobile-<version>-Android.apk` to GitHub Releases on every `v*` tag.

- **Decluttered Cards & Interactive List | Map View (`v1.1.3` / PWA `v13`):**
  - Reduced restroom card clutter from 9–11 pill chips down to **max 3 high-contrast anchor badges** (**Working Bidet**, **Rating**, **Distance**) plus a clean plain-text middot (`•`) secondary amenity row (`Free • PWD • Tissue • Soap • Lock • AC • N reviews • ✓ Verified`).
  - Added a filter-synced **List | Map** view toggle on both platforms: **Leaflet `1.9.4`** on Web PWA (`web/mapView.js`), and a zero-dependency native JavaFX `Canvas` slippy map (`RestroomMapPane.java`) on Desktop — featuring color-coded pins (gold-ringed Elite Working Bidet, Working, Weak/Pay, Broken/No) and a floating compact preview card.
- **Strict Supabase RLS Lockdown, Anti-Overwrite & Pagination (`v1.1.2` / PWA `v12`):**
  - Enabled strict production RLS in [`003_supabase_auth_and_rls.sql`](supabase/migrations/003_supabase_auth_and_rls.sql) (live & verified): drops all permissive `002` write policies, restricts `anon` to read-only `SELECT`, scopes authenticated writes/deletes to `auth.uid() = auth_user_id`, protects `VERIFIED` restrooms/venues from regular-user edits, and adds the `confirm_restroom_working(uuid)` `SECURITY DEFINER` check-in RPC.
  - Removed client `merge-duplicates` overwrites in `createRestroomEntry` and Desktop sync: reuses existing verified venues without overwriting, inserts new restrooms strictly as `PENDING`, and surfaces clear duplicate conflict errors on HTTP `409` (`23505`).
  - Replaced hardcoded `limit=1000`/`limit=500` cutoffs with full PostgREST `Range` pagination (`Range-Unit: items`, HTTP `206`/`416`) and deterministic newest-first ordering (`order=created_at.desc,id.desc`) across Desktop, Web PWA, and Python client queries.
- **Filtered PDF Field Guide Export (`v1.1.1` / PWA `v11`):**
  - Fixed OpenPDF stream-close ordering in Desktop `PdfGuideService` so exported filtered PDF guides finalize cleanly before closing output streams, and added a zero-dependency offline PDF 1.4 guide exporter (`web/pdfGuide.js`) directly in the Web PWA Emergency Finder.

---

## Key Features

- **High-Scannability Flat UI & Interactive Map View:** Swiss/Linear Flat Design (`Light`/`Dark`) with decluttered 3-badge restroom cards, middot plain-text metadata, and an interactive **List | Map** view toggle synced with all live filters.
- **Zero-Friction Guest Access:** Opens directly into the **Emergency Finder** with instant venue/city/province/street search, Working Bidet / Free Entry / PWD / Tissue chips, and weighted scoring (**40% Poopability, 30% Cleanliness, 30% Water Pressure**).
- **Unified Member Accounts & Strict RLS Security (Supabase Auth + Magic Link):** Sign in or register via **email/password** or passwordless **Magic Link** to roam your Member account, private favorites, reviews, and flags across Desktop and Web PWA — enforced server-side by PostgreSQL Row Level Security (`auth.uid() = auth_user_id`), verified-row immutability, and `confirm_restroom_working` RPC check-ins.
- **Offline-First + Paginated Batched UUID Sync:** Desktop persists locally in `data/maybidetba.db` (SQLite migrations `V1`–`V5`) with deterministic `cloud_id` UUID tracking and performs full `Range`-paginated two-way PostgREST sync using only the public publishable key + user JWT.
- **Cross-Platform PDF Field Guide & Social Card Studio:** Desktop sidebar includes **Export & Card Studio** (`Ctrl+4`) for branded PNG review cards and filtered OpenPDF guides; Web PWA adds offline **Export PDF Guide** (`web/pdfGuide.js`), GPS **Near Me** sorting, one-tap Google Maps directions, and native Share.

---

## Quick Start

### 1. Environment Configuration (`.env`)
Copy [`.env.example`](.env.example) to `.env` (never commit `.env`):
```env
SUPABASE_URL=https://your-project-ref.supabase.co
SUPABASE_PUBLISHABLE_KEY=sb_publishable_...
# Server / Python ingestion pipeline only — NEVER bundled into Desktop or Web clients:
SUPABASE_SECRET_KEY=sb_secret_...
```

> **Secret Hygiene:** Both the Desktop App (`SupabaseSyncService`) and Mobile PWA (`web/config.js`) strictly reject secret/service-role keys and accept **only** `SUPABASE_PUBLISHABLE_KEY` enforced by Supabase RLS.

### 2. Run the Desktop App (Development)
Requires **JDK 21+** and **Maven 3.9+**:
```powershell
mvn clean javafx:run
```
Optional demo seed flag:
```powershell
mvn javafx:run -Djavafx.args="--seed-demo"
```

### 3. Run the Mobile Web PWA Locally
```powershell
python -m http.server 8080 -d web
```
Then open `http://localhost:8080` on desktop or `http://<your-lan-ip>:8080` on your phone. See [`web/README.md`](web/README.md) for PWA installation and hosting details.

### 4. Sync / Activate Live Supabase Data
Apply all three migrations in your Supabase SQL Editor:
1. [`supabase/migrations/001_maybidetba_schema.sql`](supabase/migrations/001_maybidetba_schema.sql)
2. [`supabase/migrations/002_desktop_full_sync.sql`](supabase/migrations/002_desktop_full_sync.sql)
3. [`supabase/migrations/003_supabase_auth_and_rls.sql`](supabase/migrations/003_supabase_auth_and_rls.sql)

Then run:
```powershell
.\scripts\activate_live.ps1
```
For verified batch ingestion (`ingest_verified_batch.py`) and Philippine venue geocoding (`geocode_venues.py`), see [`pipeline/README.md`](pipeline/README.md).

---

## Packaging & Deployment

### Build Standalone Windows Desktop App (Local)
Reads the version dynamically from `pom.xml` (`1.1.5`) and packages a native `May Bidet Ba.exe`, bundled Java runtime, pre-seeded SQLite snapshot, and publishable-only `.env` into `./dist-desktop/MayBidetBa-Desktop-1.1.5-Windows-x64.zip`:
```powershell
.\scripts\package_desktop.ps1
```

### Automated Releases & CI/CD
- **Desktop Windows Release ([`.github/workflows/release-desktop.yml`](.github/workflows/release-desktop.yml)):** Push a version tag (e.g. `git tag v1.1.5 && git push origin v1.1.5`) or trigger manually via **Actions -> Build & Release Windows Desktop App** to run all 31 Maven JUnit 5 tests, build the `jpackage` Windows x64 ZIP, and publish it to GitHub Releases.
- **Android Mobile APK Release ([`.github/workflows/release-mobile-android.yml`](.github/workflows/release-mobile-android.yml)):** Automatically triggers on every `v*` tag (or manual dispatch), runs Web PWA tests, builds & signs `MayBidetBa-Mobile-<version>-Android.apk` from [`mobile-android/`](mobile-android/), and attaches it to the same GitHub Release.
- **Mobile PWA on GitHub Pages ([`.github/workflows/deploy-web-pwa.yml`](.github/workflows/deploy-web-pwa.yml)):** Automatically runs syntax checks + `node --test web/tests/pwa.test.mjs` and deploys `./web` on every push to `main` touching `web/**`.
- **Mobile PWA on Vercel ([`vercel.json`](vercel.json)):** Builds `./web` into `./dist-web` via `node scripts/build_vercel_web.mjs` (optionally injecting `SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY`, and `PUBLIC_WEB_URL` from Vercel environment variables).

---

## Running Tests (52 Automated Tests)

### Desktop App (31 JUnit 5 Tests)
```powershell
mvn test
```
*(Cloud sync is automatically disabled during Surefire tests via `-Dmaybidetba.disableCloudSync=true`.)*

### Python Ingestion Pipeline (10 Unit Tests)
```powershell
python -m unittest discover -s pipeline/tests -v
```

### Mobile Web PWA (11 Node.js Unit Tests)
```powershell
node --test web/tests/pwa.test.mjs
```

---

## Repository Structure

```text
.
├── .github/workflows/     # CI/CD for Mobile PWA (GitHub Pages), Windows Desktop & Android APK Releases
├── data/                  # Runtime SQLite DB (maybidetba.db), local photos, raw exports
├── mobile-android/        # Android SDK 35 Gradle wrapper app (builds signed MayBidetBa-Mobile-*.apk)
├── pipeline/              # Python Facebook-to-Supabase verified ingestion & SQLite push scripts
├── scripts/               # package_desktop.ps1, activate_live.ps1, build_vercel_web.mjs
├── src/                   # Java 21 + JavaFX 21 desktop source, FXML, CSS, RestroomMapPane & JUnit 5 tests
├── supabase/migrations/   # PostgreSQL schema, strict RLS lockdown (003), pagination indexes & check-in RPC
├── web/                   # Installable Mobile-First Web PWA (incl. mapView.js, pdfGuide.js, sw.js v17)
├── SCHEMA.md              # Canonical database, RLS policy matrix, local overlay & sync specification
├── pom.xml                # Maven build & JavaFX configuration (v1.1.5)
├── vercel.json            # Vercel static build & PWA header config
└── May_Bidet_Ba_*         # Research paper, defense presentations, Q&A cheat sheet & live demo guide
```
