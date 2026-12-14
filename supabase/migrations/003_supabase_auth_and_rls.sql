-- 003_supabase_auth_and_rls.sql
-- Adds unified Supabase Auth profiles, auth_user_id ownership columns,
-- pagination indexes, safe check-in RPC, and STRICT Row Level Security (RLS) lockdown.
-- Replaces all overly permissive 002_desktop_full_sync.sql write policies.
-- Safe to run repeatedly (idempotent).

-- =============================================================================
-- 1. Public member profiles synced automatically from auth.users
-- =============================================================================
create table if not exists public.profiles (
    id uuid primary key references auth.users(id) on delete cascade,
    username text unique,
    display_name text not null default 'Member',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

alter table public.profiles enable row level security;

drop policy if exists "Public read profiles" on public.profiles;
create policy "Public read profiles"
    on public.profiles for select
    to anon, authenticated
    using (true);

drop policy if exists "Users insert own profile" on public.profiles;
create policy "Users insert own profile"
    on public.profiles for insert
    to authenticated
    with check (auth.uid() = id);

drop policy if exists "Users update own profile" on public.profiles;
create policy "Users update own profile"
    on public.profiles for update
    to authenticated
    using (auth.uid() = id)
    with check (auth.uid() = id);

-- Automatically provision a profile row whenever a user signs up via Supabase Auth
create or replace function public.handle_new_auth_user()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
    meta_display text;
    meta_user text;
begin
    meta_display := coalesce(
        nullif(trim(new.raw_user_meta_data ->> 'display_name'), ''),
        split_part(coalesce(new.email, 'member'), '@', 1)
    );
    meta_user := coalesce(
        nullif(trim(new.raw_user_meta_data ->> 'username'), ''),
        lower(regexp_replace(split_part(coalesce(new.email, new.id::text), '@', 1), '[^a-z0-9_.-]', '_', 'g'))
    );
    insert into public.profiles (id, username, display_name)
    values (new.id, meta_user, meta_display)
    on conflict (id) do update
        set display_name = excluded.display_name,
            updated_at = now();
    return new;
exception
    when unique_violation then
        insert into public.profiles (id, username, display_name)
        values (new.id, meta_user || '_' || substr(new.id::text, 1, 6), meta_display)
        on conflict (id) do nothing;
        return new;
end;
$$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
    after insert on auth.users
    for each row execute procedure public.handle_new_auth_user();

-- =============================================================================
-- 2. Ownership linkage columns & pagination indexes
-- =============================================================================
alter table public.venues add column if not exists auth_user_id uuid references auth.users(id) on delete set null;
alter table public.restrooms add column if not exists auth_user_id uuid references auth.users(id) on delete set null;
alter table public.reviews add column if not exists auth_user_id uuid references auth.users(id) on delete set null;
alter table public.status_reports add column if not exists auth_user_id uuid references auth.users(id) on delete set null;
alter table public.user_favorites add column if not exists auth_user_id uuid references auth.users(id) on delete set null;
alter table public.audit_logs add column if not exists auth_user_id uuid references auth.users(id) on delete set null;

create index if not exists idx_venues_auth_user_id on public.venues (auth_user_id);
create index if not exists idx_restrooms_auth_user_id on public.restrooms (auth_user_id);
create index if not exists idx_reviews_auth_user_id on public.reviews (auth_user_id);
create index if not exists idx_status_reports_auth_user_id on public.status_reports (auth_user_id);
create index if not exists idx_user_favorites_auth_user_id on public.user_favorites (auth_user_id);
create index if not exists idx_audit_logs_auth_user_id on public.audit_logs (auth_user_id);

-- Deterministic descending pagination indexes for PostgREST Range queries
create index if not exists idx_restrooms_created_at_id on public.restrooms (created_at desc, id desc);
create index if not exists idx_reviews_created_at_id on public.reviews (created_at desc, id desc);
create index if not exists idx_status_reports_created_at_id on public.status_reports (created_at desc, id desc);
create index if not exists idx_source_posts_ingested_at_id on public.source_posts (ingested_at desc, id desc);
create index if not exists idx_user_favorites_auth_created on public.user_favorites (auth_user_id, created_at desc, restroom_id desc);

-- =============================================================================
-- 3. Ensure RLS is enabled on ALL public tables
-- =============================================================================
alter table public.venues enable row level security;
alter table public.restrooms enable row level security;
alter table public.source_posts enable row level security;
alter table public.reviews enable row level security;
alter table public.status_reports enable row level security;
alter table public.user_favorites enable row level security;
alter table public.audit_logs enable row level security;

-- =============================================================================
-- 4. DROP ALL overly permissive write/read policies from 002_desktop_full_sync.sql
-- =============================================================================
drop policy if exists "Desktop insert venues" on public.venues;
drop policy if exists "Desktop update venues" on public.venues;
drop policy if exists "Authenticated insert venues" on public.venues;
drop policy if exists "Authenticated update venues" on public.venues;
drop policy if exists "Authenticated update own unverified venues" on public.venues;

drop policy if exists "Desktop insert restrooms" on public.restrooms;
drop policy if exists "Desktop update restrooms" on public.restrooms;
drop policy if exists "Authenticated insert restrooms" on public.restrooms;
drop policy if exists "Authenticated update restrooms" on public.restrooms;
drop policy if exists "Authenticated update own unverified restrooms" on public.restrooms;
drop policy if exists "Authenticated delete own unverified restrooms" on public.restrooms;

drop policy if exists "Desktop insert reviews" on public.reviews;
drop policy if exists "Desktop update reviews" on public.reviews;
drop policy if exists "Authenticated insert reviews" on public.reviews;
drop policy if exists "Authenticated update own reviews" on public.reviews;
drop policy if exists "Authenticated delete own reviews" on public.reviews;

drop policy if exists "Desktop insert status_reports" on public.status_reports;
drop policy if exists "Desktop update status_reports" on public.status_reports;
drop policy if exists "Authenticated insert status_reports" on public.status_reports;
drop policy if exists "Authenticated update own status_reports" on public.status_reports;
drop policy if exists "Authenticated delete own status_reports" on public.status_reports;

drop policy if exists "Public read user_favorites" on public.user_favorites;
drop policy if exists "Desktop insert user_favorites" on public.user_favorites;
drop policy if exists "Desktop delete user_favorites" on public.user_favorites;
drop policy if exists "Authenticated read own user_favorites" on public.user_favorites;
drop policy if exists "Authenticated insert user_favorites" on public.user_favorites;
drop policy if exists "Authenticated update own user_favorites" on public.user_favorites;
drop policy if exists "Authenticated delete user_favorites" on public.user_favorites;

drop policy if exists "Public read audit_logs" on public.audit_logs;
drop policy if exists "Desktop insert audit_logs" on public.audit_logs;
drop policy if exists "Authenticated read own audit_logs" on public.audit_logs;
drop policy if exists "Authenticated insert own audit_logs" on public.audit_logs;

-- =============================================================================
-- 5. STRICT RLS LOCKDOWN POLICIES
--    - anon (publishable key): SELECT-only on public directory/review data.
--    - authenticated: INSERT/UPDATE/DELETE strictly scoped to auth.uid() = auth_user_id.
--    - VERIFIED restrooms & venues: immutable to regular/unauthenticated users
--      (only service_role / SUPABASE_SECRET_KEY ingestion or moderation bypasses RLS).
-- =============================================================================

-- Public read-only SELECT policies for public restroom directory & review data
drop policy if exists "Public read venues" on public.venues;
create policy "Public read venues"
    on public.venues for select
    to anon, authenticated
    using (true);

drop policy if exists "Public read restrooms" on public.restrooms;
create policy "Public read restrooms"
    on public.restrooms for select
    to anon, authenticated
    using (true);

drop policy if exists "Public read source_posts" on public.source_posts;
create policy "Public read source_posts"
    on public.source_posts for select
    to anon, authenticated
    using (true);

drop policy if exists "Public read reviews" on public.reviews;
create policy "Public read reviews"
    on public.reviews for select
    to anon, authenticated
    using (true);

drop policy if exists "Public read status_reports" on public.status_reports;
create policy "Public read status_reports"
    on public.status_reports for select
    to anon, authenticated
    using (true);

-- VENUES: Authenticated users can create new venues they own; cannot overwrite verified venues
create policy "Authenticated insert venues"
    on public.venues for insert
    to authenticated
    with check (
        auth.uid() is not null
        and auth.uid() = auth_user_id
    );

create policy "Authenticated update own unverified venues"
    on public.venues for update
    to authenticated
    using (
        auth.uid() = auth_user_id
        and not exists (
            select 1
            from public.restrooms r
            where r.venue_id = public.venues.id
              and r.verification_status = 'VERIFIED'
        )
    )
    with check (
        auth.uid() = auth_user_id
    );

-- RESTROOMS: Authenticated users can submit new unverified restrooms (PENDING/NEEDS_RECHECK)
-- and edit/delete ONLY their own non-VERIFIED rows. VERIFIED rows cannot be overwritten by regular users.
create policy "Authenticated insert restrooms"
    on public.restrooms for insert
    to authenticated
    with check (
        auth.uid() is not null
        and auth.uid() = auth_user_id
        and verification_status in ('PENDING', 'NEEDS_RECHECK')
    );

create policy "Authenticated update own unverified restrooms"
    on public.restrooms for update
    to authenticated
    using (
        auth.uid() = auth_user_id
        and verification_status <> 'VERIFIED'
    )
    with check (
        auth.uid() = auth_user_id
        and verification_status in ('PENDING', 'NEEDS_RECHECK')
    );

create policy "Authenticated delete own unverified restrooms"
    on public.restrooms for delete
    to authenticated
    using (
        auth.uid() = auth_user_id
        and verification_status <> 'VERIFIED'
    );

-- REVIEWS: Strict owner-only INSERT, UPDATE, DELETE
create policy "Authenticated insert reviews"
    on public.reviews for insert
    to authenticated
    with check (auth.uid() = auth_user_id);

create policy "Authenticated update own reviews"
    on public.reviews for update
    to authenticated
    using (auth.uid() = auth_user_id)
    with check (auth.uid() = auth_user_id);

create policy "Authenticated delete own reviews"
    on public.reviews for delete
    to authenticated
    using (auth.uid() = auth_user_id);

-- STATUS REPORTS: Strict owner-only INSERT, UPDATE, DELETE
create policy "Authenticated insert status_reports"
    on public.status_reports for insert
    to authenticated
    with check (auth.uid() = auth_user_id);

create policy "Authenticated update own status_reports"
    on public.status_reports for update
    to authenticated
    using (auth.uid() = auth_user_id)
    with check (auth.uid() = auth_user_id);

create policy "Authenticated delete own status_reports"
    on public.status_reports for delete
    to authenticated
    using (auth.uid() = auth_user_id);

-- USER FAVORITES: Private per authenticated user (SELECT, INSERT, UPDATE, DELETE)
create policy "Authenticated read own user_favorites"
    on public.user_favorites for select
    to authenticated
    using (auth.uid() = auth_user_id);

create policy "Authenticated insert user_favorites"
    on public.user_favorites for insert
    to authenticated
    with check (auth.uid() = auth_user_id);

create policy "Authenticated update own user_favorites"
    on public.user_favorites for update
    to authenticated
    using (auth.uid() = auth_user_id)
    with check (auth.uid() = auth_user_id);

create policy "Authenticated delete user_favorites"
    on public.user_favorites for delete
    to authenticated
    using (auth.uid() = auth_user_id);

-- AUDIT LOGS: Authenticated users can read & append only their own audit rows (immutable)
create policy "Authenticated read own audit_logs"
    on public.audit_logs for select
    to authenticated
    using (auth.uid() = auth_user_id);

create policy "Authenticated insert own audit_logs"
    on public.audit_logs for insert
    to authenticated
    with check (auth.uid() = auth_user_id);

-- =============================================================================
-- 6. Safe "Still Working" Freshness Check-In RPC for Authenticated Members
--    Allows refreshing last_verified_at / last_reported_at without granting
--    direct UPDATE permission on VERIFIED restroom attributes.
-- =============================================================================
create or replace function public.confirm_restroom_working(p_restroom_id uuid)
returns timestamptz
language plpgsql
security definer
set search_path = public
as $$
declare
    v_now timestamptz := now();
begin
    if auth.uid() is null then
        raise exception 'Authentication required to confirm restroom status.'
            using errcode = '42501';
    end if;

    update public.restrooms
    set last_verified_at = v_now,
        last_reported_at = v_now,
        verification_status = case
            when verification_status = 'NEEDS_RECHECK' then 'VERIFIED'
            else verification_status
        end
    where id = p_restroom_id
      and verification_status <> 'ARCHIVED';

    if not found then
        raise exception 'Restroom not found or archived.'
            using errcode = 'P0002';
    end if;

    return v_now;
end;
$$;

revoke all on function public.confirm_restroom_working(uuid) from public;
revoke all on function public.confirm_restroom_working(uuid) from anon;
grant execute on function public.confirm_restroom_working(uuid) to authenticated;
