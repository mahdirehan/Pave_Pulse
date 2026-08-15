package com.example.vianovaandroid.worker;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.vianovaandroid.detection.DetectionMetadata;
import com.example.vianovaandroid.telemetry.AppErrorLogger;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Convert {@code surveys/&lt;id&gt;/detections.json} into a flat CSV file in
 * the app cache directory, ready to share or save via the Survey History UI.
 *
 * <p>CSV (rather than XLSX) is intentional: Excel reads CSV natively, the
 * format is small, and we avoid pulling in Apache POI (~10MB APK bloat).
 *
 * <p>Input keys: {@link #KEY_SURVEY_ID}, {@link #KEY_SURVEY_NAME}.
 * Output keys: {@link #KEY_CSV_PATH} on success, {@code error} on failure.
 *
 * <p>Progress reports include the running row count so the UI can show a
 * meaningful spinner for surveys with thousands of detections.
 */
public class DetectionCsvWorker extends Worker {

    private static final String TAG = "DetectionCsvWorker";

    public static final String KEY_SURVEY_ID = "surveyId";
    public static final String KEY_SURVEY_NAME = "surveyName";
    public static final String KEY_CSV_PATH = "csvPath";
    public static final String KEY_DETECTION_COUNT = "detectionCount";
    public static final String KEY_PROGRESS = "progress";
    public static final String KEY_ERROR = "error";

    /** CSV header - keep stable so downstream Excel templates don't break. */
    private static final String CSV_HEADER =
            "Survey ID,Frame,Timestamp(ms),Date/Time(UTC),Sign Type,Class ID," +
                    "Confidence,BBox X1,BBox Y1,BBox X2,BBox Y2," +
                    "Latitude,Longitude,Image Reference\n";

    public DetectionCsvWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        String surveyId = getInputData().getString(KEY_SURVEY_ID);
        String surveyName = getInputData().getString(KEY_SURVEY_NAME);
        if (surveyId == null) {
            return failure("Missing surveyId");
        }

        Context ctx = getApplicationContext();
        File externalDir = ctx.getExternalFilesDir(null);
        if (externalDir == null) {
            return failure("External files dir unavailable");
        }

        File detectionsJson = new File(externalDir,
                "surveys/" + surveyId + "/detections.json");
        if (!detectionsJson.exists()) {
            return failure("No detections.json found for " + surveyId);
        }

        List<DetectionMetadata> detections;
        try {
            detections = parseDetections(detectionsJson);
        } catch (Exception e) {
            Log.e(TAG, "Failed to parse detections.json", e);
            AppErrorLogger.recordError(ctx, e, TAG);
            return failure("Could not read detections: " + e.getMessage());
        }

        if (detections.isEmpty()) {
            return failure("Detections file is empty");
        }

        // Output to cache so it's automatically cleaned up but still accessible
        // via FileProvider for share intents.
        File outDir = new File(ctx.getCacheDir(), "exports");
        if (!outDir.exists() && !outDir.mkdirs()) {
            return failure("Could not create exports directory");
        }
        String safeName = (surveyName != null ? surveyName : surveyId)
                .replaceAll("[^A-Za-z0-9_-]", "_");
        File csvFile = new File(outDir, safeName + "_detections.csv");

        try (BufferedWriter writer = new BufferedWriter(new FileWriter(csvFile))) {
            writer.write(CSV_HEADER);
            int total = detections.size();
            int reportEvery = Math.max(1, total / 50);  // Up to 50 progress updates.

            for (int i = 0; i < total; i++) {
                DetectionMetadata d = detections.get(i);
                writer.write(toCsvRow(d));
                if (i % reportEvery == 0) {
                    setProgressAsync(new Data.Builder()
                            .putInt(KEY_PROGRESS, (int) (((i + 1) * 100L) / total))
                            .putInt(KEY_DETECTION_COUNT, i + 1)
                            .build());
                }
            }
            writer.flush();
        } catch (Exception e) {
            Log.e(TAG, "Failed to write CSV", e);
            AppErrorLogger.recordError(ctx, e, TAG);
            return failure("Could not write CSV: " + e.getMessage());
        }

        Log.i(TAG, "Exported " + detections.size() + " detections to "
                + csvFile.getAbsolutePath());

        return Result.success(new Data.Builder()
                .putString(KEY_CSV_PATH, csvFile.getAbsolutePath())
                .putInt(KEY_DETECTION_COUNT, detections.size())
                .build());
    }

    /** Read the JSON array written by {@code MainActivity.saveDetectionsJson}. */
    @NonNull
    private static List<DetectionMetadata> parseDetections(@NonNull File jsonFile) throws Exception {
        Gson gson = new Gson();
        Type listType = new TypeToken<ArrayList<DetectionMetadata>>(){}.getType();
        try (BufferedReader reader = new BufferedReader(new FileReader(jsonFile))) {
            List<DetectionMetadata> list = gson.fromJson(reader, listType);
            return list != null ? list : new ArrayList<>();
        }
    }

    /**
     * Format one detection as a CSV row. Strings that may contain commas (sign
     * names, image filenames) are quoted; embedded quotes are doubled per RFC 4180.
     */
    @NonNull
    private static String toCsvRow(@NonNull DetectionMetadata d) {
        float[] box = (d.boundingBox != null && d.boundingBox.length == 4)
                ? d.boundingBox : new float[]{0f, 0f, 0f, 0f};
        return String.format(Locale.US,
                "%s,%d,%d,%s,%s,%d,%.4f,%.4f,%.4f,%.4f,%.4f,%.6f,%.6f,%s\n",
                csvEscape(d.surveyId),
                d.frameNumber,
                d.timestamp,
                csvEscape(d.dateTime),
                csvEscape(d.signType),
                d.classId,
                d.confidence,
                box[0], box[1], box[2], box[3],
                d.latitude, d.longitude,
                csvEscape(d.imageReference));
    }

    @NonNull
    private static String csvEscape(@androidx.annotation.Nullable String value) {
        if (value == null || value.isEmpty()) return "";
        boolean needsQuote = value.indexOf(',') >= 0
                || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0;
        String escaped = value.replace("\"", "\"\"");
        return needsQuote ? "\"" + escaped + "\"" : escaped;
    }

    @NonNull
    private Result failure(@NonNull String error) {
        Log.w(TAG, "CSV export failed: " + error);
        return Result.failure(new Data.Builder().putString(KEY_ERROR, error).build());
    }
}
