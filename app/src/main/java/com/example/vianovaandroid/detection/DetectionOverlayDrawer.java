package com.example.vianovaandroid.detection;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.Typeface;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Locale;

/**
 * Shared bounding-box + label rendering used by:
 * <ul>
 *   <li>{@code DetectionOverlayView} (live preview overlay)</li>
 *   <li>{@code ActiveSurveyFragment.drawDetectionsOnBitmap} (image capture)</li>
 *   <li>{@code VideoOverlayProcessor} (post-survey video overlay bake-in)</li>
 * </ul>
 *
 * <p>Keeping the drawing in one place guarantees boxes look identical across
 * the live view, saved JPEGs, and the rendered MP4 - same colors, same label
 * format, same stroke scaling.
 *
 * <p>All inputs are immutable / read-only; the only mutation is on the supplied
 * {@link Canvas}. Safe to call from any thread, but a given canvas/bitmap must
 * not be shared concurrently.
 */
public final class DetectionOverlayDrawer {

    /** High-contrast palette - kept in sync with DetectionOverlayView. */
    private static final int[] CLASS_COLORS = new int[]{
            0xFF00E676, 0xFFFFEA00, 0xFF00B0FF, 0xFFFF6E40, 0xFFE040FB,
            0xFF76FF03, 0xFFFF1744, 0xFFFFAB00, 0xFF18FFFF, 0xFFB388FF
    };

    /** Stroke width as a fraction of min(width, height). */
    private static final float STROKE_FRACTION = 0.005f;
    /** Text size as a fraction of min(width, height). */
    private static final float TEXT_FRACTION = 0.025f;
    /** Minimum stroke width in pixels regardless of image size. */
    private static final float MIN_STROKE_PX = 2f;
    /** Minimum text size in pixels regardless of image size. */
    private static final float MIN_TEXT_PX = 20f;

    private DetectionOverlayDrawer() {}

    /** Map class ID to one of the palette colors. Negative IDs map to index 0. */
    public static int colorForClassId(int classId) {
        if (classId < 0) return CLASS_COLORS[0];
        return CLASS_COLORS[classId % CLASS_COLORS.length];
    }

    /**
     * Draw all detections onto a copy of {@code src} and return the annotated
     * bitmap. If {@code detections} is empty the original bitmap is returned
     * unchanged - caller should not assume the result is always a new object.
     *
     * @param src                source bitmap (not mutated)
     * @param detections         list of detections with normalized boxes [0,1]
     * @param showConfidence     append "%d%%" to the label when true
     */
    @NonNull
    public static Bitmap drawOnBitmap(@NonNull Bitmap src,
                                      @NonNull List<Detection> detections,
                                      boolean showConfidence) {
        if (detections.isEmpty()) return src;
        Bitmap result = src.copy(Bitmap.Config.ARGB_8888, true);
        Canvas canvas = new Canvas(result);
        drawOnCanvas(canvas, detections, result.getWidth(), result.getHeight(), showConfidence);
        return result;
    }

    /**
     * Draw all detections onto the supplied {@link Canvas}, sized for an
     * image of {@code width} x {@code height} pixels. The canvas is NOT
     * cleared before drawing - useful when compositing onto a transparent
     * layer that will be alpha-blended over video frames.
     */
    public static void drawOnCanvas(@NonNull Canvas canvas,
                                    @NonNull List<Detection> detections,
                                    int width,
                                    int height,
                                    boolean showConfidence) {
        if (detections.isEmpty()) return;
        final float strokeWidth = Math.max(MIN_STROKE_PX,
                Math.min(width, height) * STROKE_FRACTION);
        final float textSize = Math.max(MIN_TEXT_PX,
                Math.min(width, height) * TEXT_FRACTION);

        Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        boxPaint.setStyle(Paint.Style.STROKE);
        boxPaint.setStrokeWidth(strokeWidth);

        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setStyle(Paint.Style.FILL);

        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(Color.BLACK);
        textPaint.setTextSize(textSize);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);

        RectF screen = new RectF();
        for (Detection det : detections) {
            int color = colorForClassId(det.classId);
            boxPaint.setColor(color);
            bgPaint.setColor(color);

            det.projectInto(screen, width, height);
            canvas.drawRect(screen, boxPaint);

            String label = showConfidence
                    ? String.format(Locale.US, "%s %.0f%%",
                            det.className, det.confidence * 100f)
                    : det.className;
            float textW = textPaint.measureText(label);
            float pad = textSize * 0.3f;
            float labelTop = Math.max(0f, screen.top - textSize - pad * 2f);
            canvas.drawRect(screen.left, labelTop,
                    screen.left + textW + pad * 2f,
                    labelTop + textSize + pad * 2f, bgPaint);
            canvas.drawText(label, screen.left + pad,
                    labelTop + textSize + pad - 2f, textPaint);
        }
    }

    /**
     * Draw detections onto a transparent ARGB bitmap of the given size. The
     * resulting bitmap is suitable for uploading as a GL texture and
     * alpha-blending over a video frame.
     *
     * <p>Pre-existing pixels on a reused bitmap are cleared first.
     *
     * @param out             pre-allocated bitmap (must be ARGB_8888 and mutable)
     * @param detections      detections to draw
     * @param showConfidence  whether to render confidence percentage on labels
     */
    public static void drawOntoTransparent(@NonNull Bitmap out,
                                           @NonNull List<Detection> detections,
                                           boolean showConfidence) {
        Canvas canvas = new Canvas(out);
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        if (detections.isEmpty()) return;
        drawOnCanvas(canvas, detections, out.getWidth(), out.getHeight(), showConfidence);
    }
}
