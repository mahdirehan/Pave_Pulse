-- RLS deny-by-default on new eIRI tables (service role bypasses RLS)

alter table public.iri_processing_profiles enable row level security;
alter table public.survey_sensor_archives enable row level security;
alter table public.iri_processing_runs enable row level security;
alter table public.survey_eiri_segments_reprocessed enable row level security;
alter table public.survey_eiri_segments enable row level security;

revoke all on public.iri_processing_profiles from anon, authenticated;
revoke all on public.survey_sensor_archives from anon, authenticated;
revoke all on public.iri_processing_runs from anon, authenticated;
revoke all on public.survey_eiri_segments_reprocessed from anon, authenticated;
revoke all on public.survey_eiri_segments from anon, authenticated;

grant all on public.iri_processing_profiles to service_role;
grant all on public.survey_sensor_archives to service_role;
grant all on public.iri_processing_runs to service_role;
grant all on public.survey_eiri_segments_reprocessed to service_role;
grant all on public.survey_eiri_segments to service_role;

-- Sequences for bigserial tables
grant usage, select on all sequences in schema public to service_role;
