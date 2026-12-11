-- 001_maybidetba_schema.sql
-- Normalized PostgreSQL schema with Row Level Security (RLS) for May Bidet Ba?
-- Ingestion writes use SUPABASE_SECRET_KEY (server-side, bypasses RLS).
-- Client/desktop app reads use SUPABASE_PUBLISHABLE_KEY (public read-only policies).

create extension if not exists pgcrypto;

-- Shared trigger function to automatically maintain updated_at timestamps
create or replace function public.set_updated_at()
returns trigger
language plpgsql
as $$
begin
    new.updated_at = now();
    return new;
end;
$$;

create table if not exists public.venues (
    id uuid primary key default gen_random_uuid(),
    canonical_key text unique not null,
    name text not null,
    category text not null default 'OTHER'
        check (category in ('MALL','GAS_STATION','CAFE','RESTAURANT','HOTEL','HOSPITAL','TERMINAL','OFFICE','OTHER')),
    branch text,
    city text,
    province_or_region text,
    address text,
    latitude double precision,
    longitude double precision,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table if not exists public.restrooms (
    id uuid primary key default gen_random_uuid(),
    venue_id uuid not null references public.venues(id) on delete cascade,
    location_detail text not null,
    gender_access text not null default 'UNKNOWN'
        check (gender_access in ('MALE','FEMALE','ALL_GENDER','PWD','UNKNOWN')),
    bidet_status text not null default 'UNKNOWN'
        check (bidet_status in ('YES','NO','BROKEN','TABO_ONLY','PARTIAL','UNKNOWN')),
    water_pressure text not null default 'UNKNOWN'
        check (water_pressure in ('STRONG','MODERATE','WEAK','UNKNOWN')),
    has_tissue boolean,
    has_soap boolean,
    has_hand_dryer boolean,
    is_paid boolean,
    fee_php numeric(6,2),
    cleanliness_note text,
    last_reported_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (venue_id, location_detail, gender_access)
);

create table if not exists public.source_posts (
    id uuid primary key default gen_random_uuid(),
    post_hash text unique not null,
    restroom_id uuid references public.restrooms(id) on delete set null,
    source_url text,
    post_date timestamptz,
    raw_text text not null,
    extraction_confidence text not null default 'MEDIUM'
        check (extraction_confidence in ('HIGH','MEDIUM','LOW')),
    needs_manual_review boolean not null default false,
    ingested_at timestamptz not null default now()
);

-- Indexes
create index if not exists idx_venues_city on public.venues (city);
create index if not exists idx_restrooms_venue_id on public.restrooms (venue_id);
create index if not exists idx_restrooms_bidet_status on public.restrooms (bidet_status);
create index if not exists idx_source_posts_restroom_id on public.source_posts (restroom_id);
create index if not exists idx_source_posts_review on public.source_posts (needs_manual_review) where needs_manual_review = true;

-- Triggers for updated_at
drop trigger if exists trg_venues_set_updated_at on public.venues;
create trigger trg_venues_set_updated_at
    before update on public.venues
    for each row
    execute function public.set_updated_at();

drop trigger if exists trg_restrooms_set_updated_at on public.restrooms;
create trigger trg_restrooms_set_updated_at
    before update on public.restrooms
    for each row
    execute function public.set_updated_at();

-- Enable Row Level Security on all tables
alter table public.venues enable row level security;
alter table public.restrooms enable row level security;
alter table public.source_posts enable row level security;

-- Public read-only access for client/desktop apps using the publishable key
drop policy if exists "Public read venues" on public.venues;
create policy "Public read venues" on public.venues for select using (true);

drop policy if exists "Public read restrooms" on public.restrooms;
create policy "Public read restrooms" on public.restrooms for select using (true);

drop policy if exists "Public read source_posts" on public.source_posts;
create policy "Public read source_posts" on public.source_posts for select using (true);

-- Writes are intentionally omitted from public policies so only server/ingestion scripts
-- using SUPABASE_SECRET_KEY (bypassing RLS) can insert/update/delete.
