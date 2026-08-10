package com.example.vianovaandroid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.test.core.app.ApplicationProvider;

import com.example.vianovaandroid.ui.settings.CaptureSettingsFragment;
import com.example.vianovaandroid.ui.settings.SettingsFragment;
import com.google.android.material.appbar.MaterialToolbar;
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

    private MainActivity activity;

    private SettingsFragment showSettingsTab() {
        activity = Robolectric.buildActivity(MainActivity.class).setup().get();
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

    /**
     * The system back button must return to the index, not jump to the Survey tab.
     * Popping the child manager directly (as the test above does) bypasses
     * MainActivity.onBackPressed entirely, so it cannot catch this.
     */
    @Test
    public void systemBackFromSubScreenReturnsToTheIndexNotTheSurveyTab() {
        SettingsFragment fragment = showSettingsTab();
        ViewGroup list = fragment.requireView().findViewById(R.id.settingsIndexList);
        list.getChildAt(0).performClick();
        fragment.getChildFragmentManager().executePendingTransactions();

        activity.onBackPressed();

        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);
        assertEquals("back must not leave the Settings tab",
                R.id.nav_settings, nav.getSelectedItemId());
        assertEquals("back must pop the sub-screen",
                0, fragment.getChildFragmentManager().getBackStackEntryCount());
    }

    /** A second back, now on the index, falls through to the tab-bar behaviour. */
    @Test
    public void systemBackFromTheIndexReturnsToTheSurveyTab() {
        showSettingsTab();

        activity.onBackPressed();

        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);
        assertEquals(R.id.nav_survey, nav.getSelectedItemId());
    }

    /** A sub-screen must offer a visible way back, not rely on the system gesture alone. */
    @Test
    public void subScreenShowsABackArrowAndItsOwnTitle() {
        SettingsFragment fragment = showSettingsTab();
        ViewGroup list = fragment.requireView().findViewById(R.id.settingsIndexList);
        MaterialToolbar toolbar = fragment.requireView().findViewById(R.id.toolbar);

        assertNull("index has nothing to go back to", toolbar.getNavigationIcon());

        list.getChildAt(0).performClick();
        fragment.getChildFragmentManager().executePendingTransactions();

        assertNotNull("sub-screen must show a back arrow", toolbar.getNavigationIcon());
        assertEquals("toolbar must name the section you are in",
                "Capture", toolbar.getTitle().toString());
    }

    /** The toolbar's navigation button, found by the description a screen reader would read. */
    private static View navigationButton(MaterialToolbar toolbar) {
        for (int i = 0; i < toolbar.getChildCount(); i++) {
            View child = toolbar.getChildAt(i);
            if ("Back".contentEquals(
                    child.getContentDescription() == null ? "" : child.getContentDescription())) {
                return child;
            }
        }
        throw new AssertionError("toolbar has no navigation button");
    }

    /** Tapping that arrow does the same thing as system back. */
    @Test
    public void backArrowReturnsToTheIndex() {
        SettingsFragment fragment = showSettingsTab();
        ViewGroup list = fragment.requireView().findViewById(R.id.settingsIndexList);
        MaterialToolbar toolbar = fragment.requireView().findViewById(R.id.toolbar);
        list.getChildAt(0).performClick();
        fragment.getChildFragmentManager().executePendingTransactions();

        navigationButton(toolbar).performClick();
        fragment.getChildFragmentManager().executePendingTransactions();

        assertEquals(0, fragment.getChildFragmentManager().getBackStackEntryCount());
        assertNull(toolbar.getNavigationIcon());
        assertEquals("Settings", toolbar.getTitle().toString());
    }
}
