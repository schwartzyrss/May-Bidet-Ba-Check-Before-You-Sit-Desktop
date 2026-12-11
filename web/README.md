# May Bidet Ba? — Mobile-First PWA Companion (`./web/`)

Installable mobile web app (Android & iOS) sharing the exact same Supabase PostgreSQL database (`SCHEMA.md`), minimal claymorphism design tokens, and 2-user Guest/Member flow as the JavaFX Desktop app.

## Features
- **Opens straight into Emergency Finder as Guest** (no login required to search).
- **Mobile-first conveniences:** Thumb-friendly bottom navigation bar, **GPS "Near Me"** distance sorting, one-tap **Google Maps Directions**, and native **Share** (Messenger/Viber/Clipboard).
- **Optional Member Account:** Sign In or Create Account (with **Eye / Eye-Off** password visibility toggles) to add restrooms, submit reviews, confirm `Still Working ✓`, flag issues, and save `★ Favorites`.
- **Live Sync with Desktop App:** Uses **ONLY** `SUPABASE_PUBLISHABLE_KEY` (`sb_publishable_...`) to read & save directly to `https://rhcglsyxklgsddbjecrk.supabase.co`. Works offline with local demo data until connected.

## Run Locally (Test on Your Phone or PC)
```powershell
python -m http.server 8080 -d web
```
- On your PC: open `http://localhost:8080`
- On your phone (same Wi-Fi): open `http://<your-pc-lan-ip>:8080`

## Install on Phone (PWA)
- **Android (Chrome):** Open the hosted URL -> tap menu (`⋮`) -> **Add to Home screen / Install app**.
- **iOS (Safari):** Open the hosted URL -> tap **Share** -> **Add to Home Screen**.

## Deploy Free (GitHub Pages / Vercel / Netlify)
Serve the `web/` directory as a static site (no build step needed). Paste your `SUPABASE_PUBLISHABLE_KEY` inside the **Account -> Supabase Live Sync** card (or in `web/config.js` — **never** put `SUPABASE_SECRET_KEY` in `web/`).
