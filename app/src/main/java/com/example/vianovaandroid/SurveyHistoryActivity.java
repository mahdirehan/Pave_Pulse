package com.example.vianovaandroid;

import android.Manifest;
import android.app.ProgressDialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.work.Data;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.example.vianovaandroid.data.GpsPoint;
import com.example.vianovaandroid.data.SupabaseClient;
import com.example.vianovaandroid.data.SurveyData;
import com.example.vianovaandroid.worker.DetectionCsvWorker;
import com.example.vianovaandroid.worker.ImageZipWorker;
import com.example.vianovaandroid.worker.VideoZipWorker;
import com.google.android.gms.maps.model.LatLng;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public class SurveyHistoryActivity extends AppCompatActivity {
    private static final String TAG = "SurveyHistoryActivity";
    private RecyclerView recyclerView;
    private SurveyAdapter adapter;
    private List<SurveyData> surveys;
    private TextView noSurveysText;
    private SupabaseClient supabaseClient;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_survey_history);

        // Setup toolbar
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        getSupportActionBar().setTitle("Survey History");

        // Initialize views
        recyclerView = findViewById(R.id.surveyRecyclerView);
        noSurveysText = findViewById(R.id.noSurveysText);
        
        // Initialize SupabaseClient
        supabaseClient = new SupabaseClient(this);
        
        // Initialize surveys list
        surveys = new ArrayList<>();
        
        // Setup RecyclerView
        setupRecyclerView();
        
        // Load saved surveys
        loadSavedSurveys();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.survey_history_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        } else if (item.getItemId() == R.id.action_clear_all) {
            showClearAllConfirmationDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showClearAllConfirmationDialog() {
        new AlertDialog.Builder(this)
            .setTitle("Clear All Surveys")
            .setMessage("Are you sure you want to delete all surveys? This action cannot be undone.")
            .setPositiveButton("Clear All", (dialog, which) -> clearAllSurveys())
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void clearAllSurveys() {
        File surveysDir = new File(getExternalFilesDir(null), "surveys");
        if (surveysDir.exists()) {
            deleteRecursive(surveysDir);
            // Recreate the surveys directory
            surveysDir.mkdirs();
        }
        surveys.clear();
        adapter.notifyDataSetChanged();
        updateEmptyState();
        Toast.makeText(this, "All surveys cleared", Toast.LENGTH_SHORT).show();
    }

    private void deleteSurvey(SurveyData survey) {
        try {
            File surveysDir = new File(getExternalFilesDir(null), "surveys");
            File surveyDir = new File(surveysDir, survey.getSurveyId());
            if (surveyDir.exists()) {
                deleteRecursive(surveyDir);
            }
            Toast.makeText(this, "Survey deleted", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e(TAG, "Error deleting survey: " + e.getMessage());
            Toast.makeText(this, "Error deleting survey", Toast.LENGTH_SHORT).show();
        }
    }

    private void deleteRecursive(File fileOrDirectory) {
        if (fileOrDirectory.isDirectory()) {
            File[] files = fileOrDirectory.listFiles();
            if (files != null) {
                for (File child : files) {
                    deleteRecursive(child);
                }
            }
        }
        fileOrDirectory.delete();
    }

    private void setupRecyclerView() {
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        adapter = new SurveyAdapter(surveys);
        recyclerView.setAdapter(adapter);

        // Add swipe to delete functionality
        ItemTouchHelper.SimpleCallback swipeCallback = new ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, @NonNull RecyclerView.ViewHolder target) {
                return false;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                int position = viewHolder.getAdapterPosition();
                SurveyData surveyToDelete = surveys.get(position);
                
                // Show confirmation dialog
                new AlertDialog.Builder(SurveyHistoryActivity.this)
                    .setTitle("Delete Survey")
                    .setMessage("Are you sure you want to delete this survey?")
                    .setPositiveButton("Delete", (dialog, which) -> {
                        deleteSurvey(surveyToDelete);
                        surveys.remove(position);
                        adapter.notifyItemRemoved(position);
                        updateEmptyState();
                    })
                    .setNegativeButton("Cancel", (dialog, which) -> {
                        // Restore the item if user cancels
                        adapter.notifyItemChanged(position);
                    })
                    .show();
            }
        };

        new ItemTouchHelper(swipeCallback).attachToRecyclerView(recyclerView);
    }

    private void loadSavedSurveys() {
        try {
            File surveysDir = new File(getExternalFilesDir(null), "surveys");
            Log.d(TAG, "Loading surveys from: " + surveysDir.getAbsolutePath());
            
            if (!surveysDir.exists() || !surveysDir.isDirectory()) {
                Log.d(TAG, "Surveys directory does not exist");
                updateEmptyState();
                return;
            }

            // Clear existing surveys
            surveys.clear();

            File[] surveyDirs = surveysDir.listFiles();
            Log.d(TAG, "Found " + (surveyDirs != null ? surveyDirs.length : 0) + " survey directories");
            
            if (surveyDirs == null) {
                Log.d(TAG, "No survey directories found");
                updateEmptyState();
                return;
            }

            for (File surveyDir : surveyDirs) {
                if (surveyDir.isDirectory()) {
                    Log.d(TAG, "Checking survey directory: " + surveyDir.getName());
                    File metadataFile = new File(surveyDir, "metadata.json");
                    if (metadataFile.exists()) {
                        Log.d(TAG, "Found metadata file: " + metadataFile.getAbsolutePath());
                        try {
                            StringBuilder content = new StringBuilder();
                            try (BufferedReader reader = new BufferedReader(new FileReader(metadataFile))) {
                                String line;
                                while ((line = reader.readLine()) != null) {
                                    content.append(line);
                                }
                            }

                            Log.d(TAG, "Parsing metadata for survey: " + surveyDir.getName());
                            JSONObject metadata = new JSONObject(content.toString());
                            
                            SurveyData survey = new SurveyData();
                            survey.setSurveyId(metadata.getString("surveyId"));
                            survey.setSurveyName(metadata.getString("surveyName"));
                            
                            // Parse startTime - handle both string format and long format for backward compatibility
                            String startTimeStr = metadata.getString("startTime");
                            Date startTime = null;

                            // 1. Try ISO 8601 (Current format)
                            try {
                                SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
                                isoFormat.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                                startTime = isoFormat.parse(startTimeStr);
                            } catch (Exception e1) {
                                // 2. Try Long (Legacy)
                                try {
                                    long startTimeMs = Long.parseLong(startTimeStr);
                                    startTime = new Date(startTimeMs);
                                } catch (NumberFormatException e2) {
                                    // 3. Try legacy string format
                                    try {
                                        SimpleDateFormat timeFormat = new SimpleDateFormat("MMM dd, yyyy h:mm:ss a", Locale.US);
                                        startTime = timeFormat.parse(startTimeStr);
                                    } catch (Exception e3) {
                                        Log.e(TAG, "Error parsing startTime: " + startTimeStr);
                                        startTime = new Date(); // Use current time as fallback
                                    }
                                }
                            }
                            survey.setStartTime(startTime);
                            
                            // Parse additional metrics
                            if (metadata.has("distanceKm")) {
                                survey.setTotalDistance(metadata.getDouble("distanceKm"));
                            }
                            
                            // Initialize lists
                            List<GpsPoint> allGpsPoints = new ArrayList<>();
                            List<Float> allSpeeds = new ArrayList<>();
                            List<Float> allVertAccels = new ArrayList<>();
                            List<Float> allHorizAccels = new ArrayList<>();
                            
                            // Parse intervals if available
                            if (metadata.has("intervals")) {
                                JSONArray intervals = metadata.getJSONArray("intervals");
                                for (int i = 0; i < intervals.length(); i++) {
                                    JSONObject interval = intervals.getJSONObject(i);
                                    
                                    // Parse GPS Path
                                    if (interval.has("gpsPath")) {
                                        JSONArray gpsArr = interval.getJSONArray("gpsPath");
                                        for (int j = 0; j < gpsArr.length(); j++) {
                                            JSONArray point = gpsArr.getJSONArray(j);
                                            if (point.length() >= 2) {
                                                // Create GpsPoint (using 0 for altitude/timestamp as they aren't preserved in basic metadata)
                                                // Ideally timestamps could be interpolated from interval start/end
                                                allGpsPoints.add(new GpsPoint(
                                                    point.getDouble(0), // Lat
                                                    point.getDouble(1), // Lng
                                                    0.0,                // Altitude
                                                    0                   // Timestamp
                                                ));
                                            }
                                        }
                                    }
                                    
                                    // Parse Speeds
                                    if (interval.has("speeds")) {
                                        JSONArray speedsArr = interval.getJSONArray("speeds");
                                        for (int j = 0; j < speedsArr.length(); j++) {
                                            allSpeeds.add((float) speedsArr.getDouble(j));
                                        }
                                    }
                                    
                                    // Parse Accelerations
                                    if (interval.has("verticalAccelerations")) {
                                        JSONArray vertArr = interval.getJSONArray("verticalAccelerations");
                                        for (int j = 0; j < vertArr.length(); j++) {
                                            allVertAccels.add((float) vertArr.getDouble(j));
                                        }
                                    }
                                    
                                    // Horizontal accelerations might not be in older files, but check if we add them
                                    // Note: MainActivity saves "verticalAccelerations" but seemingly not "horizontalAccelerations" in the arrays section?
                                    // Checking MainActivity again... it saves "iriValues", "verticalAccelerations", "speeds".
                                    // It does NOT save horizontal accelerations array in the interval object!
                                    // Only average/max stats.
                                }
                            }
                            
                            survey.setGpsPath(allGpsPoints);
                            survey.setSpeeds(allSpeeds);
                            survey.setVerticalAccelerations(allVertAccels);
                            // horizontal accelerations are missing from JSON arrays in MainActivity, so we leave empty or estimated
                            survey.setHorizontalAccelerations(allHorizAccels);

                            // Set Start/End coordinates from GPS path if available
                            if (!allGpsPoints.isEmpty()) {
                                GpsPoint start = allGpsPoints.get(0);
                                survey.setStartLatitude(start.getLatitude());
                                survey.setStartLongitude(start.getLongitude());
                                
                                GpsPoint end = allGpsPoints.get(allGpsPoints.size() - 1);
                                survey.setEndLatitude(end.getLatitude());
                                survey.setEndLongitude(end.getLongitude());
                            } else {
                                // Fallback to interval bounds if gps path parsing failed but bounds exist
                                if (metadata.has("intervals")) {
                                    JSONArray intervals = metadata.getJSONArray("intervals");
                                    if (intervals.length() > 0) {
                                        JSONObject first = intervals.getJSONObject(0);
                                        if (first.has("startLatitude")) survey.setStartLatitude(first.getDouble("startLatitude"));
                                        if (first.has("startLongitude")) survey.setStartLongitude(first.getDouble("startLongitude"));
                                        
                                        JSONObject last = intervals.getJSONObject(intervals.length() - 1);
                                        if (last.has("endLatitude")) survey.setEndLatitude(last.getDouble("endLatitude"));
                                        if (last.has("endLongitude")) survey.setEndLongitude(last.getDouble("endLongitude"));
                                    }
                                }
                            }

                            // Handle field name variations (averageSpeed vs averageSpeedKmh)
                            if (metadata.has("averageSpeed")) {
                                survey.setAverageSpeed((float) metadata.getDouble("averageSpeed"));
                            } else if (metadata.has("averageSpeedKmh")) {
                                survey.setAverageSpeed((float) metadata.getDouble("averageSpeedKmh"));
                            }

                            // Handle field name variations (averageVerticalAcceleration vs averageVerticalAccelerationMss)
                            if (metadata.has("averageVerticalAcceleration")) {
                                survey.setAverageVerticalAcceleration((float) metadata.getDouble("averageVerticalAcceleration"));
                            } else if (metadata.has("averageVerticalAccelerationMss")) {
                                survey.setAverageVerticalAcceleration((float) metadata.getDouble("averageVerticalAccelerationMss"));
                            }
                            
                            // Calculate average horizontal acceleration from intervals if not in root
                            if (metadata.has("intervals")) {
                                JSONArray intervals = metadata.getJSONArray("intervals");
                                double sumHoriz = 0;
                                int count = 0;
                                for (int i = 0; i < intervals.length(); i++) {
                                    JSONObject interval = intervals.getJSONObject(i);
                                    if (interval.has("averageHorizontalAccelerationMss")) {
                                        sumHoriz += interval.getDouble("averageHorizontalAccelerationMss");
                                        count++;
                                    }
                                }
                                if (count > 0) {
                                    survey.setAverageHorizontalAcceleration(sumHoriz / count);
                                }
                            }
                            
                            surveys.add(survey);
                            Log.d(TAG, "Successfully loaded survey: " + survey.getSurveyName() + " (ID: " + survey.getSurveyId() + ")");
                        } catch (Exception e) {
                            Log.e(TAG, "Error loading survey from " + metadataFile.getPath(), e);
                        }
                    }
                }
            }

            // Sort surveys by date (newest first)
            Collections.sort(surveys, (s1, s2) -> s2.getStartTime().compareTo(s1.getStartTime()));
            
            Log.d(TAG, "Loaded " + surveys.size() + " surveys");
            
            // Update UI
            runOnUiThread(() -> {
                updateEmptyState();
                adapter.notifyDataSetChanged();
            });

        } catch (Exception e) {
            Log.e(TAG, "Error loading surveys", e);
            Toast.makeText(this, "Error loading surveys: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void updateEmptyState() {
        if (surveys.isEmpty()) {
            noSurveysText.setVisibility(View.VISIBLE);
            recyclerView.setVisibility(View.GONE);
        } else {
            noSurveysText.setVisibility(View.GONE);
            recyclerView.setVisibility(View.VISIBLE);
        }
    }

    private void downloadKml(SurveyData survey) {
        try {
            File surveysDir = new File(getExternalFilesDir(null), "surveys");
            File surveyDir = new File(surveysDir, survey.getSurveyId());
            File kmlFile = new File(surveyDir, survey.getSurveyId() + ".kml");
            
            if (kmlFile.exists()) {
                // Use FileProvider to create a content URI
                Uri fileUri = FileProvider.getUriForFile(
                    this,
                    getApplicationContext().getPackageName() + ".provider",
                    kmlFile
                );

                // Create share intent
                Intent shareIntent = new Intent(Intent.ACTION_SEND);
                shareIntent.setType("application/vnd.google-earth.kml+xml");
                shareIntent.putExtra(Intent.EXTRA_STREAM, fileUri);
                shareIntent.setClipData(android.content.ClipData.newRawUri(null, fileUri));
                shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

                // Start the sharing activity
                startActivity(Intent.createChooser(shareIntent, "Share KML File"));
            } else {
                Toast.makeText(this, "KML file not found", Toast.LENGTH_SHORT).show();
                Log.e(TAG, "KML file not found at path: " + kmlFile.getAbsolutePath());
            }
        } catch (Exception e) {
            Log.e(TAG, "Error downloading KML: " + e.getMessage());
            Toast.makeText(this, "Error downloading KML: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void downloadMetadata(SurveyData survey) {
        try {
            File surveysDir = new File(getExternalFilesDir(null), "surveys");
            File surveyDir = new File(surveysDir, survey.getSurveyId());
            File metadataFile = new File(surveyDir, "metadata.json");
            
            if (metadataFile.exists()) {
                // Use FileProvider to create a content URI
                Uri fileUri = FileProvider.getUriForFile(
                    this,
                    getApplicationContext().getPackageName() + ".provider",
                    metadataFile
                );

                // Create share intent
                Intent shareIntent = new Intent(Intent.ACTION_SEND);
                shareIntent.setType("application/json");
                shareIntent.putExtra(Intent.EXTRA_STREAM, fileUri);
                shareIntent.setClipData(android.content.ClipData.newRawUri(null, fileUri));
                shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

                // Start the sharing activity
                startActivity(Intent.createChooser(shareIntent, "Share Metadata File"));
            } else {
                Toast.makeText(this, "Metadata file not found", Toast.LENGTH_SHORT).show();
                Log.e(TAG, "Metadata file not found at path: " + metadataFile.getAbsolutePath());
            }
        } catch (Exception e) {
            Log.e(TAG, "Error downloading metadata: " + e.getMessage());
            Toast.makeText(this, "Error downloading metadata: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void uploadToCloud(SurveyData survey) {
        if (supabaseClient == null) {
            supabaseClient = new SupabaseClient(this);
        }
        
        supabaseClient.uploadSurveyData(survey, new SupabaseClient.SupabaseCallback() {
            @Override
            public void onSuccess(JSONObject result) {
                runOnUiThread(() -> 
                    Toast.makeText(SurveyHistoryActivity.this, 
                        "Survey uploaded successfully", Toast.LENGTH_SHORT).show());
            }

            @Override
            public void onError(String error) {
                runOnUiThread(() -> 
                    Toast.makeText(SurveyHistoryActivity.this, 
                        "Upload failed: " + error, Toast.LENGTH_SHORT).show());
            }
        });
    }

    // Inner class for the adapter
    private class SurveyAdapter extends RecyclerView.Adapter<SurveyAdapter.ViewHolder> {
        private final List<SurveyData> surveys;

        public SurveyAdapter(List<SurveyData> surveys) {
            this.surveys = surveys;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.survey_list_item, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            SurveyData survey = surveys.get(position);
            holder.bind(survey);
        }

        @Override
        public int getItemCount() {
            return surveys.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            private final TextView surveyName;
            private final TextView surveyId;
            private final TextView surveyDate;
            private final TextView avgSpeed;
            private final TextView avgVerticalAcc;
            private final Button downloadKmlButton;
            private final Button downloadMetadataButton;
            private final Button uploadToCloudButton;
            private final Button exportImagesButton;
            private final Button exportVideoButton;
            private final Button exportDetectionsButton;

            ViewHolder(View view) {
                super(view);
                surveyName = view.findViewById(R.id.surveyName);
                surveyId = view.findViewById(R.id.surveyId);
                surveyDate = view.findViewById(R.id.surveyDate);
                avgSpeed = view.findViewById(R.id.avgSpeed);
                avgVerticalAcc = view.findViewById(R.id.avgVerticalAcc);
                downloadKmlButton = view.findViewById(R.id.downloadKmlButton);
                downloadMetadataButton = view.findViewById(R.id.downloadMetadataButton);
                uploadToCloudButton = view.findViewById(R.id.uploadToCloudButton);
                exportImagesButton = view.findViewById(R.id.exportImagesButton);
                exportVideoButton = view.findViewById(R.id.exportVideoButton);
                exportDetectionsButton = view.findViewById(R.id.exportDetectionsButton);
            }

            void bind(SurveyData survey) {
                surveyName.setText(survey.getSurveyName());
                surveyId.setText("Survey ID: " + survey.getSurveyId());
                surveyDate.setText(new SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.US)
                    .format(survey.getStartTime()));
                
                avgSpeed.setText(String.format(Locale.US, "Avg Speed: %.1f km/h", 
                    survey.getAverageSpeed()));
                avgVerticalAcc.setText(String.format(Locale.US, "Avg Vertical Acc: %.1f m/s²", 
                    survey.getAverageVerticalAcceleration()));

                downloadKmlButton.setOnClickListener(v -> SurveyHistoryActivity.this.downloadKml(survey));
                downloadMetadataButton.setOnClickListener(v -> SurveyHistoryActivity.this.downloadMetadata(survey));
                uploadToCloudButton.setOnClickListener(v -> SurveyHistoryActivity.this.uploadToCloud(survey));
                exportImagesButton.setOnClickListener(v -> SurveyHistoryActivity.this.exportSurveyImages(survey));
                exportVideoButton.setOnClickListener(v -> SurveyHistoryActivity.this.exportSurveyVideo(survey));
                if (exportDetectionsButton != null) {
                    exportDetectionsButton.setOnClickListener(v ->
                            SurveyHistoryActivity.this.exportSurveyDetections(survey));
                }
            }
        }
    }
    
    // ==================== Detection CSV Export with WorkManager ====================

    /**
     * Export the survey's road sign detections to a CSV file via
     * {@link DetectionCsvWorker}. Shows a progress dialog while the worker
     * runs and a share sheet when it succeeds.
     */
    private void exportSurveyDetections(SurveyData survey) {
        File detectionsJson = new File(getExternalFilesDir(null),
                "surveys/" + survey.getSurveyId() + "/detections.json");
        if (!detectionsJson.exists()) {
            Toast.makeText(this,
                    "No road sign detections recorded for this survey",
                    Toast.LENGTH_LONG).show();
            return;
        }

        ProgressDialog progressDialog = new ProgressDialog(this);
        progressDialog.setTitle("Exporting Detections");
        progressDialog.setMessage("Converting detections to CSV...");
        progressDialog.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progressDialog.setMax(100);
        progressDialog.setCancelable(false);
        progressDialog.show();

        Data inputData = new Data.Builder()
                .putString(DetectionCsvWorker.KEY_SURVEY_ID, survey.getSurveyId())
                .putString(DetectionCsvWorker.KEY_SURVEY_NAME, survey.getSurveyName())
                .build();

        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(DetectionCsvWorker.class)
                .setInputData(inputData)
                .build();

        WorkManager wm = WorkManager.getInstance(this);
        wm.enqueue(request);
        wm.getWorkInfoByIdLiveData(request.getId())
                .observe(this, info -> {
                    if (info == null) return;
                    if (info.getState() == WorkInfo.State.RUNNING) {
                        Data progress = info.getProgress();
                        int pct = progress.getInt(DetectionCsvWorker.KEY_PROGRESS, 0);
                        int rows = progress.getInt(DetectionCsvWorker.KEY_DETECTION_COUNT, 0);
                        progressDialog.setProgress(pct);
                        if (rows > 0) {
                            progressDialog.setMessage("Wrote " + rows + " rows...");
                        }
                    } else if (info.getState() == WorkInfo.State.SUCCEEDED) {
                        progressDialog.dismiss();
                        String csvPath = info.getOutputData()
                                .getString(DetectionCsvWorker.KEY_CSV_PATH);
                        int count = info.getOutputData()
                                .getInt(DetectionCsvWorker.KEY_DETECTION_COUNT, 0);
                        if (csvPath != null) {
                            Toast.makeText(this,
                                    "Exported " + count + " detections",
                                    Toast.LENGTH_SHORT).show();
                            shareDetectionsCsv(new File(csvPath));
                        }
                    } else if (info.getState() == WorkInfo.State.FAILED) {
                        progressDialog.dismiss();
                        String error = info.getOutputData()
                                .getString(DetectionCsvWorker.KEY_ERROR);
                        Toast.makeText(this,
                                "Export failed: " + (error != null ? error : "unknown error"),
                                Toast.LENGTH_LONG).show();
                    }
                });
    }

    /**
     * Show the system share sheet with both "Save to Downloads" and direct
     * share options for the produced CSV. Reuses the existing helpers so the
     * file is exposed via FileProvider correctly.
     */
    private void shareDetectionsCsv(File csv) {
        new AlertDialog.Builder(this)
                .setTitle("Detections CSV ready")
                .setMessage(csv.getName() + " (" + (csv.length() / 1024) + " KB)\n\n"
                        + "Save to Downloads or share to another app?")
                .setPositiveButton("Save to Downloads",
                        (d, w) -> saveFileToDownloads(csv, "text/csv"))
                .setNeutralButton("Share",
                        (d, w) -> shareFile(csv, "text/csv", "Share Detections CSV"))
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ==================== Image Export with WorkManager ====================
    
    private void exportSurveyImages(SurveyData survey) {
        // Check if images exist for this survey
        File imagesDir = new File(getExternalFilesDir(null), 
            "surveys/" + survey.getSurveyId() + "/images");
        
        if (!imagesDir.exists()) {
            Toast.makeText(this, "No images folder found for this survey", 
                Toast.LENGTH_SHORT).show();
            return;
        }
        
        File[] images = imagesDir.listFiles((dir, name) -> 
            name.toLowerCase().endsWith(".jpg") || 
            name.toLowerCase().endsWith(".jpeg") ||
            name.toLowerCase().endsWith(".png"));
        
        if (images == null || images.length == 0) {
            Toast.makeText(this, "No images found for this survey", 
                Toast.LENGTH_SHORT).show();
            return;
        }
        
        int imageCount = images.length;
        
        // Show confirmation dialog
        new AlertDialog.Builder(this)
            .setTitle("Export Images")
            .setMessage(String.format(Locale.US, 
                "Export %d images as ZIP file?\nThis may take a moment.", imageCount))
            .setPositiveButton("Export", (dialog, which) -> startZipCreation(survey))
            .setNegativeButton("Cancel", null)
            .show();
    }
    
    private void startZipCreation(SurveyData survey) {
        // Show progress dialog
        ProgressDialog progressDialog = new ProgressDialog(this);
        progressDialog.setTitle("Creating ZIP");
        progressDialog.setMessage("Processing images...");
        progressDialog.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progressDialog.setMax(100);
        progressDialog.setCancelable(false);
        progressDialog.show();
        
        // Create WorkManager request
        Data inputData = new Data.Builder()
            .putString(ImageZipWorker.KEY_SURVEY_ID, survey.getSurveyId())
            .putString(ImageZipWorker.KEY_SURVEY_NAME, survey.getSurveyName())
            .build();
        
        OneTimeWorkRequest zipRequest = new OneTimeWorkRequest.Builder(ImageZipWorker.class)
            .setInputData(inputData)
            .build();
        
        WorkManager workManager = WorkManager.getInstance(this);
        workManager.enqueue(zipRequest);
        
        // Observe progress and result
        workManager.getWorkInfoByIdLiveData(zipRequest.getId())
            .observe(this, workInfo -> {
                if (workInfo != null) {
                    if (workInfo.getState() == WorkInfo.State.RUNNING) {
                        Data progress = workInfo.getProgress();
                        int progressValue = progress.getInt(ImageZipWorker.KEY_PROGRESS, 0);
                        String currentFile = progress.getString(ImageZipWorker.KEY_CURRENT_FILE);
                        progressDialog.setProgress(progressValue);
                        if (currentFile != null) {
                            progressDialog.setMessage("Processing: " + currentFile);
                        }
                        
                    } else if (workInfo.getState() == WorkInfo.State.SUCCEEDED) {
                        progressDialog.dismiss();
                        String zipPath = workInfo.getOutputData().getString(ImageZipWorker.KEY_ZIP_PATH);
                        int imageCount = workInfo.getOutputData().getInt(ImageZipWorker.KEY_IMAGE_COUNT, 0);
                        
                        if (zipPath != null) {
                            Toast.makeText(this, 
                                String.format(Locale.US, "ZIP created with %d images", imageCount),
                                Toast.LENGTH_SHORT).show();
                            shareZipFile(zipPath);
                        }
                        
                    } else if (workInfo.getState() == WorkInfo.State.FAILED) {
                        progressDialog.dismiss();
                        String error = workInfo.getOutputData().getString("error");
                        Toast.makeText(this, 
                            "Failed to create ZIP: " + (error != null ? error : "Unknown error"), 
                            Toast.LENGTH_SHORT).show();
                    }
                }
            });
    }
    
    private void shareZipFile(String zipPath) {
        shareFile(new File(zipPath), "application/zip", "Share Images ZIP");
    }

    // ==================== Video Export (smart: raw mp4 for single file, zip for multi) ====================

    private final ExecutorService videoExportExecutor = Executors.newSingleThreadExecutor();

    /**
     * Entry point for the EXPORT VIDEO button. Examines the survey's videos folder and:
     * <ul>
     *   <li>If exactly one mp4 -> share/save the raw file with the correct MIME type
     *       (skipping a useless ZIP step since H.264 is already maximally compressed).
     *   <li>If multiple mp4s (rare watchdog-stop + restart case) -> enqueue
     *       {@link VideoZipWorker} and share/save the resulting zip.
     * </ul>
     *
     * <p>Sidecar files ({@code *.raw.mp4} backup copies and in-progress
     * {@code *_overlay.mp4} files left behind by a failed rename in
     * {@link com.example.vianovaandroid.worker.VideoOverlayWorker}) are excluded
     * from the export list so the user always receives the correct finalized file.
     *
     * <p>If the overlay WorkManager job is still running for this survey, we
     * surface a message and abort so the user doesn't download a partial file.
     */
    private void exportSurveyVideo(SurveyData survey) {
        // Block export while the overlay worker is still encoding for this survey.
        WorkManager wm = WorkManager.getInstance(this);
        com.google.common.util.concurrent.ListenableFuture<java.util.List<WorkInfo>> future =
                wm.getWorkInfosByTag(survey.getSurveyId());
        try {
            java.util.List<WorkInfo> infos = future.get();
            for (WorkInfo info : infos) {
                if (info.getState() == WorkInfo.State.RUNNING
                        || info.getState() == WorkInfo.State.ENQUEUED) {
                    new AlertDialog.Builder(this)
                            .setTitle("Still Processing")
                            .setMessage("The detection overlay is still being applied to this survey's video. " +
                                    "Please wait a moment and try again.")
                            .setPositiveButton("OK", null)
                            .show();
                    return;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not query overlay worker state", e);
            // Non-fatal: proceed with export even if we can't check worker state.
        }

        File videosDir = new File(getExternalFilesDir(null),
                "surveys/" + survey.getSurveyId() + "/videos");
        // Exclude *.raw.mp4 backup copies and any leftover *_overlay.mp4 sidecars that
        // were not successfully renamed over the original (failed-rename case in VideoOverlayWorker).
        File[] videos = videosDir.exists()
                ? videosDir.listFiles((d, n) -> {
                    String lower = n.toLowerCase();
                    return lower.endsWith(".mp4")
                            && !lower.endsWith(".raw.mp4")
                            && !lower.endsWith("_overlay.mp4");
                })
                : null;
        if (videos == null || videos.length == 0) {
            Toast.makeText(this, "No video found for this survey", Toast.LENGTH_SHORT).show();
            return;
        }
        long totalBytes = 0;
        for (File f : videos) totalBytes += f.length();
        final boolean singleFile = videos.length == 1;
        final File singleVideo = singleFile ? videos[0] : null;
        String sizeStr = String.format(Locale.US, "%.1f MB", totalBytes / 1024.0 / 1024.0);

        new AlertDialog.Builder(this)
            .setTitle("Export Video")
            .setMessage(singleFile
                    ? "Export 1 video file (" + sizeStr + ") as MP4?"
                    : "Export " + videos.length + " video files (" + sizeStr + ") as a ZIP?")
            .setPositiveButton("Save to Downloads", (d, w) -> {
                if (singleFile) {
                    saveFileToDownloads(singleVideo, "video/mp4");
                } else {
                    startVideoZipCreation(survey, /*share=*/ false);
                }
            })
            .setNeutralButton("Share", (d, w) -> {
                if (singleFile) {
                    shareFile(singleVideo, "video/mp4", "Share Video");
                } else {
                    startVideoZipCreation(survey, /*share=*/ true);
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    /**
     * Multi-file branch - enqueue {@link VideoZipWorker} and route to share/save on success.
     */
    private void startVideoZipCreation(SurveyData survey, boolean share) {
        ProgressDialog progressDialog = new ProgressDialog(this);
        progressDialog.setTitle("Creating Video ZIP");
        progressDialog.setMessage("Processing videos...");
        progressDialog.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progressDialog.setMax(100);
        progressDialog.setCancelable(false);
        progressDialog.show();

        Data inputData = new Data.Builder()
                .putString(VideoZipWorker.KEY_SURVEY_ID, survey.getSurveyId())
                .putString(VideoZipWorker.KEY_SURVEY_NAME, survey.getSurveyName())
                .build();

        OneTimeWorkRequest zipRequest = new OneTimeWorkRequest.Builder(VideoZipWorker.class)
                .setInputData(inputData)
                .build();

        WorkManager workManager = WorkManager.getInstance(this);
        workManager.enqueue(zipRequest);

        workManager.getWorkInfoByIdLiveData(zipRequest.getId())
                .observe(this, workInfo -> {
                    if (workInfo == null) return;
                    if (workInfo.getState() == WorkInfo.State.RUNNING) {
                        Data progress = workInfo.getProgress();
                        int progressValue = progress.getInt(VideoZipWorker.KEY_PROGRESS, 0);
                        String currentFile = progress.getString(VideoZipWorker.KEY_CURRENT_FILE);
                        progressDialog.setProgress(progressValue);
                        if (currentFile != null) {
                            progressDialog.setMessage("Processing: " + currentFile);
                        }
                    } else if (workInfo.getState() == WorkInfo.State.SUCCEEDED) {
                        progressDialog.dismiss();
                        String zipPath = workInfo.getOutputData().getString(VideoZipWorker.KEY_ZIP_PATH);
                        int videoCount = workInfo.getOutputData().getInt(VideoZipWorker.KEY_VIDEO_COUNT, 0);
                        if (zipPath != null) {
                            Toast.makeText(this,
                                    String.format(Locale.US, "ZIP created with %d videos", videoCount),
                                    Toast.LENGTH_SHORT).show();
                            File zipFile = new File(zipPath);
                            if (share) {
                                shareFile(zipFile, "application/zip", "Share Video ZIP");
                            } else {
                                saveFileToDownloads(zipFile, "application/zip");
                            }
                        }
                    } else if (workInfo.getState() == WorkInfo.State.FAILED) {
                        progressDialog.dismiss();
                        String error = workInfo.getOutputData().getString("error");
                        Toast.makeText(this,
                                "Failed to create video ZIP: " + (error != null ? error : "Unknown error"),
                                Toast.LENGTH_LONG).show();
                    }
                });
    }

    /**
     * Share a file via the system chooser using FileProvider + ACTION_SEND.
     * Works for both .mp4 (video/mp4) and .zip (application/zip) etc.
     */
    private void shareFile(File file, String mime, String chooserTitle) {
        try {
            Uri uri = FileProvider.getUriForFile(this,
                    getApplicationContext().getPackageName() + ".provider", file);
            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType(mime);
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.setClipData(android.content.ClipData.newRawUri(null, uri));
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(shareIntent, chooserTitle));
        } catch (Exception e) {
            Log.e(TAG, "Error sharing file", e);
            Toast.makeText(this, "Error sharing file: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Copy a file into the device's public Downloads folder, using {@link MediaStore.Downloads}
     * on Android Q+ or {@link Environment#DIRECTORY_DOWNLOADS} + {@link MediaScannerConnection}
     * on older versions. The operation runs on a background executor with a ProgressDialog
     * since large videos can take several seconds.
     */
    private void saveFileToDownloads(File src, String mime) {
        ProgressDialog dlg = new ProgressDialog(this);
        dlg.setTitle("Saving to Downloads");
        dlg.setMessage("Copying " + src.getName() + "...");
        dlg.setCancelable(false);
        dlg.show();

        videoExportExecutor.execute(() -> {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    saveViaMediaStore(src, mime);
                } else {
                    saveViaLegacyDownloads(src, mime);
                }
                runOnUiThread(() -> {
                    dlg.dismiss();
                    Toast.makeText(this, "Saved to Downloads: " + src.getName(),
                            Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                Log.e(TAG, "Save to Downloads failed", e);
                runOnUiThread(() -> {
                    dlg.dismiss();
                    Toast.makeText(this, "Save failed: " + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    @androidx.annotation.RequiresApi(api = Build.VERSION_CODES.Q)
    private void saveViaMediaStore(File src, String mime) throws IOException {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Downloads.DISPLAY_NAME, src.getName());
        cv.put(MediaStore.Downloads.MIME_TYPE, mime);
        cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        cv.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri dst = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        if (dst == null) throw new IOException("MediaStore.insert returned null");
        try (FileInputStream in = new FileInputStream(src);
             OutputStream out = getContentResolver().openOutputStream(dst)) {
            if (out == null) throw new IOException("openOutputStream returned null");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.Downloads.IS_PENDING, 0);
        getContentResolver().update(dst, done, null, null);
    }

    private void saveViaLegacyDownloads(File src, String mime) throws IOException {
        File downloadsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        if (!downloadsDir.exists() && !downloadsDir.mkdirs()) {
            throw new IOException("Could not create Downloads directory");
        }
        File dst = new File(downloadsDir, src.getName());
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        MediaScannerConnection.scanFile(this,
                new String[]{dst.getAbsolutePath()},
                new String[]{mime},
                null);
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();  // This will properly close the activity
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadSavedSurveys();  // Reload surveys when activity resumes
    }

    // Add this method to force refresh the list
    private void refreshSurveyList() {
        loadSavedSurveys();
    }
} 