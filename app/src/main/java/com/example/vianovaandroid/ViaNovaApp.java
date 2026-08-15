package com.example.vianovaandroid;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.example.vianovaandroid.survey.SurveyManager;
import com.example.vianovaandroid.survey.SurveyRecoveryManager;
import com.example.vianovaandroid.telemetry.AppErrorLogger;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ViaNovaApp extends Application {
    private static final String TAG = "ViaNovaApp";
    private static Context context;
    private final ExecutorService recoveryExecutor = Executors.newSingleThreadExecutor();

    @Override
    public void onCreate() {
        super.onCreate();
        context = getApplicationContext();

        migrateIriCalibrationDefaultsIfNeeded();
        migrateSurveyIntervalUnifiedIfNeeded();

        Thread.UncaughtExceptionHandler defaultHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                AppErrorLogger.recordCrashSync(getApplicationContext(), thread, throwable);
                SurveyManager manager = SurveyManager.getInstance(getApplicationContext());
                if (manager.isRecording()) {
                    manager.checkpointSession();
                    manager.markInterrupted();
                }
            } catch (Exception e) {
                Log.e(TAG, "Exception handler checkpoint failed", e);
            }
            if (defaultHandler != null) {
                defaultHandler.uncaughtException(thread, throwable);
            }
        });

        recoveryExecutor.execute(() -> SurveyRecoveryManager.recoverIfNeeded(getApplicationContext()));
    }

    private void migrateIriCalibrationDefaultsIfNeeded() {
        SharedPreferences prefs = getSharedPreferences(
                SettingsActivity.PREFS_SURVEY_SETTINGS, MODE_PRIVATE);
        if (prefs.getInt(SettingsActivity.KEY_IRI_DEFAULTS_VERSION, 1)
                >= SettingsActivity.IRI_DEFAULTS_VERSION) {
            return;
        }
        SharedPreferences.Editor editor = prefs.edit();
        SettingsActivity.applyIriDefaultPrefs(editor);
        editor.putInt(SettingsActivity.KEY_IRI_DEFAULTS_VERSION, SettingsActivity.IRI_DEFAULTS_VERSION);
        editor.apply();
        Log.i(TAG, "Applied IRI calibration default migration (version "
                + SettingsActivity.IRI_DEFAULTS_VERSION + ")");
    }

    private void migrateSurveyIntervalUnifiedIfNeeded() {
        SharedPreferences prefs = getSharedPreferences(
                SettingsActivity.PREFS_SURVEY_SETTINGS, MODE_PRIVATE);
        if (prefs.getInt(SettingsActivity.KEY_SURVEY_INTERVAL_UNIFIED_VERSION, 0)
                >= SettingsActivity.SURVEY_INTERVAL_UNIFIED_VERSION) {
            return;
        }
        float interval = prefs.getFloat(
                SettingsActivity.KEY_IRI_INTERVAL_METERS,
                SettingsActivity.DEFAULT_IRI_INTERVAL_METERS);
        interval = Math.min(interval, SettingsActivity.MAX_SURVEY_INTERVAL_METERS);
        interval = Math.max(5f, Math.round(interval / 5f) * 5f);

        SharedPreferences.Editor editor = prefs.edit();
        editor.putFloat(SettingsActivity.KEY_IRI_INTERVAL_METERS, interval);
        editor.putFloat(SettingsActivity.KEY_CAPTURE_INTERVAL, interval);
        editor.putInt(
                SettingsActivity.KEY_SURVEY_INTERVAL_UNIFIED_VERSION,
                SettingsActivity.SURVEY_INTERVAL_UNIFIED_VERSION);
        editor.apply();
        Log.i(TAG, "Applied survey interval unified migration: " + interval + " m");
    }

    public static Context getContext() {
        return context;
    }
} 