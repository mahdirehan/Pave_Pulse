package com.example.vianovaandroid.survey;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;

/** Appends GPS fixes to {@code gps.jsonl} for KML recovery. */
public class GpsStreamWriter {

    private static final String TAG = "GpsStreamWriter";
    public static final String FILE_NAME = "gps.jsonl";

    private final File outputFile;
    @Nullable private BufferedWriter writer;
    private int pointsWritten = 0;
    private boolean closed = false;

    public GpsStreamWriter(@NonNull File surveyDir) throws IOException {
        if (!surveyDir.exists() && !surveyDir.mkdirs()) {
            throw new IOException("Failed to create survey directory: " + surveyDir);
        }
        outputFile = new File(surveyDir, FILE_NAME);
        writer = new BufferedWriter(new FileWriter(outputFile, true));
        Log.d(TAG, "Opened: " + outputFile.getAbsolutePath());
    }

    public static File outputFile(@NonNull File surveyDir) {
        return new File(surveyDir, FILE_NAME);
    }

    public synchronized void writePoint(double lat, double lng, float accuracy,
                                        float speedKmh, long timestampMs,
                                        double distanceKm) throws IOException {
        if (closed || writer == null) return;
        try {
            JSONObject obj = new JSONObject();
            obj.put("lat", lat);
            obj.put("lng", lng);
            obj.put("accuracy", accuracy);
            obj.put("speedKmh", speedKmh);
            obj.put("timestamp", timestampMs);
            obj.put("distanceKm", distanceKm);
            writer.write(obj.toString());
            writer.newLine();
            writer.flush();
            pointsWritten++;
        } catch (JSONException e) {
            throw new IOException("Failed to serialize GPS point", e);
        }
    }

    public synchronized int getPointsWritten() {
        return pointsWritten;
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
