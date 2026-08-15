package com.example.vianovaandroid.detection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The merge rule decides what "one physical sign" means, which is the whole point
 * of the inventory. Getting it wrong produces a plausible-looking file that
 * silently over- or under-counts, so the rule is pinned here rather than left to
 * a drive test to notice.
 */
public class SignInventoryTest {

    /** Roughly 25 m north of the reference point (1 deg latitude ~ 111.32 km). */
    private static final double LAT = 25.2048;
    private static final double LNG = 55.2708;
    private static final double DEG_PER_M = 1.0 / 111_320.0;

    private static SignSighting sighting(int classId, double lat, double lng,
                                         long firstTs, float confidence, int frames) {
        SignSighting s = new SignSighting();
        s.surveyId = "survey-1";
        s.classId = classId;
        s.signType = "CLASS_" + classId;
        s.latitude = lat;
        s.longitude = lng;
        s.firstTimestamp = firstTs;
        s.lastTimestamp = firstTs + 3000L;
        s.bestConfidence = confidence;
        s.frameCount = frames;
        s.firstSeen = SignSighting.formatIso8601(firstTs);
        return s;
    }

    @Test
    public void distinctClassesAtSamePlaceStaySeparate() {
        List<SignSighting> in = Arrays.asList(
                sighting(1, LAT, LNG, 1000L, 0.9f, 5),
                sighting(2, LAT, LNG, 1000L, 0.9f, 5));

        assertEquals(2, SignInventory.merge(in, 25.0).size());
    }

    @Test
    public void sameSignSeenTwiceIsOneRowWithTwoSightings() {
        // Outbound at t=1s, return pass 30 minutes later at the same place.
        List<SignSighting> in = Arrays.asList(
                sighting(7, LAT, LNG, 1_000L, 0.7f, 8),
                sighting(7, LAT, LNG, 1_800_000L, 0.9f, 6));

        List<SignInstance> out = SignInventory.merge(in, 25.0);

        assertEquals(1, out.size());
        SignInstance sign = out.get(0);
        assertEquals(2, sign.sightingCount);
        assertEquals(14, sign.totalFrameCount);
        // Position and confidence follow the better look, which was the return pass.
        assertEquals(0.9f, sign.bestConfidence, 0.0001f);
        // First-seen stays the earliest.
        assertEquals(1_000L, sign.firstTimestamp);
        assertEquals(1_800_000L + 3000L, sign.lastTimestamp);
    }

    @Test
    public void sameClassBeyondRadiusAreDifferentSigns() {
        // Two STOP signs 200 m apart are two signs, not one.
        List<SignSighting> in = Arrays.asList(
                sighting(3, LAT, LNG, 1000L, 0.8f, 5),
                sighting(3, LAT + 200 * DEG_PER_M, LNG, 5000L, 0.8f, 5));

        assertEquals(2, SignInventory.merge(in, 25.0).size());
    }

    @Test
    public void sameClassJustInsideRadiusMerges() {
        List<SignSighting> in = Arrays.asList(
                sighting(3, LAT, LNG, 1000L, 0.8f, 5),
                sighting(3, LAT + 20 * DEG_PER_M, LNG, 5000L, 0.8f, 5));

        assertEquals(1, SignInventory.merge(in, 25.0).size());
    }

    @Test
    public void signIdsAreSequentialInFirstEncounterOrder() {
        // Supplied out of chronological order on purpose.
        List<SignSighting> in = Arrays.asList(
                sighting(2, LAT + 500 * DEG_PER_M, LNG, 9000L, 0.8f, 5),
                sighting(1, LAT, LNG, 1000L, 0.8f, 5));

        List<SignInstance> out = SignInventory.merge(in, 25.0);

        assertEquals(2, out.size());
        assertEquals(1, out.get(0).signId);
        assertEquals(1, out.get(0).classId);   // earliest first
        assertEquals(2, out.get(1).signId);
        assertEquals(2, out.get(1).classId);
    }

    @Test
    public void nearestMatchWinsWhenTwoCandidatesAreInRange() {
        // Two same-class signs 30 m apart, then a third sighting 2 m from the second.
        // It must join the second, not whichever was recorded first.
        List<SignSighting> in = Arrays.asList(
                sighting(4, LAT, LNG, 1000L, 0.8f, 5),
                sighting(4, LAT + 30 * DEG_PER_M, LNG, 2000L, 0.8f, 5),
                sighting(4, LAT + 32 * DEG_PER_M, LNG, 3000L, 0.8f, 5));

        List<SignInstance> out = SignInventory.merge(in, 25.0);

        assertEquals(2, out.size());
        assertEquals(1, out.get(0).sightingCount);
        assertEquals(2, out.get(1).sightingCount);
    }

    @Test
    public void emptyInputProducesEmptyInventory() {
        assertTrue(SignInventory.merge(new ArrayList<>(), 25.0).isEmpty());
    }

    @Test
    public void distanceIsSymmetricAndZeroAtSamePoint() {
        assertEquals(0.0, SignInventory.distanceMeters(LAT, LNG, LAT, LNG), 0.001);
        double a = SignInventory.distanceMeters(LAT, LNG, LAT + 0.01, LNG + 0.01);
        double b = SignInventory.distanceMeters(LAT + 0.01, LNG + 0.01, LAT, LNG);
        assertEquals(a, b, 0.001);
    }

    @Test
    public void oneDegreeLatitudeIsAboutOneEleventhOfAMillionMetres() {
        // Guards against a unit slip in the haversine (e.g. km vs m).
        double d = SignInventory.distanceMeters(0.0, 0.0, 1.0, 0.0);
        assertEquals(111_195.0, d, 500.0);
    }
}
