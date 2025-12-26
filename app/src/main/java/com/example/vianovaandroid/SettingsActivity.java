package com.example.vianovaandroid;

import android.os.Bundle;
import android.view.MenuItem;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import android.content.SharedPreferences;
import android.content.Context;
import com.google.android.material.slider.Slider;
import java.util.Locale;

public class SettingsActivity extends AppCompatActivity {
    private static final String PREFS_SURVEY_SETTINGS = "survey_settings";
    private static final String KEY_CAPTURE_INTERVAL = "capture_interval_meters";
    private static final float DEFAULT_CAPTURE_INTERVAL = 5.0f;
    
    private SharedPreferences calibrationPrefs;
    private SharedPreferences surveyPrefs;
    private Button calibrateButton;
    private Button resetCalibrationButton;
    private Slider sliderCaptureInterval;
    private TextView textIntervalValue;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        // Set up toolbar with back button
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Settings");
        }

        calibrationPrefs = getSharedPreferences("sensor_calibration", MODE_PRIVATE);
        surveyPrefs = getSharedPreferences(PREFS_SURVEY_SETTINGS, MODE_PRIVATE);
        
        // Initialize views
        calibrateButton = findViewById(R.id.calibrateButton);
        resetCalibrationButton = findViewById(R.id.resetCalibrationButton);
        sliderCaptureInterval = findViewById(R.id.sliderCaptureInterval);
        textIntervalValue = findViewById(R.id.textIntervalValue);

        // Set up capture interval slider
        setupCaptureIntervalSlider();

        // Set up click listeners
        calibrateButton.setOnClickListener(v -> calibrateSensors());
        resetCalibrationButton.setOnClickListener(v -> resetCalibration());
    }
    
    private void setupCaptureIntervalSlider() {
        // Load saved interval or use default
        float savedInterval = surveyPrefs.getFloat(KEY_CAPTURE_INTERVAL, DEFAULT_CAPTURE_INTERVAL);
        sliderCaptureInterval.setValue(savedInterval);
        updateIntervalText(savedInterval);
        
        // Listen for changes
        sliderCaptureInterval.addOnChangeListener((slider, value, fromUser) -> {
            updateIntervalText(value);
            // Save immediately when user changes
            if (fromUser) {
                surveyPrefs.edit()
                    .putFloat(KEY_CAPTURE_INTERVAL, value)
                    .apply();
            }
        });
        
        // Show confirmation when user releases the slider
        sliderCaptureInterval.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(Slider slider) {
                // Not needed
            }
            
            @Override
            public void onStopTrackingTouch(Slider slider) {
                float value = slider.getValue();
                Toast.makeText(SettingsActivity.this, 
                    String.format(Locale.US, "Capture interval set to %.0f meters", value), 
                    Toast.LENGTH_SHORT).show();
            }
        });
    }
    
    private void updateIntervalText(float value) {
        textIntervalValue.setText(String.format(Locale.US, "%.0f m", value));
    }

    private void calibrateSensors() {
        // Store calibration values
        SharedPreferences.Editor editor = calibrationPrefs.edit();
        editor.putFloat("x_offset", 0.0f); // Add your calibration logic here
        editor.putFloat("y_offset", 0.0f);
        editor.putFloat("z_offset", 0.0f);
        editor.apply();

        Toast.makeText(this, "Sensors calibrated", Toast.LENGTH_SHORT).show();
    }

    private void resetCalibration() {
        SharedPreferences.Editor editor = calibrationPrefs.edit();
        editor.remove("x_offset");
        editor.remove("y_offset");
        editor.remove("z_offset");
        editor.apply();

        Toast.makeText(this, "Calibration reset", Toast.LENGTH_SHORT).show();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
} 