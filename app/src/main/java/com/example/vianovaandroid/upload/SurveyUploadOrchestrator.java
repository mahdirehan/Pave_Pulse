package com.example.vianovaandroid.upload;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.example.vianovaandroid.data.SupabaseClient;
import com.example.vianovaandroid.data.SurveyData;
import com.example.vianovaandroid.data.WebUiInternalClient;
import com.example.vianovaandroid.survey.SurveyCatalog;
import com.example.vianovaandroid.telemetry.AppErrorLogger;

import org.json.JSONObject;

import java.io.File;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Staged cloud upload: survey row → images → videos (raw + overlay) → private sensor archive.
 */
public class SurveyUploadOrchestrator {

    private static final String TAG = "SurveyUploadOrchestrator";
    private static final long OVERLAY_WAIT_MS = TimeUnit.MINUTES.toMillis(15);

    public interface Callback {
        void onStageComplete(@NonNull String stage);

        void onComplete(@NonNull SurveyUploadStages stages, @NonNull JSONObject surveyRecord);

        void onError(@NonNull String stage, @NonNull String message);
    }

    private final Context context;
    private final SupabaseClient supabaseClient;
    private final WebUiInternalClient internalClient;

    public SurveyUploadOrchestrator(@NonNull Context context) {
        this.context = context.getApplicationContext();
        this.supabaseClient = SupabaseClient.getInstance(context);
        this.internalClient = new WebUiInternalClient(context);
    }

    public void uploadAll(@NonNull SurveyData survey, @NonNull Callback callback) {
        SurveyUploadStages stages = SurveyCatalog.loadUploadStages(context, survey.getSurveyId());
        if (stages.supabaseSurveyId == null && survey.getSupabaseSurveyId() != null) {
            stages.supabaseSurveyId = survey.getSupabaseSurveyId();
        }

        if (stages.surveyUploaded && stages.supabaseSurveyId != null) {
            continueAfterSurvey(survey, stages, callback);
            return;
        }

        supabaseClient.upsertSurveyRow(survey, new SupabaseClient.SupabaseCallback() {
            @Override
            public void onSuccess(JSONObject result) {
                try {
                    int surveyDbId = result.getInt("id");
                    stages.surveyUploaded = true;
                    stages.supabaseSurveyId = surveyDbId;
                    SurveyCatalog.persistUploadStages(context, survey.getSurveyId(), stages);
                    callback.onStageComplete(SurveyUploadStages.STAGE_SURVEY);
                    continueAfterSurvey(survey, stages, callback);
                } catch (Exception e) {
                    AppErrorLogger.recordError(context, e, TAG);
                    callback.onError(SurveyUploadStages.STAGE_SURVEY, e.getMessage());
                }
            }

            @Override
            public void onError(String message) {
                stages.lastError = message;
                SurveyCatalog.persistUploadStages(context, survey.getSurveyId(), stages);
                callback.onError(SurveyUploadStages.STAGE_SURVEY, message);
            }
        });
    }

    private void continueAfterSurvey(
            @NonNull SurveyData survey,
            @NonNull SurveyUploadStages stages,
            @NonNull Callback callback
    ) {
        if (stages.supabaseSurveyId == null) {
            callback.onError(SurveyUploadStages.STAGE_SURVEY, "Missing Supabase survey id");
            return;
        }

        final int surveyDbId = stages.supabaseSurveyId;

        if (stages.imagesUploaded) {
            continueAfterImages(survey, stages, surveyDbId, callback);
            return;
        }

        File imagesDir = new File(
                context.getExternalFilesDir(null),
                "surveys/" + survey.getSurveyId() + "/images"
        );
        supabaseClient.uploadSurveyImages(
                survey.getSurveyId(),
                surveyDbId,
                imagesDir,
                new SupabaseClient.SupabaseCallback() {
                    @Override
                    public void onSuccess(JSONObject result) {
                        stages.imagesUploaded = true;
                        SurveyCatalog.persistUploadStages(context, survey.getSurveyId(), stages);
                        callback.onStageComplete(SurveyUploadStages.STAGE_IMAGES);
                        continueAfterImages(survey, stages, surveyDbId, callback);
                    }

                    @Override
                    public void onError(String message) {
                        Log.e(TAG, "Image upload stage failed: " + message);
                        stages.lastError = message;
                        SurveyCatalog.persistUploadStages(context, survey.getSurveyId(), stages);
                        callback.onError(SurveyUploadStages.STAGE_IMAGES, message);
                    }
                }
        );
    }

    private void continueAfterImages(
            @NonNull SurveyData survey,
            @NonNull SurveyUploadStages stages,
            int surveyDbId,
            @NonNull Callback callback
    ) {
        if (stages.detectionsUploaded) {
            continueAfterDetections(survey, stages, surveyDbId, callback);
            return;
        }

        File surveyDir = new File(
                context.getExternalFilesDir(null),
                "surveys/" + survey.getSurveyId()
        );
        boolean pciMode = false;
        try {
            File metadataFile = new File(surveyDir, "metadata.json");
            if (metadataFile.exists()) {
                StringBuilder sb = new StringBuilder();
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.FileReader(metadataFile))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                }
                pciMode = new JSONObject(sb.toString()).optBoolean("pciMode", false);
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not read pciMode from metadata", e);
        }

        supabaseClient.uploadSurveyDetections(
                survey.getSurveyId(),
                surveyDbId,
                surveyDir,
                pciMode,
                new SupabaseClient.SupabaseCallback() {
                    @Override
                    public void onSuccess(JSONObject result) {
                        stages.detectionsUploaded = true;
                        SurveyCatalog.persistUploadStages(context, survey.getSurveyId(), stages);
                        callback.onStageComplete(SurveyUploadStages.STAGE_DETECTIONS);
                        continueAfterDetections(survey, stages, surveyDbId, callback);
                    }

                    @Override
                    public void onError(String message) {
                        // Match finishWithDetections: detections are best-effort.
                        Log.e(TAG, "Detections stage failed (continuing): " + message);
                        stages.detectionsUploaded = true;
                        stages.lastError = message;
                        SurveyCatalog.persistUploadStages(context, survey.getSurveyId(), stages);
                        callback.onStageComplete(SurveyUploadStages.STAGE_DETECTIONS);
                        continueAfterDetections(survey, stages, surveyDbId, callback);
                    }
                }
        );
    }

    private void continueAfterDetections(
            @NonNull SurveyData survey,
            @NonNull SurveyUploadStages stages,
            int surveyDbId,
            @NonNull Callback callback
    ) {
        if (stages.videoUploaded) {
            continueAfterVideo(survey, stages, surveyDbId, callback);
            return;
        }

        waitForOverlayThenUploadVideo(survey, stages, surveyDbId, callback);
    }

    private void waitForOverlayThenUploadVideo(
            @NonNull SurveyData survey,
            @NonNull SurveyUploadStages stages,
            int surveyDbId,
            @NonNull Callback callback
    ) {
        File videosDir = new File(
                context.getExternalFilesDir(null),
                "surveys/" + survey.getSurveyId() + "/videos"
        );
        if (!hasUploadableVideo(videosDir)) {
            stages.videoUploaded = true;
            SurveyCatalog.persistUploadStages(context, survey.getSurveyId(), stages);
            callback.onStageComplete(SurveyUploadStages.STAGE_VIDEO);
            continueAfterVideo(survey, stages, surveyDbId, callback);
            return;
        }

        new Thread(() -> {
            long deadline = System.currentTimeMillis() + OVERLAY_WAIT_MS;
            while (System.currentTimeMillis() < deadline) {
                if (!isOverlayWorkerRunning(survey.getSurveyId())) {
                    break;
                }
                try {
                    Thread.sleep(2000L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }

            internalClient.uploadSurveyVideosIfPresent(
                    survey.getSurveyId(),
                    surveyDbId,
                    videosDir,
                    new WebUiInternalClient.UploadCallback() {
                        @Override
                        public void onSuccess() {
                            stages.videoUploaded = true;
                            SurveyCatalog.persistUploadStages(context, survey.getSurveyId(), stages);
                            callback.onStageComplete(SurveyUploadStages.STAGE_VIDEO);
                            continueAfterVideo(survey, stages, surveyDbId, callback);
                        }

                        @Override
                        public void onError(String message) {
                            stages.lastError = message;
                            SurveyCatalog.persistUploadStages(context, survey.getSurveyId(), stages);
                            callback.onError(SurveyUploadStages.STAGE_VIDEO, message);
                        }
                    }
            );
        }, "video-upload-wait").start();
    }

    private void continueAfterVideo(
            @NonNull SurveyData survey,
            @NonNull SurveyUploadStages stages,
            int surveyDbId,
            @NonNull Callback callback
    ) {
        if (stages.sensorUploaded) {
            finishSuccess(survey, stages, callback);
            return;
        }

        File samplesFile = new File(
                context.getExternalFilesDir(null),
                "surveys/" + survey.getSurveyId() + "/iri_samples.jsonl"
        );
        internalClient.uploadIriSamplesIfPresent(
                survey.getSurveyId(),
                surveyDbId,
                samplesFile,
                new WebUiInternalClient.UploadCallback() {
                    @Override
                    public void onSuccess() {
                        stages.sensorUploaded = true;
                        SurveyCatalog.persistUploadStages(context, survey.getSurveyId(), stages);
                        callback.onStageComplete(SurveyUploadStages.STAGE_SENSOR);
                        finishSuccess(survey, stages, callback);
                    }

                    @Override
                    public void onError(String message) {
                        stages.lastError = message;
                        SurveyCatalog.persistUploadStages(context, survey.getSurveyId(), stages);
                        callback.onError(SurveyUploadStages.STAGE_SENSOR, message);
                    }
                }
        );
    }

    private void finishSuccess(
            @NonNull SurveyData survey,
            @NonNull SurveyUploadStages stages,
            @NonNull Callback callback
    ) {
        try {
            if (stages.isFullyComplete() && stages.supabaseSurveyId != null) {
                SurveyCatalog.markUploaded(context, survey.getSurveyId(), stages.supabaseSurveyId);
            }
            JSONObject record = new JSONObject();
            record.put("id", stages.supabaseSurveyId);
            callback.onComplete(stages, record);
        } catch (Exception e) {
            AppErrorLogger.recordError(context, e, TAG);
            callback.onError("finalize", e.getMessage());
        }
    }

    private static boolean hasUploadableVideo(@NonNull File videosDir) {
        if (!videosDir.exists()) {
            return false;
        }
        File[] files = videosDir.listFiles((dir, name) ->
                name != null && name.endsWith(".mp4"));
        return files != null && files.length > 0;
    }

    private boolean isOverlayWorkerRunning(@NonNull String surveyId) {
        try {
            List<WorkInfo> infos = WorkManager.getInstance(context)
                    .getWorkInfosByTag("video_overlay_" + surveyId)
                    .get();
            for (WorkInfo info : infos) {
                WorkInfo.State state = info.getState();
                if (state == WorkInfo.State.RUNNING || state == WorkInfo.State.ENQUEUED) {
                    return true;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not query overlay worker state", e);
        }
        return false;
    }
}
