package com.example.vianovaandroid.detection;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import org.tensorflow.lite.DataType;
import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.Tensor;
import org.tensorflow.lite.gpu.CompatibilityList;
import org.tensorflow.lite.gpu.GpuDelegate;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * TFLite-backed YOLOv8 inference engine for UAE road sign detection.
 *
 * <p>Loads the model from {@code assets/models/road_signs.tflite} and the class
 * list from {@code assets/models/classes.txt}. Runs synchronous inference on
 * the calling thread - intended to be called from a background Executor (e.g.
 * the CameraX {@code ImageAnalysis} executor), never the main thread.
 *
 * <p><b>Acceleration tiers:</b> GPU delegate -> NNAPI -> CPU (4 threads). Each
 * tier is attempted in order and the first one that initializes successfully
 * is used. The active backend is logged at {@link Log#INFO} level.
 *
 * <p><b>Memory:</b> ByteBuffers and the resized bitmap are allocated once at
 * construction and reused on every call. The output array is also cached.
 * No allocations occur in the hot path other than the returned detection list.
 *
 * <p><b>Thread-safety:</b> Not thread-safe. One detector per analyzer thread.
 * Always call {@link #close()} when done to release the native interpreter.
 *
 * <h3>Model output assumptions</h3>
 * Expects the standard Ultralytics YOLOv8 export shape
 * {@code [1, 4 + numClasses, numBoxes]}, where the first 4 channels are
 * {@code cx, cy, w, h} normalized to [0,1]. If your export uses the alternate
 * {@code [1, numBoxes, 4 + numClasses]} layout, set {@link #transposedOutput}
 * to true.
 */
public class YoloDetector implements AutoCloseable {

    private static final String TAG = "YoloDetector";

    public static final String DEFAULT_MODEL_PATH = "models/road_signs.tflite";
    public static final String DEFAULT_CLASSES_PATH = "models/classes.txt";

    /**
     * Input size assumed until the model's own input tensor is read in
     * {@link #introspectIO()}. Exporting at a different {@code imgsz} (416, 640)
     * is therefore an asset swap - no code change here.
     */
    public static final int DEFAULT_INPUT_SIZE = 320;

    /**
     * Letterbox padding colour, matching Ultralytics' default fill. Using the same
     * grey the model saw during training keeps the padded bands from reading as
     * content.
     */
    private static final int LETTERBOX_FILL = 0xFF727272;  // 114,114,114

    private static final float DEFAULT_CONFIDENCE_THRESHOLD = 0.5f;
    private static final float DEFAULT_NMS_THRESHOLD = 0.45f;

    /** Cap detections per frame to prevent runaway draw cost on degenerate frames. */
    private static final int MAX_DETECTIONS_PER_FRAME = 50;

    public enum Backend { GPU, NNAPI, CPU, FAILED }

    private Interpreter interpreter;
    @Nullable private GpuDelegate gpuDelegate;
    private Backend activeBackend = Backend.FAILED;

    private final List<String> classNames;

    /** Square input edge the model actually wants; read from its input tensor. */
    private int inputSize = DEFAULT_INPUT_SIZE;

    // Reusable buffers. Allocated provisionally at construction and re-allocated in
    // introspectIO() once the model's real input size and dtype are known.
    private Bitmap resizedBitmap;
    private Canvas resizeCanvas;
    private final Rect srcRect = new Rect();
    private final Rect dstRect = new Rect();
    private ByteBuffer inputBuffer;
    private int[] pixelBuffer;

    // ==================== Letterbox state ====================
    // Set by letterbox() on every frame and consumed by postprocess() to map boxes
    // back out of the padded square. Single-threaded per detector, so plain fields.
    /** Fraction of the square taken up by real image content, per axis. */
    private float contentWidthNorm = 1f;
    private float contentHeightNorm = 1f;
    /** Padding before the content, as a fraction of the square, per axis. */
    private float padXNorm = 0f;
    private float padYNorm = 0f;
    private boolean letterboxLogged = false;

    private float[][][] outputBuffer;
    private int numClasses;
    private int numBoxes;
    private boolean transposedOutput = false;  // True if output is [1, boxes, 4+classes]

    // ==================== Quantization parameters ====================
    // For non-quantized models these stay at their default (scale=1, zp=0) and
    // inputType/outputType remain FLOAT32 - so the FLOAT32 fast paths run.
    @NonNull private DataType inputType = DataType.FLOAT32;
    @NonNull private DataType outputType = DataType.FLOAT32;
    private float inputScale = 1f;
    private int inputZeroPoint = 0;
    private float outputScale = 1f;
    private int outputZeroPoint = 0;
    /** Used only when the model output is quantized (int8/uint8). */
    @Nullable private byte[][][] quantizedOutputBuffer;

    private float confidenceThreshold = DEFAULT_CONFIDENCE_THRESHOLD;
    private float nmsThreshold = DEFAULT_NMS_THRESHOLD;
    private volatile long lastInferenceMs = 0;
    private final java.util.concurrent.atomic.AtomicLong postprocessCount =
            new java.util.concurrent.atomic.AtomicLong(0);

    public YoloDetector(@NonNull Context ctx) throws IOException {
        this(ctx, DEFAULT_MODEL_PATH, DEFAULT_CLASSES_PATH);
    }

    public YoloDetector(@NonNull Context ctx,
                        @NonNull String modelAssetPath,
                        @NonNull String classesAssetPath) throws IOException {
        this.classNames = loadClasses(ctx, classesAssetPath);
        Log.i(TAG, "Loaded " + classNames.size() + " class names from " + classesAssetPath);

        // Provisional buffers at the default size. introspectIO() re-allocates them
        // once the model's real input size and dtype are known.
        allocateInputBuffers(DEFAULT_INPUT_SIZE, DataType.FLOAT32);

        // Initialize the interpreter with the best available backend.
        MappedByteBuffer modelBuffer = loadModelFile(ctx, modelAssetPath);
        initInterpreter(modelBuffer);

        // Discover I/O shape & type from the model so pre/post-processing matches.
        introspectIO();
    }

    // ==================== Public API ====================

    /** Best-available backend that ended up handling inference. */
    public Backend getActiveBackend() {
        return activeBackend;
    }

    public List<String> getClassNames() {
        return Collections.unmodifiableList(classNames);
    }

    public int getNumClasses() {
        return classNames.size();
    }

    /** Confidence threshold in [0,1]. Detections below this are dropped. */
    public void setConfidenceThreshold(float threshold) {
        this.confidenceThreshold = Math.max(0f, Math.min(1f, threshold));
    }

    public float getConfidenceThreshold() {
        return confidenceThreshold;
    }

    /** IoU threshold for non-max suppression. */
    public void setNmsThreshold(float threshold) {
        this.nmsThreshold = Math.max(0f, Math.min(1f, threshold));
    }

    /** Inference duration of the most recent {@link #detect} call, in milliseconds. */
    public long getLastInferenceMs() {
        return lastInferenceMs;
    }

    /**
     * Run YOLO inference on the supplied bitmap and return surviving detections.
     *
     * <p>The bitmap is letterboxed into the model's square input via the
     * pre-allocated canvas - the input bitmap is not mutated. Returned boxes are
     * normalized to the <b>source</b> frame, with the letterbox padding already
     * mapped out, so callers see coordinates in their own frame of reference.
     *
     * <p>GPS coordinates are stored on each detection so downstream code can
     * geo-reference results without re-reading the location service.
     *
     * @param frame source camera frame (any size)
     * @param latitude  current GPS lat at frame time, or 0 if unknown
     * @param longitude current GPS lng at frame time, or 0 if unknown
     * @return list of detections (may be empty), capped at {@value #MAX_DETECTIONS_PER_FRAME}
     */
    @WorkerThread
    @NonNull
    public List<Detection> detect(@NonNull Bitmap frame, double latitude, double longitude) {
        if (interpreter == null) {
            return Collections.emptyList();
        }
        long start = System.currentTimeMillis();

        // 1. Letterbox the source frame into the model's square input.
        letterbox(frame);

        // 2. Pack pixels into model-appropriate input buffer (float32 or quantized).
        preprocess(resizedBitmap, inputBuffer);

        // 3. Inference. For quantized output models we run into a byte buffer,
        // then dequantize into the float outputBuffer that postprocess consumes.
        try {
            if (outputType == DataType.FLOAT32) {
                interpreter.run(inputBuffer, outputBuffer);
            } else {
                interpreter.run(inputBuffer, quantizedOutputBuffer);
                dequantizeOutput();
            }
        } catch (Exception e) {
            Log.e(TAG, "Interpreter.run failed", e);
            return Collections.emptyList();
        }

        // 4. Decode + NMS.
        List<Detection> detections = postprocess(outputBuffer, latitude, longitude, start);

        lastInferenceMs = System.currentTimeMillis() - start;
        return detections;
    }

    @Override
    public void close() {
        if (interpreter != null) {
            try { interpreter.close(); } catch (Exception ignored) {}
            interpreter = null;
        }
        if (gpuDelegate != null) {
            try { gpuDelegate.close(); } catch (Exception ignored) {}
            gpuDelegate = null;
        }
        if (resizedBitmap != null && !resizedBitmap.isRecycled()) {
            resizedBitmap.recycle();
        }
        Log.d(TAG, "YoloDetector closed");
    }

    // ==================== Initialization ====================

    private void initInterpreter(MappedByteBuffer modelBuffer) {
        // Tier 1: GPU delegate.
        try {
            CompatibilityList compat = new CompatibilityList();
            if (compat.isDelegateSupportedOnThisDevice()) {
                Interpreter.Options opts = new Interpreter.Options();
                gpuDelegate = new GpuDelegate();
                opts.addDelegate(gpuDelegate);
                interpreter = new Interpreter(modelBuffer, opts);
                activeBackend = Backend.GPU;
                Log.i(TAG, "Using GPU delegate");
                return;
            }
            Log.i(TAG, "GPU delegate not supported on this device");
        } catch (Throwable t) {
            Log.w(TAG, "GPU delegate init failed: " + t.getMessage());
            if (gpuDelegate != null) {
                try { gpuDelegate.close(); } catch (Exception ignored) {}
                gpuDelegate = null;
            }
        }

        // Tier 2: CPU with XNNPACK (default in TFLite 2.14+).
        // NOTE: NNAPI is intentionally skipped on the default path. Several
        // vendor NNAPI drivers (notably Samsung Exynos) silently produce
        // all-zero outputs for YOLO-style models, which is undiagnosable
        // without per-frame logging. CPU + XNNPACK is reliable and typically
        // runs YOLOv8n@320 in ~50 ms on modern phones - well within frame budget.
        try {
            Interpreter.Options opts = new Interpreter.Options();
            opts.setNumThreads(4);
            interpreter = new Interpreter(modelBuffer, opts);
            activeBackend = Backend.CPU;
            Log.i(TAG, "Using CPU (4 threads, XNNPACK)");
            return;
        } catch (Throwable t) {
            Log.w(TAG, "CPU init failed: " + t.getMessage());
        }

        // Tier 3: Last-resort NNAPI fallback. Only reached if CPU init failed.
        try {
            Interpreter.Options opts = new Interpreter.Options();
            opts.setUseNNAPI(true);
            opts.setNumThreads(4);
            interpreter = new Interpreter(modelBuffer, opts);
            activeBackend = Backend.NNAPI;
            Log.w(TAG, "Using NNAPI delegate (fallback - may produce zero outputs on some devices)");
        } catch (Throwable t) {
            Log.e(TAG, "All backends failed - detector unusable", t);
            activeBackend = Backend.FAILED;
            interpreter = null;
        }
    }

    /**
     * Read the model's input and output tensor metadata so we can:
     *   - size {@link #inputBuffer} correctly (1 byte/channel for int8/uint8,
     *     4 bytes/channel for float32)
     *   - apply quantization in {@link #preprocess} and dequantization in
     *     {@link #detect} if the tensors are quantized
     *   - size {@link #outputBuffer} (and {@link #quantizedOutputBuffer} if
     *     needed) to match the output shape
     *
     * <p>YOLOv8 exported with {@code int8=True} has quantized I/O. Without this
     * introspection, feeding float32 data to an int8 input produces all-zero
     * outputs silently.
     */
    private void introspectIO() {
        if (interpreter == null) return;

        Tensor inT = interpreter.getInputTensor(0);
        this.inputType = inT.dataType();
        Tensor.QuantizationParams iqp = inT.quantizationParams();
        this.inputScale = iqp.getScale();
        this.inputZeroPoint = iqp.getZeroPoint();
        // For non-quantized models the params come back as scale=0, zp=0 which
        // would divide by zero on quantize(). Treat scale==0 as "no scale".
        if (inputScale == 0f) inputScale = 1f;

        // Read the spatial dimension from the model rather than assuming 320, so a
        // model exported at imgsz=416/640 needs no code change. NHWC: [1,H,W,3].
        int[] inShape = inT.shape();
        int detectedSize = DEFAULT_INPUT_SIZE;
        if (inShape.length == 4 && inShape[1] > 0 && inShape[1] == inShape[2]) {
            detectedSize = inShape[1];
        } else {
            Log.w(TAG, "Unexpected input shape " + java.util.Arrays.toString(inShape)
                    + " - assuming " + DEFAULT_INPUT_SIZE);
        }
        allocateInputBuffers(detectedSize, inputType);

        Log.i(TAG, "Model input: type=" + inputType
                + " shape=" + java.util.Arrays.toString(inShape)
                + " inputSize=" + inputSize
                + " scale=" + inputScale + " zeroPoint=" + inputZeroPoint
                + " buf=" + inputBuffer.capacity() + " bytes");

        Tensor outT = interpreter.getOutputTensor(0);
        int[] shape = outT.shape();
        this.outputType = outT.dataType();
        Tensor.QuantizationParams oqp = outT.quantizationParams();
        this.outputScale = oqp.getScale();
        this.outputZeroPoint = oqp.getZeroPoint();
        if (outputScale == 0f) outputScale = 1f;

        if (shape.length != 3 || shape[0] != 1) {
            Log.w(TAG, "Unexpected output shape: " + java.util.Arrays.toString(shape)
                    + " - falling back to default decoder");
        }
        int dim1 = shape[1];
        int dim2 = shape[2];

        int classCount = classNames.size();
        if (dim1 == 4 + classCount) {
            // Standard: [1, 4+classes, boxes]
            this.numClasses = classCount;
            this.numBoxes = dim2;
            this.transposedOutput = false;
        } else if (dim2 == 4 + classCount) {
            // Transposed: [1, boxes, 4+classes]
            this.numClasses = classCount;
            this.numBoxes = dim1;
            this.transposedOutput = true;
        } else {
            Log.w(TAG, "Output shape doesn't match classes.txt (" + classCount
                    + " classes). Using shape[1] as channels.");
            this.numClasses = dim1 - 4;
            this.numBoxes = dim2;
            this.transposedOutput = false;
        }

        this.outputBuffer = new float[1][shape[1]][shape[2]];
        if (outputType != DataType.FLOAT32) {
            this.quantizedOutputBuffer = new byte[1][shape[1]][shape[2]];
        }

        Log.i(TAG, "Model output: type=" + outputType
                + " shape=" + java.util.Arrays.toString(shape)
                + " (numBoxes=" + numBoxes + ", numClasses=" + numClasses
                + ", transposed=" + transposedOutput + ")"
                + " scale=" + outputScale + " zeroPoint=" + outputZeroPoint);
    }

    // ==================== Asset loading ====================

    @NonNull
    private static MappedByteBuffer loadModelFile(@NonNull Context ctx,
                                                  @NonNull String assetPath) throws IOException {
        try (AssetFileDescriptor afd = ctx.getAssets().openFd(assetPath);
             FileInputStream fis = new FileInputStream(afd.getFileDescriptor())) {
            FileChannel channel = fis.getChannel();
            return channel.map(FileChannel.MapMode.READ_ONLY,
                    afd.getStartOffset(), afd.getDeclaredLength());
        }
    }

    @NonNull
    private static List<String> loadClasses(@NonNull Context ctx,
                                            @NonNull String assetPath) throws IOException {
        List<String> result = new ArrayList<>();
        try (InputStream is = ctx.getAssets().open(assetPath);
             BufferedReader reader = new BufferedReader(new InputStreamReader(is))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty()) result.add(trimmed);
            }
        }
        if (result.isEmpty()) {
            throw new IOException("Empty classes file: " + assetPath);
        }
        return result;
    }

    // ==================== Preprocessing ====================

    /**
     * Scale the frame into the square model input <b>preserving aspect ratio</b>,
     * centring it and filling the leftover bands with {@link #LETTERBOX_FILL}.
     *
     * <p>This replaces a plain stretch to the square. A 16:9 camera frame squeezed
     * into a square is compressed ~1.78x horizontally, so circular signs reached the
     * model as ellipses it was never trained on. Ultralytics letterboxes during both
     * training and validation; matching it here removes that train/serve skew.
     *
     * <p>Records the scale and padding as normalized fractions so
     * {@link #postprocess} can map boxes back into source-frame coordinates.
     */
    private void letterbox(@NonNull Bitmap frame) {
        int srcW = frame.getWidth();
        int srcH = frame.getHeight();
        if (srcW <= 0 || srcH <= 0) return;

        float scale = Math.min((float) inputSize / srcW, (float) inputSize / srcH);
        int scaledW = Math.max(1, Math.round(srcW * scale));
        int scaledH = Math.max(1, Math.round(srcH * scale));
        int padX = (inputSize - scaledW) / 2;
        int padY = (inputSize - scaledH) / 2;

        contentWidthNorm = (float) scaledW / inputSize;
        contentHeightNorm = (float) scaledH / inputSize;
        padXNorm = (float) padX / inputSize;
        padYNorm = (float) padY / inputSize;

        // Only the padding bands need clearing, but the whole canvas is one cheap
        // fill and avoids stale content bleeding through on a size change.
        resizeCanvas.drawColor(LETTERBOX_FILL);
        srcRect.set(0, 0, srcW, srcH);
        dstRect.set(padX, padY, padX + scaledW, padY + scaledH);
        resizeCanvas.drawBitmap(frame, srcRect, dstRect, null);

        if (!letterboxLogged) {
            letterboxLogged = true;
            Log.i(TAG, "Letterbox: src=" + srcW + "x" + srcH
                    + " -> " + scaledW + "x" + scaledH
                    + " in " + inputSize + "x" + inputSize
                    + " pad=(" + padX + "," + padY + ")");
        }
    }

    /** (Re)allocate the input-side buffers for a given square size and dtype. */
    private void allocateInputBuffers(int size, @NonNull DataType type) {
        if (resizedBitmap != null && !resizedBitmap.isRecycled()) {
            resizedBitmap.recycle();
        }
        this.inputSize = size;
        this.resizedBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        this.resizeCanvas = new Canvas(resizedBitmap);
        this.pixelBuffer = new int[size * size];
        int bytesPerChannel = (type == DataType.FLOAT32) ? 4 : 1;
        this.inputBuffer = ByteBuffer
                .allocateDirect(size * size * 3 * bytesPerChannel)
                .order(ByteOrder.nativeOrder());
    }

    /**
     * Pack ARGB_8888 pixels into the model's input buffer in NHWC order.
     * The encoding depends on the model's input dtype:
     * <ul>
     *   <li>FLOAT32: normalized [0,1] float per channel (4 bytes each)</li>
     *   <li>UINT8: raw byte 0..255 per channel (1 byte each)</li>
     *   <li>INT8: quantize normalized [0,1] using model's scale/zeroPoint
     *       and write as signed byte -128..127</li>
     * </ul>
     */
    private void preprocess(@NonNull Bitmap bitmap, @NonNull ByteBuffer outBuffer) {
        outBuffer.rewind();
        bitmap.getPixels(pixelBuffer, 0, inputSize, 0, 0, inputSize, inputSize);

        if (inputType == DataType.FLOAT32) {
            for (int i = 0; i < pixelBuffer.length; i++) {
                int p = pixelBuffer[i];
                outBuffer.putFloat(((p >> 16) & 0xFF) / 255f); // R
                outBuffer.putFloat(((p >> 8) & 0xFF) / 255f);  // G
                outBuffer.putFloat((p & 0xFF) / 255f);         // B
            }
        } else if (inputType == DataType.UINT8) {
            for (int i = 0; i < pixelBuffer.length; i++) {
                int p = pixelBuffer[i];
                outBuffer.put((byte) ((p >> 16) & 0xFF));
                outBuffer.put((byte) ((p >> 8) & 0xFF));
                outBuffer.put((byte) (p & 0xFF));
            }
        } else { // INT8 (and any other quantized fallback)
            for (int i = 0; i < pixelBuffer.length; i++) {
                int p = pixelBuffer[i];
                outBuffer.put((byte) quantizeInt8(((p >> 16) & 0xFF) / 255f));
                outBuffer.put((byte) quantizeInt8(((p >> 8) & 0xFF) / 255f));
                outBuffer.put((byte) quantizeInt8((p & 0xFF) / 255f));
            }
        }
    }

    /** Quantize a normalized [0,1] real value to int8 using model params. */
    private int quantizeInt8(float realValue) {
        int q = Math.round(realValue / inputScale) + inputZeroPoint;
        if (q < -128) q = -128;
        else if (q > 127) q = 127;
        return q;
    }

    /**
     * Convert the int8/uint8 {@link #quantizedOutputBuffer} into floats stored
     * in {@link #outputBuffer}, applying {@code (q - zeroPoint) * scale}.
     */
    private void dequantizeOutput() {
        if (quantizedOutputBuffer == null) return;
        float scale = outputScale;
        int zp = outputZeroPoint;
        int dim1 = outputBuffer[0].length;
        for (int i = 0; i < dim1; i++) {
            byte[] qRow = quantizedOutputBuffer[0][i];
            float[] fRow = outputBuffer[0][i];
            for (int j = 0; j < qRow.length; j++) {
                // For UINT8 stored in a Java byte, the raw value is in [-128,127]
                // but represents [0,255]. Mask with 0xFF when input was UINT8.
                int q = (outputType == DataType.UINT8) ? (qRow[j] & 0xFF) : qRow[j];
                fRow[j] = (q - zp) * scale;
            }
        }
    }

    // ==================== Postprocessing (decode + NMS) ====================

    @NonNull
    private List<Detection> postprocess(@NonNull float[][][] output,
                                        double latitude,
                                        double longitude,
                                        long timestamp) {
        // Step 1: decode each candidate to (box, classId, confidence) above threshold.
        List<RawDetection> candidates = new ArrayList<>();
        // [DIAG] Track the maximum raw score we see, regardless of threshold, so we
        // can detect "model runs but every score is tiny" failure mode in logcat.
        float maxRawScore = 0f;
        int maxRawClass = -1;
        for (int b = 0; b < numBoxes; b++) {
            float cx, cy, w, h;
            int bestClass = -1;
            float bestScore = 0f;

            if (transposedOutput) {
                // output[0][b][0..3] = box, [4..4+classes] = scores
                cx = output[0][b][0];
                cy = output[0][b][1];
                w  = output[0][b][2];
                h  = output[0][b][3];
                for (int c = 0; c < numClasses; c++) {
                    float s = output[0][b][4 + c];
                    if (s > bestScore) { bestScore = s; bestClass = c; }
                }
            } else {
                // output[0][channel][b]
                cx = output[0][0][b];
                cy = output[0][1][b];
                w  = output[0][2][b];
                h  = output[0][3][b];
                for (int c = 0; c < numClasses; c++) {
                    float s = output[0][4 + c][b];
                    if (s > bestScore) { bestScore = s; bestClass = c; }
                }
            }

            if (bestScore > maxRawScore) {
                maxRawScore = bestScore;
                maxRawClass = bestClass;
            }

            if (bestClass < 0 || bestScore < confidenceThreshold) continue;

            // Ultralytics may export boxes in pixel space (0..inputSize). Normalize.
            if (cx > 1.5f || cy > 1.5f) {
                cx /= inputSize; cy /= inputSize;
                w  /= inputSize; h  /= inputSize;
            }

            // Boxes are normalized to the letterboxed square. Undo the padding and
            // scale so they are normalized to the source frame instead. Clamping
            // must happen after this mapping - clamping in letterbox space would
            // pin boxes to the padding bands rather than to the image edge.
            float x1 = unpadX(cx - w / 2f);
            float y1 = unpadY(cy - h / 2f);
            float x2 = unpadX(cx + w / 2f);
            float y2 = unpadY(cy + h / 2f);
            if (x2 <= x1 || y2 <= y1) continue;

            candidates.add(new RawDetection(x1, y1, x2, y2, bestClass, bestScore));
        }

        // Heartbeat log: first frame to prove the model produces real outputs,
        // then every 100 frames so the active class/score remains visible in
        // logcat for ongoing quality monitoring. We also log every frame that
        // actually yields candidates (rare in normal operation, useful for tuning).
        long postCount = postprocessCount.incrementAndGet();
        boolean shouldLog = (postCount == 1) || (postCount % 100 == 0) || !candidates.isEmpty();
        if (shouldLog) {
            String topClass = (maxRawClass >= 0 && maxRawClass < classNames.size())
                    ? classNames.get(maxRawClass) : "n/a";
            Log.d(TAG, "postprocess #" + postCount
                    + ": candidates=" + candidates.size() + "/" + numBoxes
                    + " threshold=" + confidenceThreshold
                    + " maxRawScore=" + String.format(java.util.Locale.US, "%.3f", maxRawScore)
                    + " topClass=" + topClass);
        }

        if (candidates.isEmpty()) return Collections.emptyList();

        // Step 2: Non-Max Suppression (per-class).
        List<RawDetection> kept = nonMaxSuppression(candidates, nmsThreshold);

        // Step 3: build immutable Detections, capped.
        int n = Math.min(kept.size(), MAX_DETECTIONS_PER_FRAME);
        List<Detection> result = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            RawDetection r = kept.get(i);
            String name = (r.classId >= 0 && r.classId < classNames.size())
                    ? classNames.get(r.classId) : "Class " + r.classId;
            result.add(new Detection(
                    new RectF(r.x1, r.y1, r.x2, r.y2),
                    r.classId, name, r.score, timestamp, latitude, longitude));
        }
        return result;
    }

    private static float clamp01(float v) {
        if (v < 0f) return 0f;
        if (v > 1f) return 1f;
        return v;
    }

    /**
     * Map an x coordinate from letterbox-normalized space to source-frame
     * normalized space, then clamp. Inverse of the padding applied in
     * {@link #letterbox}.
     */
    private float unpadX(float xLetterboxed) {
        if (contentWidthNorm <= 0f) return clamp01(xLetterboxed);
        return clamp01((xLetterboxed - padXNorm) / contentWidthNorm);
    }

    /** Vertical counterpart of {@link #unpadX}. */
    private float unpadY(float yLetterboxed) {
        if (contentHeightNorm <= 0f) return clamp01(yLetterboxed);
        return clamp01((yLetterboxed - padYNorm) / contentHeightNorm);
    }

    /**
     * Greedy non-max suppression per class. O(n^2) - fine for n ~ tens to low hundreds
     * after confidence filtering.
     */
    @NonNull
    private static List<RawDetection> nonMaxSuppression(@NonNull List<RawDetection> dets,
                                                        float iouThreshold) {
        // Sort by score descending.
        Collections.sort(dets, (a, b) -> Float.compare(b.score, a.score));
        boolean[] suppressed = new boolean[dets.size()];
        List<RawDetection> kept = new ArrayList<>();

        for (int i = 0; i < dets.size(); i++) {
            if (suppressed[i]) continue;
            RawDetection a = dets.get(i);
            kept.add(a);
            for (int j = i + 1; j < dets.size(); j++) {
                if (suppressed[j]) continue;
                RawDetection b = dets.get(j);
                if (b.classId != a.classId) continue;  // NMS per-class
                if (iou(a, b) > iouThreshold) suppressed[j] = true;
            }
        }
        return kept;
    }

    private static float iou(RawDetection a, RawDetection b) {
        float interX1 = Math.max(a.x1, b.x1);
        float interY1 = Math.max(a.y1, b.y1);
        float interX2 = Math.min(a.x2, b.x2);
        float interY2 = Math.min(a.y2, b.y2);
        float interW = Math.max(0f, interX2 - interX1);
        float interH = Math.max(0f, interY2 - interY1);
        float inter = interW * interH;
        float areaA = (a.x2 - a.x1) * (a.y2 - a.y1);
        float areaB = (b.x2 - b.x1) * (b.y2 - b.y1);
        float union = areaA + areaB - inter;
        return union <= 0f ? 0f : inter / union;
    }

    /** Lightweight intermediate during postprocessing - normalized coords + score. */
    private static final class RawDetection {
        final float x1, y1, x2, y2;
        final int classId;
        final float score;

        RawDetection(float x1, float y1, float x2, float y2, int classId, float score) {
            this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2;
            this.classId = classId; this.score = score;
        }
    }
}
