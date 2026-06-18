package com.example.vianovaandroid.detection;

import android.graphics.RectF;

import androidx.annotation.NonNull;

/**
 * Immutable result of a single object detection from {@link YoloDetector}.
 *
 * <p>Bounding box coordinates are stored normalized to the source frame
 * (0.0-1.0 on each axis) so the same Detection can be projected onto any
 * canvas size - the on-screen overlay, a captured JPEG, or a video frame.
 */
public final class Detection {

    /** Bounding box in normalized coordinates relative to the source frame. */
    public final RectF boundingBox;

    /** Class index from the model output (0..numClasses-1). */
    public final int classId;

    /** Human-readable class name from {@code classes.txt}. */
    public final String className;

    /** Confidence score in [0, 1]. */
    public final float confidence;

    /** Frame timestamp in milliseconds since epoch (used to align with GPS). */
    public final long timestamp;

    /** GPS latitude at the moment of detection (may be 0 if unknown). */
    public final double latitude;

    /** GPS longitude at the moment of detection (may be 0 if unknown). */
    public final double longitude;

    public Detection(@NonNull RectF boundingBox,
                     int classId,
                     @NonNull String className,
                     float confidence,
                     long timestamp,
                     double latitude,
                     double longitude) {
        this.boundingBox = boundingBox;
        this.classId = classId;
        this.className = className;
        this.confidence = confidence;
        this.timestamp = timestamp;
        this.latitude = latitude;
        this.longitude = longitude;
    }

    /**
     * Project the normalized bounding box into a target canvas (View, Bitmap, video frame).
     *
     * @param viewWidth  width of the target canvas in pixels
     * @param viewHeight height of the target canvas in pixels
     * @return a new {@link RectF} with screen-space coordinates
     */
    @NonNull
    public RectF getScreenBox(int viewWidth, int viewHeight) {
        return new RectF(
                boundingBox.left * viewWidth,
                boundingBox.top * viewHeight,
                boundingBox.right * viewWidth,
                boundingBox.bottom * viewHeight
        );
    }

    /**
     * Project into the supplied {@link RectF} to avoid allocating a new one in hot paths
     * (called every onDraw frame).
     */
    public void projectInto(@NonNull RectF out, int viewWidth, int viewHeight) {
        out.set(
                boundingBox.left * viewWidth,
                boundingBox.top * viewHeight,
                boundingBox.right * viewWidth,
                boundingBox.bottom * viewHeight
        );
    }

    @NonNull
    @Override
    public String toString() {
        return String.format(
                "Detection{class=%s(%d) conf=%.2f box=[%.3f,%.3f,%.3f,%.3f]}",
                className, classId, confidence,
                boundingBox.left, boundingBox.top,
                boundingBox.right, boundingBox.bottom);
    }
}
