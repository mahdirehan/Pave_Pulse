package com.example.vianovaandroid;

import android.app.Application;
import android.content.Context;
import android.util.Log;

import com.example.vianovaandroid.survey.SurveyManager;
import com.example.vianovaandroid.survey.SurveyRecoveryManager;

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

        Thread.UncaughtExceptionHandler defaultHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                SurveyManager manager = SurveyManager.getInstance(getApplicationContext());
                if (manager.isRecording()) {
                    manager.checkpointSession();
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

    public static Context getContext() {
        return context;
    }
} 