package com.example.vianovaandroid.video;

import android.graphics.RectF;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.vianovaandroid.detection.Detection;
import com.example.vianovaandroid.detection.DetectionMetadata;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Maps absolute (epoch-ms) detection timestamps onto video-relative frame
 * times so the overlay processor can answer "what detections were visible
 * at this video frame?".
 *
 * <p>Detections from the live analyzer are grouped by their {@code timestamp}
 * field (one timestamp = one inference frame, regardless of how many boxes
 * it produced). At lookup time we find the most recent group whose timestamp
 * is at or just before the requested video time, and return those boxes if
 * they fall within the configured "hold" window. Outside that window, we
 * return an empty list - this mirrors the live preview where stale boxes
 * disappear when the analyzer falls behind.
 *
 * <p>Detections persisted to {@code detections.json} are {@link DetectionMetadata}
 * (with normalized bounding boxes), but the on-screen drawer operates on
 * {@link Detection}. We rehydrate to {@link Detection} once, up front.
 */
public class DetectionTimeline {

    /** How long a single detection group is treated as "current" after its timestamp.
     * 1500 ms gives ~45 frames at 30 fps, ensuring boxes remain visible across typical
     * inter-frame gaps even when the analyzer runs slower than the camera frame rate. */
    private static final long DEFAULT_HOLD_MS = 1500L;

    /** Tolerate detections that arrive slightly AFTER the frame they describe. */
    private static final long FUTURE_TOLERANCE_MS = 80L;

    /** One frame's worth of detections, sharing the same source-frame timestamp. */
    public static final class Group {
        public final long timestamp;
        @NonNull public final List<Detection> detections;

        Group(long timestamp, @NonNull List<Detection> detections) {
            this.timestamp = timestamp;
            this.detections = detections;
        }
    }

    /** Sorted by timestamp ascending. */
    @NonNull private final List<Group> groups;
    private final long holdMs;

    private DetectionTimeline(@NonNull List<Group> groups, long holdMs) {
        this.groups = groups;
        this.holdMs = holdMs;
    }

    /**
     * Build a timeline from the persisted detection log. {@code metadataList}
     * is the list parsed from {@code detections.json}; order is preserved
     * but groups are re-sorted by timestamp so out-of-order writes are
     * handled gracefully.
     */
    @NonNull
    public static DetectionTimeline build(@NonNull List<DetectionMetadata> metadataList) {
        return build(metadataList, DEFAULT_HOLD_MS);
    }

    @NonNull
    public static DetectionTimeline build(@NonNull List<DetectionMetadata> metadataList,
                                          long holdMs) {
        // Group by timestamp first.
        java.util.TreeMap<Long, List<DetectionMetadata>> byTs = new java.util.TreeMap<>();
        for (DetectionMetadata m : metadataList) {
            if (m == null) continue;
            List<DetectionMetadata> list = byTs.get(m.timestamp);
            if (list == null) {
                list = new ArrayList<>(4);
                byTs.put(m.timestamp, list);
            }
            list.add(m);
        }

        // Materialize into Group objects with rehydrated Detection instances.
        List<Group> result = new ArrayList<>(byTs.size());
        for (java.util.Map.Entry<Long, List<DetectionMetadata>> e : byTs.entrySet()) {
            List<DetectionMetadata> raw = e.getValue();
            List<Detection> dets = new ArrayList<>(raw.size());
            for (DetectionMetadata m : raw) {
                dets.add(toDetection(m));
            }
            result.add(new Group(e.getKey(), Collections.unmodifiableList(dets)));
        }
        return new DetectionTimeline(Collections.unmodifiableList(result), holdMs);
    }

    /** Number of distinct frame-groups in the timeline. */
    public int groupCount() {
        return groups.size();
    }

    public boolean isEmpty() {
        return groups.isEmpty();
    }

    /**
     * Return the detections that were "on screen" at the given absolute epoch
     * millisecond timestamp, or an empty list if none.
     *
     * <p>Selection rule: the most recent group with
     * {@code timestamp <= queryMs + FUTURE_TOLERANCE_MS}, kept active for
     * {@link #holdMs} after its timestamp. Outside that window we return
     * empty so boxes don't linger on frames that have moved on.
     */
    @NonNull
    public List<Detection> detectionsAt(long queryMs) {
        if (groups.isEmpty()) return Collections.emptyList();
        int idx = findFloor(queryMs + FUTURE_TOLERANCE_MS);
        if (idx < 0) return Collections.emptyList();
        Group g = groups.get(idx);
        if (queryMs - g.timestamp > holdMs) return Collections.emptyList();
        return g.detections;
    }

    /** Binary search for largest index with groups[i].timestamp <= target. */
    private int findFloor(long target) {
        int lo = 0, hi = groups.size() - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (groups.get(mid).timestamp <= target) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans;
    }

    /** Reconstruct an immutable {@link Detection} from its serialized form. */
    @NonNull
    private static Detection toDetection(@NonNull DetectionMetadata m) {
        float[] b = m.boundingBox;
        RectF box = (b != null && b.length == 4)
                ? new RectF(b[0], b[1], b[2], b[3])
                : new RectF(0f, 0f, 0f, 0f);
        return new Detection(box,
                m.classId,
                m.signType != null ? m.signType : "Class " + m.classId,
                m.confidence,
                m.timestamp,
                m.latitude,
                m.longitude);
    }

    /**
     * Try to derive the video's wall-clock start time from its filename
     * ({@code video_<epochMs>.mp4} pattern set by the recorder). Returns
     * the file's lastModified() time as a fallback if the pattern doesn't
     * match.
     *
     * <p>The {@code _overlay} suffix written by {@link
     * com.example.vianovaandroid.worker.VideoOverlayWorker} is stripped before
     * parsing so that both {@code video_<ts>.mp4} and {@code video_<ts>_overlay.mp4}
     * resolve to the same start timestamp.
     */
    public static long parseVideoStartMs(@NonNull java.io.File videoFile) {
        String name = videoFile.getName();
        int prefix = name.indexOf("video_");
        int dot = name.lastIndexOf('.');
        if (prefix == 0 && dot > "video_".length()) {
            try {
                String stem = name.substring("video_".length(), dot)
                        .replace("_overlay", "");
                return Long.parseLong(stem);
            } catch (NumberFormatException ignored) {
                // Fall through to lastModified() fallback.
            }
        }
        return videoFile.lastModified();
    }

    @Nullable
    public Long firstTimestamp() {
        return groups.isEmpty() ? null : groups.get(0).timestamp;
    }

    @Nullable
    public Long lastTimestamp() {
        return groups.isEmpty() ? null : groups.get(groups.size() - 1).timestamp;
    }
}
