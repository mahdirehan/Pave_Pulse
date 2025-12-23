package com.example.vianovaandroid;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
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
import com.example.vianovaandroid.survey.SurveyManager;
import com.example.vianovaandroid.ui.home.HomeFragment;
import com.example.vianovaandroid.ui.survey.ActiveSurveyFragment;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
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
    
    private static final String[] REQUIRED_PERMISSIONS = {
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.CAMERA,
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
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
                    }
            
            if (allGranted) {
                showHomeFragment();
            } else {
                showPermissionDeniedDialog();
            }
        }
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
                Survey survey = new Survey();
                survey.id = UUID.randomUUID().toString();
                survey.name = result.surveyName;
                survey.startTime = new Date(System.currentTimeMillis() - result.duration * 1000);
                survey.endTime = new Date();
                survey.isCompleted = false; // Not uploaded yet
                survey.distance = result.distance;
                survey.averageSpeed = result.avgSpeed;
                
                SurveyDatabase.getInstance(this).surveyDao().insert(survey);
                
                Log.d(TAG, "Survey saved to database: " + survey.id);
        } catch (Exception e) {
                Log.e(TAG, "Error saving survey", e);
                runOnUiThread(() -> 
                    Toast.makeText(this, "Error saving survey", Toast.LENGTH_SHORT).show()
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
                        getSupportFragmentManager().popBackStack();
                        showHomeFragment();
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

