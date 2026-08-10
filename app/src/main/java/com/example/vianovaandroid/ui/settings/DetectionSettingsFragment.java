package com.example.vianovaandroid.ui.settings;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.vianovaandroid.R;
import com.example.vianovaandroid.settings.SettingsKeys;
import com.google.android.material.slider.Slider;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.util.Locale;

/**
 * Road sign detection settings.
 *
 * Moved verbatim from SettingsActivity.setupDetectionSettings.
 */
public class DetectionSettingsFragment extends BaseSettingsFragment {

    private SwitchMaterial switchEnableDetection;
    private SwitchMaterial switchShowConfidence;
    private Slider sliderMinConfidence;
    private TextView textMinConfidenceValue;

    public static DetectionSettingsFragment newInstance() {
        return new DetectionSettingsFragment();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings_detection, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        setupDetectionSettings(view);
    }

    /**
     * Wire the road sign detection master toggle, the show-confidence toggle,
     * and the minimum confidence slider. Sub-controls are greyed out when the
     * master switch is off.
     */
    private void setupDetectionSettings(@NonNull View view) {
        switchEnableDetection   = view.findViewById(R.id.switchEnableDetection);
        switchShowConfidence    = view.findViewById(R.id.switchShowConfidence);
        sliderMinConfidence     = view.findViewById(R.id.sliderMinConfidence);
        textMinConfidenceValue  = view.findViewById(R.id.textMinConfidenceValue);

        if (switchEnableDetection == null) {
            // Layout doesn't include the detection section yet (e.g. older XML
            // override). Skip silently rather than crashing.
            return;
        }

        boolean detectionEnabled = surveyPrefs.getBoolean(SettingsKeys.KEY_ENABLE_DETECTION, true);
        boolean showConfidence   = surveyPrefs.getBoolean(SettingsKeys.KEY_SHOW_CONFIDENCE, false);
        float   minConfidence    = surveyPrefs.getFloat(
                SettingsKeys.KEY_MIN_CONFIDENCE, SettingsKeys.DEFAULT_MIN_CONFIDENCE);

        // Snap to valid slider step to avoid IllegalStateException
        minConfidence = snapToSliderStep(minConfidence, 0.3f, 0.9f, 0.05f);

        switchEnableDetection.setChecked(detectionEnabled);
        switchShowConfidence.setChecked(showConfidence);
        sliderMinConfidence.setValue(minConfidence);
        updateMinConfidenceText(minConfidence);
        applyDetectionSubControlsEnabled(detectionEnabled);

        switchEnableDetection.setOnCheckedChangeListener((b, isChecked) -> {
            surveyPrefs.edit().putBoolean(SettingsKeys.KEY_ENABLE_DETECTION, isChecked).apply();
            applyDetectionSubControlsEnabled(isChecked);
        });

        switchShowConfidence.setOnCheckedChangeListener((b, isChecked) ->
                surveyPrefs.edit().putBoolean(SettingsKeys.KEY_SHOW_CONFIDENCE, isChecked).apply());

        sliderMinConfidence.addOnChangeListener((slider, value, fromUser) -> {
            updateMinConfidenceText(value);
            if (fromUser) {
                surveyPrefs.edit().putFloat(SettingsKeys.KEY_MIN_CONFIDENCE, value).apply();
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
}
