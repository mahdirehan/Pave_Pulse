package com.example.vianovaandroid.settings;

import android.content.SharedPreferences;

/**
 * Every SharedPreferences file name and key used by the app.
 *
 * These strings are a data migration contract. Changing one does not fail a
 * build or a test — it silently resets that setting for every existing user,
 * and for the eIRI calibration values the resulting survey data still looks
 * plausible. Pinned by SettingsKeysTest.
 */
public final class SettingsKeys {

    private SettingsKeys() {}

    public static final String PREFS_SURVEY_SETTINGS = "survey_settings";
    public static final String PREFS_SENSOR_CALIBRATION = "sensor_calibration";

    public static final String KEY_CAPTURE_INTERVAL = "capture_interval_meters";
    public static final float DEFAULT_CAPTURE_INTERVAL = 5.0f;
    public static final String KEY_IRI_INTERVAL_METERS = "iri_interval_meters";
    public static final float DEFAULT_IRI_INTERVAL_METERS = 10f;
    public static final float MAX_SURVEY_INTERVAL_METERS = 20f;

    public static final String KEY_SURVEY_INTERVAL_UNIFIED_VERSION = "survey_interval_unified_version";
    public static final int SURVEY_INTERVAL_UNIFIED_VERSION = 1;

    // New Preference Keys
    public static final String KEY_VEHICLE_TYPE = "vehicle_type";
    public static final String KEY_SPEED_MIN = "speed_min_kmh";
    public static final String KEY_SPEED_MAX = "speed_max_kmh";
    public static final String KEY_IRI_ALPHA = "iri_alpha";
    public static final String KEY_IRI_BETA = "iri_beta";
    public static final String KEY_KEEP_SCREEN_ON = "keep_screen_on";

    // IRI Calibration Preference Keys (LCMS alignment)
    public static final String KEY_NOISE_THRESHOLD = "noise_threshold";
    public static final String KEY_IRI_CALIBRATION_FACTOR = "iri_calibration_factor";
    public static final String KEY_IRI_BASELINE_OFFSET = "iri_baseline_offset";
    public static final String KEY_GRAVITY_FILTER_ALPHA = "gravity_filter_alpha";
    public static final String KEY_IRI_DEFAULTS_VERSION = "iri_defaults_version";
    public static final int IRI_DEFAULTS_VERSION = 2;

    // IRI Calibration Default Values
    public static final float DEFAULT_NOISE_THRESHOLD = 0.10f;
    public static final float DEFAULT_CALIBRATION_FACTOR = 0.80f;
    public static final float DEFAULT_BASELINE_OFFSET = 0.0f;
    public static final float DEFAULT_GRAVITY_FILTER_ALPHA = 0.90f;
    public static final float DEFAULT_IRI_ALPHA = 0.80f;
    public static final float DEFAULT_IRI_BETA = 0.30f;

    /** Writes LCMS-aligned IRI calibration defaults into an open editor. */
    public static void applyIriDefaultPrefs(SharedPreferences.Editor editor) {
        editor.putFloat(KEY_IRI_ALPHA, DEFAULT_IRI_ALPHA);
        editor.putFloat(KEY_IRI_BETA, DEFAULT_IRI_BETA);
        editor.putFloat(KEY_NOISE_THRESHOLD, DEFAULT_NOISE_THRESHOLD);
        editor.putFloat(KEY_IRI_CALIBRATION_FACTOR, DEFAULT_CALIBRATION_FACTOR);
        editor.putFloat(KEY_IRI_BASELINE_OFFSET, DEFAULT_BASELINE_OFFSET);
        editor.putFloat(KEY_GRAVITY_FILTER_ALPHA, DEFAULT_GRAVITY_FILTER_ALPHA);
    }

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

    // Sign Inventory Preference Keys
    // The inventory collapses the live detection stream into one row per unique
    // physical sign. Gated by KEY_ENABLE_DETECTION - no detector, no inventory.
    public static final String KEY_SIGN_INVENTORY_ENABLED = "sign_inventory_enabled";
    public static final boolean DEFAULT_SIGN_INVENTORY_ENABLED = true;
    /** Frames a sign must appear in before it is believed. The false-positive filter. */
    public static final String KEY_SIGN_MIN_FRAMES     = "sign_min_frames";
    public static final int    DEFAULT_SIGN_MIN_FRAMES = 3;
    /** Same-class sightings within this radius are treated as one physical sign. */
    public static final String KEY_SIGN_MERGE_RADIUS_M = "sign_merge_radius_m";
    public static final float  DEFAULT_SIGN_MERGE_RADIUS_M = 25.0f;
}
