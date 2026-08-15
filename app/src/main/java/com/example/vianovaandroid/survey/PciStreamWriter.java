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

/**
 * Appends one record per saved PCI still to {@code pci.jsonl}.
 *
 * <p>This is the sidecar the backend PCI pipeline reads: it keys each image filename to the
 * GPS fix, heading and actual ground spacing at the moment the shutter fired. Spacing is the
 * measured distance from the previous <em>saved</em> image, not the configured interval, so
 * widened or dropped captures are visible downstream rather than silently assumed.
 *
 * <p>Mirrors {@link GpsStreamWriter}: append-mode, flush per record (survives a process
 * crash; only a kernel panic or battery pull loses the tail), idempotent close. Unlike the
 * other stream writers this one is fed from a background executor, never the main thread -
 * see {@code SurveyManager.pciExecutor}.
 */
public class PciStreamWriter {

    private static final String TAG = "PciStreamWriter";
    public static final String FILE_NAME = "pci.jsonl";

    private final File outputFile;
    @Nullable private BufferedWriter writer;
    private int recordsWritten = 0;
    private boolean closed = false;

    public PciStreamWriter(@NonNull File surveyDir) throws IOException {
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

    /**
     * @param headingDeg true-north bearing, or NaN when unavailable (stopped / no GPS bearing).
     *                   NaN is omitted rather than written - {@code JSONObject.put} rejects it.
     * @param distanceFromLastM ground distance from the previous saved image; 0 for the first.
     */
    public synchronized void writeRecord(int seq, @NonNull String filename, long timestampMs,
                                         double lat, double lng, float accuracy,
                                         float headingDeg, @Nullable String headingSource,
                                         float speedKmh, float distanceFromLastM)
            throws IOException {
        if (closed || writer == null) return;
        try {
            JSONObject obj = new JSONObject();
            obj.put("seq", seq);
            obj.put("filename", filename);
            obj.put("timestamp", timestampMs);
            obj.put("lat", lat);
            obj.put("lng", lng);
            obj.put("accuracy", accuracy);
            if (!Float.isNaN(headingDeg)) {
                obj.put("headingDeg", headingDeg);
            }
            if (headingSource != null) {
                obj.put("headingSource", headingSource);
            }
            obj.put("speedKmh", speedKmh);
            obj.put("distanceFromLastM", distanceFromLastM);
            writer.write(obj.toString());
            writer.newLine();
            writer.flush();
            recordsWritten++;
        } catch (JSONException e) {
            throw new IOException("Failed to serialize PCI record", e);
        }
    }

    public synchronized int getRecordsWritten() {
        return recordsWritten;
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
