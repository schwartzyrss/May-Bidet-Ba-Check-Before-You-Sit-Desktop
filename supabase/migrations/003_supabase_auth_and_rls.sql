-- 003_supabase_auth_and_rls.sql
-- Adds unified Supabase Auth profiles and optional auth_user_id ownership columns
-- so Member accounts seamlessly roam across JavaFX Desktop and Mobile Web PWA.
-- Safe to run repeatedly (idempotent).

-- 1. Public member profiles synced automatically from auth.users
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
    using (true);

drop policy if exists "Users insert own profile" on public.profiles;
create policy "Users insert own profile"
    on public.profiles for insert
    with check (auth.uid() = id);

drop policy if exists "Users update own profile" on public.profiles;
create policy "Users update own profile"
    on public.profiles for update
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

-- 2. Optional ownership linkage on community tables (nullable to preserve existing verified & demo rows)
alter table public.restrooms add column if not exists auth_user_id uuid references auth.users(id) on delete set null;
alter table public.reviews add column if not exists auth_user_id uuid references auth.users(id) on delete set null;
alter table public.status_reports add column if not exists auth_user_id uuid references auth.users(id) on delete set null;
alter table public.user_favorites add column if not exists auth_user_id uuid references auth.users(id) on delete set null;

create index if not exists idx_reviews_auth_user_id on public.reviews (auth_user_id);
create index if not exists idx_status_reports_auth_user_id on public.status_reports (auth_user_id);
create index if not exists idx_user_favorites_auth_user_id on public.user_favorites (auth_user_id);

-- 3. Ownership-aware delete policies for authenticated members (backward-compatible with 002 policies)
drop policy if exists "Authenticated delete own reviews" on public.reviews;
create policy "Authenticated delete own reviews"
    on public.reviews for delete
    using (auth.uid() = auth_user_id);

drop policy if exists "Authenticated delete own status_reports" on public.status_reports;
create policy "Authenticated delete own status_reports"
    on public.status_reports for delete
    using (auth.uid() = auth_user_id);

-- 4. OPTIONAL STRICT-AUTH PRODUCTION LOCKDOWN (uncomment and run when retiring demo/offline writes):
-- drop policy if exists "Desktop insert venues" on public.venues;
-- create policy "Authenticated insert venues" on public.venues for insert with check (auth.role() = 'authenticated');
-- drop policy if exists "Desktop update venues" on public.venues;
-- create policy "Authenticated update venues" on public.venues for update using (auth.role() = 'authenticated') with check (auth.role() = 'authenticated');
-- drop policy if exists "Desktop insert restrooms" on public.restrooms;
-- create policy "Authenticated insert restrooms" on public.restrooms for insert with check (auth.role() = 'authenticated');
-- drop policy if exists "Desktop update restrooms" on public.restrooms;
-- create policy "Authenticated update restrooms" on public.restrooms for update using (auth.role() = 'authenticated') with check (auth.role() = 'authenticated');
-- drop policy if exists "Desktop insert reviews" on public.reviews;
-- create policy "Authenticated insert reviews" on public.reviews for insert with check (auth.uid() = auth_user_id);
-- drop policy if exists "Desktop insert status_reports" on public.status_reports;
-- create policy "Authenticated insert status_reports" on public.status_reports for insert with check (auth.uid() = auth_user_id);
-- drop policy if exists "Desktop insert user_favorites" on public.user_favorites;
-- create policy "Authenticated insert user_favorites" on public.user_favorites for insert with check (auth.uid() = auth_user_id);
-- drop policy if exists "Desktop delete user_favorites" on public.user_favorites;
-- create policy "Authenticated delete user_favorites" on public.user_favorites for delete using (auth.uid() = auth_user_id);
