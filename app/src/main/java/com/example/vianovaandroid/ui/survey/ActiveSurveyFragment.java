package com.example.vianovaandroid.ui.survey;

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
import com.example.vianovaandroid.SettingsActivity;
import com.example.vianovaandroid.survey.SurveyForegroundService;
import com.example.vianovaandroid.survey.SurveyManager;
import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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

    // ==================== UI Elements ====================
    private PreviewView cameraPreview;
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

    // Battery receiver
    private BroadcastReceiver batteryReceiver;

    // ==================== Video state (loaded from SharedPreferences) ====================
    private boolean videoEnabled    = true;  // user toggle (may be flipped off by preflight)
    private boolean audioEnabled    = true;
    private String  videoQuality    = SettingsActivity.DEFAULT_VIDEO_QUALITY;
    private boolean imageCaptureEnabled = true; // user toggle for image capture during survey
    private boolean serviceStarted  = false; // true once we've called startForegroundService
    private boolean stopRequested   = false; // true once user taps STOP - delays final teardown until Finalize
    private final ExecutorService ioExec = Executors.newSingleThreadExecutor();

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
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            Log.d(TAG, "SurveyForegroundService disconnected");
            boundService = null;
            isBound = false;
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
        videoEnabled = prefs.getBoolean(SettingsActivity.KEY_ENABLE_VIDEO, true);
        audioEnabled = prefs.getBoolean(SettingsActivity.KEY_ENABLE_VIDEO_AUDIO, true);
        videoQuality = prefs.getString(SettingsActivity.KEY_VIDEO_QUALITY,
                SettingsActivity.DEFAULT_VIDEO_QUALITY);
        imageCaptureEnabled = prefs.getBoolean(SettingsActivity.KEY_ENABLE_IMAGE_CAPTURE, true);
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

        textRecordingMode.setText("Recording " + surveyMode.toUpperCase(Locale.US));

        // Preflight storage gate (off-main-thread StatFs), then start service + survey.
        preflightVideoStorage(this::startSurveyAndService);
    }

    // ==================== Pre-flight storage check ====================

    private void preflightVideoStorage(Runnable proceed) {
        if (!videoEnabled) {
            proceed.run();
            return;
        }
        ioExec.execute(() -> {
            long free;
            try {
                File ext = requireContext().getExternalFilesDir(null);
                free = ext != null
                        ? new StatFs(ext.getPath()).getAvailableBytes()
                        : Long.MAX_VALUE;
            } catch (Exception e) {
                Log.w(TAG, "Preflight StatFs failed", e);
                free = Long.MAX_VALUE; // be permissive on error
            }
            final long freeBytes = free;
            postOnUi(() -> {
                if (freeBytes >= MIN_VIDEO_STORAGE_BYTES) {
                    proceed.run();
                    return;
                }
                long freeMb = freeBytes / (1024 * 1024);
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
                surveyId, surveyName, videoEnabled, audioEnabled, videoQuality);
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
     * Toggles the survey + video pause state atomically so they stay in lockstep.
     * Pause: SurveyManager freezes sensor/GPS bookkeeping AND service.pauseRecording()
     *        freezes mp4 frame writing.
     * Resume: SurveyManager resumes bookkeeping AND service.resumeRecording() continues
     *         writing to the SAME mp4 file (no concatenation needed).
     */
    private void togglePause() {
        if (surveyManager.isPaused()) {
            // Resume - survey AND video together
            surveyManager.resumeSurvey();
            if (boundService != null) boundService.resumeRecording();

            buttonPause.setText("PAUSE");
            buttonPause.setIconResource(R.drawable.ic_pause);
            textRecordingMode.setText("Recording " + surveyMode.toUpperCase(Locale.US));

            if (pulseAnimator != null && !pulseAnimator.isRunning()) {
                pulseAnimator.start();
            }
            recordingDot.setAlpha(1f);

            Toast.makeText(requireContext(), "Survey Resumed", Toast.LENGTH_SHORT).show();
        } else {
            // Pause - survey AND video together
            surveyManager.pauseSurvey();
            if (boundService != null) boundService.pauseRecording();

            buttonPause.setText("RESUME");
            buttonPause.setIconResource(R.drawable.ic_play_arrow);
            textRecordingMode.setText("SURVEY PAUSED");

            if (pulseAnimator != null) pulseAnimator.cancel();
            recordingDot.setAlpha(0.5f);

            Toast.makeText(requireContext(), "Survey Paused", Toast.LENGTH_SHORT).show();
        }
        updateVideoBadge();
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

            if (availableBytes < MIN_STORAGE_BYTES) {
                showLowStorageDialog();
                return false;
            } else if (availableBytes < WARNING_STORAGE_BYTES && !lowStorageWarningShown) {
                showStorageWarning();
                lowStorageWarningShown = true;
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Error checking storage", e);
            return true;
        }
    }

    private void showLowStorageDialog() {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() ->
                new AlertDialog.Builder(requireContext())
                    .setTitle("Low Storage")
                    .setMessage("Device storage is critically low (< 100MB). Image capture has been paused to prevent data loss. Please free up space.")
                    .setPositiveButton("OK", null)
                    .show());
    }

    private void showStorageWarning() {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() ->
                Toast.makeText(requireContext(),
                        "Warning: Storage running low (< 200MB)",
                        Toast.LENGTH_LONG).show());
    }

    // ==================== Image capture ====================

    /**
     * Capture and save an image using the service-owned ImageCapture. Filename includes
     * timestamp + GPS coords + accuracy so it can be matched to interval segments.
     */
    private void captureAndSaveImage(Location location, String surveyId) {
        ImageCapture imageCapture = boundService != null ? boundService.getImageCapture() : null;
        if (imageCapture == null) {
            Log.e(TAG, "ImageCapture not available (service not bound yet)");
            return;
        }

        File imagesDir = new File(requireContext().getExternalFilesDir(null),
                "surveys/" + surveyId + "/images");
        if (!imagesDir.exists() && !imagesDir.mkdirs()) {
            Log.e(TAG, "Failed to create images dir");
            return;
        }

        String filename = String.format(Locale.US,
                "img_%d_%.6f_%.6f_%.1fm.jpg",
                System.currentTimeMillis(),
                location.getLatitude(),
                location.getLongitude(),
                location.getAccuracy());

        File photoFile = new File(imagesDir, filename);

        ImageCapture.OutputFileOptions outputOptions =
                new ImageCapture.OutputFileOptions.Builder(photoFile).build();

        imageCapture.takePicture(outputOptions,
                ContextCompat.getMainExecutor(requireContext()),
                new ImageCapture.OnImageSavedCallback() {
                    @Override
                    public void onImageSaved(@NonNull ImageCapture.OutputFileResults output) {
                        imagesCaptured++;
                        surveyManager.incrementImagesCaptured();
                        Log.d(TAG, String.format("Image captured: %s (total: %d)",
                                filename, imagesCaptured));
                        provideCaptureFeedback();
                        updateImageStats();
                    }

                    @Override
                    public void onError(@NonNull ImageCaptureException exception) {
                        captureErrorCount++;
                        Log.e(TAG, "Image capture failed: " + exception.getMessage(), exception);
                        if (isTransientError(exception) && captureErrorCount < MAX_RETRY_COUNT) {
                            new Handler(Looper.getMainLooper()).postDelayed(
                                    () -> captureAndSaveImage(location, surveyId), 1000);
                        }
                    }
                });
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
        getActivity().runOnUiThread(() ->
                textIriStats.setText(String.format(Locale.US,
                        "MAX IRI: %.1f \u2022 IMAGES: %d", maxIRI, imagesCaptured)));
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
        // Surfaced via onGpsSignalUpdate.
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
        if (!checkStorageAvailability()) {
            Log.w(TAG, "Image capture skipped due to low storage");
            return;
        }
        captureAndSaveImage(location, surveyId);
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
            buttonPause.setText("RESUME");
            buttonPause.setIconResource(R.drawable.ic_play_arrow);
            textRecordingMode.setText("SURVEY PAUSED");
            if (pulseAnimator != null) pulseAnimator.cancel();
            recordingDot.setAlpha(0.5f);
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
