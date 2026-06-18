package com.example.vianovaandroid.detection;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import java.util.List;

/**
 * Standalone benchmark for {@link YoloDetector}. Useful for verifying
 * inference latency on a target device before shipping. Not wired into the
 * main UI - call from a debug menu or run from instrumented tests.
 *
 * <p>Reports:
 * <ul>
 *   <li>Active backend (GPU / NNAPI / CPU)</li>
 *   <li>Cold-start inference time (first frame, includes JIT/warm-up)</li>
 *   <li>Steady-state mean and 95th percentile latency over N frames</li>
 *   <li>Detection count on a fixed synthetic test bitmap</li>
 * </ul>
 *
 * <p>Sample usage from a debug Activity:
 * <pre>{@code
 * new Thread(() -> {
 *     try (YoloDetector det = new YoloDetector(context)) {
 *         DetectionBenchmark.Result r = DetectionBenchmark.run(det, 100);
 *         Log.i("Bench", r.toString());
 *     } catch (IOException e) { ... }
 * }).start();
 * }</pre>
 */
public final class DetectionBenchmark {

    private static final String TAG = "DetectionBenchmark";

    private DetectionBenchmark() {}

    /** Run a synthetic benchmark on the supplied detector. */
    @WorkerThread
    @NonNull
    public static Result run(@NonNull YoloDetector detector, int iterations) {
        if (iterations < 5) iterations = 5;

        Bitmap test = makeTestBitmap(640, 480);
        try {
            // Cold-start: first call typically includes interpreter warm-up.
            long coldStart = System.currentTimeMillis();
            List<Detection> initial = detector.detect(test, 0, 0);
            long coldMs = System.currentTimeMillis() - coldStart;

            long[] timings = new long[iterations];
            int totalDetections = 0;
            for (int i = 0; i < iterations; i++) {
                long start = System.currentTimeMillis();
                List<Detection> result = detector.detect(test, 0, 0);
                timings[i] = System.currentTimeMillis() - start;
                totalDetections += result.size();
            }

            // Compute mean and p95.
            long sum = 0;
            for (long t : timings) sum += t;
            double mean = sum / (double) iterations;

            long[] sorted = timings.clone();
            java.util.Arrays.sort(sorted);
            int p95Index = (int) Math.floor(0.95 * iterations);
            long p95 = sorted[Math.min(p95Index, iterations - 1)];
            long min = sorted[0];
            long max = sorted[iterations - 1];

            Result r = new Result(
                    detector.getActiveBackend(),
                    iterations,
                    coldMs,
                    mean,
                    p95,
                    min,
                    max,
                    totalDetections,
                    initial.size(),
                    Build.MODEL,
                    Build.VERSION.SDK_INT
            );
            Log.i(TAG, r.toString());
            return r;
        } finally {
            if (!test.isRecycled()) test.recycle();
        }
    }

    /**
     * Render a deterministic synthetic image with some shapes so the model has
     * something non-trivial to look at without needing a real photo on disk.
     */
    @NonNull
    private static Bitmap makeTestBitmap(int width, int height) {
        Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(Color.LTGRAY);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.RED);
        c.drawCircle(width * 0.3f, height * 0.4f, Math.min(width, height) * 0.12f, p);
        p.setColor(Color.BLUE);
        c.drawRect(width * 0.55f, height * 0.3f, width * 0.85f, height * 0.7f, p);
        return bmp;
    }

    /** Immutable benchmark result for logging or assertions. */
    public static final class Result {
        public final YoloDetector.Backend backend;
        public final int iterations;
        public final long coldStartMs;
        public final double meanMs;
        public final long p95Ms;
        public final long minMs;
        public final long maxMs;
        public final int totalDetections;
        public final int firstFrameDetections;
        public final String deviceModel;
        public final int sdkInt;

        public Result(YoloDetector.Backend backend, int iterations, long coldStartMs,
                      double meanMs, long p95Ms, long minMs, long maxMs,
                      int totalDetections, int firstFrameDetections,
                      String deviceModel, int sdkInt) {
            this.backend = backend;
            this.iterations = iterations;
            this.coldStartMs = coldStartMs;
            this.meanMs = meanMs;
            this.p95Ms = p95Ms;
            this.minMs = minMs;
            this.maxMs = maxMs;
            this.totalDetections = totalDetections;
            this.firstFrameDetections = firstFrameDetections;
            this.deviceModel = deviceModel;
            this.sdkInt = sdkInt;
        }

        @NonNull
        @Override
        public String toString() {
            return String.format(
                    java.util.Locale.US,
                    "Bench[%s, sdk=%d, backend=%s] cold=%dms, mean=%.1fms, p95=%dms, "
                            + "min=%dms, max=%dms, n=%d, dets=%d (first=%d)",
                    deviceModel, sdkInt, backend, coldStartMs, meanMs, p95Ms,
                    minMs, maxMs, iterations, totalDetections, firstFrameDetections);
        }
    }
}
