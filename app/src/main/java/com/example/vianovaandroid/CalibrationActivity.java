package com.example.vianovaandroid;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MenuItem;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class CalibrationActivity extends AppCompatActivity implements SensorEventListener {
    private static final String TAG = "CalibrationActivity";
    private static final int CALIBRATION_DURATION = 5000; // 5 seconds is enough
    private static final int SAMPLES_NEEDED = 100;
    private static final int SENSOR_DELAY = SensorManager.SENSOR_DELAY_FASTEST; // Use fastest sampling rate
    private static final float GRAVITY = 9.81f;
    private static final float ACCURACY_THRESHOLD = 95.0f;

    private SensorManager sensorManager;
    private Sensor accelerometer;
    private TextView statusText;
    private ProgressBar progressBar;
    private Button startButton;
    private Button saveButton;

    private List<Float> xReadings = new ArrayList<>();
    private List<Float> yReadings = new ArrayList<>();
    private List<Float> zReadings = new ArrayList<>();

    private float xOffset = 0f;
    private float yOffset = 0f;
    private float zOffset = 0f;
    private boolean isCalibrating = false;
    private Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_calibration);

        // Initialize views
        statusText = findViewById(R.id.statusText);
        progressBar = findViewById(R.id.progressBar);
        startButton = findViewById(R.id.startCalibrationButton);
        saveButton = findViewById(R.id.saveCalibrationButton);

        // Initialize sensors
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);

        // Load existing calibration values
        loadCalibrationValues();

        startButton.setOnClickListener(v -> startCalibration());
        saveButton.setOnClickListener(v -> saveCalibration());
        saveButton.setEnabled(false);

        // Set up toolbar
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Sensor Calibration");
        }
    }

    private void startCalibration() {
        // Clear previous readings
        xReadings.clear();
        yReadings.clear();
        zReadings.clear();
        isCalibrating = true;
        
        // Update UI
        startButton.setEnabled(false);
        saveButton.setEnabled(false);
        progressBar.setProgress(0);
        statusText.setText("Place device on a flat, level surface and keep it completely still...");

        // Register sensor listener
        sensorManager.registerListener(this, accelerometer, SENSOR_DELAY);

        // Start countdown with a warmup period
        handler.postDelayed(() -> {
            if (isCalibrating) {
                statusText.setText("Calibrating... Keep device still");
            }
        }, 2000); // 2 second warmup

        handler.postDelayed(this::finishCalibration, CALIBRATION_DURATION);
    }

    private void finishCalibration() {
        isCalibrating = false;
        sensorManager.unregisterListener(this);

        if (xReadings.size() < SAMPLES_NEEDED) {
            statusText.setText("Calibration failed. Not enough samples collected. Please try again.");
            startButton.setEnabled(true);
            saveButton.setEnabled(false);
            return;
        }

        // Calculate gravity vector components
        float[] gravityVector = calculateGravityVector(xReadings, yReadings, zReadings);
        
        // Calculate total acceleration magnitude including gravity
        double measuredGravity = Math.sqrt(
            gravityVector[0] * gravityVector[0] + 
            gravityVector[1] * gravityVector[1] + 
            (gravityVector[2] + GRAVITY) * (gravityVector[2] + GRAVITY)  // Add GRAVITY here
        );

        // Calculate accuracy factor as percentage of ideal gravity (9.81 m/s²)
        double accuracyFactor = (measuredGravity / GRAVITY) * 100;
        accuracyFactor = Math.min(100, Math.max(0, accuracyFactor));

        // Calculate offsets
        xOffset = -gravityVector[0];  // Negate the offsets to correct the readings
        yOffset = -gravityVector[1];
        zOffset = -(gravityVector[2] + GRAVITY); // Include gravity compensation

        // Update UI with detailed status
        String result = String.format(Locale.US,
            "Calibration complete!\n" +
            "Accuracy Factor: %.2f%%\n" +
            "Mean acceleration magnitude: %.3f m/s²\n" +
            "Samples: %d\n" +
            "Noise level: ± %.3f m/s²",
            accuracyFactor,
            measuredGravity,
            xReadings.size(),
            calculateNoise(zReadings)
        );
        statusText.setText(result);
        
        boolean isAccurate = accuracyFactor >= 98.0f; // Stricter threshold
        startButton.setEnabled(true);
        saveButton.setEnabled(isAccurate);

        if (!isAccurate) {
            Toast.makeText(this, 
                "Calibration accuracy too low. Please ensure device is on a stable, level surface and try again.", 
                Toast.LENGTH_LONG).show();
        }

        // Log calibration results
        Log.d(TAG, String.format("Calibration results - Accuracy: %.2f%%, Gravity: %.3f m/s², Samples: %d",
            accuracyFactor, measuredGravity, xReadings.size()));
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!isCalibrating) return;

        try {
            // Collect samples
            xReadings.add(event.values[0]);
            yReadings.add(event.values[1]);
            zReadings.add(event.values[2]);

            // Update progress
            int progress = Math.min(100, (xReadings.size() * 100) / SAMPLES_NEEDED);
            progressBar.setProgress(progress);

            // Log sample collection
            if (xReadings.size() % 50 == 0) {
                Log.d(TAG, "Samples collected: " + xReadings.size());
            }
        } catch (Exception e) {
            Log.e(TAG, "Error collecting sensor data", e);
        }
    }

    private String getAccuracyIndicator(float value) {
        if (isValueNearZero(value)) return "✓";
        if (value > 0) return "← Rotate left";
        return "→ Rotate right";
    }

    private boolean isValueNearZero(float value) {
        return Math.abs(value) < 0.1; // Threshold of 0.1 m/s²
    }

    private String getCalibrationStatus(float x, float y, float z) {
        if (isValueNearZero(x) && isValueNearZero(y) && isValueNearZero(z)) {
            return "Perfect! You can save the calibration now.";
        }
        return "Adjust device orientation until all values show ✓";
    }

    private int calculateProgress(float x, float y, float z) {
        float xProgress = Math.max(0, 100 - Math.abs(x) * 20);
        float yProgress = Math.max(0, 100 - Math.abs(y) * 20);
        float zProgress = Math.max(0, 100 - Math.abs(z) * 20);
        return (int) ((xProgress + yProgress + zProgress) / 3);
    }

    private void saveCalibration() {
        if (xReadings.isEmpty() || yReadings.isEmpty() || zReadings.isEmpty()) {
            Toast.makeText(this, "No calibration data available", Toast.LENGTH_SHORT).show();
            return;
        }

        float xOffset = calculateMean(xReadings);
        float yOffset = calculateMean(yReadings);
        float zOffset = calculateMean(zReadings);

        SharedPreferences prefs = getSharedPreferences("sensor_calibration", MODE_PRIVATE);
        prefs.edit()
            .putFloat("x_offset", xOffset)
            .putFloat("y_offset", yOffset)
            .putFloat("z_offset", zOffset)
            .apply();

        Toast.makeText(this, "Calibration saved successfully", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void loadCalibrationValues() {
        SharedPreferences prefs = getSharedPreferences("sensor_calibration", MODE_PRIVATE);
        xOffset = prefs.getFloat("x_offset", 0f);
        yOffset = prefs.getFloat("y_offset", 0f);
        zOffset = prefs.getFloat("z_offset", 0f);

        String currentValues = String.format(Locale.US,
            "Current calibration values:\nX: %.3f\nY: %.3f\nZ: %.3f",
            xOffset, yOffset, zOffset);
        statusText.setText(currentValues);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // Not needed
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (isCalibrating) {
            isCalibrating = false;
            sensorManager.unregisterListener(this);
            startButton.setEnabled(true);
            saveButton.setEnabled(false);
            statusText.setText("Calibration interrupted. Please try again.");
        }
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private float calculateMean(List<Float> values) {
        if (values == null || values.isEmpty()) {
            return 0f;
        }
        float sum = 0;
        for (float value : values) {
            sum += value;
        }
        return sum / values.size();
    }

    private float[] calculateGravityVector(List<Float> x, List<Float> y, List<Float> z) {
        // Remove initial readings (warmup period)
        int warmupSamples = Math.min(20, x.size() / 5);
        x = x.subList(warmupSamples, x.size());
        y = y.subList(warmupSamples, y.size());
        z = z.subList(warmupSamples, z.size());

        // Calculate means with stricter outlier removal
        float xMean = calculateRobustMean(x);
        float yMean = calculateRobustMean(y);
        float zMean = calculateRobustMean(z);

        return new float[]{xMean, yMean, zMean};
    }

    private float calculateRobustMean(List<Float> values) {
        ArrayList<Float> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        
        // Get median
        float median = sorted.get(sorted.size() / 2);
        
        // Filter values within 0.5 standard deviations of median (stricter filtering)
        float stdDev = calculateStdDev(sorted, median);
        List<Float> filtered = new ArrayList<>();
        
        for (float value : values) {
            if (Math.abs(value - median) <= 0.5f * stdDev) {  // More strict filtering
                filtered.add(value);
            }
        }
        
        return filtered.isEmpty() ? median : calculateMean(filtered);
    }

    private float calculateNoise(List<Float> values) {
        float mean = calculateMean(values);
        float maxDev = 0;
        
        for (float value : values) {
            maxDev = Math.max(maxDev, Math.abs(value - mean));
        }
        
        return maxDev;
    }

    private float calculateStdDev(List<Float> values, float mean) {
        float sumSquaredDiff = 0;
        for (float value : values) {
            float diff = value - mean;
            sumSquaredDiff += diff * diff;
        }
        return (float) Math.sqrt(sumSquaredDiff / values.size());
    }
} 