package com.example.vianovaandroid;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.slider.RangeSlider;
import com.google.android.material.slider.Slider;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.radiobutton.MaterialRadioButton;

import java.util.List;
import java.util.Locale;

public class SettingsActivity extends AppCompatActivity {
    private static final String PREFS_SURVEY_SETTINGS = "survey_settings";
    private static final String KEY_CAPTURE_INTERVAL = "capture_interval_meters";
    private static final float DEFAULT_CAPTURE_INTERVAL = 5.0f;
    
    // New Preference Keys
    private static final String KEY_VEHICLE_TYPE = "vehicle_type";
    private static final String KEY_SPEED_MIN = "speed_min_kmh";
    private static final String KEY_SPEED_MAX = "speed_max_kmh";
    private static final String KEY_IRI_ALPHA = "iri_alpha";
    private static final String KEY_IRI_BETA = "iri_beta";
    private static final String KEY_KEEP_SCREEN_ON = "keep_screen_on";

    // Image Capture Preference Keys
    public static final String KEY_ENABLE_IMAGE_CAPTURE = "enable_image_capture";

    // Video Recording Preference Keys
    public static final String KEY_ENABLE_VIDEO        = "enable_video_recording";
    public static final String KEY_ENABLE_VIDEO_AUDIO  = "enable_video_audio";
    public static final String KEY_VIDEO_QUALITY       = "video_quality"; // "FHD"|"HD"|"SD"
    public static final String DEFAULT_VIDEO_QUALITY   = "FHD";

    // Road Sign Detection Preference Keys
    public static final String KEY_ENABLE_DETECTION    = "enable_detection";
    public static final String KEY_SHOW_CONFIDENCE     = "show_detection_confidence";
    public static final String KEY_MIN_CONFIDENCE      = "min_detection_confidence";
    public static final float  DEFAULT_MIN_CONFIDENCE  = 0.5f;

    private SharedPreferences calibrationPrefs;
    private SharedPreferences surveyPrefs;
    private Button calibrateButton;
    private Button resetCalibrationButton;
    private Slider sliderCaptureInterval;
    private TextView textIntervalValue;
    private TextView labelCaptureInterval;
    private TextView captureIntervalHelp;
    private SwitchMaterial switchEnableImageCapture;

    // New UI Elements
    private SwitchMaterial switchKeepScreenOn;
    private Spinner spinnerVehicleType;
    private RangeSlider sliderSpeedRange;
    private TextView textSpeedRange;
    private Slider sliderAlpha, sliderBeta;
    private TextView textAlphaValue, textBetaValue;

    // Video Recording UI Elements
    private SwitchMaterial switchEnableVideo;
    private SwitchMaterial switchEnableVideoAudio;
    private RadioGroup    radioVideoQuality;
    private MaterialRadioButton radioVideoFhd, radioVideoHd, radioVideoSd;

    // Road Sign Detection UI Elements
    private SwitchMaterial switchEnableDetection;
    private SwitchMaterial switchShowConfidence;
    private Slider sliderMinConfidence;
    private TextView textMinConfidenceValue;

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
        labelCaptureInterval = findViewById(R.id.labelCaptureInterval);
        captureIntervalHelp = findViewById(R.id.captureIntervalHelp);
        switchEnableImageCapture = findViewById(R.id.switchEnableImageCapture);
        switchKeepScreenOn = findViewById(R.id.switchKeepScreenOn);

        // Set up capture interval slider
        setupCaptureIntervalSlider();

        // Set up image-capture master toggle (gates the interval slider above).
        setupImageCaptureSettings();

        // Set up click listeners
        calibrateButton.setOnClickListener(v -> calibrateSensors());
        resetCalibrationButton.setOnClickListener(v -> resetCalibration());
        
        // --- General Settings ---
        setupGeneralSettings();

        // --- Video Recording Settings ---
        setupVideoSettings();

        // --- Road Sign Detection Settings ---
        setupDetectionSettings();

        // --- Vehicle Type Setup ---
        setupVehicleTypeSpinner();

        // --- Speed Range Setup ---
        setupSpeedRangeSlider();

        // --- Sensitivity Setup ---
        setupSensitivitySliders();
    }
    
    private void setupGeneralSettings() {
        boolean keepScreenOn = surveyPrefs.getBoolean(KEY_KEEP_SCREEN_ON, true);
        switchKeepScreenOn.setChecked(keepScreenOn);
        
        switchKeepScreenOn.setOnCheckedChangeListener((buttonView, isChecked) -> {
            surveyPrefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, isChecked).apply();
        });
    }

    /**
     * Wire the image-capture master toggle. When it is off, no photos are taken during a
     * survey - the interval slider is greyed out to reflect that it has no effect.
     * GPS / sensor / IRI recording is unaffected.
     */
    private void setupImageCaptureSettings() {
        boolean imageCaptureEnabled = surveyPrefs.getBoolean(KEY_ENABLE_IMAGE_CAPTURE, true);
        switchEnableImageCapture.setChecked(imageCaptureEnabled);
        applyImageCaptureSubControlsEnabled(imageCaptureEnabled);

        switchEnableImageCapture.setOnCheckedChangeListener((b, isChecked) -> {
            surveyPrefs.edit().putBoolean(KEY_ENABLE_IMAGE_CAPTURE, isChecked).apply();
            applyImageCaptureSubControlsEnabled(isChecked);
        });
    }

    /** Grey out the capture-interval slider + labels when image capture is turned off. */
    private void applyImageCaptureSubControlsEnabled(boolean enabled) {
        float alpha = enabled ? 1.0f : 0.4f;
        sliderCaptureInterval.setEnabled(enabled);
        sliderCaptureInterval.setAlpha(alpha);
        textIntervalValue.setAlpha(alpha);
        if (labelCaptureInterval != null) labelCaptureInterval.setAlpha(alpha);
        if (captureIntervalHelp != null) captureIntervalHelp.setAlpha(alpha);
    }

    /**
     * Wire the three video-recording controls (master enable, audio toggle, quality radio)
     * to the survey_settings SharedPreferences. When the master toggle is off, the audio
     * + quality controls are greyed out and become non-interactive.
     */
    private void setupVideoSettings() {
        switchEnableVideo      = findViewById(R.id.switchEnableVideo);
        switchEnableVideoAudio = findViewById(R.id.switchEnableVideoAudio);
        radioVideoQuality      = findViewById(R.id.radioVideoQuality);
        radioVideoFhd          = findViewById(R.id.radioVideoFhd);
        radioVideoHd           = findViewById(R.id.radioVideoHd);
        radioVideoSd           = findViewById(R.id.radioVideoSd);

        boolean videoEnabled = surveyPrefs.getBoolean(KEY_ENABLE_VIDEO, true);
        boolean audioEnabled = surveyPrefs.getBoolean(KEY_ENABLE_VIDEO_AUDIO, true);
        String  quality      = surveyPrefs.getString(KEY_VIDEO_QUALITY, DEFAULT_VIDEO_QUALITY);

        switchEnableVideo.setChecked(videoEnabled);
        switchEnableVideoAudio.setChecked(audioEnabled);
        switch (quality) {
            case "SD":  radioVideoSd.setChecked(true);  break;
            case "HD":  radioVideoHd.setChecked(true);  break;
            case "FHD": default: radioVideoFhd.setChecked(true); break;
        }
        applyVideoSubControlsEnabled(videoEnabled);

        switchEnableVideo.setOnCheckedChangeListener((b, isChecked) -> {
            surveyPrefs.edit().putBoolean(KEY_ENABLE_VIDEO, isChecked).apply();
            applyVideoSubControlsEnabled(isChecked);
        });

        switchEnableVideoAudio.setOnCheckedChangeListener((b, isChecked) -> {
            surveyPrefs.edit().putBoolean(KEY_ENABLE_VIDEO_AUDIO, isChecked).apply();
        });

        radioVideoQuality.setOnCheckedChangeListener((group, checkedId) -> {
            String q;
            if (checkedId == R.id.radioVideoSd) q = "SD";
            else if (checkedId == R.id.radioVideoHd) q = "HD";
            else q = "FHD";
            surveyPrefs.edit().putString(KEY_VIDEO_QUALITY, q).apply();
        });
    }

    /** Grey out the audio + quality controls when the master switch is off. */
    private void applyVideoSubControlsEnabled(boolean enabled) {
        switchEnableVideoAudio.setEnabled(enabled);
        radioVideoFhd.setEnabled(enabled);
        radioVideoHd.setEnabled(enabled);
        radioVideoSd.setEnabled(enabled);
        float alpha = enabled ? 1.0f : 0.4f;
        switchEnableVideoAudio.setAlpha(alpha);
        radioVideoQuality.setAlpha(alpha);
    }

    /**
     * Wire the road sign detection master toggle, the show-confidence toggle,
     * and the minimum confidence slider. Sub-controls are greyed out when the
     * master switch is off.
     */
    private void setupDetectionSettings() {
        switchEnableDetection   = findViewById(R.id.switchEnableDetection);
        switchShowConfidence    = findViewById(R.id.switchShowConfidence);
        sliderMinConfidence     = findViewById(R.id.sliderMinConfidence);
        textMinConfidenceValue  = findViewById(R.id.textMinConfidenceValue);

        if (switchEnableDetection == null) {
            // Layout doesn't include the detection section yet (e.g. older XML
            // override). Skip silently rather than crashing.
            return;
        }

        boolean detectionEnabled = surveyPrefs.getBoolean(KEY_ENABLE_DETECTION, true);
        boolean showConfidence   = surveyPrefs.getBoolean(KEY_SHOW_CONFIDENCE, false);
        float   minConfidence    = surveyPrefs.getFloat(KEY_MIN_CONFIDENCE, DEFAULT_MIN_CONFIDENCE);

        // Snap to valid slider step to avoid IllegalStateException
        minConfidence = snapToSliderStep(minConfidence, 0.3f, 0.9f, 0.05f);

        switchEnableDetection.setChecked(detectionEnabled);
        switchShowConfidence.setChecked(showConfidence);
        sliderMinConfidence.setValue(minConfidence);
        updateMinConfidenceText(minConfidence);
        applyDetectionSubControlsEnabled(detectionEnabled);

        switchEnableDetection.setOnCheckedChangeListener((b, isChecked) -> {
            surveyPrefs.edit().putBoolean(KEY_ENABLE_DETECTION, isChecked).apply();
            applyDetectionSubControlsEnabled(isChecked);
        });

        switchShowConfidence.setOnCheckedChangeListener((b, isChecked) ->
                surveyPrefs.edit().putBoolean(KEY_SHOW_CONFIDENCE, isChecked).apply());

        sliderMinConfidence.addOnChangeListener((slider, value, fromUser) -> {
            updateMinConfidenceText(value);
            if (fromUser) {
                surveyPrefs.edit().putFloat(KEY_MIN_CONFIDENCE, value).apply();
            }
        });
    }

    private void updateMinConfidenceText(float value) {
        if (textMinConfidenceValue != null) {
            textMinConfidenceValue.setText(String.format(Locale.US,
                    "%.0f%%", value * 100f));
        }
    }

    private void applyDetectionSubControlsEnabled(boolean enabled) {
        if (switchShowConfidence == null) return;
        float alpha = enabled ? 1.0f : 0.4f;
        switchShowConfidence.setEnabled(enabled);
        switchShowConfidence.setAlpha(alpha);
        sliderMinConfidence.setEnabled(enabled);
        sliderMinConfidence.setAlpha(alpha);
        if (textMinConfidenceValue != null) textMinConfidenceValue.setAlpha(alpha);
    }
    
    private void setupCaptureIntervalSlider() {
        // Load saved interval or use default
        float savedInterval = surveyPrefs.getFloat(KEY_CAPTURE_INTERVAL, DEFAULT_CAPTURE_INTERVAL);
        savedInterval = snapToSliderStep(savedInterval, 5f, 100f, 5f);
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
    
    private void setupVehicleTypeSpinner() {
        spinnerVehicleType = findViewById(R.id.spinnerVehicleType);
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(this,
                R.array.vehicle_types, android.R.layout.simple_spinner_item);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerVehicleType.setAdapter(adapter);
        
        // Load saved vehicle type
        int savedVehicleIndex = surveyPrefs.getInt(KEY_VEHICLE_TYPE, 0);
        spinnerVehicleType.setSelection(savedVehicleIndex);
        
        spinnerVehicleType.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                surveyPrefs.edit().putInt(KEY_VEHICLE_TYPE, position).apply();
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void setupSpeedRangeSlider() {
        sliderSpeedRange = findViewById(R.id.sliderSpeedRange);
        textSpeedRange = findViewById(R.id.textSpeedRange);
        
        float savedMin = surveyPrefs.getFloat(KEY_SPEED_MIN, 20f);
        float savedMax = surveyPrefs.getFloat(KEY_SPEED_MAX, 100f);
        
        // Snap to valid slider steps
        savedMin = snapToSliderStep(savedMin, 0f, 120f, 5f);
        savedMax = snapToSliderStep(savedMax, 0f, 120f, 5f);
        if (savedMin >= savedMax) savedMin = savedMax - 5;
        
        sliderSpeedRange.setValues(savedMin, savedMax);
        updateSpeedText(savedMin, savedMax);

        sliderSpeedRange.addOnChangeListener((slider, value, fromUser) -> {
            List<Float> values = slider.getValues();
            updateSpeedText(values.get(0), values.get(1));
            if (fromUser) {
                surveyPrefs.edit()
                    .putFloat(KEY_SPEED_MIN, values.get(0))
                    .putFloat(KEY_SPEED_MAX, values.get(1))
                    .apply();
            }
        });
    }

    private void setupSensitivitySliders() {
        sliderAlpha = findViewById(R.id.sliderAlpha);
        sliderBeta = findViewById(R.id.sliderBeta);
        textAlphaValue = findViewById(R.id.textAlphaValue);
        textBetaValue = findViewById(R.id.textBetaValue);

        float savedAlpha = surveyPrefs.getFloat(KEY_IRI_ALPHA, 0.8f);
        float savedBeta = surveyPrefs.getFloat(KEY_IRI_BETA, 0.5f);

        // Snap to valid slider steps
        savedAlpha = snapToSliderStep(savedAlpha, 0f, 1f, 0.05f);
        savedBeta = snapToSliderStep(savedBeta, 0f, 1f, 0.05f);

        sliderAlpha.setValue(savedAlpha);
        textAlphaValue.setText(String.format(Locale.US, "%.2f", savedAlpha));
        
        sliderBeta.setValue(savedBeta);
        textBetaValue.setText(String.format(Locale.US, "%.2f", savedBeta));

        sliderAlpha.addOnChangeListener((slider, value, fromUser) -> {
            textAlphaValue.setText(String.format(Locale.US, "%.2f", value));
            if (fromUser) surveyPrefs.edit().putFloat(KEY_IRI_ALPHA, value).apply();
        });

        sliderBeta.addOnChangeListener((slider, value, fromUser) -> {
            textBetaValue.setText(String.format(Locale.US, "%.2f", value));
            if (fromUser) surveyPrefs.edit().putFloat(KEY_IRI_BETA, value).apply();
        });
    }
    
    private void updateIntervalText(float value) {
        textIntervalValue.setText(String.format(Locale.US, "%.0f m", value));
    }
    
    private void updateSpeedText(float min, float max) {
        textSpeedRange.setText(String.format(Locale.US, "%.0f - %.0f km/h", min, max));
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

    /**
     * Snaps a value to the nearest valid slider step.
     * Prevents IllegalStateException when setting slider values loaded from storage.
     */
    private float snapToSliderStep(float value, float valueFrom, float valueTo, float stepSize) {
        float snapped = valueFrom + Math.round((value - valueFrom) / stepSize) * stepSize;
        return Math.max(valueFrom, Math.min(valueTo, snapped));
    }
}
