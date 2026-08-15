package com.example.vianovaandroid.worker;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import com.example.vianovaandroid.telemetry.AppErrorLogger;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.vianovaandroid.survey.PciStreamWriter;

import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
            
            createZipFile(zipFile, images, imagesDir.getParentFile());
            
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
    
    private void createZipFile(File zipFile, File[] images, @Nullable File surveyDir)
            throws IOException {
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

            // Sidecars at the archive root, alongside the flat image entries. Entry names stay
            // flat because SupabaseClient still resolves images by bare filename.
            if (surveyDir != null) {
                addFileIfPresent(zos, new File(surveyDir, PciStreamWriter.FILE_NAME), buffer);
                addFileIfPresent(zos, new File(surveyDir, "metadata.json"), buffer);
                writeManifest(zos, surveyDir, images.length);
            }
        }
    }

    private void addFileIfPresent(ZipOutputStream zos, File file, byte[] buffer)
            throws IOException {
        if (!file.exists() || !file.isFile()) return;
        try (FileInputStream fis = new FileInputStream(file)) {
            zos.putNextEntry(new ZipEntry(file.getName()));
            int length;
            while ((length = fis.read(buffer)) > 0) {
                zos.write(buffer, 0, length);
            }
            zos.closeEntry();
        }
        Log.d(TAG, "Added sidecar to ZIP: " + file.getName());
    }

    /**
     * Describe the archive so the backend can ingest it without reverse-engineering the
     * filename convention or guessing which EXIF tags are present.
     *
     * <p>Synthesized straight into the ZIP entry rather than written to disk first - the
     * survey directory is scanned by {@code SurveyRecoveryManager} and should not gain files
     * as a side effect of exporting.
     */
    private void writeManifest(ZipOutputStream zos, File surveyDir, int imageCount) {
        try {
            JSONObject manifest = new JSONObject();
            manifest.put("manifestVersion", 1);
            manifest.put("surveyId", surveyDir.getName());

            JSONObject metadata = readJsonFile(new File(surveyDir, "metadata.json"));
            boolean pciMode = metadata != null && metadata.optBoolean("pciMode", false);
            manifest.put("mode", pciMode ? "PCI" : "IRI");
            if (metadata != null) {
                manifest.put("surveyName", metadata.optString("surveyName", ""));
                JSONObject geo = new JSONObject();
                geo.put("startTime", metadata.optString("startTime", ""));
                geo.put("endTime", metadata.optString("endTime", ""));
                geo.put("distanceKm", metadata.optDouble("distanceKm", 0));
                manifest.put("geo", geo);
                if (metadata.has("mount")) manifest.put("mount", metadata.get("mount"));
                if (metadata.has("camera")) manifest.put("camera", metadata.get("camera"));
            }

            // Read from PackageInfo rather than BuildConfig - the buildConfig feature is not
            // enabled for this module and turning it on for one string is not worth it.
            JSONObject app = new JSONObject();
            String pkg = getApplicationContext().getPackageName();
            app.put("package", pkg);
            try {
                PackageInfo pi = getApplicationContext().getPackageManager()
                        .getPackageInfo(pkg, 0);
                app.put("versionName", pi.versionName);
                app.put("versionCode", Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                        ? pi.getLongVersionCode() : pi.versionCode);
            } catch (PackageManager.NameNotFoundException ignored) {
                // Cannot happen for our own package; leave the fields out if it does.
            }
            manifest.put("app", app);

            JSONObject device = new JSONObject();
            device.put("manufacturer", Build.MANUFACTURER);
            device.put("model", Build.MODEL);
            device.put("androidSdk", Build.VERSION.SDK_INT);
            manifest.put("device", device);

            JSONObject capture = new JSONObject();
            capture.put("imageCount", imageCount);
            if (metadata != null) {
                capture.put("intervalMeters", pciMode
                        ? metadata.optDouble("pciCaptureIntervalMeters", 0)
                        : metadata.optDouble("captureIntervalMeters", 0));
                capture.put("pciRecordCount", metadata.optInt("pciRecordCount", 0));
                capture.put("skippedTriggers", metadata.optInt("pciSkippedTriggers", 0));
            }
            manifest.put("capture", capture);

            JSONObject files = new JSONObject();
            files.put("images", "*.jpg at archive root; filenames match "
                    + PciStreamWriter.FILE_NAME + ".filename");
            if (new File(surveyDir, PciStreamWriter.FILE_NAME).exists()) {
                files.put("log", PciStreamWriter.FILE_NAME);
            }
            if (new File(surveyDir, "metadata.json").exists()) {
                files.put("metadata", "metadata.json");
            }
            manifest.put("files", files);

            // Written by CameraX during the file write, with no re-encode. Heading is
            // deliberately NOT in EXIF - it lives in pci.jsonl, keyed by filename.
            JSONObject exif = new JSONObject();
            exif.put("gpsLatLng", pciMode);
            exif.put("gpsImgDirection", false);
            manifest.put("exif", exif);

            byte[] bytes = manifest.toString(2).getBytes(StandardCharsets.UTF_8);
            zos.putNextEntry(new ZipEntry("manifest.json"));
            zos.write(bytes);
            zos.closeEntry();
            Log.d(TAG, "Added manifest.json to ZIP");
        } catch (Exception e) {
            // A missing manifest must not fail an otherwise complete export.
            Log.w(TAG, "Manifest generation failed", e);
        }
    }

    @Nullable
    private JSONObject readJsonFile(File file) {
        if (!file.exists()) return null;
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] bytes = new byte[(int) file.length()];
            int read = fis.read(bytes);
            if (read <= 0) return null;
            return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w(TAG, "Could not read " + file.getName(), e);
            return null;
        }
    }
}

