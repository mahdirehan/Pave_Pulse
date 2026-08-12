package com.example.vianovaandroid.detection;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Collapses the live per-frame detection stream into {@link SignSighting}s - one
 * per continuous look at a physical road sign.
 *
 * <p><b>Why this exists:</b> the analyzer produces detections at 5-30 fps and, before
 * this class, all of them were discarded except the handful that happened to be
 * cached when a still was captured. A sign between two capture points was never
 * recorded at all. This tracker consumes every analyzed frame, so the inventory
 * no longer depends on image capture being enabled.
 *
 * <p><b>Association:</b> a detection joins an open sighting when it shares a class
 * id, the vehicle has not moved more than {@code radiusM} since that sighting was
 * last seen, the sighting was seen within {@code gapMs}, and their bounding boxes
 * are close in image space. Image-space proximity is the discriminator that
 * matters: every detection in a frame carries the same vehicle GPS, so position
 * alone cannot separate two same-class signs visible at once.
 *
 * <p><b>Noise filter:</b> a closed sighting is emitted only if it was seen in at
 * least {@code minFrames} frames. A real sign passed at speed appears in many
 * consecutive frames; a one-frame false positive from a billboard or shadow does
 * not. This is what makes it safe to lower the detector's confidence threshold.
 *
 * <p><b>Threading:</b> all methods are synchronized. {@link #update} is called from
 * the detection executor; {@link #flush} may be called from the service's main or
 * background thread on pause/stop.
 */
public class SignTracker {

    private static final String TAG = "SignTracker";

    /** A sighting ends when no matching detection arrives for this long. */
    public static final long DEFAULT_GAP_MS = 2000L;
    /** Vehicle travel that still counts as looking at the same sign. */
    public static final double DEFAULT_RADIUS_M = 25.0;
    /** Frames required before a sighting is believed. */
    public static final int DEFAULT_MIN_FRAMES = 3;
    /**
     * Max distance between normalized box centres for a detection to join an open
     * sighting. Generous, because a sign sweeps across the frame as you approach,
     * but tight enough to separate two signs visible at once.
     */
    private static final float MAX_BOX_CENTER_DISTANCE = 0.35f;

    /** Safety cap so a pathological run cannot grow unbounded. */
    private static final int MAX_OPEN_SIGHTINGS = 64;

    /** Receives sightings as they close. Implementations must not block. */
    public interface SightingListener {
        void onSightingClosed(@NonNull SignSighting sighting);
    }

    /** Working state for a sighting still in view. */
    private static final class OpenSighting {
        final SignSighting data = new SignSighting();
        double lastLatitude;
        double lastLongitude;
        float lastCenterX;
        float lastCenterY;
        boolean matchedThisFrame;
    }

    private final String surveyId;
    private final long gapMs;
    private final double radiusM;
    private final int minFrames;

    private final List<OpenSighting> open = new ArrayList<>();
    @Nullable private SightingListener listener;

    /** Closed, accepted sightings - kept only to maintain the live unique count. */
    private final List<SignSighting> accepted = new ArrayList<>();
    private long nextSightingId = 1L;
    private int uniqueSignCount = 0;
    private int discardedSightings = 0;

    public SignTracker(@NonNull String surveyId) {
        this(surveyId, DEFAULT_GAP_MS, DEFAULT_RADIUS_M, DEFAULT_MIN_FRAMES);
    }

    public SignTracker(@NonNull String surveyId, long gapMs, double radiusM, int minFrames) {
        this.surveyId = surveyId;
        this.gapMs = gapMs;
        this.radiusM = radiusM;
        this.minFrames = Math.max(1, minFrames);
    }

    public synchronized void setSightingListener(@Nullable SightingListener l) {
        this.listener = l;
    }

    /**
     * Feed one analyzed frame.
     *
     * <p>Call on every analyzed frame, including frames with no detections - the
     * empty call is what lets sightings time out and close promptly.
     *
     * @param detections detections from this frame (may be empty)
     * @param latitude   vehicle latitude at this frame
     * @param longitude  vehicle longitude at this frame
     * @param nowMs      frame timestamp, epoch ms
     */
    public synchronized void update(@NonNull List<Detection> detections,
                                    double latitude, double longitude,
                                    long nowMs) {
        for (OpenSighting o : open) {
            o.matchedThisFrame = false;
        }

        for (Detection det : detections) {
            OpenSighting match = findMatch(det, latitude, longitude, nowMs);
            if (match != null) {
                accumulate(match, det, latitude, longitude, nowMs);
            } else if (open.size() < MAX_OPEN_SIGHTINGS) {
                openSighting(det, latitude, longitude, nowMs);
            }
        }

        closeStale(nowMs);
    }

    /**
     * Close every open sighting - survey stopped, paused, or detector shutting down.
     * Sightings still below {@code minFrames} are discarded, same as a normal close.
     */
    public synchronized void flush() {
        for (Iterator<OpenSighting> it = open.iterator(); it.hasNext(); ) {
            emit(it.next());
            it.remove();
        }
    }

    /**
     * Unique physical signs confirmed so far, using the same merge rule that builds
     * {@code signs.json}. Drives the HUD; the file written at finalize is the
     * authoritative version.
     */
    public synchronized int getUniqueSignCount() {
        return uniqueSignCount;
    }

    /** Sightings rejected for falling below the frame threshold. Diagnostic. */
    public synchronized int getDiscardedSightingCount() {
        return discardedSightings;
    }

    // ==================== Internals ====================

    /**
     * Best open sighting for this detection, or null to start a new one. Candidates
     * must match on class, be recent, be within the travel radius, and not already
     * have absorbed a detection this frame; among those, the closest box wins.
     */
    @Nullable
    private OpenSighting findMatch(@NonNull Detection det,
                                   double latitude, double longitude, long nowMs) {
        float cx = det.boundingBox.centerX();
        float cy = det.boundingBox.centerY();

        OpenSighting best = null;
        float bestDistance = MAX_BOX_CENTER_DISTANCE;

        for (OpenSighting o : open) {
            if (o.matchedThisFrame) continue;
            if (o.data.classId != det.classId) continue;
            if (nowMs - o.data.lastTimestamp > gapMs) continue;
            if (SignInventory.distanceMeters(o.lastLatitude, o.lastLongitude,
                    latitude, longitude) > radiusM) {
                continue;
            }
            float dx = cx - o.lastCenterX;
            float dy = cy - o.lastCenterY;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d < bestDistance) {
                bestDistance = d;
                best = o;
            }
        }
        return best;
    }

    private void openSighting(@NonNull Detection det,
                              double latitude, double longitude, long nowMs) {
        OpenSighting o = new OpenSighting();
        o.data.surveyId = surveyId;
        o.data.classId = det.classId;
        o.data.signType = det.className;
        o.data.firstTimestamp = nowMs;
        o.data.lastTimestamp = nowMs;
        o.data.frameCount = 1;
        o.data.bestConfidence = det.confidence;
        o.data.latitude = latitude;
        o.data.longitude = longitude;
        o.data.bestBoundingBox = boxOf(det);
        o.data.firstSeen = SignSighting.formatIso8601(nowMs);
        o.lastLatitude = latitude;
        o.lastLongitude = longitude;
        o.lastCenterX = det.boundingBox.centerX();
        o.lastCenterY = det.boundingBox.centerY();
        o.matchedThisFrame = true;
        open.add(o);
    }

    private void accumulate(@NonNull OpenSighting o, @NonNull Detection det,
                            double latitude, double longitude, long nowMs) {
        o.data.lastTimestamp = nowMs;
        o.data.frameCount++;
        // Position follows peak confidence: that frame is the closest look we got.
        if (det.confidence > o.data.bestConfidence) {
            o.data.bestConfidence = det.confidence;
            o.data.latitude = latitude;
            o.data.longitude = longitude;
            o.data.bestBoundingBox = boxOf(det);
        }
        o.lastLatitude = latitude;
        o.lastLongitude = longitude;
        o.lastCenterX = det.boundingBox.centerX();
        o.lastCenterY = det.boundingBox.centerY();
        o.matchedThisFrame = true;
    }

    private void closeStale(long nowMs) {
        for (Iterator<OpenSighting> it = open.iterator(); it.hasNext(); ) {
            OpenSighting o = it.next();
            if (nowMs - o.data.lastTimestamp > gapMs) {
                emit(o);
                it.remove();
            }
        }
    }

    /** Apply the frame threshold, assign an id, notify, and update the live count. */
    private void emit(@NonNull OpenSighting o) {
        if (o.data.frameCount < minFrames) {
            discardedSightings++;
            return;
        }
        o.data.sightingId = nextSightingId++;
        accepted.add(o.data);
        uniqueSignCount = SignInventory.merge(accepted, radiusM).size();

        SightingListener l = listener;
        if (l != null) {
            try {
                l.onSightingClosed(o.data);
            } catch (Throwable t) {
                Log.e(TAG, "Sighting listener threw", t);
            }
        }
    }

    private static float[] boxOf(@NonNull Detection det) {
        return new float[]{
                det.boundingBox.left,
                det.boundingBox.top,
                det.boundingBox.right,
                det.boundingBox.bottom
        };
    }
}
