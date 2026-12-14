# May Bidet Ba? : Check Before You Sit

A cross-platform public restroom & bidet finder for the Philippines — featuring a **Java 21 + JavaFX 21 Desktop App**, an installable **Mobile-First Web PWA**, a **Supabase (PostgreSQL) cloud backend** with offline-first SQLite caching, and a **verified Facebook post ingestion pipeline**.

> **Live Responsive Web PWA (`v13`):** https://schwartzyrss.github.io/May-Bidet-Ba-Check-Before-You-Sit-Desktop/  
> **Windows Desktop Downloads (`v1.1.3`):** [GitHub Releases](https://github.com/schwartzyrss/May-Bidet-Ba-Check-Before-You-Sit-Desktop/releases/tag/v1.1.3) (self-contained Windows x64 `.exe` + bundled Java 21 runtime — no Java installation required)

---

## System Architecture

| Component | Stack | Location | Deployment |
| :--- | :--- | :--- | :--- |
| **Desktop App (`v1.1.3`)** | Java 21, JavaFX 21, SQLite (`sqlite-jdbc`), OpenPDF | [`src/`](src/), [`pom.xml`](pom.xml) | Self-contained Windows x64 `jpackage` bundle (`May Bidet Ba.exe` + portable ZIP) via GitHub Releases |
| **Responsive Web PWA (`v13`)** | Vanilla JS (ES Modules), Leaflet, Service Worker, Web App Manifest | [`web/`](web/) | Auto-tested & deployed to **GitHub Pages** via [`.github/workflows/deploy-web-pwa.yml`](.github/workflows/deploy-web-pwa.yml) (also Vercel-ready via [`vercel.json`](vercel.json)) |
| **Cloud Database & Auth** | Supabase (PostgreSQL + PostgREST + Supabase Auth + RLS) | [`supabase/migrations/`](supabase/migrations/) | Live 8-table schema (`venues`, `restrooms`, `source_posts`, `reviews`, `status_reports`, `user_favorites`, `audit_logs`, `profiles`) — see [`SCHEMA.md`](SCHEMA.md) |
| **Data & Geocoding Pipeline** | Python 3.11+ | [`pipeline/`](pipeline/) | Verified Facebook photo-batch ingester + OpenStreetMap Nominatim Philippine geocoder |

---

## Live Dataset Highlights
- **270 verified Philippine venues** (including **21 across Batangas** — SM City Batangas, SM City Lipa, SM City Sto Tomas, De La Salle Lipa, LPU Batangas, UB, BSU, FAITH Colleges, PUP Sto Tomas, and more)
- **271 restrooms** & **261 SHA-256 verified provenance posts** (`data/raw/facebook_photos_batch_01..04.jsonl`)
- **170 / 270 venues (63.0%)** with province-validated Philippine GPS coordinates powering real-distance Mobile **"Near Me"** sorting

---

## Key Features

- **Adaptive UI & Theme System:** Swiss/Linear Flat Design on Desktop (`Light`/`Dark`) and tactile, responsive mobile-first Web PWA (`<768px` frosted bottom nav with map-pin-plus **Add CR** icon; `>=768px` inline top navbar; system-preference icon-only Sun/Moon toggle with dynamic `theme-color`).
- **Zero-Friction Guest Access:** Opens directly into the **Emergency Finder** with instant venue/city/province/street search, Working Bidet / Free Entry / PWD / Tissue chips, and weighted scoring (**40% Poopability, 30% Cleanliness, 30% Water Pressure**).
- **Unified Member Accounts (Supabase Auth + Magic Link):** Sign in or register via **email/password** or passwordless **Magic Link** to roam your Member account, favorites, reviews, and flags across Desktop and Web PWA (with persisted & auto-refreshing sessions, single-password strength bar, inline validation, slide-up mobile auth bottom sheet, and `auth.uid()` own-item delete). Offline local accounts and quick demo login remain supported.
- **Offline-First + 4.4× Faster Batched UUID Sync:** Desktop persists locally in `data/maybidetba.db` (SQLite migrations `V1`–`V5`) with deterministic `cloud_id` UUID tracking and performs batched 7-table two-way PostgREST sync (~7s vs 32s) using only the public publishable key + user JWT.
- **Export & Card Studio + Mobile Conveniences:** Desktop sidebar includes **Export & Card Studio** (`Ctrl+4`) for branded PNG review cards and filtered PDF guides (OpenPDF); Web PWA adds GPS **Near Me** sorting, one-tap Google Maps directions, and native Share.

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
Reads the version dynamically from `pom.xml` (`1.1.3`) and packages a native `May Bidet Ba.exe`, bundled Java runtime, pre-seeded SQLite snapshot, and publishable-only `.env` into `./dist-desktop/MayBidetBa-Desktop-1.1.3-Windows-x64.zip`:
```powershell
.\scripts\package_desktop.ps1
```

### Automated Releases & CI/CD
- **Desktop Windows Release ([`.github/workflows/release-desktop.yml`](.github/workflows/release-desktop.yml)):** Push a version tag (e.g. `git tag v1.1.3 && git push origin v1.1.3`) or trigger manually via **Actions -> Build & Release Windows Desktop App** to run all 31 Maven JUnit 5 tests, build the `jpackage` Windows x64 ZIP, and publish it to GitHub Releases.
- **Mobile PWA on GitHub Pages ([`.github/workflows/deploy-web-pwa.yml`](.github/workflows/deploy-web-pwa.yml)):** Automatically runs syntax checks + `node --test web/tests/pwa.test.mjs` and deploys `./web` on every push to `main` touching `web/**`.
- **Mobile PWA on Vercel ([`vercel.json`](vercel.json)):** Builds `./web` into `./dist-web` via `node scripts/build_vercel_web.mjs` (optionally injecting `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY` from Vercel environment variables).

---

## Running Tests (50 Automated Tests)

### Desktop App (31 JUnit 5 Tests)
```powershell
mvn test
```
*(Cloud sync is automatically disabled during Surefire tests via `-Dmaybidetba.disableCloudSync=true`.)*

### Python Ingestion Pipeline (10 Unit Tests)
```powershell
python -m unittest discover -s pipeline/tests -v
```

### Mobile Web PWA (9 Node.js Unit Tests)
```powershell
node --test web/tests/pwa.test.mjs
```

---

## Repository Structure

```text
.
├── .github/workflows/     # CI/CD for Mobile PWA (GitHub Pages) & Windows Desktop Releases
├── data/                  # Runtime SQLite DB (maybidetba.db), local photos, raw exports
├── pipeline/              # Python Facebook-to-Supabase verified ingestion & SQLite push scripts
├── scripts/               # package_desktop.ps1, activate_live.ps1, build_vercel_web.mjs
├── src/                   # Java 21 + JavaFX 21 desktop source, FXML, CSS, and JUnit 5 tests
├── supabase/migrations/   # PostgreSQL schema, RLS policies, and desktop full-sync migration
├── web/                   # Installable Mobile-First Web PWA
├── SCHEMA.md              # Canonical database & sync schema specification
├── pom.xml                # Maven build & JavaFX configuration
└── vercel.json            # Vercel static build & PWA header config
```
