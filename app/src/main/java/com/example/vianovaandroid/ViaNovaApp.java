package com.example.vianovaandroid;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.example.vianovaandroid.settings.SettingsKeys;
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
                SettingsKeys.PREFS_SURVEY_SETTINGS, MODE_PRIVATE);
        if (prefs.getInt(SettingsKeys.KEY_IRI_DEFAULTS_VERSION, 1)
                >= SettingsKeys.IRI_DEFAULTS_VERSION) {
            return;
        }
        SharedPreferences.Editor editor = prefs.edit();
        SettingsKeys.applyIriDefaultPrefs(editor);
        editor.putInt(SettingsKeys.KEY_IRI_DEFAULTS_VERSION, SettingsKeys.IRI_DEFAULTS_VERSION);
        editor.apply();
        Log.i(TAG, "Applied IRI calibration default migration (version "
                + SettingsKeys.IRI_DEFAULTS_VERSION + ")");
    }

    private void migrateSurveyIntervalUnifiedIfNeeded() {
        SharedPreferences prefs = getSharedPreferences(
                SettingsKeys.PREFS_SURVEY_SETTINGS, MODE_PRIVATE);
        if (prefs.getInt(SettingsKeys.KEY_SURVEY_INTERVAL_UNIFIED_VERSION, 0)
                >= SettingsKeys.SURVEY_INTERVAL_UNIFIED_VERSION) {
            return;
        }
        float interval = prefs.getFloat(
                SettingsKeys.KEY_IRI_INTERVAL_METERS,
                SettingsKeys.DEFAULT_IRI_INTERVAL_METERS);
        interval = Math.min(interval, SettingsKeys.MAX_SURVEY_INTERVAL_METERS);
        interval = Math.max(5f, Math.round(interval / 5f) * 5f);

        SharedPreferences.Editor editor = prefs.edit();
        editor.putFloat(SettingsKeys.KEY_IRI_INTERVAL_METERS, interval);
        editor.putFloat(SettingsKeys.KEY_CAPTURE_INTERVAL, interval);
        editor.putInt(
                SettingsKeys.KEY_SURVEY_INTERVAL_UNIFIED_VERSION,
                SettingsKeys.SURVEY_INTERVAL_UNIFIED_VERSION);
        editor.apply();
        Log.i(TAG, "Applied survey interval unified migration: " + interval + " m");
    }

    public static Context getContext() {
        return context;
    }
} 