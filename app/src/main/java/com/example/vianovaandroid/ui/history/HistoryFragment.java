package com.example.vianovaandroid.ui.history;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.work.Data;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.example.vianovaandroid.ErrorLogActivity;
import com.example.vianovaandroid.MainActivity;
import com.example.vianovaandroid.R;
import com.example.vianovaandroid.SurveyDetailActivity;
import com.example.vianovaandroid.data.SupabaseClient;
import com.example.vianovaandroid.data.SurveyData;
import com.example.vianovaandroid.survey.SurveyCatalog;
import com.example.vianovaandroid.survey.SurveyPersistence;
import com.example.vianovaandroid.telemetry.AppErrorLogger;
import com.example.vianovaandroid.upload.SurveyUploadOrchestrator;
import com.example.vianovaandroid.upload.SurveyUploadStages;
import com.example.vianovaandroid.worker.DetectionCsvWorker;
import com.example.vianovaandroid.worker.SignInventoryCsvWorker;
import com.example.vianovaandroid.worker.ImageZipWorker;
import com.example.vianovaandroid.worker.VideoZipWorker;
import com.google.android.material.appbar.MaterialToolbar;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Survey list — ported from SurveyHistoryActivity with behaviour parity.
 *
 * Every export and share path transfers unchanged: FileProvider, WorkManager and
 * MediaStore all need a Context rather than an Activity. The one difference a
 * Fragment introduces is that it can detach while an async callback is in flight,
 * so callbacks that touch the view or context check isAdded() first.
 */
public class HistoryFragment extends Fragment {

    private static final String TAG = "HistoryFragment";

    private RecyclerView recyclerView;
    private SurveyAdapter adapter;
    private List<SurveyData> surveys;
    private TextView noSurveysText;
    private SupabaseClient supabaseClient;

    private final ExecutorService videoExportExecutor = Executors.newSingleThreadExecutor();

    // markUploaded() patches summary.json/metadata.json and updates Room, neither of which may
    // run on the UI thread -- Room throws outright.
    private final ExecutorService uploadStatusExecutor = Executors.newSingleThreadExecutor();

    public static HistoryFragment newInstance() {
        return new HistoryFragment();
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        surveys = new ArrayList<>();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_history, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        recyclerView = view.findViewById(R.id.surveyRecyclerView);
        noSurveysText = view.findViewById(R.id.noSurveysText);

        supabaseClient = new SupabaseClient(requireContext());

        // The menu is scoped to this tab's own toolbar. An Activity-scoped MenuProvider
        // would leak "Clear all" into the Settings tab, since both tabs share one Activity.
        MaterialToolbar toolbar = view.findViewById(R.id.toolbar);
        toolbar.inflateMenu(R.menu.survey_history_menu);
        toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_clear_all) {
                showClearAllConfirmationDialog();
                return true;
            }
            return false;
        });

        setupRecyclerView();
        loadSavedSurveys();
    }

    private void showClearAllConfirmationDialog() {
        new AlertDialog.Builder(requireContext())
            .setTitle("Clear all surveys")
            .setMessage("Are you sure you want to delete all surveys? This action cannot be undone.")
            .setPositiveButton("Clear all", (dialog, which) -> clearAllSurveys())
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void clearAllSurveys() {
        SurveyCatalog.deleteAll(requireContext());
        surveys.clear();
        adapter.notifyDataSetChanged();
        updateEmptyState();
        Toast.makeText(requireContext(), "All surveys cleared", Toast.LENGTH_SHORT).show();
    }

    private void deleteSurvey(SurveyData survey) {
        try {
            SurveyCatalog.deleteSurvey(requireContext(), survey.getSurveyId());
            Toast.makeText(requireContext(), "Survey deleted", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e(TAG, "Error deleting survey: " + e.getMessage());
            AppErrorLogger.recordError(requireContext(), e, TAG);
            Toast.makeText(requireContext(), "Error deleting survey", Toast.LENGTH_SHORT).show();
        }
    }

    private void setupRecyclerView() {
        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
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
                new AlertDialog.Builder(requireContext())
                    .setTitle("Delete survey")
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
            surveys.addAll(SurveyCatalog.loadAll(requireContext()));
            Log.d(TAG, "Loaded " + surveys.size() + " surveys");

            requireActivity().runOnUiThread(() -> {
                if (!isAdded()) return;
                updateEmptyState();
                adapter.notifyDataSetChanged();
            });
        } catch (Exception e) {
            Log.e(TAG, "Error loading surveys", e);
            AppErrorLogger.recordError(requireContext(), e, TAG);
            Toast.makeText(requireContext(), "Error loading surveys: " + e.getMessage(), Toast.LENGTH_LONG).show();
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
            File surveysDir = new File(requireContext().getExternalFilesDir(null), "surveys");
            File surveyDir = new File(surveysDir, survey.getSurveyId());
            File kmlFile = new File(surveyDir, survey.getSurveyId() + ".kml");

            if (kmlFile.exists()) {
                // Use FileProvider to create a content URI
                Uri fileUri = FileProvider.getUriForFile(
                    requireContext(),
                    requireContext().getApplicationContext().getPackageName() + ".provider",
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
                Toast.makeText(requireContext(), "KML file not found", Toast.LENGTH_SHORT).show();
                Log.e(TAG, "KML file not found at path: " + kmlFile.getAbsolutePath());
            }
        } catch (Exception e) {
            Log.e(TAG, "Error downloading KML: " + e.getMessage());
            AppErrorLogger.recordError(requireContext(), e, TAG);
            Toast.makeText(requireContext(), "Error downloading KML: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void downloadMetadata(SurveyData survey) {
        try {
            File surveysDir = new File(requireContext().getExternalFilesDir(null), "surveys");
            File surveyDir = new File(surveysDir, survey.getSurveyId());
            File metadataFile = new File(surveyDir, "metadata.json");

            if (metadataFile.exists()) {
                // Use FileProvider to create a content URI
                Uri fileUri = FileProvider.getUriForFile(
                    requireContext(),
                    requireContext().getApplicationContext().getPackageName() + ".provider",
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
                Toast.makeText(requireContext(), "Metadata file not found", Toast.LENGTH_SHORT).show();
                Log.e(TAG, "Metadata file not found at path: " + metadataFile.getAbsolutePath());
            }
        } catch (Exception e) {
            Log.e(TAG, "Error downloading metadata: " + e.getMessage());
            AppErrorLogger.recordError(requireContext(), e, TAG);
            Toast.makeText(requireContext(), "Error downloading metadata: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void uploadToCloud(SurveyData survey) {
        if (supabaseClient == null) {
            supabaseClient = new SupabaseClient(requireContext());
        }

        ProgressDialog progress = new ProgressDialog(requireContext());
        progress.setMessage(getString(R.string.upload_in_progress));
        progress.setCancelable(false);
        progress.show();

        SurveyUploadOrchestrator orchestrator = new SurveyUploadOrchestrator(requireContext());
        orchestrator.uploadAll(survey, new SurveyUploadOrchestrator.Callback() {
            @Override
            public void onStageComplete(@NonNull String stage) {
                Activity activity = getActivity();
                if (activity == null) return;
                activity.runOnUiThread(() -> {
                    if (!isAdded()) return;
                    progress.setMessage(getString(R.string.upload_stage, stage));
                });
            }

            @Override
            public void onComplete(@NonNull SurveyUploadStages stages, @NonNull JSONObject result) {
                Activity activity = getActivity();
                if (activity == null) return;
                activity.runOnUiThread(() -> {
                    if (!isAdded()) return;
                    progress.dismiss();
                    int supabaseId = result.optInt("id", -1);
                    updateSurveyUploadState(survey.getSurveyId(), supabaseId, stages);
                    if (stages.isFullyComplete()) {
                        Toast.makeText(requireContext(),
                                R.string.upload_complete, Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(requireContext(),
                                R.string.upload_partial, Toast.LENGTH_LONG).show();
                    }
                });
            }

            @Override
            public void onError(@NonNull String stage, @NonNull String message) {
                Activity activity = getActivity();
                if (activity == null) return;
                activity.runOnUiThread(() -> {
                    if (!isAdded()) return;
                    progress.dismiss();
                    AppErrorLogger.recordMessage(requireContext(),
                            com.example.vianovaandroid.telemetry.ErrorKind.ERROR,
                            TAG,
                            "Upload failed at " + stage + ": " + message);
                    restoreUploadButton(survey.getSurveyId());
                    Toast.makeText(requireContext(),
                            getString(R.string.upload_failed_stage, stage, message),
                            Toast.LENGTH_LONG).show();
                    SurveyUploadStages stages = SurveyCatalog.loadUploadStages(
                            requireContext(), survey.getSurveyId());
                    updateSurveyUploadState(survey.getSurveyId(),
                            stages.supabaseSurveyId != null ? stages.supabaseSurveyId : -1,
                            stages);
                });
            }
        });
    }

    /** Rebinds a row after a failed upload, resetting its button from "SENDING" to "UPLOAD". */
    private void restoreUploadButton(String surveyId) {
        for (int i = 0; i < surveys.size(); i++) {
            if (surveys.get(i).getSurveyId().equals(surveyId)) {
                adapter.notifyItemChanged(i);
                return;
            }
        }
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
                    uploadToCloudButton.setText("SENT");
                    uploadToCloudButton.setEnabled(false);
                } else if (survey.isPartiallyUploaded()) {
                    uploadedBadge.setVisibility(View.GONE);
                    uploadToCloudButton.setText("RETRY UPLOAD");
                    uploadToCloudButton.setEnabled(true);
                } else {
                    uploadedBadge.setVisibility(View.GONE);
                    uploadToCloudButton.setText("UPLOAD");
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
                        : AppErrorLogger.countSurveyErrors(requireContext(), survey.getSurveyId());
                if (errorCount > 0) {
                    errorBadge.setVisibility(View.VISIBLE);
                    errorBadge.setText(getString(R.string.survey_error_badge, errorCount));
                    viewErrorLogsButton.setVisibility(View.VISIBLE);
                } else {
                    errorBadge.setVisibility(View.GONE);
                    viewErrorLogsButton.setVisibility(View.GONE);
                }

                itemView.setOnClickListener(v -> {
                    Intent intent = new Intent(requireContext(), SurveyDetailActivity.class);
                    intent.putExtra(SurveyDetailActivity.EXTRA_SURVEY_ID, survey.getSurveyId());
                    startActivity(intent);
                });

                downloadKmlButton.setOnClickListener(v -> HistoryFragment.this.downloadKml(survey));
                downloadMetadataButton.setOnClickListener(v -> HistoryFragment.this.downloadMetadata(survey));
                // Disabled on tap, not on completion: the button stayed live for the whole round
                // trip, so a second tap started a duplicate upload. bind() re-enables it if the
                // upload fails, since the row is rebound when the list refreshes.
                uploadToCloudButton.setOnClickListener(v -> {
                    uploadToCloudButton.setEnabled(false);
                    uploadToCloudButton.setText("SENDING");
                    HistoryFragment.this.uploadToCloud(survey);
                });
                exportImagesButton.setOnClickListener(v -> HistoryFragment.this.exportSurveyImages(survey));
                exportVideoButton.setOnClickListener(v -> HistoryFragment.this.exportSurveyVideo(survey));
                if (exportDetectionsButton != null) {
                    exportDetectionsButton.setOnClickListener(v ->
                            HistoryFragment.this.exportSurveyDetections(survey));
                }
                viewErrorLogsButton.setOnClickListener(v -> {
                    Intent intent = new Intent(requireContext(), ErrorLogActivity.class);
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
        File surveyDir = new File(requireContext().getExternalFilesDir(null),
                "surveys/" + survey.getSurveyId());
        boolean hasDetections = new File(surveyDir, "detections.json").exists();
        boolean hasSigns = new File(surveyDir, "signs.json").exists();

        if (!hasDetections && !hasSigns) {
            Toast.makeText(requireContext(),
                    "No road sign detections recorded for this survey",
                    Toast.LENGTH_LONG).show();
            return;
        }
        // The two exports answer different questions, and either can exist without
        // the other - a survey with image capture off has signs but no detections.
        if (hasSigns && !hasDetections) {
            exportSignInventory(survey);
            return;
        }
        if (hasSigns) {
            new AlertDialog.Builder(requireContext())
                    .setTitle("Export road signs")
                    .setItems(new CharSequence[]{
                            "Sign inventory (one row per sign)",
                            "Raw detections (one row per image)"
                    }, (d, which) -> {
                        if (which == 0) {
                            exportSignInventory(survey);
                        } else {
                            runDetectionCsvExport(survey);
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        runDetectionCsvExport(survey);
    }

    /** Export {@code signs.json} - one row per unique physical sign. */
    private void exportSignInventory(SurveyData survey) {
        ProgressDialog progressDialog = new ProgressDialog(requireContext());
        progressDialog.setTitle("Exporting Sign Inventory");
        progressDialog.setMessage("Converting signs to CSV...");
        progressDialog.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progressDialog.setMax(100);
        progressDialog.setCancelable(false);
        progressDialog.show();

        Data inputData = new Data.Builder()
                .putString(SignInventoryCsvWorker.KEY_SURVEY_ID, survey.getSurveyId())
                .putString(SignInventoryCsvWorker.KEY_SURVEY_NAME, survey.getSurveyName())
                .build();

        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(SignInventoryCsvWorker.class)
                .setInputData(inputData)
                .build();

        WorkManager wm = WorkManager.getInstance(requireContext());
        wm.enqueue(request);
        wm.getWorkInfoByIdLiveData(request.getId())
                .observe(getViewLifecycleOwner(), info -> {
                    if (info == null) return;
                    if (info.getState() == WorkInfo.State.RUNNING) {
                        Data progress = info.getProgress();
                        progressDialog.setProgress(
                                progress.getInt(SignInventoryCsvWorker.KEY_PROGRESS, 0));
                        int rows = progress.getInt(SignInventoryCsvWorker.KEY_SIGN_COUNT, 0);
                        if (rows > 0) {
                            progressDialog.setMessage("Wrote " + rows + " signs...");
                        }
                    } else if (info.getState() == WorkInfo.State.SUCCEEDED) {
                        progressDialog.dismiss();
                        String csvPath = info.getOutputData()
                                .getString(SignInventoryCsvWorker.KEY_CSV_PATH);
                        int count = info.getOutputData()
                                .getInt(SignInventoryCsvWorker.KEY_SIGN_COUNT, 0);
                        if (csvPath != null) {
                            Toast.makeText(requireContext(),
                                    "Exported " + count + " unique signs",
                                    Toast.LENGTH_SHORT).show();
                            shareDetectionsCsv(new File(csvPath));
                        }
                    } else if (info.getState() == WorkInfo.State.FAILED) {
                        progressDialog.dismiss();
                        String error = info.getOutputData()
                                .getString(SignInventoryCsvWorker.KEY_ERROR);
                        Toast.makeText(requireContext(),
                                "Export failed: " + (error != null ? error : "unknown error"),
                                Toast.LENGTH_LONG).show();
                    }
                });
    }

    /** Export {@code detections.json} - one row per detection at image capture. */
    private void runDetectionCsvExport(SurveyData survey) {
        ProgressDialog progressDialog = new ProgressDialog(requireContext());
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

        WorkManager wm = WorkManager.getInstance(requireContext());
        wm.enqueue(request);
        wm.getWorkInfoByIdLiveData(request.getId())
                .observe(getViewLifecycleOwner(), info -> {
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
                            Toast.makeText(requireContext(),
                                    "Exported " + count + " detections",
                                    Toast.LENGTH_SHORT).show();
                            shareDetectionsCsv(new File(csvPath));
                        }
                    } else if (info.getState() == WorkInfo.State.FAILED) {
                        progressDialog.dismiss();
                        String error = info.getOutputData()
                                .getString(DetectionCsvWorker.KEY_ERROR);
                        Toast.makeText(requireContext(),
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
        new AlertDialog.Builder(requireContext())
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
        File imagesDir = new File(requireContext().getExternalFilesDir(null),
            "surveys/" + survey.getSurveyId() + "/images");

        if (!imagesDir.exists()) {
            Toast.makeText(requireContext(), "No images folder found for this survey",
                Toast.LENGTH_SHORT).show();
            return;
        }

        File[] images = imagesDir.listFiles((dir, name) ->
            name.toLowerCase().endsWith(".jpg") ||
            name.toLowerCase().endsWith(".jpeg") ||
            name.toLowerCase().endsWith(".png"));

        if (images == null || images.length == 0) {
            Toast.makeText(requireContext(), "No images found for this survey",
                Toast.LENGTH_SHORT).show();
            return;
        }

        int imageCount = images.length;

        // Show confirmation dialog
        new AlertDialog.Builder(requireContext())
            .setTitle("Export Images")
            .setMessage(String.format(Locale.US,
                "Export %d images as ZIP file?\nThis may take a moment.", imageCount))
            .setPositiveButton("Export", (dialog, which) -> startZipCreation(survey))
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void startZipCreation(SurveyData survey) {
        // Show progress dialog
        ProgressDialog progressDialog = new ProgressDialog(requireContext());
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

        WorkManager workManager = WorkManager.getInstance(requireContext());
        workManager.enqueue(zipRequest);

        // Observe progress and result
        workManager.getWorkInfoByIdLiveData(zipRequest.getId())
            .observe(getViewLifecycleOwner(), workInfo -> {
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
                            Toast.makeText(requireContext(),
                                String.format(Locale.US, "ZIP created with %d images", imageCount),
                                Toast.LENGTH_SHORT).show();
                            shareZipFile(zipPath);
                        }

                    } else if (workInfo.getState() == WorkInfo.State.FAILED) {
                        progressDialog.dismiss();
                        String error = workInfo.getOutputData().getString("error");
                        Toast.makeText(requireContext(),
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
        WorkManager wm = WorkManager.getInstance(requireContext());
        com.google.common.util.concurrent.ListenableFuture<java.util.List<WorkInfo>> future =
                wm.getWorkInfosByTag(survey.getSurveyId());
        try {
            java.util.List<WorkInfo> infos = future.get();
            for (WorkInfo info : infos) {
                if (info.getState() == WorkInfo.State.RUNNING
                        || info.getState() == WorkInfo.State.ENQUEUED) {
                    new AlertDialog.Builder(requireContext())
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

        File videosDir = new File(requireContext().getExternalFilesDir(null),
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
            Toast.makeText(requireContext(), "No video found for this survey", Toast.LENGTH_SHORT).show();
            return;
        }
        long totalBytes = 0;
        for (File f : videos) totalBytes += f.length();
        final boolean singleFile = videos.length == 1;
        final File singleVideo = singleFile ? videos[0] : null;
        String sizeStr = String.format(Locale.US, "%.1f MB", totalBytes / 1024.0 / 1024.0);

        new AlertDialog.Builder(requireContext())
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
        ProgressDialog progressDialog = new ProgressDialog(requireContext());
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

        WorkManager workManager = WorkManager.getInstance(requireContext());
        workManager.enqueue(zipRequest);

        workManager.getWorkInfoByIdLiveData(zipRequest.getId())
                .observe(getViewLifecycleOwner(), workInfo -> {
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
                            Toast.makeText(requireContext(),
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
                        Toast.makeText(requireContext(),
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
            Uri uri = FileProvider.getUriForFile(requireContext(),
                    requireContext().getApplicationContext().getPackageName() + ".provider", file);
            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType(mime);
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.setClipData(android.content.ClipData.newRawUri(null, uri));
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(shareIntent, chooserTitle));
        } catch (Exception e) {
            Log.e(TAG, "Error sharing file", e);
            Toast.makeText(requireContext(), "Error sharing file: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Copy a file into the device's public Downloads folder, using {@link MediaStore.Downloads}
     * on Android Q+ or {@link Environment#DIRECTORY_DOWNLOADS} + {@link MediaScannerConnection}
     * on older versions. The operation runs on a background executor with a ProgressDialog
     * since large videos can take several seconds.
     */
    private void saveFileToDownloads(File src, String mime) {
        ProgressDialog dlg = new ProgressDialog(requireContext());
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
                if (getActivity() == null) return;
                requireActivity().runOnUiThread(() -> {
                    dlg.dismiss();
                    if (!isAdded()) return;
                    Toast.makeText(requireContext(), "Saved to Downloads: " + src.getName(),
                            Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                Log.e(TAG, "Save to Downloads failed", e);
                if (getActivity() == null) return;
                requireActivity().runOnUiThread(() -> {
                    dlg.dismiss();
                    if (!isAdded()) return;
                    Toast.makeText(requireContext(), "Save failed: " + e.getMessage(),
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
        Uri dst = requireContext().getContentResolver()
                .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        if (dst == null) throw new IOException("MediaStore.insert returned null");
        try (FileInputStream in = new FileInputStream(src);
             OutputStream out = requireContext().getContentResolver().openOutputStream(dst)) {
            if (out == null) throw new IOException("openOutputStream returned null");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.Downloads.IS_PENDING, 0);
        requireContext().getContentResolver().update(dst, done, null, null);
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
        MediaScannerConnection.scanFile(requireContext(),
                new String[]{dst.getAbsolutePath()},
                new String[]{mime},
                null);
    }

    @Override
    public void onResume() {
        super.onResume();
        loadSavedSurveys();  // Reload so a survey finished on another tab appears
    }

    /** Force a refresh of the list. Public: MainActivity calls it after a survey completes. */
    public void refreshSurveyList() {
        loadSavedSurveys();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        videoExportExecutor.shutdown();
        uploadStatusExecutor.shutdown();
    }
}
