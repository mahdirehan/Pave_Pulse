-- Remove the server-side eIRI re-processing / re-calibration stack.
--
-- IRI is no longer re-calculated on the server. The frontend now reads base IRI
-- readings (see survey_iri_readings below) and re-aggregates to a user-chosen
-- reporting interval entirely client-side. This migration is idempotent and safe
-- to apply to the live cloud project.

-- The public view references the reprocessing columns, so drop it before the
-- columns/tables and recreate it clean at the end.
drop view if exists public.survey_public;

-- Reprocessing result + config tables (child tables first for clarity; cascade
-- also clears the survey.canonical_iri_run_id FK constraint).
drop table if exists public.survey_eiri_segments_reprocessed cascade;
drop table if exists public.survey_eiri_segments cascade;
drop table if exists public.iri_processing_runs cascade;
drop table if exists public.iri_processing_profiles cascade;
drop table if exists public.survey_sensor_archives cascade;

-- Reprocessing enums.
drop type if exists public.iri_run_status;
drop type if exists public.iri_replay_quality;

-- Reprocessing-only columns on survey.
alter table public.survey
  drop column if exists canonical_iri_run_id,
  drop column if exists eiri_segments_materialized;

-- Private sensor bucket (full-replay input) is no longer used.
delete from storage.objects where bucket_id = 'survey-sensor-private';
delete from storage.buckets where id = 'survey-sensor-private';
drop policy if exists survey_sensor_private_no_select on storage.objects;
drop policy if exists survey_sensor_private_service_all on storage.objects;

-- Recreate the sanitized public survey view WITHOUT the reprocessing columns.
create or replace view public.survey_public as
select
  id,
  client_survey_id,
  survey_name,
  survey_date,
  project_id,
  device_id,
  surveyor_id,
  average_iri,
  max_iri,
  average_speed,
  max_speed,
  distance_km,
  duration_seconds,
  intervals_count,
  start_latitude,
  start_longitude,
  end_latitude,
  end_longitude,
  status,
  pci_score,
  area_scanned,
  data_points,
  start_time,
  end_time
from public.survey;

grant select on public.survey_public to anon, authenticated;

comment on view public.survey_public is
  'Web UI reads survey summary fields here (no json_metadata); use survey_iri_readings for per-reading IRI, survey_images/survey_videos for media.';

-- Sanitized per-reading IRI view for browser-side interval re-aggregation.
-- Derived from survey.json_metadata->'iriReadings' (written by the mobile app);
-- exposes only computed IRI results, never raw acceleration arrays.
create or replace view public.survey_iri_readings as
select
  s.id as survey_id,
  r.id as segment_index,
  r."distanceKm" as distance_km,
  r."windowDistanceMeters" as window_distance_m,
  r."eIRI" as e_iri,
  r.latitude,
  r.longitude,
  r."speedKmh" as speed_kmh
from public.survey s
cross join lateral jsonb_to_recordset(
  coalesce(s.json_metadata -> 'iriReadings', '[]'::jsonb)
) as r(
  id integer,
  "distanceKm" double precision,
  "windowDistanceMeters" double precision,
  "eIRI" double precision,
  latitude double precision,
  longitude double precision,
  "speedKmh" double precision
);

grant select on public.survey_iri_readings to authenticated;

comment on view public.survey_iri_readings is
  'One row per IRI reading (no raw sensor arrays); frontend re-aggregates these to a user-chosen reporting interval client-side.';
