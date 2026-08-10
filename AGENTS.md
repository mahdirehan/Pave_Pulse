# AGENTS.md — Paveagent Android App

Guidance for AI agents (and humans) updating this repo.

**Repo:** `https://github.com/vianova-smart/Paveagentmobileapp`  
**Package / applicationId:** `com.example.vianovaandroid`  
**Language / UI:** Java + XML (ViewBinding / DataBinding). No Kotlin, no Jetpack Compose.  
**Product:** Paveagent — road condition survey. Theme: mint + linen Material Design.  
**Docs:** Read this first, then `README.md` (features + changelog). Prefer **code** when docs conflict.

**Current product version (README):** 1.4.0 — PCI capture mode (local working tree; may not be pushed yet).  
**`app/build.gradle` `versionName`:** still `"1.0"` — update both when releasing.

---

## 1. What this app does

Field surveyors mount a phone in a vehicle. One survey session can:

1. Compute **eIRI** from accelerometer + GPS (LCMS-aligned pipeline).
2. Capture **distance-interval stills** (standard mode) with GPS in filenames.
3. Optionally record **continuous video** via a foreground service (survives background / screen-off).
4. Optionally run on-device **UAE road-sign YOLO** (TFLite) with live overlay + JSONL + post-survey video overlay.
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
   (+ PciStreamWriter in PCI mode)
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
| Settings keys | `SettingsActivity.java` | Public `KEY_*` constants. Prefs file: `"survey_settings"`. |
| Backend API | `data/PaveAgentApiClient.java` | checkIn → upload → notify → finish. |
| Storage / upload | `data/SupabaseClient.java` | Prefer new backend ops on API client. |
| Detection | `detection/YoloDetector.java` | Needs `assets/models/road_signs.tflite`. |
| Video box overlay | `worker/VideoOverlayWorker` + `video/*` | After save if video exists. |
| ZIP export | `worker/ImageZipWorker`, `worker/VideoZipWorker` | History; PCI ZIP includes `pci.jsonl` + `manifest.json`. |

---

## 3. Directory map

```
app/src/main/java/com/example/vianovaandroid/
  ViaNovaApp.java                 # Application; crash checkpoint + recovery
  SplashActivity.java             # LAUNCHER
  MainActivity.java               # Fragments + permissions
  SettingsActivity.java           # All KEY_* prefs
  CalibrationActivity.java
  SurveyHistoryActivity.java / SurveyDetailActivity.java
  survey/                         # Runtime + persistence
    SurveyManager.java
    SurveyForegroundService.java
    SurveyPersistence.java / SurveyRecoveryManager.java / SurveySessionWriter.java
    PciStreamWriter.java          # pci.jsonl
    GpsStreamWriter / IriStreamWriter / IntervalStreamWriter / DetectionStreamWriter
    SurveyCatalog / SurveyJsonlMerger / SurveyStorageTips / ...
  detection/                      # YOLO TFLite + overlays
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

**Secrets:** live in `SupabaseClient` (and Maps key in manifest). Never copy into markdown or logs. Rotate in source only.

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
| `KEY_ENABLE_DETECTION` / `KEY_SHOW_CONFIDENCE` / `KEY_MIN_CONFIDENCE` | Detection |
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
- `SupabaseClient.SURVEY_IMAGES_HAS_PCI_COLUMNS = false` until migration adds `compass_heading` + `metadata` on `survey_images`. Flipping early → PostgREST 400s swallowed → silent row loss.
- `handleAccelerometerReading` hits SharedPreferences ~50 Hz — do not copy that pattern.
- Most JSONL writers flush on main (location `getMainLooper()`); **`PciStreamWriter` does not**.
- PCI design doc under `pci_mobile_app/` proposed a separate Kotlin/Camera2 app — **rejected**; PCI mode lives here instead.

---

## 14. Change playbooks

### Add a setting
1. `KEY_*` + default in `SettingsActivity`
2. UI in `activity_settings.xml` + `strings.xml`
3. Read where behavior lives (`SurveyManager` / FGS / ActiveSurveyFragment)
4. README changelog if user-visible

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

### PCI-specific
- [ ] Logcat: PCI bind, still ≥ ~3000 px wide, no VideoCapture / ImageAnalysis
- [ ] JPEG: GPS EXIF present, landscape, size matches on-device (no re-encode)
- [ ] `wc -l pci.jsonl` matches JPEG count; filenames resolve; `distanceFromLastM` near interval
- [ ] HUD shows `(auto)` when shutter cannot keep up
- [ ] eIRI matches a control run with PCI off
- [ ] Mid-survey force-stop recovers with `pciMode: true` and matching `pciRecordCount`
- [ ] Export ZIP: flat JPEGs + `pci.jsonl` + `manifest.json`

---

*Last refreshed against local working tree including PCI capture mode (README v1.4.0) on top of origin/main @ PR #11 (detection, video overlay, persistence/recovery, auto-pause, IRI calibration).*
