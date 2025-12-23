package com.example.vianovaandroid.calibration;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.PowerManager;
import java.util.ArrayList;
import java.util.List;

public class CalibrationManager implements SensorEventListener {
    private static final int WINDOW_SIZE = 300;
    private static final int DROP_COUNT = 50;
    private static final float TOLERANCE = 0.01f;
    private static final float REFERENCE_GRAVITY = 9.80665f;
    
    private final Context context;
    private final SensorManager sensorManager;
    private final PowerManager.WakeLock wakeLock;
    private final List<Float> magnitudes;
    private final CalibrationCallback callback;
    
    private int sampleCount = 0;
    private boolean isCalibrating = false;

    public interface CalibrationCallback {
        void onProgress(int progress);
        void onSuccess(float scaleFactor, float meanMagnitude);
        void onFailure(String reason);
    }

    public CalibrationManager(Context context, CalibrationCallback callback) {
        this.context = context;
        this.callback = callback;
        this.magnitudes = new ArrayList<>();
        
        sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        PowerManager powerManager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ViaNovaAndroid:Calibration");
    }

    public void startCalibration() {
        if (isCalibrating) return;
        
        isCalibrating = true;
        sampleCount = 0;
        magnitudes.clear();
        
        wakeLock.acquire(30*1000L); // 30 second timeout
        
        Sensor accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME);
    }

    public void stopCalibration() {
        if (!isCalibrating) return;
        
        sensorManager.unregisterListener(this);
        if (wakeLock.isHeld()) {
            wakeLock.release();
        }
        isCalibrating = false;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!isCalibrating) return;

        sampleCount++;
        
        // Drop first 50 samples to allow sensor settling
        if (sampleCount <= DROP_COUNT) {
            callback.onProgress(0);
            return;
        }

        // Calculate magnitude
        float x = event.values[0];
        float y = event.values[1];
        float z = event.values[2];
        float magnitude = (float) Math.sqrt(x*x + y*y + z*z);
        
        magnitudes.add(magnitude);

        // Update progress
        int progress = (magnitudes.size() * 100) / WINDOW_SIZE;
        callback.onProgress(progress);

        // Check if we have enough samples
        if (magnitudes.size() >= WINDOW_SIZE) {
            processResults();
        }
    }

    private void processResults() {
        // Calculate statistics
        float sum = 0;
        float sumSquares = 0;
        
        for (float magnitude : magnitudes) {
            sum += magnitude;
            sumSquares += magnitude * magnitude;
        }
        
        float mean = sum / magnitudes.size();
        float variance = (sumSquares / magnitudes.size()) - (mean * mean);
        float stdDev = (float) Math.sqrt(variance);
        
        // Check stability
        float ratio = stdDev / mean;
        
        if (ratio < TOLERANCE) {
            // Calibration successful
            float scaleFactor = REFERENCE_GRAVITY / mean;
            
            // Save calibration results
            SharedPreferences prefs = context.getSharedPreferences("ViaNovaSettings", Context.MODE_PRIVATE);
            prefs.edit()
                .putFloat("scale_factor", scaleFactor)
                .putFloat("mean_acceleration", mean)
                .putLong("calibration_time", System.currentTimeMillis())
                .apply();
            
            callback.onSuccess(scaleFactor, mean);
        } else {
            callback.onFailure("Device movement detected during calibration");
        }
        
        stopCalibration();
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // Not needed
    }
} 