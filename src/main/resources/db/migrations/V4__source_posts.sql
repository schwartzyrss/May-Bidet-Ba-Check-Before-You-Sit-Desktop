-- 8. Verified source post provenance (synced from Supabase public.source_posts / ingestion pipeline)
CREATE TABLE IF NOT EXISTS source_posts (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    post_hash TEXT NOT NULL UNIQUE,
    restroom_id INTEGER REFERENCES restrooms(id) ON DELETE SET NULL,
    source_url TEXT,
    post_date TEXT,
    raw_text TEXT NOT NULL,
    extraction_confidence TEXT NOT NULL DEFAULT 'MEDIUM'
        CHECK (extraction_confidence IN ('HIGH', 'MEDIUM', 'LOW')),
    needs_manual_review INTEGER NOT NULL DEFAULT 0,
    ingested_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_source_posts_restroom ON source_posts(restroom_id);
CREATE INDEX IF NOT EXISTS idx_source_posts_review ON source_posts(needs_manual_review);
