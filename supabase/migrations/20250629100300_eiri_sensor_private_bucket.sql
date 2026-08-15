insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'survey-sensor-private',
  'survey-sensor-private',
  false,
  524288000,
  array['application/json', 'application/x-ndjson', 'text/plain', 'application/gzip']
)
on conflict (id) do update set
  public = false,
  file_size_limit = 524288000,
  allowed_mime_types = array['application/json', 'application/x-ndjson', 'text/plain', 'application/gzip'];

drop policy if exists survey_sensor_private_no_select on storage.objects;
drop policy if exists survey_sensor_private_service_all on storage.objects;

create policy survey_sensor_private_no_select
  on storage.objects for select
  to anon, authenticated
  using (bucket_id = 'survey-sensor-private' and false);

create policy survey_sensor_private_service_all
  on storage.objects for all
  to service_role
  using (bucket_id = 'survey-sensor-private')
  with check (bucket_id = 'survey-sensor-private');
