package com.example.vianovaandroid.worker;

import com.example.vianovaandroid.settings.SettingsKeys;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.work.Data;
import androidx.work.ForegroundInfo;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.vianovaandroid.R;
import com.example.vianovaandroid.detection.DetectionMetadata;
import com.example.vianovaandroid.telemetry.AppErrorLogger;
import com.example.vianovaandroid.video.DetectionTimeline;
import com.example.vianovaandroid.video.VideoOverlayProcessor;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

/**
 * Run {@link VideoOverlayProcessor} on a completed survey's raw mp4 so the
 * exported video has bounding boxes + class labels baked in.
 *
 * <p>Scheduled by {@code MainActivity.saveSurvey} after the survey is
 * persisted. Reads {@code surveys/&lt;id&gt;/videos/video_*.mp4} as input
 * and writes {@code video_*_overlay.mp4} next to it. On success the
 * raw video is replaced (renamed) by the overlay version so the rest of
 * the app (Survey History playback, export, share) automatically picks up
 * the annotated MP4 without any path changes elsewhere.
 *
 * <p>Runs as a foreground worker because hardware video encoding can take
 * tens of seconds and we don't want it killed by Doze.
 *
 * <p>Skipped (returns success with no work) when:
 * <ul>
 *   <li>No video file exists for the survey</li>
 *   <li>No detections.json exists (detection was off / nothing seen)</li>
 *   <li>The detection log is empty</li>
 *   <li>An {@code _overlay.mp4} marker already exists (idempotent re-runs)</li>
 * </ul>
 */
public class VideoOverlayWorker extends Worker {

    private static final String TAG = "VideoOverlayWorker";

    public static final String KEY_SURVEY_ID      = "surveyId";
    public static final String KEY_SURVEY_NAME    = "surveyName";
    public static final String KEY_OUTPUT_PATH    = "outputPath";
    public static final String KEY_FRAMES         = "frames";
    public static final String KEY_FRAMES_OVERLAY = "framesWithOverlay";
    public static final String KEY_ELAPSED_MS     = "elapsedMs";
    public static final String KEY_PROGRESS       = "progress";
    public static final String KEY_ERROR          = "error";

    private static final String CHANNEL_ID    = "video_overlay_processing";
    private static final String CHANNEL_NAME  = "Video Overlay Processing";
    private static final int    NOTIF_ID      = 5001;

    /** Marker suffix used for the post-processed output and the "done" flag. */
    private static final String OVERLAY_SUFFIX = "_overlay.mp4";

    public VideoOverlayWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        String surveyId = getInputData().getString(KEY_SURVEY_ID);
        String surveyName = getInputData().getString(KEY_SURVEY_NAME);
        if (surveyId == null) {
            return failure("Missing surveyId");
        }

        Context ctx = getApplicationContext();
        File externalDir = ctx.getExternalFilesDir(null);
        if (externalDir == null) {
            return failure("External files dir unavailable");
        }

        File surveyDir = new File(externalDir, "surveys/" + surveyId);
        File videosDir = new File(surveyDir, "videos");
        File detectionsJson = new File(surveyDir, "detections.json");

        if (!detectionsJson.exists()) {
            Log.i(TAG, "No detections.json for " + surveyId + " - skipping overlay");
            return Result.success();
        }
        if (!videosDir.isDirectory()) {
            Log.i(TAG, "No videos dir for " + surveyId + " - skipping overlay");
            return Result.success();
        }

        File rawVideo = pickInputVideo(videosDir);
        if (rawVideo == null) {
            Log.i(TAG, "No suitable input mp4 for " + surveyId + " - skipping overlay");
            return Result.success();
        }

        // Idempotency guard: if the file already ends in _overlay.mp4 we've
        // processed it before. Don't re-encode a re-encode.
        if (rawVideo.getName().endsWith(OVERLAY_SUFFIX)) {
            Log.i(TAG, "Video already overlaid for " + surveyId + " - skipping");
            return Result.success();
        }

        List<DetectionMetadata> detections;
        try {
            detections = parseDetections(detectionsJson);
        } catch (Exception e) {
            Log.e(TAG, "Failed to parse detections.json", e);
            AppErrorLogger.recordError(ctx, e, TAG);
            return failure("Could not read detections: " + e.getMessage());
        }
        if (detections.isEmpty()) {
            Log.i(TAG, "Detection log empty for " + surveyId + " - skipping overlay");
            return Result.success();
        }

        DetectionTimeline timeline = DetectionTimeline.build(detections);
        long videoStartMs = DetectionTimeline.parseVideoStartMs(rawVideo);

        // Honour the user's "show confidence on labels" preference. Default false.
        boolean showConfidence = ctx.getSharedPreferences("survey_settings", Context.MODE_PRIVATE)
                .getBoolean(SettingsKeys.KEY_SHOW_CONFIDENCE, false);

        // Output sits next to the raw mp4; we replace the raw on success.
        String baseName = stripExtension(rawVideo.getName());
        File overlayFile = new File(videosDir, baseName + OVERLAY_SUFFIX);

        try { setForegroundAsync(buildForegroundInfo(surveyName, 0)); }
        catch (Throwable t) { Log.w(TAG, "setForegroundAsync failed", t); }

        VideoOverlayProcessor proc = new VideoOverlayProcessor(
                rawVideo, overlayFile, timeline, videoStartMs, showConfidence,
                new VideoOverlayProcessor.ProgressCallback() {
                    @Override
                    public void onProgress(int percent) {
                        setProgressAsync(new Data.Builder()
                                .putInt(KEY_PROGRESS, percent).build());
                        try {
                            setForegroundAsync(buildForegroundInfo(surveyName, percent));
                        } catch (Throwable ignored) {
                            // Foreground updates are best-effort.
                        }
                    }

                    @Override
                    public boolean isCancelled() {
                        return isStopped();
                    }
                });

        VideoOverlayProcessor.Result result = proc.process();
        if (!result.success) {
            // Clean up partial file so a retry isn't confused.
            if (overlayFile.exists() && !overlayFile.delete()) {
                Log.w(TAG, "Could not delete partial overlay file: " + overlayFile);
            }
            return failure("Overlay processing failed: " + result.error);
        }

        // Atomically swap: rename raw -> .raw.mp4 (keep as backup until success
        // confirmed), then rename overlay -> raw name so downstream code finds it.
        File backup = new File(videosDir, baseName + ".raw.mp4");
        boolean renamed = rawVideo.renameTo(backup);
        if (!renamed) {
            Log.w(TAG, "Could not move raw to backup; leaving both files in place");
            return Result.success(new Data.Builder()
                    .putString(KEY_OUTPUT_PATH, overlayFile.getAbsolutePath())
                    .putInt(KEY_FRAMES, result.framesProcessed)
                    .putInt(KEY_FRAMES_OVERLAY, result.framesWithOverlay)
                    .putLong(KEY_ELAPSED_MS, result.elapsedMs)
                    .build());
        }
        if (!overlayFile.renameTo(rawVideo)) {
            // Restore the original name.
            backup.renameTo(rawVideo);
            return failure("Could not promote overlay file to raw video name");
        }
        // Retain raw backup (.raw.mp4) for cloud upload alongside overlay-final video.
        if (backup.exists()) {
            Log.d(TAG, "Retained raw backup for upload: " + backup.getAbsolutePath());
        }

        return Result.success(new Data.Builder()
                .putString(KEY_OUTPUT_PATH, rawVideo.getAbsolutePath())
                .putInt(KEY_FRAMES, result.framesProcessed)
                .putInt(KEY_FRAMES_OVERLAY, result.framesWithOverlay)
                .putLong(KEY_ELAPSED_MS, result.elapsedMs)
                .build());
    }

    // ==================== helpers ====================

    /** Pick the most recently modified mp4 in the survey's videos dir. */
    @androidx.annotation.Nullable
    private static File pickInputVideo(@NonNull File videosDir) {
        File[] files = videosDir.listFiles((dir, name) ->
                name != null && name.endsWith(".mp4") && !name.endsWith(".raw.mp4"));
        if (files == null || files.length == 0) return null;
        File best = files[0];
        for (File f : files) {
            if (f.lastModified() > best.lastModified()) best = f;
        }
        return best;
    }

    @NonNull
    private static List<DetectionMetadata> parseDetections(@NonNull File jsonFile)
            throws Exception {
        Gson gson = new Gson();
        Type listType = new TypeToken<ArrayList<DetectionMetadata>>(){}.getType();
        try (BufferedReader reader = new BufferedReader(new FileReader(jsonFile))) {
            List<DetectionMetadata> list = gson.fromJson(reader, listType);
            return list != null ? list : new ArrayList<>();
        }
    }

    @NonNull
    private static String stripExtension(@NonNull String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    @NonNull
    private ForegroundInfo buildForegroundInfo(@androidx.annotation.Nullable String surveyName,
                                               int percent) {
        Context ctx = getApplicationContext();
        ensureChannel(ctx);
        String title = "Processing video overlays";
        String content = (surveyName != null ? surveyName + " - " : "")
                + percent + "% complete";

        Notification notif = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_recording)
                .setContentTitle(title)
                .setContentText(content)
                .setProgress(100, percent, percent <= 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return new ForegroundInfo(NOTIF_ID, notif,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        }
        return new ForegroundInfo(NOTIF_ID, notif);
    }

    private static void ensureChannel(@NonNull Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Shows progress while burning detection boxes into recorded video.");
        nm.createNotificationChannel(ch);
    }

    @NonNull
    private Result failure(@NonNull String error) {
        Log.w(TAG, "Video overlay failed: " + error);
        return Result.failure(new Data.Builder().putString(KEY_ERROR, error).build());
    }
}
