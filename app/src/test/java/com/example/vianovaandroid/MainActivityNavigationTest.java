package com.example.vianovaandroid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.view.View;

import androidx.fragment.app.Fragment;
import androidx.test.core.app.ApplicationProvider;

import com.example.vianovaandroid.ui.history.HistoryFragment;
import com.example.vianovaandroid.ui.settings.SettingsFragment;
import com.example.vianovaandroid.ui.survey.SurveyFragment;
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
public class MainActivityNavigationTest {

    @Before
    public void grantRequiredPermissions() {
        Application app = ApplicationProvider.getApplicationContext();
        Shadows.shadowOf(app).grantPermissions(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.CAMERA);
    }

    private MainActivity launch() {
        return Robolectric.buildActivity(MainActivity.class).setup().get();
    }

    private Fragment visibleFragment(MainActivity activity) {
        for (Fragment f : activity.getSupportFragmentManager().getFragments()) {
            if (f.isVisible()) return f;
        }
        return null;
    }

    @Test
    public void opensOnSurveyTab() {
        MainActivity activity = launch();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);
        assertEquals(R.id.nav_survey, nav.getSelectedItemId());
        assertTrue(visibleFragment(activity) instanceof SurveyFragment);
    }

    @Test
    public void historyTabShowsHistoryFragmentAndKeepsTheBar() {
        MainActivity activity = launch();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);

        nav.setSelectedItemId(R.id.nav_history);

        assertTrue(visibleFragment(activity) instanceof HistoryFragment);
        assertEquals(R.id.nav_history, nav.getSelectedItemId());
        assertEquals("bar must stay visible on every tab",
                View.VISIBLE, nav.getVisibility());
    }

    @Test
    public void settingsTabShowsSettingsFragment() {
        MainActivity activity = launch();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);

        nav.setSelectedItemId(R.id.nav_settings);

        assertTrue(visibleFragment(activity) instanceof SettingsFragment);
        assertEquals(R.id.nav_settings, nav.getSelectedItemId());
    }

    @Test
    public void fragmentsAreReusedNotRecreatedAcrossTabSwitches() {
        MainActivity activity = launch();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);

        nav.setSelectedItemId(R.id.nav_history);
        Fragment first = visibleFragment(activity);

        nav.setSelectedItemId(R.id.nav_survey);
        nav.setSelectedItemId(R.id.nav_history);
        Fragment second = visibleFragment(activity);

        assertTrue("show/hide must preserve the instance, not replace it", first == second);
    }

    @Test
    public void barIsHiddenDuringActiveSurvey() {
        MainActivity activity = launch();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);

        activity.showActiveSurvey("Ring Rd North");

        assertEquals(View.GONE, nav.getVisibility());
    }
}
