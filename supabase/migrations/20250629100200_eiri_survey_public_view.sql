-- Hardening: public survey view without proprietary json_metadata / sensor arrays.
-- Apply when Web UI server is deployed and no longer reads survey directly from browser.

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

-- Uncomment after Web UI uses service role + sanitized API only:
-- revoke select on public.survey from anon, authenticated;
-- grant select on public.survey to service_role;
