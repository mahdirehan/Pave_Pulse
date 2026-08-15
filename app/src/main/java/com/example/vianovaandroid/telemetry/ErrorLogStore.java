package com.example.vianovaandroid.telemetry;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Low-level JSONL append/read/rotate for error telemetry files.
 */
public final class ErrorLogStore {

    private static final String TAG = "ErrorLogStore";
    public static final String GLOBAL_FILE_NAME = "app_errors.jsonl";
    public static final String SURVEY_FILE_NAME = "errors.jsonl";

    private ErrorLogStore() {}

    public static synchronized void append(@NonNull File file, @NonNull ErrorEntry entry) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Failed to create directory: " + parent);
        }
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(file, true))) {
            writer.write(entry.toJson().toString());
            writer.newLine();
            writer.flush();
        } catch (Exception e) {
            if (e instanceof IOException) {
                throw (IOException) e;
            }
            throw new IOException("Failed to append error entry", e);
        }
    }

    @NonNull
    public static List<ErrorEntry> readAll(@NonNull File file) {
        if (!file.exists()) {
            return Collections.emptyList();
        }
        List<ErrorEntry> entries = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                try {
                    ErrorEntry entry = ErrorEntry.fromJson(new JSONObject(line));
                    if (entry != null) {
                        entries.add(entry);
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Skipping malformed error log line in " + file.getName());
                }
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to read error log: " + file.getPath(), e);
        }
        Collections.reverse(entries);
        return entries;
    }

    public static int countLines(@NonNull File file) {
        if (!file.exists()) return 0;
        int count = 0;
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) count++;
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to count error log lines", e);
        }
        return count;
    }

    public static void clear(@NonNull File file) {
        if (file.exists() && !file.delete()) {
            Log.w(TAG, "Failed to delete error log file: " + file.getPath());
        }
    }

    public static void rotateIfNeeded(@NonNull File file, int maxLines) {
        if (!file.exists() || maxLines <= 0) return;
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) {
                    lines.add(line);
                }
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to read for rotation", e);
            return;
        }
        if (lines.size() <= maxLines) return;

        List<String> tail = lines.subList(lines.size() - maxLines, lines.size());
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(temp, false))) {
            for (String line : tail) {
                writer.write(line);
                writer.newLine();
            }
            writer.flush();
        } catch (IOException e) {
            Log.e(TAG, "Failed to write rotated error log", e);
            if (temp.exists()) temp.delete();
            return;
        }
        if (!temp.renameTo(file)) {
            Log.w(TAG, "Failed to replace error log after rotation");
            temp.delete();
        }
    }

    @NonNull
    public static File exportReadable(@NonNull File source, @NonNull File exportDir) throws IOException {
        return exportReadable(source, exportDir, null);
    }

    @Nullable
    public static File exportReadable(@NonNull File source,
                                      @NonNull File exportDir,
                                      @Nullable ErrorKind kindFilter) throws IOException {
        List<ErrorEntry> entries = readAll(source);
        if (kindFilter != null) {
            List<ErrorEntry> filtered = new ArrayList<>();
            for (ErrorEntry entry : entries) {
                if (entry.kind == kindFilter) {
                    filtered.add(entry);
                }
            }
            entries = filtered;
            if (entries.isEmpty()) {
                return null;
            }
        }
        Collections.reverse(entries);
        String fileName = kindFilter == ErrorKind.CRASH
                ? "app_crashes_export.txt"
                : "app_errors_export.txt";
        return exportEntries(entries, exportDir, fileName);
    }

    @NonNull
    public static File exportEntries(@NonNull List<ErrorEntry> entries,
                                     @NonNull File exportDir,
                                     @NonNull String fileName) throws IOException {
        if (!exportDir.exists() && !exportDir.mkdirs()) {
            throw new IOException("Failed to create export directory");
        }
        File out = new File(exportDir, fileName);
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(out, false))) {
            for (ErrorEntry entry : entries) {
                writer.write(formatEntryForExport(entry));
                writer.newLine();
                writer.write("----------------------------------------");
                writer.newLine();
            }
            writer.flush();
        }
        return out;
    }

    @NonNull
    public static File exportSingleEntry(@NonNull ErrorEntry entry,
                                         @NonNull File exportDir) throws IOException {
        String safeId = entry.id.replaceAll("[^a-zA-Z0-9_-]", "_");
        return exportEntries(
                Collections.singletonList(entry),
                exportDir,
                "error_" + safeId + ".txt");
    }

    @NonNull
    public static String formatEntryForExport(@NonNull ErrorEntry entry) {
        StringBuilder sb = new StringBuilder();
        sb.append("Time: ").append(entry.timestamp).append('\n');
        sb.append("Kind: ").append(entry.kind.name()).append('\n');
        sb.append("During survey: ").append(entry.duringSurvey ? "Yes" : "No").append('\n');
        if (entry.surveyName != null) sb.append("Survey: ").append(entry.surveyName).append('\n');
        if (entry.surveyId != null) sb.append("Survey ID: ").append(entry.surveyId).append('\n');
        if (entry.component != null) sb.append("Component: ").append(entry.component).append('\n');
        if (entry.thread != null) sb.append("Thread: ").append(entry.thread).append('\n');
        if (entry.exception != null) sb.append("Exception: ").append(entry.exception).append('\n');
        if (entry.message != null) sb.append("Message: ").append(entry.message).append('\n');
        if (entry.appVersion != null) sb.append("App version: ").append(entry.appVersion).append('\n');
        if (entry.deviceModel != null) sb.append("Device: ").append(entry.deviceModel).append('\n');
        if (entry.androidVersion != null) sb.append("Android: ").append(entry.androidVersion).append('\n');
        if (entry.stackTrace != null) sb.append("Stack trace:\n").append(entry.stackTrace);
        return sb.toString();
    }

    @Nullable
    public static String stackTraceToString(@Nullable Throwable throwable) {
        if (throwable == null) return null;
        java.io.StringWriter sw = new java.io.StringWriter();
        java.io.PrintWriter pw = new java.io.PrintWriter(sw);
        throwable.printStackTrace(pw);
        pw.flush();
        String trace = sw.toString();
        if (trace.length() > 8000) {
            return trace.substring(0, 8000) + "\n... (truncated)";
        }
        return trace;
    }
}
