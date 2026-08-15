package com.example.vianovaandroid.survey;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.StatFs;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.core.ResolutionInfo;
import androidx.camera.core.resolutionselector.AspectRatioStrategy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.FallbackStrategy;
import androidx.camera.video.FileOutputOptions;
import androidx.camera.video.PendingRecording;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleService;

import com.example.vianovaandroid.MainActivity;
import com.example.vianovaandroid.R;
import com.example.vianovaandroid.detection.Detection;
import com.example.vianovaandroid.detection.ImageProxyConverter;
import com.example.vianovaandroid.detection.YoloDetector;
import com.example.vianovaandroid.telemetry.AppErrorLogger;
import com.example.vianovaandroid.telemetry.ErrorKind;
import com.google.common.util.concurrent.ListenableFuture;

import android.graphics.Bitmap;
import android.util.Size;
import android.view.Surface;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * SurveyForegroundService - owns the CameraX session, the active video Recording,
 * and the partial wake lock for the duration of a survey. Lives in a foreground
 * service so the recording survives screen-off, Home press, Doze, and activity
 * recreation. Fragment binds via {@link LocalBinder} to obtain camera handles
 * (preview, image capture) and to observe recording state.
 *
 * <p>Pause/Resume semantics:
 * <ul>
 *   <li>{@link #pauseRecording()} freezes CameraX frame writes (file stays open).
 *   <li>{@link #resumeRecording()} resumes writing to the SAME mp4 - no gap.
 *   <li>{@link #getRecordingDurationMs()} returns actual recorded time
 *       (excludes paused intervals) so the HUD timer matches the mp4.
 * </ul>
 */
public class SurveyForegroundService extends LifecycleService {

    private static final String TAG = "SurveyForegroundService";

    public static final String ACTION_START = "com.example.vianovaandroid.survey.START";

    public static final String EXTRA_SURVEY_ID     = "surveyId";
    public static final String EXTRA_SURVEY_NAME   = "surveyName";
    public static final String EXTRA_VIDEO_ENABLED = "videoEnabled";
    public static final String EXTRA_AUDIO_ENABLED = "audioEnabled";
    public static final String EXTRA_VIDEO_QUALITY = "videoQuality"; // "FHD"|"HD"|"SD"
    public static final String EXTRA_DETECTION_ENABLED = "detectionEnabled";
    public static final String EXTRA_MIN_CONFIDENCE = "minConfidence";
    public static final String EXTRA_PCI_MODE = "pciMode";
    public static final String EXTRA_PCI_MAX_RESOLUTION = "pciMaxResolution";

    private static final String CHANNEL_RECORDING = "survey_recording";
    private static final String CHANNEL_STORAGE   = "survey_storage_alerts";

    private static final int NOTIF_ID_RECORDING = 4000;
    private static final int NOTIF_ID_STORAGE   = 4001;

    private static final long STORAGE_CHECK_MS = 30_000L;
    private static final long CRITICAL_BYTES   = 300L * 1024 * 1024;          // 300 MB hard stop
    private static final long MAX_FILE_BYTES   = 2L * 1024 * 1024 * 1024;     // 2 GB cap per file
    private static final long WAKE_LOCK_MAX_MS = 6L * 60L * 60L * 1000L;      // 6 hr cap

    // ==================== State ====================

    private PowerManager.WakeLock wakeLock;
    private HandlerThread bgThread;
    private Handler bgHandler;

    private ProcessCameraProvider cameraProvider;
    private Preview preview;
    private ImageCapture imageCapture;
    @Nullable private VideoCapture<Recorder> videoCapture;
    @Nullable private ImageAnalysis imageAnalysis;
    /** Handle from the last successful bind. Needed for Camera2 interop / 3A control. */
    @Nullable private Camera camera;

    // ==================== PCI capture mode ====================
    /**
     * PCI mode binds only Preview + ImageCapture at maximum still quality. Video and
     * detection are refused so the JPEG reaches the backend segmentation model as the
     * unmodified full-resolution sensor output - the detection path re-encodes at q85
     * and burns boxes into the pixels, and VideoCapture forces surface-combination
     * downgrades of the still stream on many devices.
     */
    private boolean pciMode = false;
    private boolean pciMaxResolution = false;
    /** Target still size when {@link #pciMaxResolution} is off; matches the model's training data. */
    private static final Size PCI_TARGET_RESOLUTION = new Size(3200, 2400);
    private static final int PCI_JPEG_QUALITY = 95;
    /** Actual bound still resolution, resolved after bind. Null until then. */
    @Nullable private volatile Size pciResolution;

    // ==================== Detection state ====================
    @Nullable private YoloDetector yoloDetector;
    @Nullable private ExecutorService detectionExecutor;
    @Nullable private DetectionListener detectionListener;
    private boolean detectionRequested = false;       // user setting
    private boolean detectionAvailable = false;       // hardware allows 4-use-case bind
    private float detectionMinConfidence = 0.5f;
    @NonNull private volatile List<Detection> latestDetections = Collections.emptyList();
    private final AtomicBoolean inferenceInFlight = new AtomicBoolean(false);
    private volatile boolean detectorClosing = false;
    // [DIAG] Counters for tracing frame-by-frame detection pipeline behavior.
    private final AtomicLong framesReceived = new AtomicLong(0);
    private final AtomicLong framesProcessed = new AtomicLong(0);
    private final AtomicLong framesDroppedInFlight = new AtomicLong(0);
    private volatile long lastSkipLogMs = 0L;
    /** Track current GPS so detections can be geo-stamped without callbacks. */
    private volatile double currentLatitude = 0.0;
    private volatile double currentLongitude = 0.0;

    @Nullable private Recording activeRecording;
    @Nullable private File currentVideoFile;
    private String currentSurveyId;
    private String currentSurveyName;
    private boolean audioEnabledForSession = true;

    private long videoStartMs        = 0L;
    private long videoTotalPausedMs  = 0L;   // accumulated paused duration
    private long videoPauseStartMs   = 0L;   // 0 when not paused
    private volatile boolean videoPaused = false;

    /** True when the device or hardware combo could not bind VideoCapture; image-only mode. */
    private boolean videoUnsupported = false;
    
    /** 
     * True when recording stop was explicitly requested by the user/fragment.
     * Used to differentiate intentional stops from early finalize events (storage watchdog, etc.)
     * so the service only self-stops when appropriate - not when the survey is still running.
     */
    private boolean stopRequested = false;

    @Nullable private VideoStateListener stateListener;

    // ==================== Local Binder ====================

    private final IBinder binder = new LocalBinder();

    /** Returned to bound clients (fragment) to access camera handles + state. */
    public class LocalBinder extends Binder {
        public SurveyForegroundService getService() {
            return SurveyForegroundService.this;
        }
    }

    /** Optional callback for UI to react to video state transitions. */
    public interface VideoStateListener {
        void onVideoRecordingStarted(long startTimeMs);
        void onVideoRecordingPaused();
        void onVideoRecordingResumed();
        void onVideoRecordingStopped(boolean success, @Nullable String filePath, long durationMs, long sizeBytes);
        void onVideoUnsupported(String reason);
    }

    /** Callback for live road-sign detection results. */
    public interface DetectionListener {
        /**
         * Called on a background executor whenever a frame has finished inference.
         * Implementations should marshal to the main thread before touching the UI.
         */
        void onDetections(@NonNull List<Detection> detections);

        /** Called once if the detector could not be initialized (model load, hardware, etc). */
        void onDetectionUnavailable(@NonNull String reason);
    }

    /**
     * Callback for one-shot inference results invoked via {@link #detectOnBitmap}.
     * Runs on the detection executor (same thread as analyzeFrame); caller should
     * marshal to its own thread for IO/UI work.
     */
    public interface CaptureDetectionCallback {
        void onResult(@NonNull List<Detection> detections);
    }

    public void setStateListener(@Nullable VideoStateListener l) { this.stateListener = l; }
    public void setDetectionListener(@Nullable DetectionListener l) { this.detectionListener = l; }

    @Nullable public Preview getPreview() { return preview; }
    /** Handle from the last successful bind; exposes CameraControl/CameraInfo to callers. */
    @Nullable public Camera getCamera() { return camera; }
    @Nullable public ImageCapture getImageCapture() { return imageCapture; }
    public boolean isVideoSupported() { return videoCapture != null && !videoUnsupported; }
    public boolean isRecording() { return activeRecording != null; }
    public boolean isPaused() { return videoPaused; }
    public long getRecordingStartMs() { return videoStartMs; }
    public boolean isDetectionAvailable() { return detectionAvailable; }
    @NonNull public List<Detection> getLatestDetections() { return latestDetections; }

    /** Update GPS so detections produced after this point are geo-tagged correctly. */
    public void updateLocation(double latitude, double longitude) {
        this.currentLatitude = latitude;
        this.currentLongitude = longitude;
    }

    /** Adjust confidence threshold at runtime (e.g. when user moves the slider). */
    public void setMinConfidence(float threshold) {
        this.detectionMinConfidence = threshold;
        if (yoloDetector != null) yoloDetector.setConfidenceThreshold(threshold);
    }

    /**
     * Run a one-shot YOLO inference on the supplied bitmap. Used by image capture
     * so saved JPEGs get bounding boxes computed from the actual captured frame,
     * not the stale {@link #latestDetections} cached from the lower-resolution
     * ImageAnalysis pipeline.
     *
     * <p>The inference runs on {@link #detectionExecutor} (single-threaded), so it
     * is naturally serialized with {@link #analyzeFrame} - the (non-thread-safe)
     * {@link YoloDetector} instance is never accessed concurrently.
     *
     * <p>The callback is invoked on the detection executor; the caller is
     * responsible for moving work to its own thread for IO/UI updates.
     *
     * @param bitmap   source frame (any size); the detector will rescale internally
     * @param latitude GPS latitude to stamp on the detections, or 0 if unknown
     * @param longitude GPS longitude to stamp on the detections, or 0 if unknown
     * @param callback receives the resulting detections (empty list if detector
     *                 is unavailable or inference fails)
     */
    public void detectOnBitmap(@NonNull final Bitmap bitmap,
                               final double latitude,
                               final double longitude,
                               @NonNull final CaptureDetectionCallback callback) {
        final ExecutorService exec = detectionExecutor;
        final YoloDetector detector = yoloDetector;
        if (exec == null || detector == null || detectorClosing || !detectionRequested) {
            callback.onResult(Collections.<Detection>emptyList());
            return;
        }
        exec.execute(new Runnable() {
            @Override
            public void run() {
                if (detectorClosing) {
                    callback.onResult(Collections.<Detection>emptyList());
                    return;
                }
                YoloDetector d = yoloDetector;
                if (d == null) {
                    callback.onResult(Collections.<Detection>emptyList());
                    return;
                }
                try {
                    List<Detection> dets = d.detect(bitmap, latitude, longitude);
                    callback.onResult(dets != null ? dets : Collections.<Detection>emptyList());
                } catch (Throwable t) {
                    Log.e(TAG, "detectOnBitmap failed", t);
                    callback.onResult(Collections.<Detection>emptyList());
                }
            }
        });
    }

    /** Actual recorded duration excluding paused time. Drives the HUD timer. */
    public long getRecordingDurationMs() {
        if (videoStartMs == 0L) return 0L;
        long now = System.currentTimeMillis();
        long paused = videoTotalPausedMs;
        if (videoPaused && videoPauseStartMs > 0) {
            paused += (now - videoPauseStartMs);
        }
        return Math.max(0L, now - videoStartMs - paused);
    }

    // ==================== Lifecycle ====================

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "Service onCreate");
        createChannels();
        // startForeground within 5 s is mandatory on Android 8+; do it before anything else.
        startSelfInForeground(buildOngoingNotification("Starting survey..."));

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Paveagent::SurveyWL");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(WAKE_LOCK_MAX_MS);
            Log.d(TAG, "Wake lock acquired");
        }

        bgThread = new HandlerThread("SurveyBg");
        bgThread.start();
        bgHandler = new Handler(bgThread.getLooper());
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
        if (intent != null && ACTION_START.equals(intent.getAction())) {
            currentSurveyId     = intent.getStringExtra(EXTRA_SURVEY_ID);
            currentSurveyName   = intent.getStringExtra(EXTRA_SURVEY_NAME);
            boolean videoEnabled = intent.getBooleanExtra(EXTRA_VIDEO_ENABLED, true);
            audioEnabledForSession = intent.getBooleanExtra(EXTRA_AUDIO_ENABLED, true);
            String quality       = intent.getStringExtra(EXTRA_VIDEO_QUALITY);
            detectionRequested  = intent.getBooleanExtra(EXTRA_DETECTION_ENABLED, false);
            detectionMinConfidence = intent.getFloatExtra(EXTRA_MIN_CONFIDENCE, 0.5f);
            pciMode             = intent.getBooleanExtra(EXTRA_PCI_MODE, false);
            pciMaxResolution    = intent.getBooleanExtra(EXTRA_PCI_MAX_RESOLUTION, false);

            if (pciMode) {
                // Belt and braces: the fragment already clears these, but a stale extra
                // must never be allowed to attach video or detection to a PCI session.
                if (videoEnabled || detectionRequested) {
                    Log.w(TAG, "PCI mode - forcing video and detection off");
                }
                videoEnabled = false;
                detectionRequested = false;
            }

            // Lazy-init the YOLO detector off the main thread so service start stays fast.
            if (detectionRequested) {
                bgHandler.post(this::initYoloDetectorBlocking);
            }
            initCameraX(videoEnabled, quality);
        }
        return START_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(@NonNull Intent intent) {
        super.onBind(intent);
        return binder;
    }

    @Override
    public void onDestroy() {
        Log.d(TAG, "Service onDestroy");
        if (!stopRequested) {
            try {
                SurveyManager manager = SurveyManager.getInstance(getApplicationContext());
                if (manager.isRecording()) {
                    manager.markInterrupted();
                }
            } catch (Exception e) {
                Log.w(TAG, "Interrupted checkpoint failed", e);
            }
        }
        stopRecording();

        // Signal that detector is closing - this stops new inferences from starting
        detectorClosing = true;

        // Clear the analyzer first to stop receiving new frames
        if (imageAnalysis != null) {
            try { imageAnalysis.clearAnalyzer(); } catch (Exception ignored) {}
        }

        if (cameraProvider != null) {
            try { cameraProvider.unbindAll(); }
            catch (Exception e) { Log.w(TAG, "unbindAll failed", e); }
        }

        // Wait for any in-flight inference to complete before closing detector
        // This prevents native crash from freeing interpreter mid-inference
        int waitAttempts = 0;
        while (inferenceInFlight.get() && waitAttempts < 50) {
            try { Thread.sleep(20); } catch (InterruptedException ignored) {}
            waitAttempts++;
        }
        if (waitAttempts >= 50) {
            Log.w(TAG, "Timeout waiting for inference to complete");
        }

        // Now safe to tear down detection resources
        if (yoloDetector != null) {
            try { yoloDetector.close(); } catch (Exception ignored) {}
            yoloDetector = null;
        }
        if (detectionExecutor != null) {
            detectionExecutor.shutdownNow();
            detectionExecutor = null;
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        if (bgThread != null) {
            bgThread.quitSafely();
        }
        super.onDestroy();
    }

    // ==================== CameraX setup ====================

    private void initCameraX(boolean videoEnabled, @Nullable String qualityPref) {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                cameraProvider = future.get();
                buildAndBindUseCases(videoEnabled, qualityPref);
                // Auto-start recording once camera is ready (only if video enabled and supported).
                if (videoEnabled && videoCapture != null && !videoUnsupported) {
                    startRecording();
                }
            } catch (ExecutionException | InterruptedException e) {
                Log.e(TAG, "CameraX provider init failed", e);
                AppErrorLogger.recordError(this, e, TAG);
                videoUnsupported = true;
                if (stateListener != null) {
                    stateListener.onVideoUnsupported("Camera init failed");
                }
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void buildAndBindUseCases(boolean videoEnabled, @Nullable String qualityPref) {
        if (pciMode) {
            bindPciUseCases();
            return;
        }
        preview = new Preview.Builder().build();
        imageCapture = new ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setJpegQuality(85)
                .build();

        if (videoEnabled) {
            Quality requestedQuality = parseQuality(qualityPref);
            Recorder recorder = new Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(requestedQuality,
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                    .build();
            videoCapture = VideoCapture.withOutput(recorder);
        }

        // Build an ImageAnalysis use case for live YOLO inference. Targeting a
        // moderate resolution (640x480) keeps memory + inference time low; the
        // model itself downsamples to 320x320 internally.
        if (detectionRequested) {
            ResolutionSelector resolutionSelector = new ResolutionSelector.Builder()
                    .setResolutionStrategy(new ResolutionStrategy(
                            new Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                    .build();
            imageAnalysis = new ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .setResolutionSelector(resolutionSelector)
                    .build();
            if (detectionExecutor == null || detectionExecutor.isShutdown()) {
                detectionExecutor = Executors.newSingleThreadExecutor();
            }
            imageAnalysis.setAnalyzer(detectionExecutor, this::analyzeFrame);
        }

        CameraSelector selector = CameraSelector.DEFAULT_BACK_CAMERA;

        try {
            cameraProvider.unbindAll();
            // Build the use-case list dynamically, then peel off use cases on
            // IllegalArgumentException so we degrade gracefully on devices that
            // can't bind 4 use cases (Preview + ImageCapture + VideoCapture +
            // ImageAnalysis).
            tryBindWithFallback(selector);
        } catch (IllegalArgumentException ex) {
            // Even after fallback, we couldn't bind anything useful.
            Log.w(TAG, "All bind attempts failed, falling back to image-only", ex);
            videoUnsupported = true;
            videoCapture = null;
            try {
                cameraProvider.unbindAll();
                camera = cameraProvider.bindToLifecycle(this, selector, preview, imageCapture);
            } catch (Exception e2) {
                Log.e(TAG, "Image-only fallback bind also failed", e2);
                AppErrorLogger.recordError(this, e2, TAG);
            }
            if (stateListener != null) {
                stateListener.onVideoUnsupported(
                        "This device cannot record video and capture images simultaneously");
            }
        }
    }

    /**
     * PCI bind: Preview + ImageCapture only, at maximum still quality.
     *
     * <p>Deliberately bypasses {@link #tryBindWithFallback} - a two-use-case combination is
     * guaranteed by every camera hardware level, so there is nothing to degrade to, and any
     * additional use case would cost still resolution.
     *
     * <p>Target rotation is pinned to landscape: the phone sits portrait in a windshield
     * mount, but the analysis model expects landscape frames.
     */
    private void bindPciUseCases() {
        preview = new Preview.Builder().build();

        ResolutionSelector.Builder rsBuilder = new ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY);
        if (pciMaxResolution) {
            rsBuilder.setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY);
        } else {
            // Pin near the model's training resolution. HIGHEST_AVAILABLE on a 108/200 MP
            // sensor would bind a stream with multi-second shutter latency and 30 MB files,
            // which collapses the achievable capture interval.
            rsBuilder.setResolutionStrategy(new ResolutionStrategy(
                    PCI_TARGET_RESOLUTION,
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER));
        }

        imageCapture = new ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setJpegQuality(PCI_JPEG_QUALITY)
                .setResolutionSelector(rsBuilder.build())
                .setTargetRotation(Surface.ROTATION_90)
                .build();

        videoCapture = null;
        imageAnalysis = null;
        videoUnsupported = true;   // no video is bound in this mode

        try {
            cameraProvider.unbindAll();
            camera = cameraProvider.bindToLifecycle(
                    this, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture);
            // getResolutionInfo() is only populated once the use case is attached.
            ResolutionInfo info = imageCapture.getResolutionInfo();
            pciResolution = (info != null) ? info.getResolution() : null;
            Log.i(TAG, "PCI bind OK - still resolution=" + pciResolution
                    + " quality=" + PCI_JPEG_QUALITY
                    + " maxResPref=" + pciMaxResolution);
        } catch (Exception e) {
            Log.e(TAG, "PCI bind failed", e);
            if (stateListener != null) {
                stateListener.onVideoUnsupported("Camera could not start in PCI mode");
            }
        }
    }

    /** Actual bound still resolution in PCI mode, or null if not bound / not in PCI mode. */
    @Nullable public Size getPciResolution() { return pciResolution; }

    public int getPciJpegQuality() { return PCI_JPEG_QUALITY; }

    private Quality parseQuality(@Nullable String pref) {
        if ("HD".equals(pref)) return Quality.HD;
        if ("SD".equals(pref)) return Quality.SD;
        return Quality.FHD; // default
    }

    /**
     * Bind use cases with graceful degradation. CameraX device-level limits often
     * cap "concurrent stream" sets at 3, so binding all 4 (Preview +
     * ImageCapture + VideoCapture + ImageAnalysis) fails on many devices.
     *
     * <p>Order of preference:
     * <ol>
     *   <li>All 4 use cases (best UX: live overlay + video + still images)</li>
     *   <li>Drop ImageAnalysis (still get live preview, video, and stills - but
     *       no real-time detection. Detection still happens at image capture time.)</li>
     *   <li>Drop VideoCapture (still get preview + stills + detection)</li>
     *   <li>Just Preview + ImageCapture (most basic survey mode)</li>
     * </ol>
     */
    private void tryBindWithFallback(CameraSelector selector) {
        // Tier 1: try all four.
        if (videoCapture != null && imageAnalysis != null) {
            try {
                camera = cameraProvider.bindToLifecycle(this, selector,
                        preview, imageCapture, videoCapture, imageAnalysis);
                detectionAvailable = true;
                Log.i(TAG, "Bound 4 use cases: Preview + ImageCapture + VideoCapture + ImageAnalysis");
                return;
            } catch (IllegalArgumentException ex) {
                Log.w(TAG, "4-use-case bind failed: " + ex.getMessage());
                // Fall through to tier 2.
            }
        }

        // Tier 2: Preview + ImageCapture + VideoCapture (no live detection).
        if (videoCapture != null) {
            try {
                camera = cameraProvider.bindToLifecycle(this, selector,
                        preview, imageCapture, videoCapture);
                detectionAvailable = false;
                if (imageAnalysis != null) {
                    Log.w(TAG, "ImageAnalysis dropped - device cannot bind 4 use cases. "
                            + "Detection will still run on captured images.");
                    imageAnalysis = null;
                    if (detectionListener != null) {
                        detectionListener.onDetectionUnavailable(
                                "Real-time detection unavailable on this device. "
                                        + "Captured images will still be analyzed.");
                    }
                } else {
                    Log.i(TAG, "Bound 3 use cases: Preview + ImageCapture + VideoCapture");
                }
                return;
            } catch (IllegalArgumentException ex) {
                Log.w(TAG, "Preview+IC+VC bind failed: " + ex.getMessage());
                // Fall through to tier 3.
            }
        }

        // Tier 3: drop VideoCapture instead of ImageAnalysis (when video unsupported but
        // detection requested).
        if (imageAnalysis != null) {
            try {
                camera = cameraProvider.bindToLifecycle(this, selector,
                        preview, imageCapture, imageAnalysis);
                videoUnsupported = true;
                videoCapture = null;
                detectionAvailable = true;
                if (stateListener != null) {
                    stateListener.onVideoUnsupported(
                            "Device cannot bind video alongside detection - continuing with images only");
                }
                Log.i(TAG, "Bound 3 use cases: Preview + ImageCapture + ImageAnalysis");
                return;
            } catch (IllegalArgumentException ex) {
                Log.w(TAG, "Preview+IC+IA bind failed: " + ex.getMessage());
                // Fall through to tier 4.
            }
        }

        // Tier 4: minimal Preview + ImageCapture.
        camera = cameraProvider.bindToLifecycle(this, selector, preview, imageCapture);
        videoUnsupported = (videoCapture != null);
        videoCapture = null;
        if (imageAnalysis != null) {
            imageAnalysis = null;
            detectionAvailable = false;
            if (detectionListener != null) {
                detectionListener.onDetectionUnavailable(
                        "This device cannot run real-time detection.");
            }
        }
        Log.i(TAG, "Bound 2 use cases: Preview + ImageCapture (minimal mode)");
    }

    // ==================== Detection ====================

    /**
     * Initialize the YOLO detector synchronously. Called from a background
     * handler so we don't stall the service start. If init fails (model missing,
     * GPU drivers broken, etc.) the detector is left null and we notify the listener.
     */
    @androidx.annotation.WorkerThread
    private void initYoloDetectorBlocking() {
        if (yoloDetector != null) return;
        try {
            YoloDetector det = new YoloDetector(getApplicationContext());
            det.setConfidenceThreshold(detectionMinConfidence);
            yoloDetector = det;
            Log.i(TAG, "YoloDetector initialized (backend=" + det.getActiveBackend() + ")");
        } catch (Throwable t) {
            Log.e(TAG, "Failed to initialize YoloDetector", t);
            AppErrorLogger.recordError(this, t, TAG);
            yoloDetector = null;
            detectionAvailable = false;
            DetectionListener l = detectionListener;
            if (l != null) {
                l.onDetectionUnavailable("Could not load detection model: " + t.getMessage());
            }
        }
    }

    /**
     * Analyze a single frame from {@link ImageAnalysis}. Runs on the dedicated
     * single-thread {@link #detectionExecutor} so {@code STRATEGY_KEEP_ONLY_LATEST}
     * naturally drops frames whenever inference is slower than camera frame rate.
     *
     * <p>Per-frame allocation is bounded: only the converted bitmap and the
     * returned detections list. The detector itself reuses ByteBuffers internally.
     */
    private void analyzeFrame(@NonNull ImageProxy image) {
        try {
            framesReceived.incrementAndGet();

            if (detectorClosing || yoloDetector == null || videoPaused || !detectionRequested) {
                // Skip silently in the steady-state. Rate-limit a single warning
                // when frames are arriving but the detector is still warming up,
                // so we don't hide pipeline issues entirely.
                long now = System.currentTimeMillis();
                if (now - lastSkipLogMs > 5000L) {
                    lastSkipLogMs = now;
                    Log.d(TAG, "analyzeFrame: skipping (closing=" + detectorClosing
                            + ", detector=" + (yoloDetector != null)
                            + ", paused=" + videoPaused
                            + ", requested=" + detectionRequested + ")");
                }
                return;
            }
            if (!inferenceInFlight.compareAndSet(false, true)) {
                // A previous frame is still being processed - skip this one.
                framesDroppedInFlight.incrementAndGet();
                return;
            }
            try {
                // Double-check after acquiring the inference lock
                if (detectorClosing || yoloDetector == null) {
                    return;
                }
                Bitmap bitmap = ImageProxyConverter.toBitmap(image);
                if (bitmap == null) {
                    Log.w(TAG, "analyzeFrame: toBitmap returned null (fmt=" + image.getFormat() + ")");
                    return;
                }

                List<Detection> dets;
                YoloDetector detector = yoloDetector;
                if (detector == null || detectorClosing) {
                    bitmap.recycle();
                    return;
                }
                try {
                    dets = detector.detect(bitmap, currentLatitude, currentLongitude);
                } finally {
                    bitmap.recycle();
                }

                latestDetections = (dets != null) ? dets : Collections.<Detection>emptyList();

                // Feed the sign inventory from the live stream, not from image
                // capture. Done here rather than in the fragment so tracking keeps
                // running with the screen off or the app backgrounded, and so it
                // works when image capture is disabled entirely.
                try {
                    SurveyManager.getInstance(getApplicationContext())
                            .trackDetections(latestDetections,
                                    currentLatitude, currentLongitude,
                                    System.currentTimeMillis());
                } catch (Throwable t) {
                    Log.e(TAG, "Sign tracking failed for this frame", t);
                }

                // Log once on first processed frame (proves pipeline is alive)
                // and every 100 frames thereafter as a heartbeat. Skip all the
                // empty-detection frames in between to keep logs clean.
                long processed = framesProcessed.incrementAndGet();
                int count = latestDetections.size();
                if (processed == 1 || processed % 100 == 0) {
                    Log.i(TAG, "Detection pipeline alive: processed=" + processed
                            + ", lastInference=" + detector.getLastInferenceMs() + "ms"
                            + ", dropped=" + framesDroppedInFlight.get()
                            + ", lastDetections=" + count);
                }

                DetectionListener l = detectionListener;
                if (l != null) {
                    l.onDetections(latestDetections);
                } else if (processed == 1) {
                    Log.w(TAG, "analyzeFrame: no detection listener set - UI won't update");
                }
            } finally {
                inferenceInFlight.set(false);
            }
        } catch (Throwable t) {
            Log.e(TAG, "analyzeFrame error", t);
            inferenceInFlight.set(false);
        } finally {
            // Always close the proxy so CameraX delivers the next frame.
            image.close();
        }
    }

    // ==================== Recording lifecycle ====================

    @SuppressLint("MissingPermission")
    public void startRecording() {
        if (videoCapture == null || videoUnsupported) {
            Log.d(TAG, "startRecording skipped (video unsupported)");
            return;
        }
        if (activeRecording != null) {
            Log.d(TAG, "startRecording skipped (already recording)");
            return;
        }
        if (currentSurveyId == null) {
            Log.w(TAG, "startRecording without surveyId");
            return;
        }
        
        // Reset the stop flag for the new recording session
        stopRequested = false;

        File dir = new File(getExternalFilesDir(null), "surveys/" + currentSurveyId + "/videos");
        if (!dir.exists() && !dir.mkdirs()) {
            Log.e(TAG, "Failed to create videos dir: " + dir.getAbsolutePath());
            return;
        }
        currentVideoFile = new File(dir, "video_" + System.currentTimeMillis() + ".mp4");

        FileOutputOptions out = new FileOutputOptions.Builder(currentVideoFile)
                .setFileSizeLimit(MAX_FILE_BYTES)
                .build();

        PendingRecording pending = videoCapture.getOutput().prepareRecording(this, out);
        if (audioEnabledForSession && hasRecordAudio()) {
            pending = pending.withAudioEnabled();
        }

        // Run callback on bg thread (off main).
        videoStartMs = System.currentTimeMillis();
        videoTotalPausedMs = 0L;
        videoPauseStartMs = 0L;
        videoPaused = false;

        activeRecording = pending.start(bgHandler::post, this::onVideoEvent);

        // Kick off storage watchdog.
        bgHandler.postDelayed(storageWatchdog, STORAGE_CHECK_MS);

        updateOngoingNotification("Recording video...");
        if (stateListener != null) stateListener.onVideoRecordingStarted(videoStartMs);
        Log.d(TAG, "Recording started: " + currentVideoFile.getAbsolutePath());
    }

    public void pauseRecording() {
        if (activeRecording == null || videoPaused) return;
        try {
            activeRecording.pause();
        } catch (Exception e) {
            Log.w(TAG, "Recording.pause failed", e);
            return;
        }
        videoPaused = true;
        videoPauseStartMs = System.currentTimeMillis();
        updateOngoingNotification("Video paused");
        if (stateListener != null) stateListener.onVideoRecordingPaused();
        Log.d(TAG, "Recording paused");
    }

    public void resumeRecording() {
        if (activeRecording == null || !videoPaused) return;
        try {
            activeRecording.resume();
        } catch (Exception e) {
            Log.w(TAG, "Recording.resume failed", e);
            return;
        }
        videoTotalPausedMs += System.currentTimeMillis() - videoPauseStartMs;
        videoPauseStartMs = 0L;
        videoPaused = false;
        updateOngoingNotification("Recording video...");
        if (stateListener != null) stateListener.onVideoRecordingResumed();
        Log.d(TAG, "Recording resumed");
    }

    public void stopRecording() {
        if (activeRecording == null) return;
        // Mark this as an intentional stop so onVideoEvent knows to tear down the service
        stopRequested = true;
        // Account for paused interval if stopped while paused.
        if (videoPaused && videoPauseStartMs > 0) {
            videoTotalPausedMs += System.currentTimeMillis() - videoPauseStartMs;
            videoPauseStartMs = 0L;
            videoPaused = false;
        }
        try {
            activeRecording.stop();
        } catch (Exception e) {
            Log.w(TAG, "Recording.stop failed", e);
        }
        activeRecording = null;
        Log.d(TAG, "Recording stop requested (intentional)");
    }

    /** Stop recording (if any) AND the service itself. Idempotent. */
    public void stopRecordingAndService() {
        stopRecording();
        // If there's no active Recording (e.g. video was disabled this session)
        // Finalize won't fire; tear ourselves down now.
        if (currentVideoFile == null) {
            stopForegroundCompat();
            stopSelf();
        }
        // Otherwise onVideoEvent(Finalize) will stop us.
    }

    // ==================== Storage watchdog (runs on bg thread) ====================

    private final Runnable storageWatchdog = new Runnable() {
        @Override public void run() {
            if (activeRecording == null) return;
            // While paused, no frames are written, storage isn't growing - re-queue without measuring.
            if (videoPaused) {
                bgHandler.postDelayed(this, STORAGE_CHECK_MS);
                return;
            }
            try {
                File extDir = getExternalFilesDir(null);
                if (extDir == null) {
                    bgHandler.postDelayed(this, STORAGE_CHECK_MS);
                    return;
                }
                long free = new StatFs(extDir.getPath()).getAvailableBytes();
                if (free < CRITICAL_BYTES) {
                    Log.w(TAG, "Storage critical (" + free + " bytes) - stopping recording");
                    try { if (activeRecording != null) activeRecording.stop(); }
                    catch (Exception e) { Log.w(TAG, "Critical stop failed", e); }
                    activeRecording = null;
                    postLowStorageNotification(free);
                } else {
                    bgHandler.postDelayed(this, STORAGE_CHECK_MS);
                }
            } catch (Exception e) {
                Log.w(TAG, "Storage watchdog error", e);
                bgHandler.postDelayed(this, STORAGE_CHECK_MS);
            }
        }
    };

    // ==================== VideoRecordEvent callback (runs on bg thread) ====================

    private void onVideoEvent(VideoRecordEvent event) {
        if (event instanceof VideoRecordEvent.Finalize) {
            VideoRecordEvent.Finalize fin = (VideoRecordEvent.Finalize) event;
            boolean hasError = fin.hasError();
            long durationMs = getRecordingDurationMs();
            long sizeBytes  = currentVideoFile != null ? currentVideoFile.length() : 0L;
            String absPath  = currentVideoFile != null ? currentVideoFile.getAbsolutePath() : null;

            if (hasError) {
                Log.e(TAG, "VideoRecord Finalize error code=" + fin.getError(), fin.getCause());
                if (fin.getCause() != null) {
                    AppErrorLogger.recordError(this, fin.getCause(), TAG);
                } else {
                    AppErrorLogger.recordMessage(this, ErrorKind.ERROR,
                            TAG, "VideoRecord finalize error code=" + fin.getError());
                }
                // Even on most "errors" (e.g. FILE_SIZE_LIMIT_REACHED, INSUFFICIENT_STORAGE)
                // the partial mp4 IS valid and on disk. We still record a result so the user
                // can recover the partial footage.
            } else {
                Log.d(TAG, "Video saved: " + absPath + " size=" + sizeBytes + " dur=" + durationMs);
            }

            // Intentionally NOT copying the mp4 into MediaStore here. The video stays in the
            // app-private surveys/<id>/videos/ directory only - it does NOT appear in the
            // device Gallery / Files / Downloads at survey-end. The user must explicitly tap
            // the "Export Video" button in Survey History to copy or share the file.

            // Persist result on SurveyManager so SurveyResult picks it up at survey-stop.
            try {
                SurveyManager.getInstance(getApplicationContext())
                        .setVideoResult(absPath, durationMs, sizeBytes);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to forward video result to SurveyManager", t);
            }

            if (stateListener != null) {
                stateListener.onVideoRecordingStopped(!hasError, absPath, durationMs, sizeBytes);
            }

            // Only tear down the service if this was an intentional stop requested by the user/fragment.
            // Early finalize events (storage watchdog, file size limit, etc.) should NOT stop the 
            // service - the survey may still need the camera for image capture.
            if (stopRequested) {
                Log.d(TAG, "Intentional stop - tearing down service");
                stopForegroundCompat();
                stopSelf();
            } else {
                // Early finalize (e.g., storage limit reached) - keep service alive for image capture.
                // The survey can continue without video recording.
                Log.w(TAG, "Video finalized early (not intentional stop) - service staying alive for image capture");
            }
        }
    }

    // ==================== Notifications ====================

    private void createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;

        NotificationChannel recording = new NotificationChannel(
                CHANNEL_RECORDING,
                "Survey Recording",
                NotificationManager.IMPORTANCE_LOW);
        recording.setDescription("Persistent ongoing notification while a survey is recording.");
        nm.createNotificationChannel(recording);

        NotificationChannel storage = new NotificationChannel(
                CHANNEL_STORAGE,
                "Survey Storage Alerts",
                NotificationManager.IMPORTANCE_HIGH);
        storage.setDescription("Alerts when survey recording is stopped due to low storage.");
        nm.createNotificationChannel(storage);
    }

    private Notification buildOngoingNotification(String contentText) {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, piFlags);

        return new NotificationCompat.Builder(this, CHANNEL_RECORDING)
                .setSmallIcon(R.drawable.ic_recording)
                .setContentTitle("Paveagent Survey")
                .setContentText(contentText)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(pi)
                .build();
    }

    private void updateOngoingNotification(String contentText) {
        NotificationManagerCompat nm = NotificationManagerCompat.from(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            // Permission missing - the OS-managed FGS notification still shows; skip our update.
            return;
        }
        try {
            nm.notify(NOTIF_ID_RECORDING, buildOngoingNotification(contentText));
        } catch (SecurityException se) {
            Log.w(TAG, "notify denied", se);
        }
    }

    private void postLowStorageNotification(long freeBytes) {
        NotificationManagerCompat nm = NotificationManagerCompat.from(this);
        Notification notif = new NotificationCompat.Builder(this, CHANNEL_STORAGE)
                .setSmallIcon(R.drawable.ic_recording)
                .setContentTitle("Video Recording Stopped")
                .setContentText(String.format(
                        java.util.Locale.US,
                        "Only %d MB free - video saved with partial content",
                        freeBytes / (1024 * 1024)))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "POST_NOTIFICATIONS not granted - cannot post low-storage alert");
            return;
        }
        try {
            nm.notify(NOTIF_ID_STORAGE, notif);
        } catch (SecurityException se) {
            Log.w(TAG, "notify (storage) denied", se);
        }
    }

    private void startSelfInForeground(Notification notif) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                     | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                     | ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
            try {
                startForeground(NOTIF_ID_RECORDING, notif, type);
            } catch (Exception e) {
                Log.w(TAG, "startForeground (typed) failed, retrying untyped", e);
                startForeground(NOTIF_ID_RECORDING, notif);
            }
        } else {
            startForeground(NOTIF_ID_RECORDING, notif);
        }
    }

    @SuppressWarnings("deprecation")
    private void stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(Service.STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
    }

    // ==================== Permission helper ====================

    private boolean hasRecordAudio() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    // ==================== Static entry point used by SurveyManager ====================

    /**
     * Start the foreground service with the given survey configuration.
     * Pulls video-related preferences from {@link android.content.SharedPreferences}.
     *
     * <p>Backwards-compatible overload: detection defaults to disabled.
     */
    public static void startFor(@NonNull Context ctx,
                                @NonNull String surveyId,
                                @NonNull String surveyName,
                                boolean videoEnabled,
                                boolean audioEnabled,
                                @NonNull String videoQuality) {
        startFor(ctx, surveyId, surveyName, videoEnabled, audioEnabled, videoQuality,
                /*detectionEnabled=*/ false, /*minConfidence=*/ 0.5f);
    }

    /**
     * Start the foreground service with detection settings included.
     */
    public static void startFor(@NonNull Context ctx,
                                @NonNull String surveyId,
                                @NonNull String surveyName,
                                boolean videoEnabled,
                                boolean audioEnabled,
                                @NonNull String videoQuality,
                                boolean detectionEnabled,
                                float minConfidence) {
        startFor(ctx, surveyId, surveyName, videoEnabled, audioEnabled, videoQuality,
                detectionEnabled, minConfidence, /*pciMode=*/ false, /*pciMaxResolution=*/ false);
    }

    /**
     * Start the foreground service, optionally in PCI capture mode.
     *
     * <p>In PCI mode the service ignores {@code videoEnabled} and {@code detectionEnabled} and
     * binds only Preview + ImageCapture at maximum still quality.
     */
    public static void startFor(@NonNull Context ctx,
                                @NonNull String surveyId,
                                @NonNull String surveyName,
                                boolean videoEnabled,
                                boolean audioEnabled,
                                @NonNull String videoQuality,
                                boolean detectionEnabled,
                                float minConfidence,
                                boolean pciMode,
                                boolean pciMaxResolution) {
        Intent i = new Intent(ctx, SurveyForegroundService.class);
        i.setAction(ACTION_START);
        i.putExtra(EXTRA_SURVEY_ID, surveyId);
        i.putExtra(EXTRA_SURVEY_NAME, surveyName);
        i.putExtra(EXTRA_VIDEO_ENABLED, videoEnabled);
        i.putExtra(EXTRA_AUDIO_ENABLED, audioEnabled);
        i.putExtra(EXTRA_VIDEO_QUALITY, videoQuality);
        i.putExtra(EXTRA_DETECTION_ENABLED, detectionEnabled);
        i.putExtra(EXTRA_MIN_CONFIDENCE, minConfidence);
        i.putExtra(EXTRA_PCI_MODE, pciMode);
        i.putExtra(EXTRA_PCI_MAX_RESOLUTION, pciMaxResolution);
        ContextCompat.startForegroundService(ctx, i);
    }
}
