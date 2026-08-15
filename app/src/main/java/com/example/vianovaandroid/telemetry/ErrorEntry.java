package com.example.vianovaandroid.telemetry;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

public class ErrorEntry {

    public final String id;
    public final String timestamp;
    public final ErrorKind kind;
    public final boolean duringSurvey;
    @Nullable public final String surveyId;
    @Nullable public final String surveyName;
    @Nullable public final String component;
    @Nullable public final String thread;
    @Nullable public final String exception;
    @Nullable public final String message;
    @Nullable public final String stackTrace;
    @Nullable public final String appVersion;
    @Nullable public final String deviceModel;
    @Nullable public final String androidVersion;

    public ErrorEntry(@NonNull String id,
                      @NonNull String timestamp,
                      @NonNull ErrorKind kind,
                      boolean duringSurvey,
                      @Nullable String surveyId,
                      @Nullable String surveyName,
                      @Nullable String component,
                      @Nullable String thread,
                      @Nullable String exception,
                      @Nullable String message,
                      @Nullable String stackTrace,
                      @Nullable String appVersion,
                      @Nullable String deviceModel,
                      @Nullable String androidVersion) {
        this.id = id;
        this.timestamp = timestamp;
        this.kind = kind;
        this.duringSurvey = duringSurvey;
        this.surveyId = surveyId;
        this.surveyName = surveyName;
        this.component = component;
        this.thread = thread;
        this.exception = exception;
        this.message = message;
        this.stackTrace = stackTrace;
        this.appVersion = appVersion;
        this.deviceModel = deviceModel;
        this.androidVersion = androidVersion;
    }

    @NonNull
    public JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("id", id);
        json.put("timestamp", timestamp);
        json.put("kind", kind.name());
        json.put("duringSurvey", duringSurvey);
        if (surveyId != null) json.put("surveyId", surveyId);
        if (surveyName != null) json.put("surveyName", surveyName);
        if (component != null) json.put("component", component);
        if (thread != null) json.put("thread", thread);
        if (exception != null) json.put("exception", exception);
        if (message != null) json.put("message", message);
        if (stackTrace != null) json.put("stackTrace", stackTrace);
        if (appVersion != null) json.put("appVersion", appVersion);
        if (deviceModel != null) json.put("deviceModel", deviceModel);
        if (androidVersion != null) json.put("androidVersion", androidVersion);
        return json;
    }

    @Nullable
    public static ErrorEntry fromJson(@NonNull JSONObject json) {
        try {
            return new ErrorEntry(
                    json.getString("id"),
                    json.getString("timestamp"),
                    ErrorKind.fromString(json.optString("kind", "ERROR")),
                    json.optBoolean("duringSurvey", false),
                    json.optString("surveyId", null),
                    json.optString("surveyName", null),
                    json.optString("component", null),
                    json.optString("thread", null),
                    json.optString("exception", null),
                    json.optString("message", null),
                    json.optString("stackTrace", null),
                    json.optString("appVersion", null),
                    json.optString("deviceModel", null),
                    json.optString("androidVersion", null)
            );
        } catch (JSONException e) {
            return null;
        }
    }

    @NonNull
    public String summaryLine() {
        StringBuilder sb = new StringBuilder();
        if (exception != null && !exception.isEmpty()) {
            sb.append(exception);
        }
        if (message != null && !message.isEmpty()) {
            if (sb.length() > 0) sb.append(": ");
            sb.append(message);
        }
        if (sb.length() == 0) {
            sb.append(kind.name());
        }
        return sb.toString();
    }
}
