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
 * Auto-pause settings — thresholds for pausing a survey when the vehicle stops.
 *
 * Moved verbatim from SettingsActivity.setupAutoPauseSettings.
 */
public class AutoPauseSettingsFragment extends BaseSettingsFragment {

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

    public static AutoPauseSettingsFragment newInstance() {
        return new AutoPauseSettingsFragment();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings_autopause, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        setupAutoPauseSettings(view);
    }

    private void setupAutoPauseSettings(@NonNull View view) {
        switchAutoPauseEnabled = view.findViewById(R.id.switchAutoPauseEnabled);
        headerAutoPauseAdvanced = view.findViewById(R.id.headerAutoPauseAdvanced);
        layoutAutoPauseAdvanced = view.findViewById(R.id.layoutAutoPauseAdvanced);
        textAutoPauseAdvancedChevron = view.findViewById(R.id.textAutoPauseAdvancedChevron);
        sliderAutoPauseDwell = view.findViewById(R.id.sliderAutoPauseDwell);
        sliderAutoPauseResumeSpeed = view.findViewById(R.id.sliderAutoPauseResumeSpeed);
        textAutoPauseDwellValue = view.findViewById(R.id.textAutoPauseDwellValue);
        textAutoPauseResumeSpeedValue = view.findViewById(R.id.textAutoPauseResumeSpeedValue);
        labelAutoPauseDwell = view.findViewById(R.id.labelAutoPauseDwell);
        labelAutoPauseResumeSpeed = view.findViewById(R.id.labelAutoPauseResumeSpeed);

        boolean autoPauseEnabled = surveyPrefs.getBoolean(
                SettingsKeys.KEY_AUTO_PAUSE_ENABLED, true);
        int savedDwell = surveyPrefs.getInt(
                SettingsKeys.KEY_AUTO_PAUSE_DWELL_SECONDS,
                SettingsKeys.DEFAULT_AUTO_PAUSE_DWELL_SECONDS);
        float savedResumeSpeed = surveyPrefs.getFloat(
                SettingsKeys.KEY_AUTO_PAUSE_RESUME_SPEED_KMH,
                SettingsKeys.DEFAULT_AUTO_PAUSE_RESUME_SPEED_KMH);

        switchAutoPauseEnabled.setChecked(autoPauseEnabled);
        sliderAutoPauseDwell.setValue(savedDwell);
        sliderAutoPauseResumeSpeed.setValue(savedResumeSpeed);
        updateAutoPauseDwellLabel(savedDwell);
        updateAutoPauseResumeSpeedLabel(savedResumeSpeed);
        applyAutoPauseSubControlsEnabled(autoPauseEnabled);

        switchAutoPauseEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            surveyPrefs.edit()
                    .putBoolean(SettingsKeys.KEY_AUTO_PAUSE_ENABLED, isChecked).apply();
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
                surveyPrefs.edit()
                        .putInt(SettingsKeys.KEY_AUTO_PAUSE_DWELL_SECONDS, dwell).apply();
            }
        });

        sliderAutoPauseResumeSpeed.addOnChangeListener((slider, value, fromUser) -> {
            int speed = Math.round(value);
            updateAutoPauseResumeSpeedLabel(speed);
            if (fromUser) {
                surveyPrefs.edit()
                        .putFloat(SettingsKeys.KEY_AUTO_PAUSE_RESUME_SPEED_KMH, speed).apply();
            }
        });
    }

    private void setAutoPauseAdvancedExpanded(boolean expanded) {
        autoPauseAdvancedExpanded = expanded;
        layoutAutoPauseAdvanced.setVisibility(expanded ? View.VISIBLE : View.GONE);
        textAutoPauseAdvancedChevron.setText(expanded ? "▲" : "▼");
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
}
