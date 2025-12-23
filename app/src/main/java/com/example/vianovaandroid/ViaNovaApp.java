package com.example.vianovaandroid;

import android.app.Application;
import android.content.Context;

public class ViaNovaApp extends Application {
    private static Context context;

    @Override
    public void onCreate() {
        super.onCreate();
        context = getApplicationContext();
    }

    public static Context getContext() {
        return context;
    }
} 