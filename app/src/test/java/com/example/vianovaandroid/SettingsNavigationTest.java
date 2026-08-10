package com.example.vianovaandroid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.test.core.app.ApplicationProvider;

import com.example.vianovaandroid.ui.settings.CaptureSettingsFragment;
import com.example.vianovaandroid.ui.settings.SettingsFragment;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SettingsNavigationTest {

    @Before
    public void grantRequiredPermissions() {
        Application app = ApplicationProvider.getApplicationContext();
        Shadows.shadowOf(app).grantPermissions(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.CAMERA);
    }

    private SettingsFragment showSettingsTab() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);
        nav.setSelectedItemId(R.id.nav_settings);
        return (SettingsFragment) activity.getSupportFragmentManager()
                .findFragmentByTag("settings");
    }

    @Test
    public void indexListsSixSections() {
        SettingsFragment fragment = showSettingsTab();
        ViewGroup list = fragment.requireView().findViewById(R.id.settingsIndexList);

        assertEquals(6, list.getChildCount());
    }

    @Test
    public void firstRowIsCapture() {
        SettingsFragment fragment = showSettingsTab();
        ViewGroup list = fragment.requireView().findViewById(R.id.settingsIndexList);
        TextView title = list.getChildAt(0).findViewById(R.id.rowTitle);

        assertEquals("Capture", title.getText().toString());
    }

    @Test
    public void tappingCaptureOpensCaptureSubScreen() {
        SettingsFragment fragment = showSettingsTab();
        ViewGroup list = fragment.requireView().findViewById(R.id.settingsIndexList);

        list.getChildAt(0).performClick();
        // openSubScreen must use async commit(): commitNow() is illegal with
        // addToBackStack, and back-stacking is the point. Await the transaction.
        fragment.getChildFragmentManager().executePendingTransactions();

        Fragment child = fragment.getChildFragmentManager()
                .findFragmentById(R.id.settingsSubScreenContainer);
        assertNotNull("sub-screen must be hosted in the child fragment manager", child);
        assertTrue(child instanceof CaptureSettingsFragment);
    }

    @Test
    public void backFromSubScreenReturnsToTheIndex() {
        SettingsFragment fragment = showSettingsTab();
        ViewGroup list = fragment.requireView().findViewById(R.id.settingsIndexList);
        list.getChildAt(0).performClick();

        boolean popped = fragment.getChildFragmentManager().popBackStackImmediate();

        assertTrue("sub-screens must be back-stacked", popped);
        assertEquals(0, fragment.getChildFragmentManager().getBackStackEntryCount());
    }
}
