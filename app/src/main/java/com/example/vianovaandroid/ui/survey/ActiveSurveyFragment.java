package com.example.vianovaandroid.ui.survey;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import android.util.Size;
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
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.example.vianovaandroid.R;
import com.example.vianovaandroid.survey.SurveyManager;
import com.google.android.material.button.MaterialButton;
import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutionException;

/**
 * ActiveSurveyFragment - The HUD overlay during active survey recording.
 * Displays real-time IRI, speed, distance, and duration over the camera preview.
 * Matches the React ActiveSurveyScreen design.
 */
public class ActiveSurveyFragment extends Fragment implements SurveyManager.SurveyDataListener {

    private static final String TAG = "ActiveSurveyFragment";
    private static final String ARG_SURVEY_NAME = "survey_name";
    private static final String ARG_SURVEY_MODE = "survey_mode";
    
    // Storage thresholds
    private static final long MIN_STORAGE_BYTES = 100 * 1024 * 1024; // 100MB minimum
    private static final long WARNING_STORAGE_BYTES = 200 * 1024 * 1024; // 200MB warning
    private static final int MAX_RETRY_COUNT = 3;

    // UI Elements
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
    private ImageView iconGps;
    private View recordingDot;
    private LinearLayout iriValueBox;
    private MaterialButton buttonStop;
    private MaterialButton buttonPause;

    // State
    private String surveyName;
    private String surveyMode;
    private SurveyManager surveyManager;
    private Handler durationHandler;
    private Runnable durationRunnable;
    private ObjectAnimator pulseAnimator;
    private float maxIRI = 0f;
    private int dataPoints = 0;
    
    // Image capture
    private ImageCapture imageCapture;
    private int imagesCaptured = 0;
    private int captureErrorCount = 0;
    private boolean lowStorageWarningShown = false;

    // Battery receiver
    private BroadcastReceiver batteryReceiver;

    // Listener
    public interface ActiveSurveyListener {
        void onSurveyComplete(SurveyManager.SurveyResult result);
        void onSurveyCancelled();
    }

    private ActiveSurveyListener listener;

    public ActiveSurveyFragment() {
        // Required empty public constructor
    }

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
        setupCamera();
        setupBatteryMonitor();
        startRecordingAnimation();
        startDurationTimer();
        
        // Start the survey
        surveyManager.startSurvey(surveyName);
        
        // Set recording mode text
        textRecordingMode.setText("Recording " + surveyMode.toUpperCase());
    }

    private void initializeViews(View view) {
        cameraPreview = view.findViewById(R.id.cameraPreview);
        textSpeed = view.findViewById(R.id.textSpeed);
        textDistance = view.findViewById(R.id.textDistance);
        textDuration = view.findViewById(R.id.textDuration);
        textIriValue = view.findViewById(R.id.textIriValue);
        textIriStatus = view.findViewById(R.id.textIriStatus);
        textIriStats = view.findViewById(R.id.textIriStats);
        textGpsSignal = view.findViewById(R.id.textGpsSignal);
        textBattery = view.findViewById(R.id.textBattery);
        textRecordingMode = view.findViewById(R.id.textRecordingMode);
        iconGps = view.findViewById(R.id.iconGps);
        recordingDot = view.findViewById(R.id.recordingDot);
        iriValueBox = view.findViewById(R.id.iriValueBox);
        buttonStop = view.findViewById(R.id.buttonStop);
        buttonPause = view.findViewById(R.id.buttonPause);
    }

    private void setupClickListeners() {
        buttonStop.setOnClickListener(v -> stopSurvey());
        buttonPause.setOnClickListener(v -> togglePause());
    }

    private void togglePause() {
        if (surveyManager.isPaused()) {
            // Resume
            surveyManager.resumeSurvey();
            buttonPause.setText("PAUSE");
            buttonPause.setIconResource(R.drawable.ic_pause);
            textRecordingMode.setText("Recording " + surveyMode.toUpperCase());
            
            // Resume animation
            if (pulseAnimator != null && !pulseAnimator.isRunning()) {
                pulseAnimator.start();
            }
            recordingDot.setAlpha(1f);
            
            Toast.makeText(requireContext(), "Survey Resumed", Toast.LENGTH_SHORT).show();
        } else {
            // Pause
            surveyManager.pauseSurvey();
            buttonPause.setText("RESUME");
            buttonPause.setIconResource(R.drawable.ic_play_arrow);
            textRecordingMode.setText("SURVEY PAUSED");
            
            // Stop animation
            if (pulseAnimator != null) {
                pulseAnimator.cancel();
            }
            recordingDot.setAlpha(0.5f); // Dim the dot
            
            Toast.makeText(requireContext(), "Survey Paused", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Setup CameraX preview with ImageCapture
     */
    private void setupCamera() {
        if (ActivityCompat.checkSelfPermission(requireContext(), 
                Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Camera permission not granted");
            return;
        }

        ListenableFuture<ProcessCameraProvider> cameraProviderFuture = 
            ProcessCameraProvider.getInstance(requireContext());

        cameraProviderFuture.addListener(() -> {
            try {
                ProcessCameraProvider cameraProvider = cameraProviderFuture.get();
                
                // Preview use case
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(cameraPreview.getSurfaceProvider());
                
                // ImageCapture use case with optimized settings
                imageCapture = new ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetResolution(new Size(1920, 1080)) // HD resolution
                    .setJpegQuality(85) // Balance quality and size
                    .build();

                CameraSelector cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA;

                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageCapture);
                
                Log.d(TAG, "Camera setup complete with ImageCapture");

            } catch (ExecutionException | InterruptedException e) {
                Log.e(TAG, "Camera setup failed", e);
            }
        }, ContextCompat.getMainExecutor(requireContext()));
    }
    
    // ==================== Storage Management ====================
    
    /**
     * Check if sufficient storage is available for image capture
     */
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
                // Continue but warn user
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Error checking storage", e);
            return true; // Proceed if we can't check
        }
    }
    
    private void showLowStorageDialog() {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() -> {
            new AlertDialog.Builder(requireContext())
                .setTitle("Low Storage")
                .setMessage("Device storage is critically low (< 100MB). Image capture has been paused to prevent data loss. Please free up space.")
                .setPositiveButton("OK", null)
                .show();
        });
    }
    
    private void showStorageWarning() {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() -> {
            Toast.makeText(requireContext(), 
                "Warning: Storage running low (< 200MB)", 
                Toast.LENGTH_LONG).show();
        });
    }
    
    // ==================== Image Capture ====================
    
    /**
     * Capture and save image with metadata-rich filename
     */
    private void captureAndSaveImage(Location location, String surveyId) {
        if (imageCapture == null) {
            Log.e(TAG, "ImageCapture not initialized");
            return;
        }
        
        // Create images directory for this survey
        File imagesDir = new File(requireContext().getExternalFilesDir(null), 
            "surveys/" + surveyId + "/images");
        if (!imagesDir.exists()) {
            imagesDir.mkdirs();
        }
        
        // Create filename with timestamp and GPS coordinates
        String filename = String.format(Locale.US, 
            "img_%d_%.6f_%.6f_%.1fm.jpg",
            System.currentTimeMillis(),
            location.getLatitude(),
            location.getLongitude(),
            location.getAccuracy()
        );
        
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
                    
                    // Vibration feedback
                    provideCaptureFeedback();
                    
                    // Update stats display
                    updateImageStats();
                }
                
                @Override
                public void onError(@NonNull ImageCaptureException exception) {
                    captureErrorCount++;
                    Log.e(TAG, "Image capture failed: " + exception.getMessage(), exception);
                    
                    // Retry for transient errors
                    if (isTransientError(exception) && captureErrorCount < MAX_RETRY_COUNT) {
                        new Handler(Looper.getMainLooper()).postDelayed(() -> {
                            captureAndSaveImage(location, surveyId);
                        }, 1000);
                    }
                }
            });
    }
    
    private boolean isTransientError(ImageCaptureException exception) {
        // Only retry on transient errors, not permanent ones
        // Check error message for common transient error indicators
        String message = exception.getMessage();
        if (message != null) {
            String lowerMessage = message.toLowerCase();
            // Don't retry on storage errors or invalid configuration
            if (lowerMessage.contains("storage") || 
                lowerMessage.contains("no space") ||
                lowerMessage.contains("invalid")) {
                return false;
            }
        }
        // Retry on camera busy, closed, or other temporary issues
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
        } catch (Exception e) {
            // Ignore vibration errors
        }
    }
    
    private void updateImageStats() {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() -> {
            // Update the stats display to include image count
            textIriStats.setText(String.format(Locale.US, 
                "MAX IRI: %.1f • IMAGES: %d", maxIRI, imagesCaptured));
        });
    }

    /**
     * Setup battery level monitoring
     */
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

    /**
     * Start pulsing animation for recording dot
     */
    private void startRecordingAnimation() {
        pulseAnimator = ObjectAnimator.ofFloat(recordingDot, "alpha", 1f, 0.3f);
        pulseAnimator.setDuration(500);
        pulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
        pulseAnimator.setRepeatMode(ValueAnimator.REVERSE);
        pulseAnimator.setInterpolator(new LinearInterpolator());
        pulseAnimator.start();
    }

    /**
     * Start duration timer
     */
    private void startDurationTimer() {
        durationHandler = new Handler(Looper.getMainLooper());
        durationRunnable = new Runnable() {
            @Override
            public void run() {
                long duration = surveyManager.getCurrentDuration();
                textDuration.setText(formatDuration(duration));
                durationHandler.postDelayed(this, 1000);
            }
        };
        durationHandler.post(durationRunnable);
    }

    /**
     * Format duration as MM:SS
     */
    private String formatDuration(long seconds) {
        long mins = seconds / 60;
        long secs = seconds % 60;
        return String.format(Locale.US, "%02d:%02d", mins, secs);
    }

    /**
     * Stop the survey and return results
     */
    private void stopSurvey() {
        SurveyManager.SurveyResult result = surveyManager.stopSurvey();
        if (result != null && listener != null) {
            listener.onSurveyComplete(result);
        }
    }

    /**
     * Update IRI display color based on value
     */
    private void updateIRIColor(float iri) {
        int colorRes;
        if (iri < 2.0f) colorRes = R.color.iri_good;
        else if (iri < 4.0f) colorRes = R.color.iri_fair;
        else if (iri < 6.0f) colorRes = R.color.iri_poor;
        else colorRes = R.color.iri_very_poor;

        int color = ContextCompat.getColor(requireContext(), colorRes);
        
        // Update background
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(16 * getResources().getDisplayMetrics().density);
        iriValueBox.setBackground(background);
    }

    // ==================== SurveyDataListener Implementation ====================

    @Override
    public void onSpeedUpdate(float speedKmh) {
        if (getActivity() == null) return;
        getActivity().runOnUiThread(() -> {
            textSpeed.setText(String.format(Locale.US, "%.0f km/h", speedKmh));
        });
    }

    @Override
    public void onAccelerationUpdate(float vertical, float horizontal) {
        // Not displayed directly, used for IRI calculation
    }

    @Override
    public void onIRIUpdate(float iri, String status) {
        if (getActivity() == null) return;
        
        // Track max IRI and data points
        if (iri > maxIRI) maxIRI = iri;
        dataPoints++;
        
        getActivity().runOnUiThread(() -> {
            textIriValue.setText(String.format(Locale.US, "%.1f", iri));
            textIriStatus.setText(status);
            textIriStats.setText(String.format(Locale.US, 
                "MAX IRI: %.1f • DATA POINTS: %d", maxIRI, dataPoints));
            updateIRIColor(iri);
        });
    }

    @Override
    public void onLocationUpdate(double lat, double lng, float accuracy) {
        // Location updates handled in onGpsSignalUpdate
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
                case 5:
                    colorRes = R.color.gps_excellent;
                    signalText = "GPS ●●●●●";
                    break;
                case 4:
                    colorRes = R.color.gps_good;
                    signalText = "GPS ●●●●○";
                    break;
                case 3:
                    colorRes = R.color.gps_fair;
                    signalText = "GPS ●●●○○";
                    break;
                case 2:
                    colorRes = R.color.gps_poor;
                    signalText = "GPS ●●○○○";
                    break;
                case 1:
                    colorRes = R.color.gps_poor;
                    signalText = "GPS ●○○○○";
                    break;
                default:
                    colorRes = R.color.gps_none;
                    signalText = "GPS ○○○○○";
                    break;
            }
            
            textGpsSignal.setText(signalText);
            iconGps.setColorFilter(ContextCompat.getColor(requireContext(), colorRes));
        });
    }

    @Override
    public void onRecordingStateChanged(boolean isRecording) {
        // Handle state change if needed
    }

    @Override
    public void onSurveyComplete(SurveyManager.SurveyResult result) {
        if (listener != null) {
            listener.onSurveyComplete(result);
        }
    }
    
    @Override
    public void onImageCaptureTriggered(Location location, String surveyId) {
        if (getActivity() == null) return;
        
        // Check storage before capturing
        if (!checkStorageAvailability()) {
            Log.w(TAG, "Image capture skipped due to low storage");
            return;
        }
        
        // Capture the image
        captureAndSaveImage(location, surveyId);
    }

    // ==================== Lifecycle ====================

    @Override
    public void onResume() {
        super.onResume();
        
        // Handle Screen Wake Lock
        if (getActivity() != null) {
            android.content.SharedPreferences prefs = requireContext().getSharedPreferences("survey_settings", Context.MODE_PRIVATE);
            boolean keepScreenOn = prefs.getBoolean("keep_screen_on", true);
            
            if (keepScreenOn) {
                getActivity().getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                Log.d(TAG, "Screen wake lock enabled");
            } else {
                getActivity().getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                Log.d(TAG, "Screen wake lock disabled by preference");
            }
        }
        
        // Restore UI state if coming back to screen
        if (surveyManager.isPaused()) {
            buttonPause.setText("RESUME");
            buttonPause.setIconResource(R.drawable.ic_play_arrow);
            textRecordingMode.setText("SURVEY PAUSED");
            if (pulseAnimator != null) pulseAnimator.cancel();
            recordingDot.setAlpha(0.5f);
        } else {
            // Normal resume logic
            surveyManager.registerSensors();
            surveyManager.startLocationUpdates();
            
            // Ensure animation is running
            if (pulseAnimator != null && !pulseAnimator.isRunning()) {
                pulseAnimator.start();
            }
            recordingDot.setAlpha(1f);
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        // Keep recording even when paused (background)
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        
        // Clear Screen Wake Lock
        if (getActivity() != null) {
            getActivity().getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        
        // Stop animations
        if (pulseAnimator != null) {
            pulseAnimator.cancel();
        }
        
        // Stop duration timer
        if (durationHandler != null && durationRunnable != null) {
            durationHandler.removeCallbacks(durationRunnable);
        }
        
        // Unregister battery receiver
        if (batteryReceiver != null) {
            try {
                requireContext().unregisterReceiver(batteryReceiver);
            } catch (Exception e) {
                // Ignore if already unregistered
            }
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        surveyManager.setListener(null);
    }
}

