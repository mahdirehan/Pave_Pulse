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
    public static final String KEY_CAPTURE_INTERVAL = "capture_interval_meters";
    private static final float DEFAULT_CAPTURE_INTERVAL = 5.0f;
    public static final String KEY_IRI_INTERVAL_METERS = "iri_interval_meters";
    private static final float DEFAULT_IRI_INTERVAL_METERS = 10f;
    
    // New Preference Keys
    private static final String KEY_VEHICLE_TYPE = "vehicle_type";
    private static final String KEY_SPEED_MIN = "speed_min_kmh";
    private static final String KEY_SPEED_MAX = "speed_max_kmh";
    private static final String KEY_IRI_ALPHA = "iri_alpha";
    private static final String KEY_IRI_BETA = "iri_beta";
    private static final String KEY_KEEP_SCREEN_ON = "keep_screen_on";

    // IRI Calibration Preference Keys (LCMS alignment)
    private static final String KEY_NOISE_THRESHOLD = "noise_threshold";
    private static final String KEY_IRI_CALIBRATION_FACTOR = "iri_calibration_factor";
    private static final String KEY_IRI_BASELINE_OFFSET = "iri_baseline_offset";
    private static final String KEY_GRAVITY_FILTER_ALPHA = "gravity_filter_alpha";
    
    // IRI Calibration Default Values
    private static final float DEFAULT_NOISE_THRESHOLD = 0.10f;
    private static final float DEFAULT_CALIBRATION_FACTOR = 0.80f;
    private static final float DEFAULT_BASELINE_OFFSET = 0.0f;
    private static final float DEFAULT_GRAVITY_FILTER_ALPHA = 0.90f;
    private static final float DEFAULT_IRI_ALPHA = 0.80f;
    private static final float DEFAULT_IRI_BETA = 0.30f;

    // Image Capture Preference Keys
    public static final String KEY_ENABLE_IMAGE_CAPTURE = "enable_image_capture";

    // PCI Capture Mode Preference Keys
    public static final String KEY_PCI_MODE              = "pci_mode_enabled";
    public static final String KEY_PCI_CAPTURE_INTERVAL  = "pci_capture_interval_meters";
    public static final float  DEFAULT_PCI_CAPTURE_INTERVAL = 3.0f;
    public static final String KEY_PCI_MOUNT_HEIGHT_M    = "pci_mount_height_m";
    public static final float  DEFAULT_PCI_MOUNT_HEIGHT_M   = 1.4f;
    public static final String KEY_PCI_MAX_RESOLUTION    = "pci_max_resolution";

    // Auto-Pause Preference Keys
    public static final String KEY_AUTO_PAUSE_ENABLED = "auto_pause_enabled";
    public static final String KEY_AUTO_PAUSE_DWELL_SECONDS = "auto_pause_dwell_seconds";
    public static final int DEFAULT_AUTO_PAUSE_DWELL_SECONDS = 3;
    public static final String KEY_AUTO_PAUSE_RESUME_SPEED_KMH = "auto_pause_resume_speed_kmh";
    public static final float DEFAULT_AUTO_PAUSE_RESUME_SPEED_KMH = 5.0f;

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

    // PCI Capture Mode UI Elements
    private SwitchMaterial switchPciMode;
    private SwitchMaterial switchPciMaxResolution;
    private Slider sliderPciInterval;
    private Slider sliderPciMountHeight;
    private TextView textPciIntervalValue;
    private TextView textPciMountHeightValue;
    private TextView labelPciInterval;
    private TextView labelPciMountHeight;
    private TextView pciIntervalHelp;
    private TextView pciMountHeightHelp;
    private TextView pciMaxResolutionHelp;

    // Auto-Pause UI Elements
    private SwitchMaterial switchAutoPauseEnabled;
    private View headerAutoPauseAdvanced;
    private View layoutAutoPauseAdvanced;
    private TextView textAutoPauseAdvancedChevron;
    private Slider sliderAutoPauseDwell;
    private Slider sliderAutoPauseResumeSpeed;
    private TextView textAutoPauseDwellValue;
    private TextView textAutoPauseResumeSpeedValue;
    private TextView labelAutoPauseDwell;
    private TextView labelAutoPauseResumeSpeed;
    private boolean autoPauseAdvancedExpanded = false;

    // New UI Elements
    private SwitchMaterial switchKeepScreenOn;
    private Spinner spinnerVehicleType;
    private RangeSlider sliderSpeedRange;
    private TextView textSpeedRange;
    private Slider sliderAlpha, sliderBeta;
    private TextView textAlphaValue, textBetaValue;
    private Slider sliderIriInterval;
    private TextView textIriIntervalValue;

    // IRI Calibration UI Elements
    private Slider sliderNoiseThreshold;
    private Slider sliderCalibrationFactor;
    private Slider sliderBaselineOffset;
    private TextView textNoiseThresholdValue;
    private TextView textCalibrationFactorValue;
    private TextView textBaselineOffsetValue;
    private Button resetIriDefaultsButton;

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

        // --- PCI Capture Mode Settings ---
        setupPciSettings();

        // --- Auto-Pause Settings ---
        setupAutoPauseSettings();

        // --- Video Recording Settings ---
        setupVideoSettings();

        // --- Road Sign Detection Settings ---
        setupDetectionSettings();

        // --- Vehicle Type Setup ---
        setupVehicleTypeSpinner();

        // --- Speed Range Setup ---
        setupSpeedRangeSlider();

        // --- IRI Distance Interval Setup ---
        setupIriIntervalSlider();

        // --- Sensitivity Setup ---
        setupSensitivitySliders();

        // --- IRI Calibration Setup (LCMS Alignment) ---
        setupIriCalibrationSliders();
    }
    
    private void setupGeneralSettings() {
        boolean keepScreenOn = surveyPrefs.getBoolean(KEY_KEEP_SCREEN_ON, true);
        switchKeepScreenOn.setChecked(keepScreenOn);
        
        switchKeepScreenOn.setOnCheckedChangeListener((buttonView, isChecked) -> {
            surveyPrefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, isChecked).apply();
        });
    }

    /**
     * Wire the PCI capture-mode card. PCI mode records high-resolution stills at a tight
     * distance interval for backend pavement-condition scoring; video and sign detection are
     * forced off while it is active so the JPEG reaches the model unmodified and at full
     * sensor resolution. IRI (accelerometer) recording is camera-independent and unaffected.
     */
    private void setupPciSettings() {
        switchPciMode           = findViewById(R.id.switchPciMode);
        switchPciMaxResolution  = findViewById(R.id.switchPciMaxResolution);
        sliderPciInterval       = findViewById(R.id.sliderPciInterval);
        sliderPciMountHeight    = findViewById(R.id.sliderPciMountHeight);
        textPciIntervalValue    = findViewById(R.id.textPciIntervalValue);
        textPciMountHeightValue = findViewById(R.id.textPciMountHeightValue);
        labelPciInterval        = findViewById(R.id.labelPciInterval);
        labelPciMountHeight     = findViewById(R.id.labelPciMountHeight);
        pciIntervalHelp         = findViewById(R.id.pciIntervalHelp);
        pciMountHeightHelp      = findViewById(R.id.pciMountHeightHelp);
        pciMaxResolutionHelp    = findViewById(R.id.pciMaxResolutionHelp);

        boolean pciEnabled = surveyPrefs.getBoolean(KEY_PCI_MODE, false);
        boolean maxResolution = surveyPrefs.getBoolean(KEY_PCI_MAX_RESOLUTION, false);
        // Snap before setValue - Material Slider throws if the stored value is off-step.
        float savedInterval = snapToSliderStep(
                surveyPrefs.getFloat(KEY_PCI_CAPTURE_INTERVAL, DEFAULT_PCI_CAPTURE_INTERVAL),
                1.0f, 10.0f, 0.5f);
        float savedMountHeight = snapToSliderStep(
                surveyPrefs.getFloat(KEY_PCI_MOUNT_HEIGHT_M, DEFAULT_PCI_MOUNT_HEIGHT_M),
                0.8f, 2.5f, 0.05f);

        switchPciMode.setChecked(pciEnabled);
        switchPciMaxResolution.setChecked(maxResolution);
        sliderPciInterval.setValue(savedInterval);
        sliderPciMountHeight.setValue(savedMountHeight);
        updatePciIntervalLabel(savedInterval);
        updatePciMountHeightLabel(savedMountHeight);
        applyPciSubControlsEnabled(pciEnabled);

        switchPciMode.setOnCheckedChangeListener((b, isChecked) -> {
            surveyPrefs.edit().putBoolean(KEY_PCI_MODE, isChecked).apply();
            applyPciSubControlsEnabled(isChecked);
            if (isChecked) {
                Toast.makeText(this,
                        "PCI mode on - video and sign detection are disabled during surveys",
                        Toast.LENGTH_LONG).show();
            }
        });

        switchPciMaxResolution.setOnCheckedChangeListener((b, isChecked) ->
                surveyPrefs.edit().putBoolean(KEY_PCI_MAX_RESOLUTION, isChecked).apply());

        sliderPciInterval.addOnChangeListener((slider, value, fromUser) -> {
            updatePciIntervalLabel(value);
            if (fromUser) {
                surveyPrefs.edit().putFloat(KEY_PCI_CAPTURE_INTERVAL, value).apply();
            }
        });

        sliderPciMountHeight.addOnChangeListener((slider, value, fromUser) -> {
            updatePciMountHeightLabel(value);
            if (fromUser) {
                surveyPrefs.edit().putFloat(KEY_PCI_MOUNT_HEIGHT_M, value).apply();
            }
        });
    }

    private void updatePciIntervalLabel(float meters) {
        textPciIntervalValue.setText(String.format(Locale.US, "%.1f m", meters));
    }

    private void updatePciMountHeightLabel(float meters) {
        textPciMountHeightValue.setText(String.format(Locale.US, "%.2f m", meters));
    }

    /** Grey out the PCI sub-controls when the master toggle is off. */
    private void applyPciSubControlsEnabled(boolean enabled) {
        float alpha = enabled ? 1.0f : 0.4f;
        sliderPciInterval.setEnabled(enabled);
        sliderPciInterval.setAlpha(alpha);
        sliderPciMountHeight.setEnabled(enabled);
        sliderPciMountHeight.setAlpha(alpha);
        switchPciMaxResolution.setEnabled(enabled);
        switchPciMaxResolution.setAlpha(alpha);
        textPciIntervalValue.setAlpha(alpha);
        textPciMountHeightValue.setAlpha(alpha);
        if (labelPciInterval != null) labelPciInterval.setAlpha(alpha);
        if (labelPciMountHeight != null) labelPciMountHeight.setAlpha(alpha);
        if (pciIntervalHelp != null) pciIntervalHelp.setAlpha(alpha);
        if (pciMountHeightHelp != null) pciMountHeightHelp.setAlpha(alpha);
        if (pciMaxResolutionHelp != null) pciMaxResolutionHelp.setAlpha(alpha);
    }

    private void setupAutoPauseSettings() {
        switchAutoPauseEnabled = findViewById(R.id.switchAutoPauseEnabled);
        headerAutoPauseAdvanced = findViewById(R.id.headerAutoPauseAdvanced);
        layoutAutoPauseAdvanced = findViewById(R.id.layoutAutoPauseAdvanced);
        textAutoPauseAdvancedChevron = findViewById(R.id.textAutoPauseAdvancedChevron);
        sliderAutoPauseDwell = findViewById(R.id.sliderAutoPauseDwell);
        sliderAutoPauseResumeSpeed = findViewById(R.id.sliderAutoPauseResumeSpeed);
        textAutoPauseDwellValue = findViewById(R.id.textAutoPauseDwellValue);
        textAutoPauseResumeSpeedValue = findViewById(R.id.textAutoPauseResumeSpeedValue);
        labelAutoPauseDwell = findViewById(R.id.labelAutoPauseDwell);
        labelAutoPauseResumeSpeed = findViewById(R.id.labelAutoPauseResumeSpeed);

        boolean autoPauseEnabled = surveyPrefs.getBoolean(KEY_AUTO_PAUSE_ENABLED, true);
        int savedDwell = surveyPrefs.getInt(KEY_AUTO_PAUSE_DWELL_SECONDS, DEFAULT_AUTO_PAUSE_DWELL_SECONDS);
        float savedResumeSpeed = surveyPrefs.getFloat(
                KEY_AUTO_PAUSE_RESUME_SPEED_KMH, DEFAULT_AUTO_PAUSE_RESUME_SPEED_KMH);

        switchAutoPauseEnabled.setChecked(autoPauseEnabled);
        sliderAutoPauseDwell.setValue(savedDwell);
        sliderAutoPauseResumeSpeed.setValue(savedResumeSpeed);
        updateAutoPauseDwellLabel(savedDwell);
        updateAutoPauseResumeSpeedLabel(savedResumeSpeed);
        applyAutoPauseSubControlsEnabled(autoPauseEnabled);

        switchAutoPauseEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            surveyPrefs.edit().putBoolean(KEY_AUTO_PAUSE_ENABLED, isChecked).apply();
            applyAutoPauseSubControlsEnabled(isChecked);
            if (!isChecked) {
                setAutoPauseAdvancedExpanded(false);
            }
        });

        headerAutoPauseAdvanced.setOnClickListener(v -> {
            if (!switchAutoPauseEnabled.isChecked()) {
                return;
            }
            setAutoPauseAdvancedExpanded(!autoPauseAdvancedExpanded);
        });

        sliderAutoPauseDwell.addOnChangeListener((slider, value, fromUser) -> {
            int dwell = Math.round(value);
            updateAutoPauseDwellLabel(dwell);
            if (fromUser) {
                surveyPrefs.edit().putInt(KEY_AUTO_PAUSE_DWELL_SECONDS, dwell).apply();
            }
        });

        sliderAutoPauseResumeSpeed.addOnChangeListener((slider, value, fromUser) -> {
            int speed = Math.round(value);
            updateAutoPauseResumeSpeedLabel(speed);
            if (fromUser) {
                surveyPrefs.edit().putFloat(KEY_AUTO_PAUSE_RESUME_SPEED_KMH, speed).apply();
            }
        });
    }

    private void setAutoPauseAdvancedExpanded(boolean expanded) {
        autoPauseAdvancedExpanded = expanded;
        layoutAutoPauseAdvanced.setVisibility(expanded ? View.VISIBLE : View.GONE);
        textAutoPauseAdvancedChevron.setText(expanded ? "\u25B2" : "\u25BC");
    }

    private void updateAutoPauseDwellLabel(int seconds) {
        textAutoPauseDwellValue.setText(String.format(Locale.US, "%d sec", seconds));
    }

    private void updateAutoPauseResumeSpeedLabel(float speedKmh) {
        textAutoPauseResumeSpeedValue.setText(
                String.format(Locale.US, "%.0f km/h", speedKmh));
    }

    /** Grey out advanced auto-pause controls when the master toggle is off. */
    private void applyAutoPauseSubControlsEnabled(boolean enabled) {
        float alpha = enabled ? 1.0f : 0.4f;
        headerAutoPauseAdvanced.setEnabled(enabled);
        headerAutoPauseAdvanced.setAlpha(alpha);
        layoutAutoPauseAdvanced.setAlpha(alpha);
        sliderAutoPauseDwell.setEnabled(enabled);
        sliderAutoPauseResumeSpeed.setEnabled(enabled);
        if (labelAutoPauseDwell != null) {
            labelAutoPauseDwell.setAlpha(alpha);
        }
        if (labelAutoPauseResumeSpeed != null) {
            labelAutoPauseResumeSpeed.setAlpha(alpha);
        }
        if (textAutoPauseDwellValue != null) {
            textAutoPauseDwellValue.setAlpha(alpha);
        }
        if (textAutoPauseResumeSpeedValue != null) {
            textAutoPauseResumeSpeedValue.setAlpha(alpha);
        }
        if (!enabled) {
            setAutoPauseAdvancedExpanded(false);
        }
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

    private void setupIriIntervalSlider() {
        sliderIriInterval = findViewById(R.id.sliderIriInterval);
        textIriIntervalValue = findViewById(R.id.textIriIntervalValue);
        if (sliderIriInterval == null || textIriIntervalValue == null) {
            return;
        }

        float savedInterval = surveyPrefs.getFloat(KEY_IRI_INTERVAL_METERS, DEFAULT_IRI_INTERVAL_METERS);
        savedInterval = snapToSliderStep(savedInterval, 5f, 20f, 5f);
        sliderIriInterval.setValue(savedInterval);
        updateIriIntervalText(savedInterval);

        sliderIriInterval.addOnChangeListener((slider, value, fromUser) -> {
            updateIriIntervalText(value);
            if (fromUser) {
                surveyPrefs.edit()
                        .putFloat(KEY_IRI_INTERVAL_METERS, value)
                        .apply();
            }
        });

        sliderIriInterval.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(Slider slider) {
                // Not needed
            }

            @Override
            public void onStopTrackingTouch(Slider slider) {
                float value = slider.getValue();
                Toast.makeText(SettingsActivity.this,
                        String.format(Locale.US, "IRI interval set to %.0f meters", value),
                        Toast.LENGTH_SHORT).show();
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

    /**
     * Wire the IRI calibration sliders for LCMS alignment.
     * Controls: Noise Threshold, Calibration Factor, Baseline Offset, Reset button.
     */
    private void setupIriCalibrationSliders() {
        sliderNoiseThreshold = findViewById(R.id.sliderNoiseThreshold);
        sliderCalibrationFactor = findViewById(R.id.sliderCalibrationFactor);
        sliderBaselineOffset = findViewById(R.id.sliderBaselineOffset);
        textNoiseThresholdValue = findViewById(R.id.textNoiseThresholdValue);
        textCalibrationFactorValue = findViewById(R.id.textCalibrationFactorValue);
        textBaselineOffsetValue = findViewById(R.id.textBaselineOffsetValue);
        resetIriDefaultsButton = findViewById(R.id.resetIriDefaultsButton);

        if (sliderNoiseThreshold == null) {
            return;
        }

        // Load saved values or defaults
        float savedNoiseThreshold = surveyPrefs.getFloat(KEY_NOISE_THRESHOLD, DEFAULT_NOISE_THRESHOLD);
        float savedCalibrationFactor = surveyPrefs.getFloat(KEY_IRI_CALIBRATION_FACTOR, DEFAULT_CALIBRATION_FACTOR);
        float savedBaselineOffset = surveyPrefs.getFloat(KEY_IRI_BASELINE_OFFSET, DEFAULT_BASELINE_OFFSET);

        // Snap to valid slider steps
        savedNoiseThreshold = snapToSliderStep(savedNoiseThreshold, 0.02f, 0.30f, 0.01f);
        savedCalibrationFactor = snapToSliderStep(savedCalibrationFactor, 0.50f, 1.50f, 0.05f);
        savedBaselineOffset = snapToSliderStep(savedBaselineOffset, 0.0f, 1.0f, 0.05f);

        // Initialize sliders
        sliderNoiseThreshold.setValue(savedNoiseThreshold);
        textNoiseThresholdValue.setText(String.format(Locale.US, "%.2f", savedNoiseThreshold));

        sliderCalibrationFactor.setValue(savedCalibrationFactor);
        textCalibrationFactorValue.setText(String.format(Locale.US, "%.2f", savedCalibrationFactor));

        sliderBaselineOffset.setValue(savedBaselineOffset);
        textBaselineOffsetValue.setText(String.format(Locale.US, "%.2f", savedBaselineOffset));

        // Noise Threshold listener
        sliderNoiseThreshold.addOnChangeListener((slider, value, fromUser) -> {
            textNoiseThresholdValue.setText(String.format(Locale.US, "%.2f", value));
            if (fromUser) {
                surveyPrefs.edit().putFloat(KEY_NOISE_THRESHOLD, value).apply();
            }
        });

        // Calibration Factor listener
        sliderCalibrationFactor.addOnChangeListener((slider, value, fromUser) -> {
            textCalibrationFactorValue.setText(String.format(Locale.US, "%.2f", value));
            if (fromUser) {
                surveyPrefs.edit().putFloat(KEY_IRI_CALIBRATION_FACTOR, value).apply();
            }
        });

        // Baseline Offset listener
        sliderBaselineOffset.addOnChangeListener((slider, value, fromUser) -> {
            textBaselineOffsetValue.setText(String.format(Locale.US, "%.2f", value));
            if (fromUser) {
                surveyPrefs.edit().putFloat(KEY_IRI_BASELINE_OFFSET, value).apply();
            }
        });

        // Reset button
        resetIriDefaultsButton.setOnClickListener(v -> resetIriToDefaults());
    }

    /**
     * Reset all IRI calibration parameters to calibrated defaults (LCMS-aligned values).
     * Sets: α=0.80, β=0.30, noise=0.10, factor=0.80, offset=0.0
     */
    private void resetIriToDefaults() {
        SharedPreferences.Editor editor = surveyPrefs.edit();
        
        // Reset all IRI calibration values to defaults
        editor.putFloat(KEY_IRI_ALPHA, DEFAULT_IRI_ALPHA);
        editor.putFloat(KEY_IRI_BETA, DEFAULT_IRI_BETA);
        editor.putFloat(KEY_NOISE_THRESHOLD, DEFAULT_NOISE_THRESHOLD);
        editor.putFloat(KEY_IRI_CALIBRATION_FACTOR, DEFAULT_CALIBRATION_FACTOR);
        editor.putFloat(KEY_IRI_BASELINE_OFFSET, DEFAULT_BASELINE_OFFSET);
        editor.putFloat(KEY_GRAVITY_FILTER_ALPHA, DEFAULT_GRAVITY_FILTER_ALPHA);
        editor.apply();

        // Update Alpha/Beta sliders (in sensitivity section)
        if (sliderAlpha != null) {
            sliderAlpha.setValue(DEFAULT_IRI_ALPHA);
            textAlphaValue.setText(String.format(Locale.US, "%.2f", DEFAULT_IRI_ALPHA));
        }
        if (sliderBeta != null) {
            sliderBeta.setValue(DEFAULT_IRI_BETA);
            textBetaValue.setText(String.format(Locale.US, "%.2f", DEFAULT_IRI_BETA));
        }

        // Update calibration sliders
        if (sliderNoiseThreshold != null) {
            sliderNoiseThreshold.setValue(DEFAULT_NOISE_THRESHOLD);
            textNoiseThresholdValue.setText(String.format(Locale.US, "%.2f", DEFAULT_NOISE_THRESHOLD));
        }
        if (sliderCalibrationFactor != null) {
            sliderCalibrationFactor.setValue(DEFAULT_CALIBRATION_FACTOR);
            textCalibrationFactorValue.setText(String.format(Locale.US, "%.2f", DEFAULT_CALIBRATION_FACTOR));
        }
        if (sliderBaselineOffset != null) {
            sliderBaselineOffset.setValue(DEFAULT_BASELINE_OFFSET);
            textBaselineOffsetValue.setText(String.format(Locale.US, "%.2f", DEFAULT_BASELINE_OFFSET));
        }

        Toast.makeText(this, R.string.iri_defaults_reset_toast, Toast.LENGTH_SHORT).show();
    }
    
    private void updateIntervalText(float value) {
        textIntervalValue.setText(String.format(Locale.US, "%.0f m", value));
    }

    private void updateIriIntervalText(float value) {
        if (textIriIntervalValue != null) {
            textIriIntervalValue.setText(String.format(Locale.US, "%.0f m", value));
        }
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
