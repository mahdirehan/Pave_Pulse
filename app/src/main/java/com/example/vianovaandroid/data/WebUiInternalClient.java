package com.example.vianovaandroid.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;

import com.example.vianovaandroid.telemetry.AppErrorLogger;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Internal API client for Web UI server (private sensor archive upload).
 * Coefficients and replay logic stay on the server; mobile only uploads raw samples.
 */
public class WebUiInternalClient {

    private static final String TAG = "WebUiInternalClient";
    private static final String PREFS = "web_ui_server_prefs";
    private static final String KEY_BASE_URL = "web_ui_server_url";
    private static final String KEY_INTERNAL_API_KEY = "internal_api_key";
    private static final String DEFAULT_BASE_URL = "http://10.0.2.2:3001";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final MediaType NDJSON = MediaType.parse("application/x-ndjson");
    private static final MediaType MP4 = MediaType.parse("video/mp4");

    private final Context context;
    private final OkHttpClient client;
    private final Handler mainHandler;

    public interface UploadCallback {
        void onSuccess();
        void onError(String message);
    }

    public WebUiInternalClient(Context context) {
        this.context = context.getApplicationContext();
        this.client = new OkHttpClient.Builder()
                .connectTimeout(60, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.MINUTES)
                .build();
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    @NonNull
    private String baseUrl() {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL).replaceAll("/$", "");
    }

    @NonNull
    private String internalApiKey() {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getString(KEY_INTERNAL_API_KEY, "");
    }

    public void uploadIriSamplesIfPresent(
            @NonNull String clientSurveyId,
            int supabaseSurveyId,
            @NonNull File samplesFile,
            @NonNull UploadCallback callback
    ) {
        if (!samplesFile.exists() || samplesFile.length() == 0) {
            callback.onSuccess();
            return;
        }

        String apiKey = internalApiKey();
        if (apiKey.isEmpty()) {
            Log.w(TAG, "Internal API key not configured; skipping private sensor upload");
            callback.onSuccess();
            return;
        }

        try {
            JSONObject body = new JSONObject();
            body.put("supabase_survey_id", supabaseSurveyId);

            Request urlRequest = new Request.Builder()
                    .url(baseUrl() + "/api/internal/surveys/" + clientSurveyId + "/sensor-upload-url")
                    .post(RequestBody.create(JSON, body.toString()))
                    .addHeader("Content-Type", "application/json")
                    .addHeader("X-Internal-Api-Key", apiKey)
                    .build();

            client.newCall(urlRequest).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    Log.e(TAG, "sensor-upload-url failed", e);
                    AppErrorLogger.recordError(context, e, TAG);
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                    String responseBody = response.body() != null ? response.body().string() : "";
                    if (!response.isSuccessful()) {
                        mainHandler.post(() -> callback.onError("Upload URL failed: " + responseBody));
                        return;
                    }

                    try {
                        JSONObject json = new JSONObject(responseBody);
                        String signedUrl = json.getString("signed_url");
                        String storagePath = json.getString("path");
                        uploadFileAndRegister(
                                signedUrl,
                                storagePath,
                                clientSurveyId,
                                supabaseSurveyId,
                                samplesFile,
                                callback
                        );
                    } catch (Exception e) {
                        AppErrorLogger.recordError(context, e, TAG);
                        mainHandler.post(() -> callback.onError(e.getMessage()));
                    }
                }
            });
        } catch (Exception e) {
            AppErrorLogger.recordError(context, e, TAG);
            callback.onError(e.getMessage());
        }
    }

    private void uploadFileAndRegister(
            String signedUrl,
            String storagePath,
            String clientSurveyId,
            int supabaseSurveyId,
            File samplesFile,
            UploadCallback callback
    ) throws IOException {
        byte[] bytes;
        try (FileInputStream in = new FileInputStream(samplesFile)) {
            bytes = new byte[(int) samplesFile.length()];
            int read = in.read(bytes);
            if (read <= 0) {
                mainHandler.post(callback::onSuccess);
                return;
            }
            if (read < bytes.length) {
                byte[] trimmed = new byte[read];
                System.arraycopy(bytes, 0, trimmed, 0, read);
                bytes = trimmed;
            }
        } catch (IOException e) {
            AppErrorLogger.recordError(context, e, TAG);
            callback.onError(e.getMessage());
            return;
        }
        Request uploadRequest = new Request.Builder()
                .url(signedUrl)
                .put(RequestBody.create(NDJSON, bytes))
                .addHeader("Content-Type", "application/x-ndjson")
                .build();

        client.newCall(uploadRequest).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                AppErrorLogger.recordError(context, e, TAG);
                mainHandler.post(() -> callback.onError(e.getMessage()));
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                String uploadBody = response.body() != null ? response.body().string() : "";
                if (!response.isSuccessful()) {
                    mainHandler.post(() -> callback.onError("Storage upload failed: " + uploadBody));
                    return;
                }

                registerArchive(clientSurveyId, supabaseSurveyId, storagePath, countLines(samplesFile), callback);
            }
        });
    }

    private void registerArchive(
            String clientSurveyId,
            int supabaseSurveyId,
            String storagePath,
            int sampleCount,
            UploadCallback callback
    ) {
        try {
            JSONObject body = new JSONObject();
            body.put("client_survey_id", clientSurveyId);
            body.put("supabase_survey_id", supabaseSurveyId);
            body.put("storage_path", storagePath);
            body.put("sample_count", sampleCount);
            body.put("format", "iri_samples_v1");

            Request request = new Request.Builder()
                    .url(baseUrl() + "/api/internal/surveys/sensor-archive/register")
                    .post(RequestBody.create(JSON, body.toString()))
                    .addHeader("Content-Type", "application/json")
                    .addHeader("X-Internal-Api-Key", internalApiKey())
                    .build();

            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    AppErrorLogger.recordError(context, e, TAG);
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                    if (response.isSuccessful()) {
                        mainHandler.post(callback::onSuccess);
                    } else {
                        String err = response.body() != null ? response.body().string() : "register failed";
                        mainHandler.post(() -> callback.onError(err));
                    }
                }
            });
        } catch (Exception e) {
            AppErrorLogger.recordError(context, e, TAG);
            callback.onError(e.getMessage());
        }
    }

    private static int countLines(File file) {
        int count = 0;
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) {
                    count++;
                }
            }
        } catch (IOException e) {
            return 0;
        }
        return count;
    }

    /**
     * Upload raw and overlay MP4 variants when present in the survey videos directory.
     */
    public void uploadSurveyVideosIfPresent(
            @NonNull String clientSurveyId,
            int supabaseSurveyId,
            @NonNull File videosDir,
            @NonNull UploadCallback callback
    ) {
        String apiKey = internalApiKey();
        if (apiKey.isEmpty()) {
            Log.w(TAG, "Internal API key not configured; skipping video upload");
            callback.onSuccess();
            return;
        }

        List<VideoUploadItem> items = collectVideoUploadItems(videosDir);
        if (items.isEmpty()) {
            callback.onSuccess();
            return;
        }

        uploadVideoItems(clientSurveyId, supabaseSurveyId, items, 0, callback);
    }

    private void uploadVideoItems(
            @NonNull String clientSurveyId,
            int supabaseSurveyId,
            @NonNull List<VideoUploadItem> items,
            int index,
            @NonNull UploadCallback callback
    ) {
        if (index >= items.size()) {
            callback.onSuccess();
            return;
        }

        VideoUploadItem item = items.get(index);
        try {
            JSONObject body = new JSONObject();
            body.put("supabase_survey_id", supabaseSurveyId);
            body.put("variant", item.variant);
            body.put("filename", item.file.getName());

            Request urlRequest = new Request.Builder()
                    .url(baseUrl() + "/api/internal/surveys/" + clientSurveyId + "/video-upload-url")
                    .post(RequestBody.create(JSON, body.toString()))
                    .addHeader("Content-Type", "application/json")
                    .addHeader("X-Internal-Api-Key", internalApiKey())
                    .build();

            client.newCall(urlRequest).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    AppErrorLogger.recordError(context, e, TAG);
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                    String responseBody = response.body() != null ? response.body().string() : "";
                    if (!response.isSuccessful()) {
                        mainHandler.post(() -> callback.onError("Video upload URL failed: " + responseBody));
                        return;
                    }

                    try {
                        JSONObject json = new JSONObject(responseBody);
                        String signedUrl = json.getString("signed_url");
                        String storagePath = json.getString("path");
                        uploadVideoFileAndRegister(
                                signedUrl,
                                storagePath,
                                clientSurveyId,
                                supabaseSurveyId,
                                item,
                                () -> uploadVideoItems(clientSurveyId, supabaseSurveyId, items, index + 1, callback),
                                callback
                        );
                    } catch (Exception e) {
                        AppErrorLogger.recordError(context, e, TAG);
                        mainHandler.post(() -> callback.onError(e.getMessage()));
                    }
                }
            });
        } catch (Exception e) {
            AppErrorLogger.recordError(context, e, TAG);
            callback.onError(e.getMessage());
        }
    }

    private void uploadVideoFileAndRegister(
            String signedUrl,
            String storagePath,
            String clientSurveyId,
            int supabaseSurveyId,
            VideoUploadItem item,
            Runnable onItemSuccess,
            UploadCallback callback
    ) throws IOException {
        byte[] bytes;
        try (FileInputStream in = new FileInputStream(item.file)) {
            long len = item.file.length();
            if (len > Integer.MAX_VALUE) {
                mainHandler.post(() -> callback.onError("Video file too large: " + item.file.getName()));
                return;
            }
            bytes = new byte[(int) len];
            int read = in.read(bytes);
            if (read <= 0) {
                onItemSuccess.run();
                return;
            }
            if (read < bytes.length) {
                byte[] trimmed = new byte[read];
                System.arraycopy(bytes, 0, trimmed, 0, read);
                bytes = trimmed;
            }
        }

        Request uploadRequest = new Request.Builder()
                .url(signedUrl)
                .put(RequestBody.create(MP4, bytes))
                .addHeader("Content-Type", "video/mp4")
                .build();

        client.newCall(uploadRequest).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                AppErrorLogger.recordError(context, e, TAG);
                mainHandler.post(() -> callback.onError(e.getMessage()));
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                String uploadBody = response.body() != null ? response.body().string() : "";
                if (!response.isSuccessful()) {
                    mainHandler.post(() -> callback.onError("Video storage upload failed: " + uploadBody));
                    return;
                }

                registerVideoArchive(
                        clientSurveyId,
                        supabaseSurveyId,
                        item.variant,
                        storagePath,
                        item.file.getName(),
                        item.durationMs,
                        item.file.length(),
                        onItemSuccess,
                        callback
                );
            }
        });
    }

    private void registerVideoArchive(
            String clientSurveyId,
            int supabaseSurveyId,
            String variant,
            String storagePath,
            String filename,
            long durationMs,
            long sizeBytes,
            Runnable onSuccess,
            UploadCallback callback
    ) {
        try {
            JSONObject body = new JSONObject();
            body.put("client_survey_id", clientSurveyId);
            body.put("supabase_survey_id", supabaseSurveyId);
            body.put("variant", variant);
            body.put("storage_path", storagePath);
            body.put("filename", filename);
            body.put("duration_ms", durationMs);
            body.put("size_bytes", sizeBytes);

            Request request = new Request.Builder()
                    .url(baseUrl() + "/api/internal/surveys/video-archive/register")
                    .post(RequestBody.create(JSON, body.toString()))
                    .addHeader("Content-Type", "application/json")
                    .addHeader("X-Internal-Api-Key", internalApiKey())
                    .build();

            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    AppErrorLogger.recordError(context, e, TAG);
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                    if (response.isSuccessful()) {
                        mainHandler.post(onSuccess::run);
                    } else {
                        String err = response.body() != null ? response.body().string() : "video register failed";
                        mainHandler.post(() -> callback.onError(err));
                    }
                }
            });
        } catch (Exception e) {
            AppErrorLogger.recordError(context, e, TAG);
            callback.onError(e.getMessage());
        }
    }

    @NonNull
    private static List<VideoUploadItem> collectVideoUploadItems(@NonNull File videosDir) {
        List<VideoUploadItem> items = new ArrayList<>();
        if (!videosDir.exists()) {
            return items;
        }

        File[] rawFiles = videosDir.listFiles((dir, name) ->
                name != null && name.endsWith(".raw.mp4"));
        if (rawFiles != null) {
            for (File raw : rawFiles) {
                items.add(new VideoUploadItem("raw", raw, 0L));
            }
        }

        File[] overlayFiles = videosDir.listFiles((dir, name) ->
                name != null
                        && name.endsWith(".mp4")
                        && !name.endsWith(".raw.mp4")
                        && !name.contains("_overlay.mp4"));
        if (overlayFiles != null) {
            File best = null;
            for (File file : overlayFiles) {
                if (best == null || file.lastModified() > best.lastModified()) {
                    best = file;
                }
            }
            if (best != null) {
                items.add(new VideoUploadItem("overlay", best, 0L));
            }
        }

        return items;
    }

    private static final class VideoUploadItem {
        final String variant;
        final File file;
        final long durationMs;

        VideoUploadItem(String variant, File file, long durationMs) {
            this.variant = variant;
            this.file = file;
            this.durationMs = durationMs;
        }
    }
}
