# Paveagent - Android Road Survey App

Paveagent is a native Android application designed for road condition surveying. It leverages the device's GPS, accelerometer, and camera to collect data on International Roughness Index (IRI), speed, and location.

**Version:** 1.1.1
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
