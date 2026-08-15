package com.example.vianovaandroid.telemetry;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.vianovaandroid.survey.SurveyManager;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Central API for recording and reading app error/crash telemetry.
 */
public final class AppErrorLogger {

    private static final String TAG = "AppErrorLogger";
    private static final int MAX_GLOBAL_LINES = 500;
    private static final int MAX_SURVEY_LINES = 100;

    private static final ExecutorService writeExecutor = Executors.newSingleThreadExecutor();

    private AppErrorLogger() {}

    public static void recordCrashSync(@NonNull Context context,
                                       @NonNull Thread thread,
                                       @NonNull Throwable throwable) {
        try {
            ErrorEntry entry = buildEntry(
                    context.getApplicationContext(),
                    ErrorKind.CRASH,
                    thread.getName(),
                    throwable,
                    null,
                    null);
            persistSync(context.getApplicationContext(), entry);
        } catch (Exception e) {
            Log.e(TAG, "recordCrashSync failed", e);
        }
    }

    public static void recordError(@NonNull Context context,
                                   @NonNull Throwable throwable,
                                   @NonNull String component) {
        recordAsync(context, ErrorKind.ERROR, throwable, component, null);
    }

    public static void recordWarning(@NonNull Context context,
                                     @NonNull Throwable throwable,
                                     @NonNull String component) {
        recordAsync(context, ErrorKind.WARNING, throwable, component, null);
    }

    public static void recordMessage(@NonNull Context context,
                                     @NonNull ErrorKind kind,
                                     @NonNull String component,
                                     @NonNull String message) {
        recordAsync(context, kind, null, component, message);
    }

    private static void recordAsync(@NonNull Context context,
                                    @NonNull ErrorKind kind,
                                    @Nullable Throwable throwable,
                                    @NonNull String component,
                                    @Nullable String message) {
        Context appContext = context.getApplicationContext();
        writeExecutor.execute(() -> {
            try {
                ErrorEntry entry = buildEntry(
                        appContext,
                        kind,
                        Thread.currentThread().getName(),
                        throwable,
                        component,
                        message);
                persistSync(appContext, entry);
            } catch (Exception e) {
                Log.e(TAG, "recordAsync failed", e);
            }
        });
    }

    @NonNull
    public static List<ErrorEntry> loadGlobal(@NonNull Context context) {
        return ErrorLogStore.readAll(globalFile(context));
    }

    @NonNull
    public static List<ErrorEntry> loadSurvey(@NonNull Context context, @NonNull String surveyId) {
        return ErrorLogStore.readAll(surveyFile(context, surveyId));
    }

    public static int countSurveyErrors(@NonNull Context context, @NonNull String surveyId) {
        return ErrorLogStore.countLines(surveyFile(context, surveyId));
    }

    public static boolean hasSurveyErrors(@NonNull Context context, @NonNull String surveyId) {
        return countSurveyErrors(context, surveyId) > 0;
    }

    public static int countGlobal(@NonNull Context context) {
        return ErrorLogStore.countLines(globalFile(context));
    }

    public static void clearGlobal(@NonNull Context context) {
        ErrorLogStore.clear(globalFile(context));
    }

    @NonNull
    public static File exportGlobalToFile(@NonNull Context context) throws IOException {
        return exportGlobalToFile(context, null);
    }

    @Nullable
    public static File exportGlobalToFile(@NonNull Context context,
                                          @Nullable ErrorKind kindFilter) throws IOException {
        File cacheDir = new File(context.getCacheDir(), "error_exports");
        return ErrorLogStore.exportReadable(globalFile(context), cacheDir, kindFilter);
    }

    @NonNull
    public static File exportSurveyToFile(@NonNull Context context,
                                          @NonNull String surveyId) throws IOException {
        return exportSurveyToFile(context, surveyId, null);
    }

    @Nullable
    public static File exportSurveyToFile(@NonNull Context context,
                                          @NonNull String surveyId,
                                          @Nullable ErrorKind kindFilter) throws IOException {
        File cacheDir = new File(context.getCacheDir(), "error_exports");
        return ErrorLogStore.exportReadable(surveyFile(context, surveyId), cacheDir, kindFilter);
    }

    @NonNull
    public static File exportEntryToFile(@NonNull Context context,
                                         @NonNull ErrorEntry entry) throws IOException {
        File cacheDir = new File(context.getCacheDir(), "error_exports");
        return ErrorLogStore.exportSingleEntry(entry, cacheDir);
    }

    private static void persistSync(@NonNull Context context, @NonNull ErrorEntry entry) throws IOException {
        File global = globalFile(context);
        ErrorLogStore.append(global, entry);
        ErrorLogStore.rotateIfNeeded(global, MAX_GLOBAL_LINES);

        if (entry.duringSurvey && entry.surveyId != null) {
            File survey = surveyFile(context, entry.surveyId);
            ErrorLogStore.append(survey, entry);
            ErrorLogStore.rotateIfNeeded(survey, MAX_SURVEY_LINES);
        }
    }

    @NonNull
    private static ErrorEntry buildEntry(@NonNull Context context,
                                         @NonNull ErrorKind kind,
                                         @Nullable String threadName,
                                         @Nullable Throwable throwable,
                                         @Nullable String component,
                                         @Nullable String message) {
        SurveyManager manager = SurveyManager.getInstance(context);
        boolean duringSurvey = manager.isRecording();
        String surveyId = duringSurvey ? manager.getCurrentSurveyId() : null;
        String surveyName = duringSurvey ? manager.getCurrentSurveyName() : null;

        String exceptionClass = throwable != null ? throwable.getClass().getName() : null;
        String resolvedMessage = message;
        if ((resolvedMessage == null || resolvedMessage.isEmpty()) && throwable != null) {
            resolvedMessage = throwable.getMessage();
        }

        return new ErrorEntry(
                "err_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 8),
                isoNow(),
                kind,
                duringSurvey,
                surveyId,
                surveyName,
                component,
                threadName,
                exceptionClass,
                resolvedMessage,
                ErrorLogStore.stackTraceToString(throwable),
                appVersion(context),
                Build.MANUFACTURER + " " + Build.MODEL,
                Build.VERSION.RELEASE
        );
    }

    @NonNull
    private static File telemetryDir(@NonNull Context context) {
        File dir = new File(context.getExternalFilesDir(null), "telemetry");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    @NonNull
    private static File globalFile(@NonNull Context context) {
        return new File(telemetryDir(context), ErrorLogStore.GLOBAL_FILE_NAME);
    }

    @NonNull
    private static File surveyFile(@NonNull Context context, @NonNull String surveyId) {
        File surveyDir = new File(new File(context.getExternalFilesDir(null), "surveys"), surveyId);
        return new File(surveyDir, ErrorLogStore.SURVEY_FILE_NAME);
    }

    @NonNull
    private static String isoNow() {
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        return iso.format(new Date());
    }

    @Nullable
    private static String appVersion(@NonNull Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return info.versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }
}
