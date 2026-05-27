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
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.Preview;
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
import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.util.concurrent.ExecutionException;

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

    public void setStateListener(@Nullable VideoStateListener l) { this.stateListener = l; }

    @Nullable public Preview getPreview() { return preview; }
    @Nullable public ImageCapture getImageCapture() { return imageCapture; }
    public boolean isVideoSupported() { return videoCapture != null && !videoUnsupported; }
    public boolean isRecording() { return activeRecording != null; }
    public boolean isPaused() { return videoPaused; }
    public long getRecordingStartMs() { return videoStartMs; }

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
        stopRecording();
        if (cameraProvider != null) {
            try { cameraProvider.unbindAll(); }
            catch (Exception e) { Log.w(TAG, "unbindAll failed", e); }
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
                videoUnsupported = true;
                if (stateListener != null) {
                    stateListener.onVideoUnsupported("Camera init failed");
                }
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void buildAndBindUseCases(boolean videoEnabled, @Nullable String qualityPref) {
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

        CameraSelector selector = CameraSelector.DEFAULT_BACK_CAMERA;

        try {
            cameraProvider.unbindAll();
            if (videoCapture != null) {
                cameraProvider.bindToLifecycle(this, selector, preview, imageCapture, videoCapture);
                Log.d(TAG, "Bound Preview + ImageCapture + VideoCapture");
            } else {
                cameraProvider.bindToLifecycle(this, selector, preview, imageCapture);
                Log.d(TAG, "Bound Preview + ImageCapture (video disabled by user)");
            }
        } catch (IllegalArgumentException ex) {
            // Hardware/firmware can't combine all 3 - degrade to image-only and notify.
            Log.w(TAG, "3-use-case bind failed, falling back to image-only", ex);
            videoUnsupported = true;
            videoCapture = null;
            try {
                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(this, selector, preview, imageCapture);
            } catch (Exception e2) {
                Log.e(TAG, "Image-only fallback bind also failed", e2);
            }
            if (stateListener != null) {
                stateListener.onVideoUnsupported(
                        "This device cannot record video and capture images simultaneously");
            }
        }
    }

    private Quality parseQuality(@Nullable String pref) {
        if ("HD".equals(pref)) return Quality.HD;
        if ("SD".equals(pref)) return Quality.SD;
        return Quality.FHD; // default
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
        Log.d(TAG, "Recording stop requested");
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

            // Tear down the service - the survey itself may still be running for image capture,
            // but the video subsystem is done. NOTE: in current design we treat video lifecycle ==
            // service lifecycle, so the survey is also stopping. SurveyManager.stopSurvey() will
            // call stopService() which is idempotent with our self-stop here.
            stopForegroundCompat();
            stopSelf();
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
     */
    public static void startFor(@NonNull Context ctx,
                                @NonNull String surveyId,
                                @NonNull String surveyName,
                                boolean videoEnabled,
                                boolean audioEnabled,
                                @NonNull String videoQuality) {
        Intent i = new Intent(ctx, SurveyForegroundService.class);
        i.setAction(ACTION_START);
        i.putExtra(EXTRA_SURVEY_ID, surveyId);
        i.putExtra(EXTRA_SURVEY_NAME, surveyName);
        i.putExtra(EXTRA_VIDEO_ENABLED, videoEnabled);
        i.putExtra(EXTRA_AUDIO_ENABLED, audioEnabled);
        i.putExtra(EXTRA_VIDEO_QUALITY, videoQuality);
        ContextCompat.startForegroundService(ctx, i);
    }
}
