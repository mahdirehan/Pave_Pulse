-- Survey media extensions: survey_videos, survey-images path columns, survey-videos bucket

alter table public.survey_images
  add column if not exists storage_bucket text default 'survey-images',
  add column if not exists storage_path text;

create table if not exists public.survey_videos (
  id              bigserial primary key,
  survey_id       integer not null references public.survey(id) on delete cascade,
  variant         text not null check (variant in ('raw', 'overlay')),
  filename        text not null,
  storage_bucket  text not null default 'survey-videos',
  storage_path    text not null,
  duration_ms     bigint,
  size_bytes      bigint,
  uploaded_at     timestamptz not null default now(),
  unique (survey_id, variant)
);

create index if not exists survey_videos_survey_id_idx
  on public.survey_videos (survey_id);

-- Private bucket for survey MP4s (mobile uploads via signed URL from web-ui-server)
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'survey-videos',
  'survey-videos',
  false,
  1073741824,
  array['video/mp4']
)
on conflict (id) do update set
  public = false,
  file_size_limit = 1073741824,
  allowed_mime_types = array['video/mp4'];

drop policy if exists survey_videos_no_anon on storage.objects;
drop policy if exists survey_videos_auth_select on storage.objects;
drop policy if exists survey_videos_service_all on storage.objects;

create policy survey_videos_no_anon
  on storage.objects for select
  to anon
  using (bucket_id = 'survey-videos' and false);

create policy survey_videos_auth_select
  on storage.objects for select
  to authenticated
  using (bucket_id = 'survey-videos');

create policy survey_videos_service_all
  on storage.objects for all
  to service_role
  using (bucket_id = 'survey-videos')
  with check (bucket_id = 'survey-videos');

alter table public.survey_videos enable row level security;

grant select on public.survey_videos to authenticated;
grant all on public.survey_videos to service_role;
