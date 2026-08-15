package com.example.vianovaandroid.ui.settings;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.vianovaandroid.R;
import com.example.vianovaandroid.settings.CaptureModeInterlock;
import com.example.vianovaandroid.settings.SettingsKeys;
import com.example.vianovaandroid.survey.SurveyManager;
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

    private SwitchMaterial switchSignInventory;
    private Slider sliderSignMinFrames;
    private TextView textSignMinFramesValue;
    private Slider sliderSignMergeRadius;
    private TextView textSignMergeRadiusValue;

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
        setupSignInventorySettings(view);
    }

    /**
     * Wire the sign inventory toggle and its two tuning knobs. The whole section
     * follows the detection master switch: with no detector there is nothing to
     * build an inventory from.
     */
    private void setupSignInventorySettings(@NonNull View view) {
        switchSignInventory      = view.findViewById(R.id.switchSignInventory);
        sliderSignMinFrames      = view.findViewById(R.id.sliderSignMinFrames);
        textSignMinFramesValue   = view.findViewById(R.id.textSignMinFramesValue);
        sliderSignMergeRadius    = view.findViewById(R.id.sliderSignMergeRadius);
        textSignMergeRadiusValue = view.findViewById(R.id.textSignMergeRadiusValue);

        if (switchSignInventory == null) return;

        boolean enabled = surveyPrefs.getBoolean(
                SettingsKeys.KEY_SIGN_INVENTORY_ENABLED,
                SettingsKeys.DEFAULT_SIGN_INVENTORY_ENABLED);
        int minFrames = surveyPrefs.getInt(
                SettingsKeys.KEY_SIGN_MIN_FRAMES, SettingsKeys.DEFAULT_SIGN_MIN_FRAMES);
        float radius = surveyPrefs.getFloat(
                SettingsKeys.KEY_SIGN_MERGE_RADIUS_M, SettingsKeys.DEFAULT_SIGN_MERGE_RADIUS_M);

        minFrames = (int) snapToSliderStep(minFrames, 1f, 10f, 1f);
        radius = snapToSliderStep(radius, 5f, 100f, 5f);

        switchSignInventory.setChecked(enabled);
        sliderSignMinFrames.setValue(minFrames);
        sliderSignMergeRadius.setValue(radius);
        updateSignMinFramesText(minFrames);
        updateSignMergeRadiusText(radius);

        // This fragment sets up detection first, when these views were still null, so
        // the master-switch gate could not reach them. Apply it now.
        boolean detectionEnabled = CaptureModeInterlock.isDetectionActive(surveyPrefs);
        switchSignInventory.setEnabled(detectionEnabled);
        switchSignInventory.setAlpha(detectionEnabled ? 1.0f : 0.4f);
        applySignInventorySubControlsEnabled(detectionEnabled && enabled);

        switchSignInventory.setOnCheckedChangeListener((b, isChecked) -> {
            surveyPrefs.edit()
                    .putBoolean(SettingsKeys.KEY_SIGN_INVENTORY_ENABLED, isChecked).apply();
            applySignInventorySubControlsEnabled(isChecked);
        });

        sliderSignMinFrames.addOnChangeListener((slider, value, fromUser) -> {
            updateSignMinFramesText((int) value);
            if (fromUser) {
                surveyPrefs.edit()
                        .putInt(SettingsKeys.KEY_SIGN_MIN_FRAMES, (int) value).apply();
            }
        });

        sliderSignMergeRadius.addOnChangeListener((slider, value, fromUser) -> {
            updateSignMergeRadiusText(value);
            if (fromUser) {
                surveyPrefs.edit()
                        .putFloat(SettingsKeys.KEY_SIGN_MERGE_RADIUS_M, value).apply();
            }
        });
    }

    private void updateSignMinFramesText(int value) {
        if (textSignMinFramesValue != null) {
            textSignMinFramesValue.setText(String.valueOf(value));
        }
    }

    private void updateSignMergeRadiusText(float value) {
        if (textSignMergeRadiusValue != null) {
            textSignMergeRadiusValue.setText(String.format(Locale.US, "%.0f m", value));
        }
    }

    private void applySignInventorySubControlsEnabled(boolean enabled) {
        if (sliderSignMinFrames == null) return;
        float alpha = enabled ? 1.0f : 0.4f;
        sliderSignMinFrames.setEnabled(enabled);
        sliderSignMinFrames.setAlpha(alpha);
        sliderSignMergeRadius.setEnabled(enabled);
        sliderSignMergeRadius.setAlpha(alpha);
        if (textSignMinFramesValue != null) textSignMinFramesValue.setAlpha(alpha);
        if (textSignMergeRadiusValue != null) textSignMergeRadiusValue.setAlpha(alpha);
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

        // Resolved through the interlock rather than read raw: a preference file written
        // before the interlock existed can have both flags true, and PCI wins there.
        boolean detectionEnabled = CaptureModeInterlock.isDetectionActive(surveyPrefs);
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

        // Locked mid-survey: the running survey captured its mode at start, so flipping
        // this now would change nothing while looking like it had.
        if (SurveyManager.getInstance(requireContext()).isRecording()) {
            switchEnableDetection.setEnabled(false);
            switchEnableDetection.setAlpha(0.4f);
        }

        switchEnableDetection.setOnCheckedChangeListener((b, isChecked) -> {
            // Writes both keys in one commit - see CaptureModeInterlock.
            CaptureModeInterlock.setDetectionEnabled(surveyPrefs, isChecked);
            applyDetectionSubControlsEnabled(isChecked);
            if (isChecked && isAdded()) {
                Toast.makeText(requireContext(),
                        "Sign detection on - PCI capture mode turned off",
                        Toast.LENGTH_LONG).show();
            }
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

        // The inventory is built from the detector's output, so it follows the master
        // switch too. Its own toggle stays where the user left it.
        if (switchSignInventory != null) {
            switchSignInventory.setEnabled(enabled);
            switchSignInventory.setAlpha(alpha);
            applySignInventorySubControlsEnabled(enabled && switchSignInventory.isChecked());
        }
    }
}
