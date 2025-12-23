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
import androidx.core.app.ActivityCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;

import java.util.ArrayList;
import java.util.List;

/**
 * SurveyManager - Handles GPS, Sensor data collection and survey recording.
 * Extracted from MainActivity to support Fragment-based architecture.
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
    private String currentSurveyName;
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
    
    // IRI calculation
    private float currentIRI = 0f;
    private float maxIRI = 0f;
    private float iriSum = 0f;
    private int dataPoints = 0;
    
    // ==================== eIRI Windowed Calculation (matching Python iricode.py) ====================
    // Algorithm: eIRI = alpha * peak + beta * rms
    // Window: 1 second of vertical acceleration data
    private static final float IRI_ALPHA = 0.8f;  // Peak weight
    private static final float IRI_BETA = 0.5f;   // RMS weight
    private static final int IRI_WINDOW_SIZE_MS = 1000; // 1 second window
    
    // Buffer for vertical acceleration readings within the current window
    private final List<Float> verticalAccelBuffer = new ArrayList<>();
    private long windowStartTime = 0;
    
    // Store all eIRI segments for export (matching Python output structure)
    private final List<IRISegment> iriSegments = new ArrayList<>();
    
    /**
     * Represents a single eIRI segment (1 second window)
     */
    public static class IRISegment {
        public final int id;
        public final long timestamp;
        public final double latitude;
        public final double longitude;
        public final float eIRI;
        
        public IRISegment(int id, long timestamp, double latitude, double longitude, float eIRI) {
            this.id = id;
            this.timestamp = timestamp;
            this.latitude = latitude;
            this.longitude = longitude;
            this.eIRI = eIRI;
        }
    }
    
    // Listener
    private SurveyDataListener listener;
    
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
    }
    
    /**
     * Survey result data class
     */
    public static class SurveyResult {
        public final String surveyName;
        public final long duration; // seconds
        public final double distance; // km
        public final float avgSpeed; // km/h
        public final float avgIRI;
        public final float maxIRI;
        public final int dataPoints;
        public final List<Location> locationPoints;
        
        public SurveyResult(String surveyName, long duration, double distance, 
                          float avgSpeed, float avgIRI, float maxIRI, 
                          int dataPoints, List<Location> locationPoints) {
            this.surveyName = surveyName;
            this.duration = duration;
            this.distance = distance;
            this.avgSpeed = avgSpeed;
            this.avgIRI = avgIRI;
            this.maxIRI = maxIRI;
            this.dataPoints = dataPoints;
            this.locationPoints = locationPoints;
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
    public void startSurvey(String surveyName) {
        this.currentSurveyName = surveyName;
        this.isRecording = true;
        this.startTime = System.currentTimeMillis();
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
        
        // Start collecting data
        startLocationUpdates();
        registerSensors();
        
        if (listener != null) {
            listener.onRecordingStateChanged(true);
        }
        
        Log.d(TAG, "Survey started: " + surveyName);
    }
    
    /**
     * Stop current survey and return results
     */
    public SurveyResult stopSurvey() {
        if (!isRecording) {
            return null;
        }
        
        // Process any remaining data in the buffer before stopping
        if (!verticalAccelBuffer.isEmpty()) {
            processIRIWindow();
        }
        
        isRecording = false;
        long duration = (System.currentTimeMillis() - startTime) / 1000;
        float avgIRI = dataPoints > 0 ? iriSum / dataPoints : 0f;
        float avgSpeed = duration > 0 ? (float) (totalDistance / (duration / 3600.0)) : 0f;
        
        SurveyResult result = new SurveyResult(
            currentSurveyName,
            duration,
            totalDistance,
            avgSpeed,
            avgIRI,
            maxIRI,
            dataPoints,
            new ArrayList<>(locationPoints)
        );
        
        if (listener != null) {
            listener.onRecordingStateChanged(false);
            listener.onSurveyComplete(result);
        }
        
        Log.d(TAG, "Survey stopped: " + currentSurveyName + 
              ", Duration: " + duration + "s, Distance: " + totalDistance + "km" +
              ", Avg eIRI: " + avgIRI + ", Max eIRI: " + maxIRI + 
              ", Segments: " + iriSegments.size());
        
        return result;
    }
    
    /**
     * Check if currently recording
     */
    public boolean isRecording() {
        return isRecording;
    }
    
    /**
     * Get current survey duration in seconds
     */
    public long getCurrentDuration() {
        if (!isRecording) return 0;
        return (System.currentTimeMillis() - startTime) / 1000;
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
        
        // Calculate eIRI using the Python formula
        float eIRI = IRI_ALPHA * peak + IRI_BETA * rms;
        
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
        
        // Calculate eIRI for this window
        float windowIRI = calculateWindowIRI(verticalAccelBuffer);
        
        // Update current IRI (for real-time display)
        currentIRI = windowIRI;
        
        // Update statistics
        if (isRecording) {
            iriSum += windowIRI;
            dataPoints++;
            if (windowIRI > maxIRI) {
                maxIRI = windowIRI;
            }
            
            // Store segment with GPS coordinates
            IRISegment segment = new IRISegment(
                iriSegments.size(),
                System.currentTimeMillis(),
                currentLatitude,
                currentLongitude,
                windowIRI
            );
            iriSegments.add(segment);
            
            Log.d(TAG, String.format("IRI Segment #%d: eIRI=%.2f at (%.6f, %.6f)", 
                segment.id, segment.eIRI, segment.latitude, segment.longitude));
        }
        
        // Notify listener with new IRI value
        if (listener != null) {
            final float iri = currentIRI;
            mainHandler.post(() -> {
                listener.onIRIUpdate(iri, getIRIStatus(iri));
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
        if (listener != null) {
            mainHandler.post(() -> {
                listener.onAccelerationUpdate(smoothedVerticalAccel, smoothedHorizontalAccel);
                // Note: IRI updates are now sent from processIRIWindow() every 1 second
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
        if (isRecording && lastLocation != null) {
            float segmentDistance = lastLocation.distanceTo(location) / 1000f; // km
            if (segmentDistance < 1f) { // Ignore GPS errors (>1km jump)
                totalDistance += segmentDistance;
            }
        }
        
        // Store location point during recording
        if (isRecording) {
            locationPoints.add(location);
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
        if (listener != null) {
            final float speed = currentSpeed;
            final double distance = totalDistance;
            final int signal = signalStrength;
            mainHandler.post(() -> {
                listener.onSpeedUpdate(speed);
                listener.onLocationUpdate(currentLatitude, currentLongitude, currentAccuracy);
                listener.onDistanceUpdate(distance);
                listener.onGpsSignalUpdate(signal);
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

