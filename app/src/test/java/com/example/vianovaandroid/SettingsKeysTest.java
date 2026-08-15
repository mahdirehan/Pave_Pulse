package com.example.vianovaandroid;

import static org.junit.Assert.assertEquals;

import com.example.vianovaandroid.settings.SettingsKeys;

import org.junit.Test;

/**
 * Pins every preference key to its on-disk value. These strings are a data
 * migration contract — changing one resets that setting for every existing user,
 * with no error and no visible symptom.
 */
public class SettingsKeysTest {

    @Test
    public void preferenceFileNamesAreUnchanged() {
        assertEquals("survey_settings", SettingsKeys.PREFS_SURVEY_SETTINGS);
        assertEquals("sensor_calibration", SettingsKeys.PREFS_SENSOR_CALIBRATION);
    }

    @Test
    public void captureKeysAreUnchanged() {
        assertEquals("capture_interval_meters", SettingsKeys.KEY_CAPTURE_INTERVAL);
        assertEquals("enable_image_capture", SettingsKeys.KEY_ENABLE_IMAGE_CAPTURE);
        assertEquals("keep_screen_on", SettingsKeys.KEY_KEEP_SCREEN_ON);
    }

    @Test
    public void pciKeysAreUnchanged() {
        assertEquals("pci_mode_enabled", SettingsKeys.KEY_PCI_MODE);
        assertEquals("pci_capture_interval_meters", SettingsKeys.KEY_PCI_CAPTURE_INTERVAL);
        assertEquals("pci_mount_height_m", SettingsKeys.KEY_PCI_MOUNT_HEIGHT_M);
        assertEquals("pci_max_resolution", SettingsKeys.KEY_PCI_MAX_RESOLUTION);
    }

    @Test
    public void roughnessKeysAreUnchanged() {
        assertEquals("iri_interval_meters", SettingsKeys.KEY_IRI_INTERVAL_METERS);
        assertEquals("vehicle_type", SettingsKeys.KEY_VEHICLE_TYPE);
        assertEquals("speed_min_kmh", SettingsKeys.KEY_SPEED_MIN);
        assertEquals("speed_max_kmh", SettingsKeys.KEY_SPEED_MAX);
        assertEquals("iri_alpha", SettingsKeys.KEY_IRI_ALPHA);
        assertEquals("iri_beta", SettingsKeys.KEY_IRI_BETA);
        assertEquals("noise_threshold", SettingsKeys.KEY_NOISE_THRESHOLD);
        assertEquals("iri_calibration_factor", SettingsKeys.KEY_IRI_CALIBRATION_FACTOR);
        assertEquals("iri_baseline_offset", SettingsKeys.KEY_IRI_BASELINE_OFFSET);
        assertEquals("gravity_filter_alpha", SettingsKeys.KEY_GRAVITY_FILTER_ALPHA);
    }

    @Test
    public void videoAndDetectionKeysAreUnchanged() {
        assertEquals("enable_video_recording", SettingsKeys.KEY_ENABLE_VIDEO);
        assertEquals("enable_video_audio", SettingsKeys.KEY_ENABLE_VIDEO_AUDIO);
        assertEquals("video_quality", SettingsKeys.KEY_VIDEO_QUALITY);
        assertEquals("enable_detection", SettingsKeys.KEY_ENABLE_DETECTION);
        assertEquals("show_detection_confidence", SettingsKeys.KEY_SHOW_CONFIDENCE);
        assertEquals("min_detection_confidence", SettingsKeys.KEY_MIN_CONFIDENCE);
    }

    @Test
    public void signInventoryKeysAreUnchanged() {
        assertEquals("sign_inventory_enabled", SettingsKeys.KEY_SIGN_INVENTORY_ENABLED);
        assertEquals("sign_min_frames", SettingsKeys.KEY_SIGN_MIN_FRAMES);
        assertEquals("sign_merge_radius_m", SettingsKeys.KEY_SIGN_MERGE_RADIUS_M);
    }

    @Test
    public void autoPauseKeysAreUnchanged() {
        assertEquals("auto_pause_enabled", SettingsKeys.KEY_AUTO_PAUSE_ENABLED);
        assertEquals("auto_pause_dwell_seconds", SettingsKeys.KEY_AUTO_PAUSE_DWELL_SECONDS);
        assertEquals("auto_pause_resume_speed_kmh", SettingsKeys.KEY_AUTO_PAUSE_RESUME_SPEED_KMH);
    }
}
