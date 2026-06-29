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
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;

import com.example.vianovaandroid.data.Survey;
import com.example.vianovaandroid.data.SurveyDatabase;
import com.example.vianovaandroid.detection.DetectionMetadata;
import com.example.vianovaandroid.survey.SurveyManager;
import com.example.vianovaandroid.survey.SurveyPersistence;
import com.example.vianovaandroid.ui.home.HomeFragment;
import com.example.vianovaandroid.ui.survey.ActiveSurveyFragment;
import com.example.vianovaandroid.worker.VideoOverlayWorker;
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
 * MainActivityNew - Fragment-based main activity for Paveagent.
 * Hosts HomeFragment, ActiveSurveyFragment, and other screens.
 * Matches the React App navigation pattern.
 */
public class MainActivity extends AppCompatActivity 
        implements HomeFragment.HomeNavigationListener, 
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

    // UI Elements
    private PreviewView globalCameraPreview;

    // Current fragment tracking
    private Fragment currentFragment;
    private String currentFragmentTag;

    // Database executor
    private ExecutorService databaseExecutor;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Initialize views
        globalCameraPreview = findViewById(R.id.globalCameraPreview);
        
        // Initialize database executor
        databaseExecutor = Executors.newSingleThreadExecutor();
        
        // Check permissions
        if (hasPermissions()) {
            showHomeFragment();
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
                showHomeFragment();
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

    private void showFragment(Fragment fragment, String tag, boolean addToBackStack) {
        FragmentTransaction transaction = getSupportFragmentManager().beginTransaction();
        
        // Animation
        transaction.setCustomAnimations(
            android.R.anim.fade_in,
            android.R.anim.fade_out,
            android.R.anim.fade_in,
            android.R.anim.fade_out
        );
        
        transaction.replace(R.id.fragmentContainer, fragment, tag);
        
        if (addToBackStack) {
            transaction.addToBackStack(tag);
                    }
        
        transaction.commit();
        
        currentFragment = fragment;
        currentFragmentTag = tag;
    }

    private void showHomeFragment() {
        HomeFragment homeFragment = HomeFragment.newInstance();
        homeFragment.setNavigationListener(this);
        showFragment(homeFragment, "home", false);
                
        // Hide camera preview
        globalCameraPreview.setVisibility(View.GONE);
    }

    private void showActiveSurveyFragment(String surveyName) {
        ActiveSurveyFragment surveyFragment = ActiveSurveyFragment.newInstance(surveyName, "IRI");
        surveyFragment.setListener(this);
        showFragment(surveyFragment, "active_survey", true);
        
        // Camera preview is handled by the fragment itself
    }

    // ==================== HomeFragment.HomeNavigationListener ====================

    @Override
    public void onStartSurveyClicked(String surveyName) {
        Log.d(TAG, "Starting survey: " + surveyName);
        showActiveSurveyFragment(surveyName);
    }

    @Override
    public void onViewSurveysClicked() {
        // Navigate to Survey History
        Intent intent = new Intent(this, SurveyHistoryActivity.class);
            startActivity(intent);
    }

    @Override
    public void onNavigationItemSelected(int itemId) {
        if (itemId == R.id.nav_home) {
            // Already on home
        } else if (itemId == R.id.nav_uploads) {
            // Navigate to uploads/survey history
        Intent intent = new Intent(this, SurveyHistoryActivity.class);
        startActivity(intent);
        } else if (itemId == R.id.nav_settings) {
            // Navigate to settings
            Intent intent = new Intent(this, SettingsActivity.class);
                startActivity(intent);
        }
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
        getSupportFragmentManager().popBackStack();
        showHomeFragment();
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
                getSupportFragmentManager().popBackStack();
                showHomeFragment();
                Toast.makeText(this, "Survey saved successfully", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("Discard", (dialog, which) -> {
                SurveyPersistence.discardSurvey(this, result.surveyId);
                getSupportFragmentManager().popBackStack();
                showHomeFragment();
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
        if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
            // If recording, confirm before going back
            if (currentFragment instanceof ActiveSurveyFragment) {
                new AlertDialog.Builder(this)
                    .setTitle("Stop Recording?")
                    .setMessage("Are you sure you want to stop the current survey?")
                    .setPositiveButton("Stop", (dialog, which) -> {
                        SurveyManager.getInstance(this).stopSurvey();
                    })
                    .setNegativeButton("Continue Recording", null)
                    .show();
        } else {
                getSupportFragmentManager().popBackStack();
            }
                    } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (databaseExecutor != null) {
            databaseExecutor.shutdown();
            }
    }
}

