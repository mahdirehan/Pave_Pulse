package com.example.vianovaandroid.survey;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Persists {@code session.json} for crash recovery. Uses atomic rename writes.
 */
public class SurveySessionWriter {

    private static final String TAG = "SurveySessionWriter";
    public static final String FILE_NAME = "session.json";

    public static final String STATUS_RECORDING = "recording";
    public static final String STATUS_INTERRUPTED = "interrupted";
    public static final String STATUS_COMPLETED = "completed";
    public static final String STATUS_DISCARDED = "discarded";

    private final File surveyDir;
    private final SimpleDateFormat isoFormat;

    public SurveySessionWriter(@NonNull File surveyDir) {
        this.surveyDir = surveyDir;
        this.isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        this.isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
    }

    public static File sessionFile(@NonNull File surveyDir) {
        return new File(surveyDir, FILE_NAME);
    }

    public synchronized void writeInitialSession(@NonNull SessionSnapshot snapshot) throws IOException {
        try {
            JSONObject json = snapshotToJson(snapshot);
            json.put("status", STATUS_RECORDING);
            json.put("startTime", isoFormat.format(new Date(snapshot.startTimeMs)));
            atomicWrite(json);
        } catch (JSONException e) {
            throw new IOException("Failed to write initial session", e);
        }
    }

    public synchronized void writeCheckpoint(@NonNull SessionSnapshot snapshot,
                                             @NonNull String status) throws IOException {
        try {
            JSONObject json = snapshotToJson(snapshot);
            json.put("status", status);
            if (snapshot.startTimeMs > 0) {
                json.put("startTime", isoFormat.format(new Date(snapshot.startTimeMs)));
            }
            json.put("lastCheckpointMs", System.currentTimeMillis());
            atomicWrite(json);
        } catch (JSONException e) {
            throw new IOException("Failed to write session checkpoint", e);
        }
    }

    @Nullable
    public static SessionSnapshot readSession(@NonNull File surveyDir) {
        File file = sessionFile(surveyDir);
        if (!file.exists()) return null;
        try {
            java.io.FileInputStream fis = new java.io.FileInputStream(file);
            byte[] bytes = new byte[(int) file.length()];
            int read = fis.read(bytes);
            fis.close();
            if (read <= 0) return null;
            JSONObject json = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            SessionSnapshot s = new SessionSnapshot();
            s.surveyId = json.optString("surveyId", surveyDir.getName());
            s.surveyName = json.optString("surveyName", "Survey");
            s.surveyNumber = json.optInt(SurveyNumberStore.METADATA_KEY, 0);
            s.status = json.optString("status", STATUS_RECORDING);
            s.iriIntervalMeters = (float) json.optDouble("iriIntervalMeters", 10);
            s.captureIntervalMeters = (float) json.optDouble("captureIntervalMeters", 5);
            s.distanceKm = json.optDouble("distanceKm", 0);
            s.durationSec = json.optLong("durationSec", 0);
            s.avgIRI = (float) json.optDouble("avgIRI", 0);
            s.maxIRI = (float) json.optDouble("maxIRI", 0);
            s.dataPoints = json.optInt("dataPoints", 0);
            s.intervalCount = json.optInt("intervalCount", 0);
            s.iriReadingCount = json.optInt("iriReadingCount", 0);
            s.imagesCaptured = json.optInt("imagesCaptured", 0);
            s.lastLatitude = json.optDouble("lastLatitude", 0);
            s.lastLongitude = json.optDouble("lastLongitude", 0);
            s.recoveryStatus = json.optString("recoveryStatus", null);
            // All optional with defaults, so sessions written before PCI mode read fine.
            s.pciMode = json.optBoolean("pciMode", false);
            s.pciCaptureIntervalMeters = (float) json.optDouble("pciCaptureIntervalMeters", 0);
            s.pciRecordsWritten = json.optInt("pciRecordsWritten", 0);
            s.pciSkippedTriggers = json.optInt("pciSkippedTriggers", 0);
            s.mountHeightM = (float) json.optDouble("mountHeightM", 0);
            s.mountPitchValid = json.optBoolean("mountPitchValid", false);
            s.mountPitchDeg = (float) json.optDouble("mountPitchDeg", 0);
            s.mountRollDeg = (float) json.optDouble("mountRollDeg", 0);
            s.imageResolution = json.optString("imageResolution", null);
            s.jpegQuality = json.optInt("jpegQuality", 0);
            String startTimeStr = json.optString("startTime", null);
            if (startTimeStr != null) {
                try {
                    SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
                    iso.setTimeZone(TimeZone.getTimeZone("UTC"));
                    Date d = iso.parse(startTimeStr);
                    if (d != null) s.startTimeMs = d.getTime();
                } catch (Exception ignored) {
                    s.startTimeMs = json.optLong("startTimeMs", System.currentTimeMillis());
                }
            } else {
                s.startTimeMs = json.optLong("startTimeMs", System.currentTimeMillis());
            }
            return s;
        } catch (Exception e) {
            Log.e(TAG, "Failed to read session: " + file, e);
            return null;
        }
    }

    private JSONObject snapshotToJson(SessionSnapshot s) throws org.json.JSONException {
        JSONObject json = new JSONObject();
        json.put("surveyId", s.surveyId);
        json.put("surveyName", s.surveyName);
        if (s.surveyNumber > 0) {
            json.put(SurveyNumberStore.METADATA_KEY, s.surveyNumber);
        }
        json.put("iriIntervalMeters", s.iriIntervalMeters);
        json.put("captureIntervalMeters", s.captureIntervalMeters);
        json.put("distanceKm", s.distanceKm);
        json.put("durationSec", s.durationSec);
        json.put("avgIRI", s.avgIRI);
        json.put("maxIRI", s.maxIRI);
        json.put("dataPoints", s.dataPoints);
        json.put("intervalCount", s.intervalCount);
        json.put("iriReadingCount", s.iriReadingCount);
        json.put("imagesCaptured", s.imagesCaptured);
        json.put("lastLatitude", s.lastLatitude);
        json.put("lastLongitude", s.lastLongitude);
        if (s.recoveryStatus != null) {
            json.put("recoveryStatus", s.recoveryStatus);
        }
        if (s.pciMode) {
            json.put("pciMode", true);
            json.put("pciCaptureIntervalMeters", s.pciCaptureIntervalMeters);
            json.put("pciRecordsWritten", s.pciRecordsWritten);
            json.put("pciSkippedTriggers", s.pciSkippedTriggers);
            json.put("mountHeightM", s.mountHeightM);
            json.put("mountPitchValid", s.mountPitchValid);
            if (s.mountPitchValid) {
                json.put("mountPitchDeg", s.mountPitchDeg);
                json.put("mountRollDeg", s.mountRollDeg);
            }
            if (s.imageResolution != null) {
                json.put("imageResolution", s.imageResolution);
            }
            json.put("jpegQuality", s.jpegQuality);
        }
        return json;
    }

    private void atomicWrite(JSONObject json) throws IOException {
        try {
            if (!surveyDir.exists() && !surveyDir.mkdirs()) {
                throw new IOException("Cannot create survey dir: " + surveyDir);
            }
            File tmp = new File(surveyDir, FILE_NAME + ".tmp");
            File dest = sessionFile(surveyDir);
            byte[] bytes = json.toString(2).getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(bytes);
                fos.flush();
                fos.getFD().sync();
            }
            if (dest.exists() && !dest.delete()) {
                Log.w(TAG, "Could not delete old session.json");
            }
            if (!tmp.renameTo(dest)) {
                throw new IOException("Failed to rename session.tmp -> session.json");
            }
        } catch (JSONException e) {
            throw new IOException("Failed to serialize session.json", e);
        }
    }

    /** Mutable snapshot of live survey stats for checkpointing. */
    public static class SessionSnapshot {
        public String surveyId;
        public String surveyName;
        /** Sequential device-local number, independent of whatever the user named the survey. */
        public int surveyNumber;
        public String status;
        @Nullable public String recoveryStatus;
        public long startTimeMs;
        public float iriIntervalMeters;
        public float captureIntervalMeters;
        public double distanceKm;
        public long durationSec;
        public float avgIRI;
        public float maxIRI;
        public int dataPoints;
        public int intervalCount;
        public int iriReadingCount;
        public int imagesCaptured;
        public double lastLatitude;
        public double lastLongitude;

        // ==================== PCI capture mode ====================
        // Only serialized when pciMode is true, so non-PCI session.json is unchanged.
        public boolean pciMode;
        /** PCI spacing is tracked separately - captureIntervalMeters also drives IRI segments. */
        public float pciCaptureIntervalMeters;
        public int pciRecordsWritten;
        public int pciSkippedTriggers;
        public float mountHeightM;
        public float mountPitchDeg;
        public float mountRollDeg;
        /** False when the mount angle could not be measured (vehicle moving at survey start). */
        public boolean mountPitchValid;
        @Nullable public String imageResolution;
        public int jpegQuality;
    }
}
