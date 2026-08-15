-- Harden RLS for survey media reads while keeping mobile anon upload paths working

alter table public.survey enable row level security;
alter table public.survey_images enable row level security;

-- Drop legacy permissive policies if present (names may vary in cloud)
drop policy if exists "Allow all operations on survey" on public.survey;
drop policy if exists survey_public_read on public.survey;
drop policy if exists survey_mobile_insert on public.survey;
drop policy if exists survey_mobile_update on public.survey;
drop policy if exists survey_authenticated_select on public.survey;
drop policy if exists survey_images_read on public.survey_images;
drop policy if exists survey_images_insert on public.survey_images;
drop policy if exists survey_images_update on public.survey_images;
drop policy if exists survey_videos_authenticated_select on public.survey_videos;

-- Mobile app (anon/publishable key) can upsert survey rows
create policy survey_mobile_insert on public.survey
  for insert to anon, authenticated
  with check (true);

create policy survey_mobile_update on public.survey
  for update to anon, authenticated
  using (true)
  with check (true);

-- Web UI authenticated users can read surveys
create policy survey_authenticated_select on public.survey
  for select to authenticated
  using (true);

-- survey_images: mobile insert + authenticated read
create policy survey_images_insert on public.survey_images
  for insert to anon, authenticated
  with check (true);

create policy survey_images_update on public.survey_images
  for update to anon, authenticated
  using (true)
  with check (true);

create policy survey_images_read on public.survey_images
  for select to authenticated
  using (true);

-- survey_videos: Web UI reads; writes via service_role (internal API register)
create policy survey_videos_authenticated_select on public.survey_videos
  for select to authenticated
  using (true);

-- Prefer survey_public view for summary fields (no json_metadata)
grant select on public.survey_public to authenticated;

comment on view public.survey_public is
  'Web UI should SELECT from this view for survey summary cards; use survey_images/survey_videos for media.';
