package com.example.vianovaandroid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.fragment.app.Fragment;
import androidx.test.core.app.ApplicationProvider;

import com.example.vianovaandroid.settings.SettingsKeys;
import com.example.vianovaandroid.ui.settings.SettingsFragment;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.slider.RangeSlider;
import com.google.android.material.slider.Slider;
import com.google.android.material.switchmaterial.SwitchMaterial;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

/**
 * Round-trip tests for the settings sub-screens.
 *
 * A value written under a key by the OLD SettingsActivity must be read back by the NEW
 * sub-screen fragment. This is the only automated check that catches a mistyped preference
 * key: such a mistake does not fail a build, it silently resets a surveyor's calibration
 * while the resulting data still looks plausible.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SettingsSubScreenTest {

    private SharedPreferences prefs;

    @Before
    public void setUp() {
        Application app = ApplicationProvider.getApplicationContext();
        Shadows.shadowOf(app).grantPermissions(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.CAMERA);
        prefs = app.getSharedPreferences(
                SettingsKeys.PREFS_SURVEY_SETTINGS, Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
    }

    /** Opens the Settings tab, taps the row at {@code index}, returns the sub-screen. */
    private Fragment openSubScreen(int index) {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);
        nav.setSelectedItemId(R.id.nav_settings);
        SettingsFragment settings = (SettingsFragment) activity.getSupportFragmentManager()
                .findFragmentByTag("settings");

        android.view.ViewGroup list =
                settings.requireView().findViewById(R.id.settingsIndexList);
        list.getChildAt(index).performClick();
        settings.getChildFragmentManager().executePendingTransactions();

        return settings.getChildFragmentManager()
                .findFragmentById(R.id.settingsSubScreenContainer);
    }

    // ==================== Capture ====================

    @Test
    public void captureIntervalPersistsUnderItsExistingKey() {
        prefs.edit().putFloat(SettingsKeys.KEY_CAPTURE_INTERVAL, 35f).commit();

        Fragment fragment = openSubScreen(0);
        Slider slider = fragment.requireView().findViewById(R.id.sliderCaptureInterval);

        assertEquals(35f, slider.getValue(), 0.01f);
    }

    @Test
    public void pciModeAndIntervalPersistUnderTheirExistingKeys() {
        prefs.edit()
                .putBoolean(SettingsKeys.KEY_PCI_MODE, true)
                .putFloat(SettingsKeys.KEY_PCI_CAPTURE_INTERVAL, 4.5f)
                .putFloat(SettingsKeys.KEY_PCI_MOUNT_HEIGHT_M, 1.75f)
                .commit();

        Fragment fragment = openSubScreen(0);
        SwitchMaterial pci = fragment.requireView().findViewById(R.id.switchPciMode);
        Slider interval = fragment.requireView().findViewById(R.id.sliderPciInterval);
        Slider height = fragment.requireView().findViewById(R.id.sliderPciMountHeight);

        assertTrue(pci.isChecked());
        assertEquals(4.5f, interval.getValue(), 0.01f);
        assertEquals(1.75f, height.getValue(), 0.01f);
    }

    @Test
    public void videoQualityPersistsUnderItsExistingKey() {
        prefs.edit().putString(SettingsKeys.KEY_VIDEO_QUALITY, "HD").commit();

        Fragment fragment = openSubScreen(0);
        android.widget.RadioButton hd = fragment.requireView().findViewById(R.id.radioVideoHd);

        assertTrue("stored quality must select the matching radio", hd.isChecked());
    }

    @Test
    public void keepScreenOnSurvivesTheSplitOutOfGeneralSettings() {
        prefs.edit().putBoolean(SettingsKeys.KEY_KEEP_SCREEN_ON, false).commit();

        Fragment fragment = openSubScreen(0);
        SwitchMaterial keepOn = fragment.requireView().findViewById(R.id.switchKeepScreenOn);

        assertTrue("keep-screen-on must not be stranded in the deleted General card",
                keepOn != null);
        assertEquals(false, keepOn.isChecked());
    }

    // ==================== Roughness (eIRI) — highest stakes ====================

    @Test
    public void iriCalibrationValuesPersistUnderTheirExistingKeys() {
        prefs.edit()
                .putFloat(SettingsKeys.KEY_IRI_INTERVAL_METERS, 15f)
                .putFloat(SettingsKeys.KEY_IRI_CALIBRATION_FACTOR, 1.15f)
                .putFloat(SettingsKeys.KEY_NOISE_THRESHOLD, 0.18f)
                .putFloat(SettingsKeys.KEY_IRI_BASELINE_OFFSET, 0.35f)
                .commit();

        Fragment fragment = openSubScreen(1);
        Slider interval = fragment.requireView().findViewById(R.id.sliderIriInterval);
        Slider factor = fragment.requireView().findViewById(R.id.sliderCalibrationFactor);
        Slider noise = fragment.requireView().findViewById(R.id.sliderNoiseThreshold);
        Slider offset = fragment.requireView().findViewById(R.id.sliderBaselineOffset);

        assertEquals(15f, interval.getValue(), 0.01f);
        assertEquals(1.15f, factor.getValue(), 0.01f);
        assertEquals(0.18f, noise.getValue(), 0.01f);
        assertEquals(0.35f, offset.getValue(), 0.01f);
    }

    @Test
    public void speedRangeAndVehicleTypePersistUnderTheirExistingKeys() {
        prefs.edit()
                .putFloat(SettingsKeys.KEY_SPEED_MIN, 30f)
                .putFloat(SettingsKeys.KEY_SPEED_MAX, 80f)
                .putInt(SettingsKeys.KEY_VEHICLE_TYPE, 2)
                .commit();

        Fragment fragment = openSubScreen(1);
        RangeSlider speed = fragment.requireView().findViewById(R.id.sliderSpeedRange);
        android.widget.Spinner vehicle =
                fragment.requireView().findViewById(R.id.spinnerVehicleType);

        assertEquals(30f, speed.getValues().get(0), 0.01f);
        assertEquals(80f, speed.getValues().get(1), 0.01f);
        assertEquals(2, vehicle.getSelectedItemPosition());
    }

    @Test
    public void sensitivityAlphaAndBetaPersistUnderTheirExistingKeys() {
        prefs.edit()
                .putFloat(SettingsKeys.KEY_IRI_ALPHA, 0.65f)
                .putFloat(SettingsKeys.KEY_IRI_BETA, 0.25f)
                .commit();

        Fragment fragment = openSubScreen(1);
        Slider alpha = fragment.requireView().findViewById(R.id.sliderAlpha);
        Slider beta = fragment.requireView().findViewById(R.id.sliderBeta);

        assertEquals(0.65f, alpha.getValue(), 0.01f);
        assertEquals(0.25f, beta.getValue(), 0.01f);
    }

    // ==================== Detection ====================

    @Test
    public void detectionSettingsPersistUnderTheirExistingKeys() {
        prefs.edit()
                .putBoolean(SettingsKeys.KEY_ENABLE_DETECTION, false)
                .putBoolean(SettingsKeys.KEY_SHOW_CONFIDENCE, true)
                .putFloat(SettingsKeys.KEY_MIN_CONFIDENCE, 0.75f)
                .commit();

        Fragment fragment = openSubScreen(3);
        SwitchMaterial enable = fragment.requireView().findViewById(R.id.switchEnableDetection);
        SwitchMaterial show = fragment.requireView().findViewById(R.id.switchShowConfidence);
        Slider min = fragment.requireView().findViewById(R.id.sliderMinConfidence);

        assertEquals(false, enable.isChecked());
        assertTrue(show.isChecked());
        assertEquals(0.75f, min.getValue(), 0.01f);
    }

    // ==================== Auto-pause ====================

    @Test
    public void autoPauseSettingsPersistUnderTheirExistingKeys() {
        prefs.edit()
                .putBoolean(SettingsKeys.KEY_AUTO_PAUSE_ENABLED, true)
                .putInt(SettingsKeys.KEY_AUTO_PAUSE_DWELL_SECONDS, 7)
                .putFloat(SettingsKeys.KEY_AUTO_PAUSE_RESUME_SPEED_KMH, 9f)
                .commit();

        Fragment fragment = openSubScreen(4);
        SwitchMaterial enabled = fragment.requireView().findViewById(R.id.switchAutoPauseEnabled);
        Slider dwell = fragment.requireView().findViewById(R.id.sliderAutoPauseDwell);
        Slider resume = fragment.requireView().findViewById(R.id.sliderAutoPauseResumeSpeed);

        assertTrue(enabled.isChecked());
        assertEquals(7f, dwell.getValue(), 0.01f);
        assertEquals(9f, resume.getValue(), 0.01f);
    }

    // ==================== Storage ====================

    @Test
    public void storageSubScreenOpensWithItsControls() {
        Fragment fragment = openSubScreen(5);

        assertTrue("storage must expose clear-all-data",
                fragment.requireView().findViewById(R.id.buttonClearAllData) != null);
        assertTrue("storage tips must have a home now that the overflow menu is gone",
                fragment.requireView().findViewById(R.id.buttonStorageTips) != null);
    }
}
