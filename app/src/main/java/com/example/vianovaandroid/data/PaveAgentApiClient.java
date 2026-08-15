package com.example.vianovaandroid.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import com.example.vianovaandroid.telemetry.AppErrorLogger;
import androidx.annotation.NonNull;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * PaveAgent Backend API Client
 * 
 * This client handles communication with the PaveAgent backend API
 * for survey management operations including check-in, data upload, and finishing.
 * 
 * Architecture:
 * - Android App -> PaveAgent Backend API -> Supabase
 * - Direct Supabase Storage uploads for images (handled by SupabaseClient)
 */
public class PaveAgentApiClient {
    private static final String TAG = "PaveAgentApiClient";
    private static PaveAgentApiClient instance;
    private final Context context;
    private final OkHttpClient client;
    private final Handler mainHandler;
    
    // Backend API Configuration
    // TODO: Update with production backend URL
    private static final String BACKEND_API_URL = "http://localhost:8001";
    private static final String API_VERSION = "v1";
    private static final String MOBILE_API_PATH = "/api/" + API_VERSION + "/mobile";
    
    private static final MediaType JSON_MEDIA_TYPE = MediaType.parse("application/json; charset=utf-8");
    
    // ========================================
    // API Response Callbacks
    // ========================================
    
    public interface ApiCallback<T> {
        void onSuccess(T result);
        void onError(String message);
    }
    
    // ========================================
    // Singleton Pattern
    // ========================================
    
    private PaveAgentApiClient(Context context) {
        this.context = context.getApplicationContext();
        this.client = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build();
        this.mainHandler = new Handler(Looper.getMainLooper());
    }
    
    public static synchronized PaveAgentApiClient getInstance(Context context) {
        if (instance == null) {
            instance = new PaveAgentApiClient(context);
        }
        return instance;
    }

    private void telemetryError(@NonNull Throwable e) {
        AppErrorLogger.recordError(context, e, TAG);
    }
    
    // ========================================
    // API Endpoints
    // ========================================
    
    /**
     * Check-in to start a new survey session.
     * This creates a new survey record in the backend and returns the survey ID.
     * 
     * @param projectId The project ID to associate the survey with
     * @param surveyName Human-readable name for the survey
     * @param callback Callback for the response
     */
    public void checkIn(int projectId, String surveyName, ApiCallback<CheckInResponse> callback) {
        try {
            String deviceId = Settings.Secure.getString(
                context.getContentResolver(),
                Settings.Secure.ANDROID_ID
            );
            
            String clientSurveyId = "survey_" + System.currentTimeMillis();
            
            JSONObject requestBody = new JSONObject();
            requestBody.put("project_id", projectId);
            requestBody.put("device_id", deviceId);
            requestBody.put("surveyor_id", getSurveyorId());
            requestBody.put("client_survey_id", clientSurveyId);
            
            String url = BACKEND_API_URL + MOBILE_API_PATH + "/check-in";
            
            Request request = new Request.Builder()
                .url(url)
                .post(RequestBody.create(JSON_MEDIA_TYPE, requestBody.toString()))
                .addHeader("Content-Type", "application/json")
                .build();
            
            Log.d(TAG, "Check-in request to: " + url);
            Log.d(TAG, "Check-in body: " + requestBody.toString(2));
            
            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    Log.e(TAG, "Check-in failed", e);
                    telemetryError(e);
                    mainHandler.post(() -> callback.onError("Check-in failed: " + e.getMessage()));
                }
                
                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        String responseBody = response.body() != null ? response.body().string() : "";
                        Log.d(TAG, "Check-in response: " + response.code() + " - " + responseBody);
                        
                        if (response.isSuccessful()) {
                            JSONObject json = new JSONObject(responseBody);
                            CheckInResponse result = new CheckInResponse(
                                json.getString("status"),
                                json.getInt("survey_id"),
                                json.getString("message"),
                                clientSurveyId
                            );
                            mainHandler.post(() -> callback.onSuccess(result));
                        } else {
                            mainHandler.post(() -> callback.onError("Check-in failed: " + responseBody));
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error processing check-in response", e);
                        telemetryError(e);
                        mainHandler.post(() -> callback.onError("Error: " + e.getMessage()));
                    } finally {
                        if (response.body() != null) response.body().close();
                    }
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Error creating check-in request", e);
            telemetryError(e);
            callback.onError("Error: " + e.getMessage());
        }
    }
    
    /**
     * Upload survey data including sensor readings and GPS path.
     * 
     * @param surveyId Backend survey ID (from check-in)
     * @param surveyData The collected survey data
     * @param callback Callback for the response
     */
    public void uploadSurveyData(int surveyId, SurveyData surveyData, ApiCallback<UploadDataResponse> callback) {
        try {
            SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
            
            // Build the data payload
            JSONObject dataPayload = new JSONObject();
            dataPayload.put("surveyId", surveyData.getSurveyId());
            dataPayload.put("surveyName", surveyData.getSurveyName());
            dataPayload.put("startTime", surveyData.getStartTimeString());
            dataPayload.put("endTime", surveyData.getEndTime() != null ? 
                isoFormat.format(surveyData.getEndTime()) : isoFormat.format(new Date()));
            
            // Calculate duration
            long durationMs = 0;
            if (surveyData.getStartTime() != null && surveyData.getEndTime() != null) {
                durationMs = surveyData.getEndTime().getTime() - surveyData.getStartTime().getTime();
            }
            dataPayload.put("duration", (int)(durationMs / 1000));
            
            // Metrics
            dataPayload.put("distance", surveyData.getTotalDistance() / 1000.0); // Convert to km
            dataPayload.put("dataPoints", surveyData.getSpeeds().size());
            dataPayload.put("averageSpeed", surveyData.getAverageSpeed());
            dataPayload.put("maxSpeed", surveyData.getAverageSpeed() * 1.5); // Estimate
            dataPayload.put("averageVerticalAcceleration", surveyData.getAverageVerticalAcceleration());
            
            // Location data
            dataPayload.put("startLatitude", surveyData.getStartLatitude());
            dataPayload.put("startLongitude", surveyData.getStartLongitude());
            dataPayload.put("endLatitude", surveyData.getEndLatitude());
            dataPayload.put("endLongitude", surveyData.getEndLongitude());
            
            // GPS path
            JSONArray gpsPathArray = new JSONArray();
            for (GpsPoint point : surveyData.getGpsPath()) {
                JSONObject pointObj = new JSONObject();
                pointObj.put("lat", point.getLatitude());
                pointObj.put("lng", point.getLongitude());
                pointObj.put("alt", point.getAltitude());
                pointObj.put("timestamp", isoFormat.format(new Date(point.getTimestamp())));
                gpsPathArray.put(pointObj);
            }
            dataPayload.put("gpsPath", gpsPathArray);
            
            // Sensor arrays
            dataPayload.put("speeds", new JSONArray(surveyData.getSpeeds()));
            dataPayload.put("verticalAccelerations", new JSONArray(surveyData.getVerticalAccelerations()));
            dataPayload.put("horizontalAccelerations", new JSONArray(surveyData.getHorizontalAccelerations()));
            
            // Build request body
            JSONObject requestBody = new JSONObject();
            requestBody.put("survey_id", surveyId);
            requestBody.put("data", dataPayload);
            
            String url = BACKEND_API_URL + MOBILE_API_PATH + "/upload-data";
            
            Request request = new Request.Builder()
                .url(url)
                .post(RequestBody.create(JSON_MEDIA_TYPE, requestBody.toString()))
                .addHeader("Content-Type", "application/json")
                .build();
            
            Log.d(TAG, "Upload data request to: " + url);
            
            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    Log.e(TAG, "Upload data failed", e);
                    telemetryError(e);
                    mainHandler.post(() -> callback.onError("Upload failed: " + e.getMessage()));
                }
                
                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        String responseBody = response.body() != null ? response.body().string() : "";
                        Log.d(TAG, "Upload data response: " + response.code() + " - " + responseBody);
                        
                        if (response.isSuccessful()) {
                            JSONObject json = new JSONObject(responseBody);
                            UploadDataResponse result = new UploadDataResponse(
                                json.getString("status"),
                                json.getInt("survey_id"),
                                json.optString("client_survey_id", null),
                                json.optInt("intervals_count", 0),
                                json.getString("message")
                            );
                            mainHandler.post(() -> callback.onSuccess(result));
                        } else {
                            mainHandler.post(() -> callback.onError("Upload failed: " + responseBody));
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error processing upload response", e);
                        telemetryError(e);
                        mainHandler.post(() -> callback.onError("Error: " + e.getMessage()));
                    } finally {
                        if (response.body() != null) response.body().close();
                    }
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Error creating upload request", e);
            telemetryError(e);
            callback.onError("Error: " + e.getMessage());
        }
    }
    
    /**
     * Notify backend about an image upload to Supabase Storage.
     * 
     * @param surveyId Backend survey ID
     * @param filename Image filename
     * @param storageUrl Supabase Storage URL
     * @param latitude GPS latitude
     * @param longitude GPS longitude
     * @param compassHeading Compass heading in degrees
     * @param callback Callback for the response
     */
    public void notifyImageUpload(int surveyId, String filename, String storageUrl,
                                   Double latitude, Double longitude, Float compassHeading,
                                   ApiCallback<NotifyUploadResponse> callback) {
        try {
            SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
            
            JSONObject requestBody = new JSONObject();
            requestBody.put("survey_id", surveyId);
            requestBody.put("filename", filename);
            requestBody.put("url", storageUrl);
            requestBody.put("timestamp", isoFormat.format(new Date()));
            
            if (latitude != null && longitude != null) {
                JSONObject gps = new JSONObject();
                gps.put("lat", latitude);
                gps.put("lon", longitude);
                requestBody.put("gps", gps);
            }
            
            if (compassHeading != null) {
                requestBody.put("compass", compassHeading);
            }
            
            String url = BACKEND_API_URL + MOBILE_API_PATH + "/notify-upload";
            
            Request request = new Request.Builder()
                .url(url)
                .post(RequestBody.create(JSON_MEDIA_TYPE, requestBody.toString()))
                .addHeader("Content-Type", "application/json")
                .build();
            
            Log.d(TAG, "Notify upload request to: " + url);
            
            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    Log.e(TAG, "Notify upload failed", e);
                    telemetryError(e);
                    mainHandler.post(() -> callback.onError("Notify failed: " + e.getMessage()));
                }
                
                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        String responseBody = response.body() != null ? response.body().string() : "";
                        Log.d(TAG, "Notify upload response: " + response.code() + " - " + responseBody);
                        
                        if (response.isSuccessful()) {
                            JSONObject json = new JSONObject(responseBody);
                            NotifyUploadResponse result = new NotifyUploadResponse(
                                json.getString("status"),
                                json.getInt("survey_id"),
                                json.optInt("image_count", 0),
                                json.getString("message")
                            );
                            mainHandler.post(() -> callback.onSuccess(result));
                        } else {
                            mainHandler.post(() -> callback.onError("Notify failed: " + responseBody));
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error processing notify response", e);
                        telemetryError(e);
                        mainHandler.post(() -> callback.onError("Error: " + e.getMessage()));
                    } finally {
                        if (response.body() != null) response.body().close();
                    }
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Error creating notify request", e);
            telemetryError(e);
            callback.onError("Error: " + e.getMessage());
        }
    }
    
    /**
     * Finish a survey and trigger backend processing.
     * 
     * @param surveyId Backend survey ID
     * @param callback Callback for the response
     */
    public void finishSurvey(int surveyId, ApiCallback<FinishResponse> callback) {
        try {
            String url = BACKEND_API_URL + MOBILE_API_PATH + "/finish/" + surveyId;
            
            Request request = new Request.Builder()
                .url(url)
                .post(RequestBody.create(JSON_MEDIA_TYPE, "{}"))
                .addHeader("Content-Type", "application/json")
                .build();
            
            Log.d(TAG, "Finish survey request to: " + url);
            
            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    Log.e(TAG, "Finish survey failed", e);
                    telemetryError(e);
                    mainHandler.post(() -> callback.onError("Finish failed: " + e.getMessage()));
                }
                
                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        String responseBody = response.body() != null ? response.body().string() : "";
                        Log.d(TAG, "Finish survey response: " + response.code() + " - " + responseBody);
                        
                        if (response.isSuccessful()) {
                            JSONObject json = new JSONObject(responseBody);
                            FinishResponse result = new FinishResponse(
                                json.getString("status"),
                                json.getInt("survey_id"),
                                json.getString("message"),
                                json.has("pci_score") && !json.isNull("pci_score") ? 
                                    json.getDouble("pci_score") : null
                            );
                            mainHandler.post(() -> callback.onSuccess(result));
                        } else {
                            mainHandler.post(() -> callback.onError("Finish failed: " + responseBody));
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error processing finish response", e);
                        telemetryError(e);
                        mainHandler.post(() -> callback.onError("Error: " + e.getMessage()));
                    } finally {
                        if (response.body() != null) response.body().close();
                    }
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Error creating finish request", e);
            telemetryError(e);
            callback.onError("Error: " + e.getMessage());
        }
    }
    
    /**
     * Get the status of a survey.
     * 
     * @param surveyId Backend survey ID
     * @param callback Callback for the response
     */
    public void getSurveyStatus(int surveyId, ApiCallback<SurveyStatusResponse> callback) {
        try {
            String url = BACKEND_API_URL + MOBILE_API_PATH + "/survey/" + surveyId + "/status";
            
            Request request = new Request.Builder()
                .url(url)
                .get()
                .build();
            
            Log.d(TAG, "Get survey status request to: " + url);
            
            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    Log.e(TAG, "Get status failed", e);
                    telemetryError(e);
                    mainHandler.post(() -> callback.onError("Get status failed: " + e.getMessage()));
                }
                
                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        String responseBody = response.body() != null ? response.body().string() : "";
                        Log.d(TAG, "Get status response: " + response.code() + " - " + responseBody);
                        
                        if (response.isSuccessful()) {
                            JSONObject json = new JSONObject(responseBody);
                            SurveyStatusResponse result = new SurveyStatusResponse(
                                json.getInt("survey_id"),
                                json.getString("status"),
                                json.optInt("image_count", 0),
                                json.has("pci_score") && !json.isNull("pci_score") ? 
                                    json.getDouble("pci_score") : null,
                                json.getString("message")
                            );
                            mainHandler.post(() -> callback.onSuccess(result));
                        } else {
                            mainHandler.post(() -> callback.onError("Get status failed: " + responseBody));
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error processing status response", e);
                        telemetryError(e);
                        mainHandler.post(() -> callback.onError("Error: " + e.getMessage()));
                    } finally {
                        if (response.body() != null) response.body().close();
                    }
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Error creating status request", e);
            telemetryError(e);
            callback.onError("Error: " + e.getMessage());
        }
    }
    
    // ========================================
    // Helper Methods
    // ========================================
    
    private String getSurveyorId() {
        // Get surveyor ID from shared preferences or return device ID
        android.content.SharedPreferences prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE);
        String surveyorId = prefs.getString("surveyor_id", null);
        if (surveyorId == null) {
            surveyorId = Settings.Secure.getString(
                context.getContentResolver(),
                Settings.Secure.ANDROID_ID
            );
        }
        return surveyorId;
    }
    
    /**
     * Set the backend API URL (for testing or configuration).
     * Note: This creates a new instance with the updated URL.
     */
    public static void setBackendUrl(String url) {
        // This would require refactoring to support dynamic URLs
        // For now, update the constant above or use BuildConfig
        Log.w(TAG, "setBackendUrl called but URL is currently static. Update BACKEND_API_URL constant.");
    }
    
    // ========================================
    // Response Model Classes
    // ========================================
    
    public static class CheckInResponse {
        public final String status;
        public final int surveyId;
        public final String message;
        public final String clientSurveyId;
        
        public CheckInResponse(String status, int surveyId, String message, String clientSurveyId) {
            this.status = status;
            this.surveyId = surveyId;
            this.message = message;
            this.clientSurveyId = clientSurveyId;
        }
    }
    
    public static class UploadDataResponse {
        public final String status;
        public final int surveyId;
        public final String clientSurveyId;
        public final int intervalsCount;
        public final String message;
        
        public UploadDataResponse(String status, int surveyId, String clientSurveyId, 
                                   int intervalsCount, String message) {
            this.status = status;
            this.surveyId = surveyId;
            this.clientSurveyId = clientSurveyId;
            this.intervalsCount = intervalsCount;
            this.message = message;
        }
    }
    
    public static class NotifyUploadResponse {
        public final String status;
        public final int surveyId;
        public final int imageCount;
        public final String message;
        
        public NotifyUploadResponse(String status, int surveyId, int imageCount, String message) {
            this.status = status;
            this.surveyId = surveyId;
            this.imageCount = imageCount;
            this.message = message;
        }
    }
    
    public static class FinishResponse {
        public final String status;
        public final int surveyId;
        public final String message;
        public final Double pciScore;
        
        public FinishResponse(String status, int surveyId, String message, Double pciScore) {
            this.status = status;
            this.surveyId = surveyId;
            this.message = message;
            this.pciScore = pciScore;
        }
    }
    
    public static class SurveyStatusResponse {
        public final int surveyId;
        public final String status;
        public final int imageCount;
        public final Double pciScore;
        public final String message;
        
        public SurveyStatusResponse(int surveyId, String status, int imageCount, 
                                     Double pciScore, String message) {
            this.surveyId = surveyId;
            this.status = status;
            this.imageCount = imageCount;
            this.pciScore = pciScore;
            this.message = message;
        }
    }
}

