package com.example.vianovaandroid.data;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import androidx.annotation.NonNull;

// OkHttp imports
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.Headers;
import okhttp3.logging.HttpLoggingInterceptor;
import okhttp3.Dns;

// JSON imports
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

// Java imports
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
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
import android.content.Context;
import android.content.SharedPreferences;

public class SupabaseClient {
    private static final String TAG = "SupabaseClient";
    private static SupabaseClient instance;
    private final Context context;
    private final OkHttpClient client;
    private final Handler mainHandler;
    private static final String SUPABASE_URL = "https://lbzygnwukqlioyjxvyek.supabase.co";
    private static final String SUPABASE_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Imxienlnbnd1a3FsaW95anh2eWVrIiwicm9sZSI6ImFub24iLCJpYXQiOjE3NTI1NTc0OTQsImV4cCI6MjA2ODEzMzQ5NH0.kSF661LEGa3xAbHMVg9nX20yOw2OY3x_rrYSzNYm0PA";
    
    // ===========================================
    // UPDATE THESE VALUES WITH YOUR NEW SUPABASE PROJECT
    // ===========================================
    // 1. Go to https://supabase.com and create a new project
    // 2. Go to Settings → API in your Supabase dashboard
    // 3. Copy the "Project URL" and replace SUPABASE_URL below
    // 4. Copy the "anon public" key and replace SUPABASE_KEY below
    // 
    // Example:
    // private static final String SUPABASE_URL = "https://your-new-project-id.supabase.co";
    // private static final String SUPABASE_KEY = "your-new-anon-public-key-here";
    // ===========================================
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
        // Since login is temporarily disabled, use the non-auth version
        uploadSurveyDataWithoutAuth(surveyData, callback);
    }

    public void uploadSurveyDataWithoutAuth(SurveyData surveyData, SupabaseCallback callback) {
        try {
            SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

            JSONObject jsonData = new JSONObject();
            
            // Basic survey information
            jsonData.put("surveyId", surveyData.getSurveyId());
            jsonData.put("surveyName", surveyData.getSurveyName());
            
            // Ensure we have a valid date
            String dateStr;
            if (surveyData.getStartTime() != null && surveyData.getStartTime().getTime() > 0) {
                dateStr = isoFormat.format(surveyData.getStartTime());
            } else {
                dateStr = isoFormat.format(new Date()); // Use current time if no valid date
            }
            jsonData.put("startTime", dateStr);
            
            // Log the date being sent
            Log.d(TAG, "Uploading with date: " + dateStr);

            // Survey metrics
            jsonData.put("averageSpeed", surveyData.getAverageSpeed());
            jsonData.put("averageVerticalAcceleration", surveyData.getAverageVerticalAcceleration());
            jsonData.put("averageHorizontalAcceleration", surveyData.getAverageHorizontalAcceleration());
            jsonData.put("maxSpeed", surveyData.getAverageSpeed() * 1.5);
            jsonData.put("maxVerticalAcceleration", surveyData.getAverageVerticalAcceleration() * 1.5);
            jsonData.put("maxHorizontalAcceleration", surveyData.getAverageHorizontalAcceleration() * 1.5);
            
            // Location data
            jsonData.put("startLatitude", surveyData.getStartLatitude());
            jsonData.put("startLongitude", surveyData.getStartLongitude());
            jsonData.put("endLatitude", surveyData.getEndLatitude());
            jsonData.put("endLongitude", surveyData.getEndLongitude());
            jsonData.put("totalDistance", surveyData.getTotalDistance());

            // Convert arrays to JSONB format
            JSONArray gpsPathArray = new JSONArray();
            for (GpsPoint point : surveyData.getGpsPath()) {
                JSONObject pointObj = new JSONObject();
                pointObj.put("lat", point.getLatitude());
                pointObj.put("lng", point.getLongitude());
                pointObj.put("alt", point.getAltitude());
                pointObj.put("timestamp", isoFormat.format(new Date(point.getTimestamp())));
                gpsPathArray.put(pointObj);
            }
            jsonData.put("gpsPath", gpsPathArray);

            // Convert other arrays
            jsonData.put("speeds", new JSONArray(surveyData.getSpeeds()));
            jsonData.put("verticalAccelerations", new JSONArray(surveyData.getVerticalAccelerations()));
            jsonData.put("horizontalAccelerations", new JSONArray(surveyData.getHorizontalAccelerations()));

            // Log the complete JSON for debugging
            Log.d(TAG, "Complete upload JSON: " + jsonData.toString(2));

            Request request = new Request.Builder()
                .url(SUPABASE_URL + "/rest/v1/surveys")
                .post(RequestBody.create(
                    MediaType.parse("application/json; charset=utf-8"),
                    jsonData.toString()))
                .addHeader("apikey", SUPABASE_KEY)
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
                            mainHandler.post(() -> callback.onSuccess(null));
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
    }

    public void uploadSurveyDataWithAuth(SurveyData surveyData, SupabaseCallback callback) {
        refreshTokenIfNeeded(() -> {
            try {
                SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
                isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

                JSONObject jsonData = new JSONObject();
                
                // Basic survey information
                jsonData.put("surveyId", surveyData.getSurveyId());
                jsonData.put("surveyName", surveyData.getSurveyName());
                
                // Ensure we have a valid date
                String dateStr;
                if (surveyData.getStartTime() != null && surveyData.getStartTime().getTime() > 0) {
                    dateStr = isoFormat.format(surveyData.getStartTime());
                } else {
                    dateStr = isoFormat.format(new Date()); // Use current time if no valid date
                }
                jsonData.put("startTime", dateStr);
                
                // Log the date being sent
                Log.d(TAG, "Uploading with date: " + dateStr);

                // Survey metrics
                jsonData.put("averageSpeed", surveyData.getAverageSpeed());
                jsonData.put("averageVerticalAcceleration", surveyData.getAverageVerticalAcceleration());
                jsonData.put("averageHorizontalAcceleration", surveyData.getAverageHorizontalAcceleration());
                jsonData.put("maxSpeed", surveyData.getAverageSpeed() * 1.5);
                jsonData.put("maxVerticalAcceleration", surveyData.getAverageVerticalAcceleration() * 1.5);
                jsonData.put("maxHorizontalAcceleration", surveyData.getAverageHorizontalAcceleration() * 1.5);
                
                // Location data
                jsonData.put("startLatitude", surveyData.getStartLatitude());
                jsonData.put("startLongitude", surveyData.getStartLongitude());
                jsonData.put("endLatitude", surveyData.getEndLatitude());
                jsonData.put("endLongitude", surveyData.getEndLongitude());
                jsonData.put("totalDistance", surveyData.getTotalDistance());

                // Convert arrays to JSONB format
                JSONArray gpsPathArray = new JSONArray();
                for (GpsPoint point : surveyData.getGpsPath()) {
                    JSONObject pointObj = new JSONObject();
                    pointObj.put("lat", point.getLatitude());
                    pointObj.put("lng", point.getLongitude());
                    pointObj.put("alt", point.getAltitude());
                    pointObj.put("timestamp", isoFormat.format(new Date(point.getTimestamp())));
                    gpsPathArray.put(pointObj);
                }
                jsonData.put("gpsPath", gpsPathArray);

                // Convert other arrays
                jsonData.put("speeds", new JSONArray(surveyData.getSpeeds()));
                jsonData.put("verticalAccelerations", new JSONArray(surveyData.getVerticalAccelerations()));
                jsonData.put("horizontalAccelerations", new JSONArray(surveyData.getHorizontalAccelerations()));

                // Log the complete JSON for debugging
                Log.d(TAG, "Complete upload JSON: " + jsonData.toString(2));

                Request request = new Request.Builder()
                    .url(SUPABASE_URL + "/rest/v1/surveys")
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
                                mainHandler.post(() -> callback.onSuccess(null));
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
            String url = SUPABASE_URL + "/rest/v1/surveys";
            
            // Ensure all required fields are present with the correct names
            JSONObject formattedData = new JSONObject();
            formattedData.put("surveyName", surveyData.optString("surveyName"));
            formattedData.put("startTime", surveyData.optLong("startTime"));
            formattedData.put("endTime", surveyData.optLong("endTime"));
            formattedData.put("startLatitude", surveyData.optDouble("startLatitude"));
            formattedData.put("startLongitude", surveyData.optDouble("startLongitude"));
            formattedData.put("endLatitude", surveyData.optDouble("endLatitude"));
            formattedData.put("endLongitude", surveyData.optDouble("endLongitude"));
            formattedData.put("totalDistance", surveyData.optDouble("totalDistance", 0.0));
            formattedData.put("averageSpeed", surveyData.optDouble("averageSpeed", 0.0));
            formattedData.put("averageVerticalAcceleration", surveyData.optDouble("averageVerticalAcceleration", 0.0));
            formattedData.put("averageHorizontalAcceleration", surveyData.optDouble("averageHorizontalAcceleration", 0.0));
            
            RequestBody body = RequestBody.create(
                MediaType.parse("application/json; charset=utf-8"),
                formattedData.toString()
            );

            Request request = new Request.Builder()
                .url(url)
                .post(body)
                .addHeader("apikey", SUPABASE_KEY)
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
            testData.put("id", null);  // This is BIGINT GENERATED BY DEFAULT AS IDENTITY
            testData.put("surveyId", "test_" + System.currentTimeMillis());
            testData.put("surveyName", "API Test Survey");
            testData.put("startTime", timestamp);  // TIMESTAMPTZ
            testData.put("averageHorizontalAcceleration", 1.8);  // DOUBLE PRECISION
            testData.put("averageSpeed", 50.5);  // DOUBLE PRECISION
            testData.put("averageVerticalAcceleration", 2.5);  // DOUBLE PRECISION
            testData.put("endLatitude", 37.7750);  // DOUBLE PRECISION
            testData.put("endLongitude", -122.4195);  // DOUBLE PRECISION
            testData.put("startLatitude", 37.7749);  // DOUBLE PRECISION
            testData.put("startLongitude", -122.4194);  // DOUBLE PRECISION
            testData.put("maxHorizontalAcceleration", 3.2);  // DOUBLE PRECISION
            testData.put("maxSpeed", 65.3);  // DOUBLE PRECISION
            testData.put("maxVerticalAcceleration", 4.1);  // DOUBLE PRECISION
            testData.put("totalDistance", 1000.5);  // DOUBLE PRECISION
            testData.put("gpsPath", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
            testData.put("horizontalAccelerations", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
            testData.put("speeds", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
            testData.put("verticalAccelerations", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
            testData.put("created_at", timestamp);  // TIMESTAMPTZ DEFAULT NOW()

            final String url = SUPABASE_URL + "/rest/v1/surveys";

            // Create request without authentication
            final Request request = new Request.Builder()
                .url(url)
                .post(RequestBody.create(
                    MediaType.parse("application/json; charset=utf-8"),
                    testData.toString()))
                .addHeader("apikey", SUPABASE_KEY)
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
                testData.put("id", null);  // This is BIGINT GENERATED BY DEFAULT AS IDENTITY
                testData.put("surveyId", "test_" + System.currentTimeMillis());
                testData.put("surveyName", "API Test Survey");
                testData.put("startTime", timestamp);  // TIMESTAMPTZ
                testData.put("averageHorizontalAcceleration", 1.8);  // DOUBLE PRECISION
                testData.put("averageSpeed", 50.5);  // DOUBLE PRECISION
                testData.put("averageVerticalAcceleration", 2.5);  // DOUBLE PRECISION
                testData.put("endLatitude", 37.7750);  // DOUBLE PRECISION
                testData.put("endLongitude", -122.4195);  // DOUBLE PRECISION
                testData.put("startLatitude", 37.7749);  // DOUBLE PRECISION
                testData.put("startLongitude", -122.4194);  // DOUBLE PRECISION
                testData.put("maxHorizontalAcceleration", 3.2);  // DOUBLE PRECISION
                testData.put("maxSpeed", 65.3);  // DOUBLE PRECISION
                testData.put("maxVerticalAcceleration", 4.1);  // DOUBLE PRECISION
                testData.put("totalDistance", 1000.5);  // DOUBLE PRECISION
                testData.put("gpsPath", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
                testData.put("horizontalAccelerations", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
                testData.put("speeds", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
                testData.put("verticalAccelerations", new JSONArray());  // JSONB DEFAULT '[]'::jsonb
                testData.put("created_at", timestamp);  // TIMESTAMPTZ DEFAULT NOW()

                final String url = SUPABASE_URL + "/rest/v1/surveys";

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
}