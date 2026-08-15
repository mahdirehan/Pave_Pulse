-- Baseline mobile survey schema (idempotent; safe if already applied in cloud)

create table if not exists public.survey (
  id                          serial primary key,
  survey_date                 timestamptz,
  pci_score                   double precision,
  area_scanned                double precision,
  status                      text,
  project_id                  integer,
  device_id                   text,
  surveyor_id                 text,
  client_survey_id            text,
  survey_name                 text,
  average_iri                 double precision,
  max_iri                     double precision,
  average_speed               double precision,
  max_speed                   double precision,
  distance_km                 double precision,
  duration_seconds            integer,
  intervals_count             integer,
  start_latitude              double precision,
  start_longitude             double precision,
  end_latitude                double precision,
  end_longitude               double precision,
  gps_path                    jsonb,
  sensor_data                 jsonb,
  speeds                      jsonb,
  vertical_accelerations      jsonb,
  horizontal_accelerations    jsonb,
  meta_data                   jsonb,
  json_metadata               jsonb,
  data_points                 integer,
  start_time                  timestamptz,
  end_time                    timestamptz
);

create unique index if not exists survey_client_survey_id_unique_idx
  on public.survey (client_survey_id)
  where client_survey_id is not null;

create table if not exists public.survey_images (
  id              serial primary key,
  survey_id       integer not null references public.survey(id) on delete cascade,
  filename        text not null,
  storage_url     text,
  latitude        double precision,
  longitude       double precision,
  compass_heading double precision,
  captured_at     timestamptz,
  uploaded_at     timestamptz default now(),
  metadata        jsonb
);

create index if not exists survey_images_survey_id_idx
  on public.survey_images (survey_id);

create table if not exists public.survey_intervals (
  id              serial primary key,
  survey_id       integer not null references public.survey(id) on delete cascade,
  interval_index  integer not null,
  start_time      timestamptz,
  end_time        timestamptz,
  distance_km     double precision,
  average_iri     double precision,
  max_iri         double precision,
  gps_path        jsonb,
  iri_values      jsonb
);

create index if not exists survey_intervals_survey_id_idx
  on public.survey_intervals (survey_id);

-- survey-images storage bucket (public read for legacy mobile signed URLs)
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'survey-images',
  'survey-images',
  false,
  52428800,
  array['image/jpeg', 'image/png', 'image/webp']
)
on conflict (id) do update set
  file_size_limit = 52428800,
  allowed_mime_types = array['image/jpeg', 'image/png', 'image/webp'];
