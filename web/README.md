# May Bidet Ba? — Mobile-First PWA Companion (`./web/`)

Installable mobile web app (Android & iOS) sharing the same Supabase PostgreSQL database ([`SCHEMA.md`](../SCHEMA.md)), **Swiss/Linear Flat Design** system (Light & Dark themes), and zero-friction Guest/Member workflow as the JavaFX Desktop app.

> **Live URL (GitHub Pages):** https://schwartzyrss.github.io/May-Bidet-Ba-Check-Before-You-Sit-Desktop/

## Features
- **Opens straight into Emergency Finder as Guest** (no login required to search or filter restrooms).
- **Swiss/Linear Flat Design & Theme Toggle:** Crisp high-contrast Light and Dark themes optimized for mobile legibility.
- **Safari & iOS PWA Optimizations:** Dedicated `apple-touch-icon.png` (180×180), safe-area header padding (`viewport-fit=cover`), and anti-zoom form inputs.
- **Mobile-First Conveniences:** Thumb-friendly bottom navigation (`Finder`, `Add CR`, `Account`), **GPS "Near Me"** distance sorting, one-tap **Google Maps Directions**, and native **Share** (Messenger/Viber/Clipboard).
- **Optional Unified Member Account (Supabase Auth):** Sign In or Create Account with an **email address** to sync your Member account and `★ Favorites` across Desktop & Mobile PWA via Supabase Auth (with automatic token refresh and offline local fallback), or use quick demo login to add restrooms (validated PHP 0–9999.99 entry fees), submit weighted reviews, confirm `Still Working ✓`, and flag live issues.
- **Automatic Live Sync with Desktop App:** Pre-configured via [`web/config.js`](config.js) using **ONLY** `SUPABASE_PUBLISHABLE_KEY` (`sb_publishable_...`) to read & write directly to Supabase (`https://rhcglsyxklgsddbjecrk.supabase.co`). Falls back gracefully offline using the Service Worker (`sw.js`) and local cache.

## Run Locally (Test on Your PC or Phone)
```powershell
python -m http.server 8080 -d web
```
- **On your PC:** open `http://localhost:8080`
- **On your phone (same Wi-Fi):** open `http://<your-pc-lan-ip>:8080`

## Install on Your Phone (PWA)
- **Android (Chrome):** Open the hosted URL -> tap menu (`⋮`) -> **Add to Home screen / Install app**.
- **iOS (Safari):** Open the hosted URL -> tap **Share** -> **Add to Home Screen**.

## Deployment

### GitHub Pages (Automatic)
Pushes to `main` that modify `web/**` automatically trigger [`.github/workflows/deploy-web-pwa.yml`](../.github/workflows/deploy-web-pwa.yml) and publish `./web` to GitHub Pages. Optional repository variables (`SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY`) override `web/config.js` at deploy time while enforcing secret hygiene.

### Vercel (Supported)
[`vercel.json`](../vercel.json) runs `node scripts/build_vercel_web.mjs`, copies `./web` into `./dist-web`, injects `SUPABASE_URL` / `SUPABASE_PUBLISHABLE_KEY` if set in Vercel Environment Variables, and configures proper `Service-Worker-Allowed` and `manifest.json` headers.

> **Secret Hygiene:** Never put `SUPABASE_SECRET_KEY` (`sb_secret_...` or `service_role`) in `web/config.js` or deployment variables for the PWA. Both CI workflows and `build_vercel_web.mjs` fail the build if a secret key is detected.
