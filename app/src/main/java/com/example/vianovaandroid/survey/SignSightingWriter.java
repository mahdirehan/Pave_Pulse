package com.example.vianovaandroid.survey;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.vianovaandroid.detection.SignSighting;
import com.google.gson.Gson;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;

/**
 * Appends closed road sign sightings to {@code sign_sightings.jsonl}.
 *
 * <p>This is the durable record the sign inventory is rebuilt from - both on the
 * normal finalize path and during crash recovery. Each line is flushed as it is
 * written, so a crash loses only the sightings still in view at that moment.
 *
 * <p>Mirrors {@link DetectionStreamWriter}; the two files are independent and serve
 * different questions. {@code detections.jsonl} answers "what was visible when this
 * image was taken", {@code sign_sightings.jsonl} answers "which signs are on this
 * road".
 */
public class SignSightingWriter {

    private static final String TAG = "SignSightingWriter";
    public static final String FILE_NAME = "sign_sightings.jsonl";

    private final Gson gson = new Gson();
    @Nullable private BufferedWriter writer;
    private int sightingsWritten = 0;
    private boolean closed = false;

    public SignSightingWriter(@NonNull File surveyDir) throws IOException {
        if (!surveyDir.exists() && !surveyDir.mkdirs()) {
            throw new IOException("Failed to create survey directory: " + surveyDir);
        }
        writer = new BufferedWriter(new FileWriter(new File(surveyDir, FILE_NAME), true));
        Log.d(TAG, "Opened " + FILE_NAME + " in " + surveyDir.getName());
    }

    public static File outputFile(@NonNull File surveyDir) {
        return new File(surveyDir, FILE_NAME);
    }

    public synchronized void writeSighting(@NonNull SignSighting sighting) throws IOException {
        if (closed || writer == null) return;
        writer.write(gson.toJson(sighting));
        writer.newLine();
        writer.flush();
        sightingsWritten++;
    }

    public synchronized int getSightingsWritten() {
        return sightingsWritten;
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
