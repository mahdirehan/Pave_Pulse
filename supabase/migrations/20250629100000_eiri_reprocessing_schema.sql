-- eIRI reprocessing schema

create type public.iri_run_status as enum ('pending', 'running', 'complete', 'failed');
create type public.iri_replay_quality as enum ('none', 'approximate', 'full');

create table public.iri_processing_profiles (
  id            uuid primary key default gen_random_uuid(),
  slug          text not null unique,
  label         text not null,
  description   text,
  algorithm_version text not null default 'eiri-1.3.1',
  params        jsonb not null,
  is_active     boolean not null default true,
  is_public     boolean not null default true,
  created_at    timestamptz not null default now(),
  updated_at    timestamptz not null default now()
);

create table public.iri_processing_runs (
  id                uuid primary key default gen_random_uuid(),
  survey_id         integer not null references public.survey(id) on delete cascade,
  profile_id        uuid not null references public.iri_processing_profiles(id),
  requested_by      text,
  status            public.iri_run_status not null default 'pending',
  replay_quality    public.iri_replay_quality not null,
  error_message     text,
  summary           jsonb,
  is_canonical      boolean not null default false,
  created_at        timestamptz not null default now(),
  started_at        timestamptz,
  completed_at      timestamptz
);

create index iri_processing_runs_survey_id_idx on public.iri_processing_runs(survey_id);
create unique index iri_processing_runs_one_canonical_idx
  on public.iri_processing_runs(survey_id) where is_canonical = true;

create table public.survey_eiri_segments (
  id                    bigserial primary key,
  survey_id             integer not null references public.survey(id) on delete cascade,
  segment_index         integer not null,
  recorded_at           timestamptz,
  latitude              double precision,
  longitude             double precision,
  distance_km           double precision not null,
  window_distance_m     double precision,
  speed_kmh             double precision,
  e_iri                 double precision not null,
  source                text not null default 'capture',
  unique (survey_id, segment_index, source)
);

create index survey_eiri_segments_survey_distance_idx
  on public.survey_eiri_segments(survey_id, distance_km);

create table public.survey_eiri_segments_reprocessed (
  id              bigserial primary key,
  run_id          uuid not null references public.iri_processing_runs(id) on delete cascade,
  survey_id       integer not null references public.survey(id) on delete cascade,
  segment_index   integer not null,
  latitude        double precision,
  longitude       double precision,
  distance_km     double precision not null,
  speed_kmh       double precision,
  e_iri           double precision not null,
  unique (run_id, segment_index)
);

create index survey_eiri_segments_reprocessed_run_idx
  on public.survey_eiri_segments_reprocessed(run_id);

create table public.survey_sensor_archives (
  id              uuid primary key default gen_random_uuid(),
  survey_id       integer not null references public.survey(id) on delete cascade unique,
  storage_bucket  text not null default 'survey-sensor-private',
  storage_path    text not null,
  format          text not null default 'iri_samples_v1',
  sample_count    integer,
  replay_quality  public.iri_replay_quality not null default 'none',
  uploaded_at     timestamptz not null default now()
);

alter table public.survey
  add column if not exists canonical_iri_run_id uuid
    references public.iri_processing_runs(id),
  add column if not exists eiri_segments_materialized boolean not null default false;
