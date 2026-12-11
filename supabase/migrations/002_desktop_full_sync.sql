-- 002_desktop_full_sync.sql
-- Extends 001_maybidetba_schema.sql so the May Bidet Ba? Desktop app can perform
-- full two-way sync and automatically persist all upcoming progress to Supabase
-- using SUPABASE_PUBLISHABLE_KEY (no secret key in desktop client).
-- Safe to run repeatedly on an existing database (all statements are idempotent).

create extension if not exists pgcrypto;

-- 1. Extend public.restrooms with desktop-specific metadata columns (idempotent)
alter table public.restrooms add column if not exists building_wing text;
alter table public.restrooms add column if not exists floor_level text;
alter table public.restrooms add column if not exists landmark_hint text;
alter table public.restrooms add column if not exists bidet_type text default 'NONE';
alter table public.restrooms add column if not exists has_working_lock boolean default true;
alter table public.restrooms add column if not exists has_aircon boolean default false;
alter table public.restrooms add column if not exists is_pwd_accessible boolean default false;
alter table public.restrooms add column if not exists verification_status text not null default 'VERIFIED'
    check (verification_status in ('PENDING','VERIFIED','NEEDS_RECHECK','ARCHIVED'));
alter table public.restrooms add column if not exists last_verified_at timestamptz;

-- 2. Community field reviews (linked to public.restrooms)
create table if not exists public.reviews (
    id uuid primary key default gen_random_uuid(),
    review_key text unique not null,
    restroom_id uuid not null references public.restrooms(id) on delete cascade,
    reviewer_username text,
    reviewer_name text not null default 'Anonymous',
    water_pressure_rating integer check (water_pressure_rating between 0 and 5),
    cleanliness_rating integer not null check (cleanliness_rating between 1 and 5),
    poopability_rating integer not null check (poopability_rating between 1 and 5),
    crowd_level text not null default 'MODERATE'
        check (crowd_level in ('QUIET','MODERATE','BUSY')),
    field_notes text not null,
    visited_date text not null,
    created_at timestamptz not null default now()
);

-- 3. Live status reports / issue flags
create table if not exists public.status_reports (
    id uuid primary key default gen_random_uuid(),
    report_key text unique not null,
    restroom_id uuid not null references public.restrooms(id) on delete cascade,
    reporter_username text,
    reporter_name text not null default 'Anonymous',
    issue_type text not null
        check (issue_type in ('BIDET_BROKEN','NO_WATER','FEE_CHANGED','CLOSED_RENOVATION','FIXED_WORKING')),
    details text,
    status text not null default 'OPEN'
        check (status in ('OPEN','RESOLVED','DISMISSED')),
    created_at timestamptz not null default now()
);

-- 4. Per-user bookmarked/favorite restrooms
create table if not exists public.user_favorites (
    username text not null,
    restroom_id uuid not null references public.restrooms(id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (username, restroom_id)
);

-- 5. System audit trail
create table if not exists public.audit_logs (
    id uuid primary key default gen_random_uuid(),
    log_key text unique not null,
    actor_name text not null default 'SYSTEM',
    action text not null,
    target_table text not null,
    target_ref text,
    summary text,
    created_at timestamptz not null default now()
);

-- Indexes
create index if not exists idx_reviews_restroom_id on public.reviews (restroom_id);
create index if not exists idx_status_reports_restroom_id on public.status_reports (restroom_id);
create index if not exists idx_status_reports_status on public.status_reports (status);
create index if not exists idx_user_favorites_username on public.user_favorites (username);
create index if not exists idx_audit_logs_created_at on public.audit_logs (created_at desc);

-- Enable Row Level Security on all new tables
alter table public.reviews enable row level security;
alter table public.status_reports enable row level security;
alter table public.user_favorites enable row level security;
alter table public.audit_logs enable row level security;

-- Desktop Full-Sync RLS Policies (allows desktop app using SUPABASE_PUBLISHABLE_KEY to read & save progress)
-- Venues
drop policy if exists "Desktop insert venues" on public.venues;
create policy "Desktop insert venues" on public.venues for insert with check (true);
drop policy if exists "Desktop update venues" on public.venues;
create policy "Desktop update venues" on public.venues for update using (true) with check (true);

-- Restrooms
drop policy if exists "Desktop insert restrooms" on public.restrooms;
create policy "Desktop insert restrooms" on public.restrooms for insert with check (true);
drop policy if exists "Desktop update restrooms" on public.restrooms;
create policy "Desktop update restrooms" on public.restrooms for update using (true) with check (true);

-- Reviews
drop policy if exists "Public read reviews" on public.reviews;
create policy "Public read reviews" on public.reviews for select using (true);
drop policy if exists "Desktop insert reviews" on public.reviews;
create policy "Desktop insert reviews" on public.reviews for insert with check (true);
drop policy if exists "Desktop update reviews" on public.reviews;
create policy "Desktop update reviews" on public.reviews for update using (true) with check (true);

-- Status Reports
drop policy if exists "Public read status_reports" on public.status_reports;
create policy "Public read status_reports" on public.status_reports for select using (true);
drop policy if exists "Desktop insert status_reports" on public.status_reports;
create policy "Desktop insert status_reports" on public.status_reports for insert with check (true);
drop policy if exists "Desktop update status_reports" on public.status_reports;
create policy "Desktop update status_reports" on public.status_reports for update using (true) with check (true);

-- User Favorites
drop policy if exists "Public read user_favorites" on public.user_favorites;
create policy "Public read user_favorites" on public.user_favorites for select using (true);
drop policy if exists "Desktop insert user_favorites" on public.user_favorites;
create policy "Desktop insert user_favorites" on public.user_favorites for insert with check (true);
drop policy if exists "Desktop delete user_favorites" on public.user_favorites;
create policy "Desktop delete user_favorites" on public.user_favorites for delete using (true);

-- Audit Logs
drop policy if exists "Public read audit_logs" on public.audit_logs;
create policy "Public read audit_logs" on public.audit_logs for select using (true);
drop policy if exists "Desktop insert audit_logs" on public.audit_logs;
create policy "Desktop insert audit_logs" on public.audit_logs for insert with check (true);
