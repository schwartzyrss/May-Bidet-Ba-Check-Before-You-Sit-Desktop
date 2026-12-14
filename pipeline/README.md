# May Bidet Ba? Verified Ingestion Pipeline (Facebook -> Supabase)

Reproducible data ingestion pipeline from public posts on `https://www.facebook.com/maybidetba` into Supabase (PostgreSQL) with strict zero-fabrication, provenance, secret hygiene, and idempotency guarantees.

## Setup

1. Install Python dependencies (Python 3.11+):
   ```powershell
   python -m pip install -r pipeline/requirements.txt
   ```
2. Apply all three Supabase PostgreSQL schema & RLS migrations in your Supabase SQL Editor or CLI:
   - `supabase/migrations/001_maybidetba_schema.sql`
   - `supabase/migrations/002_desktop_full_sync.sql`
   - `supabase/migrations/003_supabase_auth_and_rls.sql` *(enforces strict production RLS lockdown, verified-row immutability, pagination indexes, and `confirm_restroom_working` RPC)*
3. Copy `.env.example` to `.env` (never commit `.env`) and fill in:
   - `SUPABASE_URL`
   - `SUPABASE_SECRET_KEY` (`sb_secret_...` — **server ingestion scripts only**, bypasses strict RLS)
   - `SUPABASE_PUBLISHABLE_KEY` (`sb_publishable_...` — **read-only anon + JWT-authenticated client access**; `pipeline/client_query_example.py` demonstrates `Range` pagination + `order=created_at.desc,id.desc`)

## Running the Pipeline

### One-Command Activation & SQLite Sync
To verify your Supabase schema, push local SQLite data (`data/maybidetba.db`), and ingest any raw dumps in `./data/raw/`:
```powershell
.\scripts\activate_live.ps1
```
Or push local SQLite records directly:
```powershell
python -m pipeline.push_sqlite_to_supabase
```

### Ingest Verified Photo-Card Batches & Geocode Philippine Venues
Verified community photo-card JSONL batches live in `data/raw/facebook_photos_batch_01..04.jsonl`. To idempotently upsert a batch into both live Supabase and local SQLite:
```powershell
python -m pipeline.ingest_verified_batch --batch data/raw/facebook_photos_batch_04.jsonl
```
To politely geocode Philippine venues missing GPS coordinates via OpenStreetMap Nominatim (rate-limited at 1 req/sec with zero fabrication):
```powershell
python -m pipeline.geocode_venues
# Or target a specific province:
python -m pipeline.geocode_venues --province Batangas
```

### End-to-End Orchestrator
```powershell
python -m pipeline.run_pipeline --dry-run
```
Remove `--dry-run` to upsert into your live Supabase database.

### Running Individual Stages

1. **Stage 1 — Collect Raw Posts (`./data/raw/posts_raw.jsonl`)**
   ```powershell
   python -m pipeline.collect_posts
   ```
   - Checks `./data/raw/` first for local dumps (`.html`, `.json`, `.jsonl`, `.csv`, `.txt`).
   - If none exist, attempts a polite, rate-limited public fetch of `https://www.facebook.com/maybidetba`.
   - If Facebook serves a login wall, rate limit, or CAPTCHA, Stage 1 stops cleanly and prints manual export instructions. Once you drop local dump files into `./data/raw/`, re-run with `--offline-only`.

2. **Stage 2 — Parse Taglish/English & Filter Noise (`./data/processed/`)**
   ```powershell
   python -m pipeline.parse_posts
   ```
   - Outputs `./data/processed/locations_normalized.json` and `./data/processed/skipped_posts.json`.

3. **Stage 4 — Idempotent Supabase Upsert**
   ```powershell
   python -m pipeline.seed_supabase --dry-run
   python -m pipeline.seed_supabase
   ```
   - Safely upserts `venues`, `restrooms`, and `source_posts` on their unique constraints without creating duplicates, while preserving multiple dated reports per restroom.

## Tests
```powershell
python -m unittest discover -s pipeline/tests -v
```
