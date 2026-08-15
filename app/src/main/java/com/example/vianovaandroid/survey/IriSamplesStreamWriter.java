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
 * Streams unsmoothed vertical acceleration samples for server-side eIRI replay.
 * Format: iri_samples_v1 (one JSON object per line).
 */
public class IriSamplesStreamWriter {

    private static final String TAG = "IriSamplesStreamWriter";
    public static final String FILE_NAME = "iri_samples.jsonl";

    private final File outputFile;
    @Nullable private BufferedWriter writer;
    private int samplesWritten = 0;
    private boolean closed = false;

    public IriSamplesStreamWriter(@NonNull File surveyDir) throws IOException {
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

    public synchronized void writeSample(
            long tNs,
            float verticalAccel,
            float speedKmh,
            double latitude,
            double longitude
    ) throws IOException {
        if (closed || writer == null) {
            return;
        }
        try {
            JSONObject obj = new JSONObject();
            obj.put("tNs", tNs);
            obj.put("verticalAccel", verticalAccel);
            obj.put("speedKmh", speedKmh);
            obj.put("lat", latitude);
            obj.put("lng", longitude);
            writer.write(obj.toString());
            writer.newLine();
            if (samplesWritten % 200 == 0) {
                writer.flush();
            }
            samplesWritten++;
        } catch (JSONException e) {
            throw new IOException("Failed to serialize IRI sample", e);
        }
    }

    public synchronized int getSamplesWritten() {
        return samplesWritten;
    }

    @NonNull
    public File getOutputFile() {
        return outputFile;
    }

    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (writer != null) {
            try {
                writer.flush();
                writer.close();
                Log.d(TAG, "Closed: " + samplesWritten + " samples written");
            } catch (IOException e) {
                Log.e(TAG, "Close failed", e);
            }
            writer = null;
        }
    }
}
