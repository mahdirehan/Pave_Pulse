# Paveagent - Android Road Survey App

Paveagent is a native Android application designed for road condition surveying. It leverages the device's GPS, accelerometer, and camera to collect data on International Roughness Index (IRI), speed, and location.

**Version:** 1.0.0
**Architecture:** Java + XML (Fragment-based)

## Features

- **Real-time eIRI Calculation**: Uses the official algorithm (`eIRI = 0.8 * peak + 0.5 * rms`) with 1-second windowing to estimate road roughness.
- **GPS Tracking**: Records high-accuracy GPS tracks during surveys.
- **Video Recording**: Option to record video simultaneously with sensor data.
- **Survey Management**: View, retry upload, and delete survey records.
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

### 2025-12-23
- **UI Update**: Moved the real-time IRI readings display in `ActiveSurveyFragment` from the center of the screen to the top overlay (below the stats bar) for better visibility.
- **UI Update**: Resized IRI display elements (text size and padding) to be more compact.
- **Icon Update**: Updated the application launcher icon (`ic_launcher`) with the new Paveagent logo design and removed adaptive icon configuration to ensure consistent branding.

---

© 2025 Paveagent
