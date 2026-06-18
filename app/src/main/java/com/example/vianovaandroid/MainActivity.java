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
                // Navigate back to home
                getSupportFragmentManager().popBackStack();
                Toast.makeText(this, "Survey saved successfully", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("Discard", (dialog, which) -> {
                getSupportFragmentManager().popBackStack();
                Toast.makeText(this, "Survey discarded", Toast.LENGTH_SHORT).show();
            })
            .setCancelable(false)
            .show();
    }

    private void saveSurvey(SurveyManager.SurveyResult result) {
        databaseExecutor.execute(() -> {
            try {
                // 1. Save to Room Database (Legacy/Backup)
                Survey survey = new Survey();
                survey.id = result.surveyId; // Use the ID from SurveyManager
                survey.name = result.surveyName;
                long startTimeMs = System.currentTimeMillis() - result.duration * 1000;
                survey.startTime = new Date(startTimeMs);
                survey.endTime = new Date();
                survey.isCompleted = false; // Not uploaded yet
                survey.distance = result.distance;
                survey.averageSpeed = result.avgSpeed;
                
                try {
                    SurveyDatabase.getInstance(this).surveyDao().insert(survey);
                    Log.d(TAG, "Survey saved to database: " + survey.id);
                } catch (android.database.sqlite.SQLiteConstraintException e) {
                    Log.w(TAG, "Survey already exists in database: " + survey.id);
                }

                // 2. Save to JSON file (Required for SurveyHistoryActivity)
                File surveysDir = new File(getExternalFilesDir(null), "surveys");
                File surveyDir = new File(surveysDir, result.surveyId);
                
                // Ensure directory exists (it might have been created by image capture)
                if (!surveyDir.exists()) {
                    surveyDir.mkdirs();
                }

                // ==================== Root Metadata Construction ====================
                JSONObject metadata = new JSONObject();
                
                // ISO 8601 Date Format
                SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
                isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
                
                // 1. Identity
                metadata.put("surveyId", result.surveyId);
                metadata.put("surveyName", result.surveyName);
                
                // 2. Time
                metadata.put("startTime", isoFormat.format(new Date(startTimeMs)));
                metadata.put("endTime", isoFormat.format(new Date()));
                metadata.put("duration", result.duration);
                
                // 3. Summary Stats
                metadata.put("distanceKm", result.distance);
                metadata.put("dataPoints", result.dataPoints);
                
                // 4. Aggregates
                metadata.put("averageSpeedKmh", result.avgSpeed);
                // Calculate maxSpeed from intervals if not available in result (adding simple fallback)
                float maxSpeed = 0f;
                for (SurveyManager.IntervalSegment seg : result.intervalSegments) {
                    if (seg.maxSpeed > maxSpeed) maxSpeed = seg.maxSpeed;
                }
                metadata.put("maxSpeedKmh", maxSpeed);
                
                metadata.put("averageVerticalAccelerationMss", result.avgIRI); // Mapping avgIRI to this field
                metadata.put("averageIRI", result.avgIRI);
                metadata.put("maxIRI", result.maxIRI);
                
                // ==================== Video Metadata ====================
                // Include video info if a video was successfully recorded
                if (result.hasVideo()) {
                    metadata.put("videoPath", result.videoFilePath);
                    metadata.put("videoDurationMs", result.videoDurationMs);
                    metadata.put("videoSizeBytes", result.videoSizeBytes);
                    Log.d(TAG, "Video metadata added: " + result.videoFilePath);
                }

                // ==================== Interval Segments Construction ====================
                JSONArray intervalsArray = new JSONArray();
                for (SurveyManager.IntervalSegment segment : result.intervalSegments) {
                    JSONObject intervalObj = new JSONObject();
                    
                    // 1. Time
                    intervalObj.put("startTime", isoFormat.format(new Date(segment.startTime)));
                    intervalObj.put("endTime", isoFormat.format(new Date(segment.endTime)));
                    
                    // 2. Location
                    intervalObj.put("startLatitude", segment.startLatitude);
                    intervalObj.put("startLongitude", segment.startLongitude);
                    intervalObj.put("endLatitude", segment.endLatitude);
                    intervalObj.put("endLongitude", segment.endLongitude);
                    // Convert meters to Kilometers for consistency with root distance
                    intervalObj.put("totalDistanceKm", segment.totalDistance / 1000.0);
                    
                    // 3. Speed
                    intervalObj.put("averageSpeedKmh", segment.averageSpeed);
                    intervalObj.put("maxSpeedKmh", segment.maxSpeed);
                    
                    // 4. Acceleration
                    intervalObj.put("averageVerticalAccelerationMss", segment.averageVerticalAcceleration);
                    intervalObj.put("maxVerticalAccelerationMss", segment.maxVerticalAcceleration);
                    intervalObj.put("averageHorizontalAccelerationMss", segment.averageHorizontalAcceleration);
                    intervalObj.put("maxHorizontalAccelerationMss", segment.maxHorizontalAcceleration);
                    
                    // 5. IRI
                    intervalObj.put("averageIRI", segment.averageIRI);
                    intervalObj.put("maxIRI", segment.maxIRI);
                    
                    // 6. Raw Data Arrays
                    // GPS Path [[lat, lng], ...]
                    JSONArray gpsPathArr = new JSONArray();
                    for (List<Double> point : segment.gpsPath) {
                        JSONArray pointArr = new JSONArray();
                        pointArr.put(point.get(0)); // Lat
                        pointArr.put(point.get(1)); // Lng
                        gpsPathArr.put(pointArr);
                    }
                    intervalObj.put("gpsPath", gpsPathArr);
                    
                    // Speeds
                    JSONArray speedsArr = new JSONArray();
                    for (Float speed : segment.speeds) {
                        speedsArr.put(speed);
                    }
                    intervalObj.put("speeds", speedsArr);
                    
                    // Vertical Accelerations
                    JSONArray vertAccelArr = new JSONArray();
                    for (Float accel : segment.verticalAccelerations) {
                        vertAccelArr.put(accel);
                    }
                    intervalObj.put("verticalAccelerations", vertAccelArr);
                    
                    // IRI Values
                    JSONArray iriArr = new JSONArray();
                    for (Float iri : segment.iriValues) {
                        iriArr.put(iri);
                    }
                    intervalObj.put("iriValues", iriArr);
                    
                    intervalsArray.put(intervalObj);
                }
                
                metadata.put("intervals", intervalsArray);
                
                // ==================== IRI Readings with GPS Coordinates ====================
                // Each entry represents a ~1 second IRI window with its GPS position
                JSONArray iriReadingsArr = new JSONArray();
                for (SurveyManager.IRISegment reading : result.iriReadings) {
                    JSONObject iriObj = new JSONObject();
                    iriObj.put("id", reading.id);
                    iriObj.put("timestamp", isoFormat.format(new Date(reading.timestamp)));
                    iriObj.put("latitude", reading.latitude);
                    iriObj.put("longitude", reading.longitude);
                    iriObj.put("eIRI", reading.eIRI);
                    iriObj.put("distanceKm", reading.distanceKm);
                    iriReadingsArr.put(iriObj);
                }
                metadata.put("iriReadings", iriReadingsArr);
                
                Log.d(TAG, "IRI readings with GPS: " + iriReadingsArr.length() + " entries");

                File metadataFile = new File(surveyDir, "metadata.json");
                try (FileOutputStream fos = new FileOutputStream(metadataFile);
                     OutputStreamWriter writer = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
                    writer.write(metadata.toString(4)); // Indent with 4 spaces
                    writer.flush();
                }
                
                Log.d(TAG, "Survey metadata saved to JSON: " + metadataFile.getAbsolutePath());

                // Save road sign detections to a sidecar JSON. Skipped silently
                // if detection was disabled or no signs were seen during the survey.
                saveDetectionsJson(surveyDir,
                        SurveyManager.getInstance(this).getDetectionLog());

                // Generate KML
                generateKml(result, surveyDir);

                // Bake detection overlays into the recorded mp4 in the background.
                // The worker is a no-op when there's no video or no detections.
                scheduleVideoOverlayProcessing(result.surveyId, result.surveyName);

            } catch (Exception e) {
                Log.e(TAG, "Error saving survey", e);
                runOnUiThread(() -> 
                    Toast.makeText(this, "Error saving survey data", Toast.LENGTH_SHORT).show()
                );
            }
        });
    }

    /**
     * Enqueue a {@link VideoOverlayWorker} to burn detection boxes + labels into
     * the survey's mp4. Runs asynchronously after the survey is saved so the
     * user can navigate away immediately; processing typically takes seconds
     * to tens of seconds depending on video length and device.
     *
     * <p>Uses {@link ExistingWorkPolicy#KEEP} so accidentally enqueuing twice
     * for the same survey is a no-op rather than a double-encode.
     */
    private void scheduleVideoOverlayProcessing(@NonNull String surveyId,
                                                @androidx.annotation.Nullable String surveyName) {
        Data input = new Data.Builder()
                .putString(VideoOverlayWorker.KEY_SURVEY_ID, surveyId)
                .putString(VideoOverlayWorker.KEY_SURVEY_NAME, surveyName)
                .build();

        OneTimeWorkRequest req = new OneTimeWorkRequest.Builder(VideoOverlayWorker.class)
                .setInputData(input)
                .addTag("video_overlay")
                .addTag(surveyId)
                .build();

        WorkManager.getInstance(getApplicationContext())
                .enqueueUniqueWork(
                        "video_overlay_" + surveyId,
                        ExistingWorkPolicy.KEEP,
                        req);
        Log.d(TAG, "Enqueued video overlay worker for survey " + surveyId);
    }

    /**
     * Persist the in-memory detection log to {@code <surveyDir>/detections.json}.
     * Pretty-printed Gson output keeps the file human-readable and easy to diff.
     * No-ops when the log is empty (detection disabled or nothing seen).
     */
    private void saveDetectionsJson(File surveyDir, List<DetectionMetadata> detections) {
        if (detections == null || detections.isEmpty()) {
            Log.d(TAG, "No detections to save (log empty)");
            return;
        }
        try {
            File detectionsFile = new File(surveyDir, "detections.json");
            Gson gson = new GsonBuilder().setPrettyPrinting().create();
            try (FileOutputStream fos = new FileOutputStream(detectionsFile);
                 OutputStreamWriter writer = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
                gson.toJson(detections, writer);
                writer.flush();
            }
            Log.d(TAG, "Saved " + detections.size() + " detections to "
                    + detectionsFile.getAbsolutePath());
        } catch (Exception e) {
            Log.e(TAG, "Failed to save detections.json", e);
        }
    }

    private void generateKml(SurveyManager.SurveyResult result, File surveyDir) {
        try {
            StringBuilder kml = new StringBuilder();
            kml.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
            kml.append("<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n");
            kml.append("  <Document>\n");
            kml.append("    <name>").append(result.surveyName).append("</name>\n");
            kml.append("    <Placemark>\n");
            kml.append("      <LineString>\n");
            kml.append("        <coordinates>");
            
            for (android.location.Location loc : result.locationPoints) {
                kml.append(loc.getLongitude()).append(",")
                   .append(loc.getLatitude()).append(",")
                   .append(loc.getAltitude()).append(" ");
            }
            
            kml.append("</coordinates>\n");
            kml.append("      </LineString>\n");
            kml.append("    </Placemark>\n");
            kml.append("  </Document>\n");
            kml.append("</kml>");
            
            File kmlFile = new File(surveyDir, result.surveyId + ".kml");
            try (FileOutputStream fos = new FileOutputStream(kmlFile);
                 OutputStreamWriter writer = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
                writer.write(kml.toString());
            }
            
            Log.d(TAG, "Survey KML saved: " + kmlFile.getAbsolutePath());
            
        } catch (Exception e) {
            Log.e(TAG, "Error generating KML", e);
        }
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

