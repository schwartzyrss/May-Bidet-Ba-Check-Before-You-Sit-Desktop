# May Bidet Ba? — Responsive Mobile-First Web PWA (`./web/`)

Installable cross-device web app (Android, iOS, and Desktop browsers) sharing the same Supabase PostgreSQL database ([`SCHEMA.md`](../SCHEMA.md)), teal/slate brand identity, and zero-friction Guest/Member workflow as the JavaFX Desktop app.

> **Live URLs (`sw.js v17`):** [Vercel](https://may-bidet-ba-check-before-you-sit-d-six.vercel.app) · [GitHub Pages](https://schwartzyrss.github.io/May-Bidet-Ba-Check-Before-You-Sit-Desktop/)  
> **Android APK Download (`v1.1.5`):** [GitHub Releases](https://github.com/schwartzyrss/May-Bidet-Ba-Check-Before-You-Sit-Desktop/releases/tag/v1.1.5) (`MayBidetBa-Mobile-1.1.5-Android.apk`)

## Features
- **Opens straight into Emergency Finder as Guest:** Search across venue name, city, province, street/barangay address, and landmark hints — no login required.
- **Adaptive Responsive Navigation:**
  - **Mobile (`< 768px`):** Native-feel frosted glass fixed bottom bar (`Finder`, map-pin-plus `Add CR`, `Account`) with active pill indicators and `env(safe-area-inset-bottom)` safe-area padding.
  - **Desktop (`>= 768px`):** Moves navigation cleanly into inline top-navbar pills and hides the mobile bottom bar.
- **Theme-Matched Header & System Preference:** Frosted white header in Light mode and deep slate/navy in Dark mode, with an icon-only Sun/Moon toggle defaulting to `prefers-color-scheme` and dynamically updating `<meta name="theme-color">`.
- **Low-Friction Account UX & Slide-Up Bottom Sheet:**
  - Scannable perk chips (`+ Add CRs`, `★ Rate Bidet Pressure`, `♥ Save Favorites`), smooth sliding `Sign In` / `Create Account` segmented control, passwordless **Continue with Magic Link** (`/auth/v1/otp`) with in-app **6-digit Email OTP verification** (`/auth/v1/verify`), single Password input with `44px` visibility toggle + live 4-bar strength meter (no Confirm Password), `48px` touch targets, `16px` anti-zoom iOS inputs, and live inline validation.
  - Opens as a contextual **slide-up bottom sheet** on mobile with safe-area scroll padding (`env(safe-area-inset-top/bottom)`) so Android system bars never cover the submit button.
- **Unified Supabase Auth, Strict RLS & Local Member Overlays:** Email accounts roam across Desktop & Mobile PWA with JWT `sub` ownership validation, automatic token refresh/retry, private cloud `★ Favorites` sync, safe `confirm_restroom_working` RPC check-ins, strict `INSERT` duplicate protection in `createRestroomEntry`, and inline **Delete** on a member's own reviews & flags (enforced by PostgreSQL RLS `003`). Offline/demo accounts (`contributor`) persist reviews, flags, check-ins, and restrooms cleanly in `mbb_local_overlays_v1` merged onto live Supabase reads.
- **Mobile-First Conveniences:** Decluttered 3-badge restroom cards with middot (`•`) metadata, interactive **List | Map View** (`mapView.js` + Leaflet `1.9.4` + zero-API-key OpenStreetMap tiles with automatic Esri World Street Map fallback and CSS dark-mode tile styling, color-coded bidet pins, floating compact preview card), **GPS "Near Me"** Haversine distance sorting across 170+ geocoded Philippine venues, one-tap **Google Maps Directions**, native **Share**, offline **Export PDF Guide** (`pdfGuide.js`, zero-dependency printable landscape A4 PDF 1.4), full PostgREST `Range` pagination with newest-first ordering (zero 1,000-row cutoff), and network-first Service Worker caching (`sw.js`, `maybidetba-pwa-v17`).

## Run Locally & Test
```powershell
# Serve locally (open http://localhost:8080 on PC or http://<lan-ip>:8080 on phone)
python -m http.server 8080 -d web

# Run automated Node.js PWA unit tests (11 tests)
node --test web/tests/pwa.test.mjs
```

## Install on Your Phone (PWA)
- **Android (Chrome):** Open the hosted URL -> tap menu (`⋮`) -> **Add to Home screen / Install app**.
- **iOS (Safari):** Open the hosted URL -> tap **Share** -> **Add to Home Screen**.

## Deployment

### GitHub Pages (Automatic)
Pushes to `main` touching `web/**` trigger [`.github/workflows/deploy-web-pwa.yml`](../.github/workflows/deploy-web-pwa.yml), which runs syntax checks and `node --test web/tests/pwa.test.mjs` before publishing `./web` to GitHub Pages. Optional repository variables (`SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY`) override `web/config.js` at deploy time while enforcing secret hygiene.

### Vercel (Supported)
[`vercel.json`](../vercel.json) runs `node scripts/build_vercel_web.mjs`, copies `./web` into `./dist-web`, injects `SUPABASE_URL` / `SUPABASE_PUBLISHABLE_KEY` if configured, and sets `Service-Worker-Allowed` and `manifest.json` headers.

> **Secret Hygiene:** Never put `SUPABASE_SECRET_KEY` (`sb_secret_...` or `service_role`) in `web/config.js` or deployment variables. Both CI workflows and `build_vercel_web.mjs` fail the build if a secret key is detected.
