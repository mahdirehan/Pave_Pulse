package com.example.vianovaandroid.detection;

import androidx.annotation.NonNull;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * One continuous look at a single physical road sign during one pass.
 *
 * <p>A sighting accumulates every frame in which {@link SignTracker} matched the
 * same class to the same nearby position. It is closed when the sign leaves view
 * (no matching detection for the gap timeout) and then streamed to
 * {@code sign_sightings.jsonl}.
 *
 * <p>Several sightings of the same sign - typically an outbound and a return
 * pass - are merged into one {@link SignInstance} at finalize time.
 *
 * <p>Public fields (instead of getters/setters) keep Gson serialization simple
 * and match the convention used by {@link DetectionMetadata}.
 */
public class SignSighting {

    public String surveyId;
    /** Sequential id within the survey, assigned when the sighting is closed. */
    public long sightingId;
    public int classId;
    /** Class name from {@code classes.txt}. */
    public String signType;

    public long firstTimestamp;
    public long lastTimestamp;
    /** Number of analyzed frames this sign was matched in. The confidence filter. */
    public int frameCount;

    /** Highest confidence seen across the sighting. */
    public float bestConfidence;
    /** Vehicle latitude at the moment of {@link #bestConfidence}. */
    public double latitude;
    /** Vehicle longitude at the moment of {@link #bestConfidence}. */
    public double longitude;
    /** Bounding box at the moment of {@link #bestConfidence}, normalized [x1,y1,x2,y2]. */
    public float[] bestBoundingBox;

    /** ISO-8601 UTC of {@link #firstTimestamp}, for human reading. */
    public String firstSeen;

    public SignSighting() {
        // Default constructor for Gson
    }

    /** Duration the sign stayed in view, in milliseconds. */
    public long durationMs() {
        return Math.max(0L, lastTimestamp - firstTimestamp);
    }

    static String formatIso8601(long epochMs) {
        SimpleDateFormat fmt = new SimpleDateFormat(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        return fmt.format(new Date(epochMs));
    }

    @NonNull
    @Override
    public String toString() {
        return "SignSighting{" + signType + " x" + frameCount
                + " conf=" + bestConfidence + " @(" + latitude + "," + longitude + ")}";
    }
}
