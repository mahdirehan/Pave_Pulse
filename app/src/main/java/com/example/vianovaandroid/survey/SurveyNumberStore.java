package com.example.vianovaandroid.survey;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Hands out a sequential, device-local number for every survey.
 *
 * <p>The number is independent of the survey name: the user can rename a survey to anything,
 * but "Survey 043" stays 43 in the log, in metadata.json, and in Supabase. That is what makes a
 * survey referable in conversation -- "look at 43" rather than "look at survey_1786415481397".
 */
public final class SurveyNumberStore {

    private static final String TAG = "SurveyNumberStore";
    private static final String PREFS_NAME = "paveagent_prefs";
    private static final String KEY_NEXT_NUMBER = "next_survey_number";

    /** Written into metadata.json / session.json so a survey folder knows its own number. */
    public static final String METADATA_KEY = "surveyNumber";

    private SurveyNumberStore() {}

    /**
     * The number the next survey will get, without consuming it. Used to pre-fill the name field
     * so cancelling the dialog does not burn a number.
     */
    public static synchronized int peekNext(@NonNull Context context) {
        SharedPreferences prefs = prefs(context);
        if (!prefs.contains(KEY_NEXT_NUMBER)) {
            int seed = seedFromExistingSurveys(context);
            prefs.edit().putInt(KEY_NEXT_NUMBER, seed).apply();
            Log.d(TAG, "Survey numbering seeded at " + seed);
            return seed;
        }
        return Math.max(1, prefs.getInt(KEY_NEXT_NUMBER, 1));
    }

    /** Consume and return the next number. Call once, when a survey actually starts. */
    public static synchronized int allocate(@NonNull Context context) {
        int number = peekNext(context);
        prefs(context).edit().putInt(KEY_NEXT_NUMBER, number + 1).apply();
        return number;
    }

    /** "Survey 043" -- zero-padded so names sort correctly as plain text. */
    @NonNull
    public static String format(int number) {
        return String.format(Locale.US, "Survey %03d", number);
    }

    /** "S-0043" -- the tag every line of a survey log carries. */
    @NonNull
    public static String tag(int number) {
        return number > 0 ? String.format(Locale.US, "S-%04d", number) : "S-????";
    }

    /**
     * Recover a survey's number from its folder, for code that runs after the survey ended
     * (upload, recovery) and no longer has it in memory. Returns 0 when unknown.
     */
    public static int readNumber(@Nullable File surveyDir) {
        if (surveyDir == null) {
            return 0;
        }
        for (String name : new String[]{"metadata.json", "session.json"}) {
            File file = new File(surveyDir, name);
            if (!file.isFile()) {
                continue;
            }
            try {
                int number = new JSONObject(readText(file)).optInt(METADATA_KEY, 0);
                if (number > 0) {
                    return number;
                }
            } catch (Exception e) {
                Log.w(TAG, "Could not read survey number from " + file, e);
            }
        }
        return 0;
    }

    /** minSdk is 24, so java.nio.file is unavailable -- read the small JSON the long way. */
    @NonNull
    private static String readText(@NonNull File file) throws Exception {
        StringBuilder text = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            char[] buffer = new char[4096];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                text.append(buffer, 0, read);
            }
        }
        return text.toString();
    }

    /**
     * First run on a phone that already has surveys: start above them rather than at 1, so a
     * fresh install does not mint numbers that collide with folders already on disk.
     */
    private static int seedFromExistingSurveys(@NonNull Context context) {
        File surveysDir = new File(context.getExternalFilesDir(null), "surveys");
        File[] children = surveysDir.listFiles(File::isDirectory);
        if (children == null || children.length == 0) {
            return 1;
        }
        int highest = 0;
        for (File child : children) {
            highest = Math.max(highest, readNumber(child));
        }
        // No folder carries a number yet (they all predate this feature), so fall back to the
        // folder count -- imperfect ordering, but it never reuses a number.
        return Math.max(highest, children.length) + 1;
    }

    @NonNull
    private static SharedPreferences prefs(@NonNull Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}
