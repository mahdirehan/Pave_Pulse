# Supabase schema — surveys, media, IRI reads

Project: **Paveagent** (`avqlakqdqmjfwwpvklep`)

Apply in order via Supabase Dashboard SQL, `supabase db push`, or MCP `apply_migration`.

| Migration | Purpose | Cloud |
|-----------|---------|-------|
| `20250629000000_baseline_mobile_schema.sql` | `survey`, `survey_images`, `survey_intervals`, `survey-images` bucket | Applied |
| `20250629100600_survey_media_extensions.sql` | `survey_videos`, `survey-videos` bucket, image path columns | Applied |
| `20250629100700_survey_media_rls.sql` | RLS for `survey` + media reads, `survey_public` grant | Applied |
| `20260703120000_remove_eiri_reprocessing.sql` | Drop the eIRI re-processing stack, rebuild `survey_public`, add `survey_iri_readings` view | Pending |

> **Migration history note:** Remote `supabase_migrations` uses different version IDs than local filenames. Schema is aligned; use Dashboard SQL or MCP for new changes unless CLI history is repaired via `supabase migration repair`.

## eIRI re-processing (removed)

The server-side eIRI re-processing / re-calibration stack (the `iri` Edge Function, the standalone `web-ui-server`, the `iri_processing_profiles` / `iri_processing_runs` / `survey_eiri_segments*` tables, and the private sensor bucket) has been removed.

IRI is no longer re-calculated on the server. Instead the frontend reads the survey's base IRI readings and re-aggregates them to a user-chosen reporting interval entirely client-side (preview + CSV export, nothing persisted). See `20260703120000_remove_eiri_reprocessing.sql` for the teardown.

## Reading IRI data from the frontend

The browser reads base IRI segments directly from Supabase via the sanitized view:

```sql
-- one row per IRI reading, no raw sensor arrays
select survey_id, segment_index, distance_km, e_iri, latitude, longitude, speed_kmh
from public.survey_iri_readings
where survey_id = $1
order by distance_km;
```

`survey_iri_readings` is derived from `survey.json_metadata->'iriReadings'` and is granted to `authenticated`. Survey summary cards should still read from `public.survey_public` (no `json_metadata`); media uses `survey_images` / `survey_videos`.

## Security hardening

`survey_public` excludes `json_metadata` and raw sensor arrays. Uncomment the `REVOKE` block on `public.survey` only after all browser clients read from `survey_public` / `survey_iri_readings` instead of the base `survey` table.

Service role key: server only — never in the mobile app or browser.
