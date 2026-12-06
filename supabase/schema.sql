-- ============================================================================
--  HOPSODY - the online campaign, on Supabase
--
--  Run once, in the project's SQL Editor (paste all of it, then Run). It is
--  safe to run again: nothing is duplicated or lost.
--
--  What it makes:
--    1. game-assets, a public Storage bucket: each level's files at
--       levels/level-NN/ (the files LevelMaker writes, as the app's own
--       bundled levels have them). Public means a file can be fetched by its
--       exact path; with no read policy on storage.objects, nobody can list
--       the bucket. Only the dashboard (the project's owner) and the
--       publishing workflow, with a secret key, can upload.
--    2. public.levels, the catalogue: one row per level the game can
--       download, with the sha256 of its level.json. The game reads the
--       published rows with the publishable key; nobody can write from it.
-- ============================================================================

-- 1. The files ----------------------------------------------------------------

insert into storage.buckets (id, name, public)
values ('game-assets', 'game-assets', true)
on conflict (id) do update set public = true;

-- 2. The catalogue --------------------------------------------------------------

create table if not exists public.levels (
  -- The level's place in the campaign: 3 for Level 03.
  level_number           int primary key check (level_number > 0),
  -- As in its level.json: "level_03".
  song_id                text not null unique,
  title                  text not null,
  -- The arena it plays in, named by the game (see below).
  world_id               text not null check (world_id ~ '^[a-z][a-z0-9-]{1,31}$'),
  song_title             text not null,
  artist                 text not null,
  -- Where its files are in game-assets: "levels/level-03".
  folder                 text not null check (folder ~ '^levels/level-[0-9]{2,3}$'),
  -- The sha256 of its level.json, which lists every other file's size and sha256.
  manifest_sha256        text not null check (manifest_sha256 ~ '^[0-9a-f]{64}$'),
  -- All its files together, for the download's progress and the space it needs.
  total_bytes            bigint not null check (total_bytes > 0),
  -- Raised whenever any of its files change: games fetch only what changed.
  asset_version          int not null default 1 check (asset_version > 0),
  -- The oldest game version (versionCode) that can play it.
  minimum_client_version int not null default 1,
  -- How it opens: "complete:2" (finish Level 02), "stars:2:2" (2 stars in
  -- Level 02), "three_stars" (3 stars in any level).
  unlock                 text not null
                         check (unlock ~ '^(complete:[0-9]+|stars:[0-9]+:[1-3]|three_stars)$'),
  -- Off until its files are uploaded and checked; on, and every game sees it.
  is_published           boolean not null default false,
  published_at           timestamptz,
  updated_at             timestamptz not null default now()
);

-- Worlds are the game's to name: any short lower-case name is let in.
-- tools/pack_level.py checks it is a world the game has, and a level in a new
-- world gets the minimum_client_version of the game that brought the world.
-- (Projects made before 8.4.0 listed the first five worlds; this replaces that.)
do $$
declare c text;
begin
  for c in select conname from pg_constraint
           where conrelid = 'public.levels'::regclass and contype = 'c'
             and pg_get_constraintdef(oid) like '%world_id%'
  loop
    execute format('alter table public.levels drop constraint %I', c);
  end loop;
end $$;
alter table public.levels add constraint levels_world_id_check
  check (world_id ~ '^[a-z][a-z0-9-]{1,31}$');

alter table public.levels enable row level security;

-- The game may read published levels, and nothing else.
drop policy if exists "Published levels are public" on public.levels;
create policy "Published levels are public" on public.levels
  for select to anon, authenticated
  using (is_published);

grant usage on schema public to anon, authenticated;
grant select on table public.levels to anon, authenticated;
revoke insert, update, delete on table public.levels from anon, authenticated;

-- The publishing workflow (tools/publish_level.py) writes rows with a secret
-- key, which acts as service_role. Supabase grants it this already; stated
-- here so the workflow works whatever the project's defaults.
grant select, insert, update on table public.levels to service_role;
