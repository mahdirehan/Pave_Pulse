package com.example.vianovaandroid.worker;

import android.content.Context;
import android.util.Log;

import com.example.vianovaandroid.telemetry.AppErrorLogger;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * ImageZipWorker - Background worker to create ZIP archives of survey images.
 * Uses WorkManager for reliable background processing with progress updates.
 */
public class ImageZipWorker extends Worker {
    
    private static final String TAG = "ImageZipWorker";
    
    public static final String KEY_SURVEY_ID = "survey_id";
    public static final String KEY_SURVEY_NAME = "survey_name";
    public static final String KEY_ZIP_PATH = "zip_path";
    public static final String KEY_PROGRESS = "progress";
    public static final String KEY_CURRENT_FILE = "current_file";
    public static final String KEY_IMAGE_COUNT = "image_count";
    
    public ImageZipWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }
    
    @NonNull
    @Override
    public Result doWork() {
        String surveyId = getInputData().getString(KEY_SURVEY_ID);
        String surveyName = getInputData().getString(KEY_SURVEY_NAME);
        
        if (surveyId == null || surveyName == null) {
            Log.e(TAG, "Missing survey ID or name");
            return Result.failure();
        }
        
        try {
            File imagesDir = new File(getApplicationContext().getExternalFilesDir(null),
                "surveys/" + surveyId + "/images");
            
            if (!imagesDir.exists()) {
                Log.e(TAG, "Images directory does not exist: " + imagesDir.getPath());
                return Result.failure(new Data.Builder()
                    .putString("error", "Images folder not found")
                    .build());
            }
            
            File[] images = imagesDir.listFiles((dir, name) -> 
                name.toLowerCase().endsWith(".jpg") || 
                name.toLowerCase().endsWith(".jpeg") ||
                name.toLowerCase().endsWith(".png"));
            
            if (images == null || images.length == 0) {
                Log.e(TAG, "No images found in directory");
                return Result.failure(new Data.Builder()
                    .putString("error", "No images found")
                    .build());
            }
            
            Log.d(TAG, "Found " + images.length + " images to zip");
            
            // Create ZIP file in cache directory
            String sanitizedName = surveyName.replaceAll("[^a-zA-Z0-9_-]", "_");
            File zipFile = new File(getApplicationContext().getCacheDir(), 
                sanitizedName + "_images_" + System.currentTimeMillis() + ".zip");
            
            createZipFile(zipFile, images);
            
            Log.d(TAG, "ZIP created successfully: " + zipFile.getPath() + 
                " (" + (zipFile.length() / 1024) + " KB)");
            
            // Return success with zip path
            Data output = new Data.Builder()
                .putString(KEY_ZIP_PATH, zipFile.getAbsolutePath())
                .putInt(KEY_IMAGE_COUNT, images.length)
                .build();
            
            return Result.success(output);
            
        } catch (Exception e) {
            Log.e(TAG, "ZIP creation failed", e);
            AppErrorLogger.recordError(getApplicationContext(), e, TAG);
            return Result.failure(new Data.Builder()
                .putString("error", e.getMessage())
                .build());
        }
    }
    
    private void createZipFile(File zipFile, File[] images) throws IOException {
        byte[] buffer = new byte[8192]; // 8KB buffer for efficient I/O
        
        try (ZipOutputStream zos = new ZipOutputStream(
                new BufferedOutputStream(new FileOutputStream(zipFile)))) {
            
            for (int i = 0; i < images.length; i++) {
                File image = images[i];
                
                // Update progress
                int progress = ((i + 1) * 100) / images.length;
                setProgressAsync(new Data.Builder()
                    .putInt(KEY_PROGRESS, progress)
                    .putString(KEY_CURRENT_FILE, image.getName())
                    .build());
                
                // Add file to ZIP
                try (FileInputStream fis = new FileInputStream(image)) {
                    ZipEntry entry = new ZipEntry(image.getName());
                    zos.putNextEntry(entry);
                    
                    int length;
                    while ((length = fis.read(buffer)) > 0) {
                        zos.write(buffer, 0, length);
                    }
                    zos.closeEntry();
                }
                
                Log.d(TAG, String.format("Added to ZIP: %s (%d/%d)", 
                    image.getName(), i + 1, images.length));
            }
        }
    }
}

