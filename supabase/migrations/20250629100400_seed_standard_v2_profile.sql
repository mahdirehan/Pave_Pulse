-- Seed default public eIRI processing profile (run with service role / migration apply).
-- Coefficients in params are server-only; not exposed via user API.

insert into public.iri_processing_profiles (slug, label, description, algorithm_version, params, is_active, is_public)
values (
  'standard-v2',
  'Standard Calibration',
  'LCMS-aligned default eIRI profile',
  'eiri-1.3.1',
  '{
    "alpha": 0.8,
    "beta": 0.3,
    "noiseThreshold": 0.1,
    "gravityFilterAlpha": 0.9,
    "calibrationFactor": 0.8,
    "baselineOffset": 0.0,
    "vehicleMultiplier": 1.0,
    "iriIntervalMeters": 10,
    "minSpeedKmh": 20,
    "maxSpeedKmh": 100,
    "minSamples": 8
  }'::jsonb,
  true,
  true
)
on conflict (slug) do update set
  label = excluded.label,
  description = excluded.description,
  params = excluded.params,
  updated_at = now();
