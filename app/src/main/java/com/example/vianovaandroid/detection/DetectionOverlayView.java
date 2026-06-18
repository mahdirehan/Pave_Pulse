package com.example.vianovaandroid.detection;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Transparent overlay that paints {@link Detection} bounding boxes + labels
 * on top of the camera preview. Sits between {@code PreviewView} and the HUD
 * in {@code fragment_active_survey.xml}.
 *
 * <p>Designed for outdoor field-survey use:
 * <ul>
 *   <li>Bright lime stroke + black text on yellow chip = readable in sunlight</li>
 *   <li>Hardware-accelerated Canvas (default for {@link View} on API 14+)</li>
 *   <li>Throttled to ~15 FPS to avoid wasting GPU cycles on identical frames</li>
 *   <li>Per-class color hash so different sign types are visually distinct</li>
 *   <li>Reusable {@link RectF} avoids allocations in the hot {@code onDraw} path</li>
 *   <li>Accessibility: live-region {@code contentDescription} announces detections</li>
 * </ul>
 */
public class DetectionOverlayView extends View {

    /** Minimum gap between two invalidates - 66ms ~= 15 FPS overlay refresh. */
    private static final long MIN_REFRESH_INTERVAL_MS = 66L;

    private static final float STROKE_WIDTH_DP = 3f;
    private static final float LABEL_TEXT_SIZE_SP = 14f;
    private static final float LABEL_PADDING_DP = 4f;

    /** Distinct, high-contrast colors picked for outdoor visibility. */
    private static final int[] CLASS_COLORS = new int[]{
            0xFF00E676, // bright green
            0xFFFFEA00, // yellow
            0xFF00B0FF, // sky blue
            0xFFFF6E40, // coral
            0xFFE040FB, // magenta
            0xFF76FF03, // lime
            0xFFFF1744, // red (use for STOP, NO ENTRY etc)
            0xFFFFAB00, // amber
            0xFF18FFFF, // cyan
            0xFFB388FF, // light purple
    };

    private final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF reusableScreenBox = new RectF();
    private final RectF reusableLabelBg = new RectF();

    private List<Detection> detections = Collections.emptyList();
    private boolean showConfidence = false;
    private long lastDrawRequestMs = 0L;
    private float labelTextSizePx;
    private float labelPaddingPx;

    public DetectionOverlayView(@NonNull Context context) {
        super(context);
        init(context);
    }

    public DetectionOverlayView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public DetectionOverlayView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(@NonNull Context ctx) {
        float density = ctx.getResources().getDisplayMetrics().density;
        float scaledDensity = ctx.getResources().getDisplayMetrics().scaledDensity;
        labelTextSizePx = LABEL_TEXT_SIZE_SP * scaledDensity;
        labelPaddingPx = LABEL_PADDING_DP * density;

        boxPaint.setStyle(Paint.Style.STROKE);
        boxPaint.setStrokeWidth(STROKE_WIDTH_DP * density);
        boxPaint.setColor(CLASS_COLORS[0]);

        labelTextPaint.setColor(Color.BLACK);
        labelTextPaint.setTextSize(labelTextSizePx);
        labelTextPaint.setTypeface(Typeface.DEFAULT_BOLD);

        labelBgPaint.setStyle(Paint.Style.FILL);

        // Don't draw anything until we have detections - keeps GPU idle.
        setWillNotDraw(false);
        setContentDescription("Road sign detections overlay");
    }

    /**
     * Replace the current detection set and request a redraw.
     *
     * <p>Throttles invalidate calls to {@link #MIN_REFRESH_INTERVAL_MS} so
     * that high-frequency {@code ImageAnalysis} callbacks don't spam the UI
     * thread when detections haven't visibly changed.
     */
    public void setDetections(@Nullable List<Detection> newDetections) {
        this.detections = (newDetections != null) ? newDetections : Collections.emptyList();

        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastDrawRequestMs < MIN_REFRESH_INTERVAL_MS) {
            // Still update content description, but skip the redraw.
            announceForAccessibilityIfChanged();
            return;
        }
        lastDrawRequestMs = now;
        announceForAccessibilityIfChanged();
        invalidate();
    }

    /** Whether to append "confidence%" to each label. */
    public void setShowConfidence(boolean show) {
        if (this.showConfidence != show) {
            this.showConfidence = show;
            invalidate();
        }
    }

    public void clear() {
        if (!detections.isEmpty()) {
            detections = Collections.emptyList();
            invalidate();
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (detections.isEmpty()) return;

        final int w = getWidth();
        final int h = getHeight();
        if (w == 0 || h == 0) return;

        for (Detection det : detections) {
            int color = colorForClass(det.classId);
            boxPaint.setColor(color);
            labelBgPaint.setColor(color);

            // Project once into the reusable rect.
            det.projectInto(reusableScreenBox, w, h);
            canvas.drawRect(reusableScreenBox, boxPaint);

            // Build label text.
            String label = showConfidence
                    ? String.format(Locale.US, "%s %.0f%%",
                            det.className, det.confidence * 100f)
                    : det.className;

            float textWidth = labelTextPaint.measureText(label);
            float labelHeight = labelTextSizePx + labelPaddingPx * 2f;

            // Place label above the box, but flip below if it would clip the top.
            float labelTop = reusableScreenBox.top - labelHeight;
            if (labelTop < 0) labelTop = reusableScreenBox.top;

            reusableLabelBg.set(
                    reusableScreenBox.left,
                    labelTop,
                    reusableScreenBox.left + textWidth + labelPaddingPx * 2f,
                    labelTop + labelHeight
            );
            canvas.drawRect(reusableLabelBg, labelBgPaint);

            float textX = reusableScreenBox.left + labelPaddingPx;
            float textY = labelTop + labelPaddingPx + labelTextSizePx - 2f;
            canvas.drawText(label, textX, textY, labelTextPaint);
        }
    }

    private int colorForClass(int classId) {
        if (classId < 0) return CLASS_COLORS[0];
        return CLASS_COLORS[classId % CLASS_COLORS.length];
    }

    // ==================== Accessibility ====================

    private CharSequence lastAnnouncedDescription = "";

    private void announceForAccessibilityIfChanged() {
        CharSequence desc = buildDescription();
        if (!desc.equals(lastAnnouncedDescription)) {
            lastAnnouncedDescription = desc;
            setContentDescription(desc);
        }
    }

    @NonNull
    private CharSequence buildDescription() {
        if (detections.isEmpty()) {
            return "No road signs detected";
        }
        int n = detections.size();
        StringBuilder sb = new StringBuilder();
        sb.append(n).append(n == 1 ? " road sign detected: " : " road signs detected: ");
        int show = Math.min(3, n);
        for (int i = 0; i < show; i++) {
            if (i > 0) sb.append(", ");
            sb.append(detections.get(i).className);
        }
        if (n > show) sb.append(" and ").append(n - show).append(" more");
        return sb.toString();
    }
}
