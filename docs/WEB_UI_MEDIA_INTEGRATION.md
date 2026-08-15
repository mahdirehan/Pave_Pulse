# Web UI — Survey Media Integration

Guide for the **Web UI team** (separate repo). The browser reads survey data and media **directly from Supabase**; media is uploaded by this repo's Android app.

## ID mapping (UUID routes → numeric `survey.id`)

Web UI routes use UUID (`/app/surveys/$uuid`). Supabase `survey` uses integer `id`.

**Recommended:** BFF or server helper resolves UUID → `survey.id` once per request:

```sql
-- If Web UI UUID equals mobile client_survey_id:
SELECT id FROM survey WHERE client_survey_id = :uuid LIMIT 1;

-- If Web UI has its own surveys table with supabase_survey_id column:
SELECT supabase_survey_id FROM surveys WHERE id = :uuid;
```

Use numeric `survey.id` for `survey_iri_readings` and related per-survey queries.

## Survey summary (header cards)

Prefer the sanitized view (no `json_metadata`):

```typescript
const { data } = await supabase
  .from('survey_public')
  .select('*')
  .eq('id', surveyId)
  .single();
```

Fields include `average_iri`, `max_iri`, `distance_km`, `intervals_count`, etc. (no `json_metadata`). For per-reading IRI use `survey_iri_readings`.

## Images gallery

```typescript
const { data: images } = await supabase
  .from('survey_images')
  .select('id, filename, storage_bucket, storage_path, storage_url, latitude, longitude, captured_at')
  .eq('survey_id', surveyId)
  .order('captured_at', { ascending: true });
```

### Signed URL helper

```typescript
export async function resolveMediaUrl(row: {
  storage_bucket?: string | null;
  storage_path?: string | null;
  storage_url?: string | null;
}): Promise<string | null> {
  if (row.storage_bucket && row.storage_path) {
    const { data, error } = await supabase.storage
      .from(row.storage_bucket)
      .createSignedUrl(row.storage_path, 3600);
    if (!error && data?.signedUrl) return data.signedUrl;
  }
  return row.storage_url ?? null;
}
```

## Video player (raw + overlay)

```typescript
const { data: videos } = await supabase
  .from('survey_videos')
  .select('variant, filename, storage_bucket, storage_path, duration_ms, size_bytes, uploaded_at')
  .eq('survey_id', surveyId);

// UI: tabs or toggle between variant === 'raw' | 'overlay'
// Resolve playback URL with resolveMediaUrl() for each row
```

## Cache invalidation

| Event | Invalidate |
|-------|------------|
| Survey upload from mobile | `survey_public`, `survey_iri_readings`, `survey_images`, `survey_videos` |

## RLS expectations

After applying `20250629100700_survey_media_rls.sql` and `20260703120000_remove_eiri_reprocessing.sql`:

- `authenticated` users: SELECT on `survey`, `survey_images`, `survey_videos`, `survey_public`, `survey_iri_readings`
- Mobile (anon key): INSERT/UPDATE on `survey` and `survey_images`
- Video rows: written by the mobile upload flow (service role)

## Related docs

- [../supabase/README.md](../supabase/README.md) — schema, `survey_public` / `survey_iri_readings` views
