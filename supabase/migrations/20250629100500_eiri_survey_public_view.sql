-- Public survey view without json_metadata or raw sensor arrays.
-- Apply when Web UI reads surveys via BFF / sanitized API only.
-- To fully lock down: uncomment REVOKE block at bottom after client migration.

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
  canonical_iri_run_id,
  eiri_segments_materialized,
  data_points,
  start_time,
  end_time
from public.survey;

grant select on public.survey_public to anon, authenticated;

-- Uncomment after all browser clients use survey_public or BFF only:
-- revoke select on public.survey from anon, authenticated;
-- grant select on public.survey to service_role;
