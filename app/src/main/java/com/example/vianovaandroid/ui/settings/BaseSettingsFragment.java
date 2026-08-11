package com.example.vianovaandroid.ui.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.vianovaandroid.settings.SettingsKeys;

/**
 * Shared plumbing for the settings sub-screens: the survey_settings preferences
 * handle and the slider-step snapper.
 *
 * snapToSliderStep lives here rather than being copied into each screen because
 * Material's Slider throws IllegalStateException when handed a stored value that
 * is off-step, and five independent copies of that arithmetic would be five
 * chances to drift.
 */
abstract class BaseSettingsFragment extends Fragment {

    protected SharedPreferences surveyPrefs;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        surveyPrefs = requireContext().getSharedPreferences(
                SettingsKeys.PREFS_SURVEY_SETTINGS, Context.MODE_PRIVATE);
    }

    /**
     * Snaps a value to the nearest valid slider step.
     * Prevents IllegalStateException when setting slider values loaded from storage.
     */
    protected static float snapToSliderStep(float value, float valueFrom, float valueTo, float stepSize) {
        float snapped = valueFrom + Math.round((value - valueFrom) / stepSize) * stepSize;
        return Math.max(valueFrom, Math.min(valueTo, snapped));
    }
}
