package com.example.vianovaandroid;

import android.hardware.Camera;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.content.Context;
import android.util.Log;

public class CameraPreview extends SurfaceView implements SurfaceHolder.Callback {
    private Camera camera;
    private SurfaceHolder holder;
    private boolean isPreviewRunning = false;

    public CameraPreview(Context context) {
        super(context);
        holder = getHolder();
        holder.addCallback(this);
    }

    public void setCamera(Camera camera) {
        this.camera = camera;
        if (camera != null) {
            try {
                camera.setPreviewDisplay(holder);
            } catch (Exception e) {
                Log.e("CameraPreview", "Error setting camera preview: " + e.getMessage());
            }
        }
    }

    public void stopPreview() {
        if (camera != null && isPreviewRunning) {
            try {
                camera.stopPreview();
                isPreviewRunning = false;
            } catch (Exception e) {
                Log.e("CameraPreview", "Error stopping camera preview: " + e.getMessage());
            }
        }
    }

    public void startPreview() {
        if (camera != null && !isPreviewRunning && holder != null && holder.getSurface().isValid()) {
            try {
                camera.setPreviewDisplay(holder);
                camera.startPreview();
                isPreviewRunning = true;
            } catch (Exception e) {
                Log.e("CameraPreview", "Error starting camera preview: " + e.getMessage());
            }
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        // Surface created, we can set the camera preview
        if (camera != null) {
            try {
                camera.setPreviewDisplay(holder);
                camera.startPreview();
                isPreviewRunning = true;
            } catch (Exception e) {
                Log.e("CameraPreview", "Error setting camera preview: " + e.getMessage());
            }
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        // Handle surface changes, like rotation
        if (holder.getSurface() == null) {
            return;
        }

        // Stop preview before making changes
        stopPreview();

        // Set up preview size and make any resize, rotate or reformatting changes here
        // Start preview with new settings
        startPreview();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        // Surface is being destroyed, stop the preview
        stopPreview();
    }
} 