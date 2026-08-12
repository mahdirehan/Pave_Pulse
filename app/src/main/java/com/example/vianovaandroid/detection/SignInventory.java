package com.example.vianovaandroid.detection;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure merge rule that turns a list of {@link SignSighting} into an inventory of
 * unique physical signs ({@link SignInstance}).
 *
 * <p>Deliberately free of Android and I/O dependencies so the same rule can be
 * applied in two places without drifting:
 * <ul>
 *   <li>{@link SignTracker} - live, to show a running unique count in the HUD.</li>
 *   <li>{@code SurveyPersistence.buildSignInventory} - at finalize, to produce
 *       the authoritative {@code signs.json} from {@code sign_sightings.jsonl}.</li>
 * </ul>
 *
 * <p><b>The rule:</b> two sightings are the same physical sign when they share a
 * class id and their recorded positions are within {@code mergeRadiusM}. Time is
 * intentionally ignored, so an outbound and a return pass over the same sign
 * collapse into one row with {@code sightingCount == 2}.
 */
public final class SignInventory {

    /** Default merge radius in metres. */
    public static final double DEFAULT_MERGE_RADIUS_M = 25.0;

    private static final double EARTH_RADIUS_M = 6371000.0;

    private SignInventory() {}

    /**
     * Merge sightings into unique signs.
     *
     * <p>Sightings are processed in chronological order so {@code signId} numbering
     * is stable and reflects the order signs were first encountered. Input is not
     * modified.
     *
     * @param sightings    all sightings for a survey (any order)
     * @param mergeRadiusM radius within which same-class sightings are one sign
     * @return unique signs, ordered by first encounter
     */
    @NonNull
    public static List<SignInstance> merge(@NonNull List<SignSighting> sightings,
                                           double mergeRadiusM) {
        List<SignSighting> ordered = new ArrayList<>(sightings);
        Collections.sort(ordered, (a, b) -> Long.compare(a.firstTimestamp, b.firstTimestamp));

        List<SignInstance> inventory = new ArrayList<>();
        for (SignSighting s : ordered) {
            if (s == null) continue;
            SignInstance match = findMatch(inventory, s, mergeRadiusM);
            if (match != null) {
                match.merge(s);
            } else {
                inventory.add(SignInstance.fromSighting(s, inventory.size() + 1));
            }
        }
        return inventory;
    }

    /**
     * Nearest same-class instance within the radius, or null if this sighting is a
     * sign we have not seen before. Nearest rather than first so two same-class
     * signs standing close together do not collapse onto whichever was logged first.
     */
    private static SignInstance findMatch(@NonNull List<SignInstance> inventory,
                                          @NonNull SignSighting s,
                                          double mergeRadiusM) {
        SignInstance best = null;
        double bestDistance = Double.MAX_VALUE;
        for (SignInstance inst : inventory) {
            if (inst.classId != s.classId) continue;
            double d = distanceMeters(inst.latitude, inst.longitude, s.latitude, s.longitude);
            if (d <= mergeRadiusM && d < bestDistance) {
                bestDistance = d;
                best = inst;
            }
        }
        return best;
    }

    /**
     * Great-circle distance in metres.
     *
     * <p>Hand-rolled rather than {@code android.location.Location.distanceBetween}
     * so this class stays a plain JVM unit and the merge rule can be tested without
     * a device or Robolectric.
     */
    public static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.sin(dLon / 2) * Math.sin(dLon / 2) * Math.cos(rLat1) * Math.cos(rLat2);
        return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }
}
