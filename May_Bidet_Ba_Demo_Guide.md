# May Bidet Ba? : Check Before You Sit — Live Panelist Demo Guide

**Presenter:** Princess Zyra Joyce U. Lagmay  
**Course:** Information Management (Instructor: Mr. Mark Ribaldo)  
**Version:** Desktop & Android `v1.1.4` | Web PWA `v14`

---

## Pre-Defense Checklist (5 Minutes Before Presenting)

1. **Open the PPT:** Open `May_Bidet_Ba_Simple_Defense_Presentation.pptx`.
2. **Start the Web PWA (or open the live URL):**
   - **Live URL:** `https://schwartzyrss.github.io/May-Bidet-Ba-Check-Before-You-Sit-Desktop/`
   - **Local fallback (if internet is slow):**
     ```powershell
     python -m http.server 8080 -d web
     ```
     Then open `http://localhost:8080`.
3. **Start the Desktop App:**
   ```powershell
   mvn javafx:run
   ```
   *(Or launch `May Bidet Ba.exe` from the packaged `dist-desktop` build.)*
4. **Have 1 Member Account ready** (email/password) to demonstrate login, favorites, reviews, and adding a restroom.

---

## Part 1: Web PWA & Mobile Features (3–4 Minutes)

### 1. Zero-Friction Guest Access & Emergency Finder
- **Show:** The app opens directly to the **Emergency Finder**—no login wall.
- **Say:** *"In an emergency, users don't have time to sign up. They immediately see verified restrooms with working bidets."*
- **Action:** Point out the **3-badge card layout** (Bidet Status, Weighted Score, Distance) and the clean **middot (`•`) amenity row** (`Free • PWD • Tissue • Soap • Lock • AC • N reviews • ✓ Verified`).

### 2. Instant Search, City Filter & Quick Chips
- **Action:**
  1. Type `Batangas` or `SM` in the search bar (shows instant filtering).
  2. Select a city from the **City dropdown**.
  3. Toggle the filter chips: **Working Bidet**, **Free Entry**, **PWD**, **Tissue**, and click **Reset** (`↺`).
- **Action (Theme):** Click the **Theme toggle** button in the header to switch between **Light** and **Dark** mode.

### 3. Filter-Synced List | Map View & GPS "Near Me"
- **Action:**
  1. Click the **Map** tab (`List | Map` toggle).
  2. Point out the **color-coded Leaflet pins** (Gold-ringed = Elite Working Bidet, Green = Working, Amber = Weak/Pay, Red = Broken/No).
  3. Click **Fit Pins**, then tap a pin to show the **compact preview card**.
  4. Click **📍 Near Me** to sort restrooms by real GPS distance.

### 4. Restroom Detail, Scoring & Community Actions
- **Action:** Click a restroom card to open **Restroom Detail**:
  1. Explain the **Weighted Scoring Formula**: `40% Poopability + 30% Cleanliness + 30% Water Pressure`.
  2. Click **Still Working ✓** (triggers the secure `confirm_restroom_working` PostgreSQL RPC check-in).
  3. Point out **Flag Issue** (report broken bidet / no water), **📍 Maps** (one-tap Google Maps directions), and **Share**.

### 5. Offline PDF Field Guide Export
- **Action:** Go back to the Finder (with a filter active, e.g., `Batangas`), and click **Export PDF**.
- **Say:** *"This generates a printable PDF Field Guide completely offline using our zero-dependency PDF 1.4 generator—no server needed."*

### 6. Member Account, Favorites & Add Restroom
- **Action:**
  1. Click **Sign In** in the header (show Email/Password + **Magic Link** option).
  2. Return to a restroom and click the **Star (`☆` → `★`)** to save to **Favorites**, then filter by the **★ Favorites** chip.
  3. Submit a **Review** (Poopability, Cleanliness, Water Pressure + comment).
  4. Open **Add Restroom**, fill in sample details, click **📍 Attach My GPS**, and explain that new submissions start as **`PENDING`** so regular users cannot overwrite **`VERIFIED`** entries.

---

## Part 2: Windows Desktop App Features (2–3 Minutes)

### 1. Keyboard-Driven Navigation & Native Map
- **Action:**
  - Press **`Ctrl+1`** → **Emergency Finder**
  - Press **`Ctrl+2`** → **Restroom Directory** (show the native JavaFX `Canvas` slippy map `RestroomMapPane` alongside the list)
  - Press **`Ctrl+3`** → **Restroom Detail**

### 2. Export & Card Studio (`Ctrl+4`)
- **Action:** Press **`Ctrl+4`** to open **Export & Card Studio**.
- **Demo:**
  1. Export a **Filtered PDF Field Guide** (powered by OpenPDF).
  2. Generate a **Branded PNG Social Review Card** for sharing on social media.

### 3. Offline-First SQLite + Two-Way Cloud Sync
- **Say:** *"The Desktop app stores everything locally in SQLite (`data/maybidetba.db`, migrations V1–V5). Even without Wi-Fi, all 270+ venues work instantly. When online, it performs paginated two-way sync with Supabase PostgreSQL using only the public publishable key."*

---

## Part 3: Android APK & Automated Quality (1 Minute)

- **Android App (`v1.1.4`):** Explain that `mobile-android/` packages the exact Web PWA into a signed `.apk` (Android SDK 35) with offline `WebViewAssetLoader`, native GPS permissions, and direct PDF saving to `Downloads/`.
- **Automated Tests (50 Total):**
  - **31 JUnit 5 tests** (`mvn test`) for Desktop DAOs, scoring, validation, and PDF export.
  - **10 Python unit tests** (`python -m unittest discover -s pipeline/tests -v`) for the Facebook batch ingester & geocoder.
  - **9 Node.js tests** (`node --test web/tests/pwa.test.mjs`) for the Web PWA & offline Service Worker.

---

## Quick Panelist Q&A Cheat Sheet

| Likely Question | Concise Answer |
| :--- | :--- |
| **Why SQLite + PostgreSQL?** | SQLite gives zero-config offline speed on Desktop; PostgreSQL gives ACID compliance, relational integrity across 8 tables, and Row Level Security (RLS) in the cloud. |
| **How do you prevent users from vandalizing verified data?** | PostgreSQL RLS (`003_supabase_auth_and_rls.sql`) blocks `anon` writes, scopes user writes to `auth.uid()`, and prevents regular users from editing `VERIFIED` rows. New submissions default to `PENDING`. |
| **Is the Supabase API key safe inside the app?** | Yes. Desktop, Web, and Android strictly reject secret/service-role keys and only use the public `SUPABASE_PUBLISHABLE_KEY`, which is protected server-side by RLS. |
| **Where did your 270+ venues come from?** | Collected from verified Philippine community posts with SHA-256 provenance (`source_posts` table) and geocoded via OpenStreetMap Nominatim. |
