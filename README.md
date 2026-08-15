# Paveagent - Android Road Survey App

Paveagent is a native Android application designed for road condition surveying. It leverages the device's GPS, accelerometer, and camera to collect data on International Roughness Index (IRI), speed, and location.

**Version:** 1.4.0
**Architecture:** Java + XML (Fragment-based)

## Features

- **Real-time eIRI Calculation**: LCMS-aligned calibrated pipeline with gravity-vector projection, configurable noise gate, and distance-based windowing (5/10/15/20 m) to estimate road roughness along the road.
- **Exact Chainage**: IRI readings, image captures, and interval segments all fire at exact distance multiples (e.g., 10, 20, 30 m for a 10 m interval) using a high-frequency speed-integrated odometer. Invalid windows (speed out of range or insufficient samples) still emit flagged readings to keep the grid gap-free.
- **Survey Distance Interval**: Single configurable spacing (5, 10, 15, or 20 meters) for eIRI, image capture, and GPS interval export.
- **IRI Calibration Settings**: Fine-tune noise threshold, calibration factor, and baseline offset in Settings to align with LCMS ground-truth measurements.
- **GPS Tracking**: Records high-accuracy GPS tracks during surveys.
- **Video Recording**: Continuous video recording via foreground service architecture:
  - Survives app backgrounding and screen-off
  - Configurable quality (FHD/HD/SD) and audio toggle
  - Syncs with survey pause/resume
  - Smart export (direct MP4 or ZIP for multiple segments)
- **Interval-Based Image Capture**: Automatically captures images at configurable distance intervals (5-100m) with GPS metadata in filenames.
- **PCI Capture Mode**: High-resolution stills for backend Pavement Condition Index scoring, recorded in the same drive as the eIRI survey:
  - Tight distance intervals (1-10 m, default 3 m) at maximum still quality (q95, ~3200x2400)
  - GPS written into image EXIF; heading, spacing and accuracy logged per image in `pci.jsonl`
  - Adaptive interval widens automatically when the vehicle outruns the shutter, so coverage stays uniform
  - Camera mount height and measured pitch/roll recorded with the survey
  - Video recording and sign detection are disabled while active; eIRI recording is unaffected
- **Road Sign Inventory**: Collapses the live detection stream into one record per unique physical sign:
  - Fed from every analyzed frame, so it no longer depends on photo capture being enabled
  - A sign must appear in several consecutive frames to be counted, filtering one-frame false positives
  - Same-type signs within a merge radius count once, so driving a road twice does not double-count
  - Written to `signs.json` per survey, with a live unique-sign count in the survey HUD
  - Exportable as CSV from Survey History
- **Staged Cloud Upload**: Survey row → images → videos → private sensor archive, with partial-retry and error logging.
- **Survey Management**: View, retry upload, and delete survey records.
- **Media Export**: Export survey images and videos as ZIP files for sharing or download.
- **Storage Management**: Smart pre-flight and ongoing storage checks with low-storage alerts prevent data loss.
- **Modern UI**: Material Design 3 interface with Mint/Linen theme.

## IRI Calculation Algorithm

The app implements eIRI (estimated International Roughness Index) with an LCMS-aligned calibration pipeline in `SurveyManager.java`:

### Signal Processing Pipeline

1. Raw accelerometer `[x, y, z]` at ~50 Hz (`SENSOR_DELAY_GAME`)
2. Calibration offset applied (from sensor calibration prefs)
3. Low-pass gravity filter (configurable α, default 0.85)
4. Linear acceleration = calibrated − gravity
5. **Vertical acceleration** = dot product of linear accel onto gravity unit vector (orientation-independent, signed values)
6. Noise gate: zero samples where `|verticalAccel| < noiseThreshold` (default 0.02 m/s²)
7. Distance window (5/10/15/20 m, user setting in Settings → Survey Distance Interval): accumulate travel via speed × Δt on the accelerometer timeline; compute peak and RMS when the interval is reached (sample count varies with speed)
8. Speed gate: discard window if speed outside 20–100 km/h (configurable)

### eIRI Formula

```
rawIRI = (α × peak + β × rms) × vehicleMultiplier
eIRI   = max(0, rawIRI × calibrationFactor − baselineOffset)
```

For defaults, UI ranges, per-parameter effects, tuning workflow, and LCMS alignment guidance, see **[docs/IRI_CALIBRATION_AND_SENSITIVITY.md](docs/IRI_CALIBRATION_AND_SENSITIVITY.md)**.

Sensitivity and calibration parameters are adjustable in **Settings** (Advanced Sensitivity, IRI Calibration, Vehicle Type, Speed Limits, Survey Distance Interval) and take effect on the next survey start.

Exported `iriReadings` in `metadata.json` contain one eIRI value per distance window (`iriWindowMode: "distance"`, `iriIntervalMeters`, `surveyIntervalMeters`, `windowDistanceMeters`, `speedKmh`, plus GPS coordinates and `distanceKm` per entry).

### Exact Chainage (Phase 2)

The app now uses **exact distance-based chainage**: for a 10 m interval, readings are labeled at exactly 10 m, 20 m, 30 m, etc. — never 10.7 m or 19.3 m. This is achieved by:

1. **Single high-frequency odometer**: Distance is accumulated at ~50 Hz via `(speed × Δt)` in the accelerometer callback, regardless of speed validity.
2. **Chainage ticks at exact multiples**: When the odometer crosses each interval boundary, a "chainage tick" fires that simultaneously:
   - Emits an IRI reading with nominal `distanceKm = tickCount × interval / 1000`
   - Triggers image capture (if GPS accuracy is adequate)
   - Records an interval segment with exact `distanceMeters = interval`
3. **Validity flags**: Each IRI reading includes:
   - `valid` (boolean): true if the reading is trustworthy (enough samples and speed in valid range)
   - `flagReason` (string, optional): `"insufficient_samples"` or `"speed_out_of_range"` when `valid=false`
4. **Gap-free grid**: Invalid windows still emit a reading with `eIRI=0` and the flag set, ensuring the distance grid has no gaps.
5. **Trailing partial**: The final reading at survey end uses actual `totalDistance` (not a grid multiple) since it represents a partial window shorter than one interval.

This design ensures that IRI distances are directly comparable to LCMS chainage without post-processing alignment.

## IRI Interval Re-aggregation (frontend only)

Server-side eIRI re-processing/re-calibration has been removed. IRI is computed once by the mobile app; the frontend re-aggregates those readings to a user-chosen reporting interval entirely client-side (preview + CSV export, nothing persisted).

- **Data source:** the browser reads per-reading IRI from the `public.survey_iri_readings` view (derived from `survey.json_metadata->'iriReadings'`, no raw sensor arrays). See [supabase/README.md](supabase/README.md).
- **Re-aggregation:** IRI is length-weighted-averageable, so readings are bucketed by distance into the chosen interval; coarsening (e.g. 10 m to 20 m) is exact, finer/non-multiple targets are approximate.


## Project Structure

This project follows a standard Android MVVM-like architecture using Fragments and a central Manager for sensor logic.

### Key Components

- **`MainActivity.java`**: The main entry point that hosts the navigation and fragments.
- **`SurveyManager.java`**: Singleton class handling all sensor (Accelerometer) and GPS (LocationManager/FusedLocationProvider) logic, plus PCI capture pacing.
- **`SurveyForegroundService.java`**: Owns the CameraX session (preview, image capture, video) for the duration of a survey.
- **`PciStreamWriter.java`**: Writes `pci.jsonl`, one record per saved PCI still.
- **`SplashActivity.java`**: Animated splash screen.

### Fragments (UI)

- **`HomeFragment`**: Dashboard showing total surveys and upload stats.
- **`ActiveSurveyFragment`**: HUD overlay for active recording (Speed, Distance, Time, IRI, PCI status).
- **`UploadsFragment`**: List of past surveys with upload status.

Settings live in **`SettingsActivity`** (not a fragment): capture and PCI intervals, video toggles, detection, auto-pause, and IRI calibration.

### Data Layer

- **`SurveyDatabase`**: Room database for storing survey metadata.
- **`Survey`**: Entity representing a single survey session.

## UI Design

The app uses a custom Material theme defined in `res/values/themes.xml` and `res/values/colors.xml`:

- **Primary Color**: Mint Green (`#6EC4B8`)
- **Background**: Linen/Cream (`#F5F0E8`)
- **Action Color**: Red (`#D32F2F`) for recording controls

## Installation

1. Open the project in Android Studio.
2. Sync Gradle files.
3. Build and run on a physical device (Emulators may not support all sensors).

## Documentation

- **[IRI Calibration & Sensitivity](docs/IRI_CALIBRATION_AND_SENSITIVITY.md)** — tuning guide for eIRI parameters (α, β, noise gate, calibration factor, baseline offset, vehicle multipliers, and related settings)
- **[Web UI Media Integration](docs/WEB_UI_MEDIA_INTEGRATION.md)** — media upload and web UI integration
- **[Supabase](supabase/README.md)** — database schema and survey metadata

## Permissions

The app requires the following permissions:

**Required (app blocks if denied):**
- `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`: For GPS tracking
- `CAMERA`: For video recording and image capture

**Optional (graceful degradation if denied):**
- `RECORD_AUDIO`: For video audio (video records without audio if denied)
- `POST_NOTIFICATIONS` (Android 13+): For low-storage alerts (falls back to Toast if denied)
- `WRITE_EXTERNAL_STORAGE`: For saving survey data (on older Android versions)

**Foreground Service (declared in manifest):**
- `FOREGROUND_SERVICE`: For background video recording
- `FOREGROUND_SERVICE_CAMERA`: Camera access in foreground service
- `FOREGROUND_SERVICE_MICROPHONE`: Audio recording in foreground service
- `FOREGROUND_SERVICE_LOCATION`: Location tracking in foreground service

---

## Changelog

### 2026-08-12 (v1.5.0) - Road Sign Inventory

#### Overview
Turned road sign detection into an actual **inventory of unique physical signs**. The detector was
already identifying sign type correctly; the problem was what happened to its output.

#### The bug this fixes
Detections were only written when a distance-interval still was captured — the live analyzer ran at
5-30 fps and everything it saw between capture points was discarded. Two consequences:

- A sign that fell between two capture points was never recorded.
- With image capture disabled, detection ran and drew boxes on screen but logged **nothing**.

`detections.jsonl` was therefore a per-image log, not a record of which signs are on a road.

#### New Features
- **Sign inventory** (Settings → Road Sign Detection → Sign Inventory, default on):
  - `SignTracker` consumes every analyzed frame in the foreground service, so tracking continues
    with the screen off and works regardless of image capture.
  - Consecutive detections of the same class become one *sighting*; sightings of the same class
    within the merge radius (default 25 m) become one *sign*, so an outbound and return pass
    produce one row with `sightingCount: 2`.
  - Sightings seen in fewer than the configured number of frames (default 3) are discarded. Real
    signs persist across many frames; one-frame false positives do not.
  - Live unique-sign count in the survey HUD.
- **New settings**: Build Sign Inventory, Frames to Confirm (1-10), Merge Radius (5-100 m).
- **New artifacts**: `sign_sightings.jsonl` (streamed, crash-durable) and `signs.json` (derived at
  finalize, and rebuilt identically during crash recovery). `summary.json` gains `uniqueSignCount`.
- **New export**: sign inventory CSV, one row per unique sign, from Survey History.

#### Detection Accuracy Fixes
- **Letterbox instead of stretch.** Frames were being squashed to the model's square input, which
  compresses a 16:9 frame ~1.78x horizontally — circular signs reached the model as ellipses it was
  never trained on. Now scaled with aspect ratio preserved and padded to the Ultralytics fill
  colour, with box coordinates mapped back out of the padding.
- **Model input size read from the model.** Previously hardcoded to 320. A model exported at
  `imgsz=416` or `640` is now an asset swap with no code change — relevant because a 40 px sign in
  a 1080p frame arrives only ~13 px wide at 320.

#### Notes
- PCI mode still produces no inventory: detection is force-disabled there so the JPEG reaches the
  backend unmodified. Unchanged by design.
- Sign position is the vehicle's GPS at peak confidence, not the sign's roadside position.
- `signs.json` is not uploaded yet — it needs a `survey_signs` table on the backend first.

### 2026-08-09 (v1.4.0) - PCI Capture Mode

#### Overview
Added a PCI (Pavement Condition Index) capture mode so a single survey drive can produce both eIRI
data and the high-resolution still imagery the backend segmentation model needs. Previously this
would have required a second drive with a separate app.

#### New Features
- **PCI capture mode** (Settings → PCI Capture Mode). While active:
  - Binds only Preview + ImageCapture at `MAXIMIZE_QUALITY`, JPEG q95, targeting ~3200x2400
    (matching the analysis model), forced to landscape output. An optional
    "Use Maximum Camera Resolution" toggle uses the sensor's largest still size instead.
  - Video recording and road-sign detection are forced off. The detection path re-encodes JPEGs at
    q85 and draws boxes into the pixels, which corrupts the segmentation input; binding
    VideoCapture costs still resolution on most devices.
  - eIRI/accelerometer recording is camera-independent and continues unchanged.
- **GPS EXIF on captured stills** via `ImageCapture.Metadata.setLocation()` — injected while
  CameraX writes the file, with no re-encode.
- **`pci.jsonl` sidecar**: one record per saved image — `{seq, filename, timestamp, lat, lng,
  accuracy, headingDeg, headingSource, speedKmh, distanceFromLastM}`. Written off the main thread.
- **Adaptive capture interval**: captures are serial, so the tightest achievable spacing is
  `speed x shutter latency`. When the configured interval is unattainable the effective interval
  widens instead of dropping triggers, keeping coverage uniform. The HUD shows the live spacing
  (`Recording PCI · 5.0 m (auto) · 142 imgs`) and a throttled toast suggests a sustainable speed.
- **Mount metadata**: configurable camera height, plus pitch/roll measured from averaged gravity
  over ~2 s at survey start (only accepted while stationary; otherwise flagged invalid).
- **Compass heading** from GPS course-over-ground above ~7 km/h, recorded per image and sent to the
  backend `notify-upload` endpoint.
- **Export manifest**: PCI ZIP exports now contain `pci.jsonl`, `metadata.json` and a generated
  `manifest.json` describing the camera, mount, capture settings and which EXIF tags are present.

#### Improvements
- `imagesCaptured` is now written to `metadata.json` and `summary.json` for **all** surveys — it
  previously existed only in `session.json`.
- PCI surveys raise the low-storage floor to 2 GB (warning at 5 GB); the 100 MB image-only floor is
  seconds of recording at 4-6 MB per still.
- Supabase image upload now reads `.jpeg`/`.png` as well as `.jpg`, matching the ZIP export filter,
  and prefers `pci.jsonl` over filename parsing for coordinates and timestamps.

#### Notes / Constraints
- **PCI spacing is a separate preference.** `KEY_CAPTURE_INTERVAL` also drives IRI interval
  segmentation, so PCI uses `KEY_PCI_CAPTURE_INTERVAL` to avoid changing eIRI granularity.
- **Heading is GPS-only.** Magnetometer fusion was deliberately left out — inside a steel vehicle,
  beside speaker magnets and an often-magnetic mount, it adds error rather than accuracy.
- **`compass_heading` / `metadata` columns are gated off.** `SupabaseClient` writes them only when
  `SURVEY_IMAGES_HAS_PCI_COLUMNS` is `true`; set it once the `survey_images` migration lands.
- Sustainable survey speed depends on per-device shutter latency and should be measured on the
  target handset before committing to an interval.

#### New Settings (PCI Capture Mode section)
| Setting | Range | Default |
|---------|-------|---------|
| PCI Capture Mode | on/off | off |
| PCI Capture Interval | 1-10 m (0.5 step) | 3.0 m |
| Camera Mount Height | 0.8-2.5 m (0.05 step) | 1.40 m |
| Use Maximum Camera Resolution | on/off | off |

#### Files Added
- `survey/PciStreamWriter.java`

#### Files Modified
- `SettingsActivity.java`, `res/layout/activity_settings.xml` — PCI settings card
- `survey/SurveyForegroundService.java` — PCI extras, `bindPciUseCases()`, retained `Camera` handle
- `ui/survey/ActiveSurveyFragment.java` — mode plumbing, EXIF metadata, latency measurement, skip
  counting, PCI HUD status, PCI storage thresholds
- `survey/SurveyManager.java` — PCI interval + adaptive pacing, heading, `pci.jsonl` writer and
  executor, mount orientation, faster location updates in PCI mode
- `survey/SurveySessionWriter.java` — PCI fields on `SessionSnapshot` (guarded, so non-PCI
  `session.json` is unchanged)
- `survey/SurveyPersistence.java` — image count + PCI block in both the completed and recovered paths
- `survey/SurveyRecoveryManager.java` — `pci.jsonl` recovery heuristics
- `worker/ImageZipWorker.java` — sidecars + `manifest.json`
- `data/SupabaseClient.java` — PCI-aware image rows, `notify-upload` wiring
- `app/build.gradle` — `androidx.exifinterface:exifinterface:1.3.7`

### 2026-06-18 12:45 (v1.3.1) - IRI Calibration & LCMS Alignment

#### Overview
Recalibrated the eIRI calculation pipeline to align with LCMS (Laser Crack Measurement System) ground-truth values. Targets ≥65% of readings within ±30% of LCMS across all road roughness categories while preserving peak detection timing.

#### Algorithm Changes
- **Gravity-vector projection**: Replaced `sqrt(x² + y²)` magnitude with signed dot-product onto gravity unit vector — orientation-independent true vertical acceleration, eliminating the always-positive noise floor on smooth roads.
- **Configurable noise gate**: Dead-band threshold raised from 0.02 to 0.10 m/s² (default) to filter MEMS sensor noise floor (0.05–0.15 m/s²).
- **Recalibrated eIRI formula**: Added post-calculation `calibrationFactor` (default 0.80) and `baselineOffset` (default 0.0); reduced β default from 0.50 to 0.30.
- **Configurable gravity filter**: Gravity low-pass α now configurable (default 0.90, was hardcoded 0.85).

#### New Settings (IRI Calibration Section)
- **Noise Threshold** slider (0.02–0.30 m/s², default 0.10)
- **Calibration Factor** slider (0.50–1.50, default 0.80)
- **Baseline Offset** slider (0.0–1.0, default 0.0)
- **Reset to Calibrated Defaults** button (sets α=0.80, β=0.30, noise=0.10, factor=0.80, offset=0.0)

#### Validation Targets (vs LCMS Field Data)
| Metric | Before | Target |
|--------|--------|--------|
| Within ±30% | 50.0% | ≥ 65% |
| Smooth road avg excess | +0.494 | < +0.10 |
| Rough road avg deficit | −0.552 | < −0.20 |
| Very rough ratio | 0.38× | > 0.75× |

#### Constraints Preserved
- Peak timing/position alignment (no output smoothing)
- 1-second window duration unchanged
- `IRISegment` and `SurveyResult` interfaces unchanged
- Real-time performance (~50 Hz, no FFT)
- Speed gate logic unchanged

#### Files Modified
- `SurveyManager.java` — Gravity projection, noise gate, calibrated formula, new preference loading
- `SettingsActivity.java` — IRI calibration keys, sliders, reset-to-defaults logic
- `activity_settings.xml` — New IRI Calibration card with three sliders and reset button
- `strings.xml` — Labels and help text for calibration controls

#### Planned (PR 2 — after field validation)
- Virtual sensor fusion (`TYPE_LINEAR_ACCELERATION` / `TYPE_GRAVITY`) with device fallback
- Optional speed-dependent compensation

---

### 2026-05-27 04:10 (v1.3.0) - Video Recording Feature

#### New Features
- **Continuous Video Recording**: Surveys now simultaneously record video alongside interval-based image capture.
  - Single continuous MP4 file per survey session
  - Survives app backgrounding, screen-off, and activity recreation via foreground service architecture
  - Video continues recording reliably even when navigating away from the app

- **Video Settings**: New configuration options in Settings screen:
  - **Enable Video**: Master toggle to enable/disable video recording
  - **Enable Audio**: Toggle audio recording (on by default, muted when denied `RECORD_AUDIO` permission)
  - **Video Quality**: Selectable quality - FHD (1080p, default), HD (720p), SD (480p)

- **Video Pause/Resume**: Video recording pauses and resumes in sync with survey pause/resume:
  - Accurate tracking of actual recorded duration (excludes paused time)
  - Visual feedback with "VIDEO REC" (red) and "VIDEO PAUSED" (orange) HUD indicators

- **Storage Safety**:
  - **Pre-flight Check**: Warns before survey start if storage is insufficient for video recording
  - **Ongoing Watchdog**: 30-second interval storage monitoring during recording
  - **Critical Low-Storage Alert**: Notification + auto-stop when storage drops below 300MB
  - **Graceful Degradation**: Option to continue survey without video if storage is low

- **Smart Video Export**: New "VIDEO" button in Survey History:
  - **Single MP4**: Direct share/save without zipping (optimized for single video files)
  - **Multiple Segments**: Automatically zips multiple video files with progress indicator
  - **MediaStore Integration**: Videos visible in device gallery/Files app

#### Technical Architecture
- **SurveyForegroundService**: New `LifecycleService` that owns CameraX session and recording lifecycle
  - Persistent notification during recording
  - `PARTIAL_WAKE_LOCK` to prevent CPU sleep
  - Background `HandlerThread` for I/O operations
  - `LocalBinder` for fragment communication

- **CameraX VideoCapture**: Configured with `QualitySelector` and fallback strategy
  - Hardware compatibility check via `isUseCasesCombinationSupported()`
  - Graceful fallback if Preview+ImageCapture+VideoCapture not supported

- **Permissions**: New runtime permissions with graceful degradation:
  - `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CAMERA`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_LOCATION`
  - `POST_NOTIFICATIONS` (Android 13+) - falls back to Toast if denied
  - `RECORD_AUDIO` - records without audio if denied

#### Files Added
- `survey/SurveyForegroundService.java` - Foreground service for reliable video recording
- `worker/VideoZipWorker.java` - Background worker for multi-file video ZIP creation
- `res/drawable/ic_videocam.xml` - Video camera icon
- `res/drawable/bg_video_rec_pill.xml` - Red recording indicator background
- `res/drawable/bg_video_paused_pill.xml` - Orange paused indicator background

#### Files Modified
- `AndroidManifest.xml` - Added foreground service permissions and service declaration
- `MainActivity.java` - Updated permission handling (required vs optional permissions)
- `SettingsActivity.java` - Added video settings (enable, audio, quality)
- `activity_settings.xml` - Added Video Recording settings section
- `SurveyManager.java` - Added video result tracking (`videoFilePath`, `videoDurationMs`, `videoSizeBytes`)
- `ActiveSurveyFragment.java` - Refactored as thin client binding to foreground service
- `fragment_active_survey.xml` - Added VIDEO REC/PAUSED HUD badge
- `SurveyHistoryActivity.java` - Added smart video export functionality
- `survey_list_item.xml` - Added "VIDEO" export button
- `app/build.gradle` - Added `lifecycle-service:2.6.2` dependency

---

### 2025-12-30 11:45 (v1.2.4) - Screen Wake Lock
#### New Features
- **Keep Screen On**: Added a configurable setting to force the screen to stay on during active surveys. This prevents the OS from putting the device to sleep and interrupting sensor data collection, as recommended for reliable road surveying.
- **General Settings**: New settings section for general app behavior configuration.

#### Files Modified
- `SettingsActivity.java` & `activity_settings.xml` - Added "Keep Screen On" toggle.
- `ActiveSurveyFragment.java` - Implemented window flag logic to enforce wake lock based on user preference.

### 2025-12-30 11:30 (v1.2.3) - Enhanced Survey Settings
#### New Features
- **Vehicle Configuration**: Added ability to select vehicle type (Sedan, SUV, Van, Truck, Motorcycle) which applies specific calibration multipliers to IRI calculations.
- **Speed Limits**: Configurable minimum and maximum speed thresholds (20-100 km/h). Data recorded outside these limits is now automatically filtered to ensure validity.
- **Advanced Sensitivity Control**: New "Advanced Sensitivity" settings allow fine-tuning of the IRI calculation algorithm:
  - Adjustable Alpha (Peak Weight)
  - Adjustable Beta (RMS Weight)
- **Settings UI Overhaul**: completely redesigned Settings screen with card-based layout, sliders, and intuitive controls.

#### Files Modified
- `SurveyManager.java` - Implemented dynamic vehicle multipliers and speed filtering logic.
- `SettingsActivity.java` - Added logic for handling new vehicle and sensitivity preferences.
- `activity_settings.xml` - Redesigned layout with new configuration cards.
- `res/values/arrays.xml` - Added vehicle types and speed range resources.

### 2025-12-29 14:00 (v1.2.2) - Survey Pause/Resume
#### New Features
- **Pause/Resume Functionality**: Users can now pause an active survey and resume it later.
  - Added "Pause" button to the active survey HUD.
  - Pausing stops data recording and image capture but keeps the survey session active.
  - Resume continues from where it left off, maintaining accurate duration and distance calculations.
  - Real-time sensor readings continue to update on the HUD even while paused (visual only).

#### Technical Improvements
- **State Management**: Updated `SurveyManager` to handle `isPaused` state and track `totalPausedTime`.
- **Data Integrity**: Ensure statistics (IRI, distance, average speed) correctly exclude paused duration.

#### Files Modified
- `SurveyManager.java` - Added pause/resume logic and state tracking.
- `ActiveSurveyFragment.java` - Added pause button logic and UI updates.
- `fragment_active_survey.xml` - Added Pause button to layout.
- `res/drawable/ic_pause.xml` - Added pause icon vector asset.

### 2025-12-28 14:00 (v1.2.1) - Survey Image Sync to Supabase

#### New Features
- **Automated Image Upload**: Survey images are now automatically uploaded to Supabase Storage after survey data sync.
- **Image Metadata Tracking**:
  - Images are indexed in the `survey_images` table with GPS coordinates and timestamps.
  - Survey `meta_data` is updated with references to all uploaded images.

#### Technical Improvements
- **Batch Upload Orchestration**: Implemented sequential async upload for survey images to ensure reliability.
- **Supabase Storage Integration**: Direct upload to `survey-images` bucket using Supabase REST API.
- **Robust Error Handling**: Image upload failures are logged but do not block the main survey data upload success flow.

#### Files Modified
- `SupabaseClient.java` - Added image upload methods (`uploadImageToStorage`, `uploadSurveyImages`), DB insertion logic (`insertSurveyImageRecord`), and updated survey upload flow to trigger image sync.

### 2025-12-26 14:30 (v1.2.0) - Backend API Integration & Supabase MCP Update

#### New Features
- **Backend API Integration**: Added `PaveAgentApiClient.java` for communication with PaveAgent backend API.
  - `checkIn()` - Start a new survey session with the backend
  - `uploadSurveyData()` - Upload complete survey data including sensor readings
  - `notifyImageUpload()` - Notify backend about images uploaded to Supabase Storage
  - `finishSurvey()` - Complete survey and trigger backend processing
  - `getSurveyStatus()` - Query survey processing status

- **Supabase MCP Integration**: Updated Supabase credentials via MCP (Model Context Protocol).
  - New project URL: `https://avqlakqdqmjfwwpvklep.supabase.co`
  - New publishable key format for improved security
  - Legacy anon key preserved for backward compatibility

#### Database Schema Updates
- Extended `survey` table with mobile-specific fields:
  - Device and surveyor identification (`device_id`, `surveyor_id`, `client_survey_id`)
  - IRI metrics (`average_iri`, `max_iri`)
  - Speed metrics (`average_speed`, `max_speed`)
  - Location bounds (`start_latitude/longitude`, `end_latitude/longitude`)
  - Sensor data arrays (`gps_path`, `speeds`, `vertical_accelerations`, etc.)
- Added `survey_images` table for image metadata tracking
- Added `survey_intervals` table for detailed interval-based IRI data

#### Architecture Changes
- Migrated from direct Supabase REST API to Backend API pattern
- Supabase Storage still used directly for image uploads (performance optimization)
- Backend handles all database operations for better security and validation

#### Files Added
- `data/PaveAgentApiClient.java` - Backend API client with callback-based async methods

#### Files Modified
- `data/SupabaseClient.java` - Updated Supabase credentials

---

### 2025-12-24 10:30 (v1.1.2) - Metadata Structure Optimization

#### Improvements
- **Metadata Structure Overhaul**: Reorganized `metadata.json` to be more structured and comprehensive.
  - Root object now contains summarized identity, time, and aggregate stats.
  - Interval segments are grouped logically by Time, Location, Speed, Acceleration, and IRI.
  - **Full Data Recording**: ensured `maxSpeed`, `maxIRI`, and raw array data (`gpsPath`, `iriValues`) are correctly recorded for every interval.
- **Duplicate Data Cleanup**: Removed redundant fields (`surveyId`, `surveyName`) from individual interval objects to reduce file size and improve clarity.

#### Files Modified
- `MainActivity.java` - Refactored `saveSurvey` method to organize JSON construction.
- `SurveyManager.java` - Updated to support robust interval data collection.

---

### 2025-12-23 16:30 (v1.1.1) - Critical Bug Fixes & KML Support

#### Bug Fixes
- **Fixed Crash on Background Updates**: Resolved `NullPointerException` in `SurveyManager` by adding robust null checks for listener callbacks ensuring app stability when fragments are destroyed while sensor updates are pending.
- **Fixed ZIP Sharing Crash**: Resolved `IllegalArgumentException` by correctly exposing the application cache directory in `file_paths.xml`, allowing generated image ZIPs to be shared via `FileProvider`.
- **Fixed Security Permissions**: Resolved `SecurityException` on Android 10+ during file sharing by properly attaching `ClipData` to sharing Intents, ensuring read permissions are correctly granted to target applications.

#### New Features
- **KML Generation**: Implemented automatic KML file generation for all new surveys. Surveys now export a standard `.kml` file containing the GPS track, which can be viewed in Google Earth or other GIS tools.

#### Files Modified
- `SurveyManager.java` - Added null safety checks for all background thread callbacks.
- `SurveyHistoryActivity.java` - Updated sharing intents with `ClipData` security fix.
- `MainActivity.java` - Added `generateKml()` method to the survey saving workflow.
- `res/xml/file_paths.xml` - Added `<cache-path>` configuration.

---

### 2025-12-23 (v1.1.0) - Image Capture Feature Release

#### New Features
- **Interval-Based Image Capture**: Automatically captures images during surveys at user-configurable distance intervals.
  - Configurable interval from 5m to 100m via Settings
  - Images saved with metadata-rich filenames: `img_{timestamp}_{lat}_{long}_{accuracy}.jpg`
  - GPS accuracy validation (only captures when accuracy < 20m)
  - Vibration feedback on successful capture

- **Storage Management System**: 
  - Checks available storage before each capture
  - Warning at 200MB free space
  - Blocks capture at 100MB to prevent data loss
  - User-friendly dialogs for low storage conditions

- **Image Export (ZIP)**:
  - New "IMAGES" button in Survey History for each survey
  - Background ZIP creation using WorkManager
  - Real-time progress dialog during export
  - Share via Android share sheet (email, cloud storage, etc.)

- **Settings Enhancement**:
  - New "Image Capture Settings" section with interval slider
  - Visual feedback with current interval value display
  - Toast confirmation when interval is changed

#### Technical Improvements
- Added `ImageZipWorker` for background ZIP creation with progress updates
- CameraX configured with HD resolution (1920x1080) and 85% JPEG quality
- Retry logic for transient capture failures (up to 3 attempts)
- WorkManager dependency added for reliable background processing

#### Files Added
- `worker/ImageZipWorker.java` - Background ZIP creation worker

#### Files Modified
- `SurveyManager.java` - Added image capture triggering logic
- `ActiveSurveyFragment.java` - Added CameraX ImageCapture and storage checks
- `SettingsActivity.java` - Added capture interval configuration
- `SurveyHistoryActivity.java` - Added image export functionality
- `activity_settings.xml` - Added interval slider UI
- `survey_list_item.xml` - Added export images button
- `build.gradle.kts` - Added WorkManager dependency

---

### 2025-12-23 (v1.0.1)
- **UI Update**: Moved the real-time IRI readings display in `ActiveSurveyFragment` from the center of the screen to the top overlay (below the stats bar) for better visibility.
- **UI Update**: Resized IRI display elements (text size and padding) to be more compact.
- **Icon Update**: Updated the application launcher icon (`ic_launcher`) with the new Paveagent logo design and removed adaptive icon configuration to ensure consistent branding.

---

© 2025 Paveagent
