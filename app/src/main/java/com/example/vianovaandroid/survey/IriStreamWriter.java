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
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Appends one eIRI reading per distance window to {@code iri.jsonl}. */
public class IriStreamWriter {

    private static final String TAG = "IriStreamWriter";
    public static final String FILE_NAME = "iri.jsonl";

    private final File outputFile;
    @Nullable private BufferedWriter writer;
    private int readingsWritten = 0;
    private boolean closed = false;
    private final SimpleDateFormat isoFormat;

    public IriStreamWriter(@NonNull File surveyDir) throws IOException {
        if (!surveyDir.exists() && !surveyDir.mkdirs()) {
            throw new IOException("Failed to create survey directory: " + surveyDir);
        }
        outputFile = new File(surveyDir, FILE_NAME);
        writer = new BufferedWriter(new FileWriter(outputFile, true));
        isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
        Log.d(TAG, "Opened: " + outputFile.getAbsolutePath());
    }

    public static File outputFile(@NonNull File surveyDir) {
        return new File(surveyDir, FILE_NAME);
    }

    public synchronized void writeReading(@NonNull SurveyManager.IRISegment segment, float rawIRI)
            throws IOException {
        if (closed || writer == null) return;
        try {
            JSONObject obj = new JSONObject();
            obj.put("id", segment.id);
            obj.put("timestamp", isoFormat.format(new Date(segment.timestamp)));
            obj.put("latitude", segment.latitude);
            obj.put("longitude", segment.longitude);
            obj.put("rawIRI", rawIRI);
            obj.put("eIRI", segment.eIRI);
            obj.put("distanceKm", segment.distanceKm);
            obj.put("windowDistanceMeters", segment.windowDistanceMeters);
            obj.put("speedKmh", segment.speedKmh);
            obj.put("valid", segment.valid);
            if (segment.flagReason != null) {
                obj.put("flagReason", segment.flagReason);
            }
            writer.write(obj.toString());
            writer.newLine();
            writer.flush();
            readingsWritten++;
        } catch (JSONException e) {
            throw new IOException("Failed to serialize IRI reading", e);
        }
    }

    public synchronized void writeReading(@NonNull SurveyManager.IRISegment segment) throws IOException {
        writeReading(segment, segment.eIRI);
    }

    public synchronized int getReadingsWritten() {
        return readingsWritten;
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
