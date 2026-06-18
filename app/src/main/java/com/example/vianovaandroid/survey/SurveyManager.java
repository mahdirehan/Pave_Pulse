package com.example.vianovaandroid.survey;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;

import com.example.vianovaandroid.detection.Detection;
import com.example.vianovaandroid.detection.DetectionMetadata;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * SurveyManager - Handles GPS, Sensor data collection and survey recording.
 * Extracted from MainActivity to support Fragment-based architecture.
 * Updated with interval-based image capture support.
 */
public class SurveyManager implements SensorEventListener, LocationListener {
    private static final String TAG = "SurveyManager";
    
    // Singleton instance
    private static SurveyManager instance;
    
    // Context
    private final Context context;
    
    // Managers
    private SensorManager sensorManager;
    private LocationManager locationManager;
    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;
    
    // Sensors
    private Sensor accelerometer;
    
    // State
    private boolean isRecording = false;
    private boolean isPaused = false;
    private long pauseStartTime = 0;
    private long totalPausedTime = 0;
    private String currentSurveyName;
    private String currentSurveyId;
    private long startTime;
    private List<Location> locationPoints = new ArrayList<>();
    
    // Sensor values
    private float[] gravityValues = new float[3];
    private float[] linearAcceleration = new float[3];
    private float smoothedVerticalAccel = 0f;
    private float smoothedHorizontalAccel = 0f;
    
    // GPS values
    private double currentLatitude = 0.0;
    private double currentLongitude = 0.0;
    private float currentSpeed = 0f;
    private float currentAccuracy = 0f;
    private double totalDistance = 0.0;
    private Location lastLocation = null;
    
    // ==================== Image Capture Settings ====================
    private static final String PREFS_SURVEY_SETTINGS = "survey_settings";
    private static final String KEY_CAPTURE_INTERVAL = "capture_interval_meters";
    private static final float DEFAULT_CAPTURE_INTERVAL = 5.0f;
    private static final float GPS_ACCURACY_THRESHOLD = 20.0f; // Only use accurate locations
    
    private float captureIntervalMeters = DEFAULT_CAPTURE_INTERVAL;
    private Location lastCaptureLocation = null;
    private int imagesCaptured = 0;

    // ==================== Video Capture Result ====================
    // Populated by SurveyForegroundService on VideoRecordEvent.Finalize. Read at stopSurvey()
    // time to embed in SurveyResult. Null when video was disabled or hardware unsupported.
    @Nullable private String videoFilePath = null;
    private long videoDurationMs = 0L;
    private long videoSizeBytes  = 0L;
    
    // IRI calculation
    private float currentIRI = 0f;
    private float maxIRI = 0f;
    private float iriSum = 0f;
    private int dataPoints = 0;
    
    // ==================== eIRI Windowed Calculation (matching Python iricode.py) ====================
    // Algorithm: eIRI = alpha * peak + beta * rms
    // Window: 1 second of vertical acceleration data
    private float iriAlpha = 0.8f;  // Peak weight
    private float iriBeta = 0.5f;   // RMS weight
    private static final int IRI_WINDOW_SIZE_MS = 1000; // 1 second window
    
    // Advanced settings
    private float minSpeedKmh = 20f;
    private float maxSpeedKmh = 100f;
    private float vehicleMultiplier = 1.0f;
    
    // Buffer for vertical acceleration readings within the current window
    private final List<Float> verticalAccelBuffer = new ArrayList<>();
    private long windowStartTime = 0;
    
    // Store all eIRI segments for export (matching Python output structure)
    private final List<IRISegment> iriSegments = new ArrayList<>();

    // ==================== Road Sign Detection Log ====================
    /**
     * Capped, append-only log of road sign detections gathered by the YOLO
     * pipeline during this survey. Persisted to {@code detections.json} when
     * the survey is saved and exported to CSV from Survey History.
     *
     * <p>Cap exists so that a long survey on a busy road can't OOM the app.
     * Once {@link #MAX_DETECTIONS} is reached, additional detections are
     * silently dropped (a warning is logged once).
     */
    private final List<DetectionMetadata> detectionLog = new ArrayList<>();
    private static final int MAX_DETECTIONS = 10_000;
    private long detectionFrameCounter = 0L;
    private boolean detectionLogFullWarned = false;

    // ==================== Interval Data Recording ====================
    private final List<IntervalSegment> intervalSegments = new ArrayList<>();
    
    // Current interval buffers
    private long intervalStartTime;
    private Location intervalStartLocation;
    private Location lastIntervalEndLocation = null; // Tracks interval boundaries independently from image capture
    private final List<Location> intervalPath = new ArrayList<>();
    private final List<Float> intervalSpeeds = new ArrayList<>();
    private final List<Float> intervalVerticalAccels = new ArrayList<>();
    private final List<Float> intervalHorizontalAccels = new ArrayList<>();
    private final List<Float> intervalIRIs = new ArrayList<>();

    /**
     * Represents a detailed data segment for a specific distance interval
     */
    public static class IntervalSegment {
        public final String surveyId;
        public final String surveyName;
        public final long startTime;
        public final long endTime;
        public final double startLatitude;
        public final double startLongitude;
        public final double endLatitude;
        public final double endLongitude;
        public final double totalDistance;
        public final float averageSpeed;
        public final float maxSpeed;
        public final float averageVerticalAcceleration;
        public final float averageHorizontalAcceleration;
        public final float maxVerticalAcceleration;
        public final float maxHorizontalAcceleration;
        public final float averageIRI;
        public final float maxIRI;
        public final List<List<Double>> gpsPath;
        public final List<Float> speeds;
        public final List<Float> verticalAccelerations;
        public final List<Float> iriValues;

        public IntervalSegment(String surveyId, String surveyName, long startTime, long endTime,
                             double startLatitude, double startLongitude, double endLatitude, double endLongitude,
                             double totalDistance, float averageSpeed, float maxSpeed,
                             float averageVerticalAcceleration, float averageHorizontalAcceleration,
                             float maxVerticalAcceleration, float maxHorizontalAcceleration,
                             float averageIRI, float maxIRI,
                             List<List<Double>> gpsPath, List<Float> speeds, List<Float> verticalAccelerations,
                             List<Float> iriValues) {
            this.surveyId = surveyId;
            this.surveyName = surveyName;
            this.startTime = startTime;
            this.endTime = endTime;
            this.startLatitude = startLatitude;
            this.startLongitude = startLongitude;
            this.endLatitude = endLatitude;
            this.endLongitude = endLongitude;
            this.totalDistance = totalDistance;
            this.averageSpeed = averageSpeed;
            this.maxSpeed = maxSpeed;
            this.averageVerticalAcceleration = averageVerticalAcceleration;
            this.averageHorizontalAcceleration = averageHorizontalAcceleration;
            this.maxVerticalAcceleration = maxVerticalAcceleration;
            this.maxHorizontalAcceleration = maxHorizontalAcceleration;
            this.averageIRI = averageIRI;
            this.maxIRI = maxIRI;
            this.gpsPath = gpsPath;
            this.speeds = speeds;
            this.verticalAccelerations = verticalAccelerations;
            this.iriValues = iriValues;
        }
    }
    
    /**
     * Represents a single eIRI segment (1 second window)
     */
    public static class IRISegment {
        public final int id;
        public final long timestamp;
        public final double latitude;
        public final double longitude;
        public final float eIRI;
        public final double distanceKm;

        public IRISegment(int id, long timestamp, double latitude, double longitude, float eIRI, double distanceKm) {
            this.id = id;
            this.timestamp = timestamp;
            this.latitude = latitude;
            this.longitude = longitude;
            this.eIRI = eIRI;
            this.distanceKm = distanceKm;
        }
    }
    
    // Listener - Marked as volatile for thread safety
    private volatile SurveyDataListener listener;
    
    // Handler for UI updates
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    
    /**
     * Interface for survey data updates
     */
    public interface SurveyDataListener {
        void onSpeedUpdate(float speedKmh);
        void onAccelerationUpdate(float vertical, float horizontal);
        void onIRIUpdate(float iri, String status);
        void onLocationUpdate(double lat, double lng, float accuracy);
        void onDistanceUpdate(double distanceKm);
        void onGpsSignalUpdate(int signalStrength); // 0-5
        void onRecordingStateChanged(boolean isRecording);
        void onSurveyComplete(SurveyResult result);
        
        /**
         * Called when distance interval is met and an image should be captured.
         * @param location The current location with GPS coordinates
         * @param surveyId The ID of the current survey for organizing images
         */
        void onImageCaptureTriggered(Location location, String surveyId);
    }
    
    /**
     * Survey result data class
     */
    public static class SurveyResult {
        public final String surveyId;
        public final String surveyName;
        public final long duration; // seconds
        public final double distance; // km
        public final float avgSpeed; // km/h
        public final float avgIRI;
        public final float maxIRI;
        public final int dataPoints;
        public final List<Location> locationPoints;
        public final List<IntervalSegment> intervalSegments;
        
        // Per-IRI readings with GPS coordinates (one entry per ~1 second window)
        public final List<IRISegment> iriReadings;

        // Video capture result - all null/0 when video was disabled, hardware
        // unsupported, storage-aborted, or the user opted out at pre-flight.
        @Nullable public final String videoFilePath;
        public final long videoDurationMs;
        public final long videoSizeBytes;

        public SurveyResult(String surveyId, String surveyName, long duration, double distance,
                          float avgSpeed, float avgIRI, float maxIRI,
                          int dataPoints, List<Location> locationPoints,
                          List<IntervalSegment> intervalSegments,
                          List<IRISegment> iriReadings,
                          @Nullable String videoFilePath, long videoDurationMs, long videoSizeBytes) {
            this.surveyId = surveyId;
            this.surveyName = surveyName;
            this.duration = duration;
            this.distance = distance;
            this.avgSpeed = avgSpeed;
            this.avgIRI = avgIRI;
            this.maxIRI = maxIRI;
            this.dataPoints = dataPoints;
            this.locationPoints = locationPoints;
            this.intervalSegments = intervalSegments;
            this.iriReadings = iriReadings;
            this.videoFilePath = videoFilePath;
            this.videoDurationMs = videoDurationMs;
            this.videoSizeBytes = videoSizeBytes;
        }

        /** Convenience: true when a video file was successfully recorded for this survey. */
        public boolean hasVideo() {
            return videoFilePath != null;
        }
    }
    
    // Private constructor for singleton
    private SurveyManager(Context context) {
        this.context = context.getApplicationContext();
        initializeManagers();
    }
    
    /**
     * Get singleton instance
     */
    public static synchronized SurveyManager getInstance(Context context) {
        if (instance == null) {
            instance = new SurveyManager(context);
        }
        return instance;
    }
    
    /**
     * Set the data listener
     */
    public void setListener(SurveyDataListener listener) {
        this.listener = listener;
    }
    
    /**
     * Initialize sensor and location managers
     */
    private void initializeManagers() {
        sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(context);
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        
        createLocationCallback();
        
        if (accelerometer != null) {
            Log.d(TAG, "Accelerometer sensor found: " + accelerometer.getName());
        } else {
            Log.e(TAG, "No accelerometer sensor found!");
        }
    }
    
    /**
     * Create location callback for FusedLocationProvider
     */
    private void createLocationCallback() {
        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                for (Location location : locationResult.getLocations()) {
                    onLocationChanged(location);
                }
            }
        };
    }
    
    /**
     * Start location updates
     */
    public void startLocationUpdates() {
        if (ActivityCompat.checkSelfPermission(context, 
                Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Location permission not granted");
            return;
        }
        
        LocationRequest locationRequest = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000)
                .setMinUpdateIntervalMillis(500)
                .build();
        
        fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper());
        Log.d(TAG, "Location updates started");
    }
    
    /**
     * Stop location updates
     */
    public void stopLocationUpdates() {
        if (fusedLocationClient != null && locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
            Log.d(TAG, "Location updates stopped");
        }
    }
    
    /**
     * Register sensor listeners
     */
    public void registerSensors() {
        if (sensorManager != null && accelerometer != null) {
            sensorManager.unregisterListener(this);
            boolean registered = sensorManager.registerListener(
                this, accelerometer, SensorManager.SENSOR_DELAY_GAME
            );
            Log.d(TAG, "Accelerometer registration: " + (registered ? "SUCCESS" : "FAILED"));
        }
    }
    
    /**
     * Unregister sensor listeners
     */
    public void unregisterSensors() {
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
    }
    
    /**
     * Start a new survey
     */
    public synchronized void startSurvey(String surveyName) {
        this.currentSurveyName = surveyName;
        this.currentSurveyId = "survey_" + System.currentTimeMillis();
        this.isRecording = true;
        this.isPaused = false;
        this.startTime = System.currentTimeMillis();
        this.totalPausedTime = 0;
        this.pauseStartTime = 0;
        this.locationPoints.clear();
        this.totalDistance = 0.0;
        this.iriSum = 0f;
        this.maxIRI = 0f;
        this.currentIRI = 0f;
        this.dataPoints = 0;
        this.lastLocation = null;
        
        // Reset IRI calculation buffers
        this.verticalAccelBuffer.clear();
        this.iriSegments.clear();
        this.windowStartTime = System.currentTimeMillis();
        
        // Reset Interval buffers
        this.intervalSegments.clear();
        this.intervalPath.clear();
        this.intervalSpeeds.clear();
        this.intervalVerticalAccels.clear();
        this.intervalHorizontalAccels.clear();
        this.intervalIRIs.clear();
        this.intervalStartTime = System.currentTimeMillis();
        this.intervalStartLocation = null; // Will be set on first location update
        this.lastIntervalEndLocation = null; // Reset interval tracking (independent of image capture)
        
        // Load capture interval from settings
        SharedPreferences surveyPrefs = context.getSharedPreferences(PREFS_SURVEY_SETTINGS, Context.MODE_PRIVATE);
        this.captureIntervalMeters = surveyPrefs.getFloat(KEY_CAPTURE_INTERVAL, DEFAULT_CAPTURE_INTERVAL);
        
        // Load Advanced Settings
        this.iriAlpha = surveyPrefs.getFloat("iri_alpha", 0.8f);
        this.iriBeta = surveyPrefs.getFloat("iri_beta", 0.5f);
        this.minSpeedKmh = surveyPrefs.getFloat("speed_min_kmh", 20f);
        this.maxSpeedKmh = surveyPrefs.getFloat("speed_max_kmh", 100f);
        
        // Determine Vehicle Multiplier
        int vehicleType = surveyPrefs.getInt("vehicle_type", 0); 
        switch (vehicleType) {
            case 1: this.vehicleMultiplier = 1.2f; break; // SUV (stiffer)
            case 2: this.vehicleMultiplier = 1.1f; break; // Van
            case 3: this.vehicleMultiplier = 0.8f; break; // Truck
            case 4: this.vehicleMultiplier = 1.5f; break; // Motorcycle
            default: this.vehicleMultiplier = 1.0f;       // Sedan
        }
        
        Log.d(TAG, String.format("Survey Config: Alpha=%.2f, Beta=%.2f, VehicleMult=%.2f, Speed=%.0f-%.0f", 
              iriAlpha, iriBeta, vehicleMultiplier, minSpeedKmh, maxSpeedKmh));

        this.lastCaptureLocation = null;
        this.imagesCaptured = 0;

        // Reset detection log for new survey.
        synchronized (detectionLog) {
            detectionLog.clear();
            detectionFrameCounter = 0L;
            detectionLogFullWarned = false;
        }

        // Reset video result for new survey
        this.videoFilePath = null;
        this.videoDurationMs = 0L;
        this.videoSizeBytes  = 0L;

        Log.d(TAG, "Image capture interval set to: " + captureIntervalMeters + " meters");
        
        // Start collecting data
        startLocationUpdates();
        registerSensors();
        
        // Safe listener capture
        final SurveyDataListener currentListener = this.listener;
        if (currentListener != null) {
            currentListener.onRecordingStateChanged(true);
        }
        
        Log.d(TAG, "Survey started: " + surveyName + " (ID: " + currentSurveyId + ")");
    }
    
    /**
     * Get current survey ID
     */
    public String getCurrentSurveyId() {
        return currentSurveyId;
    }
    
    /**
     * Get number of images captured in current survey
     */
    public int getImagesCaptured() {
        return imagesCaptured;
    }
    
    /**
     * Increment images captured count (called by fragment after successful capture)
     * @deprecated Use {@link #confirmImageCaptureSuccess(Location)} instead to properly
     * update lastCaptureLocation only after a successful capture.
     */
    @Deprecated
    public void incrementImagesCaptured() {
        imagesCaptured++;
    }
    
    /**
     * Called by the fragment when an image capture actually succeeds.
     * This updates lastCaptureLocation so the next capture trigger is based on
     * the last SUCCESSFUL capture, not the last attempt.
     * 
     * @param capturedLocation The location where the image was successfully captured
     */
    public void confirmImageCaptureSuccess(Location capturedLocation) {
        if (capturedLocation != null) {
            lastCaptureLocation = capturedLocation;
        }
        imagesCaptured++;
        Log.d(TAG, "Image capture confirmed - lastCaptureLocation updated, total: " + imagesCaptured);
    }

    /**
     * Called by {@link SurveyForegroundService} after {@code VideoRecordEvent.Finalize}
     * so the next {@link #stopSurvey()} can embed the video info in {@link SurveyResult}.
     *
     * @param filePath  absolute path of the saved mp4, or null if no video was produced
     * @param durationMs actual recorded duration (excluding paused intervals)
     * @param sizeBytes  on-disk size of the mp4
     */
    public void setVideoResult(@Nullable String filePath, long durationMs, long sizeBytes) {
        this.videoFilePath   = filePath;
        this.videoDurationMs = durationMs;
        this.videoSizeBytes  = sizeBytes;
        Log.d(TAG, "Video result set: path=" + filePath + " dur=" + durationMs + "ms size=" + sizeBytes);
    }

    /** Returns the recorded video path for the current/last survey, or null if none. */
    @Nullable
    public String getVideoFilePath() {
        return videoFilePath;
    }

    // ==================== Detection log API ====================

    /**
     * Append a single road sign detection to the survey's detection log,
     * timestamped with the current GPS reading and survey ID.
     *
     * <p>Thread-safe; called from the {@code ImageAnalysis} executor.
     *
     * @param detection      the detection to log (its lat/lng/timestamp are used)
     * @param imageReference filename of the captured image this detection
     *                        belongs to, or null if it came from the live preview
     */
    public void logDetection(@NonNull Detection detection, @Nullable String imageReference) {
        if (!isRecording || isPaused) return;
        if (currentSurveyId == null) return;

        synchronized (detectionLog) {
            if (detectionLog.size() >= MAX_DETECTIONS) {
                if (!detectionLogFullWarned) {
                    Log.w(TAG, "Detection log full (" + MAX_DETECTIONS + " entries) - dropping further detections");
                    detectionLogFullWarned = true;
                }
                return;
            }
            DetectionMetadata meta = DetectionMetadata.fromDetection(
                    detection, currentSurveyId, detectionFrameCounter++, imageReference);
            detectionLog.add(meta);
        }
    }

    /**
     * Convenience: log a batch of detections from a single frame. Each gets the
     * same image reference but its own metadata row.
     */
    public void logDetections(@NonNull List<Detection> detections, @Nullable String imageReference) {
        if (detections.isEmpty()) return;
        for (Detection d : detections) {
            logDetection(d, imageReference);
        }
    }

    /**
     * @return defensive copy of all detections logged for the current survey.
     */
    @NonNull
    public List<DetectionMetadata> getDetectionLog() {
        synchronized (detectionLog) {
            return new ArrayList<>(detectionLog);
        }
    }

    /** Number of detections logged so far in the current survey. */
    public int getDetectionCount() {
        synchronized (detectionLog) {
            return detectionLog.size();
        }
    }

    public void clearDetectionLog() {
        synchronized (detectionLog) {
            detectionLog.clear();
            detectionFrameCounter = 0L;
            detectionLogFullWarned = false;
        }
    }
    
    /**
     * Stop current survey and return results.
     *
     * <p>Also tears down the foreground service (if running) so any active video
     * Recording is finalized. Note: when this is called from a path that bypasses
     * the fragment's stop coordination (e.g. MainActivity back-press), the video
     * Finalize is asynchronous - the returned {@link SurveyResult} may not yet
     * have {@code videoFilePath} populated, but the mp4 file itself is still
     * flushed to disk by the service's {@code onDestroy} -> {@code stopRecording}.
     */
    public synchronized SurveyResult stopSurvey() {
        if (!isRecording) {
            return null;
        }

        // Stop the foreground service first so any active Recording flushes its mp4 header.
        try {
            context.stopService(new android.content.Intent(context, SurveyForegroundService.class));
        } catch (Exception e) {
            Log.w(TAG, "stopService failed", e);
        }
        
        // Process any remaining data in the buffer before stopping
        if (!verticalAccelBuffer.isEmpty()) {
            processIRIWindow();
        }
        
        // Save any partial interval data that hasn't been recorded yet
        savePartialIntervalIfNeeded();
        
        isRecording = false;
        isPaused = false;
        
        long currentTime = System.currentTimeMillis();
        // If we were paused, we shouldn't add the paused duration since pauseStartTime
        if (pauseStartTime > 0) {
             totalPausedTime += (currentTime - pauseStartTime);
             pauseStartTime = 0;
        }

        long duration = (currentTime - startTime - totalPausedTime) / 1000;
        if (duration < 0) duration = 0;
        
        float avgIRI = dataPoints > 0 ? iriSum / dataPoints : 0f;
        float avgSpeed = duration > 0 ? (float) (totalDistance / (duration / 3600.0)) : 0f;
        
        SurveyResult result = new SurveyResult(
            currentSurveyId,
            currentSurveyName,
            duration,
            totalDistance,
            avgSpeed,
            avgIRI,
            maxIRI,
            dataPoints,
            new ArrayList<>(locationPoints),
            new ArrayList<>(intervalSegments),
            new ArrayList<>(iriSegments),
            videoFilePath,
            videoDurationMs,
            videoSizeBytes
        );
        
        // Safe listener capture
        final SurveyDataListener currentListener = this.listener;
        if (currentListener != null) {
            currentListener.onRecordingStateChanged(false);
            currentListener.onSurveyComplete(result);
        }
        
        Log.d(TAG, "Survey stopped: " + currentSurveyName + 
              ", Duration: " + duration + "s, Distance: " + totalDistance + "km" +
              ", Avg eIRI: " + avgIRI + ", Max eIRI: " + maxIRI + 
              ", IRI Readings: " + iriSegments.size() + ", Intervals: " + intervalSegments.size());
        
        return result;
    }
    
    /**
     * Check if currently recording
     */
    public boolean isRecording() {
        return isRecording;
    }

    /**
     * Check if currently paused
     */
    public boolean isPaused() {
        return isPaused;
    }

    /**
     * Pause the survey
     */
    public void pauseSurvey() {
        if (isRecording && !isPaused) {
            isPaused = true;
            pauseStartTime = System.currentTimeMillis();
            Log.d(TAG, "Survey paused");
        }
    }

    /**
     * Resume the survey
     */
    public void resumeSurvey() {
        if (isRecording && isPaused) {
            isPaused = false;
            totalPausedTime += (System.currentTimeMillis() - pauseStartTime);
            pauseStartTime = 0;
            
            // We do NOT reset windowStartTime here because the user might want continuous reading logic,
            // or we might want to start a new window. For eIRI, keeping the window going but ignoring data
            // during pause is effectively handled by processIRIWindow checks, but the time check 
            // `currentTime - windowStartTime >= IRI_WINDOW_SIZE_MS` will likely be true immediately 
            // on resume if pause was long. This means one window might be a mix of pre-pause and post-pause
            // if we don't reset. Resetting windowStartTime ensures a fresh 1-second window starts.
            windowStartTime = System.currentTimeMillis();
            verticalAccelBuffer.clear(); // Clear old partial buffer
            
            Log.d(TAG, "Survey resumed");
        }
    }
    
    /**
     * Get current survey duration in seconds
     */
    public long getCurrentDuration() {
        if (!isRecording) return 0;
        
        long currentTime = System.currentTimeMillis();
        long pausedDuration = totalPausedTime;
        
        if (isPaused && pauseStartTime > 0) {
            pausedDuration += (currentTime - pauseStartTime);
        }
        
        long duration = (currentTime - startTime - pausedDuration) / 1000;
        return duration < 0 ? 0 : duration;
    }
    
    /**
     * Get current distance in km
     */
    public double getCurrentDistance() {
        return totalDistance;
    }
    
    /**
     * Get current speed in km/h
     */
    public float getCurrentSpeed() {
        return currentSpeed;
    }
    
    /**
     * Get current IRI value
     */
    public float getCurrentIRI() {
        return currentIRI;
    }
    
    /**
     * Get IRI status string
     */
    public String getIRIStatus(float iri) {
        if (iri < 2.0f) return "Good";
        if (iri < 4.0f) return "Fair";
        if (iri < 6.0f) return "Poor";
        return "Very Poor";
    }
    
    /**
     * Get IRI color resource ID
     */
    public int getIRIColorRes(float iri) {
        if (iri < 2.0f) return com.example.vianovaandroid.R.color.iri_good;
        if (iri < 4.0f) return com.example.vianovaandroid.R.color.iri_fair;
        if (iri < 6.0f) return com.example.vianovaandroid.R.color.iri_poor;
        return com.example.vianovaandroid.R.color.iri_very_poor;
    }
    
    /**
     * Get all IRI segments collected during the survey
     */
    public List<IRISegment> getIRISegments() {
        return new ArrayList<>(iriSegments);
    }
    
    // ==================== eIRI Calculation (matching Python iricode.py) ====================
    
    /**
     * Calculate eIRI for the current window using the Python algorithm:
     * eIRI = alpha * peak + beta * rms
     * 
     * @param accelerations List of vertical acceleration values in the window
     * @return Calculated eIRI value
     */
    private float calculateWindowIRI(List<Float> accelerations) {
        if (accelerations == null || accelerations.isEmpty()) {
            return 0f;
        }
        
        // Calculate peak (maximum absolute value)
        float peak = 0f;
        float sumSquares = 0f;
        
        for (Float accel : accelerations) {
            float absAccel = Math.abs(accel);
            if (absAccel > peak) {
                peak = absAccel;
            }
            sumSquares += accel * accel;
        }
        
        // Calculate RMS (Root Mean Square)
        float rms = (float) Math.sqrt(sumSquares / accelerations.size());
        
        // Calculate eIRI using the Python formula with dynamic settings
        float eIRI = (this.iriAlpha * peak + this.iriBeta * rms) * this.vehicleMultiplier;
        
        Log.d(TAG, String.format("Window IRI: peak=%.3f, rms=%.3f, eIRI=%.3f (samples=%d)", 
            peak, rms, eIRI, accelerations.size()));
        
        return eIRI;
    }
    
    /**
     * Process the acceleration buffer when window is complete
     */
    private void processIRIWindow() {
        if (verticalAccelBuffer.isEmpty()) {
            return;
        }
        
        // CHECK SPEED LIMITS
        // Only enforce min speed check if we are actually moving significantly to avoid noise when stopped
        // But the requirement says "Data valid only between 20-100".
        // However, user might be stopped at a light. We should probably just skip processing IRI 
        // for that window if speed is out of range, but keep recording GPS path?
        // The prompt said: "flag or discard segments recorded under or over"
        // Here we will discard the IRI calculation for this window but keep the window time moving.
        
        boolean isSpeedValid = currentSpeed >= minSpeedKmh && currentSpeed <= maxSpeedKmh;
        
        // Exception: Always allow calculation if speed is 0 (stopped) so we don't record huge bumps when handling the phone? 
        // Actually, Roadroid says "IRI values are not recorded if driving under 20km/h".
        // So we strictly enforce the range.
        
        if (!isSpeedValid) {
             Log.d(TAG, "Skipping IRI Window: Speed " + currentSpeed + " outside range (" + minSpeedKmh + "-" + maxSpeedKmh + ")");
             verticalAccelBuffer.clear();
             windowStartTime = System.currentTimeMillis();
             return;
        }
        
        // Calculate eIRI for this window
        float windowIRI = calculateWindowIRI(verticalAccelBuffer);
        
        // Update current IRI (for real-time display)
        currentIRI = windowIRI;
        
        // Update statistics
        if (isRecording && !isPaused) {
            iriSum += windowIRI;
            dataPoints++;
            if (windowIRI > maxIRI) {
                maxIRI = windowIRI;
            }
            
            // Add to interval buffer
            intervalIRIs.add(windowIRI);
            
            // Store segment with GPS coordinates
            IRISegment segment = new IRISegment(
                iriSegments.size(),
                System.currentTimeMillis(),
                currentLatitude,
                currentLongitude,
                windowIRI,
                totalDistance
            );
            iriSegments.add(segment);
            
            Log.d(TAG, String.format("IRI Segment #%d: eIRI=%.2f at (%.6f, %.6f), distance=%.3f km",
                segment.id, segment.eIRI, segment.latitude, segment.longitude, segment.distanceKm));
        }
        
        // Notify listener with new IRI value
        // Safe listener capture for thread safety
        final SurveyDataListener currentListener = this.listener;
        
        if (currentListener != null) {
            final float iri = currentIRI;
            mainHandler.post(() -> {
                // Use captured currentListener which is guaranteed non-null if we got here?
                // Actually if we entered the if, currentListener is not null.
                // However, the lambda executes later. currentListener is final and captured, so it remains non-null.
                currentListener.onIRIUpdate(iri, getIRIStatus(iri));
            });
        }
        
        // Clear buffer for next window
        verticalAccelBuffer.clear();
        windowStartTime = System.currentTimeMillis();
    }
    
    // ==================== Sensor Event Handling ====================
    
    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            handleAccelerometerReading(event);
        }
    }
    
    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // Not needed
    }
    
    private void handleAccelerometerReading(SensorEvent event) {
        // Apply calibration offsets
        SharedPreferences calibPrefs = context.getSharedPreferences("sensor_calibration", Context.MODE_PRIVATE);
        float xOffset = calibPrefs.getFloat("x_offset", 0f);
        float yOffset = calibPrefs.getFloat("y_offset", 0f);
        float zOffset = calibPrefs.getFloat("z_offset", 0f);
        
        float[] calibratedValues = new float[3];
        calibratedValues[0] = event.values[0] + xOffset;
        calibratedValues[1] = event.values[1] + yOffset;
        calibratedValues[2] = event.values[2] + zOffset;
        
        // Low-pass filter to separate gravity
        final float alpha = 0.85f;
        gravityValues[0] = alpha * gravityValues[0] + (1 - alpha) * calibratedValues[0];
        gravityValues[1] = alpha * gravityValues[1] + (1 - alpha) * calibratedValues[1];
        gravityValues[2] = alpha * gravityValues[2] + (1 - alpha) * calibratedValues[2];
        
        // Calculate linear acceleration
        linearAcceleration[0] = calibratedValues[0] - gravityValues[0];
        linearAcceleration[1] = calibratedValues[1] - gravityValues[1];
        linearAcceleration[2] = calibratedValues[2] - gravityValues[2];
        
        // Calculate vertical acceleration (X and Y axes in portrait mode)
        float verticalAccel = (float) Math.sqrt(
            linearAcceleration[0] * linearAcceleration[0] + 
            linearAcceleration[1] * linearAcceleration[1]
        );
        
        // Calculate horizontal acceleration (Z-axis)
        float horizontalAccel = Math.abs(linearAcceleration[2]);
        
        // Apply thresholds
        if (verticalAccel < 0.02f) verticalAccel = 0;
        if (horizontalAccel < 0.02f) horizontalAccel = 0;
        
        // Smoothing for display purposes
        final float smoothingFactor = 0.5f;
        smoothedVerticalAccel = smoothedVerticalAccel * (1 - smoothingFactor) + verticalAccel * smoothingFactor;
        smoothedHorizontalAccel = smoothedHorizontalAccel * (1 - smoothingFactor) + horizontalAccel * smoothingFactor;
        
        // Cap unrealistic values
        if (smoothedVerticalAccel > 20f) smoothedVerticalAccel = 20f;
        if (smoothedHorizontalAccel > 20f) smoothedHorizontalAccel = 20f;
        
        // Collect data for current interval
        if (isRecording && !isPaused) {
            intervalVerticalAccels.add(smoothedVerticalAccel);
            intervalHorizontalAccels.add(smoothedHorizontalAccel);
        }
        
        // ==================== Windowed eIRI Calculation ====================
        // Initialize window start time if needed
        if (windowStartTime == 0) {
            windowStartTime = System.currentTimeMillis();
        }
        
        // Add vertical acceleration to buffer (raw, unsmoothed for accurate IRI calculation)
        verticalAccelBuffer.add(verticalAccel);
        
        // Check if window is complete (1 second has passed)
        long currentTime = System.currentTimeMillis();
        if (currentTime - windowStartTime >= IRI_WINDOW_SIZE_MS) {
            // Process the window and calculate eIRI
            processIRIWindow();
        }
        
        // Notify listener with acceleration updates (for HUD display)
        // Safe listener capture pattern
        final SurveyDataListener currentListener = this.listener;
        
        if (currentListener != null) {
            mainHandler.post(() -> {
                // Use captured variable - safe from NPE even if this.listener becomes null
                currentListener.onAccelerationUpdate(smoothedVerticalAccel, smoothedHorizontalAccel);
            });
        }
    }
    
    // ==================== Location Handling ====================
    
    @Override
    public void onLocationChanged(@NonNull Location location) {
        currentLatitude = location.getLatitude();
        currentLongitude = location.getLongitude();
        currentAccuracy = location.getAccuracy();
        
        // Speed calculation
        if (location.hasSpeed()) {
            currentSpeed = location.getSpeed() * 3.6f; // Convert m/s to km/h
        } else if (lastLocation != null) {
            float timeDiff = (location.getTime() - lastLocation.getTime()) / 1000f;
            if (timeDiff > 0) {
                float distance = lastLocation.distanceTo(location);
                currentSpeed = (distance / timeDiff) * 3.6f;
            }
        }
        
        // Stationary detection
        if (currentSpeed < 1.8f) { // Less than 0.5 m/s = stationary
            currentSpeed = 0f;
        }
        
        // Distance calculation
        if (isRecording && !isPaused && lastLocation != null) {
            float segmentDistance = lastLocation.distanceTo(location) / 1000f; // km
            if (segmentDistance < 1f) { // Ignore GPS errors (>1km jump)
                totalDistance += segmentDistance;
            }
        }
        
        // Store location point during recording
        if (isRecording && !isPaused) {
            locationPoints.add(location);
            
            // Interval tracking - buffer data regardless of GPS accuracy
            if (intervalStartLocation == null) {
                intervalStartLocation = location;
            }
            intervalPath.add(location);
            intervalSpeeds.add(currentSpeed);
            
            // Check and record interval based on distance alone (not gated by GPS accuracy)
            // This ensures intervals are always recorded when distance threshold is met
            checkAndRecordInterval(location);
        }
        
        // ==================== Image Capture Logic ====================
        // Only trigger capture if:
        // 1. Recording is active
        // 2. GPS accuracy is good (< 20m)
        // 3. Distance threshold is met
        // Note: Interval recording is now separate from image capture
        if (isRecording && !isPaused && currentAccuracy < GPS_ACCURACY_THRESHOLD) {
            checkAndTriggerImageCapture(location);
        }
        
        lastLocation = location;
        
        // Calculate GPS signal strength (0-5 based on accuracy)
        int signalStrength;
        if (currentAccuracy < 10) signalStrength = 5;
        else if (currentAccuracy < 20) signalStrength = 4;
        else if (currentAccuracy < 50) signalStrength = 3;
        else if (currentAccuracy < 100) signalStrength = 2;
        else signalStrength = 1;
        
        // Notify listener
        // Safe listener capture
        final SurveyDataListener currentListener = this.listener;
        
        if (currentListener != null) {
            final float speed = currentSpeed;
            final double distance = totalDistance;
            final int signal = signalStrength;
            mainHandler.post(() -> {
                currentListener.onSpeedUpdate(speed);
                currentListener.onLocationUpdate(currentLatitude, currentLongitude, currentAccuracy);
                currentListener.onDistanceUpdate(distance);
                currentListener.onGpsSignalUpdate(signal);
            });
        }
    }
    
    /**
     * Check if distance threshold is met and trigger image capture.
     * Note: This method ONLY handles image capture. Interval recording is now
     * handled separately by checkAndRecordInterval() which runs regardless of GPS accuracy.
     */
    private void checkAndTriggerImageCapture(Location location) {
        if (lastCaptureLocation == null) {
            // First accurate GPS fix - trigger first image capture
            // Note: Don't update lastCaptureLocation here - wait for capture success callback
            triggerImageCapture(location);
            Log.d(TAG, "Initial image capture triggered (GPS accuracy good)");
            return;
        }
        
        float distanceSinceLastCapture = lastCaptureLocation.distanceTo(location);
        
        if (distanceSinceLastCapture >= captureIntervalMeters) {
            // Distance threshold met - trigger image capture
            // Note: lastCaptureLocation will be updated via confirmImageCaptureSuccess()
            // when the fragment confirms the image was actually saved
            triggerImageCapture(location);
            Log.d(TAG, String.format("Image capture triggered at %.2fm distance (interval: %.0fm)", 
                distanceSinceLastCapture, captureIntervalMeters));
        }
    }

    private void recordIntervalSegment(Location endLocation, float distanceMeters) {
        if (intervalStartLocation == null) return;

        // Calculate stats for this interval
        float sumSpeed = 0f;
        float maxSpeed = 0f;
        for (float s : intervalSpeeds) {
            sumSpeed += s;
            if (s > maxSpeed) maxSpeed = s;
        }
        float avgSpeed = intervalSpeeds.isEmpty() ? 0f : sumSpeed / intervalSpeeds.size();

        float sumVert = 0f;
        float maxVert = 0f;
        for (float v : intervalVerticalAccels) {
            sumVert += v;
            if (v > maxVert) maxVert = v;
        }
        float avgVert = intervalVerticalAccels.isEmpty() ? 0f : sumVert / intervalVerticalAccels.size();

        float sumHoriz = 0f;
        float maxHoriz = 0f;
        for (float h : intervalHorizontalAccels) {
            sumHoriz += h;
            if (h > maxHoriz) maxHoriz = h;
        }
        float avgHoriz = intervalHorizontalAccels.isEmpty() ? 0f : sumHoriz / intervalHorizontalAccels.size();
        
        float sumIRI = 0f;
        float maxIRIVal = 0f;
        for (float iri : intervalIRIs) {
            sumIRI += iri;
            if (iri > maxIRIVal) maxIRIVal = iri;
        }
        float avgIRI = intervalIRIs.isEmpty() ? 0f : sumIRI / intervalIRIs.size();

        // Convert path to list of lists [lat, lng]
        List<List<Double>> pathList = new ArrayList<>();
        for (Location loc : intervalPath) {
            List<Double> point = new ArrayList<>();
            point.add(loc.getLatitude());
            point.add(loc.getLongitude());
            pathList.add(point);
        }

        // Create segment
        IntervalSegment segment = new IntervalSegment(
            currentSurveyId,
            currentSurveyName,
            intervalStartTime,
            System.currentTimeMillis(),
            intervalStartLocation.getLatitude(),
            intervalStartLocation.getLongitude(),
            endLocation.getLatitude(),
            endLocation.getLongitude(),
            distanceMeters,
            avgSpeed,
            maxSpeed,
            avgVert,
            avgHoriz,
            maxVert,
            maxHoriz,
            avgIRI,
            maxIRIVal,
            pathList,
            new ArrayList<>(intervalSpeeds),
            new ArrayList<>(intervalVerticalAccels),
            new ArrayList<>(intervalIRIs)
        );

        intervalSegments.add(segment);
        
        Log.d(TAG, String.format("Interval segment #%d recorded: %.2fm, avgIRI=%.2f, maxIRI=%.2f", 
            intervalSegments.size(), distanceMeters, avgIRI, maxIRIVal));

        // Reset buffers for next interval
        intervalStartLocation = endLocation;
        intervalStartTime = System.currentTimeMillis();
        intervalPath.clear();
        intervalPath.add(endLocation); // Start next path with current point
        intervalSpeeds.clear();
        intervalVerticalAccels.clear();
        intervalHorizontalAccels.clear();
        intervalIRIs.clear();
    }
    
    /**
     * Save any partial interval data when the survey stops.
     * This ensures no buffered data is lost if the survey ends mid-interval.
     */
    private void savePartialIntervalIfNeeded() {
        if (intervalStartLocation == null || lastLocation == null) {
            Log.d(TAG, "No partial interval to save (missing start/end location)");
            return;
        }
        if (intervalPath.isEmpty() && intervalIRIs.isEmpty()) {
            Log.d(TAG, "No partial interval to save (no buffered data)");
            return;
        }
        
        float distanceMeters = intervalStartLocation.distanceTo(lastLocation);
        
        // Only save if we have meaningful data (at least 1 meter traveled OR have IRI data)
        if (distanceMeters >= 1.0f || !intervalIRIs.isEmpty()) {
            Log.d(TAG, String.format("Saving partial interval: %.2fm, %d IRI values, %d accel readings",
                distanceMeters, intervalIRIs.size(), intervalVerticalAccels.size()));
            recordIntervalSegment(lastLocation, distanceMeters);
        } else {
            Log.d(TAG, "Partial interval too small to save: " + distanceMeters + "m");
        }
    }
    
    /**
     * Check if distance threshold is met and record an interval segment.
     * This is independent of GPS accuracy and image capture - intervals are always
     * recorded based on distance traveled to ensure IRI data is never lost.
     */
    private void checkAndRecordInterval(Location location) {
        if (lastIntervalEndLocation == null) {
            // First location - initialize interval tracking
            lastIntervalEndLocation = location;
            intervalStartLocation = location;
            intervalStartTime = System.currentTimeMillis();
            return;
        }
        
        float distanceSinceLastInterval = lastIntervalEndLocation.distanceTo(location);
        
        if (distanceSinceLastInterval >= captureIntervalMeters) {
            // Record the interval segment
            recordIntervalSegment(location, distanceSinceLastInterval);
            lastIntervalEndLocation = location;
        }
    }
    
    /**
     * Trigger image capture via listener
     */
    private void triggerImageCapture(Location location) {
        // Safe listener capture
        final SurveyDataListener currentListener = this.listener;
        if (currentListener != null) {
            mainHandler.post(() -> {
                // Use captured variable
                currentListener.onImageCaptureTriggered(location, currentSurveyId);
            });
        }
    }
    
    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {}
    
    @Override
    public void onProviderEnabled(@NonNull String provider) {
        Log.d(TAG, "Location provider enabled: " + provider);
    }
    
    @Override
    public void onProviderDisabled(@NonNull String provider) {
        Log.d(TAG, "Location provider disabled: " + provider);
    }
}
