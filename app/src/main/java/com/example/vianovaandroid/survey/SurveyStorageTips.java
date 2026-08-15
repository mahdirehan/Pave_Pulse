package com.example.vianovaandroid.survey;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.StatFs;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;

import com.example.vianovaandroid.R;
import com.example.vianovaandroid.SettingsActivity;

import java.io.File;

/**
 * Estimates survey storage needs and presents long-survey storage tips.
 * Used from the Home screen Help menu; estimation logic was previously in
 * {@link com.example.vianovaandroid.ui.survey.ActiveSurveyFragment}.
 */
public final class SurveyStorageTips {

    private static final String PREFS_SURVEY_SETTINGS = "survey_settings";
    private static final long ESTIMATED_IMAGE_SIZE_BYTES = 2L * 1024 * 1024;
    private static final float ESTIMATED_DISTANCE_KM = 10.0f;
    private static final long ESTIMATED_VIDEO_BYTES = 2L * 1024 * 1024 * 1024;
    private static final long METADATA_BYTES_PER_KM = 10L * 1024 * 1024;

    private SurveyStorageTips() {}

    public static final class StorageEstimate {
        public final long imageBytes;
        public final long videoBytes;
        public final long metadataBytes;
        public final long totalBytes;
        public final float surveyIntervalMeters;
        public final float estimatedDistanceKm;
        public final boolean videoEnabled;
        public final boolean detectionEnabled;

        StorageEstimate(long imageBytes, long videoBytes, long metadataBytes,
                        float surveyIntervalMeters, float estimatedDistanceKm,
                        boolean videoEnabled, boolean detectionEnabled) {
            this.imageBytes = imageBytes;
            this.videoBytes = videoBytes;
            this.metadataBytes = metadataBytes;
            this.totalBytes = imageBytes + videoBytes + metadataBytes;
            this.surveyIntervalMeters = surveyIntervalMeters;
            this.estimatedDistanceKm = estimatedDistanceKm;
            this.videoEnabled = videoEnabled;
            this.detectionEnabled = detectionEnabled;
        }
    }

    public static long getAvailableBytes(@NonNull Context context) {
        try {
            File ext = context.getExternalFilesDir(null);
            if (ext == null) {
                return Long.MAX_VALUE;
            }
            return new StatFs(ext.getPath()).getAvailableBytes();
        } catch (Exception e) {
            return Long.MAX_VALUE;
        }
    }

    @NonNull
    public static StorageEstimate estimateStorageNeeds(@NonNull Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_SURVEY_SETTINGS, Context.MODE_PRIVATE);
        float surveyInterval = prefs.getFloat(
                SettingsActivity.KEY_IRI_INTERVAL_METERS,
                SettingsActivity.DEFAULT_IRI_INTERVAL_METERS);
        boolean imageCaptureEnabled = prefs.getBoolean(SettingsActivity.KEY_ENABLE_IMAGE_CAPTURE, true);
        boolean videoEnabled = prefs.getBoolean(SettingsActivity.KEY_ENABLE_VIDEO, true);
        boolean detectionEnabled = prefs.getBoolean(SettingsActivity.KEY_ENABLE_DETECTION, true);

        int estimatedImages = (int) (ESTIMATED_DISTANCE_KM * 1000 / surveyInterval);
        long imageBytes = imageCaptureEnabled ? estimatedImages * ESTIMATED_IMAGE_SIZE_BYTES : 0;
        long videoBytes = videoEnabled ? ESTIMATED_VIDEO_BYTES : 0;
        long metadataBytes = (long) (ESTIMATED_DISTANCE_KM * METADATA_BYTES_PER_KM);

        return new StorageEstimate(
                imageBytes,
                videoBytes,
                metadataBytes,
                surveyInterval,
                ESTIMATED_DISTANCE_KM,
                videoEnabled,
                detectionEnabled);
    }

    @NonNull
    public static CharSequence buildTipsMessage(@NonNull Context context,
                                              long freeBytes,
                                              @NonNull StorageEstimate estimate) {
        long freeMb = freeBytes / (1024 * 1024);
        long estimateMb = estimate.totalBytes / (1024 * 1024);

        StringBuilder tips = new StringBuilder();
        tips.append(context.getString(R.string.storage_tips_header, freeMb, estimateMb));
        tips.append("\n\n");
        tips.append(context.getString(R.string.storage_tips_intro));
        tips.append("\n");

        if (estimate.surveyIntervalMeters < 20) {
            tips.append("\n• ");
            tips.append(context.getString(R.string.storage_tip_interval));
        }
        if (estimate.videoEnabled && estimate.videoBytes > 0) {
            tips.append("\n• ");
            tips.append(context.getString(R.string.storage_tip_video_quality));
            tips.append("\n• ");
            tips.append(context.getString(R.string.storage_tip_disable_video));
        }
        if (estimate.detectionEnabled) {
            tips.append("\n• ");
            tips.append(context.getString(R.string.storage_tip_detection));
        }

        return tips;
    }

    public static void showTipsDialog(@NonNull Context context,
                                      @NonNull CharSequence message) {
        new AlertDialog.Builder(context)
                .setTitle(R.string.storage_tips_title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(R.string.open_settings, (d, w) -> {
                    context.startActivity(new Intent(context, SettingsActivity.class));
                })
                .show();
    }
}
