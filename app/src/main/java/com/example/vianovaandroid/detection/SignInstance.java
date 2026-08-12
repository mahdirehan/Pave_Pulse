package com.example.vianovaandroid.detection;

import androidx.annotation.NonNull;

/**
 * One unique physical road sign - a row in the survey's sign inventory
 * ({@code signs.json}).
 *
 * <p>Built at finalize time by merging every {@link SignSighting} of the same
 * class that falls within the merge radius, regardless of when it was seen. A
 * sign passed twice (outbound and return) therefore produces one instance with
 * {@code sightingCount == 2}, not two rows.
 *
 * <p>{@link #latitude}/{@link #longitude} are the <b>vehicle's</b> position at
 * peak confidence, not the sign's roadside position - adequate for an inventory,
 * and honest about what a single-camera survey can know.
 */
public class SignInstance {

    public String surveyId;
    /** Sequential id within the survey, 1-based. Stable for a given signs.json. */
    public int signId;
    public int classId;
    /** Class name from {@code classes.txt}. */
    public String signType;

    /** How many separate passes/sightings were merged into this sign. */
    public int sightingCount;
    /** Total analyzed frames across all merged sightings. */
    public int totalFrameCount;

    /** Highest confidence across all merged sightings. */
    public float bestConfidence;
    /** Vehicle latitude at peak confidence. */
    public double latitude;
    /** Vehicle longitude at peak confidence. */
    public double longitude;

    /** Earliest {@code firstTimestamp} across merged sightings. */
    public long firstTimestamp;
    /** Latest {@code lastTimestamp} across merged sightings. */
    public long lastTimestamp;
    /** ISO-8601 UTC of {@link #firstTimestamp}. */
    public String firstSeen;

    public SignInstance() {
        // Default constructor for Gson
    }

    /** Seed a new instance from the first sighting that did not match an existing one. */
    @NonNull
    static SignInstance fromSighting(@NonNull SignSighting s, int signId) {
        SignInstance inst = new SignInstance();
        inst.surveyId = s.surveyId;
        inst.signId = signId;
        inst.classId = s.classId;
        inst.signType = s.signType;
        inst.sightingCount = 1;
        inst.totalFrameCount = s.frameCount;
        inst.bestConfidence = s.bestConfidence;
        inst.latitude = s.latitude;
        inst.longitude = s.longitude;
        inst.firstTimestamp = s.firstTimestamp;
        inst.lastTimestamp = s.lastTimestamp;
        inst.firstSeen = s.firstSeen;
        return inst;
    }

    /**
     * Fold another sighting of the same physical sign into this instance.
     * Position follows the highest confidence seen so far.
     */
    void merge(@NonNull SignSighting s) {
        sightingCount++;
        totalFrameCount += s.frameCount;
        if (s.bestConfidence > bestConfidence) {
            bestConfidence = s.bestConfidence;
            latitude = s.latitude;
            longitude = s.longitude;
        }
        if (s.firstTimestamp < firstTimestamp) {
            firstTimestamp = s.firstTimestamp;
            firstSeen = s.firstSeen;
        }
        if (s.lastTimestamp > lastTimestamp) {
            lastTimestamp = s.lastTimestamp;
        }
    }

    @NonNull
    @Override
    public String toString() {
        return "SignInstance{#" + signId + " " + signType
                + " passes=" + sightingCount + " frames=" + totalFrameCount + "}";
    }
}
