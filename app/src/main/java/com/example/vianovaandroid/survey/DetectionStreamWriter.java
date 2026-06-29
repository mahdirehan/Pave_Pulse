package com.example.vianovaandroid.survey;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.vianovaandroid.detection.DetectionMetadata;
import com.google.gson.Gson;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;

/** Appends detection rows to {@code detections.jsonl}. */
public class DetectionStreamWriter {

    private static final String TAG = "DetectionStreamWriter";
    public static final String FILE_NAME = "detections.jsonl";

    private final Gson gson = new Gson();
    @Nullable private BufferedWriter writer;
    private int detectionsWritten = 0;
    private boolean closed = false;

    public DetectionStreamWriter(@NonNull File surveyDir) throws IOException {
        if (!surveyDir.exists() && !surveyDir.mkdirs()) {
            throw new IOException("Failed to create survey directory: " + surveyDir);
        }
        writer = new BufferedWriter(new FileWriter(new File(surveyDir, FILE_NAME), true));
        Log.d(TAG, "Opened detections.jsonl in " + surveyDir.getName());
    }

    public static File outputFile(@NonNull File surveyDir) {
        return new File(surveyDir, FILE_NAME);
    }

    public synchronized void writeDetection(@NonNull DetectionMetadata meta) throws IOException {
        if (closed || writer == null) return;
        writer.write(gson.toJson(meta));
        writer.newLine();
        writer.flush();
        detectionsWritten++;
    }

    public synchronized int getDetectionsWritten() {
        return detectionsWritten;
    }

    public synchronized void close() {
        if (closed) return;
        closed = true;
        if (writer != null) {
            try {
                writer.flush();
                writer.close();
            } catch (IOException e) {
                Log.e(TAG, "Close failed", e);
            }
            writer = null;
        }
    }
}
