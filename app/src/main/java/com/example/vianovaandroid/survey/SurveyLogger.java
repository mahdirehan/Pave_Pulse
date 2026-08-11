package com.example.vianovaandroid.survey;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Writes a human-readable event log into each survey's own folder, next to metadata.json and
 * intervals.jsonl.
 *
 * <p>Logcat is a ring buffer that wraps and dies with a reboot, which makes it useless for
 * answering "why did survey 43 come back with zero GPS points" hours after the fact. This log
 * ships with the survey folder, so pulling the folder pulls the evidence.
 *
 * <p>Timestamps are UTC to line up with the start_time/end_time stored in Supabase.
 *
 * <p>Every write is queued to a single background thread and every failure is swallowed after a
 * logcat warning: a broken log must never take a survey down with it.
 */
public final class SurveyLogger {

    private static final String TAG = "SurveyLogger";
    public static final String FILE_NAME = "survey.log";

    private final File logFile;
    private final String surveyTag;
    private final ExecutorService writerExecutor;
    private final SimpleDateFormat stamp;
    private volatile boolean closed;

    private SurveyLogger(@NonNull File logFile, int surveyNumber) {
        this.logFile = logFile;
        this.surveyTag = SurveyNumberStore.tag(surveyNumber);
        this.writerExecutor = Executors.newSingleThreadExecutor(
                r -> new Thread(r, "survey-log"));
        this.stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);
        this.stamp.setTimeZone(TimeZone.getTimeZone("UTC"));
    }

    /**
     * Open (or reopen) the log for a survey. Never throws -- returns null if the folder is not
     * usable, and callers are expected to null-check rather than guard every call site.
     */
    @Nullable
    public static SurveyLogger open(@Nullable File surveyDir, int surveyNumber) {
        if (surveyDir == null) {
            return null;
        }
        if (!surveyDir.exists() && !surveyDir.mkdirs()) {
            Log.w(TAG, "Could not create survey dir for log: " + surveyDir);
            return null;
        }
        return new SurveyLogger(new File(surveyDir, FILE_NAME), surveyNumber);
    }

    /**
     * Append one line to a finished survey's log. For events that happen long after recording
     * stopped -- upload results, recovery -- when no live logger is around.
     */
    public static void append(@NonNull Context context,
                              @Nullable String surveyId,
                              @NonNull String message) {
        if (surveyId == null || surveyId.isEmpty()) {
            return;
        }
        File surveyDir = new File(
                new File(context.getExternalFilesDir(null), "surveys"), surveyId);
        if (!surveyDir.isDirectory()) {
            return;
        }
        SurveyLogger logger = open(surveyDir, SurveyNumberStore.readNumber(surveyDir));
        if (logger != null) {
            logger.log(message);
            logger.close();
        }
    }

    /** Write the header that opens a survey's log. */
    public void logSurveyStart(@Nullable String surveyId,
                               @Nullable String surveyName,
                               int surveyNumber) {
        log("========================================");
        log("SURVEY START  number=%d  name=%s", surveyNumber, quote(surveyName));
        log("  id=%s", surveyId);
        log("  device=%s %s  android=%s",
                android.os.Build.MANUFACTURER,
                android.os.Build.MODEL,
                android.os.Build.VERSION.RELEASE);
    }

    public void log(@NonNull String message) {
        write(message);
    }

    public void log(@NonNull String format, @Nullable Object... args) {
        try {
            write(String.format(Locale.US, format, args));
        } catch (Exception e) {
            // A bad format string is a bug in the caller, not a reason to lose the survey.
            Log.w(TAG, "Bad log format: " + format, e);
        }
    }

    /** Records a throwable with its stack trace, indented under the message. */
    public void logError(@NonNull String message, @Nullable Throwable error) {
        if (error == null) {
            write("ERROR " + message);
            return;
        }
        StringWriter trace = new StringWriter();
        error.printStackTrace(new PrintWriter(trace));
        write("ERROR " + message + "\n" + trace);
    }

    private void write(@NonNull String message) {
        if (closed) {
            return;
        }
        final String line = stamp.format(new Date()) + " [" + surveyTag + "] " + message;
        try {
            writerExecutor.execute(() -> appendLine(line));
        } catch (RejectedExecutionException e) {
            // Executor already shut down -- the survey is over, drop the line.
            Log.w(TAG, "Dropped log line after close: " + line);
        }
    }

    private void appendLine(@NonNull String line) {
        try (Writer writer = new OutputStreamWriter(
                new FileOutputStream(logFile, true), StandardCharsets.UTF_8)) {
            writer.write(line);
            writer.write("\n");
            writer.flush();
        } catch (Exception e) {
            Log.w(TAG, "Failed to write survey log line", e);
        }
    }

    /** Flush pending lines and stop accepting new ones. Safe to call more than once. */
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        writerExecutor.shutdown();
    }

    @NonNull
    public File getLogFile() {
        return logFile;
    }

    @NonNull
    private static String quote(@Nullable String value) {
        return value == null ? "(unnamed)" : "\"" + value + "\"";
    }
}
