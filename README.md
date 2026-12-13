# May Bidet Ba? : Check Before You Sit

A cross-platform public restroom & bidet finder for the Philippines — featuring a **Java 21 + JavaFX 21 Desktop App**, an installable **Mobile-First Web PWA**, a **Supabase (PostgreSQL) cloud backend** with offline-first SQLite caching, and a **verified Facebook post ingestion pipeline**.

> **Live Mobile Web PWA:** https://schwartzyrss.github.io/May-Bidet-Ba-Check-Before-You-Sit-Desktop/  
> **Windows Desktop Downloads:** [GitHub Releases](https://github.com/schwartzyrss/May-Bidet-Ba-Check-Before-You-Sit-Desktop/releases) (self-contained Windows x64 `.exe` + bundled Java runtime — no Java installation required)

---

## System Architecture

| Component | Stack | Location | Deployment |
| :--- | :--- | :--- | :--- |
| **Desktop App** | Java 21, JavaFX 21, SQLite (`sqlite-jdbc`), OpenPDF | [`src/`](src/), [`pom.xml`](pom.xml) | Self-contained Windows x64 `jpackage` bundle (`May Bidet Ba.exe` + portable ZIP) via GitHub Releases |
| **Mobile Web PWA** | Vanilla JS (ES Modules), Service Worker, Web App Manifest | [`web/`](web/) | Auto-deployed to **GitHub Pages** via [`.github/workflows/deploy-web-pwa.yml`](.github/workflows/deploy-web-pwa.yml) (also Vercel-ready via [`vercel.json`](vercel.json)) |
| **Cloud Database** | Supabase (PostgreSQL + PostgREST + Row-Level Security) | [`supabase/migrations/`](supabase/migrations/) | Live 7-table schema (`venues`, `restrooms`, `source_posts`, `reviews`, `status_reports`, `user_favorites`, `audit_logs`) — see [`SCHEMA.md`](SCHEMA.md) |
| **Ingestion Pipeline** | Python 3.11+ | [`pipeline/`](pipeline/) | Local/CLI idempotent parser & Supabase uploader for verified community posts |

---

## Key Features

- **Swiss/Linear Flat Design System:** High-contrast, clean Light and Dark themes shared across both Desktop and Mobile Web.
- **Zero-Friction Guest Access:** Opens directly into the **Emergency Finder** with instant search, city filters, working-bidet/free-entry/PWD/tissue chips, and verdict scoring — no login required.
- **Optional Unified Member Accounts (Supabase Auth):** Sign in or register with an **email address** to roam your Member account, favorites, reviews, and flags across both Desktop and Mobile PWA via Supabase Auth (offline local accounts and quick demo login remain supported).
- **Offline-First + Fast Batched UUID Cloud Sync:** Desktop persists locally in `data/maybidetba.db` (SQLite) with deterministic `cloud_id` UUID tracking and performs fast batched 7-table two-way sync with Supabase using only the public publishable key + user JWT.
- **Export & Utility Tools:** Desktop supports PDF guide generation (OpenPDF) and shareable restroom card exports; Mobile PWA adds GPS **Near Me** sorting, one-tap Google Maps directions, and native sharing.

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
Apply [`supabase/migrations/001_maybidetba_schema.sql`](supabase/migrations/001_maybidetba_schema.sql), [`supabase/migrations/002_desktop_full_sync.sql`](supabase/migrations/002_desktop_full_sync.sql), and optionally [`supabase/migrations/003_supabase_auth_and_rls.sql`](supabase/migrations/003_supabase_auth_and_rls.sql) in your Supabase SQL Editor, then run:
```powershell
.\scripts\activate_live.ps1
```
For raw Facebook export parsing and seeding, see [`pipeline/README.md`](pipeline/README.md).

---

## Packaging & Deployment

### Build Standalone Windows Desktop App (Local)
Packages a native `May Bidet Ba.exe`, bundled Java runtime, pre-seeded SQLite snapshot, and publishable-only `.env` into `./dist-desktop/MayBidetBa-Desktop-1.0.0-Windows-x64.zip`:
```powershell
.\scripts\package_desktop.ps1
```

### Automated Releases & CI/CD
- **Desktop Windows Release ([`.github/workflows/release-desktop.yml`](.github/workflows/release-desktop.yml)):** Push a version tag (e.g. `git tag v1.0.0 && git push origin v1.0.0`) or trigger manually via **Actions -> Build & Release Windows Desktop App** to run Maven tests, build the `jpackage` Windows x64 ZIP, and publish it to GitHub Releases.
- **Mobile PWA on GitHub Pages ([`.github/workflows/deploy-web-pwa.yml`](.github/workflows/deploy-web-pwa.yml)):** Automatically deploys `./web` on every push to `main` touching `web/**`.
- **Mobile PWA on Vercel ([`vercel.json`](vercel.json)):** Builds `./web` into `./dist-web` via `node scripts/build_vercel_web.mjs` (optionally injecting `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY` from Vercel environment variables).

---

## Running Tests

### Desktop App (JUnit 5)
```powershell
mvn test
```
*(Cloud sync is automatically disabled during Surefire tests via `-Dmaybidetba.disableCloudSync=true`.)*

### Python Ingestion Pipeline
```powershell
python -m unittest discover -s pipeline/tests -v
```

### Mobile Web PWA (Node.js)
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
