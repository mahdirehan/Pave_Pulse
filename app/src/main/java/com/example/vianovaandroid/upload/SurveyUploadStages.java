package com.example.vianovaandroid.upload;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

/**
 * Tracks per-stage cloud upload progress for a survey.
 */
public final class SurveyUploadStages {

    public static final String STAGE_SURVEY = "survey";
    public static final String STAGE_IMAGES = "images";
    public static final String STAGE_DETECTIONS = "detections";
    public static final String STAGE_VIDEO = "video";
    public static final String STAGE_SENSOR = "sensor";

    public boolean surveyUploaded;
    public boolean imagesUploaded;
    public boolean detectionsUploaded;
    public boolean videoUploaded;
    public boolean sensorUploaded;
    @Nullable public Integer supabaseSurveyId;
    @Nullable public String lastError;

    public boolean isFullyComplete() {
        return surveyUploaded && imagesUploaded && detectionsUploaded
                && videoUploaded && sensorUploaded;
    }

    @NonNull
    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("surveyUploaded", surveyUploaded);
            json.put("imagesUploaded", imagesUploaded);
            json.put("detectionsUploaded", detectionsUploaded);
            json.put("videoUploaded", videoUploaded);
            json.put("sensorUploaded", sensorUploaded);
            if (supabaseSurveyId != null) {
                json.put("supabaseSurveyId", supabaseSurveyId);
            }
            if (lastError != null) {
                json.put("uploadLastError", lastError);
            }
        } catch (Exception ignored) {
            // best effort
        }
        return json;
    }

    public static void applyFromJson(@NonNull JSONObject json, @NonNull SurveyUploadStages stages) {
        stages.surveyUploaded = json.optBoolean("surveyUploaded", false);
        stages.imagesUploaded = json.optBoolean("imagesUploaded", false);
        stages.detectionsUploaded = json.optBoolean("detectionsUploaded", false);
        stages.videoUploaded = json.optBoolean("videoUploaded", false);
        stages.sensorUploaded = json.optBoolean("sensorUploaded", false);
        if (json.has("supabaseSurveyId") && !json.isNull("supabaseSurveyId")) {
            stages.supabaseSurveyId = json.optInt("supabaseSurveyId");
        }
        stages.lastError = json.optString("uploadLastError", null);
        if (stages.lastError != null && stages.lastError.isEmpty()) {
            stages.lastError = null;
        }
    }
}
