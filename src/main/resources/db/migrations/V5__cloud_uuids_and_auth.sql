-- V5__cloud_uuids_and_auth.sql
-- Adds deterministic Supabase UUID tracking for fast batched sync
-- and links local SQLite user profiles with unified Supabase Auth accounts.

ALTER TABLE venues ADD COLUMN cloud_id TEXT;
ALTER TABLE restrooms ADD COLUMN cloud_id TEXT;
ALTER TABLE users ADD COLUMN cloud_auth_id TEXT;
ALTER TABLE users ADD COLUMN email TEXT;

CREATE UNIQUE INDEX IF NOT EXISTS idx_venues_cloud_id ON venues(cloud_id) WHERE cloud_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS idx_restrooms_cloud_id ON restrooms(cloud_id) WHERE cloud_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS idx_users_cloud_auth_id ON users(cloud_auth_id) WHERE cloud_auth_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS idx_users_email ON users(email) WHERE email IS NOT NULL;

CREATE TABLE IF NOT EXISTS sync_state (
    key TEXT PRIMARY KEY,
    value TEXT NOT NULL,
    updated_at TEXT NOT NULL
);
