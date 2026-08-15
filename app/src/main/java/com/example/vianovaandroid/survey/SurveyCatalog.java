package com.example.vianovaandroid.survey;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.vianovaandroid.data.Survey;
import com.example.vianovaandroid.data.SurveyData;
import com.example.vianovaandroid.upload.SurveyUploadStages;
import com.example.vianovaandroid.data.SurveyDatabase;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Shared filesystem-backed survey catalog used by the dashboard and survey history.
 */
public final class SurveyCatalog {

    private static final String TAG = "SurveyCatalog";

    public static final class Stats {
        public final int total;
        public final int uploaded;

        public Stats(int total, int uploaded) {
            this.total = total;
            this.uploaded = uploaded;
        }
    }

    private SurveyCatalog() {}

    @NonNull
    public static List<SurveyData> loadAll(@NonNull Context context) {
        SurveyRecoveryManager.recoverIfNeeded(context);

        File surveysDir = surveysRoot(context);
        List<SurveyData> surveys = new ArrayList<>();

        if (!surveysDir.exists() || !surveysDir.isDirectory()) {
            return surveys;
        }

        File[] surveyDirs = surveysDir.listFiles();
        if (surveyDirs == null) {
            return surveys;
        }

        for (File surveyDir : surveyDirs) {
            if (!surveyDir.isDirectory()) {
                continue;
            }

            File summaryFile = new File(surveyDir, "summary.json");
            File metadataFile = new File(surveyDir, "metadata.json");

            SurveyData survey = null;
            if (summaryFile.exists()) {
                survey = parseSummary(summaryFile);
            }
            if (survey == null && metadataFile.exists()) {
                survey = parseMetadataLegacy(metadataFile);
            }
            if (survey != null) {
                surveys.add(survey);
            }
        }

        Collections.sort(surveys, (s1, s2) -> s2.getStartTime().compareTo(s1.getStartTime()));
        Log.d(TAG, "Loaded " + surveys.size() + " surveys");
        return surveys;
    }

    @NonNull
    public static Stats getStats(@NonNull Context context) {
        List<SurveyData> surveys = loadAll(context);
        int uploaded = 0;
        for (SurveyData survey : surveys) {
            if (survey.isUploaded()) {
                uploaded++;
            }
        }
        return new Stats(surveys.size(), uploaded);
    }

    @NonNull
    public static SurveyUploadStages loadUploadStages(@NonNull Context context,
                                                      @NonNull String surveyId) {
        SurveyUploadStages stages = new SurveyUploadStages();
        File summaryFile = new File(surveyDir(context, surveyId), "summary.json");
        if (summaryFile.exists()) {
            try {
                SurveyUploadStages.applyFromJson(readJsonFile(summaryFile), stages);
            } catch (Exception e) {
                Log.w(TAG, "Could not load upload stages from summary.json", e);
            }
        }
        return stages;
    }

    public static void persistUploadStages(@NonNull Context context,
                                           @NonNull String surveyId,
                                           @NonNull SurveyUploadStages stages) {
        File surveyDir = surveyDir(context, surveyId);
        JSONObject patch = stages.toJson();
        if (stages.isFullyComplete()) {
            try {
                patch.put("uploadStatus", SurveyData.UPLOAD_STATUS_UPLOADED);
            } catch (Exception ignored) {
                // best effort
            }
        } else if (stages.surveyUploaded) {
            try {
                patch.put("uploadStatus", SurveyData.UPLOAD_STATUS_PARTIAL);
            } catch (Exception ignored) {
                // best effort
            }
        }
        mergeUploadPatch(new File(surveyDir, "summary.json"), patch);
        mergeUploadPatch(new File(surveyDir, "metadata.json"), patch);
    }

    private static void mergeUploadPatch(@NonNull File jsonFile, @NonNull JSONObject patch) {
        if (!jsonFile.exists()) {
            return;
        }
        try {
            JSONObject json = readJsonFile(jsonFile);
            for (java.util.Iterator<String> keys = patch.keys(); keys.hasNext(); ) {
                String key = keys.next();
                json.put(key, patch.get(key));
            }
            writeJsonFileAtomic(jsonFile, json, 2);
        } catch (Exception e) {
            Log.w(TAG, "Failed to persist upload stages to " + jsonFile.getName(), e);
        }
    }

    public static void markUploaded(@NonNull Context context,
                                    @NonNull String surveyId,
                                    int supabaseSurveyId) throws Exception {
        File surveyDir = surveyDir(context, surveyId);
        String uploadedAt = isoFormat().format(new Date());

        File summaryFile = new File(surveyDir, "summary.json");
        if (summaryFile.exists()) {
            patchUploadFields(summaryFile, uploadedAt, supabaseSurveyId);
        }

        File metadataFile = new File(surveyDir, "metadata.json");
        if (metadataFile.exists()) {
            patchUploadFields(metadataFile, uploadedAt, supabaseSurveyId);
        }

        syncRoomUploaded(context, surveyId);
    }

    public static void deleteSurvey(@NonNull Context context, @NonNull String surveyId) {
        File surveyDir = surveyDir(context, surveyId);
        if (surveyDir.exists()) {
            deleteRecursive(surveyDir);
        }
        try {
            SurveyDatabase.getInstance(context).surveyDao().deleteById(surveyId);
        } catch (Exception e) {
            Log.w(TAG, "Failed to delete Room row for survey: " + surveyId, e);
        }
    }

    public static void deleteAll(@NonNull Context context) {
        File surveysDir = surveysRoot(context);
        if (surveysDir.exists()) {
            deleteRecursive(surveysDir);
            surveysDir.mkdirs();
        }
        try {
            SurveyDatabase.getInstance(context).surveyDao().deleteAllSurveys();
        } catch (Exception e) {
            Log.w(TAG, "Failed to clear Room surveys", e);
        }
    }

    @Nullable
    public static SurveyData parseSummary(@NonNull File summaryFile) {
        try {
            JSONObject summary = readJsonFile(summaryFile);
            SurveyData survey = new SurveyData();

            survey.setSurveyId(summary.getString("surveyId"));
            survey.setSurveyName(summary.getString("surveyName"));
            survey.setStartTime(parseStartTime(summary.getString("startTime")));

            if (summary.has("distanceKm")) {
                survey.setTotalDistance(summary.getDouble("distanceKm"));
            }
            if (summary.has("averageSpeedKmh")) {
                survey.setAverageSpeed(summary.getDouble("averageSpeedKmh"));
            }
            if (summary.has("averageIRI")) {
                survey.setAverageVerticalAcceleration(summary.getDouble("averageIRI"));
            }
            if (summary.has("recoveryStatus")) {
                survey.setRecoveryStatus(summary.getString("recoveryStatus"));
            }
            if (summary.has("errorCount")) {
                survey.setErrorCount(summary.getInt("errorCount"));
            }
            applyUploadFields(summary, survey);

            survey.setGpsPath(new ArrayList<>());
            survey.setSpeeds(new ArrayList<>());
            survey.setVerticalAccelerations(new ArrayList<>());
            survey.setHorizontalAccelerations(new ArrayList<>());

            return survey;
        } catch (Exception e) {
            Log.e(TAG, "Error loading summary.json: " + summaryFile.getPath(), e);
            return null;
        }
    }

    @Nullable
    public static SurveyData parseMetadataLegacy(@NonNull File metadataFile) {
        try {
            JSONObject metadata = readJsonFile(metadataFile);
            SurveyData survey = new SurveyData();

            survey.setSurveyId(metadata.getString("surveyId"));
            survey.setSurveyName(metadata.getString("surveyName"));
            survey.setStartTime(parseStartTime(metadata.getString("startTime")));

            if (metadata.has("distanceKm")) {
                survey.setTotalDistance(metadata.getDouble("distanceKm"));
            }
            if (metadata.has("averageSpeed")) {
                survey.setAverageSpeed(metadata.getDouble("averageSpeed"));
            } else if (metadata.has("averageSpeedKmh")) {
                survey.setAverageSpeed(metadata.getDouble("averageSpeedKmh"));
            }
            if (metadata.has("averageVerticalAcceleration")) {
                survey.setAverageVerticalAcceleration(metadata.getDouble("averageVerticalAcceleration"));
            } else if (metadata.has("averageVerticalAccelerationMss")) {
                survey.setAverageVerticalAcceleration(metadata.getDouble("averageVerticalAccelerationMss"));
            }
            if (metadata.has("recoveryStatus")) {
                survey.setRecoveryStatus(metadata.getString("recoveryStatus"));
            }
            applyUploadFields(metadata, survey);

            survey.setGpsPath(new ArrayList<>());
            survey.setSpeeds(new ArrayList<>());
            survey.setVerticalAccelerations(new ArrayList<>());
            survey.setHorizontalAccelerations(new ArrayList<>());

            return survey;
        } catch (Exception e) {
            Log.e(TAG, "Error loading metadata.json: " + metadataFile.getPath(), e);
            return null;
        }
    }

    @NonNull
    public static Date parseStartTime(@NonNull String startTimeStr) {
        try {
            SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date parsed = isoFormat.parse(startTimeStr);
            if (parsed != null) {
                return parsed;
            }
        } catch (Exception ignored) {
            // fall through
        }

        try {
            long startTimeMs = Long.parseLong(startTimeStr);
            return new Date(startTimeMs);
        } catch (NumberFormatException ignored) {
            // fall through
        }

        try {
            SimpleDateFormat timeFormat = new SimpleDateFormat("MMM dd, yyyy h:mm:ss a", Locale.US);
            Date parsed = timeFormat.parse(startTimeStr);
            if (parsed != null) {
                return parsed;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error parsing startTime: " + startTimeStr);
        }

        return new Date();
    }

    private static void applyUploadFields(@NonNull JSONObject json, @NonNull SurveyData survey) {
        SurveyUploadStages stages = new SurveyUploadStages();
        SurveyUploadStages.applyFromJson(json, stages);
        String status = json.optString("uploadStatus", SurveyData.UPLOAD_STATUS_PENDING);
        if (stages.isFullyComplete()) {
            status = SurveyData.UPLOAD_STATUS_UPLOADED;
        } else if (stages.surveyUploaded) {
            status = SurveyData.UPLOAD_STATUS_PARTIAL;
        }
        survey.setUploadStatus(status);
        if (json.has("uploadedAt") && !json.isNull("uploadedAt")) {
            survey.setUploadedAt(json.optString("uploadedAt", null));
        }
        if (stages.supabaseSurveyId != null) {
            survey.setSupabaseSurveyId(stages.supabaseSurveyId);
        } else if (json.has("supabaseSurveyId") && !json.isNull("supabaseSurveyId")) {
            survey.setSupabaseSurveyId(json.optInt("supabaseSurveyId"));
        }
    }

    private static void patchUploadFields(@NonNull File jsonFile,
                                          @NonNull String uploadedAt,
                                          int supabaseSurveyId) throws Exception {
        JSONObject json = readJsonFile(jsonFile);
        json.put("uploadStatus", SurveyData.UPLOAD_STATUS_UPLOADED);
        json.put("uploadedAt", uploadedAt);
        json.put("supabaseSurveyId", supabaseSurveyId);
        json.put("surveyUploaded", true);
        json.put("imagesUploaded", true);
        json.put("videoUploaded", true);
        json.put("sensorUploaded", true);
        writeJsonFileAtomic(jsonFile, json, 2);
    }

    private static void syncRoomUploaded(@NonNull Context context, @NonNull String surveyId) {
        try {
            Survey survey = SurveyDatabase.getInstance(context).surveyDao().findById(surveyId);
            if (survey != null) {
                survey.isCompleted = true;
                SurveyDatabase.getInstance(context).surveyDao().update(survey);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to sync Room upload status for survey: " + surveyId, e);
        }
    }

    @NonNull
    private static JSONObject readJsonFile(@NonNull File file) throws Exception {
        StringBuilder content = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                content.append(line);
            }
        }
        return new JSONObject(content.toString());
    }

    private static void writeJsonFileAtomic(@NonNull File file,
                                            @NonNull JSONObject json,
                                            int indent) throws Exception {
        File tempFile = new File(file.getParentFile(), file.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tempFile);
             OutputStreamWriter writer = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
            writer.write(json.toString(indent));
            writer.flush();
        }
        if (!tempFile.renameTo(file)) {
            throw new Exception("Failed to replace " + file.getName());
        }
    }

    @NonNull
    private static File surveysRoot(@NonNull Context context) {
        return new File(context.getExternalFilesDir(null), "surveys");
    }

    @NonNull
    private static File surveyDir(@NonNull Context context, @NonNull String surveyId) {
        return new File(surveysRoot(context), surveyId);
    }

    @NonNull
    private static SimpleDateFormat isoFormat() {
        SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
        return isoFormat;
    }

    private static void deleteRecursive(@NonNull File fileOrDirectory) {
        if (fileOrDirectory.isDirectory()) {
            File[] files = fileOrDirectory.listFiles();
            if (files != null) {
                for (File child : files) {
                    deleteRecursive(child);
                }
            }
        }
        fileOrDirectory.delete();
    }
}
