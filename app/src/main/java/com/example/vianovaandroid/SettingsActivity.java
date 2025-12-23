package com.example.vianovaandroid;

import android.os.Bundle;
import android.view.MenuItem;
import android.widget.Button;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import android.content.SharedPreferences;
import android.content.Context;

public class SettingsActivity extends AppCompatActivity {
    private SharedPreferences preferences;
    private Button calibrateButton;
    private Button resetCalibrationButton;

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

        preferences = getSharedPreferences("sensor_calibration", MODE_PRIVATE);
        
        // Initialize buttons
        calibrateButton = findViewById(R.id.calibrateButton);
        resetCalibrationButton = findViewById(R.id.resetCalibrationButton);

        // Set up click listeners
        calibrateButton.setOnClickListener(v -> calibrateSensors());
        resetCalibrationButton.setOnClickListener(v -> resetCalibration());
    }

    private void calibrateSensors() {
        // Store calibration values
        SharedPreferences.Editor editor = preferences.edit();
        editor.putFloat("x_offset", 0.0f); // Add your calibration logic here
        editor.putFloat("y_offset", 0.0f);
        editor.putFloat("z_offset", 0.0f);
        editor.apply();

        Toast.makeText(this, "Sensors calibrated", Toast.LENGTH_SHORT).show();
    }

    private void resetCalibration() {
        SharedPreferences.Editor editor = preferences.edit();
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