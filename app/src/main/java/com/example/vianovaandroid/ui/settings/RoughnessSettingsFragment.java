package com.example.vianovaandroid.ui.settings;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.vianovaandroid.R;
import com.example.vianovaandroid.settings.SettingsKeys;
import com.google.android.material.slider.RangeSlider;
import com.google.android.material.slider.Slider;

import java.util.List;
import java.util.Locale;

/**
 * Roughness (eIRI) settings — sampling interval, speed range, sensitivity,
 * calibration factors and vehicle type.
 *
 * Moved verbatim from SettingsActivity's setupVehicleTypeSpinner, setupSpeedRangeSlider,
 * setupIriIntervalSlider, setupSensitivitySliders and setupIriCalibrationSliders.
 *
 * These are the highest-stakes preferences in the app: eIRI calibration is what LCMS
 * alignment depends on, and a wrong key does not fail — it silently reverts a surveyor's
 * calibration while the resulting data still looks plausible. Every key is read from
 * SettingsKeys, never retyped.
 */
public class RoughnessSettingsFragment extends BaseSettingsFragment {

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

    public static RoughnessSettingsFragment newInstance() {
        return new RoughnessSettingsFragment();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings_roughness, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        setupVehicleTypeSpinner(view);
        setupSpeedRangeSlider(view);
        setupIriIntervalSlider(view);
        setupSensitivitySliders(view);
        setupIriCalibrationSliders(view);
    }

    private void setupVehicleTypeSpinner(@NonNull View view) {
        spinnerVehicleType = view.findViewById(R.id.spinnerVehicleType);
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(requireContext(),
                R.array.vehicle_types, android.R.layout.simple_spinner_item);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerVehicleType.setAdapter(adapter);

        // Load saved vehicle type
        int savedVehicleIndex = surveyPrefs.getInt(SettingsKeys.KEY_VEHICLE_TYPE, 0);
        spinnerVehicleType.setSelection(savedVehicleIndex);

        spinnerVehicleType.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                surveyPrefs.edit().putInt(SettingsKeys.KEY_VEHICLE_TYPE, position).apply();
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void setupSpeedRangeSlider(@NonNull View view) {
        sliderSpeedRange = view.findViewById(R.id.sliderSpeedRange);
        textSpeedRange = view.findViewById(R.id.textSpeedRange);

        float savedMin = surveyPrefs.getFloat(SettingsKeys.KEY_SPEED_MIN, 20f);
        float savedMax = surveyPrefs.getFloat(SettingsKeys.KEY_SPEED_MAX, 100f);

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
                    .putFloat(SettingsKeys.KEY_SPEED_MIN, values.get(0))
                    .putFloat(SettingsKeys.KEY_SPEED_MAX, values.get(1))
                    .apply();
            }
        });
    }

    private void setupIriIntervalSlider(@NonNull View view) {
        sliderIriInterval = view.findViewById(R.id.sliderIriInterval);
        textIriIntervalValue = view.findViewById(R.id.textIriIntervalValue);
        if (sliderIriInterval == null || textIriIntervalValue == null) {
            return;
        }

        float savedInterval = surveyPrefs.getFloat(
                SettingsKeys.KEY_IRI_INTERVAL_METERS, SettingsKeys.DEFAULT_IRI_INTERVAL_METERS);
        savedInterval = snapToSliderStep(savedInterval, 5f, 20f, 5f);
        sliderIriInterval.setValue(savedInterval);
        updateIriIntervalText(savedInterval);

        sliderIriInterval.addOnChangeListener((slider, value, fromUser) -> {
            updateIriIntervalText(value);
            if (fromUser) {
                surveyPrefs.edit()
                        .putFloat(SettingsKeys.KEY_IRI_INTERVAL_METERS, value)
                        .apply();
            }
        });

        sliderIriInterval.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(@NonNull Slider slider) {
                // Not needed
            }

            @Override
            public void onStopTrackingTouch(@NonNull Slider slider) {
                float value = slider.getValue();
                if (!isAdded()) return;
                Toast.makeText(requireContext(),
                        String.format(Locale.US, "IRI interval set to %.0f meters", value),
                        Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void setupSensitivitySliders(@NonNull View view) {
        sliderAlpha = view.findViewById(R.id.sliderAlpha);
        sliderBeta = view.findViewById(R.id.sliderBeta);
        textAlphaValue = view.findViewById(R.id.textAlphaValue);
        textBetaValue = view.findViewById(R.id.textBetaValue);

        float savedAlpha = surveyPrefs.getFloat(SettingsKeys.KEY_IRI_ALPHA, 0.8f);
        float savedBeta = surveyPrefs.getFloat(SettingsKeys.KEY_IRI_BETA, 0.5f);

        // Snap to valid slider steps
        savedAlpha = snapToSliderStep(savedAlpha, 0f, 1f, 0.05f);
        savedBeta = snapToSliderStep(savedBeta, 0f, 1f, 0.05f);

        sliderAlpha.setValue(savedAlpha);
        textAlphaValue.setText(String.format(Locale.US, "%.2f", savedAlpha));

        sliderBeta.setValue(savedBeta);
        textBetaValue.setText(String.format(Locale.US, "%.2f", savedBeta));

        sliderAlpha.addOnChangeListener((slider, value, fromUser) -> {
            textAlphaValue.setText(String.format(Locale.US, "%.2f", value));
            if (fromUser) surveyPrefs.edit().putFloat(SettingsKeys.KEY_IRI_ALPHA, value).apply();
        });

        sliderBeta.addOnChangeListener((slider, value, fromUser) -> {
            textBetaValue.setText(String.format(Locale.US, "%.2f", value));
            if (fromUser) surveyPrefs.edit().putFloat(SettingsKeys.KEY_IRI_BETA, value).apply();
        });
    }

    /**
     * Wire the IRI calibration sliders for LCMS alignment.
     * Controls: Noise Threshold, Calibration Factor, Baseline Offset, Reset button.
     */
    private void setupIriCalibrationSliders(@NonNull View view) {
        sliderNoiseThreshold = view.findViewById(R.id.sliderNoiseThreshold);
        sliderCalibrationFactor = view.findViewById(R.id.sliderCalibrationFactor);
        sliderBaselineOffset = view.findViewById(R.id.sliderBaselineOffset);
        textNoiseThresholdValue = view.findViewById(R.id.textNoiseThresholdValue);
        textCalibrationFactorValue = view.findViewById(R.id.textCalibrationFactorValue);
        textBaselineOffsetValue = view.findViewById(R.id.textBaselineOffsetValue);
        resetIriDefaultsButton = view.findViewById(R.id.resetIriDefaultsButton);

        if (sliderNoiseThreshold == null) {
            return;
        }

        // Load saved values or defaults
        float savedNoiseThreshold = surveyPrefs.getFloat(
                SettingsKeys.KEY_NOISE_THRESHOLD, SettingsKeys.DEFAULT_NOISE_THRESHOLD);
        float savedCalibrationFactor = surveyPrefs.getFloat(
                SettingsKeys.KEY_IRI_CALIBRATION_FACTOR, SettingsKeys.DEFAULT_CALIBRATION_FACTOR);
        float savedBaselineOffset = surveyPrefs.getFloat(
                SettingsKeys.KEY_IRI_BASELINE_OFFSET, SettingsKeys.DEFAULT_BASELINE_OFFSET);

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
                surveyPrefs.edit().putFloat(SettingsKeys.KEY_NOISE_THRESHOLD, value).apply();
            }
        });

        // Calibration Factor listener
        sliderCalibrationFactor.addOnChangeListener((slider, value, fromUser) -> {
            textCalibrationFactorValue.setText(String.format(Locale.US, "%.2f", value));
            if (fromUser) {
                surveyPrefs.edit()
                        .putFloat(SettingsKeys.KEY_IRI_CALIBRATION_FACTOR, value).apply();
            }
        });

        // Baseline Offset listener
        sliderBaselineOffset.addOnChangeListener((slider, value, fromUser) -> {
            textBaselineOffsetValue.setText(String.format(Locale.US, "%.2f", value));
            if (fromUser) {
                surveyPrefs.edit()
                        .putFloat(SettingsKeys.KEY_IRI_BASELINE_OFFSET, value).apply();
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
        editor.putFloat(SettingsKeys.KEY_IRI_ALPHA, SettingsKeys.DEFAULT_IRI_ALPHA);
        editor.putFloat(SettingsKeys.KEY_IRI_BETA, SettingsKeys.DEFAULT_IRI_BETA);
        editor.putFloat(SettingsKeys.KEY_NOISE_THRESHOLD, SettingsKeys.DEFAULT_NOISE_THRESHOLD);
        editor.putFloat(SettingsKeys.KEY_IRI_CALIBRATION_FACTOR, SettingsKeys.DEFAULT_CALIBRATION_FACTOR);
        editor.putFloat(SettingsKeys.KEY_IRI_BASELINE_OFFSET, SettingsKeys.DEFAULT_BASELINE_OFFSET);
        editor.putFloat(SettingsKeys.KEY_GRAVITY_FILTER_ALPHA, SettingsKeys.DEFAULT_GRAVITY_FILTER_ALPHA);
        editor.apply();

        // Update Alpha/Beta sliders (in sensitivity section)
        if (sliderAlpha != null) {
            sliderAlpha.setValue(SettingsKeys.DEFAULT_IRI_ALPHA);
            textAlphaValue.setText(String.format(Locale.US, "%.2f", SettingsKeys.DEFAULT_IRI_ALPHA));
        }
        if (sliderBeta != null) {
            sliderBeta.setValue(SettingsKeys.DEFAULT_IRI_BETA);
            textBetaValue.setText(String.format(Locale.US, "%.2f", SettingsKeys.DEFAULT_IRI_BETA));
        }

        // Update calibration sliders
        if (sliderNoiseThreshold != null) {
            sliderNoiseThreshold.setValue(SettingsKeys.DEFAULT_NOISE_THRESHOLD);
            textNoiseThresholdValue.setText(
                    String.format(Locale.US, "%.2f", SettingsKeys.DEFAULT_NOISE_THRESHOLD));
        }
        if (sliderCalibrationFactor != null) {
            sliderCalibrationFactor.setValue(SettingsKeys.DEFAULT_CALIBRATION_FACTOR);
            textCalibrationFactorValue.setText(
                    String.format(Locale.US, "%.2f", SettingsKeys.DEFAULT_CALIBRATION_FACTOR));
        }
        if (sliderBaselineOffset != null) {
            sliderBaselineOffset.setValue(SettingsKeys.DEFAULT_BASELINE_OFFSET);
            textBaselineOffsetValue.setText(
                    String.format(Locale.US, "%.2f", SettingsKeys.DEFAULT_BASELINE_OFFSET));
        }

        if (isAdded()) {
            Toast.makeText(requireContext(), R.string.iri_defaults_reset_toast,
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void updateIriIntervalText(float value) {
        if (textIriIntervalValue != null) {
            textIriIntervalValue.setText(String.format(Locale.US, "%.0f m", value));
        }
    }

    private void updateSpeedText(float min, float max) {
        textSpeedRange.setText(String.format(Locale.US, "%.0f - %.0f km/h", min, max));
    }
}
