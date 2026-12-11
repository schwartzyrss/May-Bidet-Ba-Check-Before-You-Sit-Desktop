-- 0. Migration tracking
CREATE TABLE IF NOT EXISTS schema_migrations (
    version TEXT PRIMARY KEY,
    applied_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 1. User accounts & roles
CREATE TABLE IF NOT EXISTS users (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    display_name TEXT NOT NULL,
    role TEXT NOT NULL CHECK (role IN ('VIEWER', 'CONTRIBUTOR', 'MODERATOR', 'ADMIN')),
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 2. Parent locations (Malls, Gas Stations, Campuses, Cafes)
CREATE TABLE IF NOT EXISTS venues (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    category TEXT NOT NULL,
    city_municipality TEXT NOT NULL,
    province_region TEXT NOT NULL,
    address_notes TEXT,
    latitude REAL,
    longitude REAL,
    UNIQUE(name, city_municipality)
);

-- 3. Specific Comfort Rooms inside a venue
CREATE TABLE IF NOT EXISTS restrooms (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    venue_id INTEGER NOT NULL REFERENCES venues(id) ON DELETE CASCADE,
    building_wing TEXT,
    floor_level TEXT NOT NULL,
    landmark_hint TEXT NOT NULL,
    gender_access TEXT NOT NULL CHECK (gender_access IN ('MALE', 'FEMALE', 'BOTH_SEPARATE', 'ALL_GENDER', 'PWD_ONLY')),
    bidet_status TEXT NOT NULL CHECK (bidet_status IN ('WORKING', 'WEAK_PRESSURE', 'BROKEN', 'NONE', 'PAY_LOUNGE_ONLY')),
    bidet_type TEXT CHECK (bidet_type IN ('STAINLESS_SPRAY', 'PLASTIC_SPRAY', 'JAPANESE_WASHLET', 'INTEGRATED', 'NONE')),
    access_fee_php REAL NOT NULL DEFAULT 0.0,
    has_tissue INTEGER NOT NULL DEFAULT 0,
    has_soap INTEGER NOT NULL DEFAULT 0,
    has_working_lock INTEGER NOT NULL DEFAULT 1,
    has_aircon INTEGER NOT NULL DEFAULT 0,
    is_pwd_accessible INTEGER NOT NULL DEFAULT 0,
    photo_path TEXT,
    verification_status TEXT NOT NULL DEFAULT 'PENDING' CHECK (verification_status IN ('PENDING', 'VERIFIED', 'NEEDS_RECHECK', 'ARCHIVED')),
    last_verified_at TEXT,
    created_by INTEGER REFERENCES users(id),
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 4. Community field reviews (core May Bidet Ba? metrics)
CREATE TABLE IF NOT EXISTS reviews (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    restroom_id INTEGER NOT NULL REFERENCES restrooms(id) ON DELETE CASCADE,
    user_id INTEGER REFERENCES users(id),
    water_pressure_rating INTEGER CHECK (water_pressure_rating BETWEEN 0 AND 5),
    cleanliness_rating INTEGER NOT NULL CHECK (cleanliness_rating BETWEEN 1 AND 5),
    poopability_rating INTEGER NOT NULL CHECK (poopability_rating BETWEEN 1 AND 5),
    crowd_level TEXT NOT NULL CHECK (crowd_level IN ('QUIET', 'MODERATE', 'BUSY')),
    field_notes TEXT NOT NULL,
    visited_date TEXT NOT NULL,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 5. Quick status flags ("Bidet broken", "Removed", "Now charges 10 PHP")
CREATE TABLE IF NOT EXISTS status_reports (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    restroom_id INTEGER NOT NULL REFERENCES restrooms(id) ON DELETE CASCADE,
    reported_by INTEGER REFERENCES users(id),
    issue_type TEXT NOT NULL CHECK (issue_type IN ('BIDET_BROKEN', 'NO_WATER', 'FEE_CHANGED', 'CLOSED_RENOVATION', 'FIXED_WORKING')),
    details TEXT,
    status TEXT NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'RESOLVED', 'DISMISSED')),
    resolved_by INTEGER REFERENCES users(id),
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 6. Moderation & export audit trail
CREATE TABLE IF NOT EXISTS audit_logs (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    actor_id INTEGER REFERENCES users(id),
    action TEXT NOT NULL,
    target_table TEXT NOT NULL,
    target_id INTEGER NOT NULL,
    summary TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
