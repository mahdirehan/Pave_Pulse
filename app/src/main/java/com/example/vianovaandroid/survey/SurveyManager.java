package com.example.vianovaandroid.survey;

import com.example.vianovaandroid.settings.CaptureModeInterlock;
import com.example.vianovaandroid.settings.SettingsKeys;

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
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;

import com.example.vianovaandroid.detection.Detection;
import com.example.vianovaandroid.detection.DetectionMetadata;
import com.example.vianovaandroid.detection.SignSighting;
import com.example.vianovaandroid.detection.SignTracker;
import com.example.vianovaandroid.telemetry.AppErrorLogger;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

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
    private boolean isAutoPaused = false;
    private long pauseStartTime = 0;
    private long totalPausedTime = 0;

    // Auto-pause at 0 km/h (loaded from settings at survey start)
    private boolean autoPauseEnabled = true;
    private int autoPauseDwellSeconds = 3;
    private float autoPauseResumeSpeedKmh = 5.0f;
    private long stationarySinceTimestamp = 0;
    private boolean vehicleHasMovedOnce = false;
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
    private static final String PREFS_SURVEY_SETTINGS = SettingsKeys.PREFS_SURVEY_SETTINGS;
    private static final String KEY_CAPTURE_INTERVAL = SettingsKeys.KEY_CAPTURE_INTERVAL;
    private static final float DEFAULT_CAPTURE_INTERVAL = SettingsKeys.DEFAULT_CAPTURE_INTERVAL;
    private static final float GPS_ACCURACY_THRESHOLD = 20.0f; // Only use accurate locations
    
    private Location lastCaptureLocation = null;
    private int imagesCaptured = 0;
    private float captureIntervalMeters = DEFAULT_CAPTURE_INTERVAL;

    // ==================== PCI capture mode ====================
    // NOTE: captureIntervalMeters is deliberately NOT reused for PCI. It also drives
    // checkAndRecordInterval(), so overloading it would silently change IRI interval
    // segmentation. PCI keeps its own interval and only checkAndTriggerImageCapture reads it.
    private boolean pciMode = false;
    /** True when this survey runs the sign detector; false in PCI mode or with detection off. */
    private boolean detectionActive = false;
    /** User-configured PCI spacing in metres. */
    private float pciIntervalMeters = SettingsKeys.DEFAULT_PCI_CAPTURE_INTERVAL;
    /**
     * Spacing actually in force. Captures are serial, so the tightest achievable spacing is
     * speed x shutter latency; when the configured interval is below that we widen rather than
     * drop triggers, which keeps coverage uniform instead of stuttering.
     */
    private volatile float pciEffectiveIntervalMeters = SettingsKeys.DEFAULT_PCI_CAPTURE_INTERVAL;
    /** Smoothed shutter-to-file latency reported by the fragment. 0 until the first capture. */
    private volatile double pciCaptureLatencyMs = 0.0;
    private static final float PCI_PACE_SAFETY = 1.2f;   // absorbs 1-2 Hz GPS quantisation
    private float pciMountHeightM = SettingsKeys.DEFAULT_PCI_MOUNT_HEIGHT_M;
    private int pciRecordsWritten = 0;
    private int pciSkippedTriggers = 0;
    @Nullable private String pciImageResolution = null;
    private int pciJpegQuality = 0;

    // Mount pitch/roll, averaged from gravity over a short stationary window at survey start.
    private long mountPitchSampleUntilMs = 0L;
    private double gravitySumX = 0, gravitySumY = 0, gravitySumZ = 0;
    private int gravitySampleCount = 0;
    private float mountPitchDeg = 0f;
    private float mountRollDeg = 0f;
    private boolean mountPitchValid = false;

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
    // Window: distance-based segment of vertical acceleration data
    private static final float DEFAULT_IRI_INTERVAL_METERS = 10f;
    private static final int MIN_IRI_SAMPLES = 8;
    private static final float PARTIAL_WINDOW_DISTANCE_FRACTION = 0.5f;

    private float iriAlpha = SettingsKeys.DEFAULT_IRI_ALPHA;
    private float iriBeta = SettingsKeys.DEFAULT_IRI_BETA;
    private float iriIntervalMeters = DEFAULT_IRI_INTERVAL_METERS;
    
    // Advanced settings
    private float minSpeedKmh = 20f;
    private float maxSpeedKmh = 100f;
    private float vehicleMultiplier = 1.0f;
    
    // IRI Calibration parameters
    private float noiseThreshold = SettingsKeys.DEFAULT_NOISE_THRESHOLD;
    private float calibrationFactor = SettingsKeys.DEFAULT_CALIBRATION_FACTOR;
    private float baselineOffset = SettingsKeys.DEFAULT_BASELINE_OFFSET;
    private float gravityFilterAlpha = SettingsKeys.DEFAULT_GRAVITY_FILTER_ALPHA;
    
    // Buffer for vertical acceleration readings within the current distance window
    private final List<Float> verticalAccelBuffer = new ArrayList<>();
    private float iriWindowDistanceM = 0f;
    private long lastAccelTimestampNs = 0;
    /** Counter for chainage ticks; first tick at interval meters, then 2*interval, etc. */
    private long chainageTickCount = 0;
    
    // Store all eIRI segments for export (matching Python output structure)
    private final List<IRISegment> iriSegments = new ArrayList<>();
    
    // ==================== UI Update Throttling ====================
    // Limit UI callbacks to 5 Hz (200ms) to reduce main thread load during long surveys
    private static final long UI_UPDATE_INTERVAL_MS = 200;
    private long lastAccelUpdateMs = 0;
    private long lastLocationUpdateMs = 0;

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
    
    // Cap accelerometer samples per interval to prevent OOM on long surveys
    // ~100 samples = ~2 seconds at 50Hz sensor rate; sufficient for avg/max stats
    private static final int MAX_ACCEL_SAMPLES_PER_INTERVAL = 100;
    
    // Stream writer for intervals - writes to disk during recording to prevent OOM
    @Nullable private IntervalStreamWriter intervalWriter;
    @Nullable private File intervalsFilePath;
    @Nullable private SurveySessionWriter sessionWriter;
    @Nullable private IriStreamWriter iriWriter;
    @Nullable private IriSamplesStreamWriter iriSamplesWriter;
    @Nullable private GpsStreamWriter gpsWriter;
    @Nullable private DetectionStreamWriter detectionWriter;

    // ==================== Sign inventory ====================
    /** Collapses the live detection stream into unique-sign sightings. Null when off. */
    @Nullable private SignTracker signTracker;
    @Nullable private SignSightingWriter signSightingWriter;
    private boolean signInventoryEnabled = true;
    private int signMinFrames = SettingsKeys.DEFAULT_SIGN_MIN_FRAMES;
    private float signMergeRadiusM = SettingsKeys.DEFAULT_SIGN_MERGE_RADIUS_M;
    @Nullable private PciStreamWriter pciWriter;
    /**
     * PCI records are written off the main thread. The other stream writers flush from
     * onLocationChanged (main looper) at 1-2 Hz, which is tolerable; adding a second write
     * into the capture-completion path would inflate the very latency measurement that
     * drives PCI pacing.
     */
    @Nullable private ExecutorService pciExecutor;
    @Nullable private File currentSurveyDir;

    // ==================== Per-survey logging ====================
    /** Event log written into the survey folder; null if the folder could not be opened. */
    @Nullable private SurveyLogger surveyLogger;
    /** Sequential, device-local survey number. 0 until a survey starts. */
    private int currentSurveyNumber;
    /** Guards the one-shot "first GPS fix" line so it is not written on every update. */
    private boolean firstFixLogged;

    private static final long CHECKPOINT_INTERVAL_MS = 30_000L;
    private static final double CHECKPOINT_DISTANCE_KM = 0.5;
    private double lastCheckpointDistanceKm = 0.0;
    @Nullable private HandlerThread checkpointThread;
    @Nullable private Handler checkpointHandler;
    @Nullable private Runnable checkpointRunnable;
    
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
     * Represents a single eIRI segment (distance-based window)
     */
    public static class IRISegment {
        public final int id;
        public final long timestamp;
        public final double latitude;
        public final double longitude;
        public final float eIRI;
        public final double distanceKm;
        public final float windowDistanceMeters;
        public final float speedKmh;
        /** True when eIRI is trustworthy (enough samples and speed in valid range). */
        public final boolean valid;
        /** Non-null when valid==false: "insufficient_samples" or "speed_out_of_range". */
        @Nullable public final String flagReason;

        public IRISegment(int id, long timestamp, double latitude, double longitude,
                          float eIRI, double distanceKm, float windowDistanceMeters, float speedKmh,
                          boolean valid, @Nullable String flagReason) {
            this.id = id;
            this.timestamp = timestamp;
            this.latitude = latitude;
            this.longitude = longitude;
            this.eIRI = eIRI;
            this.distanceKm = distanceKm;
            this.windowDistanceMeters = windowDistanceMeters;
            this.speedKmh = speedKmh;
            this.valid = valid;
            this.flagReason = flagReason;
        }

        /** Convenience constructor for valid segments (backwards compatibility). */
        public IRISegment(int id, long timestamp, double latitude, double longitude,
                          float eIRI, double distanceKm, float windowDistanceMeters, float speedKmh) {
            this(id, timestamp, latitude, longitude, eIRI, distanceKm, windowDistanceMeters, speedKmh,
                 true, null);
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

        /** Called when survey pause state changes (manual or auto). */
        void onPauseStateChanged(boolean isPaused, boolean isAutoPaused);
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
        
        // Per-IRI readings with GPS coordinates (one entry per distance window)
        public final List<IRISegment> iriReadings;
        public final float iriIntervalMeters;

        // Video capture result - all null/0 when video was disabled, hardware
        // unsupported, storage-aborted, or the user opted out at pre-flight.
        @Nullable public final String videoFilePath;
        public final long videoDurationMs;
        public final long videoSizeBytes;
        
        // Path to intervals.jsonl file (streamed during recording for OOM prevention)
        @Nullable public final File intervalsFilePath;

        public SurveyResult(String surveyId, String surveyName, long duration, double distance,
                          float avgSpeed, float avgIRI, float maxIRI,
                          int dataPoints, List<Location> locationPoints,
                          List<IntervalSegment> intervalSegments,
                          List<IRISegment> iriReadings, float iriIntervalMeters,
                          @Nullable String videoFilePath, long videoDurationMs, long videoSizeBytes,
                          @Nullable File intervalsFilePath) {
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
            this.iriIntervalMeters = iriIntervalMeters;
            this.videoFilePath = videoFilePath;
            this.videoDurationMs = videoDurationMs;
            this.videoSizeBytes = videoSizeBytes;
            this.intervalsFilePath = intervalsFilePath;
        }

        /** Convenience: true when a video file was successfully recorded for this survey. */
        public boolean hasVideo() {
            return videoFilePath != null;
        }
        
        /** Convenience: true when intervals were streamed to disk. */
        public boolean hasStreamedIntervals() {
            return intervalsFilePath != null && intervalsFilePath.exists();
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
        
        // PCI intervals are metres, not tens of metres, so a 1 Hz fix can overshoot the
        // trigger point badly at speed. Ask for 2 Hz. Most GNSS chipsets still fix at 1 Hz and
        // the fused provider interpolates the rest, but the trigger latency halves either way.
        long intervalMs    = pciMode ? 500L : 1000L;
        long minIntervalMs = pciMode ? 250L : 500L;
        LocationRequest locationRequest =
                new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
                .setMinUpdateIntervalMillis(minIntervalMs)
                .build();

        fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper());
        Log.d(TAG, "Location updates started (interval=" + intervalMs + "ms, pciMode=" + pciMode + ")");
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
        this.currentSurveyNumber = SurveyNumberStore.allocate(context);
        this.firstFixLogged = false;
        this.isRecording = true;
        this.isPaused = false;
        this.isAutoPaused = false;
        this.stationarySinceTimestamp = 0;
        this.vehicleHasMovedOnce = false;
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
        this.iriWindowDistanceM = 0f;
        this.lastAccelTimestampNs = 0;
        this.chainageTickCount = 0;
        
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
        
        SharedPreferences surveyPrefs = context.getSharedPreferences(PREFS_SURVEY_SETTINGS, Context.MODE_PRIVATE);
        this.captureIntervalMeters = surveyPrefs.getFloat(KEY_CAPTURE_INTERVAL, DEFAULT_CAPTURE_INTERVAL);

        // PCI capture mode - separate interval, own counters, mount metadata.
        this.pciMode = surveyPrefs.getBoolean(SettingsKeys.KEY_PCI_MODE, false);
        // Resolved through the interlock so this agrees with what ActiveSurveyFragment
        // hands the foreground service, including for prefs written before the interlock.
        this.detectionActive = CaptureModeInterlock.isDetectionActive(surveyPrefs);
        this.signInventoryEnabled = surveyPrefs.getBoolean(
                SettingsKeys.KEY_SIGN_INVENTORY_ENABLED,
                SettingsKeys.DEFAULT_SIGN_INVENTORY_ENABLED);
        this.signMinFrames = surveyPrefs.getInt(
                SettingsKeys.KEY_SIGN_MIN_FRAMES, SettingsKeys.DEFAULT_SIGN_MIN_FRAMES);
        this.signMergeRadiusM = surveyPrefs.getFloat(
                SettingsKeys.KEY_SIGN_MERGE_RADIUS_M, SettingsKeys.DEFAULT_SIGN_MERGE_RADIUS_M);
        this.pciIntervalMeters = surveyPrefs.getFloat(
                SettingsKeys.KEY_PCI_CAPTURE_INTERVAL,
                SettingsKeys.DEFAULT_PCI_CAPTURE_INTERVAL);
        this.pciMountHeightM = surveyPrefs.getFloat(
                SettingsKeys.KEY_PCI_MOUNT_HEIGHT_M,
                SettingsKeys.DEFAULT_PCI_MOUNT_HEIGHT_M);
        this.pciEffectiveIntervalMeters = pciIntervalMeters;
        this.pciCaptureLatencyMs = 0.0;
        this.pciRecordsWritten = 0;
        this.pciSkippedTriggers = 0;
        this.pciImageResolution = null;
        this.pciJpegQuality = 0;
        this.mountPitchValid = false;
        this.mountPitchDeg = 0f;
        this.mountRollDeg = 0f;
        this.gravitySumX = this.gravitySumY = this.gravitySumZ = 0;
        this.gravitySampleCount = 0;
        // Sample gravity for ~2 s to derive the mount angle; only accepted while stationary.
        this.mountPitchSampleUntilMs = pciMode ? System.currentTimeMillis() + 2000L : 0L;
        this.iriIntervalMeters = snapIriIntervalMeters(
                surveyPrefs.getFloat(SettingsKeys.KEY_IRI_INTERVAL_METERS, DEFAULT_IRI_INTERVAL_METERS));
        
        // Load Advanced Settings
        this.iriAlpha = surveyPrefs.getFloat("iri_alpha", SettingsKeys.DEFAULT_IRI_ALPHA);
        this.iriBeta = surveyPrefs.getFloat("iri_beta", SettingsKeys.DEFAULT_IRI_BETA);
        this.minSpeedKmh = surveyPrefs.getFloat("speed_min_kmh", 20f);
        this.maxSpeedKmh = surveyPrefs.getFloat("speed_max_kmh", 100f);

        this.autoPauseEnabled = surveyPrefs.getBoolean(
                SettingsKeys.KEY_AUTO_PAUSE_ENABLED, true);
        this.autoPauseDwellSeconds = surveyPrefs.getInt(
                SettingsKeys.KEY_AUTO_PAUSE_DWELL_SECONDS,
                SettingsKeys.DEFAULT_AUTO_PAUSE_DWELL_SECONDS);
        this.autoPauseResumeSpeedKmh = surveyPrefs.getFloat(
                SettingsKeys.KEY_AUTO_PAUSE_RESUME_SPEED_KMH,
                SettingsKeys.DEFAULT_AUTO_PAUSE_RESUME_SPEED_KMH);
        
        // Load IRI Calibration Settings
        this.noiseThreshold = surveyPrefs.getFloat("noise_threshold", SettingsKeys.DEFAULT_NOISE_THRESHOLD);
        this.calibrationFactor = surveyPrefs.getFloat("iri_calibration_factor", SettingsKeys.DEFAULT_CALIBRATION_FACTOR);
        this.baselineOffset = surveyPrefs.getFloat("iri_baseline_offset", SettingsKeys.DEFAULT_BASELINE_OFFSET);
        this.gravityFilterAlpha = surveyPrefs.getFloat("gravity_filter_alpha", SettingsKeys.DEFAULT_GRAVITY_FILTER_ALPHA);
        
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
        Log.d(TAG, String.format("IRI Calibration: NoiseThreshold=%.2f, CalibFactor=%.2f, BaselineOffset=%.2f, GravityAlpha=%.2f",
              noiseThreshold, calibrationFactor, baselineOffset, gravityFilterAlpha));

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
        
        // Initialize stream writers for incremental disk persistence (crash recovery)
        closeStreamWriters();
        // A previous survey killed without stopSurvey() can leave its log open.
        closeSurveyLogger();
        stopCheckpointTimer();
        lastCheckpointDistanceKm = 0.0;
        try {
            File surveysDir = new File(context.getExternalFilesDir(null), "surveys");
            currentSurveyDir = new File(surveysDir, currentSurveyId);
            if (!currentSurveyDir.exists()) {
                currentSurveyDir.mkdirs();
            }
            // Opened before the other writers so their failures land in the survey's own log.
            surveyLogger = SurveyLogger.open(currentSurveyDir, currentSurveyNumber);
            logSurveyConfig();
            intervalWriter = new IntervalStreamWriter(currentSurveyDir);
            intervalsFilePath = intervalWriter.getOutputFile();
            iriWriter = new IriStreamWriter(currentSurveyDir);
            iriSamplesWriter = new IriSamplesStreamWriter(currentSurveyDir);
            gpsWriter = new GpsStreamWriter(currentSurveyDir);
            // Only opened when the detector will actually run. A PCI survey has detection
            // forced off upstream, so an unconditional open left an empty detections.jsonl
            // behind - and the upload path treats that file's existence as "this survey
            // recorded signs". Gating it here keeps the two pipelines separate on disk.
            if (detectionActive) {
                detectionWriter = new DetectionStreamWriter(currentSurveyDir);
                // Same gate as detections.jsonl: only open the file when something
                // will actually write to it, so its presence stays meaningful.
                if (signInventoryEnabled) {
                    signSightingWriter = new SignSightingWriter(currentSurveyDir);
                    signTracker = new SignTracker(currentSurveyId,
                            SignTracker.DEFAULT_GAP_MS, signMergeRadiusM, signMinFrames);
                    signTracker.setSightingListener(this::onSignSightingClosed);
                }
            }
            if (pciMode) {
                pciWriter = new PciStreamWriter(currentSurveyDir);
                pciExecutor = Executors.newSingleThreadExecutor();
            }
            sessionWriter = new SurveySessionWriter(currentSurveyDir);
            sessionWriter.writeInitialSession(buildSessionSnapshot());
            startCheckpointTimer();
            Log.d(TAG, "Stream writers initialized for " + currentSurveyId);
        } catch (IOException e) {
            Log.e(TAG, "Failed to initialize stream writers", e);
            AppErrorLogger.recordError(context, e, TAG);
            if (surveyLogger != null) {
                surveyLogger.logError("stream writers failed to initialize -- "
                        + "this survey will record nothing to disk", e);
            }
            intervalWriter = null;
            intervalsFilePath = null;
            iriWriter = null;
            iriSamplesWriter = null;
            gpsWriter = null;
            detectionWriter = null;
            signSightingWriter = null;
            signTracker = null;
            pciWriter = null;
            if (pciExecutor != null) {
                pciExecutor.shutdownNow();
                pciExecutor = null;
            }
            sessionWriter = null;
        }

        Log.d(TAG, "Survey distance interval set to: " + iriIntervalMeters + " meters");
        
        // Start collecting data
        startLocationUpdates();
        registerSensors();
        
        // Safe listener capture
        final SurveyDataListener currentListener = this.listener;
        if (currentListener != null) {
            currentListener.onRecordingStateChanged(true);
        }
        
        Log.d(TAG, "Survey started: " + surveyName + " (ID: " + currentSurveyId
                + ", #" + currentSurveyNumber + ")");
    }

    /**
     * Opens the survey log with the settings this run will use. Recorded up front because the
     * settings can be changed between surveys, and a log that omits them cannot explain why one
     * survey produced intervals and the next did not.
     */
    private void logSurveyConfig() {
        if (surveyLogger == null) {
            return;
        }
        surveyLogger.logSurveyStart(currentSurveyId, currentSurveyName, currentSurveyNumber);
        surveyLogger.log("  capture=%.0fm  iriInterval=%.0fm  pciMode=%b%s",
                captureIntervalMeters,
                iriIntervalMeters,
                pciMode,
                pciMode ? String.format(Locale.US, " pciInterval=%.0fm", pciIntervalMeters) : "");
        surveyLogger.log("  autoPause=%b dwell=%ds resumeAt=%.0fkm/h",
                autoPauseEnabled, autoPauseDwellSeconds, autoPauseResumeSpeedKmh);
        surveyLogger.log("  iri alpha=%.2f beta=%.2f vehicleMult=%.2f speedWindow=%.0f-%.0fkm/h",
                iriAlpha, iriBeta, vehicleMultiplier, minSpeedKmh, maxSpeedKmh);
        surveyLogger.log("  waiting for first GPS fix...");
    }

    /**
     * Get current survey ID
     */
    public String getCurrentSurveyId() {
        return currentSurveyId;
    }

    @Nullable
    public String getCurrentSurveyName() {
        return currentSurveyName;
    }

    /** Sequential number of the survey being recorded; 0 when idle. */
    public int getCurrentSurveyNumber() {
        return currentSurveyNumber;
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
        confirmImageCaptureSuccess(capturedLocation, null, Float.NaN, null, 0L);
    }

    /**
     * PCI-aware capture confirmation. Also emits the {@code pci.jsonl} record and feeds the
     * measured shutter latency back into the adaptive interval.
     *
     * <p>{@code distanceFromLastM} is computed here, on the line before
     * {@code lastCaptureLocation} is reassigned - the only race-free point, since that field
     * advances only on success. The value is therefore the true ground distance between
     * consecutive <em>saved</em> images, so a widened or skipped interval is recorded
     * honestly rather than assumed to be the configured spacing.
     *
     * @param filename          name of the JPEG just written, or null outside PCI mode
     * @param headingDeg        true-north bearing at capture time, or NaN
     * @param captureLatencyMs  shutter-to-file latency for this capture, or 0 if not measured
     */
    public void confirmImageCaptureSuccess(@Nullable Location capturedLocation,
                                           @Nullable String filename,
                                           float headingDeg,
                                           @Nullable String headingSource,
                                           long captureLatencyMs) {
        float distanceFromLastM = 0f;
        if (capturedLocation != null && lastCaptureLocation != null) {
            distanceFromLastM = lastCaptureLocation.distanceTo(capturedLocation);
        }
        if (capturedLocation != null) {
            lastCaptureLocation = capturedLocation;
        }
        imagesCaptured++;
        Log.d(TAG, "Image capture confirmed - lastCaptureLocation updated, total: " + imagesCaptured);

        if (surveyLogger != null) {
            surveyLogger.log("image #%d  %s  %.1fm since last  accuracy=%.0fm%s",
                    imagesCaptured,
                    filename != null ? filename : "(unnamed)",
                    distanceFromLastM,
                    currentAccuracy,
                    captureLatencyMs > 0
                            ? String.format(Locale.US, "  shutter=%dms", captureLatencyMs) : "");
        }

        if (!pciMode) return;

        if (captureLatencyMs > 0) {
            noteCaptureLatency(captureLatencyMs);
        }
        final PciStreamWriter writer = pciWriter;
        final ExecutorService exec = pciExecutor;
        if (writer == null || exec == null || exec.isShutdown()
                || capturedLocation == null || filename == null) {
            return;
        }
        pciRecordsWritten++;
        final int seq = pciRecordsWritten;
        final float dist = distanceFromLastM;
        final double lat = capturedLocation.getLatitude();
        final double lng = capturedLocation.getLongitude();
        final float acc = capturedLocation.getAccuracy();
        final float spd = currentSpeed;
        final long ts = capturedLocation.getTime();
        try {
            exec.execute(() -> {
                try {
                    writer.writeRecord(seq, filename, ts, lat, lng, acc,
                            headingDeg, headingSource, spd, dist);
                } catch (IOException e) {
                    Log.e(TAG, "pci.jsonl write failed for " + filename, e);
                }
            });
        } catch (RejectedExecutionException e) {
            // Survey is stopping. Roll the counter back so it keeps matching pci.jsonl.
            pciRecordsWritten--;
            Log.w(TAG, "PCI writer shutting down, dropped record for " + filename);
        }
    }

    // ==================== PCI pacing ====================

    /**
     * Feed the measured shutter latency in and recompute the spacing that is actually
     * achievable. Captures are serial, so two successive images cannot be closer together
     * than {@code speed x latency}; below that the configured interval is unattainable and we
     * widen rather than drop triggers, keeping image spacing uniform.
     */
    private void noteCaptureLatency(long latencyMs) {
        pciCaptureLatencyMs = (pciCaptureLatencyMs <= 0)
                ? latencyMs
                : 0.7 * pciCaptureLatencyMs + 0.3 * latencyMs;
        recomputeEffectivePciInterval();
    }

    private void recomputeEffectivePciInterval() {
        if (pciCaptureLatencyMs <= 0) {
            pciEffectiveIntervalMeters = pciIntervalMeters;
            return;
        }
        float speedMps = currentSpeed / 3.6f;
        float achievable = (float) (speedMps * (pciCaptureLatencyMs / 1000.0) * PCI_PACE_SAFETY);
        pciEffectiveIntervalMeters = Math.max(pciIntervalMeters, achievable);
    }

    /** Spacing currently in force: the configured interval, or wider when the camera can't keep up. */
    public float getEffectiveCaptureIntervalMeters() {
        return pciMode ? pciEffectiveIntervalMeters : captureIntervalMeters;
    }

    /**
     * Highest speed (km/h) at which the configured PCI interval is still attainable.
     * Returns NaN before the first capture latency has been measured.
     */
    public float getSustainablePciSpeedKmh() {
        if (pciCaptureLatencyMs <= 0) return Float.NaN;
        return (float) (3.6 * pciIntervalMeters / (pciCaptureLatencyMs / 1000.0 * PCI_PACE_SAFETY));
    }

    /**
     * Average the low-pass gravity vector over a short window at survey start to derive how
     * the phone is mounted. Only valid while stationary - under way the accelerometer reports
     * vehicle acceleration too, and there is no way to separate it from tilt. If the window
     * elapses while moving we publish nothing rather than a wrong angle.
     *
     * <p>Android reports specific force, so at rest {@code g/|g|} is the device-frame "up"
     * vector. The back camera looks along -Z, so downward tilt of the optical axis below
     * horizontal is {@code asin(u_z)}: flat on its back gives +90 (aimed at the ground),
     * upright in portrait gives 0 (aimed at the horizon).
     */
    private void sampleMountOrientation() {
        if (System.currentTimeMillis() < mountPitchSampleUntilMs) {
            if (currentSpeed >= 2.0f) {
                // Moving - the reading is contaminated. Abandon rather than guess.
                mountPitchSampleUntilMs = 0L;
                Log.w(TAG, "Mount orientation skipped - vehicle moving at survey start");
                return;
            }
            gravitySumX += gravityValues[0];
            gravitySumY += gravityValues[1];
            gravitySumZ += gravityValues[2];
            gravitySampleCount++;
            return;
        }

        mountPitchSampleUntilMs = 0L;   // one-shot, whatever the outcome
        if (gravitySampleCount <= 20) {
            Log.w(TAG, "Mount orientation skipped - only " + gravitySampleCount + " samples");
            return;
        }
        double gx = gravitySumX / gravitySampleCount;
        double gy = gravitySumY / gravitySampleCount;
        double gz = gravitySumZ / gravitySampleCount;
        double mag = Math.sqrt(gx * gx + gy * gy + gz * gz);
        if (mag <= 1.0) {
            Log.w(TAG, "Mount orientation skipped - implausible gravity magnitude " + mag);
            return;
        }
        double uz = Math.max(-1.0, Math.min(1.0, gz / mag));
        mountPitchDeg = (float) Math.toDegrees(Math.asin(uz));
        mountRollDeg = (float) Math.toDegrees(Math.atan2(gx, Math.sqrt(gy * gy + gz * gz)));
        mountPitchValid = true;
        Log.i(TAG, String.format(Locale.US,
                "Mount orientation: pitch=%.1f deg (down-positive), roll=%.1f deg, n=%d",
                mountPitchDeg, mountRollDeg, gravitySampleCount));
    }

    /** Recorded when a distance trigger fired but a capture was already in flight. */
    public void notePciSkippedTrigger() {
        pciSkippedTriggers++;
    }

    public boolean isPciMode() { return pciMode; }
    public float getPciIntervalMeters() { return pciIntervalMeters; }
    public int getPciRecordsWritten() { return pciRecordsWritten; }
    public int getPciSkippedTriggers() { return pciSkippedTriggers; }

    /** Called once the camera has bound, so the still format reaches the survey metadata. */
    public void setPciCameraInfo(@Nullable String imageResolution, int jpegQuality) {
        this.pciImageResolution = imageResolution;
        this.pciJpegQuality = jpegQuality;
    }

    /**
     * True-north heading for the current fix, or NaN when unavailable.
     *
     * <p>GPS course-over-ground only: inside a vehicle the magnetometer sits in a steel shell
     * next to speaker magnets and a frequently magnetic phone mount, so a fused compass adds
     * an unverifiable error source. Below the speed gate no heading is claimed at all.
     */
    public float getHeadingDegrees() {
        Location l = lastLocation;
        if (l != null && l.hasBearing() && l.getSpeed() >= 2.0f) {   // getSpeed() is m/s
            return (l.getBearing() % 360f + 360f) % 360f;
        }
        return Float.NaN;
    }

    /**
     * Provenance for a heading value: {@code "gps"} or {@code "none"}. Takes the value rather
     * than re-reading {@code lastLocation}, so the pair cannot disagree if a fix arrives
     * between the two calls.
     */
    public static String headingSourceFor(float headingDeg) {
        return Float.isNaN(headingDeg) ? "none" : "gps";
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
            if (detectionWriter != null) {
                try {
                    detectionWriter.writeDetection(meta);
                } catch (IOException e) {
                    Log.e(TAG, "Failed to stream detection", e);
                }
            }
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

    // ==================== Sign inventory API ====================

    /**
     * Feed one analyzed frame into the sign tracker.
     *
     * <p>Called from the foreground service's detection executor on <b>every</b>
     * analyzed frame, including frames with no detections - empty calls are what
     * let sightings time out and close. This is deliberately independent of image
     * capture: {@link #logDetection} only records signs that happen to coincide
     * with a saved still, which misses every sign between capture points.
     *
     * @param detections detections from this frame (may be empty)
     * @param latitude   vehicle latitude at frame time
     * @param longitude  vehicle longitude at frame time
     * @param nowMs      frame timestamp, epoch ms
     */
    public void trackDetections(@NonNull List<Detection> detections,
                                double latitude, double longitude, long nowMs) {
        if (!isRecording || isPaused) return;
        SignTracker tracker = signTracker;
        if (tracker == null) return;
        tracker.update(detections, latitude, longitude, nowMs);
    }

    /**
     * Close every open sighting. Called on pause and at survey stop so a sign in
     * view at that moment is still recorded rather than dropped.
     */
    public void flushSignTracker() {
        SignTracker tracker = signTracker;
        if (tracker != null) {
            tracker.flush();
        }
    }

    /**
     * Unique physical signs confirmed so far. Drives the HUD; {@code signs.json},
     * rebuilt from {@code sign_sightings.jsonl} at finalize, is authoritative.
     */
    public int getUniqueSignCount() {
        SignTracker tracker = signTracker;
        return tracker != null ? tracker.getUniqueSignCount() : 0;
    }

    /** Persist a closed sighting. Runs on whichever thread closed it. */
    private void onSignSightingClosed(@NonNull SignSighting sighting) {
        SignSightingWriter writer = signSightingWriter;
        if (writer == null) return;
        try {
            writer.writeSighting(sighting);
        } catch (IOException e) {
            Log.e(TAG, "Failed to stream sign sighting", e);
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
        
        // Process any remaining partial distance window before stopping
        // Uses actual totalDistance as label since it's not a full grid interval
        processTrailingPartialWindow();
        
        // Save any partial interval data that hasn't been recorded yet
        savePartialIntervalIfNeeded();

        markInterrupted();

        closeStreamWriters();
        stopCheckpointTimer();
        
        isRecording = false;
        isPaused = false;
        isAutoPaused = false;
        stationarySinceTimestamp = 0;
        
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
            iriIntervalMeters,
            videoFilePath,
            videoDurationMs,
            videoSizeBytes,
            intervalsFilePath
        );
        
        // ==================== Memory Cleanup ====================
        // Clear all buffers after building result to free memory immediately.
        // This is critical for long surveys to prevent OOM on subsequent operations.
        int locCount = locationPoints.size();
        int segCount = intervalSegments.size();
        int iriCount = iriSegments.size();
        
        locationPoints.clear();
        intervalSegments.clear();
        iriSegments.clear();
        verticalAccelBuffer.clear();
        intervalPath.clear();
        intervalSpeeds.clear();
        intervalVerticalAccels.clear();
        intervalHorizontalAccels.clear();
        intervalIRIs.clear();
        clearDetectionLog();
        
        // Unregister sensors and stop GPS to prevent further callbacks
        unregisterSensors();
        stopLocationUpdates();
        
        Log.d(TAG, "Survey buffers cleared: " + locCount + " locations, " + 
              segCount + " intervals, " + iriCount + " IRI segments freed");
        
        // Safe listener capture
        final SurveyDataListener currentListener = this.listener;
        if (currentListener != null) {
            currentListener.onRecordingStateChanged(false);
            currentListener.onSurveyComplete(result);
        }
        
        Log.d(TAG, "Survey stopped: " + currentSurveyName +
              ", Duration: " + duration + "s, Distance: " + totalDistance + "km" +
              ", Avg eIRI: " + avgIRI + ", Max eIRI: " + maxIRI +
              ", IRI Readings: " + iriCount + ", Intervals: " + segCount);

        logSurveySummary(duration, locCount, segCount, iriCount, avgSpeed, avgIRI);
        closeSurveyLogger();

        return result;
    }

    /**
     * Closes the survey log with the numbers the survey actually produced, and names the reason
     * when it produced nothing. An empty survey looks identical to a broken one in the database;
     * this is the line that tells them apart.
     */
    private void logSurveySummary(long duration, int locCount, int segCount, int iriCount,
                                  float avgSpeed, float avgIRI) {
        if (surveyLogger == null) {
            return;
        }
        surveyLogger.log("SURVEY STOP  duration=%ds  distance=%.3fkm  avgSpeed=%.1fkm/h",
                duration, totalDistance, avgSpeed);
        surveyLogger.log("  gpsPoints=%d  intervals=%d  iriReadings=%d  dataPoints=%d  images=%d",
                locCount, segCount, iriCount, dataPoints, imagesCaptured);
        surveyLogger.log("  avgIRI=%.3f  maxIRI=%.3f  pausedFor=%.0fs",
                avgIRI, maxIRI, totalPausedTime / 1000.0);

        if (!firstFixLogged) {
            surveyLogger.log("  DIAGNOSIS no GPS fix was ever received. Distance, intervals and "
                    + "IRI are all zero for that reason, not because recording failed. Check "
                    + "location permission, that location services are on, and whether the "
                    + "phone had sky view.");
        } else if (locCount == 0) {
            surveyLogger.log("  DIAGNOSIS a fix arrived but no point was stored -- the survey "
                    + "was paused for its whole duration.");
        } else if (segCount == 0) {
            surveyLogger.log("  DIAGNOSIS %d GPS points but no interval closed: the vehicle "
                    + "never covered the %.0fm interval distance.", locCount, iriIntervalMeters);
        }
        surveyLogger.log("========================================");
    }

    /** Flushes and releases the survey log. Safe to call when no log is open. */
    private void closeSurveyLogger() {
        if (surveyLogger != null) {
            surveyLogger.close();
            surveyLogger = null;
        }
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

    /** True when paused automatically because the vehicle stopped. */
    public boolean isAutoPaused() {
        return isAutoPaused;
    }

    /**
     * Pause the survey (manual). If already auto-paused, converts to manual control
     * so auto-resume will not occur when the vehicle moves again.
     */
    public void pauseSurvey() {
        if (!isRecording) {
            return;
        }
        if (isPaused) {
            if (isAutoPaused) {
                isAutoPaused = false;
                Log.d(TAG, "Manual takeover while auto-paused");
                notifyPauseStateChanged();
            }
            return;
        }
        applyPause(System.currentTimeMillis(), false);
    }

    /**
     * Resume the survey (manual).
     */
    public void resumeSurvey() {
        if (!isRecording || !isPaused) {
            return;
        }
        isAutoPaused = false;
        stationarySinceTimestamp = 0;
        applyResume(false);
    }

    private void applyPause(long effectivePauseStartMs, boolean auto) {
        if (!isRecording || isPaused) {
            return;
        }

        isPaused = true;
        isAutoPaused = auto;
        pauseStartTime = effectivePauseStartMs;

        iriWindowDistanceM = 0f;
        resetIriWindowState();
        savePartialIntervalIfNeeded();
        // Close signs still in view: the vehicle has stopped, so nothing more will
        // be added to them and a resume should start fresh sightings.
        flushSignTracker();

        Log.d(TAG, auto ? "Survey auto-paused" : "Survey paused");
        if (surveyLogger != null) {
            surveyLogger.log("PAUSE (%s) at %.3fkm", auto ? "auto" : "manual", totalDistance);
        }
        notifyPauseStateChanged();
    }

    private void applyResume(boolean fromAuto) {
        if (!isRecording || !isPaused) {
            return;
        }

        long now = System.currentTimeMillis();
        if (pauseStartTime > 0) {
            totalPausedTime += (now - pauseStartTime);
        }
        pauseStartTime = 0;
        isPaused = false;
        isAutoPaused = false;

        iriWindowDistanceM = 0f;
        lastAccelTimestampNs = 0;
        verticalAccelBuffer.clear();
        beginFreshInterval();
        stationarySinceTimestamp = 0;

        Log.d(TAG, fromAuto ? "Survey auto-resumed" : "Survey resumed");
        if (surveyLogger != null) {
            surveyLogger.log("RESUME (%s) after %.0fs paused in total",
                    fromAuto ? "auto" : "manual", totalPausedTime / 1000.0);
        }
        notifyPauseStateChanged();
    }

    private void autoPause() {
        if (!autoPauseEnabled || !isRecording || isPaused || !vehicleHasMovedOnce) {
            return;
        }
        long pauseStart = stationarySinceTimestamp > 0
                ? stationarySinceTimestamp
                : System.currentTimeMillis();
        stationarySinceTimestamp = 0;
        applyPause(pauseStart, true);
    }

    private void autoResume() {
        if (!isRecording || !isPaused || !isAutoPaused) {
            return;
        }
        applyResume(true);
    }

    private void beginFreshInterval() {
        intervalPath.clear();
        intervalSpeeds.clear();
        intervalVerticalAccels.clear();
        intervalHorizontalAccels.clear();
        intervalIRIs.clear();
        intervalStartTime = System.currentTimeMillis();
        if (lastLocation != null) {
            intervalStartLocation = lastLocation;
            lastIntervalEndLocation = lastLocation;
            intervalPath.add(lastLocation);
        } else {
            intervalStartLocation = null;
            lastIntervalEndLocation = null;
        }
    }

    private void notifyPauseStateChanged() {
        final SurveyDataListener currentListener = this.listener;
        if (currentListener != null) {
            final boolean paused = isPaused;
            final boolean auto = isAutoPaused;
            mainHandler.post(() -> currentListener.onPauseStateChanged(paused, auto));
        }
    }

    private void evaluateAutoPauseState(long now) {
        if (!isRecording || !autoPauseEnabled) {
            return;
        }

        if (currentSpeed >= autoPauseResumeSpeedKmh) {
            vehicleHasMovedOnce = true;
        }

        if (!isPaused) {
            if (vehicleHasMovedOnce && currentSpeed == 0f) {
                if (stationarySinceTimestamp == 0) {
                    stationarySinceTimestamp = now;
                } else if (now - stationarySinceTimestamp >= autoPauseDwellSeconds * 1000L) {
                    autoPause();
                }
            } else {
                stationarySinceTimestamp = 0;
            }
        } else if (isAutoPaused && currentSpeed >= autoPauseResumeSpeedKmh) {
            autoResume();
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
    
    private float calculateRawWindowIri(List<Float> accelerations) {
        if (accelerations == null || accelerations.isEmpty()) {
            return 0f;
        }

        float peak = 0f;
        float sumSquares = 0f;

        for (Float accel : accelerations) {
            float absAccel = Math.abs(accel);
            if (absAccel > peak) {
                peak = absAccel;
            }
            sumSquares += accel * accel;
        }

        float rms = (float) Math.sqrt(sumSquares / accelerations.size());
        return (this.iriAlpha * peak + this.iriBeta * rms) * this.vehicleMultiplier;
    }

    private float applyIriCalibration(float rawIRI) {
        return Math.max(0f, rawIRI * this.calibrationFactor - this.baselineOffset);
    }

    /**
     * Calculate eIRI for the current window using the calibrated algorithm:
     * rawIRI = (alpha * peak + beta * rms) * vehicleMultiplier
     * eIRI = max(0, rawIRI * calibrationFactor - baselineOffset)
     * 
     * The calibration factor and baseline offset are tuned for LCMS alignment:
     * - calibrationFactor scales overall output to match LCMS ground-truth
     * - baselineOffset subtracts residual bias from smooth-road readings
     * 
     * @param accelerations List of vertical acceleration values in the window
     * @return Calculated eIRI value
     */
    private float calculateWindowIRI(List<Float> accelerations) {
        if (accelerations == null || accelerations.isEmpty()) {
            return 0f;
        }

        float rawIRI = calculateRawWindowIri(accelerations);
        float eIRI = applyIriCalibration(rawIRI);

        Log.d(TAG, String.format("Window IRI: rawIRI=%.3f, eIRI=%.3f (samples=%d)",
            rawIRI, eIRI, accelerations.size()));

        return eIRI;
    }
    
    /**
     * Snap a stored IRI interval to the allowed 5/10/15/20 m steps.
     */
    private static float snapIriIntervalMeters(float value) {
        float snapped = Math.round(value / 5f) * 5f;
        if (snapped < 5f) return 5f;
        if (snapped > 20f) return 20f;
        return snapped;
    }

    private void resetIriWindowState() {
        verticalAccelBuffer.clear();
        lastAccelTimestampNs = 0;
    }

    /**
     * Close all completed distance windows. Multiple windows may close in one accelerometer tick
     * when distance has overshot the interval threshold.
     * 
     * Phase 2: always emits a grid entry per tick (even if invalid) to keep distances exact.
     */
    private void closeIriWindowsIfReady() {
        while (iriWindowDistanceM >= iriIntervalMeters) {
            chainageTickCount++;
            processChainageTick();
            iriWindowDistanceM -= iriIntervalMeters;
        }
    }

    /**
     * Process a single chainage tick at exact distance (chainageTickCount * iriIntervalMeters).
     * Called once per complete interval from closeIriWindowsIfReady().
     * 
     * Phase 2: always emits an IRISegment with nominal distance; validity flags indicate
     * whether eIRI is trustworthy.
     */
    private void processChainageTick() {
        // Nominal distance label: exact multiple of interval
        double nominalDistanceKm = (chainageTickCount * iriIntervalMeters) / 1000.0;
        
        // Determine validity
        boolean hasSufficientSamples = verticalAccelBuffer.size() >= MIN_IRI_SAMPLES;
        boolean isSpeedValid = currentSpeed >= minSpeedKmh && currentSpeed <= maxSpeedKmh;
        boolean valid = hasSufficientSamples && isSpeedValid;
        
        String flagReason = null;
        if (!hasSufficientSamples) {
            flagReason = "insufficient_samples";
        } else if (!isSpeedValid) {
            flagReason = "speed_out_of_range";
        }
        
        // Calculate IRI (valid or zero for invalid)
        float rawWindowIRI = 0f;
        float windowIRI = 0f;
        if (valid && !verticalAccelBuffer.isEmpty()) {
            rawWindowIRI = calculateRawWindowIri(verticalAccelBuffer);
            windowIRI = applyIriCalibration(rawWindowIRI);
        }
        
        // Build and store the segment (always, to keep grid gap-free)
        buildAndStoreIriSegment(rawWindowIRI, windowIRI, nominalDistanceKm, valid, flagReason);
        
        // Reset buffer for next window
        resetIriWindowState();
        
        // Trigger image capture at this chainage tick (if GPS available and accurate)
        if (lastLocation != null && currentAccuracy < GPS_ACCURACY_THRESHOLD) {
            triggerImageCapture(lastLocation);
        }
        
        // Record interval segment at this chainage tick (exact interval length)
        if (lastLocation != null) {
            recordIntervalSegment(lastLocation, iriIntervalMeters);
        }
    }
    
    /**
     * Shared helper to build and store an IRISegment. Used by processChainageTick() for
     * exact-chainage readings and by processTrailingPartialWindow() for the final partial.
     * 
     * @param rawWindowIRI  raw IRI before calibration (0 if invalid)
     * @param windowIRI     calibrated eIRI (0 if invalid)
     * @param distanceKmLabel distance label for this segment (exact multiple or actual for trailing)
     * @param valid         true if eIRI is trustworthy
     * @param flagReason    null if valid, otherwise "insufficient_samples" or "speed_out_of_range"
     */
    private void buildAndStoreIriSegment(float rawWindowIRI, float windowIRI,
                                          double distanceKmLabel, boolean valid,
                                          @Nullable String flagReason) {
        // Update current IRI for real-time display (only if valid)
        if (valid) {
            currentIRI = windowIRI;
        }
        
        // Update statistics only for valid readings
        if (isRecording && !isPaused && valid) {
            iriSum += windowIRI;
            dataPoints++;
            if (windowIRI > maxIRI) {
                maxIRI = windowIRI;
            }
        }
        
        // Add to interval buffer for interval-level aggregation
        if (isRecording && !isPaused) {
            intervalIRIs.add(windowIRI);
        }
        
        // Build segment with validity info
        IRISegment segment = new IRISegment(
            iriSegments.size(),
            System.currentTimeMillis(),
            currentLatitude,
            currentLongitude,
            windowIRI,
            distanceKmLabel,
            iriIntervalMeters,
            currentSpeed,
            valid,
            flagReason
        );
        iriSegments.add(segment);
        
        // Stream to disk
        if (iriWriter != null) {
            try {
                iriWriter.writeReading(segment, rawWindowIRI);
            } catch (IOException e) {
                Log.e(TAG, "Failed to stream IRI reading", e);
            }
        }
        
        Log.d(TAG, String.format("IRI Segment #%d: eIRI=%.2f at (%.6f, %.6f), distance=%.3f km, window=%.0fm, speed=%.1f km/h, valid=%b%s",
            segment.id, segment.eIRI, segment.latitude, segment.longitude, segment.distanceKm,
            segment.windowDistanceMeters, segment.speedKmh, segment.valid,
            segment.flagReason != null ? " (" + segment.flagReason + ")" : ""));
        
        // Notify listener with new IRI value (only for valid readings)
        if (valid) {
            final SurveyDataListener currentListener = this.listener;
            if (currentListener != null) {
                final float iri = currentIRI;
                mainHandler.post(() -> currentListener.onIRIUpdate(iri, getIRIStatus(iri)));
            }
        }
    }
    
    /**
     * Process trailing partial window at survey stop. Unlike processChainageTick(), this uses
     * the actual totalDistance as the label since it's not a full grid interval.
     * 
     * @return true if a partial segment was recorded
     */
    private boolean processTrailingPartialWindow() {
        if (verticalAccelBuffer.isEmpty()) {
            return false;
        }
        
        if (iriWindowDistanceM < iriIntervalMeters * PARTIAL_WINDOW_DISTANCE_FRACTION) {
            Log.d(TAG, "Trailing partial too small: " + iriWindowDistanceM + "m");
            return false;
        }
        
        if (verticalAccelBuffer.size() < MIN_IRI_SAMPLES) {
            Log.d(TAG, "Trailing partial insufficient samples: " + verticalAccelBuffer.size());
            return false;
        }
        
        boolean isSpeedValid = currentSpeed >= minSpeedKmh && currentSpeed <= maxSpeedKmh;
        
        float rawWindowIRI = 0f;
        float windowIRI = 0f;
        boolean valid = isSpeedValid;
        String flagReason = isSpeedValid ? null : "speed_out_of_range";
        
        if (valid) {
            rawWindowIRI = calculateRawWindowIri(verticalAccelBuffer);
            windowIRI = applyIriCalibration(rawWindowIRI);
        }
        
        // Use actual totalDistance for the trailing partial (not a grid point)
        buildAndStoreIriSegment(rawWindowIRI, windowIRI, totalDistance, valid, flagReason);
        resetIriWindowState();
        return true;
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
        
        // Low-pass filter to separate gravity (configurable alpha for LCMS alignment)
        final float alpha = this.gravityFilterAlpha;
        gravityValues[0] = alpha * gravityValues[0] + (1 - alpha) * calibratedValues[0];
        gravityValues[1] = alpha * gravityValues[1] + (1 - alpha) * calibratedValues[1];
        gravityValues[2] = alpha * gravityValues[2] + (1 - alpha) * calibratedValues[2];

        if (mountPitchSampleUntilMs > 0) {
            sampleMountOrientation();
        }

        // Calculate linear acceleration
        linearAcceleration[0] = calibratedValues[0] - gravityValues[0];
        linearAcceleration[1] = calibratedValues[1] - gravityValues[1];
        linearAcceleration[2] = calibratedValues[2] - gravityValues[2];
        
        // Calculate vertical acceleration using gravity-vector projection (LCMS alignment)
        // This produces signed values and is orientation-independent
        float gMag = (float) Math.sqrt(
            gravityValues[0] * gravityValues[0] +
            gravityValues[1] * gravityValues[1] +
            gravityValues[2] * gravityValues[2]
        );
        
        float verticalAccel;
        if (gMag > 0.5f) {
            // Project linear acceleration onto gravity unit vector (true vertical)
            // Dot product gives signed vertical acceleration
            verticalAccel = (
                linearAcceleration[0] * gravityValues[0] +
                linearAcceleration[1] * gravityValues[1] +
                linearAcceleration[2] * gravityValues[2]
            ) / gMag;
        } else {
            // Fallback during sensor warm-up: use old magnitude method
            verticalAccel = (float) Math.sqrt(
                linearAcceleration[0] * linearAcceleration[0] + 
                linearAcceleration[1] * linearAcceleration[1]
            );
        }
        
        // Calculate horizontal acceleration (Z-axis)
        float horizontalAccel = Math.abs(linearAcceleration[2]);
        
        // Apply configurable noise threshold (dead-band filter for LCMS alignment)
        // Uses Math.abs() since verticalAccel is now signed from gravity projection
        if (Math.abs(verticalAccel) < noiseThreshold) verticalAccel = 0f;
        if (Math.abs(horizontalAccel) < noiseThreshold) horizontalAccel = 0f;
        
        // Smoothing for display purposes
        final float smoothingFactor = 0.5f;
        smoothedVerticalAccel = smoothedVerticalAccel * (1 - smoothingFactor) + verticalAccel * smoothingFactor;
        smoothedHorizontalAccel = smoothedHorizontalAccel * (1 - smoothingFactor) + horizontalAccel * smoothingFactor;
        
        // Cap unrealistic values
        if (smoothedVerticalAccel > 20f) smoothedVerticalAccel = 20f;
        if (smoothedHorizontalAccel > 20f) smoothedHorizontalAccel = 20f;
        
        // Collect data for current interval (capped to prevent OOM on long surveys)
        if (isRecording && !isPaused) {
            if (intervalVerticalAccels.size() < MAX_ACCEL_SAMPLES_PER_INTERVAL) {
                intervalVerticalAccels.add(smoothedVerticalAccel);
                intervalHorizontalAccels.add(smoothedHorizontalAccel);
            }
        }
        
        // ==================== Distance-Windowed eIRI Calculation ====================
        // Phase 2: accumulate distance unconditionally (speed validity only affects IRI
        // trustworthiness at tick time, not whether the odometer advances).
        if (isRecording && !isPaused) {
            long timestampNs = event.timestamp;
            if (lastAccelTimestampNs > 0) {
                float dtSeconds = (timestampNs - lastAccelTimestampNs) / 1_000_000_000f;
                if (dtSeconds > 0f && dtSeconds < 1.0f && currentSpeed > 0f) {
                    iriWindowDistanceM += (currentSpeed / 3.6f) * dtSeconds;
                }
            }
            lastAccelTimestampNs = timestampNs;

            // Raw, unsmoothed vertical acceleration for accurate IRI calculation
            verticalAccelBuffer.add(verticalAccel);

            if (iriSamplesWriter != null
                    && currentSpeed >= minSpeedKmh
                    && currentSpeed <= maxSpeedKmh) {
                try {
                    iriSamplesWriter.writeSample(
                            event.timestamp,
                            verticalAccel,
                            currentSpeed,
                            currentLatitude,
                            currentLongitude
                    );
                } catch (IOException e) {
                    Log.e(TAG, "Failed to stream IRI sample", e);
                }
            }

            closeIriWindowsIfReady();
        }
        
        // Notify listener with acceleration updates (for HUD display)
        // Throttled to 5 Hz to reduce main thread load during long surveys
        long now = System.currentTimeMillis();
        if (now - lastAccelUpdateMs >= UI_UPDATE_INTERVAL_MS) {
            lastAccelUpdateMs = now;
            
            // Safe listener capture pattern
            final SurveyDataListener currentListener = this.listener;
            
            if (currentListener != null) {
                final float vertAccel = smoothedVerticalAccel;
                final float horizAccel = smoothedHorizontalAccel;
                mainHandler.post(() -> {
                    // Use captured variable - safe from NPE even if this.listener becomes null
                    currentListener.onAccelerationUpdate(vertAccel, horizAccel);
                });
            }
        }
    }
    
    // ==================== Location Handling ====================
    
    @Override
    public void onLocationChanged(@NonNull Location location) {
        currentLatitude = location.getLatitude();
        currentLongitude = location.getLongitude();
        currentAccuracy = location.getAccuracy();

        // How long the phone took to see a satellite is the first thing worth knowing about a
        // survey that came back empty, so it is logged once, with the wait that preceded it.
        if (isRecording && !firstFixLogged) {
            firstFixLogged = true;
            if (surveyLogger != null) {
                surveyLogger.log("  first GPS fix after %.1fs  accuracy=%.0fm  at %.6f,%.6f",
                        (System.currentTimeMillis() - startTime) / 1000.0,
                        currentAccuracy, currentLatitude, currentLongitude);
                if (currentAccuracy >= GPS_ACCURACY_THRESHOLD) {
                    surveyLogger.log("  WARNING accuracy is worse than the %.0fm capture "
                            + "threshold -- no images will be taken until it improves",
                            (float) GPS_ACCURACY_THRESHOLD);
                }
            }
        }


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

        evaluateAutoPauseState(System.currentTimeMillis());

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

            if (gpsWriter != null) {
                try {
                    gpsWriter.writePoint(
                            location.getLatitude(),
                            location.getLongitude(),
                            location.getAccuracy(),
                            currentSpeed,
                            location.getTime(),
                            totalDistance);
                } catch (IOException e) {
                    Log.e(TAG, "Failed to stream GPS point", e);
                }
            }

            if (totalDistance - lastCheckpointDistanceKm >= CHECKPOINT_DISTANCE_KM) {
                lastCheckpointDistanceKm = totalDistance;
                checkpointSession();
            }
            
            // Interval tracking - buffer data regardless of GPS accuracy
            // Phase 2: buffering only; closing is handled by processChainageTick()
            if (intervalStartLocation == null) {
                intervalStartLocation = location;
            }
            intervalPath.add(location);
            intervalSpeeds.add(currentSpeed);
            
            // Initialize interval tracking on first fix (periodic recording in processChainageTick)
            checkAndRecordInterval(location);
        }
        
        // ==================== Image Capture Logic ====================
        // Phase 2: Periodic captures at exact chainage now handled by processChainageTick().
        // This block handles only the initial start-of-road capture.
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
        
        // Notify listener (throttled to 5 Hz to reduce main thread load)
        long now = System.currentTimeMillis();
        if (now - lastLocationUpdateMs >= UI_UPDATE_INTERVAL_MS) {
            lastLocationUpdateMs = now;
            
            // Safe listener capture
            final SurveyDataListener currentListener = this.listener;
            
            if (currentListener != null) {
                final float speed = currentSpeed;
                final double distance = totalDistance;
                final int signal = signalStrength;
                final double lat = currentLatitude;
                final double lng = currentLongitude;
                final float accuracy = currentAccuracy;
                mainHandler.post(() -> {
                    currentListener.onSpeedUpdate(speed);
                    currentListener.onLocationUpdate(lat, lng, accuracy);
                    currentListener.onDistanceUpdate(distance);
                    currentListener.onGpsSignalUpdate(signal);
                });
            }
        }
    }
    
    /**
     * Handle initial image capture at survey start.
     * Phase 2: Periodic image captures are now triggered by processChainageTick() at
     * exact chainage intervals; this method only handles the start-of-road capture.
     */
    private void checkAndTriggerImageCapture(Location location) {
        if (lastCaptureLocation == null) {
            // First accurate GPS fix - trigger first image capture at road start
            triggerImageCapture(location);
            Log.d(TAG, "Initial image capture triggered (GPS accuracy good)");
            return;
        }
        
        float distanceSinceLastCapture = lastCaptureLocation.distanceTo(location);
        // In PCI mode this is the adaptive interval, which widens when the shutter cannot
        // keep up at the current speed. Outside PCI mode it is the plain configured value.
        if (pciMode) {
            recomputeEffectivePciInterval();
        }
        float threshold = pciMode ? pciEffectiveIntervalMeters : captureIntervalMeters;

        if (distanceSinceLastCapture >= threshold) {
            // Distance threshold met - trigger image capture
            // Note: lastCaptureLocation will be updated via confirmImageCaptureSuccess()
            // when the fragment confirms the image was actually saved
            triggerImageCapture(location);
            Log.d(TAG, String.format(Locale.US,
                "Image capture triggered at %.2fm distance (interval: %.1fm)",
                distanceSinceLastCapture, threshold));
        }
        // Periodic captures now handled by processChainageTick() outside PCI mode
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

        // Stream to disk immediately to prevent OOM on long surveys
        if (intervalWriter != null) {
            try {
                intervalWriter.writeInterval(segment);
            } catch (IOException e) {
                Log.e(TAG, "Failed to stream interval to disk", e);
                if (surveyLogger != null) {
                    surveyLogger.logError("interval #" + (intervalSegments.size() + 1)
                            + " could not be written to intervals.jsonl", e);
                }
            }
        } else if (surveyLogger != null) {
            surveyLogger.log("WARNING interval #%d recorded with no writer open -- "
                    + "it exists in memory only", intervalSegments.size() + 1);
        }
        
        // Also keep in memory for backwards compatibility with SurveyResult
        // Note: For very long surveys, consider removing this to save memory
        intervalSegments.add(segment);
        
        Log.d(TAG, String.format("Interval segment #%d recorded: %.2fm, avgIRI=%.2f, maxIRI=%.2f",
            intervalSegments.size(), distanceMeters, avgIRI, maxIRIVal));

        if (surveyLogger != null) {
            surveyLogger.log("interval #%d  %.1fm  avgSpeed=%.1fkm/h  avgIRI=%.2f  maxIRI=%.2f  "
                            + "totalDistance=%.3fkm",
                    intervalSegments.size(), distanceMeters, avgSpeed, avgIRI, maxIRIVal,
                    totalDistance);
        }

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
     * Initialize interval tracking on first location fix.
     * Phase 2: Periodic interval recording is now triggered by processChainageTick() at
     * exact chainage intervals; this method only handles first-fix initialization.
     */
    private void checkAndRecordInterval(Location location) {
        if (lastIntervalEndLocation == null) {
            // First location - initialize interval tracking
            lastIntervalEndLocation = location;
            intervalStartLocation = location;
            intervalStartTime = System.currentTimeMillis();
        }
        // Periodic interval recording now handled by processChainageTick()
    }

    // ==================== Session checkpoint (crash recovery) ====================

    @NonNull
    private SurveySessionWriter.SessionSnapshot buildSessionSnapshot() {
        SurveySessionWriter.SessionSnapshot snapshot = new SurveySessionWriter.SessionSnapshot();
        snapshot.surveyId = currentSurveyId;
        snapshot.surveyName = currentSurveyName;
        snapshot.surveyNumber = currentSurveyNumber;
        snapshot.startTimeMs = startTime;
        snapshot.iriIntervalMeters = iriIntervalMeters;
        snapshot.captureIntervalMeters = iriIntervalMeters;
        snapshot.distanceKm = totalDistance;
        long now = System.currentTimeMillis();
        long paused = totalPausedTime;
        if (isPaused && pauseStartTime > 0) {
            paused += (now - pauseStartTime);
        }
        snapshot.durationSec = Math.max(0L, (now - startTime - paused) / 1000L);
        snapshot.avgIRI = dataPoints > 0 ? iriSum / dataPoints : 0f;
        snapshot.maxIRI = maxIRI;
        snapshot.dataPoints = dataPoints;
        snapshot.intervalCount = intervalWriter != null
                ? intervalWriter.getIntervalsWritten()
                : intervalSegments.size();
        snapshot.iriReadingCount = iriWriter != null
                ? iriWriter.getReadingsWritten()
                : iriSegments.size();
        snapshot.imagesCaptured = imagesCaptured;
        snapshot.lastLatitude = currentLatitude;
        snapshot.lastLongitude = currentLongitude;
        // PCI fields. pciRecordsWritten is tracked here rather than read off pciWriter so the
        // snapshot stays valid after the writer has been closed (markInterrupted runs first,
        // but stopSurvey ordering should not be load-bearing).
        snapshot.pciMode = pciMode;
        if (pciMode) {
            snapshot.pciCaptureIntervalMeters = pciIntervalMeters;
            snapshot.pciRecordsWritten = pciRecordsWritten;
            snapshot.pciSkippedTriggers = pciSkippedTriggers;
            snapshot.mountHeightM = pciMountHeightM;
            snapshot.mountPitchValid = mountPitchValid;
            snapshot.mountPitchDeg = mountPitchDeg;
            snapshot.mountRollDeg = mountRollDeg;
            snapshot.imageResolution = pciImageResolution;
            snapshot.jpegQuality = pciJpegQuality;
        }
        return snapshot;
    }

    /** Periodic checkpoint while recording (also callable from crash hooks). */
    public void checkpointSession() {
        if (!isRecording || sessionWriter == null) return;
        try {
            sessionWriter.writeCheckpoint(
                    buildSessionSnapshot(), SurveySessionWriter.STATUS_RECORDING);
        } catch (IOException e) {
            Log.e(TAG, "checkpointSession failed", e);
            AppErrorLogger.recordWarning(context, e, TAG);
        }
    }

    /** Best-effort mark before unexpected teardown; recovery skips if later completed. */
    public void markInterrupted() {
        if (sessionWriter == null) return;
        try {
            sessionWriter.writeCheckpoint(
                    buildSessionSnapshot(), SurveySessionWriter.STATUS_INTERRUPTED);
        } catch (IOException e) {
            Log.e(TAG, "markInterrupted failed", e);
            AppErrorLogger.recordWarning(context, e, TAG);
        }
    }

    private void startCheckpointTimer() {
        stopCheckpointTimer();
        checkpointThread = new HandlerThread("SurveyCheckpoint");
        checkpointThread.start();
        checkpointHandler = new Handler(checkpointThread.getLooper());
        checkpointRunnable = new Runnable() {
            @Override
            public void run() {
                checkpointSession();
                if (checkpointHandler != null && isRecording) {
                    checkpointHandler.postDelayed(this, CHECKPOINT_INTERVAL_MS);
                }
            }
        };
        checkpointHandler.postDelayed(checkpointRunnable, CHECKPOINT_INTERVAL_MS);
    }

    private void stopCheckpointTimer() {
        if (checkpointHandler != null && checkpointRunnable != null) {
            checkpointHandler.removeCallbacks(checkpointRunnable);
        }
        if (checkpointThread != null) {
            checkpointThread.quitSafely();
            checkpointThread = null;
        }
        checkpointHandler = null;
        checkpointRunnable = null;
    }

    private void closeStreamWriters() {
        if (intervalWriter != null) {
            Log.d(TAG, "Interval stream writer closed: "
                    + intervalWriter.getIntervalsWritten() + " intervals");
            intervalWriter.close();
            intervalWriter = null;
        }
        if (iriWriter != null) {
            iriWriter.close();
            iriWriter = null;
        }
        if (iriSamplesWriter != null) {
            iriSamplesWriter.close();
            iriSamplesWriter = null;
        }
        if (gpsWriter != null) {
            gpsWriter.close();
            gpsWriter = null;
        }
        if (detectionWriter != null) {
            detectionWriter.close();
            detectionWriter = null;
        }
        // Flush before closing, or a sign still in view at survey stop is lost.
        if (signTracker != null) {
            signTracker.flush();
            signTracker.setSightingListener(null);
            signTracker = null;
        }
        if (signSightingWriter != null) {
            Log.d(TAG, "Sign sighting writer closed: "
                    + signSightingWriter.getSightingsWritten() + " sightings");
            signSightingWriter.close();
            signSightingWriter = null;
        }
        // Drain queued PCI records before closing the writer, or the tail of the survey is lost.
        if (pciExecutor != null) {
            pciExecutor.shutdown();
            try {
                if (!pciExecutor.awaitTermination(3, TimeUnit.SECONDS)) {
                    Log.w(TAG, "PCI writer queue did not drain in 3s");
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
            pciExecutor = null;
        }
        if (pciWriter != null) {
            Log.d(TAG, "PCI stream writer closed: "
                    + pciWriter.getRecordsWritten() + " records");
            pciWriter.close();
            pciWriter = null;
        }
        sessionWriter = null;
        currentSurveyDir = null;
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

