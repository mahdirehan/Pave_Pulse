package com.example.vianovaandroid;

import android.Manifest;
import android.app.ProgressDialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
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
import androidx.annotation.Nullable;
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
import com.example.vianovaandroid.upload.SurveyUploadOrchestrator;
import com.example.vianovaandroid.upload.SurveyUploadStages;
import com.example.vianovaandroid.survey.SurveyCatalog;
import com.example.vianovaandroid.survey.SurveyPersistence;
import com.example.vianovaandroid.telemetry.AppErrorLogger;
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

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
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
        SurveyCatalog.deleteAll(this);
        surveys.clear();
        adapter.notifyDataSetChanged();
        updateEmptyState();
        Toast.makeText(this, "All surveys cleared", Toast.LENGTH_SHORT).show();
    }

    private void deleteSurvey(SurveyData survey) {
        try {
            SurveyCatalog.deleteSurvey(this, survey.getSurveyId());
            Toast.makeText(this, "Survey deleted", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e(TAG, "Error deleting survey: " + e.getMessage());
            AppErrorLogger.recordError(this, e, TAG);
            Toast.makeText(this, "Error deleting survey", Toast.LENGTH_SHORT).show();
        }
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
            surveys.clear();
            surveys.addAll(SurveyCatalog.loadAll(this));
            Log.d(TAG, "Loaded " + surveys.size() + " surveys");

            runOnUiThread(() -> {
                updateEmptyState();
                adapter.notifyDataSetChanged();
            });
        } catch (Exception e) {
            Log.e(TAG, "Error loading surveys", e);
            AppErrorLogger.recordError(this, e, TAG);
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
            AppErrorLogger.recordError(this, e, TAG);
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
            AppErrorLogger.recordError(this, e, TAG);
            Toast.makeText(this, "Error downloading metadata: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void uploadToCloud(SurveyData survey) {
        if (supabaseClient == null) {
            supabaseClient = new SupabaseClient(this);
        }

        ProgressDialog progress = new ProgressDialog(this);
        progress.setMessage(getString(R.string.upload_in_progress));
        progress.setCancelable(false);
        progress.show();

        SurveyUploadOrchestrator orchestrator = new SurveyUploadOrchestrator(this);
        orchestrator.uploadAll(survey, new SurveyUploadOrchestrator.Callback() {
            @Override
            public void onStageComplete(@NonNull String stage) {
                runOnUiThread(() -> progress.setMessage(getString(R.string.upload_stage, stage)));
            }

            @Override
            public void onComplete(@NonNull SurveyUploadStages stages, @NonNull JSONObject result) {
                runOnUiThread(() -> {
                    progress.dismiss();
                    int supabaseId = result.optInt("id", -1);
                    updateSurveyUploadState(survey.getSurveyId(), supabaseId, stages);
                    if (stages.isFullyComplete()) {
                        Toast.makeText(SurveyHistoryActivity.this,
                                R.string.upload_complete, Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(SurveyHistoryActivity.this,
                                R.string.upload_partial, Toast.LENGTH_LONG).show();
                    }
                });
            }

            @Override
            public void onError(@NonNull String stage, @NonNull String message) {
                runOnUiThread(() -> {
                    progress.dismiss();
                    Toast.makeText(SurveyHistoryActivity.this,
                            getString(R.string.upload_failed_stage, stage, message),
                            Toast.LENGTH_LONG).show();
                    SurveyUploadStages stages = SurveyCatalog.loadUploadStages(
                            SurveyHistoryActivity.this, survey.getSurveyId());
                    updateSurveyUploadState(survey.getSurveyId(),
                            stages.supabaseSurveyId != null ? stages.supabaseSurveyId : -1,
                            stages);
                });
            }
        });
    }

    private void updateSurveyUploadState(String surveyId, int supabaseSurveyId,
                                         @NonNull SurveyUploadStages stages) {
        for (int i = 0; i < surveys.size(); i++) {
            SurveyData item = surveys.get(i);
            if (item.getSurveyId().equals(surveyId)) {
                if (stages.isFullyComplete()) {
                    item.setUploadStatus(SurveyData.UPLOAD_STATUS_UPLOADED);
                } else if (stages.surveyUploaded) {
                    item.setUploadStatus(SurveyData.UPLOAD_STATUS_PARTIAL);
                }
                if (supabaseSurveyId > 0) {
                    item.setSupabaseSurveyId(supabaseSurveyId);
                }
                adapter.notifyItemChanged(i);
                break;
            }
        }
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
            private final TextView recoveredBadge;
            private final TextView uploadedBadge;
            private final TextView errorBadge;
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
            private final Button viewErrorLogsButton;

            ViewHolder(View view) {
                super(view);
                surveyName = view.findViewById(R.id.surveyName);
                recoveredBadge = view.findViewById(R.id.recoveredBadge);
                uploadedBadge = view.findViewById(R.id.uploadedBadge);
                errorBadge = view.findViewById(R.id.errorBadge);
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
                viewErrorLogsButton = view.findViewById(R.id.viewErrorLogsButton);
            }

            void bind(SurveyData survey) {
                surveyName.setText(survey.getSurveyName());
                if (SurveyPersistence.RECOVERY_STATUS_RECOVERED.equals(survey.getRecoveryStatus())) {
                    recoveredBadge.setVisibility(View.VISIBLE);
                } else {
                    recoveredBadge.setVisibility(View.GONE);
                }
                if (survey.isUploaded()) {
                    uploadedBadge.setVisibility(View.VISIBLE);
                    uploadToCloudButton.setText("UPLOADED");
                    uploadToCloudButton.setEnabled(false);
                } else if (survey.isPartiallyUploaded()) {
                    uploadedBadge.setVisibility(View.GONE);
                    uploadToCloudButton.setText("RETRY UPLOAD");
                    uploadToCloudButton.setEnabled(true);
                } else {
                    uploadedBadge.setVisibility(View.GONE);
                    uploadToCloudButton.setText("UPLOAD TO CLOUD");
                    uploadToCloudButton.setEnabled(true);
                }
                surveyId.setText("Survey ID: " + survey.getSurveyId());
                surveyDate.setText(new SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.US)
                    .format(survey.getStartTime()));
                
                avgSpeed.setText(String.format(Locale.US, "Avg Speed: %.1f km/h", 
                    survey.getAverageSpeed()));
                avgVerticalAcc.setText(String.format(Locale.US, "Avg Vertical Acc: %.1f m/s²", 
                    survey.getAverageVerticalAcceleration()));

                int errorCount = survey.getErrorCount() > 0
                        ? survey.getErrorCount()
                        : AppErrorLogger.countSurveyErrors(
                                SurveyHistoryActivity.this, survey.getSurveyId());
                if (errorCount > 0) {
                    errorBadge.setVisibility(View.VISIBLE);
                    errorBadge.setText(getString(R.string.survey_error_badge, errorCount));
                    viewErrorLogsButton.setVisibility(View.VISIBLE);
                } else {
                    errorBadge.setVisibility(View.GONE);
                    viewErrorLogsButton.setVisibility(View.GONE);
                }

                downloadKmlButton.setOnClickListener(v -> SurveyHistoryActivity.this.downloadKml(survey));
                downloadMetadataButton.setOnClickListener(v -> SurveyHistoryActivity.this.downloadMetadata(survey));
                uploadToCloudButton.setOnClickListener(v -> SurveyHistoryActivity.this.uploadToCloud(survey));
                exportImagesButton.setOnClickListener(v -> SurveyHistoryActivity.this.exportSurveyImages(survey));
                exportVideoButton.setOnClickListener(v -> SurveyHistoryActivity.this.exportSurveyVideo(survey));
                if (exportDetectionsButton != null) {
                    exportDetectionsButton.setOnClickListener(v ->
                            SurveyHistoryActivity.this.exportSurveyDetections(survey));
                }
                viewErrorLogsButton.setOnClickListener(v -> {
                    Intent intent = new Intent(SurveyHistoryActivity.this, ErrorLogActivity.class);
                    intent.putExtra(ErrorLogActivity.EXTRA_SURVEY_ID, survey.getSurveyId());
                    startActivity(intent);
                });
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
            AppErrorLogger.recordError(this, e, TAG);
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
                AppErrorLogger.recordError(SurveyHistoryActivity.this, e, TAG);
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