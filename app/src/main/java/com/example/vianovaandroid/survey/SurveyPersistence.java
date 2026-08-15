package com.example.vianovaandroid.survey;

import android.content.Context;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import com.example.vianovaandroid.data.Survey;
import com.example.vianovaandroid.data.SurveyData;
import com.example.vianovaandroid.data.SurveyDatabase;
import com.example.vianovaandroid.detection.DetectionMetadata;
import com.example.vianovaandroid.detection.SignInstance;
import com.example.vianovaandroid.detection.SignInventory;
import com.example.vianovaandroid.detection.SignSighting;
import com.example.vianovaandroid.settings.SettingsKeys;
import com.example.vianovaandroid.telemetry.AppErrorLogger;
import com.example.vianovaandroid.worker.VideoOverlayWorker;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Shared save/finalize path for normal survey completion and crash recovery.
 */
public final class SurveyPersistence {

    private static final String TAG = "SurveyPersistence";
    public static final String RECOVERY_STATUS_RECOVERED = "recovered";

    public enum SaveMode {
        COMPLETED,
        RECOVERED
    }

    private SurveyPersistence() {}

    /** Normal save after user confirms in completion dialog. */
    public static void saveFromResult(@NonNull Context context,
                                      @NonNull SurveyManager.SurveyResult result,
                                      @NonNull SaveMode mode) throws Exception {
        File surveyDir = surveyDir(context, result.surveyId);
        if (!surveyDir.exists()) {
            surveyDir.mkdirs();
        }

        SimpleDateFormat isoFormat = isoFormat();
        long startTimeMs = System.currentTimeMillis() - result.duration * 1000L;
        Date endTime = new Date();

        insertRoomRow(context, result, startTimeMs, endTime);

        JSONObject metadata = buildMetadataFromResult(context, result, isoFormat, startTimeMs, endTime, mode);
        attachImageAndPciMetadata(surveyDir, metadata);
        attachSurveyNumber(surveyDir, metadata);
        writeJsonFile(new File(surveyDir, "metadata.json"), metadata, 4);

        // Built before summary.json so the unique-sign count can go into it.
        int uniqueSigns = buildSignInventory(context, surveyDir);

        JSONObject summary = buildSummaryFromResult(context, result, isoFormat, startTimeMs, endTime, mode);
        summary.put("imagesCaptured", metadata.optInt("imagesCaptured", 0));
        summary.put("pciMode", metadata.optBoolean("pciMode", false));
        summary.put("uniqueSignCount", uniqueSigns);
        writeJsonFile(new File(surveyDir, "summary.json"), summary, 2);

        consolidateDetectionsJsonl(surveyDir, null);
        generateKmlFromResult(context, result, surveyDir);
        markSessionStatus(surveyDir, SurveySessionWriter.STATUS_COMPLETED, mode);

        if (result.hasVideo()) {
            scheduleVideoOverlay(context, result.surveyId, result.surveyName);
        }
    }

    /** Rebuild survey artifacts entirely from on-disk streams (crash recovery). */
    public static boolean finalizeFromDisk(@NonNull Context context,
                                           @NonNull File surveyDir) {
        File summaryFile = new File(surveyDir, "summary.json");
        if (summaryFile.exists()) {
            Log.d(TAG, "Skipping finalize - summary.json already exists: " + surveyDir.getName());
            return false;
        }

        SurveySessionWriter.SessionSnapshot session =
                SurveySessionWriter.readSession(surveyDir);
        if (session == null) {
            Log.w(TAG, "No session.json in " + surveyDir.getName());
            return false;
        }

        SimpleDateFormat isoFormat = isoFormat();
        long endTimeMs = System.currentTimeMillis();
        long startTimeMs = session.startTimeMs > 0 ? session.startTimeMs : endTimeMs;
        long durationSec = session.durationSec > 0
                ? session.durationSec
                : Math.max(0L, (endTimeMs - startTimeMs) / 1000L);

        float maxSpeed = SurveyJsonlMerger.scanMaxSpeedKmh(surveyDir);
        float avgSpeed = durationSec > 0
                ? (float) (session.distanceKm / (durationSec / 3600.0))
                : 0f;

        try {
            JSONObject metadata = new JSONObject();
            metadata.put("surveyId", session.surveyId);
            metadata.put("surveyName", session.surveyName);
            metadata.put("startTime", isoFormat.format(new Date(startTimeMs)));
            metadata.put("endTime", isoFormat.format(new Date(endTimeMs)));
            metadata.put("duration", durationSec);
            metadata.put("distanceKm", session.distanceKm);
            metadata.put("dataPoints", session.dataPoints);
            metadata.put("averageSpeedKmh", avgSpeed);
            metadata.put("maxSpeedKmh", maxSpeed);
            metadata.put("averageVerticalAccelerationMss", session.avgIRI);
            metadata.put("averageIRI", session.avgIRI);
            metadata.put("maxIRI", session.maxIRI);
            metadata.put("iriWindowMode", "distance");
            metadata.put("iriIntervalMeters", session.iriIntervalMeters);
            metadata.put("surveyIntervalMeters", session.iriIntervalMeters);
            metadata.put("recoveryStatus", RECOVERY_STATUS_RECOVERED);
            metadata.put("recoveredAt", isoFormat.format(new Date(endTimeMs)));
            metadata.put("uploadStatus", SurveyData.UPLOAD_STATUS_PENDING);

            int intervalCount = session.intervalCount;
            if (intervalCount <= 0) {
                intervalCount = SurveyJsonlMerger.countJsonlLines(
                        new File(surveyDir, "intervals.jsonl"));
            }
            metadata.put("intervalCount", intervalCount);
            if (new File(surveyDir, "intervals.jsonl").exists()) {
                metadata.put("intervalsFile", "intervals.jsonl");
            }

            int iriCount = session.iriReadingCount;
            if (iriCount <= 0) {
                iriCount = SurveyJsonlMerger.countJsonlLines(
                        new File(surveyDir, IriStreamWriter.FILE_NAME));
            }
            if (new File(surveyDir, IriStreamWriter.FILE_NAME).exists()) {
                metadata.put("iriReadingsFile", IriStreamWriter.FILE_NAME);
                metadata.put("iriReadingCount", iriCount);
            }
            if (new File(surveyDir, IriSamplesStreamWriter.FILE_NAME).exists()) {
                metadata.put("iriSamplesFile", IriSamplesStreamWriter.FILE_NAME);
            }

            attachVideoMetadataIfPresent(surveyDir, metadata);
            attachImageAndPciMetadata(surveyDir, metadata);
            attachSurveyNumber(surveyDir, metadata);
            writeJsonFile(new File(surveyDir, "metadata.json"), metadata, 2);

            JSONObject summary = new JSONObject();
            summary.put("surveyId", session.surveyId);
            summary.put("surveyName", session.surveyName);
            summary.put("startTime", isoFormat.format(new Date(startTimeMs)));
            summary.put("endTime", isoFormat.format(new Date(endTimeMs)));
            summary.put("duration", durationSec);
            summary.put("distanceKm", session.distanceKm);
            summary.put("averageSpeedKmh", avgSpeed);
            summary.put("maxSpeedKmh", maxSpeed);
            summary.put("averageIRI", session.avgIRI);
            summary.put("maxIRI", session.maxIRI);
            summary.put("dataPoints", session.dataPoints);
            summary.put("intervalCount", intervalCount);
            summary.put("hasVideo", metadata.optBoolean("hasVideo", false));
            summary.put("imagesCaptured", metadata.optInt("imagesCaptured", 0));
            summary.put("pciMode", metadata.optBoolean("pciMode", false));
            summary.put("recoveryStatus", RECOVERY_STATUS_RECOVERED);
            summary.put("recoveredAt", isoFormat.format(new Date(endTimeMs)));
            summary.put("uploadStatus", SurveyData.UPLOAD_STATUS_PENDING);
            summary.put("errorCount", AppErrorLogger.countSurveyErrors(context, session.surveyId));
            writeJsonFile(new File(surveyDir, "summary.json"), summary, 2);

            Survey survey = new Survey();
            survey.id = session.surveyId;
            survey.name = session.surveyName;
            survey.startTime = new Date(startTimeMs);
            survey.endTime = new Date(endTimeMs);
            survey.isCompleted = false;
            survey.distance = session.distanceKm;
            survey.averageSpeed = avgSpeed;
            try {
                SurveyDatabase.getInstance(context).surveyDao().insert(survey);
            } catch (android.database.sqlite.SQLiteConstraintException e) {
                Log.w(TAG, "Survey already in Room: " + session.surveyId);
            }

            buildSignInventory(context, surveyDir);
            consolidateDetectionsJsonl(surveyDir, null);
            generateKmlFromGpsJsonl(context, surveyDir, session.surveyId, session.surveyName);
            markSessionStatus(surveyDir, SurveySessionWriter.STATUS_COMPLETED, SaveMode.RECOVERED);

            if (metadata.optBoolean("hasVideo", false)
                    && new File(surveyDir, "detections.json").exists()) {
                scheduleVideoOverlay(context, session.surveyId, session.surveyName);
            }

            Log.i(TAG, "Recovered survey " + session.surveyId + " from disk");
            return true;
        } catch (Exception e) {
            Log.e(TAG, "finalizeFromDisk failed for " + surveyDir.getName(), e);
            AppErrorLogger.recordError(context, e, TAG);
            return false;
        }
    }

    public static void discardSurvey(@NonNull Context context, @NonNull String surveyId) {
        File surveyDir = surveyDir(context, surveyId);
        try {
            markSessionStatus(surveyDir, SurveySessionWriter.STATUS_DISCARDED, null);
        } catch (Exception e) {
            Log.w(TAG, "Could not mark discarded", e);
        }
        deleteRecursive(surveyDir);
        try {
            SurveyDatabase.getInstance(context).surveyDao().deleteById(surveyId);
        } catch (Exception e) {
            Log.w(TAG, "Could not delete Room row for discarded survey", e);
        }
    }

    @NonNull
    private static JSONObject buildMetadataFromResult(@NonNull Context context,
                                                      @NonNull SurveyManager.SurveyResult result,
                                                      @NonNull SimpleDateFormat isoFormat,
                                                      long startTimeMs,
                                                      @NonNull Date endTime,
                                                      @NonNull SaveMode mode) throws Exception {
        JSONObject metadata = new JSONObject();
        metadata.put("surveyId", result.surveyId);
        metadata.put("surveyName", result.surveyName);
        metadata.put("startTime", isoFormat.format(new Date(startTimeMs)));
        metadata.put("endTime", isoFormat.format(endTime));
        metadata.put("duration", result.duration);
        metadata.put("distanceKm", result.distance);
        metadata.put("dataPoints", result.dataPoints);

        float maxSpeed = 0f;
        for (SurveyManager.IntervalSegment seg : result.intervalSegments) {
            if (seg.maxSpeed > maxSpeed) maxSpeed = seg.maxSpeed;
        }
        metadata.put("averageSpeedKmh", result.avgSpeed);
        metadata.put("maxSpeedKmh", maxSpeed);
        metadata.put("averageVerticalAccelerationMss", result.avgIRI);
        metadata.put("averageIRI", result.avgIRI);
        metadata.put("maxIRI", result.maxIRI);
        metadata.put("iriWindowMode", "distance");
        metadata.put("iriIntervalMeters", result.iriIntervalMeters);
        metadata.put("surveyIntervalMeters", result.iriIntervalMeters);

        if (result.hasVideo()) {
            metadata.put("videoPath", result.videoFilePath);
            metadata.put("videoDurationMs", result.videoDurationMs);
            metadata.put("videoSizeBytes", result.videoSizeBytes);
            metadata.put("hasVideo", true);
        }

        metadata.put("intervalCount", result.intervalSegments.size());
        if (result.hasStreamedIntervals()) {
            metadata.put("intervalsFile", "intervals.jsonl");
        }
        if (new File(surveyDir(context, result.surveyId), IriStreamWriter.FILE_NAME).exists()) {
            metadata.put("iriReadingsFile", IriStreamWriter.FILE_NAME);
        }
        if (new File(surveyDir(context, result.surveyId), IriSamplesStreamWriter.FILE_NAME).exists()) {
            metadata.put("iriSamplesFile", IriSamplesStreamWriter.FILE_NAME);
        }

        JSONArray intervalsArray = new JSONArray();
        for (SurveyManager.IntervalSegment segment : result.intervalSegments) {
            intervalsArray.put(intervalSegmentToJson(segment, isoFormat));
        }
        metadata.put("intervals", intervalsArray);

        JSONArray iriReadingsArr = new JSONArray();
        for (SurveyManager.IRISegment reading : result.iriReadings) {
            JSONObject iriObj = new JSONObject();
            iriObj.put("id", reading.id);
            iriObj.put("timestamp", isoFormat.format(new Date(reading.timestamp)));
            iriObj.put("latitude", reading.latitude);
            iriObj.put("longitude", reading.longitude);
            iriObj.put("eIRI", reading.eIRI);
            iriObj.put("distanceKm", reading.distanceKm);
            iriObj.put("windowDistanceMeters", reading.windowDistanceMeters);
            iriObj.put("speedKmh", reading.speedKmh);
            iriObj.put("valid", reading.valid);
            if (reading.flagReason != null) {
                iriObj.put("flagReason", reading.flagReason);
            }
            iriReadingsArr.put(iriObj);
        }
        metadata.put("iriReadings", iriReadingsArr);

        if (mode == SaveMode.RECOVERED) {
            metadata.put("recoveryStatus", RECOVERY_STATUS_RECOVERED);
            metadata.put("recoveredAt", isoFormat.format(endTime));
        }
        metadata.put("uploadStatus", SurveyData.UPLOAD_STATUS_PENDING);
        return metadata;
    }

    @NonNull
    private static JSONObject buildSummaryFromResult(@NonNull Context context,
                                                     @NonNull SurveyManager.SurveyResult result,
                                                     @NonNull SimpleDateFormat isoFormat,
                                                     long startTimeMs,
                                                     @NonNull Date endTime,
                                                     @NonNull SaveMode mode) throws Exception {
        float maxSpeed = 0f;
        for (SurveyManager.IntervalSegment seg : result.intervalSegments) {
            if (seg.maxSpeed > maxSpeed) maxSpeed = seg.maxSpeed;
        }
        JSONObject summary = new JSONObject();
        summary.put("surveyId", result.surveyId);
        summary.put("surveyName", result.surveyName);
        summary.put("startTime", isoFormat.format(new Date(startTimeMs)));
        summary.put("endTime", isoFormat.format(endTime));
        summary.put("duration", result.duration);
        summary.put("distanceKm", result.distance);
        summary.put("averageSpeedKmh", result.avgSpeed);
        summary.put("maxSpeedKmh", maxSpeed);
        summary.put("averageIRI", result.avgIRI);
        summary.put("maxIRI", result.maxIRI);
        summary.put("dataPoints", result.dataPoints);
        summary.put("intervalCount", result.intervalSegments.size());
        summary.put("hasVideo", result.hasVideo());
        if (mode == SaveMode.RECOVERED) {
            summary.put("recoveryStatus", RECOVERY_STATUS_RECOVERED);
            summary.put("recoveredAt", isoFormat.format(endTime));
        }
        summary.put("uploadStatus", SurveyData.UPLOAD_STATUS_PENDING);
        summary.put("errorCount", AppErrorLogger.countSurveyErrors(context, result.surveyId));
        return summary;
    }

    // ==================== Image + PCI metadata ====================

    /** Ground-truth image count: what is actually on disk, which is what the export ships. */
    static int countImages(@NonNull File surveyDir) {
        File imagesDir = new File(surveyDir, "images");
        File[] files = imagesDir.listFiles((dir, name) -> {
            String lower = name.toLowerCase(Locale.US);
            return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png");
        });
        return files != null ? files.length : 0;
    }

    /**
     * Add the image count and, for PCI surveys, the PCI block to a metadata.json object.
     *
     * <p>Read back off {@code session.json} rather than threaded through
     * {@link SurveyManager.SurveyResult}: that class has no image fields and a 16-argument
     * constructor, and {@code stopSurvey()} checkpoints the session before the result is
     * built, so the file is guaranteed current by the time this runs.
     */
    /**
     * Copies the survey's sequential number from session.json into metadata.json, so the number
     * survives into the upload payload and the folder can identify itself without the prefs that
     * minted it.
     */
    private static void attachSurveyNumber(@NonNull File surveyDir,
                                           @NonNull JSONObject metadata) throws Exception {
        int number = SurveyNumberStore.readNumber(surveyDir);
        if (number > 0) {
            metadata.put(SurveyNumberStore.METADATA_KEY, number);
        }
    }

    private static void attachImageAndPciMetadata(@NonNull File surveyDir,
                                                  @NonNull JSONObject metadata) throws Exception {
        metadata.put("imagesCaptured", countImages(surveyDir));

        SurveySessionWriter.SessionSnapshot session = SurveySessionWriter.readSession(surveyDir);
        if (session == null || !session.pciMode) return;

        metadata.put("pciMode", true);
        metadata.put("pciCaptureIntervalMeters", session.pciCaptureIntervalMeters);
        metadata.put("pciSkippedTriggers", session.pciSkippedTriggers);

        int pciCount = session.pciRecordsWritten;
        File pciFile = new File(surveyDir, PciStreamWriter.FILE_NAME);
        if (pciCount <= 0) {
            pciCount = SurveyJsonlMerger.countJsonlLines(pciFile);
        }
        metadata.put("pciRecordCount", pciCount);
        if (pciFile.exists()) {
            metadata.put("pciFile", PciStreamWriter.FILE_NAME);
        }

        JSONObject mount = new JSONObject();
        mount.put("heightM", session.mountHeightM);
        mount.put("pitchDegValid", session.mountPitchValid);
        if (session.mountPitchValid) {
            mount.put("pitchDeg", session.mountPitchDeg);
            mount.put("rollDeg", session.mountRollDeg);
        }
        metadata.put("mount", mount);

        JSONObject camera = new JSONObject();
        camera.put("deviceModel", Build.MANUFACTURER + " " + Build.MODEL);
        if (session.imageResolution != null) {
            camera.put("imageResolution", session.imageResolution);
        }
        camera.put("jpegQuality", session.jpegQuality);
        camera.put("captureMode", "MAXIMIZE_QUALITY");
        camera.put("targetRotation", "ROTATION_90");
        metadata.put("camera", camera);
    }

    @NonNull
    private static JSONObject intervalSegmentToJson(@NonNull SurveyManager.IntervalSegment segment,
                                                    @NonNull SimpleDateFormat isoFormat) throws Exception {
        JSONObject intervalObj = new JSONObject();
        intervalObj.put("startTime", isoFormat.format(new Date(segment.startTime)));
        intervalObj.put("endTime", isoFormat.format(new Date(segment.endTime)));
        intervalObj.put("startLatitude", segment.startLatitude);
        intervalObj.put("startLongitude", segment.startLongitude);
        intervalObj.put("endLatitude", segment.endLatitude);
        intervalObj.put("endLongitude", segment.endLongitude);
        intervalObj.put("totalDistanceKm", segment.totalDistance / 1000.0);
        intervalObj.put("averageSpeedKmh", segment.averageSpeed);
        intervalObj.put("maxSpeedKmh", segment.maxSpeed);
        intervalObj.put("averageVerticalAccelerationMss", segment.averageVerticalAcceleration);
        intervalObj.put("maxVerticalAccelerationMss", segment.maxVerticalAcceleration);
        intervalObj.put("averageHorizontalAccelerationMss", segment.averageHorizontalAcceleration);
        intervalObj.put("maxHorizontalAccelerationMss", segment.maxHorizontalAcceleration);
        intervalObj.put("averageIRI", segment.averageIRI);
        intervalObj.put("maxIRI", segment.maxIRI);

        JSONArray gpsPathArr = new JSONArray();
        for (List<Double> point : segment.gpsPath) {
            JSONArray pointArr = new JSONArray();
            pointArr.put(point.get(0));
            pointArr.put(point.get(1));
            gpsPathArr.put(pointArr);
        }
        intervalObj.put("gpsPath", gpsPathArr);

        JSONArray speedsArr = new JSONArray();
        for (Float speed : segment.speeds) speedsArr.put(speed);
        intervalObj.put("speeds", speedsArr);

        JSONArray vertAccelArr = new JSONArray();
        for (Float accel : segment.verticalAccelerations) vertAccelArr.put(accel);
        intervalObj.put("verticalAccelerations", vertAccelArr);

        JSONArray iriArr = new JSONArray();
        for (Float iri : segment.iriValues) iriArr.put(iri);
        intervalObj.put("iriValues", iriArr);
        return intervalObj;
    }

    /**
     * Build the survey's unique-sign inventory ({@code signs.json}) from the
     * streamed sightings in {@code sign_sightings.jsonl}.
     *
     * <p>Derived, never streamed: the jsonl is the durable record and this is a
     * pure function of it, so the completed path and {@link #finalizeFromDisk}
     * produce the same file from the same input. Same-class sightings within
     * {@code mergeRadiusM} collapse into one sign, so a road driven twice yields
     * one row per sign with {@code sightingCount == 2}.
     *
     * <p>No-op when the jsonl is absent (detection off, PCI mode, or a survey
     * that predates the inventory).
     *
     * @return number of unique signs written, or 0 if there was nothing to build
     */
    public static int buildSignInventory(@NonNull File surveyDir, double mergeRadiusM) {
        File jsonl = SignSightingWriter.outputFile(surveyDir);
        if (!jsonl.exists()) return 0;

        List<SignSighting> sightings = new ArrayList<>();
        Gson gson = new Gson();
        try (BufferedReader reader = new BufferedReader(new FileReader(jsonl))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                try {
                    SignSighting s = gson.fromJson(line, SignSighting.class);
                    if (s != null) sightings.add(s);
                } catch (Exception malformed) {
                    // A torn final line is expected after a crash - keep the rest.
                    Log.w(TAG, "Skipping malformed sighting line", malformed);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed reading " + SignSightingWriter.FILE_NAME, e);
            return 0;
        }
        if (sightings.isEmpty()) return 0;

        List<SignInstance> inventory = SignInventory.merge(sightings, mergeRadiusM);
        try {
            File signsFile = new File(surveyDir, "signs.json");
            Gson pretty = new GsonBuilder().setPrettyPrinting().create();
            try (FileOutputStream fos = new FileOutputStream(signsFile);
                 OutputStreamWriter writer = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
                pretty.toJson(inventory, writer);
                writer.flush();
            }
            Log.i(TAG, "Sign inventory: " + inventory.size() + " unique signs from "
                    + sightings.size() + " sightings");
        } catch (Exception e) {
            Log.e(TAG, "Failed to write signs.json", e);
            return 0;
        }
        return inventory.size();
    }

    /**
     * Build the inventory using the user's configured merge radius, so the file
     * agrees with the unique count the HUD showed during the drive.
     */
    public static int buildSignInventory(@NonNull Context context, @NonNull File surveyDir) {
        float radius = context
                .getSharedPreferences(SettingsKeys.PREFS_SURVEY_SETTINGS, Context.MODE_PRIVATE)
                .getFloat(SettingsKeys.KEY_SIGN_MERGE_RADIUS_M,
                        SettingsKeys.DEFAULT_SIGN_MERGE_RADIUS_M);
        return buildSignInventory(surveyDir, radius);
    }

    public static void consolidateDetectionsJsonl(@NonNull File surveyDir,
                                                  @Nullable List<DetectionMetadata> inMemory) {
        File jsonl = DetectionStreamWriter.outputFile(surveyDir);
        List<DetectionMetadata> all = new ArrayList<>();
        if (jsonl.exists()) {
            Gson gson = new Gson();
            try (BufferedReader reader = new BufferedReader(new FileReader(jsonl))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty()) continue;
                    DetectionMetadata meta = gson.fromJson(line, DetectionMetadata.class);
                    if (meta != null) all.add(meta);
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed reading detections.jsonl", e);
            }
        }
        if (inMemory != null) {
            for (DetectionMetadata m : inMemory) {
                boolean dup = false;
                for (DetectionMetadata existing : all) {
                    if (existing.frameNumber == m.frameNumber
                            && existing.timestamp == m.timestamp) {
                        dup = true;
                        break;
                    }
                }
                if (!dup) all.add(m);
            }
        }
        if (all.isEmpty()) return;
        try {
            File detectionsFile = new File(surveyDir, "detections.json");
            Gson gson = new GsonBuilder().setPrettyPrinting().create();
            try (FileOutputStream fos = new FileOutputStream(detectionsFile);
                 OutputStreamWriter writer = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
                gson.toJson(all, writer);
                writer.flush();
            }
            Log.d(TAG, "Consolidated " + all.size() + " detections to detections.json");
        } catch (Exception e) {
            Log.e(TAG, "Failed to write detections.json", e);
        }
    }

    private static void generateKmlFromResult(@NonNull Context context,
                                              @NonNull SurveyManager.SurveyResult result,
                                              @NonNull File surveyDir) {
        if (result.locationPoints.isEmpty()) {
            File gpsFile = GpsStreamWriter.outputFile(surveyDir);
            if (gpsFile.exists()) {
                generateKmlFromGpsJsonl(context, surveyDir, result.surveyId, result.surveyName);
            }
            return;
        }
        try {
            StringBuilder kml = new StringBuilder();
            kml.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
            kml.append("<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n");
            kml.append("  <Document>\n");
            kml.append("    <name>").append(result.surveyName).append("</name>\n");
            kml.append("    <Placemark>\n");
            kml.append("      <LineString>\n");
            kml.append("        <coordinates>");
            for (android.location.Location loc : result.locationPoints) {
                kml.append(loc.getLongitude()).append(",")
                        .append(loc.getLatitude()).append(",")
                        .append(loc.getAltitude()).append(" ");
            }
            kml.append("</coordinates>\n");
            kml.append("      </LineString>\n");
            kml.append("    </Placemark>\n");
            kml.append("  </Document>\n");
            kml.append("</kml>");
            writeTextFile(new File(surveyDir, result.surveyId + ".kml"), kml.toString());
        } catch (Exception e) {
            Log.e(TAG, "generateKmlFromResult failed", e);
            AppErrorLogger.recordError(context, e, TAG);
        }
    }

    public static void generateKmlFromGpsJsonl(@NonNull Context context,
                                               @NonNull File surveyDir,
                                               @NonNull String surveyId,
                                               @NonNull String surveyName) {
        File gpsFile = GpsStreamWriter.outputFile(surveyDir);
        if (!gpsFile.exists()) return;
        try {
            StringBuilder kml = new StringBuilder();
            kml.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
            kml.append("<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n");
            kml.append("  <Document>\n");
            kml.append("    <name>").append(surveyName).append("</name>\n");
            kml.append("    <Placemark>\n");
            kml.append("      <LineString>\n");
            kml.append("        <coordinates>");
            try (BufferedReader reader = new BufferedReader(new FileReader(gpsFile))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty()) continue;
                    JSONObject obj = new JSONObject(line);
                    kml.append(obj.getDouble("lng")).append(",")
                            .append(obj.getDouble("lat")).append(",0 ");
                }
            }
            kml.append("</coordinates>\n");
            kml.append("      </LineString>\n");
            kml.append("    </Placemark>\n");
            kml.append("  </Document>\n");
            kml.append("</kml>");
            writeTextFile(new File(surveyDir, surveyId + ".kml"), kml.toString());
        } catch (Exception e) {
            Log.e(TAG, "generateKmlFromGpsJsonl failed", e);
            AppErrorLogger.recordError(context, e, TAG);
        }
    }

    private static void attachVideoMetadataIfPresent(@NonNull File surveyDir,
                                                     @NonNull JSONObject metadata) throws Exception {
        File videosDir = new File(surveyDir, "videos");
        if (!videosDir.exists()) return;
        File[] videos = videosDir.listFiles((d, n) -> {
            String lower = n.toLowerCase(Locale.US);
            return lower.endsWith(".mp4") && !lower.endsWith(".raw.mp4")
                    && !lower.endsWith("_overlay.mp4");
        });
        if (videos == null || videos.length == 0) return;
        File video = videos[0];
        metadata.put("videoPath", video.getAbsolutePath());
        metadata.put("videoSizeBytes", video.length());
        metadata.put("hasVideo", true);
    }

    private static void markSessionStatus(@NonNull File surveyDir,
                                          @NonNull String status,
                                          @Nullable SaveMode mode) {
        SurveySessionWriter.SessionSnapshot session = SurveySessionWriter.readSession(surveyDir);
        if (session == null) {
            session = new SurveySessionWriter.SessionSnapshot();
            session.surveyId = surveyDir.getName();
            session.surveyName = surveyDir.getName();
            session.startTimeMs = System.currentTimeMillis();
        }
        if (mode == SaveMode.RECOVERED) {
            session.recoveryStatus = RECOVERY_STATUS_RECOVERED;
        }
        try {
            new SurveySessionWriter(surveyDir).writeCheckpoint(session, status);
        } catch (Exception e) {
            Log.w(TAG, "markSessionStatus failed", e);
        }
    }

    private static void insertRoomRow(@NonNull Context context,
                                      @NonNull SurveyManager.SurveyResult result,
                                      long startTimeMs,
                                      @NonNull Date endTime) {
        Survey survey = new Survey();
        survey.id = result.surveyId;
        survey.name = result.surveyName;
        survey.startTime = new Date(startTimeMs);
        survey.endTime = endTime;
        survey.isCompleted = false;
        survey.distance = result.distance;
        survey.averageSpeed = result.avgSpeed;
        try {
            SurveyDatabase.getInstance(context).surveyDao().insert(survey);
        } catch (android.database.sqlite.SQLiteConstraintException e) {
            Log.w(TAG, "Survey already exists in database: " + survey.id);
        }
    }

    private static void scheduleVideoOverlay(@NonNull Context context,
                                             @NonNull String surveyId,
                                             @Nullable String surveyName) {
        Data input = new Data.Builder()
                .putString(VideoOverlayWorker.KEY_SURVEY_ID, surveyId)
                .putString(VideoOverlayWorker.KEY_SURVEY_NAME, surveyName)
                .build();
        OneTimeWorkRequest req = new OneTimeWorkRequest.Builder(VideoOverlayWorker.class)
                .setInputData(input)
                .addTag("video_overlay")
                .addTag(surveyId)
                .build();
        WorkManager.getInstance(context.getApplicationContext())
                .enqueueUniqueWork(
                        "video_overlay_" + surveyId,
                        ExistingWorkPolicy.KEEP,
                        req);
    }

    @NonNull
    private static File surveyDir(@NonNull Context context, @NonNull String surveyId) {
        return new File(new File(context.getExternalFilesDir(null), "surveys"), surveyId);
    }

    private static void writeJsonFile(@NonNull File file,
                                      @NonNull JSONObject json,
                                      int indent) throws Exception {
        try (FileOutputStream fos = new FileOutputStream(file);
             OutputStreamWriter writer = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
            writer.write(json.toString(indent));
            writer.flush();
        }
    }

    private static void writeTextFile(@NonNull File file, @NonNull String content) throws Exception {
        try (FileOutputStream fos = new FileOutputStream(file);
             OutputStreamWriter writer = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
            writer.write(content);
            writer.flush();
        }
    }

    @NonNull
    private static SimpleDateFormat isoFormat() {
        SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
        return isoFormat;
    }

    public static void deleteRecursive(@NonNull File fileOrDirectory) {
        if (fileOrDirectory.isDirectory()) {
            File[] files = fileOrDirectory.listFiles();
            if (files != null) {
                for (File child : files) {
                    deleteRecursive(child);
                }
            }
        }
        fileOrDirectory.delete();
    }
}
