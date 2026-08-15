package com.example.vianovaandroid.worker;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.vianovaandroid.data.WebUiInternalClient;
import com.example.vianovaandroid.telemetry.AppErrorLogger;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Background worker that uploads survey video variants (raw + overlay) via the internal API.
 */
public class VideoUploadWorker extends Worker {

    private static final String TAG = "VideoUploadWorker";

    public static final String KEY_CLIENT_SURVEY_ID = "client_survey_id";
    public static final String KEY_SUPABASE_SURVEY_ID = "supabase_survey_id";
    public static final String KEY_ERROR = "error";

    public VideoUploadWorker(@NonNull android.content.Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        String clientSurveyId = getInputData().getString(KEY_CLIENT_SURVEY_ID);
        int supabaseSurveyId = getInputData().getInt(KEY_SUPABASE_SURVEY_ID, -1);

        if (clientSurveyId == null || supabaseSurveyId <= 0) {
            return Result.failure();
        }

        File videosDir = new File(
                getApplicationContext().getExternalFilesDir(null),
                "surveys/" + clientSurveyId + "/videos"
        );

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> errorRef = new AtomicReference<>();

        WebUiInternalClient client = new WebUiInternalClient(getApplicationContext());
        client.uploadSurveyVideosIfPresent(
                clientSurveyId,
                supabaseSurveyId,
                videosDir,
                new WebUiInternalClient.UploadCallback() {
                    @Override
                    public void onSuccess() {
                        latch.countDown();
                    }

                    @Override
                    public void onError(String message) {
                        errorRef.set(message);
                        latch.countDown();
                    }
                }
        );

        try {
            if (!latch.await(20, TimeUnit.MINUTES)) {
                return Result.failure(new Data.Builder()
                        .putString(KEY_ERROR, "Video upload timed out")
                        .build());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            AppErrorLogger.recordError(getApplicationContext(), e, TAG);
            return Result.failure();
        }

        String error = errorRef.get();
        if (error != null) {
            Log.e(TAG, "Video upload failed: " + error);
            return Result.failure(new Data.Builder().putString(KEY_ERROR, error).build());
        }

        return Result.success();
    }
}
