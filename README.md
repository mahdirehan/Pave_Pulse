# Paveagent - Android Road Survey App

Paveagent is a native Android application designed for road condition surveying. It leverages the device's GPS, accelerometer, and camera to collect data on International Roughness Index (IRI), speed, and location.

**Version:** 1.2.0
**Architecture:** Java + XML (Fragment-based)

## Features

- **Real-time eIRI Calculation**: Uses the official algorithm (`eIRI = 0.8 * peak + 0.5 * rms`) with 1-second windowing to estimate road roughness.
- **GPS Tracking**: Records high-accuracy GPS tracks during surveys.
- **Video Recording**: Option to record video simultaneously with sensor data.
- **Interval-Based Image Capture**: Automatically captures images at configurable distance intervals (5-100m) with GPS metadata in filenames.
- **Survey Management**: View, retry upload, and delete survey records.
- **Image Export**: Export survey images as ZIP files for sharing or download.
- **Storage Management**: Smart storage checks prevent data loss on low-storage devices.
- **Modern UI**: Material Design 3 interface with Mint/Linen theme.

## IRI Calculation Algorithm

The app implements the eIRI (estimated International Roughness Index) calculation matching the backend Python logic:

```
eIRI = α * peak + β * rms

Where:
  - α = 0.8 (peak weight)
  - β = 0.5 (RMS weight)
  - peak = maximum absolute vertical acceleration in 1-second window
  - rms = root mean square of vertical acceleration in 1-second window
```

This calculation is performed in real-time using the device's accelerometer at approximately 50Hz sampling rate.

## Project Structure

This project follows a standard Android MVVM-like architecture using Fragments and a central Manager for sensor logic.

### Key Components

- **`MainActivityNew.java`**: The main entry point that hosts the navigation and fragments.
- **`SurveyManager.java`**: Singleton class handling all sensor (Accelerometer) and GPS (LocationManager/FusedLocationProvider) logic.
- **`SplashActivity.java`**: Animated splash screen.

### Fragments (UI)

- **`HomeFragment`**: Dashboard showing total surveys and upload stats.
- **`ActiveSurveyFragment`**: HUD overlay for active recording (Speed, Distance, Time, IRI).
- **`SettingsFragment`**: Configuration for photo interval, video toggles, and units.
- **`UploadsFragment`**: List of past surveys with upload status.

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

## Permissions

The app requires the following permissions:
- `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`: For GPS tracking.
- `CAMERA`: For video recording and HUD background.
- `RECORD_AUDIO`: For video audio.
- `WRITE_EXTERNAL_STORAGE`: For saving survey data (on older Android versions).

---

## Changelog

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
- `ANDROID_INTEGRATION.md` - Updated with actual credentials and schema documentation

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
