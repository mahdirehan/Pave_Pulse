package com.example.vianovaandroid.ui.survey;

import com.example.vianovaandroid.settings.SettingsKeys;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.example.vianovaandroid.R;
import com.example.vianovaandroid.detection.Detection;
import com.example.vianovaandroid.detection.DetectionOverlayDrawer;
import com.example.vianovaandroid.detection.DetectionOverlayView;
import com.example.vianovaandroid.telemetry.AppErrorLogger;
import com.example.vianovaandroid.survey.SurveyForegroundService;
import com.example.vianovaandroid.survey.SurveyManager;
import com.example.vianovaandroid.survey.SurveyStorageTips;
import com.google.android.material.button.MaterialButton;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * ActiveSurveyFragment - The HUD overlay during active survey recording.
 *
 * <p>This fragment is now a thin client over {@link SurveyForegroundService}: it renders the
 * camera preview, displays the HUD, and forwards user actions (pause/resume/stop) to both the
 * {@link SurveyManager} (sensor + GPS state) and the service (CameraX recording). The service
 * owns CameraX and the active {@code Recording}, so the video survives screen-off and
 * activity recreation.
 */
public class ActiveSurveyFragment extends Fragment implements SurveyManager.SurveyDataListener {

    private static final String TAG = "ActiveSurveyFragment";
    private static final String ARG_SURVEY_NAME = "survey_name";
    private static final String ARG_SURVEY_MODE = "survey_mode";

    // Storage thresholds
    private static final long MIN_STORAGE_BYTES         = 100 * 1024 * 1024;          // 100 MB image-only minimum
    private static final long WARNING_STORAGE_BYTES     = 200 * 1024 * 1024;          // 200 MB image-only warning
    private static final long MIN_VIDEO_STORAGE_BYTES   = 1024L * 1024L * 1024L;      // 1 GB pre-flight gate
    private static final int  MAX_RETRY_COUNT           = 3;
    // PCI stills are 4-6 MB each; the image-only floors above are a few seconds of recording.
    private static final long PCI_MIN_STORAGE_BYTES     = 2L * 1024 * 1024 * 1024;     // 2 GB
    private static final long PCI_WARNING_STORAGE_BYTES = 5L * 1024 * 1024 * 1024;     // 5 GB

    // ==================== UI Elements ====================
    private PreviewView cameraPreview;
    private DetectionOverlayView detectionOverlay;
    private TextView textSpeed;
    private TextView textDistance;
    private TextView textDuration;
    private TextView textIriValue;
    private TextView textIriStatus;
    private TextView textIriStats;
    private TextView textGpsSignal;
    private TextView textBattery;
    private TextView textRecordingMode;
    private TextView textVideoTimer;
    private LinearLayout videoRecBadge;
    private ImageView iconGps;
    private View recordingDot;
    private LinearLayout iriValueBox;
    private MaterialButton buttonStop;
    private MaterialButton buttonPause;

    // ==================== State ====================
    private String surveyName;
    private String surveyMode;
    private SurveyManager surveyManager;
    private Handler durationHandler;
    private Runnable durationRunnable;
    private ObjectAnimator pulseAnimator;
    private float maxIRI = 0f;
    private int dataPoints = 0;

    // Image capture stats
    private int imagesCaptured = 0;
    private int captureErrorCount = 0;
    private boolean lowStorageWarningShown = false;
    
    // Mutex to prevent overlapping image captures (OOM prevention for long surveys)
    private final AtomicBoolean captureInProgress = new AtomicBoolean(false);

    // Battery receiver
    private BroadcastReceiver batteryReceiver;

    // ==================== Video state (loaded from SharedPreferences) ====================
    private boolean videoEnabled    = true;  // user toggle (may be flipped off by preflight)
    private boolean audioEnabled    = true;
    private String  videoQuality    = SettingsKeys.DEFAULT_VIDEO_QUALITY;
    private boolean imageCaptureEnabled = true; // user toggle for image capture during survey
    // ==================== PCI capture mode ====================
    /** When on, the survey records high-resolution stills for backend PCI scoring. */
    private boolean pciMode = false;
    private boolean pciMaxResolution = false;
    private float pciIntervalMeters = SettingsKeys.DEFAULT_PCI_CAPTURE_INTERVAL;
    /** Skips since the last pacing warning; the cumulative total lives on SurveyManager. */
    private int pciSkipsSinceWarning = 0;
    private long lastPaceWarnMs = 0L;
    private boolean pciCameraInfoRecorded = false;
    private static final long PACE_WARN_INTERVAL_MS = 30_000L;
    private static final int  PACE_WARN_MIN_SKIPS   = 3;

    private boolean serviceStarted  = false; // true once we've called startForegroundService
    private boolean stopRequested   = false; // true once user taps STOP - delays final teardown until Finalize
    private final ExecutorService ioExec = Executors.newSingleThreadExecutor();

    // ==================== Detection state ====================
    private boolean detectionEnabled = false;
    private boolean showDetectionConfidence = false;
    private float minDetectionConfidence = 0.5f;
    /** Latest detections from ImageAnalysis - drawn onto captured JPEGs. */
    private volatile List<Detection> latestDetections = Collections.emptyList();
    /**
     * Unique physical signs confirmed so far. Cached rather than read on every
     * frame so the HUD is only redrawn when the number actually changes.
     */
    private int lastUniqueSignCount = 0;

    // ==================== Foreground service binding ====================
    @Nullable private SurveyForegroundService boundService;
    private boolean isBound = false;

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            boundService = ((SurveyForegroundService.LocalBinder) binder).getService();
            isBound = true;
            Log.d(TAG, "Bound to SurveyForegroundService");

            // Attach our PreviewView surface to the service-owned Preview use case.
            attachPreviewSurfaceIfReady();

            // Listen for video state transitions to drive the HUD and stop coordination.
            boundService.setStateListener(videoStateListener);

            // Listen for detection results.
            if (detectionEnabled) {
                boundService.setDetectionListener(detectionListener);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            Log.d(TAG, "SurveyForegroundService disconnected");
            boundService = null;
            isBound = false;
        }
    };

    /**
     * Receive YOLO detection results from the service. Runs on the detection
     * executor, so we marshal back to the main thread to update the overlay.
     * Detections are also forwarded to {@link SurveyManager} for metadata logging.
     */
    private final SurveyForegroundService.DetectionListener detectionListener =
            new SurveyForegroundService.DetectionListener() {
        @Override
        public void onDetections(@NonNull List<Detection> detections) {
            // Cache for use by the next image capture.
            latestDetections = detections;

            // NOTE: Do NOT log live-stream detections here. Detections are logged
            // per captured image (with imageReference) in onImageCaptureSucceeded so
            // every CSV row maps 1-to-1 with a saved JPEG. Logging here would produce
            // duplicate null-imageReference rows at 5–30 fps for every sign the live
            // analyzer sees, inflating the detection count in the exported CSV/Excel.

            // The sign inventory is fed by the service itself (SurveyManager
            // .trackDetections), not from here - it must keep running when this
            // fragment is backgrounded. We only read the resulting count for the HUD.
            if (surveyManager != null) {
                int unique = surveyManager.getUniqueSignCount();
                if (unique != lastUniqueSignCount) {
                    lastUniqueSignCount = unique;
                    updateImageStats();
                }
            }

            // Update the on-screen overlay on the UI thread.
            postOnUi(() -> {
                if (detectionOverlay != null) {
                    detectionOverlay.setDetections(detections);
                }
            });
        }

        @Override
        public void onDetectionUnavailable(@NonNull String reason) {
            postOnUi(() -> {
                if (getContext() != null) {
                    Toast.makeText(requireContext(),
                            "Sign detection: " + reason, Toast.LENGTH_LONG).show();
                }
                if (detectionOverlay != null) {
                    detectionOverlay.clear();
                }
            });
        }
    };

    private final SurveyForegroundService.VideoStateListener videoStateListener =
            new SurveyForegroundService.VideoStateListener() {
        @Override public void onVideoRecordingStarted(long startTimeMs) {
            postOnUi(() -> updateVideoBadge());
        }
        @Override public void onVideoRecordingPaused() {
            postOnUi(() -> updateVideoBadge());
        }
        @Override public void onVideoRecordingResumed() {
            postOnUi(() -> updateVideoBadge());
        }
        @Override
        public void onVideoRecordingStopped(boolean success, @Nullable String filePath,
                                            long durationMs, long sizeBytes) {
            postOnUi(() -> {
                updateVideoBadge();
                if (stopRequested) {
                    // User asked to stop; now that video is finalized, propagate survey stop result.
                    stopRequested = false;
                    finishSurveyAfterVideoStop();
                }
            });
        }
        @Override public void onVideoUnsupported(String reason) {
            postOnUi(() -> {
                if (getContext() != null) {
                    Toast.makeText(requireContext(),
                            "Video unsupported: " + reason + ". Continuing with images only.",
                            Toast.LENGTH_LONG).show();
                }
                videoEnabled = false;
                updateVideoBadge();
            });
        }
    };

    // ==================== Listener ====================
    public interface ActiveSurveyListener {
        void onSurveyComplete(SurveyManager.SurveyResult result);
        void onSurveyCancelled();
    }

    private ActiveSurveyListener listener;

    public ActiveSurveyFragment() {}

    public static ActiveSurveyFragment newInstance(String surveyName, String surveyMode) {
        ActiveSurveyFragment fragment = new ActiveSurveyFragment();
        Bundle args = new Bundle();
        args.putString(ARG_SURVEY_NAME, surveyName);
        args.putString(ARG_SURVEY_MODE, surveyMode);
        fragment.setArguments(args);
        return fragment;
    }

    public void setListener(ActiveSurveyListener listener) {
        this.listener = listener;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            surveyName = getArguments().getString(ARG_SURVEY_NAME, "Survey");
            surveyMode = getArguments().getString(ARG_SURVEY_MODE, "IRI");
        }

        surveyManager = SurveyManager.getInstance(requireContext());
        surveyManager.setListener(this);

        // Load video preferences once at fragment creation.
        SharedPreferences prefs = requireContext()
                .getSharedPreferences("survey_settings", Context.MODE_PRIVATE);
        videoEnabled = prefs.getBoolean(SettingsKeys.KEY_ENABLE_VIDEO, true);
        audioEnabled = prefs.getBoolean(SettingsKeys.KEY_ENABLE_VIDEO_AUDIO, true);
        videoQuality = prefs.getString(SettingsKeys.KEY_VIDEO_QUALITY,
                SettingsKeys.DEFAULT_VIDEO_QUALITY);
        imageCaptureEnabled = prefs.getBoolean(SettingsKeys.KEY_ENABLE_IMAGE_CAPTURE, true);

        // Detection preferences (default ON so users discover the feature)
        detectionEnabled = prefs.getBoolean(SettingsKeys.KEY_ENABLE_DETECTION, true);
        showDetectionConfidence = prefs.getBoolean(SettingsKeys.KEY_SHOW_CONFIDENCE, false);
        minDetectionConfidence = prefs.getFloat(SettingsKeys.KEY_MIN_CONFIDENCE, 0.5f);

        // PCI capture mode. Video and detection are mutually exclusive with it: the detection
        // path re-encodes the JPEG at q85 and draws boxes into the pixels, and binding
        // VideoCapture costs still resolution on most devices. Clear them here, before the
        // service and the preflight storage gate read them.
        pciMode = prefs.getBoolean(SettingsKeys.KEY_PCI_MODE, false);
        if (pciMode) {
            pciMaxResolution = prefs.getBoolean(SettingsKeys.KEY_PCI_MAX_RESOLUTION, false);
            pciIntervalMeters = prefs.getFloat(SettingsKeys.KEY_PCI_CAPTURE_INTERVAL,
                    SettingsKeys.DEFAULT_PCI_CAPTURE_INTERVAL);
            imageCaptureEnabled = true;   // PCI mode is image capture; the toggle cannot veto it
            Log.i(TAG, String.format(Locale.US,
                    "PCI mode ON - forcing video/detection off (was video=%s detection=%s), "
                            + "interval=%.1fm maxRes=%s",
                    videoEnabled, detectionEnabled, pciIntervalMeters, pciMaxResolution));
            videoEnabled = false;
            audioEnabled = false;
            detectionEnabled = false;
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_active_survey, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        initializeViews(view);
        setupClickListeners();
        setupBatteryMonitor();
        startRecordingAnimation();
        startDurationTimer();

        textRecordingMode.setText(recordingModeLabel());

        // Preflight storage gate (off-main-thread StatFs), then start service + survey.
        preflightVideoStorage(this::startSurveyAndService);
    }

    // ==================== Pre-flight storage check ====================

    private void preflightVideoStorage(Runnable proceed) {
        ioExec.execute(() -> {
            final long freeBytes = SurveyStorageTips.getAvailableBytes(requireContext());

            postOnUi(() -> {
                SurveyStorageTips.StorageEstimate estimate =
                        SurveyStorageTips.estimateStorageNeeds(requireContext());
                long freeMb = freeBytes / (1024 * 1024);
                long estimateMb = estimate.totalBytes / (1024 * 1024);

                Log.d(TAG, String.format(Locale.US,
                        "Storage check: free=%dMB, estimated=%dMB (video=%s, images=%s)",
                        freeMb, estimateMb,
                        videoEnabled ? "on" : "off",
                        imageCaptureEnabled ? "on" : "off"));

                if (videoEnabled && freeBytes < MIN_VIDEO_STORAGE_BYTES) {
                    new AlertDialog.Builder(requireContext())
                            .setTitle("Not Enough Storage for Video")
                            .setMessage(String.format(Locale.US,
                                    "Only %d MB free. Video typically needs ~1 GB for a 30-minute survey." +
                                    "\n\nContinue without video, or cancel the survey and free up space?",
                                    freeMb))
                            .setPositiveButton("Continue Without Video", (d, w) -> {
                                videoEnabled = false;
                                proceed.run();
                            })
                            .setNegativeButton("Cancel Survey", (d, w) -> {
                                if (listener != null) listener.onSurveyCancelled();
                            })
                            .setCancelable(false)
                            .show();
                    return;
                }

                proceed.run();
            });
        });
    }

    // ==================== Survey + service start ====================

    private void startSurveyAndService() {
        if (!isAdded()) return;

        // 1. Start sensor + GPS recording (this sets currentSurveyId on the manager).
        surveyManager.startSurvey(surveyName);
        String surveyId = surveyManager.getCurrentSurveyId();

        // 2. Start the foreground service. It owns CameraX and (optionally) the video Recording.
        SurveyForegroundService.startFor(requireContext(),
                surveyId, surveyName, videoEnabled, audioEnabled, videoQuality,
                detectionEnabled, minDetectionConfidence, pciMode, pciMaxResolution);
        serviceStarted = true;

        // 3. Bind to the service so we can get the Preview + ImageCapture handles.
        Intent intent = new Intent(requireContext(), SurveyForegroundService.class);
        requireContext().bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE);
    }

    private void attachPreviewSurfaceIfReady() {
        if (boundService == null || cameraPreview == null) return;
        Preview p = boundService.getPreview();
        if (p != null) {
            p.setSurfaceProvider(cameraPreview.getSurfaceProvider());
            Log.d(TAG, "Preview surface attached to service Preview");
        } else {
            // Service hasn't finished initCameraX yet; retry shortly.
            cameraPreview.post(this::attachPreviewSurfaceIfReady);
        }
    }

    // ==================== View setup ====================

    private void initializeViews(View view) {
        cameraPreview     = view.findViewById(R.id.cameraPreview);
        detectionOverlay  = view.findViewById(R.id.detectionOverlay);
        if (detectionOverlay != null) {
            detectionOverlay.setShowConfidence(showDetectionConfidence);
        }
        textSpeed         = view.findViewById(R.id.textSpeed);
        textDistance      = view.findViewById(R.id.textDistance);
        textDuration      = view.findViewById(R.id.textDuration);
        textIriValue      = view.findViewById(R.id.textIriValue);
        textIriStatus     = view.findViewById(R.id.textIriStatus);
        textIriStats      = view.findViewById(R.id.textIriStats);
        textGpsSignal     = view.findViewById(R.id.textGpsSignal);
        textBattery       = view.findViewById(R.id.textBattery);
        textRecordingMode = view.findViewById(R.id.textRecordingMode);
        textVideoTimer    = view.findViewById(R.id.textVideoTimer);
        videoRecBadge     = view.findViewById(R.id.videoRecBadge);
        iconGps           = view.findViewById(R.id.iconGps);
        recordingDot      = view.findViewById(R.id.recordingDot);
        iriValueBox       = view.findViewById(R.id.iriValueBox);
        buttonStop        = view.findViewById(R.id.buttonStop);
        buttonPause       = view.findViewById(R.id.buttonPause);
    }

    private void setupClickListeners() {
        buttonStop.setOnClickListener(v -> requestStopSurvey());
        buttonPause.setOnClickListener(v -> togglePause());
    }

    // ==================== Pause / Resume ====================

    /**
     * Toggles manual pause/resume. HUD and video sync happen in {@link #onPauseStateChanged}.
     */
    private void togglePause() {
        if (surveyManager.isPaused()) {
            surveyManager.resumeSurvey();
            Toast.makeText(requireContext(), "Survey Resumed", Toast.LENGTH_SHORT).show();
        } else {
            surveyManager.pauseSurvey();
            Toast.makeText(requireContext(), "Survey Paused", Toast.LENGTH_SHORT).show();
        }
    }

    private void updatePauseUi(boolean isPaused, boolean isAutoPaused) {
        if (isPaused) {
            buttonPause.setText("RESUME");
            buttonPause.setIconResource(R.drawable.ic_play_arrow);
            if (isAutoPaused) {
                textRecordingMode.setText(R.string.auto_pause_hud_label);
                textRecordingMode.setBackgroundResource(R.drawable.bg_auto_pause_pill);
                textRecordingMode.setAlpha(1f);
                textRecordingMode.setPadding(
                        dpToPx(12), dpToPx(4), dpToPx(12), dpToPx(4));
            } else {
                textRecordingMode.setText("SURVEY PAUSED");
                textRecordingMode.setBackground(null);
                textRecordingMode.setAlpha(0.5f);
                textRecordingMode.setPadding(0, 0, 0, 0);
            }
            if (pulseAnimator != null) {
                pulseAnimator.cancel();
            }
            recordingDot.setAlpha(0.5f);
        } else {
            buttonPause.setText("PAUSE");
            buttonPause.setIconResource(R.drawable.ic_pause);
            textRecordingMode.setText(recordingModeLabel());
            textRecordingMode.setBackground(null);
            textRecordingMode.setAlpha(0.5f);
            textRecordingMode.setPadding(0, 0, 0, 0);
            if (pulseAnimator != null && !pulseAnimator.isRunning()) {
                pulseAnimator.start();
            }
            recordingDot.setAlpha(1f);
        }
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    // ==================== Stop coordination ====================

    /**
     * Initiate stop. If video is recording, we stop it first and wait for the Finalize
     * callback before finalizing the survey result - so SurveyResult.videoFilePath is
     * populated. If video is not recording, we finalize immediately.
     */
    private void requestStopSurvey() {
        if (boundService != null && boundService.isRecording()) {
            stopRequested = true;
            boundService.stopRecording();
            // Disable buttons to prevent double-tap during the brief finalize window.
            buttonStop.setEnabled(false);
            buttonPause.setEnabled(false);
            // Safety net: if Finalize doesn't arrive within 5 s, finalize anyway.
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (stopRequested) {
                    Log.w(TAG, "Video Finalize timeout - finalizing survey anyway");
                    stopRequested = false;
                    finishSurveyAfterVideoStop();
                }
            }, 5_000L);
        } else {
            finishSurveyAfterVideoStop();
        }
    }

    private void finishSurveyAfterVideoStop() {
        SurveyManager.SurveyResult result = surveyManager.stopSurvey();
        // Ensure the foreground service is torn down even if it didn't self-stop
        // (e.g. when video was disabled this session).
        if (serviceStarted) {
            try {
                requireContext().stopService(
                        new Intent(requireContext(), SurveyForegroundService.class));
            } catch (Exception e) {
                Log.w(TAG, "stopService failed", e);
            }
        }
        if (result != null && listener != null) {
            listener.onSurveyComplete(result);
        }
    }

    // ==================== Storage management (image capture path) ====================

    private boolean checkStorageAvailability() {
        try {
            File storageDir = requireContext().getExternalFilesDir(null);
            if (storageDir == null) {
                Log.e(TAG, "External files directory not available");
                return false;
            }
            StatFs stat = new StatFs(storageDir.getPath());
            long availableBytes = stat.getAvailableBytes();

            // PCI stills are 4-6 MB each at a few metres' spacing, so the 100 MB image-only
            // floor buys only seconds of recording before writes start failing mid-survey.
            long minBytes = pciMode ? PCI_MIN_STORAGE_BYTES : MIN_STORAGE_BYTES;
            long warnBytes = pciMode ? PCI_WARNING_STORAGE_BYTES : WARNING_STORAGE_BYTES;

            if (availableBytes < minBytes) {
                showLowStorageDialog(minBytes);
                return false;
            } else if (availableBytes < warnBytes && !lowStorageWarningShown) {
                showStorageWarning(warnBytes);
                lowStorageWarningShown = true;
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Error checking storage", e);
            AppErrorLogger.recordError(requireContext(), e, TAG);
            return true;
        }
    }

    private void showLowStorageDialog(long thresholdBytes) {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() ->
                new AlertDialog.Builder(requireContext())
                    .setTitle("Low Storage")
                    .setMessage(String.format(Locale.US,
                            "Device storage is critically low (< %s). Image capture has been "
                                    + "paused to prevent data loss. Please free up space.",
                            formatBytes(thresholdBytes)))
                    .setPositiveButton("OK", null)
                    .show());
    }

    private void showStorageWarning(long thresholdBytes) {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() ->
                Toast.makeText(requireContext(),
                        String.format(Locale.US, "Warning: Storage running low (< %s)",
                                formatBytes(thresholdBytes)),
                        Toast.LENGTH_LONG).show());
    }

    private static String formatBytes(long bytes) {
        long mb = bytes / (1024 * 1024);
        return (mb >= 1024)
                ? String.format(Locale.US, "%.1f GB", mb / 1024f)
                : String.format(Locale.US, "%d MB", mb);
    }

    // ==================== Image capture ====================

    /**
     * Capture and save an image using the service-owned ImageCapture. Filename includes
     * timestamp + GPS coords + accuracy so it can be matched to interval segments.
     *
     * <p>When detection is enabled we always capture to memory, run a fresh YOLO
     * inference on the actual captured frame, then burn the resulting boxes +
     * labels into the JPEG before writing. This avoids the stale-cache problem
     * where {@link #latestDetections} (from the 640x480 analysis pipeline) does
     * not match what's in the higher-resolution capture - either because no
     * recent analysis frame contained signs, or because the camera moved
     * between the last analysis frame and this capture.
     *
     * <p>When detection is disabled we use the fast direct-to-disk path with no
     * decode/encode overhead.
     */
    private void captureAndSaveImage(Location location, String surveyId) {
        // Mutex to prevent overlapping captures which can cause OOM on long surveys
        if (!captureInProgress.compareAndSet(false, true)) {
            // The distance threshold fired while the previous shot was still being written.
            // This is the only path where a trigger produces no image, so it is the only
            // place a skip is counted - the imageCapture==null branch below is a bind
            // failure, a different fault class.
            if (pciMode) {
                surveyManager.notePciSkippedTrigger();
                pciSkipsSinceWarning++;
                maybeWarnTooFastForPci();
            }
            Log.d(TAG, "Capture already in progress, skipping trigger");
            return;
        }
        
        ImageCapture imageCapture = boundService != null ? boundService.getImageCapture() : null;
        if (imageCapture == null) {
            Log.e(TAG, "ImageCapture not available (service not bound yet)");
            captureInProgress.set(false);
            return;
        }

        File imagesDir = new File(requireContext().getExternalFilesDir(null),
                "surveys/" + surveyId + "/images");
        if (!imagesDir.exists() && !imagesDir.mkdirs()) {
            Log.e(TAG, "Failed to create images dir");
            captureInProgress.set(false);
            return;
        }

        String filename = String.format(Locale.US,
                "img_%d_%.6f_%.6f_%.1fm.jpg",
                System.currentTimeMillis(),
                location.getLatitude(),
                location.getLongitude(),
                location.getAccuracy());

        final File photoFile = new File(imagesDir, filename);

        if (!detectionEnabled) {
            // Fast path: write straight to disk via OutputFileOptions. CameraX streams the
            // HAL's JPEG bytes through untouched, so the sensor's own EXIF survives; passing
            // Metadata with a location makes it inject GPS tags during that write, with no
            // re-encode and no second pass over the file.
            ImageCapture.Metadata metadata = new ImageCapture.Metadata();
            metadata.setLocation(location);
            ImageCapture.OutputFileOptions outputOptions =
                    new ImageCapture.OutputFileOptions.Builder(photoFile)
                            .setMetadata(metadata)
                            .build();
            final Location capturedLoc = location; // Capture for callback
            final float headingDeg = surveyManager.getHeadingDegrees();
            final String headingSource = SurveyManager.headingSourceFor(headingDeg);
            // elapsedRealtime, not currentTimeMillis: an NTP step mid-survey would poison the
            // latency EMA that the adaptive interval depends on.
            final long shutterMs = SystemClock.elapsedRealtime();
            imageCapture.takePicture(outputOptions,
                    ContextCompat.getMainExecutor(requireContext()),
                    new ImageCapture.OnImageSavedCallback() {
                        @Override
                        public void onImageSaved(@NonNull ImageCapture.OutputFileResults output) {
                            long latencyMs = SystemClock.elapsedRealtime() - shutterMs;
                            onImageCaptureSucceeded(filename, Collections.<Detection>emptyList(),
                                    capturedLoc, headingDeg, headingSource, latencyMs);
                        }

                        @Override
                        public void onError(@NonNull ImageCaptureException exception) {
                            onImageCaptureFailed(exception, location, surveyId);
                        }
                    });
            return;
        }

        // Detection-enabled path: capture to memory, run fresh YOLO on the actual
        // captured frame, draw boxes, then write JPEG ourselves.
        imageCapture.takePicture(ioExec, new ImageCapture.OnImageCapturedCallback() {
            @Override
            public void onCaptureSuccess(@NonNull androidx.camera.core.ImageProxy image) {
                final Bitmap base;
                try {
                    base = imageProxyToJpegBitmap(image);
                } finally {
                    image.close();
                }
                if (base == null) {
                    captureInProgress.set(false);
                    postOnUi(() -> Log.w(TAG, "Bitmap conversion failed for " + filename));
                    return;
                }
                annotateAndSaveCapture(base, photoFile, filename, location);
            }

            @Override
            public void onError(@NonNull ImageCaptureException exception) {
                postOnUi(() -> onImageCaptureFailed(exception, location, surveyId));
            }
        });
    }

    /**
     * Run a one-shot YOLO inference on the captured bitmap, draw detections onto
     * a copy, and write the result as JPEG. Bitmap lifecycle is managed across
     * thread hops: ioExec -> detectionExecutor (via service) -> ioExec.
     */
    private void annotateAndSaveCapture(@NonNull final Bitmap captured,
                                        @NonNull final File photoFile,
                                        @NonNull final String filename,
                                        @NonNull final Location location) {
        if (boundService == null) {
            // Service vanished between trigger and now. Use the most recent live-stream
            // detections as a best-effort fallback so the image is still annotated.
            List<Detection> fallback = latestDetections;
            Log.d(TAG, "annotateAndSaveCapture: no service, using latestDetections as fallback (count=" + fallback.size() + ")");
            ioExec.execute(() -> drawAndWriteCapture(captured, fallback, photoFile, filename, location));
            return;
        }

        boundService.detectOnBitmap(captured, location.getLatitude(), location.getLongitude(),
                new SurveyForegroundService.CaptureDetectionCallback() {
                    @Override
                    public void onResult(@NonNull List<Detection> freshDetections) {
                        // If the fresh inference returned nothing (model unavailable, GPU busy,
                        // etc.) fall back to the most recent live-stream detections so the
                        // saved JPEG is not left unannotated when signs were visible on screen.
                        List<Detection> toUse = freshDetections;
                        if (toUse.isEmpty() && !latestDetections.isEmpty()) {
                            toUse = latestDetections;
                            Log.d(TAG, "annotateAndSaveCapture: fresh inference empty, using latestDetections (count=" + toUse.size() + ")");
                        }
                        Log.d(TAG, "annotateAndSaveCapture: saving with " + toUse.size() + " detection(s) for " + filename);
                        final List<Detection> detsForDraw = toUse;
                        // Hop back to ioExec so drawing + IO don't run on the
                        // single-threaded detection executor (which would block
                        // the live analysis pipeline).
                        ioExec.execute(() -> drawAndWriteCapture(
                                captured, detsForDraw, photoFile, filename, location));
                    }
                });
    }

    /** Final stage: draw boxes onto bitmap, write JPEG, recycle, notify UI. Runs on ioExec. */
    private void drawAndWriteCapture(@NonNull Bitmap captured,
                                     @NonNull List<Detection> detections,
                                     @NonNull File photoFile,
                                     @NonNull String filename,
                                     @NonNull Location location) {
        try {
            Bitmap annotated = drawDetectionsOnBitmap(captured, detections);
            boolean wrote = writeJpegToFile(requireContext(), annotated, photoFile, /*quality=*/ 85);
            if (annotated != captured) annotated.recycle();
            captured.recycle();

            if (wrote) {
                final Location capturedLoc = location; // Capture for callback
                postOnUi(() -> onImageCaptureSucceeded(filename, detections, capturedLoc));
            } else {
                captureInProgress.set(false);
                postOnUi(() -> Log.e(TAG, "Failed to write annotated JPEG: " + filename));
            }
        } catch (Throwable t) {
            captureInProgress.set(false);
            Log.e(TAG, "Error annotating capture " + filename, t);
            AppErrorLogger.recordError(requireContext(), t, TAG);
            if (!captured.isRecycled()) captured.recycle();
        }
    }

    private void onImageCaptureSucceeded(String filename, List<Detection> detsAtCapture,
                                         @Nullable Location capturedLocation) {
        onImageCaptureSucceeded(filename, detsAtCapture, capturedLocation,
                Float.NaN, null, 0L);
    }

    private void onImageCaptureSucceeded(String filename, List<Detection> detsAtCapture,
                                         @Nullable Location capturedLocation,
                                         float headingDeg, @Nullable String headingSource,
                                         long captureLatencyMs) {
        // Release capture mutex so next capture can proceed
        captureInProgress.set(false);

        imagesCaptured++;
        // Record the still format once, at the first capture - getResolutionInfo() is only
        // populated after the use case is attached, which is well after onServiceConnected.
        if (pciMode && !pciCameraInfoRecorded && boundService != null) {
            android.util.Size res = boundService.getPciResolution();
            surveyManager.setPciCameraInfo(
                    res != null ? res.getWidth() + "x" + res.getHeight() : null,
                    boundService.getPciJpegQuality());
            pciCameraInfoRecorded = true;
            Log.i(TAG, "PCI still format recorded: " + res
                    + " q" + boundService.getPciJpegQuality());
        }
        // Use the new confirmation method which updates lastCaptureLocation only on success.
        // In PCI mode this also emits the pci.jsonl record and feeds the adaptive interval.
        surveyManager.confirmImageCaptureSuccess(capturedLocation, filename,
                headingDeg, headingSource, captureLatencyMs);
        // Reset error count on successful capture so we get fresh retries for future errors
        captureErrorCount = 0;
        
        Log.d(TAG, String.format("Image captured: %s (total: %d)", filename, imagesCaptured));
        // Re-stamp the most recent detections with the image filename so the
        // CSV export can link rows back to the image they belong to.
        if (surveyManager != null && detsAtCapture != null && !detsAtCapture.isEmpty()) {
            surveyManager.logDetections(detsAtCapture, filename);
        }
        provideCaptureFeedback();
        updateImageStats();
    }

    /**
     * Warn when the vehicle is outrunning the shutter. The adaptive interval already keeps
     * coverage uniform by widening the spacing, so this is advisory: it tells the driver what
     * speed would actually deliver the interval they configured.
     *
     * <p>Throttled hard - a single skip at a junction must not nag, and a driver cannot read
     * a toast that fires every few seconds.
     */
    private void maybeWarnTooFastForPci() {
        if (pciSkipsSinceWarning < PACE_WARN_MIN_SKIPS) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastPaceWarnMs < PACE_WARN_INTERVAL_MS) return;
        lastPaceWarnMs = now;
        pciSkipsSinceWarning = 0;

        float sustainableKmh = surveyManager.getSustainablePciSpeedKmh();
        if (Float.isNaN(sustainableKmh)) return;
        postOnUi(() -> {
            if (getContext() == null) return;
            Toast.makeText(requireContext(), String.format(Locale.US,
                            "Too fast for %.1f m spacing - slow to about %.0f km/h",
                            pciIntervalMeters, sustainableKmh),
                    Toast.LENGTH_LONG).show();
        });
    }

    private void onImageCaptureFailed(ImageCaptureException exception, Location location,
                                       String surveyId) {
        // Release capture mutex so next capture can proceed (or retry can acquire it)
        captureInProgress.set(false);
        
        captureErrorCount++;
        Log.e(TAG, "Image capture failed: " + exception.getMessage(), exception);
        if (isTransientError(exception) && captureErrorCount < MAX_RETRY_COUNT) {
            new Handler(Looper.getMainLooper()).postDelayed(
                    () -> captureAndSaveImage(location, surveyId), 1000);
        } else {
            AppErrorLogger.recordError(requireContext(), exception, TAG);
        }
    }

    /**
     * Pull JPEG bytes out of an {@link androidx.camera.core.ImageProxy} (which
     * uses {@code ImageFormat.JPEG} for {@code OnImageCapturedCallback}) and
     * decode into a software Bitmap that we can mutate.
     */
    @Nullable
    private static Bitmap imageProxyToJpegBitmap(@NonNull androidx.camera.core.ImageProxy image) {
        if (image.getFormat() != android.graphics.ImageFormat.JPEG) {
            // Some devices return YUV here - use the converter.
            return com.example.vianovaandroid.detection.ImageProxyConverter.toBitmap(image);
        }
        java.nio.ByteBuffer buffer = image.getPlanes()[0].getBuffer();
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        Bitmap raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        if (raw == null) return null;
        int rotation = image.getImageInfo().getRotationDegrees();
        if (rotation != 0) {
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.postRotate(rotation);
            Bitmap rotated = Bitmap.createBitmap(raw, 0, 0,
                    raw.getWidth(), raw.getHeight(), m, true);
            if (rotated != raw) raw.recycle();
            return rotated;
        }
        return raw;
    }

    /**
     * Draw bounding boxes + labels for each detection onto a copy of the source
     * bitmap. Delegates to {@link DetectionOverlayDrawer} so the live preview,
     * saved JPEGs, and the rendered MP4 all use identical styling.
     */
    @NonNull
    private Bitmap drawDetectionsOnBitmap(@NonNull Bitmap src,
                                          @NonNull List<Detection> detections) {
        return DetectionOverlayDrawer.drawOnBitmap(src, detections, showDetectionConfidence);
    }

    private static boolean writeJpegToFile(@NonNull Context context,
                                           @NonNull Bitmap bitmap,
                                           @NonNull File outFile, int quality) {
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            return bitmap.compress(Bitmap.CompressFormat.JPEG, quality, fos);
        } catch (IOException e) {
            Log.e(TAG, "writeJpegToFile failed", e);
            AppErrorLogger.recordError(context, e, TAG);
            return false;
        }
    }

    private boolean isTransientError(ImageCaptureException exception) {
        String message = exception.getMessage();
        if (message != null) {
            String lowerMessage = message.toLowerCase(Locale.US);
            if (lowerMessage.contains("storage")
                    || lowerMessage.contains("no space")
                    || lowerMessage.contains("invalid")) {
                return false;
            }
        }
        return true;
    }

    private void provideCaptureFeedback() {
        try {
            Vibrator vibrator = (Vibrator) requireContext().getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator != null && vibrator.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(50, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    vibrator.vibrate(50);
                }
            }
        } catch (Exception ignored) {}
    }

    private void updateImageStats() {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() -> {
            String stats = String.format(Locale.US,
                    "MAX IRI: %.1f \u2022 IMAGES: %d", maxIRI, imagesCaptured);
            if (detectionEnabled) {
                // Unique physical signs, not raw detections - this is the number that
                // ends up in signs.json.
                stats += String.format(Locale.US, " \u2022 SIGNS: %d", lastUniqueSignCount);
            }
            textIriStats.setText(stats);
            if (pciMode && !surveyManager.isPaused()) {
                // Keep the effective spacing visible - a driver cannot read a 3 s toast.
                textRecordingMode.setText(recordingModeLabel());
            }
        });
    }

    /**
     * HUD label for the recording state. In PCI mode this doubles as the mode indicator and
     * the live pacing readout, so the operator can see at a glance that they are in PCI mode
     * and whether the camera is keeping up with the configured interval.
     */
    private String recordingModeLabel() {
        if (!pciMode) {
            return "Recording " + surveyMode.toUpperCase(Locale.US);
        }
        float effective = surveyManager.getEffectiveCaptureIntervalMeters();
        String spacing = (effective > pciIntervalMeters + 0.05f)
                ? String.format(Locale.US, "%.1f m (auto)", effective)
                : String.format(Locale.US, "%.1f m", pciIntervalMeters);
        return String.format(Locale.US, "Recording PCI \u00b7 %s \u00b7 %d imgs",
                spacing, imagesCaptured);
    }

    // ==================== Battery monitor ====================

    private void setupBatteryMonitor() {
        batteryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                int batteryPct = (int) ((level / (float) scale) * 100);
                textBattery.setText(batteryPct + "%");
            }
        };
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        requireContext().registerReceiver(batteryReceiver, filter);
    }

    // ==================== Recording dot pulse animation ====================

    private void startRecordingAnimation() {
        pulseAnimator = ObjectAnimator.ofFloat(recordingDot, "alpha", 1f, 0.3f);
        pulseAnimator.setDuration(500);
        pulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
        pulseAnimator.setRepeatMode(ValueAnimator.REVERSE);
        pulseAnimator.setInterpolator(new LinearInterpolator());
        pulseAnimator.start();
    }

    // ==================== Duration timer (and VIDEO REC ticker) ====================

    private void startDurationTimer() {
        durationHandler = new Handler(Looper.getMainLooper());
        durationRunnable = new Runnable() {
            @Override
            public void run() {
                long duration = surveyManager.getCurrentDuration();
                textDuration.setText(formatDuration(duration));
                updateVideoBadge();
                durationHandler.postDelayed(this, 1000);
            }
        };
        durationHandler.post(durationRunnable);
    }

    /**
     * Refreshes the VIDEO REC pill - hidden when not recording, red while actively
     * writing frames, orange while paused. The displayed duration excludes paused
     * intervals so it matches the actual mp4 duration.
     */
    private void updateVideoBadge() {
        if (videoRecBadge == null) return;
        if (boundService == null || !boundService.isRecording()) {
            videoRecBadge.setVisibility(View.GONE);
            return;
        }
        long durSec = boundService.getRecordingDurationMs() / 1000L;
        boolean paused = boundService.isPaused();
        if (textVideoTimer != null) {
            textVideoTimer.setText((paused ? "VIDEO PAUSED " : "VIDEO ") + formatDuration(durSec));
        }
        int bg = paused ? R.drawable.bg_video_paused_pill : R.drawable.bg_video_rec_pill;
        videoRecBadge.setBackgroundResource(bg);
        videoRecBadge.setVisibility(View.VISIBLE);
    }

    private String formatDuration(long seconds) {
        long mins = seconds / 60;
        long secs = seconds % 60;
        return String.format(Locale.US, "%02d:%02d", mins, secs);
    }

    // ==================== IRI color ====================

    private void updateIRIColor(float iri) {
        int colorRes;
        if (iri < 2.0f) colorRes = R.color.iri_good;
        else if (iri < 4.0f) colorRes = R.color.iri_fair;
        else if (iri < 6.0f) colorRes = R.color.iri_poor;
        else colorRes = R.color.iri_very_poor;
        int color = ContextCompat.getColor(requireContext(), colorRes);
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(16 * getResources().getDisplayMetrics().density);
        iriValueBox.setBackground(background);
    }

    // ==================== SurveyDataListener ====================

    @Override
    public void onPauseStateChanged(boolean isPaused, boolean isAutoPaused) {
        if (getActivity() == null) {
            return;
        }
        getActivity().runOnUiThread(() -> {
            updatePauseUi(isPaused, isAutoPaused);
            if (isPaused) {
                if (boundService != null && boundService.isRecording()) {
                    boundService.pauseRecording();
                }
                if (isAutoPaused) {
                    Toast.makeText(requireContext(),
                            R.string.auto_pause_toast, Toast.LENGTH_SHORT).show();
                }
            } else if (boundService != null) {
                boundService.resumeRecording();
            }
            updateVideoBadge();
        });
    }

    @Override
    public void onSpeedUpdate(float speedKmh) {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() ->
                textSpeed.setText(String.format(Locale.US, "%.0f km/h", speedKmh)));
    }

    @Override
    public void onAccelerationUpdate(float vertical, float horizontal) {
        // Not displayed directly; used for IRI calculation.
    }

    @Override
    public void onIRIUpdate(float iri, String status) {
        if (getActivity() == null) return;
        if (iri > maxIRI) maxIRI = iri;
        dataPoints++;
        getActivity().runOnUiThread(() -> {
            textIriValue.setText(String.format(Locale.US, "%.1f", iri));
            textIriStatus.setText(status);
            textIriStats.setText(String.format(Locale.US,
                    "MAX IRI: %.1f \u2022 DATA POINTS: %d", maxIRI, dataPoints));
            updateIRIColor(iri);
        });
    }

    @Override
    public void onLocationUpdate(double lat, double lng, float accuracy) {
        // Surfaced via onGpsSignalUpdate, but also forward to the service so
        // detections produced after this point are geo-tagged correctly.
        if (boundService != null) {
            boundService.updateLocation(lat, lng);
        }
    }

    @Override
    public void onDistanceUpdate(double distanceKm) {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() -> {
            if (distanceKm < 1.0) {
                textDistance.setText(String.format(Locale.US, "%.0f m", distanceKm * 1000));
            } else {
                textDistance.setText(String.format(Locale.US, "%.2f km", distanceKm));
            }
        });
    }

    @Override
    public void onGpsSignalUpdate(int signalStrength) {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() -> {
            int colorRes;
            String signalText;
            switch (signalStrength) {
                case 5: colorRes = R.color.gps_excellent; signalText = "GPS \u25CF\u25CF\u25CF\u25CF\u25CF"; break;
                case 4: colorRes = R.color.gps_good;      signalText = "GPS \u25CF\u25CF\u25CF\u25CF\u25CB"; break;
                case 3: colorRes = R.color.gps_fair;      signalText = "GPS \u25CF\u25CF\u25CF\u25CB\u25CB"; break;
                case 2: colorRes = R.color.gps_poor;      signalText = "GPS \u25CF\u25CF\u25CB\u25CB\u25CB"; break;
                case 1: colorRes = R.color.gps_poor;      signalText = "GPS \u25CF\u25CB\u25CB\u25CB\u25CB"; break;
                default: colorRes = R.color.gps_none;     signalText = "GPS \u25CB\u25CB\u25CB\u25CB\u25CB"; break;
            }
            textGpsSignal.setText(signalText);
            iconGps.setColorFilter(ContextCompat.getColor(requireContext(), colorRes));
        });
    }

    @Override
    public void onRecordingStateChanged(boolean isRecording) {
        // No-op: state is reflected via the SurveyManager-driven HUD already.
    }

    @Override
    public void onSurveyComplete(SurveyManager.SurveyResult result) {
        // SurveyManager.stopSurvey() invokes this; the fragment will route to the activity listener.
        if (listener != null) {
            listener.onSurveyComplete(result);
        }
    }

    @Override
    public void onImageCaptureTriggered(Location location, String surveyId) {
        if (getActivity() == null) return;
        if (!imageCaptureEnabled) {
            Log.d(TAG, "Image capture skipped (disabled in settings)");
            return;
        }
        // Check if camera service is ready - handles race condition where GPS
        // arrives before camera binding completes
        if (!isCameraReady()) {
            Log.w(TAG, "Image capture skipped (camera not ready yet - service may still be binding)");
            return;
        }
        if (!checkStorageAvailability()) {
            Log.w(TAG, "Image capture skipped due to low storage");
            return;
        }
        captureAndSaveImage(location, surveyId);
    }
    
    /**
     * Check if the camera service is bound and ImageCapture is available.
     * This helps handle the race condition where early GPS fixes arrive
     * before the camera service has finished binding.
     */
    private boolean isCameraReady() {
        return boundService != null && boundService.getImageCapture() != null;
    }

    // ==================== Lifecycle ====================

    @Override
    public void onResume() {
        super.onResume();
        // Keep screen on per user preference.
        if (getActivity() != null) {
            SharedPreferences prefs = requireContext()
                    .getSharedPreferences("survey_settings", Context.MODE_PRIVATE);
            boolean keepScreenOn = prefs.getBoolean("keep_screen_on", true);
            if (keepScreenOn) {
                getActivity().getWindow().addFlags(
                        android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            } else {
                getActivity().getWindow().clearFlags(
                        android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
        }

        if (surveyManager.isPaused()) {
            updatePauseUi(true, surveyManager.isAutoPaused());
        } else {
            surveyManager.registerSensors();
            surveyManager.startLocationUpdates();
            if (pulseAnimator != null && !pulseAnimator.isRunning()) {
                pulseAnimator.start();
            }
            recordingDot.setAlpha(1f);
        }

        // Re-attach the preview surface in case the activity was recreated while
        // the service kept recording.
        attachPreviewSurfaceIfReady();
        updateVideoBadge();
    }

    @Override
    public void onPause() {
        super.onPause();
        // We keep the service running; CameraX preview will pause/resume with the fragment.
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();

        if (getActivity() != null) {
            getActivity().getWindow().clearFlags(
                    android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        if (pulseAnimator != null) {
            pulseAnimator.cancel();
        }
        if (durationHandler != null && durationRunnable != null) {
            durationHandler.removeCallbacks(durationRunnable);
        }
        if (batteryReceiver != null) {
            try {
                requireContext().unregisterReceiver(batteryReceiver);
            } catch (Exception ignored) {}
            batteryReceiver = null;
        }

        // Unbind from service (DO NOT stop it - recording may still be in progress).
        if (isBound) {
            try {
                requireContext().unbindService(serviceConnection);
            } catch (Exception e) {
                Log.w(TAG, "unbindService failed", e);
            }
            isBound = false;
            boundService = null;
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        surveyManager.setListener(null);
        ioExec.shutdownNow();
    }

    // ==================== Helpers ====================

    private void postOnUi(Runnable r) {
        if (getActivity() != null) {
            getActivity().runOnUiThread(r);
        }
    }
}
