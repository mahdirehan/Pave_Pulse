package com.example.vianovaandroid;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.example.vianovaandroid.data.Survey;
import com.example.vianovaandroid.data.SurveyDatabase;
import com.example.vianovaandroid.detection.DetectionMetadata;
import com.example.vianovaandroid.survey.SurveyManager;
import com.example.vianovaandroid.survey.SurveyPersistence;
import com.example.vianovaandroid.ui.history.HistoryFragment;
import com.example.vianovaandroid.ui.settings.SettingsFragment;
import com.example.vianovaandroid.ui.survey.ActiveSurveyFragment;
import com.example.vianovaandroid.ui.survey.SurveyFragment;
import com.example.vianovaandroid.worker.VideoOverlayWorker;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fragment-based main activity for Paveagent.
 *
 * Owns the persistent bottom navigation bar and hosts the three tab fragments —
 * Survey, History, Settings — swapped with show/hide so each tab keeps its state
 * and scroll position. ActiveSurveyFragment is stacked full-screen on top with the
 * bar hidden: there is nowhere else to go mid-drive.
 */
public class MainActivity extends AppCompatActivity
        implements SurveyFragment.SurveyNavigationListener,
                   ActiveSurveyFragment.ActiveSurveyListener {

    private static final String TAG = "MainActivity";
    private static final int PERMISSIONS_REQUEST_CODE = 1234;

    /** Hard-required: app cannot function without these. */
    private static final String[] REQUIRED_PERMISSIONS = {
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.CAMERA
    };

    /**
     * Soft-required: requested at the same time as hard-required perms, but the app
     * degrades gracefully when these are denied.
     * <ul>
     *   <li>RECORD_AUDIO denied -> video records without audio
     *   <li>POST_NOTIFICATIONS denied -> low-storage alerts fall back to Toast
     * </ul>
     */
    private static final String[] OPTIONAL_PERMISSIONS_TIRAMISU = {
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.POST_NOTIFICATIONS
    };

    private static final String[] OPTIONAL_PERMISSIONS_PRE_TIRAMISU = {
        Manifest.permission.RECORD_AUDIO
    };

    private static final String TAG_SURVEY = "survey";
    private static final String TAG_HISTORY = "history";
    private static final String TAG_SETTINGS = "settings";
    private static final String TAG_ACTIVE = "active_survey";

    private BottomNavigationView bottomNavigation;
    private Fragment surveyFragment;
    private Fragment historyFragment;
    private Fragment settingsFragment;
    private Fragment activeTabFragment;

    // Database executor
    private ExecutorService databaseExecutor;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bottomNavigation = findViewById(R.id.bottomNavigation);
        bottomNavigation.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_survey) {
                showTab(surveyFragment);
            } else if (id == R.id.nav_history) {
                showTab(historyFragment);
            } else if (id == R.id.nav_settings) {
                showTab(settingsFragment);
            }
            return true;
        });

        databaseExecutor = Executors.newSingleThreadExecutor();

        if (hasPermissions()) {
            setUpTabs();
        } else {
            requestPermissions();
        }
    }

    // ==================== Permission Handling ====================

    private boolean hasPermissions() {
        for (String permission : REQUIRED_PERMISSIONS) {
            if (ContextCompat.checkSelfPermission(this, permission)
                    != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    private void requestPermissions() {
        List<String> permissionsToRequest = new ArrayList<>();
        for (String permission : REQUIRED_PERMISSIONS) {
            if (ContextCompat.checkSelfPermission(this, permission)
                    != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(permission);
            }
        }

        String[] optional = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? OPTIONAL_PERMISSIONS_TIRAMISU
                : OPTIONAL_PERMISSIONS_PRE_TIRAMISU;
        for (String permission : optional) {
            if (ContextCompat.checkSelfPermission(this, permission)
                    != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(permission);
            }
        }

        if (!permissionsToRequest.isEmpty()) {
            ActivityCompat.requestPermissions(this,
                permissionsToRequest.toArray(new String[0]),
                PERMISSIONS_REQUEST_CODE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                          @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == PERMISSIONS_REQUEST_CODE) {
            // Only hard-required permissions can block the app. Optional ones (RECORD_AUDIO,
            // POST_NOTIFICATIONS) are best-effort - the survey simply degrades when they're denied.
            boolean hardRequiredGranted = true;
            for (int i = 0; i < permissions.length; i++) {
                if (!isHardRequired(permissions[i])) continue;
                if (grantResults[i] != PackageManager.PERMISSION_GRANTED) {
                    hardRequiredGranted = false;
                    break;
                }
            }

            for (int i = 0; i < permissions.length; i++) {
                if (isHardRequired(permissions[i])) continue;
                if (grantResults[i] != PackageManager.PERMISSION_GRANTED) {
                    Log.i(TAG, "Optional permission denied: " + permissions[i]
                            + " (feature will degrade gracefully)");
                }
            }

            if (hardRequiredGranted) {
                setUpTabs();
            } else {
                showPermissionDeniedDialog();
            }
        }
    }

    private static boolean isHardRequired(String permission) {
        for (String p : REQUIRED_PERMISSIONS) {
            if (p.equals(permission)) return true;
        }
        return false;
    }

    private void showPermissionDeniedDialog() {
        new AlertDialog.Builder(this)
            .setTitle("Permissions Required")
            .setMessage("This app requires location and camera permissions to function properly. Please grant them to continue.")
            .setPositiveButton("Grant", (dialog, which) -> requestPermissions())
            .setNegativeButton("Exit", (dialog, which) -> finish())
            .setCancelable(false)
            .show();
    }

    // ==================== Fragment Navigation ====================

    /** Builds the three tab fragments once and shows Survey. Idempotent. */
    private void setUpTabs() {
        FragmentManager fm = getSupportFragmentManager();
        if (fm.findFragmentByTag(TAG_SURVEY) != null) {
            return;
        }

        SurveyFragment survey = SurveyFragment.newInstance();
        survey.setNavigationListener(this);
        surveyFragment = survey;
        historyFragment = HistoryFragment.newInstance();
        settingsFragment = SettingsFragment.newInstance();

        fm.beginTransaction()
                .add(R.id.fragmentContainer, settingsFragment, TAG_SETTINGS).hide(settingsFragment)
                .add(R.id.fragmentContainer, historyFragment, TAG_HISTORY).hide(historyFragment)
                .add(R.id.fragmentContainer, surveyFragment, TAG_SURVEY)
                .commitNow();

        activeTabFragment = surveyFragment;
        bottomNavigation.setSelectedItemId(R.id.nav_survey);
    }

    /** Switches tabs with show/hide so scroll position and state survive. */
    private void showTab(Fragment target) {
        if (target == null || target == activeTabFragment) {
            return;
        }
        getSupportFragmentManager().beginTransaction()
                .hide(activeTabFragment)
                .show(target)
                .commitNow();
        activeTabFragment = target;
    }

    /** Programmatic tab selection. Used by SurveyFragment's "View surveys" button. */
    public void selectTab(int menuItemId) {
        bottomNavigation.setSelectedItemId(menuItemId);
    }

    /** Full-screen survey. The bar is hidden — there is nowhere else to go mid-drive. */
    public void showActiveSurvey(String surveyName) {
        ActiveSurveyFragment fragment = ActiveSurveyFragment.newInstance(surveyName, "IRI");
        fragment.setListener(this);
        bottomNavigation.setVisibility(View.GONE);
        getSupportFragmentManager().beginTransaction()
                .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out,
                        android.R.anim.fade_in, android.R.anim.fade_out)
                .add(R.id.fragmentContainer, fragment, TAG_ACTIVE)
                .addToBackStack(TAG_ACTIVE)
                .commit();
    }

    /** Tears down the active survey and restores the bar. */
    private void dismissActiveSurvey() {
        getSupportFragmentManager().popBackStackImmediate();
        bottomNavigation.setVisibility(View.VISIBLE);
    }

    private Fragment activeSurveyFragment() {
        return getSupportFragmentManager().findFragmentByTag(TAG_ACTIVE);
    }

    // ==================== SurveyFragment.SurveyNavigationListener ====================

    @Override
    public void onStartSurveyClicked(String surveyName) {
        Log.d(TAG, "Starting survey: " + surveyName);
        showActiveSurvey(surveyName);
    }

    // ==================== ActiveSurveyFragment.ActiveSurveyListener ====================

            @Override
    public void onSurveyComplete(SurveyManager.SurveyResult result) {
        Log.d(TAG, "Survey complete: " + result.surveyName);
        
        // Show completion dialog
        showSurveyCompletionDialog(result);
    }

            @Override
    public void onSurveyCancelled() {
        Log.d(TAG, "Survey cancelled");
        dismissActiveSurvey();
    }

    private void showSurveyCompletionDialog(SurveyManager.SurveyResult result) {
        String message = String.format(
            "Survey recorded successfully!\n\n" +
            "Duration: %d min %d sec\n" +
            "Distance: %.2f km\n" +
            "Avg IRI: %.2f\n" +
            "Max IRI: %.2f\n" +
            "Data Points: %d",
            result.duration / 60, result.duration % 60,
            result.distance,
            result.avgIRI,
            result.maxIRI,
            result.dataPoints
        );

        new AlertDialog.Builder(this)
            .setTitle("Survey Complete")
            .setMessage(message)
            .setPositiveButton("Save & Upload Later", (dialog, which) -> {
                saveSurvey(result);
                dismissActiveSurvey();
                Toast.makeText(this, "Survey saved successfully", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("Discard", (dialog, which) -> {
                SurveyPersistence.discardSurvey(this, result.surveyId);
                dismissActiveSurvey();
                Toast.makeText(this, "Survey discarded", Toast.LENGTH_SHORT).show();
            })
            .setCancelable(false)
            .show();
    }

    private void saveSurvey(SurveyManager.SurveyResult result) {
        databaseExecutor.execute(() -> {
            try {
                SurveyPersistence.saveFromResult(
                        this, result, SurveyPersistence.SaveMode.COMPLETED);
            } catch (Exception e) {
                Log.e(TAG, "Error saving survey", e);
                runOnUiThread(() ->
                    Toast.makeText(this, "Error saving survey data", Toast.LENGTH_SHORT).show()
                );
            }
        });
    }

    // ==================== Lifecycle ====================

    @Override
    public void onBackPressed() {
        if (activeSurveyFragment() != null) {
            new AlertDialog.Builder(this)
                .setTitle("Stop survey?")
                .setMessage("The drive so far will be saved.")
                .setPositiveButton("Stop survey",
                        (dialog, which) -> SurveyManager.getInstance(this).stopSurvey())
                .setNegativeButton("Keep recording", null)
                .show();
            return;
        }
        // A Settings sub-screen owns the press before the tab bar does, otherwise back
        // from a sub-screen would jump to the Survey tab instead of the index.
        if (settingsFragment instanceof SettingsFragment
                && settingsFragment.isVisible()
                && ((SettingsFragment) settingsFragment).onBackPressed()) {
            return;
        }
        // Back from History or Settings returns to Survey rather than leaving the app —
        // the behaviour a tab bar implies.
        if (bottomNavigation.getSelectedItemId() != R.id.nav_survey) {
            bottomNavigation.setSelectedItemId(R.id.nav_survey);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (databaseExecutor != null) {
            databaseExecutor.shutdown();
            }
    }
}

