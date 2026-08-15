# AGENTS.md — Paveagent Android App

Guidance for AI agents (and humans) updating this repo.

**Repo:** `https://github.com/vianova-smart/Paveagentmobileapp`  
**Package / applicationId:** `com.example.vianovaandroid`  
**Language / UI:** Java + XML (ViewBinding / DataBinding). No Kotlin, no Jetpack Compose.  
**Product:** Paveagent — road condition survey. Theme: mint + linen Material Design.  
**Docs:** Read this first, then `README.md` (features + changelog). Prefer **code** when docs conflict.

**Current product version (README):** 1.5.0 — road sign inventory (local working tree; may not be pushed yet).  
**`app/build.gradle` `versionName`:** still `"1.0"` — update both when releasing.

---

## 1. What this app does

Field surveyors mount a phone in a vehicle. One survey session can:

1. Compute **eIRI** from accelerometer + GPS (LCMS-aligned pipeline).
2. Capture **distance-interval stills** (standard mode) with GPS in filenames.
3. Optionally record **continuous video** via a foreground service (survives background / screen-off).
4. Optionally run on-device **UAE road-sign YOLO** (TFLite) with live overlay + JSONL + post-survey video overlay.
   Detection both **locates and classifies** into 82 UAE sign types in one pass — it reads sign
   *type*, never sign *contents* (no OCR: a speed-limit sign is one class, the number is not read).
   The live stream also feeds a **unique-sign inventory** (`signs.json`).
5. Optionally run **PCI capture mode** — high-res stills + GPS EXIF + `pci.jsonl` for backend Pavement Condition Index (same drive as eIRI; video + detection forced off).
6. Persist locally with **crash recovery**, then upload toward **PaveAgent backend + Supabase Storage**.

Test on a **physical device**. Emulators are not enough for GPS / accel / CameraX combo work.

---

## 2. Architecture

```
SplashActivity → MainActivity (fragment host)
                      │
         ┌────────────┼────────────────┐
         ▼            ▼                ▼
   HomeFragment  ActiveSurveyFragment  SettingsActivity / SurveyHistoryActivity
                      │
                      │ binds to
                      ▼
           SurveyForegroundService  ← owns CameraX for the survey
                      │                 (normal: Preview±IC±VC±Analysis with fallbacks)
                      │                 (PCI: Preview + ImageCapture only via bindPciUseCases)
                      ▼
               SurveyManager        ← sensors, GPS, eIRI, pause/auto-pause, PCI pacing
                      │
         ┌────────────┼────────────────────────────┐
         ▼            ▼                            ▼
   JSONL stream    SurveyPersistence /         YoloDetector (+ overlay)
   writers         SurveyRecoveryManager       DetectionStreamWriter
   (+ PciStreamWriter in PCI mode)           SignTracker → SignSightingWriter
                                             (fed from analyzeFrame, in the FGS)
                      │
                      ▼
         Room + {externalFilesDir}/surveys/<id>/
                      │
         ┌────────────┴────────────┐
         ▼                         ▼
  PaveAgentApiClient         SupabaseClient
  (REST /api/v1/mobile)      (Storage + upload orchestration)
```

### Ownership (do not blur)

| Concern | Owner | Notes |
|--------|--------|------|
| Sensors / GPS / eIRI / pause / auto-pause / PCI pacing | `survey/SurveyManager.java` (~2.1k lines) | Singleton. High risk. |
| CameraX + video Recording | `survey/SurveyForegroundService.java` (~1.2k) | UI must not own the camera session. |
| PCI still bind (Preview + IC only) | `SurveyForegroundService.bindPciUseCases()` | Skips 4-tier fallback; q95; target ~3200×2400; landscape `ROTATION_90`. |
| PCI per-image log | `survey/PciStreamWriter.java` | `pci.jsonl`; written on `pciExecutor`, not main thread. |
| Active survey HUD / FGS bind | `ui/survey/ActiveSurveyFragment.java` | Thin client; forces video/detection off when PCI on. |
| Finalize + crash recovery | `survey/SurveyPersistence.java` | Shared completed / recovered paths. |
| Startup recovery | `survey/SurveyRecoveryManager.java` | From `ViaNovaApp.onCreate`. |
| Settings keys | `settings/SettingsKeys.java` | All `KEY_*` + defaults. Prefs file: `"survey_settings"`. Pinned by `SettingsKeysTest` — changing a string silently resets that setting for existing users. |
| Settings UI | `ui/settings/*SettingsFragment.java` | One fragment per section (capture / detection / roughness / autopause / storage), not one Activity. |
| Backend API | `data/PaveAgentApiClient.java` | checkIn → upload → notify → finish. |
| Storage / upload | `data/SupabaseClient.java` | Prefer new backend ops on API client. |
| Capture-mode interlock | `settings/CaptureModeInterlock.java` | **Single owner** of "PCI and detection are never both on". Both settings switches write through it; `isDetectionActive()` resolves legacy prefs where both are true (PCI wins). |
| Detection | `detection/YoloDetector.java` | Needs `assets/models/road_signs.tflite`. Letterboxes input; input size read from the model. |
| Detections upload | `data/SupabaseClient.java` (`uploadSurveyDetections` and friends) | `survey_detections` table. Chunked bulk upsert, chained after images via `finishWithDetections`. Never runs for a PCI survey. |
| Sign sighting lifecycle | `detection/SignTracker.java` | Fed from `analyzeFrame`, **not** from image capture. |
| Sign merge rule | `detection/SignInventory.java` | Pure/JVM-testable. Used live (HUD) **and** at finalize — keep them one implementation. |
| Sign sighting log | `survey/SignSightingWriter.java` | `sign_sightings.jsonl`. |
| Video box overlay | `worker/VideoOverlayWorker` + `video/*` | After save if video exists. |
| ZIP export | `worker/ImageZipWorker`, `worker/VideoZipWorker` | History; PCI ZIP includes `pci.jsonl` + `manifest.json`. |

---

## 3. Directory map

```
app/src/main/java/com/example/vianovaandroid/
  ViaNovaApp.java                 # Application; crash checkpoint + recovery
  SplashActivity.java             # LAUNCHER
  MainActivity.java               # Fragments + permissions
  settings/SettingsKeys.java      # All KEY_* prefs + defaults (pinned by test)
  ui/settings/                    # One fragment per settings section
  CalibrationActivity.java
  SurveyHistoryActivity.java / SurveyDetailActivity.java
  survey/                         # Runtime + persistence
    SurveyManager.java
    SurveyForegroundService.java
    SurveyPersistence.java / SurveyRecoveryManager.java / SurveySessionWriter.java
    PciStreamWriter.java          # pci.jsonl
    SignSightingWriter.java       # sign_sightings.jsonl
    GpsStreamWriter / IriStreamWriter / IntervalStreamWriter / DetectionStreamWriter
    SurveyCatalog / SurveyJsonlMerger / SurveyStorageTips / ...
  detection/                      # YOLO TFLite + overlays
    YoloDetector.java             # letterbox preprocess; input size read from model
    SignTracker.java              # per-frame detections → sightings
    SignInventory.java            # merge rule (pure, JVM-testable)
    SignSighting.java / SignInstance.java
  video/                          # MediaCodec/EGL overlay pipeline
  worker/                         # WorkManager
  data/                           # Room, PaveAgentApiClient, SupabaseClient
  ui/home/, ui/survey/, ui/uploads/
  calibration/CalibrationManager.java

app/src/main/assets/models/
  road_signs.tflite               # REQUIRED — Gradle preBuild fails if missing
  classes.txt                     # 82 UAE sign classes (YOLO ID order)
  README.md                       # .pt → tflite export steps

app/src/main/res/                 # layouts, themes, strings, menus
README.md / AGENTS.md
```

Stale docs removed on purpose (`ANDROID_INTEGRATION.md`, `GPS_FIXES_README.md`, etc.). Do not resurrect credential-bearing markdown.

---

## 4. Survey lifecycle & on-disk layout

### Lifecycle

1. Home → start → `ActiveSurveyFragment`.
2. FGS starts (`camera|microphone|location`); fragment binds.
3. `SurveyManager` starts sensors/GPS, opens stream writers, writes `session.json`.
4. Recording: eIRI windows, optional distance images / video / detections; **or** PCI stills + `pci.jsonl`.
5. Pause/resume (manual or **auto-pause**) keeps session; video pauses in sync when present.
6. Stop → `SurveyPersistence.saveFromResult` → `metadata.json`, `summary.json`, KML, consolidate detections, mark completed, schedule video overlay if needed.
7. Crash: uncaught handler checkpoints; next cold start `SurveyRecoveryManager.recoverIfNeeded` rebuilds recoverable sessions from disk.

### Survey directory

`{externalFilesDir}/surveys/<surveyId>/`

| Artifact | Role |
|----------|------|
| `session.json` | Live status (`recording` / `interrupted` / `completed` / `discarded`) + counters |
| `metadata.json` | Full export / upload payload |
| `summary.json` | **Finalized marker** — recovery skips if present |
| `intervals.jsonl`, IRI/GPS/detection JSONL | Streaming durability |
| `pci.jsonl` | PCI only — one record per saved still |
| `sign_sightings.jsonl` | One record per closed sign sighting (streamed, durable) |
| `signs.json` | **Derived** inventory — one row per unique physical sign |
| `images/`, `videos/` | Media (raw vs processed MP4 naming matters for recovery) |
| `*.kml` | GPS track |

Changing save format → update **both** completed and `finalizeFromDisk`, and keep `SurveyRecoveryManager.isRecoverable` consistent (PCI counts `pci.jsonl` lines too).

### `pci.jsonl` record shape

Written by `PciStreamWriter.writeRecord`:

- `seq`, `filename`, `timestamp`, `lat`, `lng`, `accuracy`
- `headingDeg` (omitted if NaN), `headingSource`
- `speedKmh`, `distanceFromLastM` (real spacing from last **saved** image, not configured interval)

---

## 5. PCI capture mode (v1.4.0)

Enabled by `KEY_PCI_MODE` (default **off**). Read in `ActiveSurveyFragment.onCreate` (forces video + detection off **before** service start) and again in `SurveyManager.startSurvey`.

### Deliberate constraints

- **Video and detection are mutually exclusive with PCI.** Detection re-encodes JPEG (~q85) and draws boxes → corrupts segmentation + EXIF. `VideoCapture` steals still resolution on many devices. Fragment + service clear those flags.
- **Separate interval prefs.** `KEY_CAPTURE_INTERVAL` also drives IRI interval segmentation (`checkAndRecordInterval`). PCI spacing is only `KEY_PCI_CAPTURE_INTERVAL` / `pciIntervalMeters` / `pciEffectiveIntervalMeters`, used by `checkAndTriggerImageCapture`.
- **Adaptive interval, not silent drops.** Captures serialize behind `captureInProgress`. Effective spacing ≈ `max(configured, speed × latencyEMA × 1.2)`. HUD shows `(auto)` when widened. `distanceFromLastM` records reality.
- **GPS EXIF via CameraX metadata** (`ImageCapture.Metadata.setLocation`) — no re-encode. Heading is **not** written into EXIF (would rewrite ~5 MB files); it lives in `pci.jsonl`.
- **Heading = GPS course-over-ground only** (no magnetometer fusion). Below ~2 m/s → `headingSource: "none"`.
- **Mount pitch/roll** averaged ~2 s from gravity vector at survey start while preferably stationary; else `mountPitchValid: false`.
- **Storage floor:** PCI min **2 GB**, warn **5 GB** (image-only mode uses 100/200 MB).
- **Faster GPS:** PCI uses 500 ms location interval (vs 1000 ms normal).
- **Camera:** `CAPTURE_MODE_MAXIMIZE_QUALITY`, JPEG q95, target `Size(3200, 2400)` unless `KEY_PCI_MAX_RESOLUTION` → highest available (risky latency/size). Landscape output via `ROTATION_90`.

### Metadata / session fields (PCI)

`SessionSnapshot` PCI fields are serialized only when `pciMode` is true.  
`SurveyPersistence.attachImageAndPciMetadata` adds `pciMode`, counts, `mount{}`, `camera{}` for both completed and recovered saves.

---

## 6. eIRI algorithm (do not “simplify” casually)

In `SurveyManager` (see `README.md` for full table):

1. Accel ~50 Hz (`SENSOR_DELAY_GAME`)
2. Calibration offsets → gravity low-pass → linear accel
3. **Vertical = signed projection onto gravity** (not `sqrt(x²+y²)`)
4. Noise gate on `|vertical|`
5. Distance windows (5/10/15/20 m) → peak + RMS
6. Speed gate (default 20–100 km/h)
7. `eIRI = max(0, (α·peak + β·rms)·vehicleMultiplier · calibrationFactor − baselineOffset)`

Defaults are LCMS-aligned. Formula/default changes need field-validation notes in the PR/changelog. Vehicle multipliers: Sedan 1.0, SUV 1.2, Van 1.1, Truck 0.8, Motorcycle 1.5.

---

## 7. Detection & ML assets

- `app/src/main/assets/models/road_signs.tflite` — build fails without it
- Keep `androidResources.noCompress 'tflite'`
- `classes.txt` order = YOLO class IDs
- Runtime: `KEY_ENABLE_DETECTION` (default on), `KEY_MIN_CONFIDENCE`
- Live UI: `DetectionOverlayView`; post: `VideoOverlayWorker` + `DetectionTimeline`
- Do not commit training artifacts (`best.pt`, `venv*`) — gitignored

### Preprocessing contract (v1.5.0)

- Input is **letterboxed** (aspect preserved, padded with Ultralytics' `114,114,114` grey), not
  stretched. Boxes are mapped back out of the padding in `postprocessOutputs`. Do not "simplify"
  this back to a plain `drawBitmap` to the full square — that reintroduces ~1.78× horizontal
  squash on a 16:9 frame, which the model was never trained on.
- **Input size is read from the model's input tensor**, not hardcoded. A re-export at
  `imgsz=416`/`640` is an asset swap plus a `DetectionBenchmark` run — no Java change.
  `DEFAULT_INPUT_SIZE` (320) is only the fallback when the shape is unreadable.
- `classes.txt` order **is** the contract. A reordered list yields a model that is confidently and
  completely wrong, with no error anywhere.

### Sign inventory (v1.5.0)

- Fed from `SurveyForegroundService.analyzeFrame` → `SurveyManager.trackDetections`. **Never** from
  image capture: that was the pre-1.5.0 bug — detections were logged only when a still was captured,
  so signs between capture points were lost and an image-capture-off survey logged nothing.
- Two levels: **sighting** (one continuous look) → **sign instance** (same class within the merge
  radius, time ignored, so a return pass increments `sightingCount` instead of adding a row).
- `SignInventory.merge` is the single merge rule — the live HUD count and `signs.json` both call it.
- Sightings below `KEY_SIGN_MIN_FRAMES` are discarded. This is the false-positive filter, and the
  reason the detector threshold can be lowered without flooding the inventory.
- No inventory in PCI mode (detection is force-disabled there). Intentional.

### Detection vs PCI: one mode at a time

The exclusion is enforced at **three** independent layers. Do not collapse them into one — each
covers a case the others cannot:

1. **Preference write** — `CaptureModeInterlock` turns the other flag off in the same
   `SharedPreferences.Editor` commit, so both can never be true on disk. Pinned by
   `CaptureModeInterlockTest`.
2. **Recording** — `SurveyManager.startSurvey` resolves `detectionActive` through the interlock and
   only then opens `DetectionStreamWriter`. A PCI survey folder has no `detections.jsonl` at all.
3. **Upload** — `uploadSurveyDetections` short-circuits when the survey's own `metadata.json` says
   `pciMode: true`. Reads the survey's recorded mode, **never** the current preference: what matters
   is how that survey was captured, not what the toggle says today.

`ActiveSurveyFragment` (~`:335`) and `SurveyForegroundService` (~`:351`) still force detection off
when PCI is on. With the interlock those should never fire — treat the
`"PCI mode - forcing video and detection off"` warning in logcat as a canary that something wrote
the prefs directly instead of going through `CaptureModeInterlock`.

---

## 8. Networking & backend

**Pattern:** App → PaveAgent Backend → Supabase DB. Direct Supabase mainly for Storage.

`PaveAgentApiClient` (`/api/v1/mobile`):

| Method | Role |
|--------|------|
| `checkIn` | Create survey |
| `uploadSurveyData` | Sensor/interval payload |
| `notifyImageUpload` | After Storage upload (wired from `SupabaseClient` for PCI-aware path) |
| `finishSurvey` | Complete + processing — **defined but no call site yet** (returns `pciScore`) |
| `getSurveyStatus` | Poll processing |

`BACKEND_API_URL` is still `http://localhost:8001` (TODO). Cleartext allowed. Prefer `setBackendUrl` / careful constant updates.

### Supabase tables written by this app

| Table | Written by | Notes |
|-------|-----------|-------|
| `survey` | `mobile_insert_survey` RPC | Returns the bare integer id as the body. That `surveyDbId` is the FK every child table uses. |
| `survey_images` | `insertSurveyImageRecord` | Upsert on `(survey_id, filename)`. PCI surveys additionally fill `compass_heading` + `metadata` jsonb from `pci.jsonl`. |
| `survey_detections` | `insertSurveyDetectionRows` | Road signs only. Upsert on `(survey_id, frame_number, class_id, detected_at)`. Never written for a PCI survey. |
| _(none)_ | — | **`signs.json` / `sign_sightings.jsonl` have no upload path.** The unique-sign inventory is device-local + CSV export only; it needs a `survey_signs` table first. |

Schema verified against the live project (2026-08-12): `survey_detections` columns match
`toDetectionRow()` exactly, `survey_detections_unique_row` matches the `on_conflict` string, and
`anon` holds INSERT + UPDATE + SELECT. The table had **0 rows** at that check — the path is
statically correct but has never landed a row from a device. Treat it as unproven until it does.

Upload order is **survey row → images → detections**, chained in `uploadSurveyDataWithoutAuth`
(~`:617`) through `finishWithDetections`. Detections run last and never in parallel, so every
`image_reference` they carry already has its `survey_images` row.

Images and detections are both **best-effort**: either can fail without failing the survey upload,
because the survey row is already committed and `HistoryFragment` needs the returned `id` to mark
the survey uploaded. Failures land in the survey's own `survey.log` via `logToSurvey`.

#### PostgREST gotchas that cost real debugging time

- **Every object in a bulk insert array must have the identical key set.** Omitting a key on one
  row (e.g. a detection with no `image_reference`) fails the *whole* chunk with
  `PGRST102 "All object keys must match"`. `toDetectionRow` therefore writes `JSONObject.NULL`
  rather than skipping a key — note `JSONObject.put(key, null)` **removes** the key, so nulls must
  be `JSONObject.NULL` explicitly.
- **An upsert needs SELECT on the table for the inserting role.** `ON CONFLICT` has to read the
  conflicting row, so with `Prefer: resolution=merge-duplicates` a plain insert succeeds while
  every retry dies with `42501 new row violates row-level security policy`. `survey_detections`
  grants `anon` SELECT for exactly this reason, matching `survey_images`.
- **Chunk size is 500 rows** (~125 KB), bounded by the 30 s OkHttp timeouts. Chunks are sent
  serially by index recursion (`uploadNextDetectionChunk`), mirroring `uploadNextImage`; a failed
  chunk is tallied and skipped, never aborting the rest.

**Secrets:** live in `SupabaseClient` (and Maps key in manifest). Never copy into markdown or logs. Rotate in source only.

**The anon key ships inside the APK.** Anyone who downloads the app has it, so *every* table
reachable by the `anon` role via PostgREST is world-readable unless RLS says otherwise. When adding
a table the app writes to, enable RLS and grant `anon` only the verbs it needs — and never assume a
table is private because no UI exposes it.

### RLS state (migration `enable_rls_on_exposed_tables`, 2026-08-12)

Every table in `public` now has RLS enabled. Two deliberate shapes:

| Shape | Tables | Meaning |
|-------|--------|---------|
| RLS + policies | `survey`, `survey_images`, `survey_detections`, … | `anon` has exactly the verbs the app needs |
| RLS + **no** policies | `users`, `user_sessions`, `login_attempts`, `analysis_tasks`, `survey_gis_assets`, `survey_sensor_archives` | Deny-all through PostgREST. Intentional — not an oversight |

The second group previously had RLS **disabled**, meaning the shipped anon key could read and write
them; `user_sessions` holds `access_token` / `refresh_token`.

The "RLS enabled, no policy" linter INFO on those tables is the desired end state. **Do not
"fix" it by adding permissive policies** — that re-opens the hole. Add a policy only when a real
PostgREST consumer appears, scoped to that consumer.

Safe because the `AMH Tech/paveagent` backend reaches these tables over a direct Postgres
connection (`api/core/database.py`, SQLAlchemy + `DATABASE_URL`) as `postgres`, which has
`rolbypassrls` and is the table owner with `force_rls = false`. RLS does not apply to it. Should the
backend ever move to PostgREST or a non-owner role, these tables go dark and will need policies.

Still open, pre-existing, not addressed here:
- `survey_public` view is `SECURITY DEFINER` (linter ERROR).
- `mobile_insert_survey` / `mobile_set_survey_images` are `SECURITY DEFINER` and `anon`-executable.
  This is **by design** — it is how the app uploads without sign-in — but it means the RPC bodies
  are the real trust boundary for uploads. Validate inputs there, not in the app.
- Auth leaked-password protection is disabled.

Sibling backends (workspace): `AMH Tech/paveagent`, `AMH Tech/pci_test/PCI-Calculation-API` (expects high-res stills; does its own homography — app only records mount metadata).

---

## 9. Settings contract

Prefs name: `"survey_settings"` (private `PREFS_SURVEY_SETTINGS`). Reuse public `KEY_*`; no parallel string literals.

| Key | Purpose |
|-----|---------|
| `KEY_CAPTURE_INTERVAL` | Standard image interval **and** IRI segment distance |
| `KEY_IRI_INTERVAL_METERS` | eIRI distance window |
| `KEY_PCI_MODE` / `KEY_PCI_CAPTURE_INTERVAL` / `KEY_PCI_MOUNT_HEIGHT_M` / `KEY_PCI_MAX_RESOLUTION` | PCI (defaults: off, 3.0 m, 1.4 m, max-res off) |
| `KEY_ENABLE_IMAGE_CAPTURE` / `KEY_ENABLE_VIDEO` / `KEY_ENABLE_VIDEO_AUDIO` / `KEY_VIDEO_QUALITY` | Capture toggles |
| `KEY_ENABLE_DETECTION` / `KEY_SHOW_CONFIDENCE` / `KEY_MIN_CONFIDENCE` | Detection. **Never write `KEY_ENABLE_DETECTION` or `KEY_PCI_MODE` directly** — go through `CaptureModeInterlock`, which clears the other in the same commit. Read via `isDetectionActive()`. |
| `KEY_SIGN_INVENTORY_ENABLED` / `KEY_SIGN_MIN_FRAMES` / `KEY_SIGN_MERGE_RADIUS_M` | Sign inventory (defaults: on, 3 frames, 25 m). Gated by `KEY_ENABLE_DETECTION`. |
| `KEY_AUTO_PAUSE_ENABLED` / `KEY_AUTO_PAUSE_DWELL_SECONDS` / `KEY_AUTO_PAUSE_RESUME_SPEED_KMH` | Auto-pause |
| `KEY_VEHICLE_TYPE`, `KEY_SPEED_MIN`, `KEY_SPEED_MAX` | IRI gate / multipliers |
| `KEY_IRI_ALPHA`, `KEY_IRI_BETA`, `KEY_NOISE_THRESHOLD`, `KEY_IRI_CALIBRATION_FACTOR`, `KEY_IRI_BASELINE_OFFSET`, `KEY_GRAVITY_FILTER_ALPHA` | IRI calibration |
| `KEY_KEEP_SCREEN_ON` | Survey wake lock |

Sensor offsets: separate `"sensor_calibration"` prefs.

---

## 10. Permissions & FGS

**Required:** fine/coarse location, camera.  
**Optional:** `RECORD_AUDIO` (mute video), `POST_NOTIFICATIONS` (Toast fallback).

FGS: `SurveyForegroundService` types `camera|microphone|location`. Overlay worker may use `dataSync`. Match manifest when changing types.

FileProvider: `res/xml/file_paths.xml` must cover any new share/export dirs (cache for ZIPs).

---

## 11. Build / SDK

- `minSdk 24`, `compileSdk`/`targetSdk` 34, Java 17
- CameraX 1.3.x, Navigation 2.7.x, Room 2.6.x, WorkManager 2.9.x, TFLite 2.14, ExifInterface 1.3.7
- `buildConfig` feature **off** — no `BuildConfig.VERSION_NAME`; use `PackageManager` (see `ImageZipWorker.writeManifest`)
- **`gradle.properties` pins a Windows JDK** (`org.gradle.java.home=C:\Program Files\...\jbr`). On macOS/Linux override locally; do not commit a machine-specific path unless the team agrees:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew -Dorg.gradle.java.home="$JAVA_HOME" assembleDebug
```

---

## 12. Coding conventions

1. Stay in **Java + XML** unless asked to migrate.
2. Keep boundaries: camera in FGS; sensors/IRI/PCI pacing in `SurveyManager`; UI as binder/listener.
3. New durable survey data must be stream-writable and rebuildable in `SurveyPersistence.finalizeFromDisk`.
4. Null-safe listeners (sensor/GPS after Fragment destroy).
5. Reuse `KEY_*` and mint/linen theme; user strings in `strings.xml`.
6. Do not “fix” eIRI math without validation notes.
7. No drive-by refactors of `SurveyManager` / `SupabaseClient` / `SurveyForegroundService`.
8. Prefer device manual checks over thin unit stubs.
9. No new secrets in docs/logs.

---

## 13. Known quirks / tech debt

- Legacy package id `com.example.vianovaandroid`.
- Empty `mobile_navigation.xml`; mostly manual Fragment/Activity navigation.
- Prefer `data.Survey` + `ViaNovaApp` over root `Survey.java` / `ViaNovaApplication`.
- Backend URL still localhost.
- TFLite asset required even if detection is off / PCI forces it off.
- `PaveAgentApiClient.finishSurvey` has **no call site**; `notifyImageUpload` is used from Supabase upload path.
- `SupabaseClient.SURVEY_IMAGES_HAS_PCI_COLUMNS` is now **`true`** — `compass_heading` + `metadata` are live on `survey_images`. (This doc previously said `false`.) The original warning still stands for any future column: flipping such a flag before the migration lands → PostgREST 400s swallowed by per-row error handling → silent row loss.
- **A failed detections upload cannot be retried from the UI.** `finishWithDetections` reports success so the survey row still gets marked uploaded, and `HistoryFragment` then renders a disabled `"SENT"` button (`:429-432`). So a chunk that times out strands those detections on the device permanently, with only a `survey.log` line as evidence — and the `survey_detections` unique index that makes retries idempotent is currently unreachable. Same reason surveys uploaded before `survey_detections` existed will never backfill. Fixing this needs a re-upload affordance, not a change to the upload code.
- `survey_detections` is readable by `anon`, i.e. by anyone holding the publishable key compiled into the APK. Required for the upsert (see §8) and consistent with `survey_images`, but it is a real exposure. A `SECURITY DEFINER` RPC like `mobile_insert_survey` is the way out if that becomes unacceptable.
- `uploadSurveyDataWithAuth` (the JWT path, ~`:791`) uploads images but **not** detections. It has no UI call site today; route it through `finishWithDetections` if that ever changes.
- `handleAccelerometerReading` hits SharedPreferences ~50 Hz — do not copy that pattern.
- Most JSONL writers flush on main (location `getMainLooper()`); **`PciStreamWriter` does not**.
- `detections.jsonl` is a **per-image** log (rows written only at image capture), not a per-frame or
  per-sign log. The sign inventory deliberately does not use it — see `sign_sightings.jsonl`.
- `DetectionMetadata.frameNumber` is a running detection counter, not a frame id; detections from
  one frame get different values. Group by `timestamp` instead.
- PCI mode produces no sign inventory (detection is force-disabled there). Intentional.
- `signs.json` has no upload path yet — needs a `survey_signs` table first. `survey_detections` is the working precedent: table + unique index + insert/update/select policies for `anon`, then a chunked serial upsert chained off `finishWithDetections`.
- PCI design doc under `pci_mobile_app/` proposed a separate Kotlin/Camera2 app — **rejected**; PCI mode lives here instead.

---

## 14. Change playbooks

### Add a setting
1. `KEY_*` + default in `settings/SettingsKeys.java`, and pin it in `SettingsKeysTest`
2. UI in the matching `fragment_settings_*.xml` + wiring in its `*SettingsFragment` + `strings.xml`
3. Read where behavior lives (`SurveyManager` / FGS / ActiveSurveyFragment)
4. README changelog if user-visible

### Change the sign inventory
1. Sighting lifecycle / association → `detection/SignTracker.java`
2. Merge rule → `detection/SignInventory.java` **only**; the HUD count and `signs.json` both
   call it, so a change in one place is a change in both (that is the point)
3. Record shape → `SignSighting` / `SignInstance` **and** `SignInventoryCsvWorker` columns
4. Never feed the tracker from image capture — that is the bug v1.5.0 fixed

### Change what lands in `survey_detections`
1. Column shape → `SupabaseClient.toDetectionRow` **and** the Supabase migration. Keep the key set
   uniform across rows (PGRST102, §8)
2. If you add a column to the unique index, change `DETECTIONS_ENDPOINT`'s `on_conflict` list to
   match — a mismatch is a 400 on every chunk, not a silent degrade
3. `loadDetectionRows` reads `detections.jsonl` first and falls back to `detections.json`; both
   paths must produce the same rows
4. `toDetectionRow` / `loadDetectionRows` are package-private **on purpose** — they are the only
   JVM-testable seam into the upload (`SurveyDetectionRowTest`). Do not make them private
5. Verify against the live table with curl before trusting a device run; RLS and PostgREST body
   rules fail in ways unit tests cannot see

### Change export / metadata
1. Writers + `SurveyPersistence` (completed **and** recovered)
2. Upload builders (`SurveyData` / `SupabaseClient` / API client)
3. Keep `summary.json` as finalized marker unless intentionally changing recovery

### Change camera / video
1. `SurveyForegroundService` first
2. Preserve pause/resume + storage watchdog
3. PCI stays on `bindPciUseCases()` (two use cases only)

### Change PCI
1. Still bind → `bindPciUseCases()`
2. Per-image shape → `PciStreamWriter` **and** `SupabaseClient.loadPciRecords` **and** `ImageZipWorker.writeManifest`
3. Trigger/pacing → `checkAndTriggerImageCapture` + `recomputeEffectivePciInterval`; HUD → `recordingModeLabel`
4. Survey metadata → `SessionSnapshot` + `attachImageAndPciMetadata`
5. Re-verify on device (shutter latency sets achievable interval)

### Change detection model
1. `assets/models/README.md` export steps
2. Align `classes.txt`
3. Re-check `DetectionTimeline` / overlay worker

### Backend contract
1. Align with PaveAgent server first
2. Update `PaveAgentApiClient` (+ `SurveyData` if needed)
3. Document in PR/README — no credential-bearing integration markdown

---

## 15. Related workspace docs

- `AMH Tech/paveagent` — backend / crack pipeline
- `AMH Tech/pci_test/PCI-Calculation-API` — PCI segmentation backend
- `AMH Tech/pci_mobile_app/android_pci_survey_mvp_app_design.md` — **historical** standalone PCI app design (superseded by mode in this repo)

This app is the **field capture** client; heavy crack/PCI analytics run server-side after upload.

---

## 16. Verification checklist

### Any survey change
- [ ] Builds with `road_signs.tflite` present
- [ ] Required vs optional permissions still correct
- [ ] Start → pause/resume → stop → `metadata.json` + `summary.json`
- [ ] Force-stop / crash recovers or safely skips non-recoverable
- [ ] Video (if enabled) survives screen-off / background
- [ ] Auto-pause dwell/resume still works
- [ ] History export still shares via FileProvider
- [ ] No new secrets in docs; backend URL known for non-local tests

### Sign inventory
- [ ] With **image capture off**, driving past signs still fills `sign_sightings.jsonl` (this is the
      exact case that logged nothing before v1.5.0)
- [ ] `signs.json` row count matches physical signs, not frames or images
- [ ] Out-and-back drive: each sign appears once, `sightingCount: 2`
- [ ] No `signs.json` entry has `totalFrameCount` below `KEY_SIGN_MIN_FRAMES`
- [ ] Screen off mid-drive: sightings keep accumulating (tracking is service-owned)
- [ ] Force-stop recovery rebuilds `signs.json` with the same count as a clean run
- [ ] Overlay boxes still land on signs after the letterbox change

### Detections upload / mode interlock
- [ ] `adb shell run-as com.example.vianovaandroid cat shared_prefs/survey_settings.xml | grep -E 'pci_mode_enabled|enable_detection'` — never both `true`, whichever switch you toggle
- [ ] Both mode switches are greyed out while a survey is recording
- [ ] Detection survey → `survey_detections` row count matches `wc -l detections.jsonl` **and** the "EXPORT DETECTIONS (CSV)" count
- [ ] `image_reference` joins: `select count(*) from survey_detections d join survey_images i on i.survey_id = d.survey_id and i.filename = d.image_reference where d.survey_id = NN`
- [ ] PCI survey → `detections.jsonl` does **not** exist on device, `survey_detections` count is 0, and `survey.log` shows `DETECTIONS skipped -- PCI survey`
- [ ] PCI survey still fills `survey_images.compass_heading` + `metadata` (the two pipelines stay separate, not merely quiet)
- [ ] Airplane mode after the survey row inserts → `DETECTIONS 0/R ... failed: rows 0-499 (...)` in `survey.log`, survey still marked uploaded, no crash
- [ ] Logcat filter: `adb logcat -s SupabaseClient:D SurveyLogger:D | grep -i detection`

### PCI-specific
- [ ] Logcat: PCI bind, still ≥ ~3000 px wide, no VideoCapture / ImageAnalysis
- [ ] JPEG: GPS EXIF present, landscape, size matches on-device (no re-encode)
- [ ] `wc -l pci.jsonl` matches JPEG count; filenames resolve; `distanceFromLastM` near interval
- [ ] HUD shows `(auto)` when shutter cannot keep up
- [ ] eIRI matches a control run with PCI off
- [ ] Mid-survey force-stop recovers with `pciMode: true` and matching `pciRecordCount`
- [ ] Export ZIP: flat JPEGs + `pci.jsonl` + `manifest.json`

---

*Last refreshed against local working tree including PCI capture mode (README v1.4.0), the sign inventory (v1.5.0), and the `survey_detections` upload + PCI/detection interlock, on top of origin/main @ PR #11 (detection, video overlay, persistence/recovery, auto-pause, IRI calibration).*

*Device verification of the detections upload is still outstanding — it is proven by unit tests at
the parsing/mapping end and by curl against the live table at the wire end, but the on-device
CameraX → `detections.jsonl` → upload chain has not been run.*
