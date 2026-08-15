package com.example.vianovaandroid.worker;

import android.content.Context;
import android.util.Log;

import com.example.vianovaandroid.telemetry.AppErrorLogger;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * VideoZipWorker - Background worker that packages a survey's mp4 files into a single
 * .zip archive in the app cache directory. Mirrors {@link ImageZipWorker}.
 *
 * <p>This worker is invoked ONLY when the survey videos folder contains 2+ files (the
 * rare watchdog-stop + resume case). For the common case of a single mp4 the export
 * flow shares the raw video file directly because H.264 is already maximally compressed
 * and ZIP-ing it offers no size reduction while burning ~10-30 s of CPU.
 */
public class VideoZipWorker extends Worker {

    private static final String TAG = "VideoZipWorker";

    public static final String KEY_SURVEY_ID    = "survey_id";
    public static final String KEY_SURVEY_NAME  = "survey_name";
    public static final String KEY_ZIP_PATH     = "zip_path";
    public static final String KEY_PROGRESS     = "progress";
    public static final String KEY_CURRENT_FILE = "current_file";
    public static final String KEY_VIDEO_COUNT  = "video_count";

    public VideoZipWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        String surveyId   = getInputData().getString(KEY_SURVEY_ID);
        String surveyName = getInputData().getString(KEY_SURVEY_NAME);

        if (surveyId == null || surveyName == null) {
            Log.e(TAG, "Missing survey ID or name");
            return Result.failure();
        }

        try {
            File videosDir = new File(getApplicationContext().getExternalFilesDir(null),
                    "surveys/" + surveyId + "/videos");

            if (!videosDir.exists()) {
                Log.e(TAG, "Videos directory does not exist: " + videosDir.getPath());
                return Result.failure(new Data.Builder()
                        .putString("error", "Videos folder not found")
                        .build());
            }

            File[] videos = videosDir.listFiles((dir, name) ->
                    name.toLowerCase().endsWith(".mp4"));

            if (videos == null || videos.length == 0) {
                Log.e(TAG, "No mp4 files found in videos folder");
                return Result.failure(new Data.Builder()
                        .putString("error", "No videos found")
                        .build());
            }

            Log.d(TAG, "Found " + videos.length + " video file(s) to zip");

            String sanitizedName = surveyName.replaceAll("[^a-zA-Z0-9_-]", "_");
            File zipFile = new File(getApplicationContext().getCacheDir(),
                    sanitizedName + "_video_" + System.currentTimeMillis() + ".zip");

            createZipFile(zipFile, videos);

            Log.d(TAG, "Video ZIP created: " + zipFile.getPath()
                    + " (" + (zipFile.length() / 1024) + " KB)");

            Data output = new Data.Builder()
                    .putString(KEY_ZIP_PATH, zipFile.getAbsolutePath())
                    .putInt(KEY_VIDEO_COUNT, videos.length)
                    .build();
            return Result.success(output);

        } catch (Exception e) {
            Log.e(TAG, "Video ZIP creation failed", e);
            AppErrorLogger.recordError(getApplicationContext(), e, TAG);
            return Result.failure(new Data.Builder()
                    .putString("error", e.getMessage())
                    .build());
        }
    }

    private void createZipFile(File zipFile, File[] videos) throws IOException {
        byte[] buffer = new byte[8192];
        try (ZipOutputStream zos = new ZipOutputStream(
                new BufferedOutputStream(new FileOutputStream(zipFile)))) {
            for (int i = 0; i < videos.length; i++) {
                File video = videos[i];

                int progress = ((i + 1) * 100) / videos.length;
                setProgressAsync(new Data.Builder()
                        .putInt(KEY_PROGRESS, progress)
                        .putString(KEY_CURRENT_FILE, video.getName())
                        .build());

                try (FileInputStream fis = new FileInputStream(video)) {
                    ZipEntry entry = new ZipEntry(video.getName());
                    zos.putNextEntry(entry);
                    int length;
                    while ((length = fis.read(buffer)) > 0) {
                        zos.write(buffer, 0, length);
                    }
                    zos.closeEntry();
                }

                Log.d(TAG, String.format("Added to ZIP: %s (%d/%d)",
                        video.getName(), i + 1, videos.length));
            }
        }
    }
}
