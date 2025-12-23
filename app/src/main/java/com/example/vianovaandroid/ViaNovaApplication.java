package com.example.vianovaandroid;

import android.app.Application;
import android.util.Log;

public class ViaNovaApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            Log.e("ViaNovaApplication", "Uncaught exception", throwable);
        });
    }
} 