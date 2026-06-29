package com.example.vianovaandroid.survey;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.nio.charset.StandardCharsets;

/**
 * Merges streamed JSONL survey files into a metadata {@link JSONObject} for upload/export.
 */
public final class SurveyJsonlMerger {

    private static final String TAG = "SurveyJsonlMerger";

    private SurveyJsonlMerger() {}

    /**
     * If {@code metadata.json} references {@code intervals.jsonl} or {@code iri.jsonl}
     * without embedded arrays, load them from disk into the returned copy.
     */
    @NonNull
    public static JSONObject expandMetadataForUpload(@NonNull File surveyDir,
                                                     @NonNull JSONObject metadata) {
        try {
            JSONObject expanded = new JSONObject(metadata.toString());
            mergeIntervalsIfNeeded(surveyDir, expanded);
            mergeIriReadingsIfNeeded(surveyDir, expanded);
            return expanded;
        } catch (Exception e) {
            Log.e(TAG, "Failed to expand metadata", e);
            return metadata;
        }
    }

    @NonNull
    public static JSONObject readMetadataFile(@NonNull File metadataFile) throws Exception {
        java.io.FileInputStream fis = new java.io.FileInputStream(metadataFile);
        byte[] buffer = new byte[(int) metadataFile.length()];
        int read = fis.read(buffer);
        fis.close();
        if (read <= 0) {
            return new JSONObject();
        }
        return new JSONObject(new String(buffer, StandardCharsets.UTF_8));
    }

    private static void mergeIntervalsIfNeeded(@NonNull File surveyDir,
                                               @NonNull JSONObject metadata) throws Exception {
        if (metadata.has("intervals") && metadata.optJSONArray("intervals") != null
                && metadata.optJSONArray("intervals").length() > 0) {
            return;
        }
        String intervalsFileName = metadata.optString("intervalsFile", "intervals.jsonl");
        File intervalsFile = new File(surveyDir, intervalsFileName);
        if (!intervalsFile.exists()) {
            return;
        }
        JSONArray intervals = readJsonlArray(intervalsFile);
        metadata.put("intervals", intervals);
        metadata.put("intervalCount", intervals.length());
    }

    private static void mergeIriReadingsIfNeeded(@NonNull File surveyDir,
                                                 @NonNull JSONObject metadata) throws Exception {
        if (metadata.has("iriReadings") && metadata.optJSONArray("iriReadings") != null
                && metadata.optJSONArray("iriReadings").length() > 0) {
            return;
        }
        String iriFileName = metadata.optString("iriReadingsFile", "iri.jsonl");
        File iriFile = new File(surveyDir, iriFileName);
        if (!iriFile.exists()) {
            return;
        }
        JSONArray readings = readJsonlArray(iriFile);
        metadata.put("iriReadings", readings);
    }

    @NonNull
    public static JSONArray readJsonlArray(@NonNull File jsonlFile) throws Exception {
        JSONArray array = new JSONArray();
        try (BufferedReader reader = new BufferedReader(new FileReader(jsonlFile))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                array.put(new JSONObject(line));
            }
        }
        return array;
    }

    /** Scan intervals.jsonl for max speed without loading full array into memory elsewhere. */
    public static float scanMaxSpeedKmh(@NonNull File surveyDir) {
        File intervalsFile = new File(surveyDir, "intervals.jsonl");
        if (!intervalsFile.exists()) return 0f;
        float max = 0f;
        try (BufferedReader reader = new BufferedReader(new FileReader(intervalsFile))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                JSONObject obj = new JSONObject(line);
                float segMax = (float) obj.optDouble("maxSpeedKmh", 0);
                if (segMax > max) max = segMax;
            }
        } catch (Exception e) {
            Log.w(TAG, "scanMaxSpeedKmh failed", e);
        }
        return max;
    }

    public static int countJsonlLines(@NonNull File jsonlFile) {
        if (!jsonlFile.exists()) return 0;
        int count = 0;
        try (BufferedReader reader = new BufferedReader(new FileReader(jsonlFile))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) count++;
            }
        } catch (Exception e) {
            Log.w(TAG, "countJsonlLines failed", e);
        }
        return count;
    }
}
