package com.example.vianovaandroid.data;

import static org.junit.Assert.assertEquals;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.example.vianovaandroid.detection.DetectionMetadata;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileWriter;
import java.util.List;

/**
 * Covers the two pieces of the detections upload that can fail silently: reading the
 * detection stream off disk, and mapping a record onto its survey_detections columns.
 *
 * SupabaseClient has no seam for a mock HTTP client, so these are exercised directly -
 * loadDetectionRows and toDetectionRow are package-private for exactly this reason.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SurveyDetectionRowTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private static DetectionMetadata sample() {
        DetectionMetadata m = new DetectionMetadata();
        m.surveyId = "survey_123";
        m.frameNumber = 42;
        m.timestamp = 1_754_000_000_000L;
        m.signType = "STOP SIGN (301)";
        m.classId = 2;
        m.confidence = 0.87f;
        m.boundingBox = new float[]{0.1f, 0.2f, 0.3f, 0.4f};
        m.latitude = 25.2048;
        m.longitude = 55.2708;
        m.dateTime = "2025-07-31T22:13:20.000Z";
        m.imageReference = "img_1754000000000_25.2_55.3_5.jpg";
        return m;
    }

    // ==================== Column mapping ====================

    @Test
    public void mapsEveryColumn() throws Exception {
        JSONObject row = SupabaseClient.toDetectionRow(sample(), "fallback_id", 49);

        assertNotNull(row);
        assertEquals(49, row.getInt("survey_id"));
        assertEquals("survey_123", row.getString("client_survey_id"));
        assertEquals(42L, row.getLong("frame_number"));
        assertEquals("2025-07-31T22:13:20.000Z", row.getString("detected_at"));
        assertEquals("STOP SIGN (301)", row.getString("sign_type"));
        assertEquals(2, row.getInt("class_id"));
        assertEquals(0.87, row.getDouble("confidence"), 0.001);
        assertEquals(25.2048, row.getDouble("latitude"), 0.0001);
        assertEquals(55.2708, row.getDouble("longitude"), 0.0001);
        assertEquals(4, row.getJSONArray("bbox").length());
        assertEquals(0.1, row.getJSONArray("bbox").getDouble(0), 0.001);
        assertEquals("img_1754000000000_25.2_55.3_5.jpg", row.getString("image_reference"));
    }

    @Test
    public void fallsBackToTheSurveyIdParamWhenTheRecordHasNone() throws Exception {
        DetectionMetadata m = sample();
        m.surveyId = null;

        JSONObject row = SupabaseClient.toDetectionRow(m, "fallback_id", 49);

        assertNotNull(row);
        assertEquals("fallback_id", row.getString("client_survey_id"));
    }

    @Test
    public void derivesDetectedAtFromTheTimestampWhenDateTimeIsMissing() throws Exception {
        DetectionMetadata m = sample();
        m.dateTime = null;

        JSONObject row = SupabaseClient.toDetectionRow(m, "survey_123", 49);

        assertNotNull(row);
        assertEquals("2025-07-31T22:13:20.000Z", row.getString("detected_at"));
    }

    @Test
    public void dropsARecordWithNoUsableTimestamp() {
        // detected_at is NOT NULL; letting this through would reject the whole 500-row chunk
        // it travels in, not just itself.
        DetectionMetadata m = sample();
        m.dateTime = null;
        m.timestamp = 0;

        assertNull(SupabaseClient.toDetectionRow(m, "survey_123", 49));
    }

    @Test
    public void nullsBboxWhenAbsentOrMalformed() throws Exception {
        DetectionMetadata missing = sample();
        missing.boundingBox = null;
        assertEquals(JSONObject.NULL, SupabaseClient.toDetectionRow(missing, "s", 1).get("bbox"));

        DetectionMetadata short3 = sample();
        short3.boundingBox = new float[]{0.1f, 0.2f, 0.3f};
        assertEquals(JSONObject.NULL, SupabaseClient.toDetectionRow(short3, "s", 1).get("bbox"));
    }

    @Test
    public void nullsImageReferenceWhenAbsent() throws Exception {
        DetectionMetadata m = sample();
        m.imageReference = null;
        assertEquals(JSONObject.NULL,
                SupabaseClient.toDetectionRow(m, "s", 1).get("image_reference"));

        m.imageReference = "";
        assertEquals(JSONObject.NULL,
                SupabaseClient.toDetectionRow(m, "s", 1).get("image_reference"));
    }

    /**
     * PostgREST rejects a bulk insert whose objects differ in shape (PGRST102, "All object keys
     * must match"), so one detection without an image reference would fail its entire 500-row
     * chunk. Every row must carry the identical key set regardless of which fields are present.
     */
    @Test
    public void everyRowCarriesTheSameKeySet() {
        DetectionMetadata full = sample();
        DetectionMetadata sparse = sample();
        sparse.boundingBox = null;
        sparse.imageReference = null;
        sparse.signType = null;

        JSONObject a = SupabaseClient.toDetectionRow(full, "s", 1);
        JSONObject b = SupabaseClient.toDetectionRow(sparse, "s", 1);

        assertEquals(a.length(), b.length());
        for (java.util.Iterator<String> it = a.keys(); it.hasNext(); ) {
            String key = it.next();
            assertTrue("sparse row is missing " + key, b.has(key));
        }
    }

    @Test
    public void nullRecordYieldsNoRow() {
        assertNull(SupabaseClient.toDetectionRow(null, "s", 1));
    }

    // ==================== Stream loading ====================

    private static final String LINE_ONE =
            "{\"surveyId\":\"survey_123\",\"frameNumber\":1,\"timestamp\":1754000000000,"
                    + "\"signType\":\"STOP SIGN (301)\",\"classId\":2,\"confidence\":0.9,"
                    + "\"boundingBox\":[0.1,0.2,0.3,0.4],\"latitude\":25.2,\"longitude\":55.3,"
                    + "\"dateTime\":\"2025-07-31T22:13:20.000Z\"}";
    private static final String LINE_TWO =
            "{\"surveyId\":\"survey_123\",\"frameNumber\":2,\"timestamp\":1754000001000,"
                    + "\"signType\":\"GIVE WAY (YIELD) SIGN (302)\",\"classId\":3,"
                    + "\"confidence\":0.7,\"boundingBox\":[0.5,0.5,0.6,0.6],"
                    + "\"latitude\":25.3,\"longitude\":55.4,"
                    + "\"dateTime\":\"2025-07-31T22:13:21.000Z\"}";

    @Test
    public void readsTheJsonlStream() throws Exception {
        File dir = temp.newFolder("survey_123");
        try (FileWriter w = new FileWriter(new File(dir, "detections.jsonl"))) {
            w.write(LINE_ONE + "\n" + LINE_TWO + "\n");
        }

        List<JSONObject> rows = SupabaseClient.loadDetectionRows(dir, "survey_123", 49);

        assertEquals(2, rows.size());
        assertEquals(1L, rows.get(0).getLong("frame_number"));
        assertEquals(2L, rows.get(1).getLong("frame_number"));
    }

    @Test
    public void skipsATruncatedFinalLine() throws Exception {
        // A crash mid-write leaves a partial record. Everything before it must survive.
        File dir = temp.newFolder("survey_123");
        try (FileWriter w = new FileWriter(new File(dir, "detections.jsonl"))) {
            w.write(LINE_ONE + "\n" + LINE_TWO + "\n{\"surveyId\":\"survey_123\",\"frame");
        }

        List<JSONObject> rows = SupabaseClient.loadDetectionRows(dir, "survey_123", 49);

        assertEquals(2, rows.size());
    }

    @Test
    public void skipsBlankLines() throws Exception {
        File dir = temp.newFolder("survey_123");
        try (FileWriter w = new FileWriter(new File(dir, "detections.jsonl"))) {
            w.write("\n" + LINE_ONE + "\n\n   \n" + LINE_TWO + "\n\n");
        }

        assertEquals(2, SupabaseClient.loadDetectionRows(dir, "survey_123", 49).size());
    }

    @Test
    public void fallsBackToTheConsolidatedJsonWhenTheStreamIsAbsent() throws Exception {
        File dir = temp.newFolder("survey_123");
        try (FileWriter w = new FileWriter(new File(dir, "detections.json"))) {
            w.write("[" + LINE_ONE + "," + LINE_TWO + "]");
        }

        List<JSONObject> rows = SupabaseClient.loadDetectionRows(dir, "survey_123", 49);

        assertEquals(2, rows.size());
        assertEquals("STOP SIGN (301)", rows.get(0).getString("sign_type"));
    }

    @Test
    public void prefersTheStreamOverTheConsolidatedFile() throws Exception {
        File dir = temp.newFolder("survey_123");
        try (FileWriter w = new FileWriter(new File(dir, "detections.jsonl"))) {
            w.write(LINE_ONE + "\n");
        }
        try (FileWriter w = new FileWriter(new File(dir, "detections.json"))) {
            w.write("[" + LINE_ONE + "," + LINE_TWO + "]");
        }

        assertEquals(1, SupabaseClient.loadDetectionRows(dir, "survey_123", 49).size());
    }

    @Test
    public void emptyWhenTheSurveyHasNoDetectionFiles() throws Exception {
        File dir = temp.newFolder("survey_123");

        assertTrue(SupabaseClient.loadDetectionRows(dir, "survey_123", 49).isEmpty());
        assertTrue(SupabaseClient.loadDetectionRows(null, "survey_123", 49).isEmpty());
    }
}
