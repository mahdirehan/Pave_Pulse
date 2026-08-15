package com.example.vianovaandroid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.Manifest;
import android.app.Application;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;

import com.example.vianovaandroid.ui.history.HistoryFragment;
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
public class HistoryFragmentTest {

    @Before
    public void grantRequiredPermissions() {
        Application app = ApplicationProvider.getApplicationContext();
        Shadows.shadowOf(app).grantPermissions(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.CAMERA);
    }

    private HistoryFragment showHistoryTab() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        BottomNavigationView nav = activity.findViewById(R.id.bottomNavigation);
        nav.setSelectedItemId(R.id.nav_history);
        return (HistoryFragment) activity.getSupportFragmentManager()
                .findFragmentByTag("history");
    }

    @Test
    public void recyclerViewIsAttachedWithAnAdapter() {
        HistoryFragment fragment = showHistoryTab();
        RecyclerView list = fragment.requireView().findViewById(R.id.surveyRecyclerView);

        assertNotNull("history must own a RecyclerView", list);
        assertNotNull("adapter must be set in onViewCreated", list.getAdapter());
        assertNotNull("layout manager must be set", list.getLayoutManager());
    }

    @Test
    public void emptyStateIsShownWhenThereAreNoSurveys() {
        HistoryFragment fragment = showHistoryTab();
        View empty = fragment.requireView().findViewById(R.id.noSurveysText);
        RecyclerView list = fragment.requireView().findViewById(R.id.surveyRecyclerView);

        assertEquals(0, list.getAdapter().getItemCount());
        assertEquals(View.VISIBLE, empty.getVisibility());
    }

    @Test
    public void emptyStateInvitesActionRatherThanReportingAbsence() {
        HistoryFragment fragment = showHistoryTab();
        TextView empty = fragment.requireView().findViewById(R.id.noSurveysText);

        String text = empty.getText().toString();
        assertEquals("No surveys yet. Your recorded drives will appear here.", text);
    }
}
