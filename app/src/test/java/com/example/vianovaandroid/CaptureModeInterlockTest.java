package com.example.vianovaandroid;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;

import com.example.vianovaandroid.settings.CaptureModeInterlock;
import com.example.vianovaandroid.settings.SettingsKeys;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * PCI mode and sign detection must never both be on.
 *
 * They are physically exclusive - PCI needs the unmodified full-resolution JPEG, detection
 * re-encodes that same capture with boxes burned in - but before the interlock the exclusion
 * lived only at survey start, so both preferences could sit on disk as true while the
 * Detection screen showed a switch that did nothing. These tests pin the invariant at the
 * write layer, where it cannot be bypassed by a new caller.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CaptureModeInterlockTest {

    private SharedPreferences prefs;

    @Before
    public void setUp() {
        Application app = ApplicationProvider.getApplicationContext();
        prefs = app.getSharedPreferences(
                SettingsKeys.PREFS_SURVEY_SETTINGS, Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
    }

    private boolean pci() {
        return prefs.getBoolean(SettingsKeys.KEY_PCI_MODE, false);
    }

    private boolean detection() {
        return prefs.getBoolean(SettingsKeys.KEY_ENABLE_DETECTION, true);
    }

    @Test
    public void enablingPciTurnsDetectionOff() {
        prefs.edit().putBoolean(SettingsKeys.KEY_ENABLE_DETECTION, true).commit();

        CaptureModeInterlock.setPciMode(prefs, true);

        assertTrue(pci());
        assertFalse(detection());
    }

    @Test
    public void enablingDetectionTurnsPciOff() {
        prefs.edit().putBoolean(SettingsKeys.KEY_PCI_MODE, true).commit();

        CaptureModeInterlock.setDetectionEnabled(prefs, true);

        assertTrue(detection());
        assertFalse(pci());
    }

    @Test
    public void turningOneOffDoesNotTurnTheOtherOn() {
        // Neither mode is a default the other falls back to: switching PCI off must leave
        // detection off, not silently start running the detector on the next survey.
        CaptureModeInterlock.setPciMode(prefs, true);
        CaptureModeInterlock.setPciMode(prefs, false);

        assertFalse(pci());
        assertFalse(detection());
    }

    @Test
    public void bothCannotBeTrueAfterAnySequence() {
        boolean[] sequence = {true, true, false, true, false, false, true};
        for (int i = 0; i < sequence.length; i++) {
            if (i % 2 == 0) {
                CaptureModeInterlock.setPciMode(prefs, sequence[i]);
            } else {
                CaptureModeInterlock.setDetectionEnabled(prefs, sequence[i]);
            }
            assertFalse("step " + i + " left both modes on", pci() && detection());
        }
    }

    @Test
    public void legacyBothTrueResolvesInFavourOfPci() {
        // A preference file written before the interlock existed. The capture path has always
        // let PCI win, so isDetectionActive must report the same.
        prefs.edit()
                .putBoolean(SettingsKeys.KEY_PCI_MODE, true)
                .putBoolean(SettingsKeys.KEY_ENABLE_DETECTION, true)
                .commit();

        assertFalse(CaptureModeInterlock.isDetectionActive(prefs));
    }

    @Test
    public void detectionDefaultsOnWhenNothingIsStored() {
        assertTrue(CaptureModeInterlock.isDetectionActive(prefs));
    }
}
