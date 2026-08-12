package com.example.vianovaandroid.ui.settings;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.vianovaandroid.R;
import com.example.vianovaandroid.settings.CaptureModeInterlock;
import com.example.vianovaandroid.settings.SettingsKeys;
import com.example.vianovaandroid.survey.SurveyManager;
import com.google.android.material.radiobutton.MaterialRadioButton;
import com.google.android.material.slider.Slider;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.util.Locale;

/**
 * Capture settings — image capture, PCI mode, capture interval, and video.
 *
 * Moved verbatim from SettingsActivity's setupGeneralSettings, setupCaptureIntervalSlider,
 * setupImageCaptureSettings, setupPciSettings and setupVideoSettings. Keys come from
 * SettingsKeys, never retyped: a changed key silently resets the setting for existing users.
 *
 * "Keep screen on" arrives here from the old General Settings card — it governs device
 * behaviour during capture, and General had no other members once the split was done.
 */
public class CaptureSettingsFragment extends BaseSettingsFragment {

    private Slider sliderCaptureInterval;
    private TextView textIntervalValue;
    private TextView labelCaptureInterval;
    private TextView captureIntervalHelp;
    private SwitchMaterial switchEnableImageCapture;
    private SwitchMaterial switchKeepScreenOn;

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

    // Video Recording UI Elements
    private SwitchMaterial switchEnableVideo;
    private SwitchMaterial switchEnableVideoAudio;
    private RadioGroup radioVideoQuality;
    private MaterialRadioButton radioVideoFhd, radioVideoHd, radioVideoSd;

    public static CaptureSettingsFragment newInstance() {
        return new CaptureSettingsFragment();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings_capture, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        sliderCaptureInterval = view.findViewById(R.id.sliderCaptureInterval);
        textIntervalValue = view.findViewById(R.id.textIntervalValue);
        labelCaptureInterval = view.findViewById(R.id.labelCaptureInterval);
        captureIntervalHelp = view.findViewById(R.id.captureIntervalHelp);
        switchEnableImageCapture = view.findViewById(R.id.switchEnableImageCapture);
        switchKeepScreenOn = view.findViewById(R.id.switchKeepScreenOn);

        setupCaptureIntervalSlider();
        setupImageCaptureSettings();
        setupGeneralSettings();
        setupPciSettings(view);
        setupVideoSettings(view);
    }

    private void setupGeneralSettings() {
        boolean keepScreenOn = surveyPrefs.getBoolean(SettingsKeys.KEY_KEEP_SCREEN_ON, true);
        switchKeepScreenOn.setChecked(keepScreenOn);

        switchKeepScreenOn.setOnCheckedChangeListener((buttonView, isChecked) -> {
            surveyPrefs.edit().putBoolean(SettingsKeys.KEY_KEEP_SCREEN_ON, isChecked).apply();
        });
    }

    private void setupCaptureIntervalSlider() {
        // Load saved interval or use default
        float savedInterval = surveyPrefs.getFloat(
                SettingsKeys.KEY_CAPTURE_INTERVAL, SettingsKeys.DEFAULT_CAPTURE_INTERVAL);
        savedInterval = snapToSliderStep(savedInterval, 5f, 100f, 5f);
        sliderCaptureInterval.setValue(savedInterval);
        updateIntervalText(savedInterval);

        // Listen for changes
        sliderCaptureInterval.addOnChangeListener((slider, value, fromUser) -> {
            updateIntervalText(value);
            // Save immediately when user changes
            if (fromUser) {
                surveyPrefs.edit()
                    .putFloat(SettingsKeys.KEY_CAPTURE_INTERVAL, value)
                    .apply();
            }
        });

        // Show confirmation when user releases the slider
        sliderCaptureInterval.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(@NonNull Slider slider) {
                // Not needed
            }

            @Override
            public void onStopTrackingTouch(@NonNull Slider slider) {
                float value = slider.getValue();
                if (!isAdded()) return;
                Toast.makeText(requireContext(),
                    String.format(Locale.US, "Capture interval set to %.0f meters", value),
                    Toast.LENGTH_SHORT).show();
            }
        });
    }

    /**
     * Wire the image-capture master toggle. When it is off, no photos are taken during a
     * survey - the interval slider is greyed out to reflect that it has no effect.
     * GPS / sensor / IRI recording is unaffected.
     */
    private void setupImageCaptureSettings() {
        boolean imageCaptureEnabled = surveyPrefs.getBoolean(
                SettingsKeys.KEY_ENABLE_IMAGE_CAPTURE, true);
        switchEnableImageCapture.setChecked(imageCaptureEnabled);
        applyImageCaptureSubControlsEnabled(imageCaptureEnabled);

        switchEnableImageCapture.setOnCheckedChangeListener((b, isChecked) -> {
            surveyPrefs.edit()
                    .putBoolean(SettingsKeys.KEY_ENABLE_IMAGE_CAPTURE, isChecked).apply();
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
     * Wire the PCI capture-mode card. PCI mode records high-resolution stills at a tight
     * distance interval for backend pavement-condition scoring; video and sign detection are
     * forced off while it is active so the JPEG reaches the model unmodified and at full
     * sensor resolution. IRI (accelerometer) recording is camera-independent and unaffected.
     */
    private void setupPciSettings(@NonNull View view) {
        switchPciMode           = view.findViewById(R.id.switchPciMode);
        switchPciMaxResolution  = view.findViewById(R.id.switchPciMaxResolution);
        sliderPciInterval       = view.findViewById(R.id.sliderPciInterval);
        sliderPciMountHeight    = view.findViewById(R.id.sliderPciMountHeight);
        textPciIntervalValue    = view.findViewById(R.id.textPciIntervalValue);
        textPciMountHeightValue = view.findViewById(R.id.textPciMountHeightValue);
        labelPciInterval        = view.findViewById(R.id.labelPciInterval);
        labelPciMountHeight     = view.findViewById(R.id.labelPciMountHeight);
        pciIntervalHelp         = view.findViewById(R.id.pciIntervalHelp);
        pciMountHeightHelp      = view.findViewById(R.id.pciMountHeightHelp);
        pciMaxResolutionHelp    = view.findViewById(R.id.pciMaxResolutionHelp);

        boolean pciEnabled = surveyPrefs.getBoolean(SettingsKeys.KEY_PCI_MODE, false);
        boolean maxResolution = surveyPrefs.getBoolean(SettingsKeys.KEY_PCI_MAX_RESOLUTION, false);
        // Snap before setValue - Material Slider throws if the stored value is off-step.
        float savedInterval = snapToSliderStep(
                surveyPrefs.getFloat(SettingsKeys.KEY_PCI_CAPTURE_INTERVAL,
                        SettingsKeys.DEFAULT_PCI_CAPTURE_INTERVAL),
                1.0f, 10.0f, 0.5f);
        float savedMountHeight = snapToSliderStep(
                surveyPrefs.getFloat(SettingsKeys.KEY_PCI_MOUNT_HEIGHT_M,
                        SettingsKeys.DEFAULT_PCI_MOUNT_HEIGHT_M),
                0.8f, 2.5f, 0.05f);

        switchPciMode.setChecked(pciEnabled);
        switchPciMaxResolution.setChecked(maxResolution);
        sliderPciInterval.setValue(savedInterval);
        sliderPciMountHeight.setValue(savedMountHeight);
        updatePciIntervalLabel(savedInterval);
        updatePciMountHeightLabel(savedMountHeight);
        applyPciSubControlsEnabled(pciEnabled);

        // Locked mid-survey: the running survey captured its mode at start, so flipping
        // this now would change nothing while looking like it had.
        if (SurveyManager.getInstance(requireContext()).isRecording()) {
            switchPciMode.setEnabled(false);
            switchPciMode.setAlpha(0.4f);
        }

        switchPciMode.setOnCheckedChangeListener((b, isChecked) -> {
            // Writes both keys in one commit - see CaptureModeInterlock.
            CaptureModeInterlock.setPciMode(surveyPrefs, isChecked);
            applyPciSubControlsEnabled(isChecked);
            if (isChecked && isAdded()) {
                Toast.makeText(requireContext(),
                        "PCI mode on - video and sign detection turned off",
                        Toast.LENGTH_LONG).show();
            }
        });

        switchPciMaxResolution.setOnCheckedChangeListener((b, isChecked) ->
                surveyPrefs.edit()
                        .putBoolean(SettingsKeys.KEY_PCI_MAX_RESOLUTION, isChecked).apply());

        sliderPciInterval.addOnChangeListener((slider, value, fromUser) -> {
            updatePciIntervalLabel(value);
            if (fromUser) {
                surveyPrefs.edit()
                        .putFloat(SettingsKeys.KEY_PCI_CAPTURE_INTERVAL, value).apply();
            }
        });

        sliderPciMountHeight.addOnChangeListener((slider, value, fromUser) -> {
            updatePciMountHeightLabel(value);
            if (fromUser) {
                surveyPrefs.edit()
                        .putFloat(SettingsKeys.KEY_PCI_MOUNT_HEIGHT_M, value).apply();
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

    /**
     * Wire the three video-recording controls (master enable, audio toggle, quality radio)
     * to the survey_settings SharedPreferences. When the master toggle is off, the audio
     * + quality controls are greyed out and become non-interactive.
     */
    private void setupVideoSettings(@NonNull View view) {
        switchEnableVideo      = view.findViewById(R.id.switchEnableVideo);
        switchEnableVideoAudio = view.findViewById(R.id.switchEnableVideoAudio);
        radioVideoQuality      = view.findViewById(R.id.radioVideoQuality);
        radioVideoFhd          = view.findViewById(R.id.radioVideoFhd);
        radioVideoHd           = view.findViewById(R.id.radioVideoHd);
        radioVideoSd           = view.findViewById(R.id.radioVideoSd);

        boolean videoEnabled = surveyPrefs.getBoolean(SettingsKeys.KEY_ENABLE_VIDEO, true);
        boolean audioEnabled = surveyPrefs.getBoolean(SettingsKeys.KEY_ENABLE_VIDEO_AUDIO, true);
        String  quality      = surveyPrefs.getString(
                SettingsKeys.KEY_VIDEO_QUALITY, SettingsKeys.DEFAULT_VIDEO_QUALITY);

        switchEnableVideo.setChecked(videoEnabled);
        switchEnableVideoAudio.setChecked(audioEnabled);
        switch (quality) {
            case "SD":  radioVideoSd.setChecked(true);  break;
            case "HD":  radioVideoHd.setChecked(true);  break;
            case "FHD": default: radioVideoFhd.setChecked(true); break;
        }
        applyVideoSubControlsEnabled(videoEnabled);

        switchEnableVideo.setOnCheckedChangeListener((b, isChecked) -> {
            surveyPrefs.edit().putBoolean(SettingsKeys.KEY_ENABLE_VIDEO, isChecked).apply();
            applyVideoSubControlsEnabled(isChecked);
        });

        switchEnableVideoAudio.setOnCheckedChangeListener((b, isChecked) -> {
            surveyPrefs.edit()
                    .putBoolean(SettingsKeys.KEY_ENABLE_VIDEO_AUDIO, isChecked).apply();
        });

        radioVideoQuality.setOnCheckedChangeListener((group, checkedId) -> {
            String q;
            if (checkedId == R.id.radioVideoSd) q = "SD";
            else if (checkedId == R.id.radioVideoHd) q = "HD";
            else q = "FHD";
            surveyPrefs.edit().putString(SettingsKeys.KEY_VIDEO_QUALITY, q).apply();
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

    private void updateIntervalText(float value) {
        textIntervalValue.setText(String.format(Locale.US, "%.0f m", value));
    }
}
