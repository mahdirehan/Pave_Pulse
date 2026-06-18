package com.example.vianovaandroid.detection;

import androidx.annotation.NonNull;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Persistable, export-friendly mirror of a {@link Detection} - written to
 * {@code detections.json} per survey and converted to CSV/Excel rows in
 * {@code DetectionCsvWorker}.
 *
 * <p>Public fields (instead of getters/setters) keep Gson serialization simple
 * and match the existing JSON conventions used by {@code SurveyData}.
 */
public class DetectionMetadata {

    public String surveyId;
    public long frameNumber;
    public long timestamp;          // Epoch ms - matches Detection.timestamp
    public String signType;         // Class name from classes.txt
    public int classId;
    public float confidence;
    public float[] boundingBox;     // [x1, y1, x2, y2] normalized 0-1
    public double latitude;
    public double longitude;
    public String dateTime;         // ISO-8601 UTC for human reading
    public String imageReference;   // Filename of associated image, if any

    public DetectionMetadata() {
        // Default constructor for Gson
    }

    /**
     * Build metadata from a live {@link Detection}, capturing the current
     * frame number and survey context.
     */
    public static DetectionMetadata fromDetection(@NonNull Detection det,
                                                   @NonNull String surveyId,
                                                   long frameNumber,
                                                   String imageReference) {
        DetectionMetadata m = new DetectionMetadata();
        m.surveyId = surveyId;
        m.frameNumber = frameNumber;
        m.timestamp = det.timestamp;
        m.signType = det.className;
        m.classId = det.classId;
        m.confidence = det.confidence;
        m.boundingBox = new float[]{
                det.boundingBox.left,
                det.boundingBox.top,
                det.boundingBox.right,
                det.boundingBox.bottom
        };
        m.latitude = det.latitude;
        m.longitude = det.longitude;
        m.dateTime = formatIso8601(det.timestamp);
        m.imageReference = imageReference;
        return m;
    }

    private static String formatIso8601(long epochMs) {
        SimpleDateFormat fmt = new SimpleDateFormat(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        return fmt.format(new Date(epochMs));
    }
}
