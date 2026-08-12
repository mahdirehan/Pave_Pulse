package com.example.vianovaandroid.settings;

import android.content.SharedPreferences;

import androidx.annotation.NonNull;

/**
 * Owns the invariant that PCI mode and road sign detection are never both on.
 *
 * <p>The two are physically exclusive, not merely redundant: PCI scoring needs the
 * unmodified full-resolution JPEG, while the detection path re-encodes that same
 * capture at q85 with bounding boxes burned into the pixels. Binding both also costs
 * still resolution on most devices, since detection needs an ImageAnalysis use case.
 *
 * <p>Historically the exclusion lived only at survey start — {@code ActiveSurveyFragment}
 * cleared {@code detectionEnabled} whenever {@code pciMode} was set, and the foreground
 * service repeated the clear. Both preferences could still be {@code true} on disk, so
 * the Detection settings screen kept showing its switch checked while PCI silently won.
 * Enforcing it here, at write time, means the stored preferences can never disagree with
 * what actually runs.
 *
 * <p>Each write is a single {@link SharedPreferences.Editor} commit, so there is no window
 * in which a reader can observe both flags set.
 */
public final class CaptureModeInterlock {

    private CaptureModeInterlock() {}

    /** Turn PCI mode on or off. Turning it on turns road sign detection off. */
    public static void setPciMode(@NonNull SharedPreferences prefs, boolean on) {
        SharedPreferences.Editor editor = prefs.edit()
                .putBoolean(SettingsKeys.KEY_PCI_MODE, on);
        if (on) {
            editor.putBoolean(SettingsKeys.KEY_ENABLE_DETECTION, false);
        }
        editor.apply();
    }

    /** Turn road sign detection on or off. Turning it on turns PCI mode off. */
    public static void setDetectionEnabled(@NonNull SharedPreferences prefs, boolean on) {
        SharedPreferences.Editor editor = prefs.edit()
                .putBoolean(SettingsKeys.KEY_ENABLE_DETECTION, on);
        if (on) {
            editor.putBoolean(SettingsKeys.KEY_PCI_MODE, false);
        }
        editor.apply();
    }

    /**
     * True when a survey recorded with these settings would run the sign detector.
     * Reads both keys so a preference file written before the interlock existed - where
     * both flags may be true - still resolves the same way the capture path resolves it:
     * PCI wins.
     */
    public static boolean isDetectionActive(@NonNull SharedPreferences prefs) {
        return prefs.getBoolean(SettingsKeys.KEY_ENABLE_DETECTION, true)
                && !prefs.getBoolean(SettingsKeys.KEY_PCI_MODE, false);
    }
}
