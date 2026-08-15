package com.example.vianovaandroid.data;

import androidx.annotation.Nullable;
import java.util.Date;
import java.util.List;
import java.util.ArrayList;
import org.json.JSONException;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;

public class SurveyData {
    public static final String UPLOAD_STATUS_PENDING = "pending";
    public static final String UPLOAD_STATUS_PARTIAL = "partial";
    public static final String UPLOAD_STATUS_UPLOADED = "uploaded";

    private String surveyId;
    private String surveyName;
    private Date startTime;
    private Date endTime;
    private double averageSpeed;
    private double averageVerticalAcceleration;
    private double averageHorizontalAcceleration;
    private double startLatitude;
    private double startLongitude;
    private double endLatitude;
    private double endLongitude;
    private double totalDistance;
    private List<Float> speeds = new ArrayList<>();
    private List<GpsPoint> gpsPath = new ArrayList<>();
    private String videoPath;
    private String kmlFilePath;
    private List<Float> verticalAccelerations = new ArrayList<>();
    private List<Float> horizontalAccelerations = new ArrayList<>();
    @Nullable private String recoveryStatus;
    private String uploadStatus = UPLOAD_STATUS_PENDING;
    @Nullable private String uploadedAt;
    @Nullable private Integer supabaseSurveyId;
    private int errorCount = 0;

    // Default constructor
    public SurveyData() {}

    // Getters
    public String getSurveyId() { return surveyId; }
    public String getSurveyName() { return surveyName; }
    public Date getStartTime() { return startTime; }
    public Date getEndTime() { return endTime; }
    public double getAverageSpeed() { return averageSpeed; }
    public double getAverageVerticalAcceleration() { return averageVerticalAcceleration; }
    public double getAverageHorizontalAcceleration() { return averageHorizontalAcceleration; }
    public double getStartLatitude() { return startLatitude; }
    public double getStartLongitude() { return startLongitude; }
    public double getEndLatitude() { return endLatitude; }
    public double getEndLongitude() { return endLongitude; }
    public double getTotalDistance() { return totalDistance; }
    public List<Float> getSpeeds() { return speeds; }
    public List<GpsPoint> getGpsPath() { return gpsPath; }
    public String getVideoPath() { return videoPath; }
    public String getKmlFilePath() { return kmlFilePath; }
    public List<Float> getVerticalAccelerations() { return verticalAccelerations; }
    public List<Float> getHorizontalAccelerations() { return horizontalAccelerations; }
    @Nullable public String getRecoveryStatus() { return recoveryStatus; }
    public String getUploadStatus() { return uploadStatus; }
    @Nullable public String getUploadedAt() { return uploadedAt; }
    @Nullable public Integer getSupabaseSurveyId() { return supabaseSurveyId; }
    public int getErrorCount() { return errorCount; }

    public boolean isUploaded() {
        return UPLOAD_STATUS_UPLOADED.equals(uploadStatus);
    }

    public boolean isPartiallyUploaded() {
        return UPLOAD_STATUS_PARTIAL.equals(uploadStatus);
    }

    // Setters
    public void setSurveyId(String surveyId) { this.surveyId = surveyId; }
    public void setSurveyName(String surveyName) { this.surveyName = surveyName; }
    public void setStartTime(Date startTime) {
        this.startTime = startTime != null ? startTime : new Date();
    }
    public void setEndTime(Date endTime) { this.endTime = endTime; }
    public void setAverageSpeed(double averageSpeed) { this.averageSpeed = averageSpeed; }
    public void setAverageVerticalAcceleration(double avg) { this.averageVerticalAcceleration = avg; }
    public void setAverageHorizontalAcceleration(double avg) { this.averageHorizontalAcceleration = avg; }
    public void setStartLatitude(double startLatitude) { this.startLatitude = startLatitude; }
    public void setStartLongitude(double startLongitude) { this.startLongitude = startLongitude; }
    public void setEndLatitude(double endLatitude) { this.endLatitude = endLatitude; }
    public void setEndLongitude(double endLongitude) { this.endLongitude = endLongitude; }
    public void setTotalDistance(double totalDistance) { this.totalDistance = totalDistance; }
    public void setSpeeds(List<Float> speeds) { this.speeds = speeds; }
    public void setGpsPath(List<GpsPoint> gpsPath) { this.gpsPath = gpsPath; }
    public void setVideoPath(String videoPath) { this.videoPath = videoPath; }
    public void setKmlFilePath(String kmlFilePath) { this.kmlFilePath = kmlFilePath; }
    public void setVerticalAccelerations(List<Float> values) { this.verticalAccelerations = values; }
    public void setHorizontalAccelerations(List<Float> values) { this.horizontalAccelerations = values; }
    public void setRecoveryStatus(@Nullable String recoveryStatus) { this.recoveryStatus = recoveryStatus; }
    public void setUploadStatus(String uploadStatus) {
        this.uploadStatus = uploadStatus != null ? uploadStatus : UPLOAD_STATUS_PENDING;
    }
    public void setUploadedAt(@Nullable String uploadedAt) { this.uploadedAt = uploadedAt; }
    public void setSupabaseSurveyId(@Nullable Integer supabaseSurveyId) {
        this.supabaseSurveyId = supabaseSurveyId;
    }
    public void setErrorCount(int errorCount) { this.errorCount = errorCount; }

    // Methods for Supabase upload compatibility
    public String getUserId() { return surveyId; }
    public String getSurveyType() { return "road_survey"; }  // or whatever type you're using
    public String getSurveyData() { 
        // Convert survey data to JSON string
        try {
            JSONObject data = new JSONObject();
            data.put("surveyName", surveyName);
            data.put("startTime", startTime != null ? startTime.getTime() : null);
            data.put("endTime", endTime != null ? endTime.getTime() : null);
            data.put("averageSpeed", averageSpeed);
            data.put("averageVerticalAcceleration", averageVerticalAcceleration);
            data.put("averageHorizontalAcceleration", averageHorizontalAcceleration);
            data.put("startLatitude", startLatitude);
            data.put("startLongitude", startLongitude);
            data.put("endLatitude", endLatitude);
            data.put("endLongitude", endLongitude);
            data.put("totalDistance", totalDistance);
            return data.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }
    public String getTimestamp() { 
        return startTime != null ? String.valueOf(startTime.getTime()) : null; 
    }
    public String getLocation() { 
        return String.format("%f,%f", startLatitude, startLongitude); 
    }

    // Add constructor for Supabase upload
    public SurveyData(String userId, String surveyType, String surveyData, String timestamp, String location) {
        this.surveyId = userId;
        // Parse surveyData JSON string and set other fields
        try {
            JSONObject data = new JSONObject(surveyData);
            this.surveyName = data.optString("surveyName");
            long startTimeMs = data.optLong("startTime");
            this.startTime = startTimeMs > 0 ? new Date(startTimeMs) : null;
            long endTimeMs = data.optLong("endTime");
            this.endTime = endTimeMs > 0 ? new Date(endTimeMs) : null;
            this.averageSpeed = data.optDouble("averageSpeed");
            this.averageVerticalAcceleration = data.optDouble("averageVerticalAcceleration");
            this.averageHorizontalAcceleration = data.optDouble("averageHorizontalAcceleration");
            this.startLatitude = data.optDouble("startLatitude");
            this.startLongitude = data.optDouble("startLongitude");
            this.endLatitude = data.optDouble("endLatitude");
            this.endLongitude = data.optDouble("endLongitude");
            this.totalDistance = data.optDouble("totalDistance");
        } catch (JSONException e) {
            // Handle parsing error
        }
    }

    public String getStartTimeString() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        
        if (startTime != null && startTime.getTime() > 0) {  // Check if date is valid
            try {
                return format.format(startTime);
            } catch (Exception e) {
                // If there's any error, return current time
                return format.format(new Date());
            }
        }
        // If startTime is null or invalid, use current time
        return format.format(new Date());
    }
} 