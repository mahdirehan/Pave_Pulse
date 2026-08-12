package com.example.vianovaandroid.worker;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.vianovaandroid.detection.SignInstance;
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
 * Convert {@code surveys/&lt;id&gt;/signs.json} into a flat CSV - one row per
 * unique physical sign - ready to share from the Survey History UI.
 *
 * <p>Separate from {@link DetectionCsvWorker} rather than a second output of it,
 * because the two answer different questions and can exist independently. The
 * detections CSV is per-frame-at-image-capture and needs {@code detections.json};
 * this one needs only {@code signs.json}, which is present even when image capture
 * was switched off for the whole survey.
 *
 * <p>Input keys: {@link #KEY_SURVEY_ID}, {@link #KEY_SURVEY_NAME}.
 * Output keys: {@link #KEY_CSV_PATH} and {@link #KEY_SIGN_COUNT} on success,
 * {@link #KEY_ERROR} on failure.
 */
public class SignInventoryCsvWorker extends Worker {

    private static final String TAG = "SignInventoryCsvWorker";

    public static final String KEY_SURVEY_ID = "surveyId";
    public static final String KEY_SURVEY_NAME = "surveyName";
    public static final String KEY_CSV_PATH = "csvPath";
    public static final String KEY_SIGN_COUNT = "signCount";
    public static final String KEY_PROGRESS = "progress";
    public static final String KEY_ERROR = "error";

    /** CSV header - keep stable so downstream Excel templates don't break. */
    private static final String CSV_HEADER =
            "Survey ID,Sign #,Sign Type,Class ID,Passes,Frames," +
                    "Confidence,Latitude,Longitude,First Seen(UTC),First Timestamp(ms)\n";

    public SignInventoryCsvWorker(@NonNull Context context, @NonNull WorkerParameters params) {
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

        File signsJson = new File(externalDir, "surveys/" + surveyId + "/signs.json");
        if (!signsJson.exists()) {
            return failure("No sign inventory found for " + surveyId);
        }

        List<SignInstance> signs;
        try {
            signs = parseSigns(signsJson);
        } catch (Exception e) {
            Log.e(TAG, "Failed to parse signs.json", e);
            return failure("Could not read sign inventory: " + e.getMessage());
        }

        if (signs.isEmpty()) {
            return failure("Sign inventory is empty");
        }

        // Cache dir so it is cleaned up automatically but still shareable via FileProvider.
        File outDir = new File(ctx.getCacheDir(), "exports");
        if (!outDir.exists() && !outDir.mkdirs()) {
            return failure("Could not create exports directory");
        }
        String safeName = (surveyName != null ? surveyName : surveyId)
                .replaceAll("[^A-Za-z0-9_-]", "_");
        File csvFile = new File(outDir, safeName + "_signs.csv");

        try (BufferedWriter writer = new BufferedWriter(new FileWriter(csvFile))) {
            writer.write(CSV_HEADER);
            int total = signs.size();
            int reportEvery = Math.max(1, total / 50);

            for (int i = 0; i < total; i++) {
                writer.write(toCsvRow(signs.get(i)));
                if (i % reportEvery == 0) {
                    setProgressAsync(new Data.Builder()
                            .putInt(KEY_PROGRESS, (int) (((i + 1) * 100L) / total))
                            .putInt(KEY_SIGN_COUNT, i + 1)
                            .build());
                }
            }
            writer.flush();
        } catch (Exception e) {
            Log.e(TAG, "Failed to write CSV", e);
            return failure("Could not write CSV: " + e.getMessage());
        }

        Log.i(TAG, "Exported " + signs.size() + " unique signs to " + csvFile.getAbsolutePath());

        return Result.success(new Data.Builder()
                .putString(KEY_CSV_PATH, csvFile.getAbsolutePath())
                .putInt(KEY_SIGN_COUNT, signs.size())
                .build());
    }

    @NonNull
    private static List<SignInstance> parseSigns(@NonNull File jsonFile) throws Exception {
        Gson gson = new Gson();
        Type listType = new TypeToken<ArrayList<SignInstance>>(){}.getType();
        try (BufferedReader reader = new BufferedReader(new FileReader(jsonFile))) {
            List<SignInstance> list = gson.fromJson(reader, listType);
            return list != null ? list : new ArrayList<>();
        }
    }

    /** Sign names can contain commas, so they are quoted per RFC 4180. */
    @NonNull
    private static String toCsvRow(@NonNull SignInstance s) {
        return String.format(Locale.US,
                "%s,%d,%s,%d,%d,%d,%.4f,%.6f,%.6f,%s,%d\n",
                csvEscape(s.surveyId),
                s.signId,
                csvEscape(s.signType),
                s.classId,
                s.sightingCount,
                s.totalFrameCount,
                s.bestConfidence,
                s.latitude, s.longitude,
                csvEscape(s.firstSeen),
                s.firstTimestamp);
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
    private Result failure(@NonNull String message) {
        Log.w(TAG, message);
        return Result.failure(new Data.Builder().putString(KEY_ERROR, message).build());
    }
}
