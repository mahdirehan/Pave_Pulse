package com.example.vianovaandroid.survey;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;

import java.io.File;

/**
 * Scans for interrupted survey sessions on startup and auto-finalizes them into History.
 */
public final class SurveyRecoveryManager {

    private static final String TAG = "SurveyRecoveryManager";
    private static final double MIN_DISTANCE_KM = 0.05;

    private SurveyRecoveryManager() {}

    public static void recoverIfNeeded(@NonNull Context context) {
        File surveysRoot = new File(context.getExternalFilesDir(null), "surveys");
        if (!surveysRoot.exists() || !surveysRoot.isDirectory()) {
            return;
        }
        File[] dirs = surveysRoot.listFiles();
        if (dirs == null) return;

        int recovered = 0;
        for (File surveyDir : dirs) {
            if (!surveyDir.isDirectory()) continue;
            if (new File(surveyDir, "summary.json").exists()) continue;

            SurveySessionWriter.SessionSnapshot session =
                    SurveySessionWriter.readSession(surveyDir);
            if (session == null) continue;

            String status = session.status;
            if (SurveySessionWriter.STATUS_COMPLETED.equals(status)
                    || SurveySessionWriter.STATUS_DISCARDED.equals(status)) {
                continue;
            }
            if (!SurveySessionWriter.STATUS_RECORDING.equals(status)
                    && !SurveySessionWriter.STATUS_INTERRUPTED.equals(status)) {
                continue;
            }
            if (!isRecoverable(surveyDir, session)) {
                Log.d(TAG, "Skipping non-recoverable session: " + surveyDir.getName());
                continue;
            }
            if (SurveyPersistence.finalizeFromDisk(context, surveyDir)) {
                recovered++;
            }
        }
        if (recovered > 0) {
            Log.i(TAG, "Auto-recovered " + recovered + " interrupted survey(s)");
        }
    }

    static boolean isRecoverable(@NonNull File surveyDir,
                                 @NonNull SurveySessionWriter.SessionSnapshot session) {
        if (session.distanceKm >= MIN_DISTANCE_KM) return true;
        if (session.intervalCount > 0) return true;
        if (session.iriReadingCount > 0) return true;
        if (session.imagesCaptured > 0) return true;
        if (session.pciRecordsWritten > 0) return true;

        if (session.intervalCount <= 0) {
            int intervalLines = SurveyJsonlMerger.countJsonlLines(
                    new File(surveyDir, "intervals.jsonl"));
            if (intervalLines > 0) return true;
        }
        if (session.iriReadingCount <= 0) {
            int iriLines = SurveyJsonlMerger.countJsonlLines(
                    new File(surveyDir, IriStreamWriter.FILE_NAME));
            if (iriLines > 0) return true;
        }

        // Covers the pathological case where the JPEGs were deleted but the log survived.
        if (session.pciRecordsWritten <= 0) {
            int pciLines = SurveyJsonlMerger.countJsonlLines(
                    new File(surveyDir, PciStreamWriter.FILE_NAME));
            if (pciLines > 0) return true;
        }

        // A short drive past a few signs produces no intervals and no images, but the
        // sign inventory is still the point of that survey - don't discard it.
        int signLines = SurveyJsonlMerger.countJsonlLines(
                new File(surveyDir, SignSightingWriter.FILE_NAME));
        if (signLines > 0) return true;

        File imagesDir = new File(surveyDir, "images");
        if (imagesDir.exists()) {
            File[] images = imagesDir.listFiles();
            if (images != null && images.length > 0) return true;
        }

        File videosDir = new File(surveyDir, "videos");
        if (videosDir.exists()) {
            File[] videos = videosDir.listFiles((d, n) ->
                    n.toLowerCase().endsWith(".mp4")
                            && !n.toLowerCase().endsWith(".raw.mp4"));
            if (videos != null && videos.length > 0) return true;
        }
        return false;
    }
}
