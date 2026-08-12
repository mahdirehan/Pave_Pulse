package com.example.vianovaandroid.data;

import com.example.vianovaandroid.detection.DetectionMetadata;
import com.example.vianovaandroid.survey.SurveyJsonlMerger;
import com.google.gson.Gson;
import com.google.gson.stream.JsonReader;

import android.content.Context;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

// OkHttp imports
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.logging.HttpLoggingInterceptor;
import okhttp3.Dns;

// JSON imports
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

// Java imports
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.TimeZone;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.text.ParseException;

// Android imports
import android.content.SharedPreferences;
import android.os.Handler;

public class SupabaseClient {
    private static final String TAG = "SupabaseClient";
    private static SupabaseClient instance;
    private final Context context;
    private final OkHttpClient client;
    private final Handler mainHandler;

    /**
     * Client survey ids with an upload currently running. Static because callers construct a
     * fresh {@link SupabaseClient} per screen, and two screens uploading the same survey collide
     * exactly like two taps on one screen do.
     */
    private static final Set<String> uploadsInFlight =
            Collections.synchronizedSet(new HashSet<>());
    
    // Supabase Configuration - Updated via MCP integration
    private static final String SUPABASE_URL = "https://avqlakqdqmjfwwpvklep.supabase.co";
    private static final String SUPABASE_KEY = "sb_publishable_F2hK3r0GyCjWzaO51i83sg_3I0CIwmW";
    
    // Legacy anon key (for backward compatibility if needed)
    private static final String SUPABASE_ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImF2cWxha3FkcW1qZnd3cHZrbGVwIiwicm9sZSI6ImFub24iLCJpYXQiOjE3NjYxNzExNjQsImV4cCI6MjA4MTc0NzE2NH0.yps3Xumc1f9TD9gvz-p1ag5q8xNLpVtmV4sEfNI8PQI";
    
    // Backend API URL - Configure this to point to your PaveAgent backend
    private static final String BACKEND_API_URL = "http://localhost:8001";  // TODO: Update with production URL

    // survey is RLS-protected: anon may INSERT and UPDATE but has no SELECT policy, so a
    // plain PostgREST insert fails (401 / 42501) the moment it tries to return the new row.
    // These two SECURITY DEFINER wrappers expose just the operations the upload needs -- see
    // migration mobile_survey_insert_rpc -- so the app stays anon-key-only and no credentials
    // ship in the APK.
    private static final String RPC_INSERT_SURVEY = "/rest/v1/rpc/mobile_insert_survey";
    private static final String RPC_SET_SURVEY_IMAGES = "/rest/v1/rpc/mobile_set_survey_images";

    private static final MediaType JSON_MEDIA_TYPE = MediaType.parse("application/json; charset=utf-8");

    public SupabaseClient(Context context) {
        this.context = context;
        client = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build();
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    public static synchronized SupabaseClient getInstance(Context context) {
        if (instance == null) {
            instance = new SupabaseClient(context);
        }
        return instance;
    }

    @NonNull
    private JSONObject loadExpandedMetadata(@NonNull String surveyId) {
        try {
            File surveyDir = new File(context.getExternalFilesDir(null), "surveys/" + surveyId);
            File metadataFile = new File(surveyDir, "metadata.json");
            if (!metadataFile.exists()) {
                Log.w(TAG, "metadata.json not found for survey: " + surveyId);
                return new JSONObject();
            }
            JSONObject metadata = SurveyJsonlMerger.readMetadataFile(metadataFile);
            JSONObject expanded = SurveyJsonlMerger.expandMetadataForUpload(surveyDir, metadata);
            Log.d(TAG, "Attached expanded metadata for upload: " + surveyId);
            return expanded;
        } catch (Exception e) {
            Log.e(TAG, "Error reading metadata.json", e);
            return new JSONObject();
        }
    }

    /**
     * Upload-ready telemetry for the wide {@code survey} columns.
     *
     * <p>A live {@link SurveyData} straight out of {@code SurveyManager} carries the full sample
     * arrays, but one rehydrated by {@code SurveyCatalog} for the history list does not: that
     * loader hands back empty arrays and zeroed coordinates so listing surveys stays cheap.
     * Uploads run from the history screen, so without a fallback every row landed with
     * {@code gps_path: []}, {@code speeds: []} and {@code start_latitude: 0}. The samples do
     * survive in {@code metadata.json}'s interval blocks, so fall back to those.
     */
    private static final class SurveyTelemetry {
        final JSONArray gpsPath = new JSONArray();
        final JSONArray speeds = new JSONArray();
        final JSONArray verticalAccelerations = new JSONArray();
        final JSONArray horizontalAccelerations = new JSONArray();
        double startLatitude;
        double startLongitude;
        double endLatitude;
        double endLongitude;
        double maxSpeed;
        double maxVerticalAcceleration;
        double maxHorizontalAcceleration;
        double averageVerticalAcceleration;
        double averageHorizontalAcceleration;
        // Null when neither the live object nor metadata.json knows the value, in which case
        // the column is left out of the payload rather than sent as null.
        String startTimeIso;
        String endTimeIso;
        Integer durationSeconds;
        // Roll-ups that only metadata.json carries -- SurveyData has no IRI or interval getters.
        Integer surveyNumber;
        Integer intervalsCount;
        Integer dataPoints;
        Double averageIri;
        Double maxIri;
    }

    /** Reads a numeric key, returning null rather than 0 when it is absent or JSON null. */
    @Nullable
    private static Double optDoubleOrNull(@NonNull JSONObject source, @NonNull String key) {
        if (!source.has(key) || source.isNull(key)) return null;
        double value = source.optDouble(key, Double.NaN);
        return Double.isNaN(value) || Double.isInfinite(value) ? null : value;
    }

    /** Reads an int key, returning null rather than 0 when it is absent or JSON null. */
    @Nullable
    private static Integer optIntOrNull(@NonNull JSONObject source, @NonNull String key) {
        if (!source.has(key) || source.isNull(key)) return null;
        return source.optInt(key);
    }

    /** False while BACKEND_API_URL is still the localhost placeholder, which no device can reach. */
    private static boolean isBackendConfigured() {
        return !BACKEND_API_URL.contains("localhost") && !BACKEND_API_URL.contains("127.0.0.1");
    }

    @Nullable
    private static Date validDate(@Nullable Date date) {
        return date != null && date.getTime() > 0 ? date : null;
    }

    @Nullable
    private static String emptyToNull(@Nullable String value) {
        // optString hands back "null" as a literal string when the key holds JSON null.
        if (value == null || value.isEmpty() || "null".equals(value)) return null;
        return value;
    }

    /** Writes {@code key} only when {@code value} is known, so unknowns keep the column default. */
    private static void putIfPresent(@NonNull JSONObject target, @NonNull String key,
                                     @Nullable Object value) throws JSONException {
        if (value != null) target.put(key, value);
    }

    /**
     * Write the flat summary columns shared by both upload paths.
     *
     * <p>These are genuine {@code survey} columns, not JSON blobs. The accelerations used to go
     * only into {@code sensor_data} -- accurate when that comment was written, but the table has
     * had the four columns for a while and readers of the flat schema saw nulls.
     */
    private static void putSummaryColumns(@NonNull JSONObject jsonData,
                                          @NonNull SurveyTelemetry telemetry,
                                          @Nullable String deviceId) throws JSONException {
        putIfPresent(jsonData, "survey_number", telemetry.surveyNumber);
        putIfPresent(jsonData, "start_time", telemetry.startTimeIso);
        putIfPresent(jsonData, "end_time", telemetry.endTimeIso);
        putIfPresent(jsonData, "duration_seconds", telemetry.durationSeconds);
        putIfPresent(jsonData, "intervals_count", telemetry.intervalsCount);
        putIfPresent(jsonData, "data_points", telemetry.dataPoints);
        putIfPresent(jsonData, "average_iri", telemetry.averageIri);
        putIfPresent(jsonData, "max_iri", telemetry.maxIri);
        jsonData.put("average_vertical_acceleration", telemetry.averageVerticalAcceleration);
        jsonData.put("average_horizontal_acceleration", telemetry.averageHorizontalAcceleration);
        jsonData.put("max_vertical_acceleration", telemetry.maxVerticalAcceleration);
        jsonData.put("max_horizontal_acceleration", telemetry.maxHorizontalAcceleration);
        putIfPresent(jsonData, "device_id", deviceId);
    }

    /**
     * Append an upload event to the survey's own log file.
     *
     * <p>Upload happens minutes or days after recording stopped, from a different screen, so the
     * live {@link com.example.vianovaandroid.survey.SurveyLogger} is long closed. This reopens the
     * file so the survey folder ends up holding the whole story -- recorded, then uploaded (or
     * not) -- rather than half of it.
     */
    private void logToSurvey(@Nullable String surveyId, @NonNull String message) {
        try {
            com.example.vianovaandroid.survey.SurveyLogger.append(context, surveyId, message);
        } catch (Exception e) {
            Log.w(TAG, "Could not write to survey log", e);
        }
    }

    /** Stable per-install id, also mirrored into {@code meta_data.device_id}. */
    @Nullable
    private String resolveDeviceId() {
        try {
            return android.provider.Settings.Secure.getString(
                    context.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
        } catch (Exception e) {
            Log.w(TAG, "Could not read ANDROID_ID", e);
            return null;
        }
    }

    /**
     * Collect the sample series and measured maxima for one survey, preferring the in-memory
     * {@link SurveyData} and falling back per-field to {@code expandedMetadata}.
     */
    @NonNull
    private SurveyTelemetry buildTelemetry(@NonNull SurveyData surveyData,
                                           @NonNull JSONObject expandedMetadata,
                                           @NonNull SimpleDateFormat isoFormat) {
        SurveyTelemetry telemetry = new SurveyTelemetry();

        telemetry.startLatitude = surveyData.getStartLatitude();
        telemetry.startLongitude = surveyData.getStartLongitude();
        telemetry.endLatitude = surveyData.getEndLatitude();
        telemetry.endLongitude = surveyData.getEndLongitude();

        // A history-loaded SurveyData often has no endTime, so fall back to metadata.json, which
        // SurveyPersistence writes with this same ISO pattern.
        Date startTime = validDate(surveyData.getStartTime());
        Date endTime = validDate(surveyData.getEndTime());
        telemetry.startTimeIso = startTime != null
                ? isoFormat.format(startTime)
                : emptyToNull(expandedMetadata.optString("startTime", null));
        telemetry.endTimeIso = endTime != null
                ? isoFormat.format(endTime)
                : emptyToNull(expandedMetadata.optString("endTime", null));

        if (startTime != null && endTime != null && endTime.after(startTime)) {
            telemetry.durationSeconds = (int) ((endTime.getTime() - startTime.getTime()) / 1000L);
        } else {
            int metadataDuration = expandedMetadata.optInt("duration", -1);
            telemetry.durationSeconds = metadataDuration > 0 ? metadataDuration : null;
        }

        // Roll-ups the recorder already computed. These were reaching Supabase only inside
        // json_metadata, leaving intervals_count/average_iri/max_iri/data_points at their column
        // defaults, so every mobile survey read as empty to anything querying the flat columns.
        // The device-local sequence number, so a survey can be referred to as "43" end to end.
        telemetry.surveyNumber = optIntOrNull(expandedMetadata, "surveyNumber");
        telemetry.intervalsCount = optIntOrNull(expandedMetadata, "intervalCount");
        telemetry.dataPoints = optIntOrNull(expandedMetadata, "dataPoints");
        telemetry.averageIri = optDoubleOrNull(expandedMetadata, "averageIRI");
        telemetry.maxIri = optDoubleOrNull(expandedMetadata, "maxIRI");

        telemetry.averageVerticalAcceleration = surveyData.getAverageVerticalAcceleration();
        telemetry.averageHorizontalAcceleration = surveyData.getAverageHorizontalAcceleration();
        if (telemetry.averageVerticalAcceleration == 0) {
            Double fallback = optDoubleOrNull(expandedMetadata, "averageVerticalAccelerationMss");
            if (fallback != null) telemetry.averageVerticalAcceleration = fallback;
        }
        if (telemetry.averageHorizontalAcceleration == 0) {
            Double fallback = optDoubleOrNull(expandedMetadata, "averageHorizontalAccelerationMss");
            if (fallback != null) telemetry.averageHorizontalAcceleration = fallback;
        }

        for (GpsPoint point : surveyData.getGpsPath()) {
            try {
                JSONObject pointObj = new JSONObject();
                pointObj.put("lat", point.getLatitude());
                pointObj.put("lng", point.getLongitude());
                pointObj.put("alt", point.getAltitude());
                pointObj.put("timestamp", isoFormat.format(new Date(point.getTimestamp())));
                telemetry.gpsPath.put(pointObj);
            } catch (JSONException e) {
                Log.w(TAG, "Skipping malformed GPS point", e);
            }
        }
        for (Float speed : surveyData.getSpeeds()) {
            if (speed == null) continue;
            putNumber(telemetry.speeds, speed);
            telemetry.maxSpeed = Math.max(telemetry.maxSpeed, speed);
        }
        for (Float accel : surveyData.getVerticalAccelerations()) {
            if (accel == null) continue;
            putNumber(telemetry.verticalAccelerations, accel);
            telemetry.maxVerticalAcceleration = Math.max(telemetry.maxVerticalAcceleration, accel);
        }
        for (Float accel : surveyData.getHorizontalAccelerations()) {
            if (accel == null) continue;
            putNumber(telemetry.horizontalAccelerations, accel);
            telemetry.maxHorizontalAcceleration = Math.max(telemetry.maxHorizontalAcceleration, accel);
        }

        JSONArray intervals = expandedMetadata.optJSONArray("intervals");
        if (intervals == null || intervals.length() == 0) {
            return telemetry;
        }
        // intervalCount is written by SurveyPersistence, but a survey rehydrated by the JSONL
        // merger may only have the array; trust the array when the count is missing.
        if (telemetry.intervalsCount == null) {
            telemetry.intervalsCount = intervals.length();
        }

        // Only backfill series the live object did not supply, so a fresh upload keeps its
        // richer per-point data (altitude and timestamps, which intervals.jsonl does not store).
        boolean needGps = telemetry.gpsPath.length() == 0;
        boolean needSpeeds = telemetry.speeds.length() == 0;
        boolean needVertical = telemetry.verticalAccelerations.length() == 0;
        boolean needFix = telemetry.startLatitude == 0 && telemetry.startLongitude == 0;

        for (int i = 0; i < intervals.length(); i++) {
            JSONObject interval = intervals.optJSONObject(i);
            if (interval == null) continue;

            telemetry.maxSpeed = Math.max(
                    telemetry.maxSpeed, interval.optDouble("maxSpeedKmh", 0));
            telemetry.maxVerticalAcceleration = Math.max(
                    telemetry.maxVerticalAcceleration, interval.optDouble("maxVerticalAccelerationMss", 0));
            telemetry.maxHorizontalAcceleration = Math.max(
                    telemetry.maxHorizontalAcceleration, interval.optDouble("maxHorizontalAccelerationMss", 0));

            if (needFix) {
                if (i == 0) {
                    telemetry.startLatitude = interval.optDouble("startLatitude", 0);
                    telemetry.startLongitude = interval.optDouble("startLongitude", 0);
                }
                telemetry.endLatitude = interval.optDouble("endLatitude", telemetry.endLatitude);
                telemetry.endLongitude = interval.optDouble("endLongitude", telemetry.endLongitude);
            }
            if (needGps) {
                JSONArray path = interval.optJSONArray("gpsPath");
                for (int p = 0; path != null && p < path.length(); p++) {
                    JSONArray pair = path.optJSONArray(p);  // [lat, lng]
                    if (pair == null || pair.length() < 2) continue;
                    try {
                        JSONObject pointObj = new JSONObject();
                        pointObj.put("lat", pair.optDouble(0));
                        pointObj.put("lng", pair.optDouble(1));
                        telemetry.gpsPath.put(pointObj);
                    } catch (JSONException e) {
                        Log.w(TAG, "Skipping malformed interval GPS point", e);
                    }
                }
            }
            if (needSpeeds) {
                appendNumbers(telemetry.speeds, interval.optJSONArray("speeds"));
            }
            if (needVertical) {
                appendNumbers(telemetry.verticalAccelerations,
                        interval.optJSONArray("verticalAccelerations"));
            }
        }

        // intervals.jsonl stores no per-sample horizontal series, only each interval's maximum,
        // so horizontal_accelerations stays empty on a survey rehydrated from disk.
        telemetry.maxSpeed = Math.max(telemetry.maxSpeed, expandedMetadata.optDouble("maxSpeedKmh", 0));
        return telemetry;
    }

    private static void appendNumbers(@NonNull JSONArray target, @Nullable JSONArray source) {
        for (int i = 0; source != null && i < source.length(); i++) {
            putNumber(target, source.optDouble(i, 0));
        }
    }

    /**
     * Append one sample. {@code JSONArray.put(double)} throws on NaN/Infinity, which a dropped
     * sensor reading can produce; skip those rather than failing the whole upload.
     */
    private static void putNumber(@NonNull JSONArray target, double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return;
        }
        target.put((Object) Double.valueOf(value));
    }

    // ... rest of your existing methods ...

    private String getErrorMessage(Response response, String errorBody) {
        try {
            if (errorBody != null && !errorBody.isEmpty()) {
                JSONObject errorJson = new JSONObject(errorBody);
                if (errorJson.has("msg")) {
                    return errorJson.getString("msg");
                } else if (errorJson.has("message")) {
                    return errorJson.getString("message");
                } else if (errorJson.has("error_description")) {
                    return errorJson.getString("error_description");
                } else if (errorJson.has("error")) {
                    return errorJson.getString("error");
                }
            }
            return "HTTP Error " + response.code() + ": " + response.message();
        } catch (JSONException e) {
            return "Error " + response.code() + ": " + errorBody;
        }
    }

    // Add any missing interfaces
    public interface AuthCallback {
        void onSuccess(String accessToken);
        void onError(Exception e);
    }

    public interface SupabaseCallback {
        void onSuccess(JSONObject result);
        void onError(String message);
    }

    public void uploadSurveyData(SurveyData surveyData, SupabaseCallback callback) {
        // Anon-key upload via the mobile_insert_survey RPC; no sign-in required. A signed-in
        // user can still take the JWT path through uploadSurveyDataWithAuth directly.
        final String surveyId = surveyData.getSurveyId();

        // A second tap on UPLOAD while the first is still running used to start a whole second
        // upload: two payloads, two image batches. The RPC upsert kept the row clean, but the
        // second attempt re-sent an object already in storage and came back 403, which surfaced
        // as "0/1 images uploaded" for a survey that had in fact uploaded fine. Rejecting the
        // overlap here covers every caller, not just the button that happened to be tapped.
        if (surveyId != null && !uploadsInFlight.add(surveyId)) {
            Log.w(TAG, "Upload already in flight for " + surveyId + ", ignoring duplicate request");
            logToSurvey(surveyId, "UPLOAD skipped -- one is already running for this survey");
            callback.onError("Upload already in progress");
            return;
        }

        uploadSurveyDataWithoutAuth(surveyData, new SupabaseCallback() {
            @Override
            public void onSuccess(JSONObject result) {
                release();
                callback.onSuccess(result);
            }

            @Override
            public void onError(String message) {
                release();
                callback.onError(message);
            }

            private void release() {
                if (surveyId != null) {
                    uploadsInFlight.remove(surveyId);
                }
            }
        });
    }

    public void uploadSurveyDataWithoutAuth(SurveyData surveyData, SupabaseCallback callback) {
        try {
            SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

            JSONObject jsonData = new JSONObject();
            
            // Basic survey information mapped to DB columns
            jsonData.put("client_survey_id", surveyData.getSurveyId());
            jsonData.put("survey_name", surveyData.getSurveyName());
            
            // Ensure we have a valid date
            String dateStr;
            if (surveyData.getStartTime() != null && surveyData.getStartTime().getTime() > 0) {
                dateStr = isoFormat.format(surveyData.getStartTime());
            } else {
                dateStr = isoFormat.format(new Date()); // Use current time if no valid date
            }
            jsonData.put("survey_date", dateStr);
            
            // Log the date being sent
            Log.d(TAG, "Uploading with date: " + dateStr);

            // metadata.json is the only place the full sample series survives once a survey has
            // been reloaded from disk, so it feeds both json_metadata and the wide columns below.
            JSONObject expandedMetadata = loadExpandedMetadata(surveyData.getSurveyId());
            SurveyTelemetry telemetry = buildTelemetry(surveyData, expandedMetadata, isoFormat);

            // Survey metrics. Maxima are measured values, never scaled from the average.
            jsonData.put("average_speed", surveyData.getAverageSpeed());
            jsonData.put("max_speed", telemetry.maxSpeed);
            jsonData.put("distance_km", surveyData.getTotalDistance());

            String deviceId = resolveDeviceId();
            putSummaryColumns(jsonData, telemetry, deviceId);

            // sensor_data keeps mirroring the accelerations for consumers that already read it;
            // putSummaryColumns writes the same four values to their real columns.
            JSONObject sensorData = new JSONObject();
            sensorData.put("average_horizontal_acceleration", telemetry.averageHorizontalAcceleration);
            sensorData.put("average_vertical_acceleration", telemetry.averageVerticalAcceleration);
            sensorData.put("max_horizontal_acceleration", telemetry.maxHorizontalAcceleration);
            sensorData.put("max_vertical_acceleration", telemetry.maxVerticalAcceleration);
            jsonData.put("sensor_data", sensorData);

            // Explicitly set meta_data field with required structure
            JSONObject metaData = new JSONObject();

            // Images cannot be listed yet: each entry needs the storage URL that only exists once
            // the file has uploaded. uploadSurveyImages(...) runs after this insert and patches the
            // finished list back in via updateSurveyMetaDataImages(...), so start empty.
            metaData.put("images", new JSONArray());

            metaData.put("source", "mobile_app");

            metaData.put("device_id", deviceId != null ? deviceId : "unknown_device");
            
            // The key is kept for consumers that expect it, but the interval blocks themselves go
            // to json_metadata below — duplicating them into meta_data would double a payload that
            // already runs to hundreds of samples per interval.
            metaData.put("intervals", new JSONArray());
            
            metaData.put("surveyor_id", "e2e_tester"); // Fixed value as per request example
            
            jsonData.put("meta_data", metaData);

            // ---------------------------------------------------------
            // Push the entire metadata.json file "as it is" to json_metadata
            // ---------------------------------------------------------
            jsonData.put("json_metadata", expandedMetadata);

            // Location data
            jsonData.put("start_latitude", telemetry.startLatitude);
            jsonData.put("start_longitude", telemetry.startLongitude);
            jsonData.put("end_latitude", telemetry.endLatitude);
            jsonData.put("end_longitude", telemetry.endLongitude);

            // Sample series (JSONB columns)
            jsonData.put("gps_path", telemetry.gpsPath);
            jsonData.put("speeds", telemetry.speeds);
            jsonData.put("vertical_accelerations", telemetry.verticalAccelerations);
            jsonData.put("horizontal_accelerations", telemetry.horizontalAccelerations);

            // Log the complete JSON for debugging
            Log.d(TAG, "Complete upload JSON: " + jsonData.toString(2));

            // The RPC returns the new id as a bare scalar, which is all anon is allowed to
            // learn about the row -- a direct insert with return=representation would need a
            // SELECT policy anon does not have.
            JSONObject rpcArgs = new JSONObject();
            rpcArgs.put("payload", jsonData);

            Request request = new Request.Builder()
                .url(SUPABASE_URL + RPC_INSERT_SURVEY)
                .post(RequestBody.create(
                    MediaType.parse("application/json; charset=utf-8"),
                    rpcArgs.toString()))
                .addHeader("apikey", SUPABASE_KEY)
                .addHeader("Authorization", "Bearer " + SUPABASE_KEY)
                .addHeader("Content-Type", "application/json")
                .build();

            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    Log.e(TAG, "Upload failed", e);
                    logToSurvey(surveyData.getSurveyId(),
                            "UPLOAD failed to reach Supabase: " + e.getMessage());
                    mainHandler.post(() -> callback.onError("Upload failed: " + e.getMessage()));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        final String responseBody = response.body() != null ? response.body().string() : "";
                        Log.d(TAG, "Upload Response Code: " + response.code());
                        Log.d(TAG, "Upload Response Body: " + responseBody);

                        if (response.isSuccessful()) {
                            // Body is the bare id, e.g. "49".
                            try {
                                int surveyDbId = Integer.parseInt(responseBody.trim());
                                final JSONObject surveyRecord = new JSONObject();
                                surveyRecord.put("id", surveyDbId);
                                logToSurvey(surveyData.getSurveyId(),
                                        "UPLOAD ok -- supabase survey id " + surveyDbId);

                                // Trigger image upload, then detections. Detections run after
                                // images (never in parallel) so every image_reference they
                                // carry already has its survey_images row.
                                final File surveyDir = new File(context.getExternalFilesDir(null),
                                        "surveys/" + surveyData.getSurveyId());
                                File imagesDir = new File(surveyDir, "images");
                                // The survey's own recorded mode, not the current preference:
                                // what matters is how this survey was captured.
                                final boolean wasPciSurvey = expandedMetadata.optBoolean("pciMode", false);
                                uploadSurveyImages(surveyData.getSurveyId(), surveyDbId, imagesDir, new SupabaseCallback() {
                                    @Override
                                    public void onSuccess(JSONObject result) {
                                        logToSurvey(surveyData.getSurveyId(), "IMAGES ok");
                                        finishWithDetections(surveyData.getSurveyId(), surveyDbId,
                                                surveyDir, wasPciSurvey, surveyRecord, callback);
                                    }

                                    @Override
                                    public void onError(String message) {
                                        Log.e(TAG, "Image upload failed: " + message);
                                        logToSurvey(surveyData.getSurveyId(),
                                                "IMAGES failed -- " + message);
                                        // Images are best-effort; the survey row stands and the
                                        // detections still go up.
                                        finishWithDetections(surveyData.getSurveyId(), surveyDbId,
                                                surveyDir, wasPciSurvey, surveyRecord, callback);
                                    }
                                });
                            } catch (NumberFormatException | JSONException e) {
                                Log.e(TAG, "Error parsing survey id from RPC response: " + responseBody, e);
                                logToSurvey(surveyData.getSurveyId(),
                                        "UPLOAD accepted but the id could not be parsed from: "
                                                + responseBody);
                                mainHandler.post(() -> callback.onSuccess(null));
                            }
                        } else {
                            logToSurvey(surveyData.getSurveyId(), "UPLOAD rejected (HTTP "
                                    + response.code() + ") -- " + responseBody);
                            mainHandler.post(() -> callback.onError("Upload failed: " + responseBody));
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error processing upload response", e);
                        mainHandler.post(() -> callback.onError("Error processing upload response: " + e.getMessage()));
                    } finally {
                        if (response.body() != null) {
                            response.body().close();
                        }
                    }
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Error preparing upload", e);
            callback.onError("Error preparing upload: " + e.getMessage());
        }
    }

    public void uploadSurveyDataWithAuth(SurveyData surveyData, SupabaseCallback callback) {
        refreshTokenIfNeeded(() -> {
            try {
                SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
                isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

                JSONObject jsonData = new JSONObject();
                
                // Basic survey information mapped to DB columns
                jsonData.put("client_survey_id", surveyData.getSurveyId());
                jsonData.put("survey_name", surveyData.getSurveyName());
                
                // Ensure we have a valid date
                String dateStr;
                if (surveyData.getStartTime() != null && surveyData.getStartTime().getTime() > 0) {
                    dateStr = isoFormat.format(surveyData.getStartTime());
                } else {
                    dateStr = isoFormat.format(new Date()); // Use current time if no valid date
                }
                jsonData.put("survey_date", dateStr);
                
                // Log the date being sent
                Log.d(TAG, "Uploading with date: " + dateStr);

                // See uploadSurveyDataWithoutAuth: the sample series live in metadata.json once a
                // survey has been reloaded from disk, so they feed the wide columns below too.
                JSONObject expandedMetadata = loadExpandedMetadata(surveyData.getSurveyId());
                SurveyTelemetry telemetry = buildTelemetry(surveyData, expandedMetadata, isoFormat);

                // Survey metrics. Maxima are measured values, never scaled from the average.
                jsonData.put("average_speed", surveyData.getAverageSpeed());
                jsonData.put("max_speed", telemetry.maxSpeed);
                jsonData.put("distance_km", surveyData.getTotalDistance());
                String deviceId = resolveDeviceId();
                putSummaryColumns(jsonData, telemetry, deviceId);

                // Mirrored for existing sensor_data consumers; see uploadSurveyDataWithoutAuth.
                JSONObject sensorData = new JSONObject();
                sensorData.put("average_horizontal_acceleration", telemetry.averageHorizontalAcceleration);
                sensorData.put("average_vertical_acceleration", telemetry.averageVerticalAcceleration);
                sensorData.put("max_horizontal_acceleration", telemetry.maxHorizontalAcceleration);
                sensorData.put("max_vertical_acceleration", telemetry.maxVerticalAcceleration);
                jsonData.put("sensor_data", sensorData);

                // Explicitly set meta_data field with required structure
                JSONObject metaData = new JSONObject();

                // Patched in by updateSurveyMetaDataImages(...) once the files have uploaded.
                metaData.put("images", new JSONArray());

                metaData.put("source", "mobile_app");

                metaData.put("device_id", deviceId != null ? deviceId : "unknown_device");
                
                // Interval blocks go to json_metadata; see uploadSurveyDataWithoutAuth.
                metaData.put("intervals", new JSONArray());

                metaData.put("surveyor_id", "e2e_tester");

                jsonData.put("meta_data", metaData);

                // ---------------------------------------------------------
                // Push the entire metadata.json file "as it is" to json_metadata
                // ---------------------------------------------------------
                jsonData.put("json_metadata", expandedMetadata);

                // Location data
                jsonData.put("start_latitude", telemetry.startLatitude);
                jsonData.put("start_longitude", telemetry.startLongitude);
                jsonData.put("end_latitude", telemetry.endLatitude);
                jsonData.put("end_longitude", telemetry.endLongitude);

                // Sample series (JSONB columns)
                jsonData.put("gps_path", telemetry.gpsPath);
                jsonData.put("speeds", telemetry.speeds);
                jsonData.put("vertical_accelerations", telemetry.verticalAccelerations);
                jsonData.put("horizontal_accelerations", telemetry.horizontalAccelerations);

                // Log the complete JSON for debugging
                Log.d(TAG, "Complete upload JSON: " + jsonData.toString(2));

                Request request = new Request.Builder()
                    .url(SUPABASE_URL + "/rest/v1/survey")
                    .post(RequestBody.create(
                        MediaType.parse("application/json; charset=utf-8"),
                        jsonData.toString()))
                    .addHeader("apikey", SUPABASE_KEY)
                    .addHeader("Authorization", "Bearer " + getAccessToken())
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=representation")
                    .build();

                client.newCall(request).enqueue(new Callback() {
                    @Override
                    public void onFailure(@NonNull Call call, @NonNull IOException e) {
                        Log.e(TAG, "Upload failed", e);
                        mainHandler.post(() -> callback.onError("Upload failed: " + e.getMessage()));
                    }

                    @Override
                    public void onResponse(@NonNull Call call, @NonNull Response response) {
                        try {
                            final String responseBody = response.body() != null ? response.body().string() : "";
                            Log.d(TAG, "Upload Response Code: " + response.code());
                            Log.d(TAG, "Upload Response Body: " + responseBody);

                            if (response.isSuccessful()) {
                                // Parse response to get ID and trigger image upload
                                try {
                                    JSONArray responseArray = new JSONArray(responseBody);
                                    if (responseArray.length() > 0) {
                                        JSONObject surveyRecord = responseArray.getJSONObject(0);
                                        int surveyDbId = surveyRecord.getInt("id");
                                        
                                        // Trigger image upload. Note this JWT path does NOT
                                        // upload detections - it is unreachable from the UI
                                        // today. A future caller should route through
                                        // finishWithDetections(...) like the anon path does.
                                        File imagesDir = new File(context.getExternalFilesDir(null), "surveys/" + surveyData.getSurveyId() + "/images");
                                        uploadSurveyImages(surveyData.getSurveyId(), surveyDbId, imagesDir, new SupabaseCallback() {
                                            @Override
                                            public void onSuccess(JSONObject result) {
                                                mainHandler.post(() -> callback.onSuccess(surveyRecord));
                                            }
                                            
                                            @Override
                                            public void onError(String message) {
                                                Log.e(TAG, "Image upload failed: " + message);
                                                mainHandler.post(() -> callback.onSuccess(surveyRecord));
                                            }
                                        });
                                    } else {
                                        mainHandler.post(() -> callback.onSuccess(null));
                                    }
                                } catch (JSONException e) {
                                    Log.e(TAG, "Error parsing survey response", e);
                                    mainHandler.post(() -> callback.onSuccess(null));
                                }
                            } else {
                                mainHandler.post(() -> callback.onError("Upload failed: " + responseBody));
                            }
                        } catch (Exception e) {
                            Log.e(TAG, "Error processing upload response", e);
                            mainHandler.post(() -> callback.onError("Error processing upload response: " + e.getMessage()));
                        } finally {
                            if (response.body() != null) {
                                response.body().close();
                            }
                        }
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Error preparing upload", e);
                callback.onError("Error preparing upload: " + e.getMessage());
            }
        }, () -> callback.onError("Failed to refresh authentication token"));
    }

    public boolean isLoggedIn() {
        SharedPreferences prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE);
        String token = prefs.getString("access_token", null);
        return token != null;
    }

    private SharedPreferences getSharedPreferences() {
        return context.getSharedPreferences("auth", Context.MODE_PRIVATE);
    }

    public void signInAsync(String email, String password, AuthCallback callback) {
        try {
            JSONObject credentials = new JSONObject();
            credentials.put("email", email);
            credentials.put("password", password);

            Request request = new Request.Builder()
                .url(SUPABASE_URL + "/auth/v1/token?grant_type=password")
                .post(RequestBody.create(
                    MediaType.parse("application/json"),
                    credentials.toString()))
                .addHeader("apikey", SUPABASE_KEY)
                .addHeader("Content-Type", "application/json")
                .build();

            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        if (response.isSuccessful() && response.body() != null) {
                            String responseBody = response.body().string();
                            JSONObject jsonResponse = new JSONObject(responseBody);
                            String accessToken = jsonResponse.getString("access_token");
                            String refreshToken = jsonResponse.getString("refresh_token");

                            // Save both tokens
                            SharedPreferences prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE);
                            SharedPreferences.Editor editor = prefs.edit();
                            editor.putString("access_token", accessToken);
                            editor.putString("refresh_token", refreshToken);
                            editor.putBoolean("is_logged_in", true);
                            editor.apply();

                            mainHandler.post(() -> callback.onSuccess(accessToken));
                        } else {
                            String errorBody = response.body() != null ? response.body().string() : "";
                            mainHandler.post(() -> callback.onError(
                                new Exception("Login failed: " + response.code() + " " + errorBody)));
                        }
                    } catch (Exception e) {
                        mainHandler.post(() -> callback.onError(e));
                    } finally {
                        if (response.body() != null) {
                            response.body().close();
                        }
                    }
                }

                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    mainHandler.post(() -> callback.onError(e));
                }
            });
        } catch (Exception e) {
            callback.onError(e);
        }
    }

    public void signUpAsync(String email, String password, Map<String, Object> userData, AuthCallback callback) {
        try {
            // Create the signup request body
            JSONObject signupData = new JSONObject();
            signupData.put("email", email);
            signupData.put("password", password);

            // Create user metadata
            JSONObject metadata = new JSONObject();
            metadata.put("name", userData.get("full_name"));
            if (userData.get("phone_number") != null && !userData.get("phone_number").toString().isEmpty()) {
                metadata.put("phone", userData.get("phone_number"));
            }

            // Add metadata to the request
            signupData.put("data", metadata);

            // Log the request for debugging
            Log.d(TAG, "Signup request: " + signupData.toString(2));

            String endpoint = SUPABASE_URL + "/auth/v1/signup";

            RequestBody body = RequestBody.create(
                    signupData.toString(),
                    JSON_MEDIA_TYPE
            );

            Request request = new Request.Builder()
                    .url(endpoint)
                    .post(body)
                    .addHeader("apikey", SUPABASE_KEY)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=minimal")
                    .build();

            // Add logging interceptor
            HttpLoggingInterceptor logging = new HttpLoggingInterceptor(message ->
                    Log.d(TAG, "OkHttp: " + message)
            );
            logging.setLevel(HttpLoggingInterceptor.Level.BODY);

            OkHttpClient clientWithLogging = client.newBuilder()
                    .addInterceptor(logging)
                    .build();

            clientWithLogging.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    Log.e(TAG, "Signup network failure", e);
                    mainHandler.post(() -> callback.onError(e));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        String responseBody = response.body() != null ? response.body().string() : "";
                        Log.d(TAG, "Signup response code: " + response.code());
                        Log.d(TAG, "Signup response body: " + responseBody);

                        if (response.isSuccessful()) {
                            JSONObject result = new JSONObject(responseBody);
                            signInAsync(email, password, callback);
                        } else {
                            JSONObject errorJson = new JSONObject(responseBody);
                            String errorMessage = getErrorMessage(response, responseBody);
                            Log.e(TAG, "Signup error: " + errorMessage);
                            mainHandler.post(() -> callback.onError(new Exception(errorMessage)));
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error processing signup response", e);
                        mainHandler.post(() -> callback.onError(e));
                    } finally {
                        if (response.body() != null) {
                            response.body().close();
                        }
                    }
                }
            });
        } catch (JSONException e) {
            Log.e(TAG, "Error creating signup request", e);
            callback.onError(e);
        }
    }

    public void uploadSurveyToSupabase(JSONObject surveyData, SupabaseCallback callback) {
        try {
            String url = SUPABASE_URL + "/rest/v1/survey";
            
            // Ensure all required fields are present with the correct names
            JSONObject formattedData = new JSONObject();
            formattedData.put("survey_name", surveyData.optString("surveyName"));
            formattedData.put("survey_date", surveyData.optLong("startTime")); // Note: Check type, assuming backend handles int/long or needs string conversion if not automatic
            // Actually, best to convert to ISO string if it's a timestamp long
            // But if it's already a string, pass it.
            // Let's assume input is similar to what we constructed elsewhere or raw
            // For safety, let's just pass what we get but mapped
            
            formattedData.put("start_latitude", surveyData.optDouble("startLatitude"));
            formattedData.put("start_longitude", surveyData.optDouble("startLongitude"));
            formattedData.put("end_latitude", surveyData.optDouble("endLatitude"));
            formattedData.put("end_longitude", surveyData.optDouble("endLongitude"));
            formattedData.put("distance_km", surveyData.optDouble("totalDistance", 0.0));
            formattedData.put("average_speed", surveyData.optDouble("averageSpeed", 0.0));
            
            JSONObject sensorData = new JSONObject();
            sensorData.put("average_vertical_acceleration", surveyData.optDouble("averageVerticalAcceleration", 0.0));
            sensorData.put("average_horizontal_acceleration", surveyData.optDouble("averageHorizontalAcceleration", 0.0));
            formattedData.put("sensor_data", sensorData);
            
            RequestBody body = RequestBody.create(
                MediaType.parse("application/json; charset=utf-8"),
                formattedData.toString()
            );

            Request request = new Request.Builder()
                .url(url)
                .post(body)
                .addHeader("apikey", SUPABASE_KEY)
                .addHeader("Authorization", "Bearer " + SUPABASE_KEY)
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=representation")
                .build();

            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        if (response.isSuccessful() && response.body() != null) {
                            String responseBody = response.body().string();
                            JSONObject jsonResponse = new JSONObject(responseBody);
                            mainHandler.post(() -> callback.onSuccess(jsonResponse));
                        } else {
                            String errorBody = response.body() != null ? response.body().string() : "";
                            mainHandler.post(() -> callback.onError(
                                "Upload failed: " + response.code() + " " + errorBody));
                        }
                    } catch (Exception e) {
                        mainHandler.post(() -> callback.onError(e.getMessage()));
                    } finally {
                        if (response.body() != null) {
                            response.body().close();
                        }
                    }
                }
            });
        } catch (Exception e) {
            callback.onError(e.getMessage());
        }
    }

    private String getAccessToken() {
        SharedPreferences prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE);
        return prefs.getString("access_token", "");
    }

    public void testApiConnection(SupabaseCallback callback) {
        // Since login is temporarily disabled, use the non-auth version
        testApiConnectionWithoutAuth(callback);
    }

    public void testApiConnectionWithoutAuth(SupabaseCallback callback) {
        try {
            // First, test basic connectivity
            if (!isNetworkAvailable()) {
                callback.onError("No internet connection available. Please check your network settings.");
                return;
            }

            // Test DNS resolution first
            testDnsResolution(SUPABASE_URL, new DnsTestCallback() {
                @Override
                public void onDnsSuccess() {
                    // DNS resolved successfully, proceed with API test
                    performApiTest(callback);
                }

                @Override
                public void onDnsFailure(String error) {
                    callback.onError("DNS Resolution Failed: " + error + 
                        "\n\nPlease check:\n" +
                        "• Internet connection\n" +
                        "• DNS settings\n" +
                        "• Firewall/network restrictions");
                }
            });

        } catch (Exception e) {
            Log.e(TAG, "Error in testApiConnectionWithoutAuth", e);
            callback.onError("Error initializing API test: " + e.getMessage());
        }
    }

    private boolean isNetworkAvailable() {
        try {
            android.net.ConnectivityManager connectivityManager = 
                (android.net.ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (connectivityManager != null) {
                android.net.NetworkInfo activeNetworkInfo = connectivityManager.getActiveNetworkInfo();
                return activeNetworkInfo != null && activeNetworkInfo.isConnected();
            }
        } catch (Exception e) {
            Log.e(TAG, "Error checking network availability", e);
        }
        return false;
    }

    private void testDnsResolution(String url, DnsTestCallback callback) {
        try {
            final String hostname = url.replace("https://", "").replace("http://", "");
            final String finalHostname = hostname.contains("/") ? hostname.substring(0, hostname.indexOf("/")) : hostname;

            // Use a background thread for DNS resolution
            new Thread(() -> {
                try {
                    InetAddress address = InetAddress.getByName(finalHostname);
                    if (address != null) {
                        Log.d(TAG, "DNS Resolution successful for: " + finalHostname + " -> " + address.getHostAddress());
                        mainHandler.post(callback::onDnsSuccess);
                    } else {
                        mainHandler.post(() -> callback.onDnsFailure("Could not resolve hostname: " + finalHostname));
                    }
                } catch (UnknownHostException e) {
                    Log.e(TAG, "DNS Resolution failed for: " + finalHostname, e);
                    mainHandler.post(() -> callback.onDnsFailure("Unknown host: " + finalHostname + "\n" + e.getMessage()));
                } catch (Exception e) {
                    Log.e(TAG, "DNS Resolution error for: " + finalHostname, e);
                    mainHandler.post(() -> callback.onDnsFailure("DNS error: " + e.getMessage()));
                }
            }).start();

        } catch (Exception e) {
            Log.e(TAG, "Error in DNS resolution", e);
            callback.onDnsFailure("Error parsing URL: " + e.getMessage());
        }
    }

    private void performApiTest(SupabaseCallback callback) {
        try {
            // Create test data matching exact schema
            final JSONObject testData = new JSONObject();
            
            // Create timestamp formatter
            SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
            String timestamp = isoFormat.format(new Date());
            
            // Match the exact field names from your Supabase schema
            // testData.put("id", null);  // Let DB generate IDENTITY
            testData.put("client_survey_id", "test_" + System.currentTimeMillis());
            testData.put("survey_name", "API Test Survey");
            testData.put("survey_date", timestamp);  // TIMESTAMPTZ
            
            testData.put("average_speed", 50.5);  // DOUBLE PRECISION
            testData.put("distance_km", 1000.5);  // DOUBLE PRECISION
            
            testData.put("end_latitude", 37.7750);  // DOUBLE PRECISION
            testData.put("end_longitude", -122.4195);  // DOUBLE PRECISION
            testData.put("start_latitude", 37.7749);  // DOUBLE PRECISION
            testData.put("start_longitude", -122.4194);  // DOUBLE PRECISION
            
            // Populate sensor_data for fields not in main columns
            JSONObject sensorData = new JSONObject();
            sensorData.put("average_horizontal_acceleration", 1.8);
            sensorData.put("average_vertical_acceleration", 2.5);
            sensorData.put("max_horizontal_acceleration", 3.2);
            sensorData.put("max_vertical_acceleration", 4.1);
            testData.put("sensor_data", sensorData);
            
            testData.put("gps_path", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
            testData.put("horizontal_accelerations", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
            testData.put("speeds", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
            testData.put("vertical_accelerations", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
            // testData.put("created_at", timestamp);  // Let DB default

            final String url = SUPABASE_URL + "/rest/v1/survey";

            // Create request without authentication
            final Request request = new Request.Builder()
                .url(url)
                .post(RequestBody.create(
                    MediaType.parse("application/json; charset=utf-8"),
                    testData.toString()))
                .addHeader("apikey", SUPABASE_KEY)
                .addHeader("Authorization", "Bearer " + SUPABASE_KEY)
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=representation")
                .build();

            // Log request for debugging
            Log.d(TAG, "Test API Request URL: " + url);
            Log.d(TAG, "Test API Request Headers: " + request.headers());
            Log.d(TAG, "Test API Request Body: " + testData.toString(2));

            // Execute request
            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    Log.e(TAG, "Test API call failed", e);
                    final String errorMessage;
                    
                    // Provide more specific error messages
                    if (e.getMessage().contains("Unable to resolve host")) {
                        errorMessage = "Network Error: Cannot reach Supabase server\n" +
                            "• Check internet connection\n" +
                            "• Try again later\n" +
                            "• Contact support if issue persists";
                    } else if (e.getMessage().contains("timeout")) {
                        errorMessage = "Connection Timeout: Server is not responding\n" +
                            "• Check internet connection\n" +
                            "• Try again later";
                    } else if (e.getMessage().contains("SSL")) {
                        errorMessage = "SSL Error: Secure connection failed\n" +
                            "• Check device date/time\n" +
                            "• Try again later";
                    } else {
                        errorMessage = "API test failed: " + e.getMessage();
                    }
                    
                    mainHandler.post(() -> callback.onError(errorMessage));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        final String responseBody = response.body() != null ? response.body().string() : "";
                        Log.d(TAG, "Test API Response Code: " + response.code());
                        Log.d(TAG, "Test API Response Headers: " + response.headers());
                        Log.d(TAG, "Test API Response Body: " + responseBody);

                        if (response.isSuccessful()) {
                            // Handle array response
                            if (responseBody.startsWith("[")) {
                                JSONArray jsonArray = new JSONArray(responseBody);
                                JSONObject result = jsonArray.getJSONObject(0);  // Get first object from array
                                mainHandler.post(() -> callback.onSuccess(result));
                            } else {
                                // Handle single object response
                                JSONObject result = new JSONObject(responseBody);
                                mainHandler.post(() -> callback.onSuccess(result));
                            }
                        } else {
                            // Check if it's an authentication error (401)
                            if (response.code() == 401) {
                                final String errorMessage = "API connection successful but authentication required. " +
                                    "This is expected while login is temporarily disabled.";
                                try {
                                    JSONObject successResult = new JSONObject();
                                    successResult.put("message", errorMessage);
                                    mainHandler.post(() -> callback.onSuccess(successResult));
                                } catch (JSONException e) {
                                    mainHandler.post(() -> callback.onError("Error creating response: " + e.getMessage()));
                                }
                            } else {
                                final String errorMessage = "API test failed with code " + response.code() +
                                    (responseBody.isEmpty() ? "" : ": " + responseBody);
                                mainHandler.post(() -> callback.onError(errorMessage));
                            }
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error processing test API response", e);
                        mainHandler.post(() -> callback.onError("Error processing API response: " + e.getMessage()));
                    } finally {
                        if (response.body() != null) {
                            response.body().close();
                        }
                    }
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Error creating test API request", e);
            callback.onError("Error creating API request: " + e.getMessage());
        }
    }

    // Interface for DNS test callback
    private interface DnsTestCallback {
        void onDnsSuccess();
        void onDnsFailure(String error);
    }

    public void testApiConnectionWithAuth(SupabaseCallback callback) {
        refreshTokenIfNeeded(() -> {
            try {
                // Create test data matching exact schema
                final JSONObject testData = new JSONObject();
                
                // Create timestamp formatter
                SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
                isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
                String timestamp = isoFormat.format(new Date());
                
                // Match the exact field names from your Supabase schema
                // testData.put("id", null);  // Let DB generate IDENTITY
                testData.put("client_survey_id", "test_" + System.currentTimeMillis());
                testData.put("survey_name", "API Test Survey");
                testData.put("survey_date", timestamp);  // TIMESTAMPTZ
                
                testData.put("average_speed", 50.5);  // DOUBLE PRECISION
                testData.put("distance_km", 1000.5);  // DOUBLE PRECISION
                
                testData.put("end_latitude", 37.7750);  // DOUBLE PRECISION
                testData.put("end_longitude", -122.4195);  // DOUBLE PRECISION
                testData.put("start_latitude", 37.7749);  // DOUBLE PRECISION
                testData.put("start_longitude", -122.4194);  // DOUBLE PRECISION
                
                // Populate sensor_data for fields not in main columns
                JSONObject sensorData = new JSONObject();
                sensorData.put("average_horizontal_acceleration", 1.8);
                sensorData.put("average_vertical_acceleration", 2.5);
                sensorData.put("max_horizontal_acceleration", 3.2);
                sensorData.put("max_vertical_acceleration", 4.1);
                testData.put("sensor_data", sensorData);
                
                testData.put("gps_path", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
                testData.put("horizontal_accelerations", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
                testData.put("speeds", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
                testData.put("vertical_accelerations", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
                // testData.put("created_at", timestamp);  // Let DB default

                final String url = SUPABASE_URL + "/rest/v1/survey";

                // Create request
                final Request request = new Request.Builder()
                    .url(url)
                    .post(RequestBody.create(
                        MediaType.parse("application/json; charset=utf-8"),
                        testData.toString()))
                    .addHeader("apikey", SUPABASE_KEY)
                    .addHeader("Authorization", "Bearer " + getAccessToken())
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=representation")
                    .build();

                // Log request for debugging
                Log.d(TAG, "Test API Request URL: " + url);
                Log.d(TAG, "Test API Request Headers: " + request.headers());
                Log.d(TAG, "Test API Request Body: " + testData.toString(2));

                // Execute request
                client.newCall(request).enqueue(new Callback() {
                    @Override
                    public void onFailure(@NonNull Call call, @NonNull IOException e) {
                        Log.e(TAG, "Test API call failed", e);
                        mainHandler.post(() -> callback.onError("API test failed: " + e.getMessage()));
                    }

                    @Override
                    public void onResponse(@NonNull Call call, @NonNull Response response) {
                        try {
                            final String responseBody = response.body() != null ? response.body().string() : "";
                            Log.d(TAG, "Test API Response Code: " + response.code());
                            Log.d(TAG, "Test API Response Headers: " + response.headers());
                            Log.d(TAG, "Test API Response Body: " + responseBody);

                            if (response.isSuccessful()) {
                                // Handle array response
                                if (responseBody.startsWith("[")) {
                                    JSONArray jsonArray = new JSONArray(responseBody);
                                    JSONObject result = jsonArray.getJSONObject(0);  // Get first object from array
                                    mainHandler.post(() -> callback.onSuccess(result));
                                } else {
                                    // Handle single object response
                                    JSONObject result = new JSONObject(responseBody);
                                    mainHandler.post(() -> callback.onSuccess(result));
                                }
                            } else {
                                final String errorMessage = "API test failed with code " + response.code() +
                                    (responseBody.isEmpty() ? "" : ": " + responseBody);
                                mainHandler.post(() -> callback.onError(errorMessage));
                            }
                        } catch (Exception e) {
                            Log.e(TAG, "Error processing test API response", e);
                            mainHandler.post(() -> callback.onError("Error processing API response: " + e.getMessage()));
                        } finally {
                            if (response.body() != null) {
                                response.body().close();
                            }
                        }
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Error creating test API request", e);
                callback.onError("Error creating API request: " + e.getMessage());
            }
        }, () -> callback.onError("Failed to refresh authentication token"));
    }

    private void refreshTokenIfNeeded(Runnable onSuccess, Runnable onError) {
        SharedPreferences prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE);
        String refreshToken = prefs.getString("refresh_token", null);
        
        if (refreshToken == null) {
            onError.run();
            return;
        }

        try {
            JSONObject refreshData = new JSONObject();
            refreshData.put("refresh_token", refreshToken);

            Request request = new Request.Builder()
                .url(SUPABASE_URL + "/auth/v1/token?grant_type=refresh_token")
                .post(RequestBody.create(
                    MediaType.parse("application/json"),
                    refreshData.toString()))
                .addHeader("apikey", SUPABASE_KEY)
                .addHeader("Content-Type", "application/json")
                .build();

            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    Log.e(TAG, "Token refresh failed", e);
                    mainHandler.post(onError);
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        if (response.isSuccessful() && response.body() != null) {
                            String responseBody = response.body().string();
                            JSONObject jsonResponse = new JSONObject(responseBody);
                            String newAccessToken = jsonResponse.getString("access_token");
                            String newRefreshToken = jsonResponse.getString("refresh_token");

                            // Save new tokens
                            SharedPreferences.Editor editor = prefs.edit();
                            editor.putString("access_token", newAccessToken);
                            editor.putString("refresh_token", newRefreshToken);
                            editor.apply();

                            // Continue with original request
                            mainHandler.post(onSuccess);
                        } else {
                            mainHandler.post(onError);
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error processing refresh token response", e);
                        mainHandler.post(onError);
                    }
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Error refreshing token", e);
            onError.run();
        }
    }

    private OkHttpClient createHttpClient() {
        return new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .dns(new Dns() {
                @Override
                public List<InetAddress> lookup(String hostname) throws UnknownHostException {
                    try {
                        return Arrays.asList(InetAddress.getAllByName(hostname));
                    } catch (NullPointerException e) {
                        throw new UnknownHostException("Couldn't resolve host: " + hostname);
                    }
                }
            })
            .build();
    }

    // Add a comprehensive network diagnostic method
    public void runNetworkDiagnostics(SupabaseCallback callback) {
        try {
            StringBuilder diagnosticReport = new StringBuilder();
            diagnosticReport.append("🔍 Network Diagnostic Report\n\n");
            
            // Test 1: Basic network connectivity
            boolean networkAvailable = isNetworkAvailable();
            diagnosticReport.append("1. Network Available: ").append(networkAvailable ? "✅" : "❌").append("\n");
            
            if (!networkAvailable) {
                diagnosticReport.append("   → No internet connection detected\n");
                callback.onError(diagnosticReport.toString());
                return;
            }
            
            // Test 2: DNS resolution for common domains
            diagnosticReport.append("2. DNS Resolution Tests:\n");
            
            // Test Google DNS
            testDnsResolution("google.com", new DnsTestCallback() {
                @Override
                public void onDnsSuccess() {
                    diagnosticReport.append("   • google.com: ✅\n");
                    
                    // Test Supabase main domain
                    testDnsResolution("supabase.co", new DnsTestCallback() {
                        @Override
                        public void onDnsSuccess() {
                            diagnosticReport.append("   • supabase.co: ✅\n");
                            
                            // Test specific Supabase project
                            testDnsResolution(SUPABASE_URL, new DnsTestCallback() {
                                @Override
                                public void onDnsSuccess() {
                                    diagnosticReport.append("   • ").append(SUPABASE_URL.replace("https://", "")).append(": ✅\n");
                                    diagnosticReport.append("\n✅ All DNS tests passed!\n");
                                    diagnosticReport.append("The issue might be with the specific Supabase project or API key.\n");
                                    try {
                                        JSONObject result = new JSONObject();
                                        result.put("diagnostic", diagnosticReport.toString());
                                        callback.onSuccess(result);
                                    } catch (JSONException e) {
                                        callback.onError("Error creating diagnostic result: " + e.getMessage());
                                    }
                                }
                                
                                @Override
                                public void onDnsFailure(String error) {
                                    diagnosticReport.append("   • ").append(SUPABASE_URL.replace("https://", "")).append(": ❌\n");
                                    diagnosticReport.append("   → Error: ").append(error).append("\n\n");
                                    diagnosticReport.append("❌ Supabase project DNS resolution failed!\n");
                                    diagnosticReport.append("Possible causes:\n");
                                    diagnosticReport.append("• Supabase project is inactive or deleted\n");
                                    diagnosticReport.append("• Project URL is incorrect\n");
                                    diagnosticReport.append("• Network firewall blocking this specific domain\n");
                                    callback.onError(diagnosticReport.toString());
                                }
                            });
                        }
                        
                        @Override
                        public void onDnsFailure(String error) {
                            diagnosticReport.append("   • supabase.co: ❌\n");
                            diagnosticReport.append("   → Error: ").append(error).append("\n\n");
                            diagnosticReport.append("❌ Supabase main domain DNS resolution failed!\n");
                            diagnosticReport.append("This suggests a general DNS or network issue.\n");
                            callback.onError(diagnosticReport.toString());
                        }
                    });
                }
                
                @Override
                public void onDnsFailure(String error) {
                    diagnosticReport.append("   • google.com: ❌\n");
                    diagnosticReport.append("   → Error: ").append(error).append("\n\n");
                    diagnosticReport.append("❌ Basic DNS resolution failed!\n");
                    diagnosticReport.append("This indicates a serious network/DNS issue.\n");
                    callback.onError(diagnosticReport.toString());
                }
            });
            
        } catch (Exception e) {
            Log.e(TAG, "Error in network diagnostics", e);
            callback.onError("Error running network diagnostics: " + e.getMessage());
        }
    }

    // Image Upload Methods

    /**
     * Set to true once the {@code compass_heading} and {@code metadata} columns exist on the
     * {@code survey_images} table. Until then those fields are omitted: PostgREST rejects an
     * insert naming an unknown column with HTTP 400, and the per-image error handling below
     * swallows failures and continues, so a premature flip would silently drop every row.
     *
     * Both columns verified present on the live project (PostgREST insert accepting
     * {@code compass_heading} float + {@code metadata} jsonb), so the flip is safe.
     */
    private static final boolean SURVEY_IMAGES_HAS_PCI_COLUMNS = true;

    public void uploadSurveyImages(String surveyId, int surveyDbId, File imagesDir, SupabaseCallback callback) {
        if (imagesDir == null || !imagesDir.exists() || !imagesDir.isDirectory()) {
            callback.onSuccess(new JSONObject()); // No images to upload
            return;
        }

        // Match what ImageZipWorker exports rather than .jpg alone.
        File[] files = imagesDir.listFiles((dir, name) -> {
            String lower = name.toLowerCase(Locale.US);
            return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png");
        });
        if (files == null || files.length == 0) {
            callback.onSuccess(new JSONObject()); // No images to upload
            return;
        }

        // pci.jsonl carries the authoritative per-image fix, heading and spacing. Where a
        // record exists it beats parsing coordinates back out of the filename.
        Map<String, JSONObject> pciRecords = loadPciRecords(imagesDir.getParentFile());

        Log.d(TAG, "Found " + files.length + " images to upload for survey " + surveyId
                + " (" + pciRecords.size() + " PCI records)");
        JSONArray uploadedImagesArray = new JSONArray();
        uploadNextImage(files, 0, surveyId, surveyDbId, uploadedImagesArray, pciRecords,
                new ImageUploadTally(files.length), callback);
    }

    /**
     * Running count of images that did not make it.
     *
     * <p>Each per-image failure used to be logged and skipped, and the survey still reported
     * success -- so a dropped image left no trace outside logcat and the survey was marked
     * uploaded anyway. The tally travels down the chain so the final callback can say what
     * actually landed.
     */
    private static final class ImageUploadTally {
        final int total;
        int uploaded;
        final List<String> failures = new ArrayList<>();

        ImageUploadTally(int total) {
            this.total = total;
        }

        void recordFailure(@NonNull String filename, @NonNull String reason) {
            failures.add(filename + " (" + reason + ")");
        }

        boolean hasFailures() {
            return !failures.isEmpty();
        }

        @NonNull
        String summary() {
            return uploaded + "/" + total + " images uploaded; failed: "
                    + TextUtils.join(", ", failures);
        }
    }

    /** Read {@code pci.jsonl} into a filename-keyed map. Empty when absent or unreadable. */
    private Map<String, JSONObject> loadPciRecords(@Nullable File surveyDir) {
        Map<String, JSONObject> records = new HashMap<>();
        if (surveyDir == null) return records;
        File pciFile = new File(surveyDir, "pci.jsonl");
        if (!pciFile.exists()) return records;
        try (BufferedReader reader = new BufferedReader(new FileReader(pciFile))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                try {
                    JSONObject obj = new JSONObject(line);
                    String filename = obj.optString("filename", null);
                    if (filename != null) records.put(filename, obj);
                } catch (JSONException ignored) {
                    // A crash can leave a partial trailing line; skip it.
                }
            }
        } catch (IOException e) {
            Log.w(TAG, "Could not read pci.jsonl", e);
        }
        return records;
    }

    private void uploadNextImage(File[] files, int index, String surveyId, int surveyDbId,
                                 JSONArray uploadedImagesArray,
                                 Map<String, JSONObject> pciRecords,
                                 ImageUploadTally tally,
                                 SupabaseCallback callback) {
        if (index >= files.length) {
            // Patch the image list in regardless, so whatever did land is still recorded, then
            // fail the batch if anything was lost.
            updateSurveyMetaDataImages(surveyDbId, uploadedImagesArray, new SupabaseCallback() {
                @Override
                public void onSuccess(JSONObject result) {
                    if (tally.hasFailures()) {
                        Log.e(TAG, "Image upload incomplete: " + tally.summary());
                        callback.onError(tally.summary());
                    } else {
                        callback.onSuccess(result);
                    }
                }

                @Override
                public void onError(String message) {
                    callback.onError(tally.hasFailures()
                            ? message + " (" + tally.summary() + ")" : message);
                }
            });
            return;
        }

        File imageFile = files[index];
        Log.d(TAG, "Uploading image " + (index + 1) + "/" + files.length + ": " + imageFile.getName());

        uploadImageToStorage(surveyId, imageFile, new SupabaseCallback() {
            @Override
            public void onSuccess(JSONObject result) {
                    try {
                        String publicUrl = result.getString("url");
                        String storagePath = result.optString("path", null);

                    double lat = 0, lon = 0;
                    String capturedAt = null;
                    Float compassHeading = null;
                    SimpleDateFormat isoFormat =
                            new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
                    isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

                    JSONObject pciRecord = pciRecords.get(imageFile.getName());
                    if (pciRecord != null) {
                        lat = pciRecord.optDouble("lat", 0);
                        lon = pciRecord.optDouble("lng", 0);
                        long ts = pciRecord.optLong("timestamp", 0);
                        if (ts > 0) capturedAt = isoFormat.format(new Date(ts));
                        if (pciRecord.has("headingDeg")) {
                            compassHeading = (float) pciRecord.optDouble("headingDeg");
                        }
                    } else {
                        // Legacy / non-PCI images: recover GPS from the filename.
                        // Format: img_{timestamp}_{lat}_{lng}_{accuracy}.jpg
                        try {
                            String name = imageFile.getName();
                            String[] parts = name.replace(".jpg", "").split("_");
                            if (parts.length >= 4) {
                                lat = Double.parseDouble(parts[2]);
                                lon = Double.parseDouble(parts[3]);
                            }
                            if (parts.length >= 2) {
                                long ts = Long.parseLong(parts[1]);
                                capturedAt = isoFormat.format(new Date(ts));
                            }
                        } catch (Exception e) {
                            Log.e(TAG, "Error parsing filename GPS", e);
                        }
                    }

                    // Create final copies for inner class access
                    final double finalLat = lat;
                    final double finalLon = lon;
                    final Float finalHeading = compassHeading;

                    // Create image record for DB
                    JSONObject imageRecord = new JSONObject();
                    imageRecord.put("survey_id", surveyDbId);
                    imageRecord.put("filename", imageFile.getName());
                    imageRecord.put("storage_url", publicUrl);
                    // Lets a consumer re-sign the object when the 10-year URL is not what it
                    // wants, instead of parsing the path back out of storage_url.
                    if (storagePath != null && !storagePath.isEmpty()) {
                        imageRecord.put("storage_path", storagePath);
                    }
                    imageRecord.put("storage_bucket", "survey-images");
                    imageRecord.put("latitude", lat);
                    imageRecord.put("longitude", lon);
                    if (capturedAt != null) {
                        imageRecord.put("captured_at", capturedAt);
                    }
                    if (SURVEY_IMAGES_HAS_PCI_COLUMNS && pciRecord != null) {
                        if (compassHeading != null) {
                            imageRecord.put("compass_heading", compassHeading.floatValue());
                        }
                        JSONObject extra = new JSONObject();
                        extra.put("seq", pciRecord.optInt("seq"));
                        extra.put("accuracy", pciRecord.optDouble("accuracy"));
                        extra.put("speedKmh", pciRecord.optDouble("speedKmh"));
                        extra.put("distanceFromLastM", pciRecord.optDouble("distanceFromLastM"));
                        extra.put("headingSource", pciRecord.optString("headingSource", "none"));
                        imageRecord.put("metadata", extra);
                    }

                    // Tell the PCI backend the image has landed, with its heading.
                    if (pciRecord != null) {
                        notifyPciImageUpload(surveyDbId, imageFile.getName(), publicUrl,
                                finalLat, finalLon, finalHeading);
                    }

                    // Insert into survey_images table
                    insertSurveyImageRecord(imageRecord, new SupabaseCallback() {
                        @Override
                        public void onSuccess(JSONObject insertResult) {
                            // Add to metadata array
                            try {
                                JSONObject metaImg = new JSONObject();
                                metaImg.put("url", publicUrl);
                                metaImg.put("filename", imageFile.getName());
                                JSONObject gps = new JSONObject();
                                gps.put("lat", finalLat);
                                gps.put("lon", finalLon);
                                metaImg.put("gps", gps);

                                uploadedImagesArray.put(metaImg);
                                tally.uploaded++;
                            } catch (JSONException e) {
                                Log.e(TAG, "Error creating meta image object", e);
                                tally.recordFailure(imageFile.getName(), "metadata entry failed");
                            }

                            // Process next image
                            uploadNextImage(files, index + 1, surveyId, surveyDbId, uploadedImagesArray, pciRecords, tally, callback);
                        }

                        @Override
                        public void onError(String message) {
                            // The file is in storage but has no row, so keep going and let the
                            // tally fail the batch at the end rather than losing the rest.
                            Log.e(TAG, "Failed to insert image record: " + message);
                            tally.recordFailure(imageFile.getName(), "db insert: " + message);
                            uploadNextImage(files, index + 1, surveyId, surveyDbId, uploadedImagesArray, pciRecords, tally, callback);
                        }
                    });

                } catch (JSONException e) {
                    Log.e(TAG, "Error processing upload result", e);
                    tally.recordFailure(imageFile.getName(), "bad upload result");
                    uploadNextImage(files, index + 1, surveyId, surveyDbId, uploadedImagesArray, pciRecords, tally, callback);
                }
            }

            @Override
            public void onError(String message) {
                Log.e(TAG, "Failed to upload image " + imageFile.getName() + ": " + message);
                tally.recordFailure(imageFile.getName(), message);
                uploadNextImage(files, index + 1, surveyId, surveyDbId, uploadedImagesArray, pciRecords, tally, callback);
            }
        });
    }

    // ==================== Road sign detections ====================
    //
    // Deliberately separate from everything above. The PCI pipeline writes pci.jsonl and
    // lands in survey_images; the detection pipeline writes detections.jsonl and lands in
    // survey_detections. The two never share a table, a column or a request, and a survey
    // recorded in one mode uploads nothing for the other.

    /**
     * Rows per PostgREST array insert.
     *
     * <p>{@code SurveyManager.MAX_DETECTIONS} caps a survey at 10,000 detections, so 500
     * bounds the worst case at 20 sequential requests. A serialized row is roughly 250
     * bytes, putting a full chunk near 125 KB - comfortably inside the 30 s write timeout
     * on a weak field connection. Larger chunks push a single body past half a megabyte,
     * where one timeout costs a fifth of the survey per retry; smaller chunks turn a full
     * survey into hundreds of serial round-trips.
     */
    private static final int DETECTION_CHUNK_SIZE = 500;

    /** Upsert target matches the survey_detections_unique_row index. */
    private static final String DETECTIONS_ENDPOINT =
            "/rest/v1/survey_detections?on_conflict=survey_id,frame_number,class_id,detected_at";

    /**
     * Terminal step of a survey upload: send the road sign detections, then hand the caller
     * the survey record either way.
     *
     * <p>A detection failure must not un-mark the survey - {@code HistoryFragment} reads the
     * {@code id} out of {@code surveyRecord} to persist upload status, and the survey row and
     * its images are already in place by this point. Failures are logged to the survey's own
     * log so they are recoverable after the fact.
     */
    private void finishWithDetections(String surveyId, int surveyDbId, File surveyDir,
                                      boolean pciMode, JSONObject surveyRecord,
                                      SupabaseCallback callback) {
        uploadSurveyDetections(surveyId, surveyDbId, surveyDir, pciMode, new SupabaseCallback() {
            @Override
            public void onSuccess(JSONObject result) {
                mainHandler.post(() -> callback.onSuccess(surveyRecord));
            }

            @Override
            public void onError(String message) {
                Log.e(TAG, "Detection upload failed: " + message);
                logToSurvey(surveyId, "DETECTIONS failed -- " + message);
                mainHandler.post(() -> callback.onSuccess(surveyRecord));
            }
        });
    }

    /**
     * Upload every road sign detection recorded for a finished survey into
     * {@code survey_detections}.
     *
     * <p>Sends nothing at all for a PCI survey: that mode never runs the detector, so any
     * detections file in the folder is a leftover from a previous run of the same survey id
     * and must not be attributed to this one.
     *
     * @param surveyId   client survey id (the folder name), stored as {@code client_survey_id}
     * @param surveyDbId integer id returned by {@code mobile_insert_survey}
     * @param surveyDir  {@code surveys/<id>/} - source of detections.jsonl / detections.json
     * @param pciMode    true when this survey was recorded in PCI mode
     */
    public void uploadSurveyDetections(String surveyId, int surveyDbId, File surveyDir,
                                       boolean pciMode, SupabaseCallback callback) {
        if (pciMode) {
            Log.d(TAG, "Skipping detections for " + surveyId + ": PCI survey");
            logToSurvey(surveyId, "DETECTIONS skipped -- PCI survey");
            callback.onSuccess(new JSONObject());
            return;
        }

        List<JSONObject> rows = loadDetectionRows(surveyDir, surveyId, surveyDbId);
        if (rows.isEmpty()) {
            Log.d(TAG, "No detections to upload for " + surveyId);
            callback.onSuccess(new JSONObject());
            return;
        }

        int chunks = (rows.size() + DETECTION_CHUNK_SIZE - 1) / DETECTION_CHUNK_SIZE;
        Log.d(TAG, "Uploading detections for " + surveyId + ": "
                + rows.size() + " rows in " + chunks + " chunks");
        uploadNextDetectionChunk(rows, 0, surveyId,
                new DetectionUploadTally(rows.size()), callback);
    }

    /**
     * Running count of detection rows that did not land, mirroring {@link ImageUploadTally}.
     * A failed chunk never aborts the rest of the upload; the summary travels to the terminal
     * callback so a partial result is visible instead of being reported as success.
     */
    private static final class DetectionUploadTally {
        final int total;
        int uploaded;
        final List<String> failures = new ArrayList<>();

        DetectionUploadTally(int total) {
            this.total = total;
        }

        void recordFailure(int fromIndex, int toIndexExclusive, @NonNull String reason) {
            failures.add("rows " + fromIndex + "-" + (toIndexExclusive - 1) + " (" + reason + ")");
        }

        boolean hasFailures() {
            return !failures.isEmpty();
        }

        @NonNull
        String summary() {
            String s = uploaded + "/" + total + " detections uploaded";
            return hasFailures() ? s + "; failed: " + TextUtils.join(", ", failures) : s;
        }
    }

    /**
     * Read the survey's detections into upload-ready rows.
     *
     * <p>Prefers {@code detections.jsonl}, which is never deleted after consolidation and can
     * be read a line at a time - peak heap is one record regardless of survey length. Falls
     * back to the consolidated {@code detections.json} for surveys recovered or restored
     * without the stream file, parsed with a streaming reader rather than materialising the
     * whole array.
     *
     * <p>Package-private and static so the parsing and column mapping stay testable without
     * an HTTP seam.
     */
    @NonNull
    static List<JSONObject> loadDetectionRows(@Nullable File surveyDir,
                                              String surveyId, int surveyDbId) {
        List<JSONObject> rows = new ArrayList<>();
        if (surveyDir == null) return rows;

        Gson gson = new Gson();
        File jsonl = new File(surveyDir, "detections.jsonl");
        if (jsonl.exists()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(jsonl))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty()) continue;
                    try {
                        DetectionMetadata meta = gson.fromJson(line, DetectionMetadata.class);
                        JSONObject row = toDetectionRow(meta, surveyId, surveyDbId);
                        if (row != null) rows.add(row);
                    } catch (Exception e) {
                        // A crash mid-write leaves a truncated final line. Skip it rather
                        // than lose every detection before it.
                        Log.w(TAG, "Skipping malformed detections.jsonl line", e);
                    }
                }
                return rows;
            } catch (Exception e) {
                Log.w(TAG, "Could not read detections.jsonl", e);
                rows.clear();
            }
        }

        File consolidated = new File(surveyDir, "detections.json");
        if (!consolidated.exists()) return rows;
        try (JsonReader jr = new JsonReader(new BufferedReader(new FileReader(consolidated)))) {
            jr.beginArray();
            while (jr.hasNext()) {
                DetectionMetadata meta = gson.fromJson(jr, DetectionMetadata.class);
                JSONObject row = toDetectionRow(meta, surveyId, surveyDbId);
                if (row != null) rows.add(row);
            }
            jr.endArray();
        } catch (Exception e) {
            Log.w(TAG, "Could not read detections.json", e);
        }
        return rows;
    }

    /**
     * Map one detection to its {@code survey_detections} row.
     *
     * <p>Every row carries the identical key set, with {@link JSONObject#NULL} standing in for
     * an absent bbox or image reference. This is not cosmetic: PostgREST rejects a bulk insert
     * whose objects differ in shape with {@code PGRST102 "All object keys must match"}, so a
     * single detection lacking an image reference would otherwise fail its whole 500-row chunk.
     *
     * @return null when the record cannot produce a {@code detected_at}, which is NOT NULL -
     *         letting it through would reject the whole chunk it travels in.
     */
    @Nullable
    static JSONObject toDetectionRow(@Nullable DetectionMetadata meta,
                                     String surveyId, int surveyDbId) {
        if (meta == null) return null;
        try {
            String detectedAt = meta.dateTime;
            if (detectedAt == null || detectedAt.isEmpty()) {
                if (meta.timestamp <= 0) return null;
                SimpleDateFormat isoFormat =
                        new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
                isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
                detectedAt = isoFormat.format(new Date(meta.timestamp));
            }

            JSONObject row = new JSONObject();
            row.put("survey_id", surveyDbId);
            row.put("client_survey_id",
                    (meta.surveyId != null && !meta.surveyId.isEmpty()) ? meta.surveyId : surveyId);
            row.put("frame_number", meta.frameNumber);
            row.put("detected_at", detectedAt);
            // JSONObject.put removes the key when the value is null, which would break the
            // uniform key set - so nulls are written explicitly here and below.
            row.put("sign_type", meta.signType != null ? meta.signType : JSONObject.NULL);
            row.put("class_id", meta.classId);
            row.put("confidence", meta.confidence);
            row.put("latitude", meta.latitude);
            row.put("longitude", meta.longitude);
            // Explicit nulls, never omitted keys - see the PGRST102 note above.
            if (meta.boundingBox != null && meta.boundingBox.length == 4) {
                JSONArray bbox = new JSONArray();
                for (float v : meta.boundingBox) bbox.put(v);
                row.put("bbox", bbox);
            } else {
                row.put("bbox", JSONObject.NULL);
            }
            if (meta.imageReference != null && !meta.imageReference.isEmpty()) {
                row.put("image_reference", meta.imageReference);
            } else {
                row.put("image_reference", JSONObject.NULL);
            }
            return row;
        } catch (JSONException e) {
            Log.w(TAG, "Could not build detection row", e);
            return null;
        }
    }

    /**
     * Send one chunk, then the next. Serial by index recursion, mirroring
     * {@link #uploadNextImage}: a failed chunk is recorded and skipped rather than aborting
     * the remaining rows. Depth is bounded by the chunk count and each step runs on a fresh
     * OkHttp callback stack.
     */
    private void uploadNextDetectionChunk(List<JSONObject> rows, int fromIndex, String surveyId,
                                          DetectionUploadTally tally, SupabaseCallback callback) {
        if (fromIndex >= rows.size()) {
            Log.d(TAG, "Detections done for " + surveyId + ": " + tally.summary());
            logToSurvey(surveyId, "DETECTIONS " + tally.summary());
            if (tally.hasFailures()) {
                callback.onError(tally.summary());
            } else {
                callback.onSuccess(new JSONObject());
            }
            return;
        }

        final int end = Math.min(fromIndex + DETECTION_CHUNK_SIZE, rows.size());
        JSONArray chunk = new JSONArray();
        for (int i = fromIndex; i < end; i++) {
            chunk.put(rows.get(i));
        }
        final int count = end - fromIndex;

        insertSurveyDetectionRows(chunk, new SupabaseCallback() {
            @Override
            public void onSuccess(JSONObject result) {
                tally.uploaded += count;
                uploadNextDetectionChunk(rows, end, surveyId, tally, callback);
            }

            @Override
            public void onError(String message) {
                Log.e(TAG, "Detection chunk " + fromIndex + "-" + (end - 1)
                        + " failed: " + message);
                tally.recordFailure(fromIndex, end, message);
                uploadNextDetectionChunk(rows, end, surveyId, tally, callback);
            }
        });
    }

    /**
     * One bulk upsert into {@code survey_detections}.
     *
     * <p>Same request shape as {@link #insertSurveyImageRecord}, but the body is a JSON array -
     * PostgREST accepts an array for bulk insert at the same endpoint. {@code merge-duplicates}
     * against the unique index makes a retry after a partial upload idempotent, which needs
     * both the INSERT and UPDATE policies to be present on the table.
     */
    private void insertSurveyDetectionRows(JSONArray rows, SupabaseCallback callback) {
        try {
            String url = SUPABASE_URL + DETECTIONS_ENDPOINT;
            String token = getAccessToken();
            if (token == null || token.isEmpty()) token = SUPABASE_ANON_KEY;

            RequestBody body = RequestBody.create(
                    MediaType.parse("application/json; charset=utf-8"), rows.toString());
            Request request = new Request.Builder()
                    .url(url)
                    .post(body)
                    .addHeader("apikey", SUPABASE_KEY)
                    .addHeader("Authorization", "Bearer " + token)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=minimal,resolution=merge-duplicates")
                    .build();

            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    Log.e(TAG, "Detection insert request failed", e);
                    callback.onError(e.getMessage() != null ? e.getMessage() : "network error");
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        if (response.isSuccessful()) {
                            callback.onSuccess(new JSONObject());
                        } else {
                            String responseBody =
                                    response.body() != null ? response.body().string() : "";
                            callback.onError("HTTP " + response.code() + " " + responseBody);
                        }
                    } catch (Exception e) {
                        callback.onError("Error processing response: " + e.getMessage());
                    } finally {
                        if (response.body() != null) {
                            response.body().close();
                        }
                    }
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Error preparing detection insert", e);
            callback.onError("Error preparing detection insert: " + e.getMessage());
        }
    }

    /**
     * Tell the PaveAgent backend that a PCI image has landed in storage, passing the compass
     * heading so it can be paired with the segmentation result.
     *
     * <p>Fire-and-forget: the Supabase row is the record of truth for the app, and the upload
     * must not stall or fail because the analysis backend is unreachable.
     */
    private void notifyPciImageUpload(int surveyDbId, String filename, String storageUrl,
                                      double lat, double lon, @Nullable Float compassHeading) {
        // Everything this call sends is already in survey_images; it only asks the backend to
        // score the image. While BACKEND_API_URL still points at localhost there is nothing on
        // the other end -- localhost is the tablet -- so skip it rather than burn a connection
        // timeout per image. Setting a real URL re-enables it with no other change.
        if (!isBackendConfigured()) {
            Log.d(TAG, "Skipping notify-upload for " + filename + ": backend URL not configured");
            return;
        }

        try {
            PaveAgentApiClient.getInstance(context).notifyImageUpload(
                    surveyDbId, filename, storageUrl, lat, lon, compassHeading,
                    new PaveAgentApiClient.ApiCallback<PaveAgentApiClient.NotifyUploadResponse>() {
                        @Override
                        public void onSuccess(PaveAgentApiClient.NotifyUploadResponse result) {
                            Log.d(TAG, "notify-upload ok for " + filename
                                    + " (backend count=" + result.imageCount + ")");
                        }

                        @Override
                        public void onError(String message) {
                            Log.w(TAG, "notify-upload failed for " + filename + ": " + message);
                        }
                    });
        } catch (Exception e) {
            Log.w(TAG, "notify-upload could not be sent for " + filename, e);
        }
    }

    /**
     * True when a storage upload failed only because the object is already there.
     *
     * <p>Storage does not report this as HTTP 409: it answers <em>HTTP 400</em> with the 409 in
     * the body, as {@code {"statusCode":"409","error":"Duplicate","code":"KeyAlreadyExists"}}.
     * Checking {@code response.code()} therefore never matches -- verified against the live
     * bucket, not assumed.
     */
    private static boolean isDuplicateObject(@Nullable String responseBody) {
        if (responseBody == null || responseBody.isEmpty()) {
            return false;
        }
        try {
            JSONObject error = new JSONObject(responseBody);
            return "409".equals(error.optString("statusCode"))
                    || "KeyAlreadyExists".equals(error.optString("code"))
                    || "Duplicate".equals(error.optString("error"));
        } catch (JSONException e) {
            return false;
        }
    }

    public void uploadImageToStorage(String surveyId, File imageFile, SupabaseCallback callback) {
        try {
            String filename = imageFile.getName();
            String path = surveyId + "/" + filename;
            String url = SUPABASE_URL + "/storage/v1/object/survey-images/" + path;

            RequestBody body = RequestBody.create(MediaType.parse("image/jpeg"), imageFile);
            
            String token = getAccessToken();
            if (token == null || token.isEmpty()) {
                token = SUPABASE_ANON_KEY;
            }

            // Deliberately NOT x-upsert. Upsert makes this an UPDATE on storage.objects, and the
            // anon role only holds INSERT on survey-images -- so re-sending a file that is
            // already stored came back 403 "new row violates row-level security policy" and was
            // reported as a lost image. Plain POST returns 409 Duplicate instead, which
            // onResponse below treats as "already there", making retries idempotent. Keeping
            // anon at INSERT-only also means a leaked publishable key cannot overwrite existing
            // survey images.
            Request request = new Request.Builder()
                .url(url)
                .post(body)
                .addHeader("apikey", SUPABASE_KEY)
                .addHeader("Authorization", "Bearer " + token)
                .addHeader("Content-Type", "image/jpeg")
                .build();

            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        String responseBody = response.body() != null ? response.body().string() : "";

                        // A duplicate means a previous attempt already stored this exact object.
                        // Image filenames carry their capture timestamp and coordinates, so the
                        // same name is always the same bytes -- the file is present and this is a
                        // success, not a failure. Without this, any retry of a survey whose
                        // images already landed would fail forever and the survey could never be
                        // marked uploaded.
                        boolean alreadyStored =
                                !response.isSuccessful() && isDuplicateObject(responseBody);
                        if (alreadyStored) {
                            Log.d(TAG, "Image already in storage, reusing: " + path);
                        }

                        if (response.isSuccessful() || alreadyStored) {
                            // survey-images is a private bucket, so a signed URL is the only
                            // usable link. There is deliberately no public-URL fallback: that
                            // path produced a /object/public/... link that can never resolve and
                            // then stored it in survey_images.storage_url as if it worked.
                                getSignedUrl(path, new SupabaseCallback() {
                                    @Override
                                    public void onSuccess(JSONObject result) {
                                        try {
                                            result.put("path", path);
                                        } catch (JSONException e) {
                                            Log.w(TAG, "Could not attach storage path", e);
                                        }
                                        mainHandler.post(() -> callback.onSuccess(result));
                                    }

                                    @Override
                                    public void onError(String message) {
                                        mainHandler.post(() -> callback.onError(
                                                "Signing failed for " + path + ": " + message));
                                    }
                                });
                            } else {
                                final String detail = "HTTP " + response.code() + " " + responseBody;
                                mainHandler.post(() -> callback.onError(detail));
                            }
                    } catch (Exception e) {
                        mainHandler.post(() -> callback.onError(e.getMessage()));
                    } finally {
                        if (response.body() != null) response.body().close();
                    }
                }
            });
        } catch (Exception e) {
            callback.onError(e.getMessage());
        }
    }

    public void getSignedUrl(String path, SupabaseCallback callback) {
        try {
            // Correct format: /storage/v1/object/sign/{bucket}/{path}
            // Bucket is 'survey-images'
            // Path is passed as 'surveyId/filename'
            String url = SUPABASE_URL + "/storage/v1/object/sign/survey-images/" + path;
            
            JSONObject jsonBody = new JSONObject();
            jsonBody.put("expiresIn", 315360000); // 10 years
            
            RequestBody body = RequestBody.create(
                MediaType.parse("application/json; charset=utf-8"),
                jsonBody.toString());

            String token = getAccessToken();
            if (token == null || token.isEmpty()) {
                token = SUPABASE_ANON_KEY;
            }

            Request request = new Request.Builder()
                .url(url)
                .post(body)
                .addHeader("apikey", SUPABASE_KEY)
                .addHeader("Authorization", "Bearer " + token)
                .addHeader("Content-Type", "application/json")
                .build();

            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        String responseBody = response.body() != null ? response.body().string() : "";
                        
                        if (response.isSuccessful()) {
                            JSONObject jsonResponse = new JSONObject(responseBody);
                            
                            // The response contains "signedURL" which is a path relative to the domain
                            // Example: "/storage/v1/object/sign/survey-images/folder/file.jpg?token=..."
                            // OR it might be relative to the bucket depending on API version.
                            // The 'signedURL' field usually includes the full path starting from /storage/v1...
                            // Let's prepend SUPABASE_URL to it.
                            
                            String signedPath = jsonResponse.getString("signedURL");
                            
                            // The signedURL returned is usually like "/object/sign/..." (relative to API root)
                            // or sometimes "/storage/v1/object/sign/..." depending on version.
                            // BUT our logs show it returns "/object/sign/..."
                            // AND manual testing shows we NEED "/storage/v1" prefix.
                            
                            String fullUrl;
                            if (signedPath.startsWith("/storage/v1")) {
                                fullUrl = SUPABASE_URL + signedPath;
                            } else {
                                fullUrl = SUPABASE_URL + "/storage/v1" + signedPath;
                            }
                            
                            JSONObject result = new JSONObject();
                            result.put("url", fullUrl);
                            mainHandler.post(() -> callback.onSuccess(result));
                        } else {
                            mainHandler.post(() -> callback.onError("Failed to sign URL: " + responseBody));
                        }
                    } catch (Exception e) {
                        mainHandler.post(() -> callback.onError(e.getMessage()));
                    } finally {
                        if (response.body() != null) response.body().close();
                    }
                }
            });
        } catch (Exception e) {
            callback.onError(e.getMessage());
        }
    }

    public void insertSurveyImageRecord(JSONObject imageData, SupabaseCallback callback) {
        try {
            // Upsert on the (survey_id, filename) unique index. Retrying a survey whose images
            // partly failed re-sends every file, and a plain insert would now hit a unique
            // violation on the ones that already succeeded -- turning a recoverable retry into a
            // permanent failure. merge-duplicates refreshes the row (the signed URL is new) and
            // leaves the count correct either way.
            String url = SUPABASE_URL + "/rest/v1/survey_images?on_conflict=survey_id,filename";

            String token = getAccessToken();
            if (token == null || token.isEmpty()) {
                token = SUPABASE_ANON_KEY;
            }

            RequestBody body = RequestBody.create(
                MediaType.parse("application/json; charset=utf-8"),
                imageData.toString());

            Request request = new Request.Builder()
                .url(url)
                .post(body)
                .addHeader("apikey", SUPABASE_KEY)
                .addHeader("Authorization", "Bearer " + token)
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=minimal,resolution=merge-duplicates")
                .build();

            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        if (response.isSuccessful()) {
                            mainHandler.post(() -> callback.onSuccess(new JSONObject()));
                        } else {
                            String errorBody = response.body() != null ? response.body().string() : "";
                            mainHandler.post(() -> callback.onError(errorBody));
                        }
                    } catch (Exception e) {
                        mainHandler.post(() -> callback.onError(e.getMessage()));
                    } finally {
                        if (response.body() != null) response.body().close();
                    }
                }
            });
        } catch (Exception e) {
            callback.onError(e.getMessage());
        }
    }

    public void updateSurveyMetaDataImages(int surveyDbId, JSONArray imagesArray, SupabaseCallback callback) {
        try {
            // The merge into meta_data happens server-side in mobile_set_survey_images: reading
            // meta_data back first would need a SELECT on survey, which anon does not have.
            JSONObject rpcArgs = new JSONObject();
            rpcArgs.put("p_survey_id", surveyDbId);
            rpcArgs.put("p_images", imagesArray);

            String token = getAccessToken();
            if (token == null || token.isEmpty()) {
                token = SUPABASE_KEY;
            }

            RequestBody body = RequestBody.create(
                MediaType.parse("application/json; charset=utf-8"),
                rpcArgs.toString());

            Request request = new Request.Builder()
                .url(SUPABASE_URL + RPC_SET_SURVEY_IMAGES)
                .post(body)
                .addHeader("apikey", SUPABASE_KEY)
                .addHeader("Authorization", "Bearer " + token)
                .addHeader("Content-Type", "application/json")
                .build();

            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        if (response.isSuccessful()) {
                            mainHandler.post(() -> callback.onSuccess(new JSONObject()));
                        } else {
                            String errorBody = response.body() != null ? response.body().string() : "";
                            mainHandler.post(() -> callback.onError("Update metadata failed: " + errorBody));
                        }
                    } catch (Exception e) {
                        mainHandler.post(() -> callback.onError(e.getMessage()));
                    } finally {
                        if (response.body() != null) response.body().close();
                    }
                }
            });
        } catch (Exception e) {
            callback.onError(e.getMessage());
        }
    }
}