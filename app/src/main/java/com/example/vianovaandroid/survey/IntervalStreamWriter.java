package com.example.vianovaandroid.survey;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Streams interval data to disk during survey recording to prevent OOM on long surveys.
 * 
 * <p>Writes each {@link SurveyManager.IntervalSegment} as a single JSON line (JSONL format)
 * immediately when recorded, rather than accumulating all segments in memory until survey end.
 * 
 * <p>This is critical for long surveys (10+ km) which can generate thousands of intervals,
 * each containing GPS path arrays, speed arrays, and acceleration arrays.
 * 
 * <p>Thread-safe: all writes are synchronized.
 */
public class IntervalStreamWriter {
    private static final String TAG = "IntervalStreamWriter";
    
    private final File outputFile;
    @Nullable private BufferedWriter writer;
    private int intervalsWritten = 0;
    private boolean closed = false;
    
    // ISO 8601 date format for timestamps
    private final SimpleDateFormat isoFormat;
    
    /**
     * Create a new interval stream writer for a survey.
     * 
     * @param surveyDir the survey directory (e.g., surveys/survey_123456/)
     * @throws IOException if the file cannot be created
     */
    public IntervalStreamWriter(@NonNull File surveyDir) throws IOException {
        if (!surveyDir.exists() && !surveyDir.mkdirs()) {
            throw new IOException("Failed to create survey directory: " + surveyDir);
        }
        
        this.outputFile = new File(surveyDir, "intervals.jsonl");
        this.writer = new BufferedWriter(new FileWriter(outputFile));
        
        this.isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        this.isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
        
        Log.d(TAG, "Interval stream writer opened: " + outputFile.getAbsolutePath());
    }
    
    /**
     * Write an interval segment to disk immediately.
     * 
     * @param segment the interval segment to write
     * @throws IOException if writing fails
     */
    public synchronized void writeInterval(@NonNull SurveyManager.IntervalSegment segment) throws IOException {
        if (closed || writer == null) {
            Log.w(TAG, "Writer is closed, cannot write interval");
            return;
        }
        
        try {
            JSONObject json = segmentToJson(segment);
            writer.write(json.toString());
            writer.newLine();
            writer.flush(); // Flush after each write to ensure data is on disk
            intervalsWritten++;
            
            if (intervalsWritten % 100 == 0) {
                Log.d(TAG, "Streamed " + intervalsWritten + " intervals to disk");
            }
        } catch (JSONException e) {
            throw new IOException("Failed to serialize interval segment", e);
        }
    }
    
    /**
     * Convert an IntervalSegment to a JSONObject.
     */
    private JSONObject segmentToJson(SurveyManager.IntervalSegment segment) throws JSONException {
        JSONObject obj = new JSONObject();
        
        // Time (ISO 8601)
        obj.put("startTime", isoFormat.format(new Date(segment.startTime)));
        obj.put("endTime", isoFormat.format(new Date(segment.endTime)));
        
        // Location
        obj.put("startLatitude", segment.startLatitude);
        obj.put("startLongitude", segment.startLongitude);
        obj.put("endLatitude", segment.endLatitude);
        obj.put("endLongitude", segment.endLongitude);
        obj.put("totalDistanceKm", segment.totalDistance / 1000.0);
        
        // Speed
        obj.put("averageSpeedKmh", segment.averageSpeed);
        obj.put("maxSpeedKmh", segment.maxSpeed);
        
        // Acceleration
        obj.put("averageVerticalAccelerationMss", segment.averageVerticalAcceleration);
        obj.put("maxVerticalAccelerationMss", segment.maxVerticalAcceleration);
        obj.put("averageHorizontalAccelerationMss", segment.averageHorizontalAcceleration);
        obj.put("maxHorizontalAccelerationMss", segment.maxHorizontalAcceleration);
        
        // IRI
        obj.put("averageIRI", segment.averageIRI);
        obj.put("maxIRI", segment.maxIRI);
        
        // GPS Path [[lat, lng], ...]
        JSONArray gpsPathArr = new JSONArray();
        if (segment.gpsPath != null) {
            for (List<Double> point : segment.gpsPath) {
                JSONArray pointArr = new JSONArray();
                pointArr.put(point.get(0)); // Lat
                pointArr.put(point.get(1)); // Lng
                gpsPathArr.put(pointArr);
            }
        }
        obj.put("gpsPath", gpsPathArr);
        
        // Speeds array
        JSONArray speedsArr = new JSONArray();
        if (segment.speeds != null) {
            for (Float speed : segment.speeds) {
                speedsArr.put(speed);
            }
        }
        obj.put("speeds", speedsArr);
        
        // Vertical accelerations array
        JSONArray vertAccelArr = new JSONArray();
        if (segment.verticalAccelerations != null) {
            for (Float accel : segment.verticalAccelerations) {
                vertAccelArr.put(accel);
            }
        }
        obj.put("verticalAccelerations", vertAccelArr);
        
        // IRI values array
        JSONArray iriArr = new JSONArray();
        if (segment.iriValues != null) {
            for (Float iri : segment.iriValues) {
                iriArr.put(iri);
            }
        }
        obj.put("iriValues", iriArr);
        
        return obj;
    }
    
    /**
     * Get the number of intervals written so far.
     */
    public synchronized int getIntervalsWritten() {
        return intervalsWritten;
    }
    
    /**
     * Get the output file path.
     */
    @NonNull
    public File getOutputFile() {
        return outputFile;
    }
    
    /**
     * Close the writer. Must be called when the survey ends.
     */
    public synchronized void close() {
        if (closed) return;
        closed = true;
        
        if (writer != null) {
            try {
                writer.flush();
                writer.close();
                Log.d(TAG, "Interval stream writer closed: " + intervalsWritten + " intervals written to " + outputFile.getAbsolutePath());
            } catch (IOException e) {
                Log.e(TAG, "Error closing interval stream writer", e);
            }
            writer = null;
        }
    }
    
    /**
     * Check if the writer has been closed.
     */
    public synchronized boolean isClosed() {
        return closed;
    }
}
