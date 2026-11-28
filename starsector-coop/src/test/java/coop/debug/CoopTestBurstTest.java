package coop.debug;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopTestBurstTest {

    private static final long MS = 1_000_000L;

    /** A camera that counts its pictures and hands back a tiny fake JPEG. */
    private static final class FakeCamera implements CoopTestBurst.Camera {
        int taken;
        boolean fail;

        @Override
        public CoopTestScreenshot.Grabbed take(int width, float quality) {
            if (fail) {
                throw new CoopTestScreenshot.GrabFailed("no frame");
            }
            taken++;
            return new CoopTestScreenshot.Grabbed(width, width / 2, width * 2, width, new byte[]{1, 2, (byte) taken});
        }
    }

    @BeforeEach
    @AfterEach
    void clean() {
        CoopTestBurst.reset();
    }

    @Test
    void nothingIsKeptWhenNoBurstRuns() {
        assertFalse(CoopTestBurst.recording());
        CoopTestBurst.note("own.x", 1d);
        CoopTestBurst.event("snapshot.in", "x", 1d);
        CoopTestBurst.frame("campaign", 0L, new FakeCamera());
        assertEquals(0, CoopTestBurst.rowCount());
        assertEquals(0, CoopTestBurst.eventsCopy().size());
    }

    @Test
    void aBurstRefusesALengthRateOrQualityOutOfRange() {
        assertThrows(IllegalArgumentException.class, () -> CoopTestBurst.start("", 0d, 15d, 640, 0.6d, 0L));
        assertThrows(IllegalArgumentException.class, () -> CoopTestBurst.start("", 16d, 15d, 640, 0.6d, 0L));
        assertThrows(IllegalArgumentException.class, () -> CoopTestBurst.start("", Double.NaN, 15d, 640, 0.6d, 0L));
        assertThrows(IllegalArgumentException.class, () -> CoopTestBurst.start("", 4d, -1d, 640, 0.6d, 0L));
        assertThrows(IllegalArgumentException.class, () -> CoopTestBurst.start("", 4d, 31d, 640, 0.6d, 0L));
        assertThrows(IllegalArgumentException.class, () -> CoopTestBurst.start("", 4d, 15d, 640, 0d, 0L));
        assertThrows(IllegalArgumentException.class, () -> CoopTestBurst.start("", 4d, 15d, 640, 1.5d, 0L));
        assertFalse(CoopTestBurst.recording());
    }

    @Test
    void everyFrameGetsARowWithItsTimingAndNotes() throws JSONException {
        JSONObject started = CoopTestBurst.start("straight burn", 1d, 0d, 640, 0.6d, 1_000 * MS);
        assertEquals("recording", started.getString("state"));
        assertEquals("straight-burn", started.getString("label"));
        FakeCamera camera = new FakeCamera();
        long[] at = {1_000 * MS, 1_016 * MS, 1_050 * MS};
        for (int i = 0; i < at.length; i++) {
            CoopTestBurst.note("own.x", 10d * i);
            CoopTestBurst.note("own.x", 10d * i + 1d); // the last note of a key wins
            CoopTestBurst.add("snapshots", 1d);
            CoopTestBurst.add("snapshots", 1d);
            CoopTestBurst.frame("campaign", at[i], camera);
        }
        List<CoopTestBurst.Row> rows = CoopTestBurst.rowsCopy();
        assertEquals(3, rows.size());
        assertEquals(0d, rows.get(0).dtMs(), 1e-9, "the first frame has no frame before it");
        assertEquals(16d, rows.get(1).dtMs(), 1e-9);
        assertEquals(34d, rows.get(2).dtMs(), 1e-9);
        assertEquals(50d, rows.get(2).tMs(), 1e-9);
        assertEquals(21d, rows.get(2).values().get("own.x"), 1e-9);
        assertEquals(2d, rows.get(2).values().get("snapshots"), 1e-9, "add sums within one frame only");
        assertEquals("campaign", rows.get(1).where());
        assertEquals(0, camera.taken, "fps 0 records rows only");
    }

    @Test
    void picturesComeAtTheAskedRateNotEveryFrame() throws JSONException {
        CoopTestBurst.start("", 2d, 10d, 640, 0.6d, 0L);
        FakeCamera camera = new FakeCamera();
        for (long t = 0; t < 1_000 * MS; t += 16 * MS) { // one second at about 60 fps
            CoopTestBurst.frame("campaign", t, camera);
        }
        assertTrue(camera.taken >= 9 && camera.taken <= 11, "about 10 pictures a second, got " + camera.taken);
        long shotRows = CoopTestBurst.rowsCopy().stream().filter(CoopTestBurst.Row::shot).count();
        assertEquals(camera.taken, shotRows, "each picture's frame is marked, so a measurement can leave it out");
        assertEquals(camera.taken, CoopTestBurst.shotCount());
    }

    @Test
    void oneVeryLateFrameDoesNotOweARunOfCatchUpPictures() throws JSONException {
        CoopTestBurst.start("", 5d, 10d, 640, 0.6d, 0L);
        FakeCamera camera = new FakeCamera();
        CoopTestBurst.frame("campaign", 0L, camera);             // picture 1
        CoopTestBurst.frame("campaign", 1_000 * MS, camera);     // a one-second hitch: picture 2
        CoopTestBurst.frame("campaign", 1_016 * MS, camera);     // not straight away again
        CoopTestBurst.frame("campaign", 1_032 * MS, camera);
        assertEquals(2, camera.taken);
        CoopTestBurst.frame("campaign", 1_060 * MS, camera);     // half a gap after the hitch
        assertEquals(3, camera.taken);
    }

    @Test
    void theBurstEndsOnTimeAndKeepsWhatItHas() throws JSONException {
        CoopTestBurst.start("", 0.1d, 0d, 640, 0.6d, 0L);
        FakeCamera camera = new FakeCamera();
        CoopTestBurst.frame("battle", 50 * MS, camera);
        assertTrue(CoopTestBurst.recording());
        CoopTestBurst.frame("battle", 100 * MS, camera);
        assertFalse(CoopTestBurst.recording());
        CoopTestBurst.note("late", 1d);
        CoopTestBurst.frame("battle", 120 * MS, camera);
        assertEquals(2, CoopTestBurst.rowCount());
        JSONObject status = CoopTestBurst.status();
        assertEquals("done", status.getString("state"));
        assertEquals("battle", status.getString("where"));
    }

    @Test
    void stopEndsABurstEarly() throws JSONException {
        CoopTestBurst.start("", 5d, 0d, 640, 0.6d, 0L);
        CoopTestBurst.frame("campaign", 0L, new FakeCamera());
        assertEquals("done", CoopTestBurst.stop().getString("state"));
        assertEquals(1, CoopTestBurst.rowCount());
    }

    @Test
    void failedPicturesStopAfterAFewAndTheRowsGoOn() throws JSONException {
        CoopTestBurst.start("", 5d, 30d, 640, 0.6d, 0L);
        FakeCamera camera = new FakeCamera();
        camera.fail = true;
        for (int i = 0; i < 20; i++) {
            CoopTestBurst.frame("campaign", i * 40L * MS, camera);
        }
        assertEquals(20, CoopTestBurst.rowCount());
        assertEquals(0, CoopTestBurst.shotCount());
        assertEquals("no frame", CoopTestBurst.status().getString("shotFailure"));
    }

    @Test
    void eventsCarryTheirFrameAndOnlyNumbers() throws JSONException {
        CoopTestBurst.start("", 5d, 0d, 640, 0.6d, 0L);
        FakeCamera camera = new FakeCamera();
        CoopTestBurst.frame("campaign", 0L, camera);
        CoopTestBurst.eventAt("snapshot.in", 20 * MS, "sentGameTimeMillis", 123_456_789L, "x", 1.5f,
                "added", true, "teleport", false, "name", "not a number");
        CoopTestBurst.frame("campaign", 30 * MS, camera);
        List<CoopTestBurst.Event> events = CoopTestBurst.eventsCopy();
        assertEquals(1, events.size());
        CoopTestBurst.Event e = events.get(0);
        assertEquals(1, e.frame(), "the event belongs to the frame being drawn when it came");
        assertEquals(20d, e.tMs(), 1e-9);
        assertEquals(1d, e.values().get("added"));
        assertEquals(0d, e.values().get("teleport"));
        JSONObject fetched = CoopTestBurst.fetch(0, 0, 8, 0);
        JSONObject v = fetched.getJSONArray("eventList").getJSONObject(0).getJSONObject("v");
        assertEquals(123_456_789L, v.getLong("sentGameTimeMillis"));
        assertFalse(v.has("name"), "a value that is not a number is left out, as JSON has no NaN");
    }

    @Test
    void theRunnerFetchesPageByPage() throws JSONException {
        CoopTestBurst.start("", 15d, 30d, 320, 0.5d, 0L);
        FakeCamera camera = new FakeCamera();
        for (int i = 0; i < 1_200; i++) {
            CoopTestBurst.note("i", i);
            CoopTestBurst.frame("campaign", i * 10L * MS, camera);
        }
        JSONObject first = CoopTestBurst.fetch(0, 0, 100, 0);
        JSONArray rows = first.getJSONArray("rowList");
        assertEquals(CoopTestBurst.MAX_ROWS_PER_FETCH, rows.length());
        assertEquals(CoopTestBurst.MAX_SHOTS_PER_FETCH, first.getJSONArray("shotList").length(),
                "a reply holds a few pictures, however many are asked for");
        JSONObject second = CoopTestBurst.fetch(rows.length(), 8, 2, 0);
        assertEquals(200, second.getJSONArray("rowList").length());
        assertEquals(1_000, second.getJSONArray("rowList").getJSONObject(0).getJSONObject("v").getInt("i"));
        JSONArray shots = second.getJSONArray("shotList");
        assertEquals(2, shots.length());
        JSONObject shot = shots.getJSONObject(0);
        assertEquals(9, shot.getInt("n"));
        assertEquals(320, shot.getInt("width"));
        assertTrue(shot.getString("jpegBase64").length() > 0);
        assertEquals(0, CoopTestBurst.fetch(5_000, 5_000, 8, 5_000).getJSONArray("rowList").length());
        assertTrue(first.getJSONArray("rowList").getJSONObject(0).has("dtMs"));
    }

    @Test
    void aRowTakesOnlySoManyDistinctNotes() throws JSONException {
        CoopTestBurst.start("", 5d, 0d, 640, 0.6d, 0L);
        for (int i = 0; i < CoopTestBurst.MAX_NOTES_PER_ROW + 20; i++) {
            CoopTestBurst.note("k" + i, i);
        }
        CoopTestBurst.note("k0", -1d); // a key already there still updates
        CoopTestBurst.frame("campaign", 0L, new FakeCamera());
        CoopTestBurst.Row row = CoopTestBurst.rowsCopy().get(0);
        assertEquals(CoopTestBurst.MAX_NOTES_PER_ROW, row.values().size());
        assertEquals(-1d, row.values().get("k0"));
    }

    @Test
    void aNewBurstForgetsTheOldOne() throws JSONException {
        CoopTestBurst.start("one", 5d, 10d, 640, 0.6d, 0L);
        CoopTestBurst.frame("campaign", 0L, new FakeCamera());
        int firstNo = CoopTestBurst.status().getInt("burst");
        CoopTestBurst.start("two", 5d, 10d, 640, 0.6d, 0L);
        assertEquals(0, CoopTestBurst.rowCount());
        assertEquals(0, CoopTestBurst.shotCount());
        assertEquals(firstNo + 1, CoopTestBurst.status().getInt("burst"));
    }

    @Test
    void bigClockValuesSurviveTheRounding() {
        assertEquals(1.235d, CoopTestBurst.round3(1.23456d), 1e-12);
        double clock = 5_000_000_000_123d;
        assertEquals(clock, CoopTestBurst.round3(clock), 0.5d);
    }

    @Test
    void theNamedTraceFieldsTheLagDiagnosisAsksForAreNoted() throws Exception {
        // The jerk diagnosis (features/jerk-fix/BURST_TRACE_FIELDS.md) reads these columns by name.
        List<String> missing = new ArrayList<>();
        String sources = String.join("\n",
                read("coop/debug/CoopTestBurstFrame.java"),
                read("coop/fleet/CoopFleetMirror.java"),
                read("coop/net/CoopNetPump.java"),
                read("coop/campaign/CoopFollowPartnerAbility.java"),
                read("coop/joint/JointBattleViewPanel.java"),
                read("coop/joint/JointViewModel.java"),
                read("coop/joint/JointCommandCombatPlugin.java"));
        for (String key : Set.of("\"paused\"", "\"follow.on\"", "\"focus\"", "\"cam.zoom\"", "\"amount\"",
                "\"mirror.samples\"", "\"mirror.newest\"", "\"mirror.coasting\"", "\"tl.cursor\"", "\"tl.driftEma\"",
                "\"tl.timescale\"", "\"tl.latest\"", "\"tl.streamRate\"", "\"follow.cmd\"", "\"snapshot.in\"", "\"snapshot.out\"",
                "\"view.frame\"", "\"view.sent\"", "\"p2.x\"", "\"own.x\"", "\"view.offsetMs\"", "\"view.alpha\"", "\"view.coasted\"")) {
            if (!sources.contains(key)) {
                missing.add(key);
            }
        }
        assertEquals(List.of(), missing);
    }

    private static String read(String path) throws java.io.IOException {
        return java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/" + path));
    }
}
