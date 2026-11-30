package coop.debug;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopRecordModeTest {

    @Test
    void onlyClearOnValuesTurnItOn() {
        assertTrue(CoopRecordMode.switchedOn("1"));
        assertTrue(CoopRecordMode.switchedOn(" ON "));
        assertFalse(CoopRecordMode.switchedOn(null));
        assertFalse(CoopRecordMode.switchedOn("0"));
        assertFalse(CoopRecordMode.switchedOn("off"));
    }

    @Test
    void shotNamesSortInOrder() {
        assertEquals("coop_rec_123_0007.jpg.b64", CoopRecordMode.shotName("123", 7));
    }

    @Test
    void wireLinesStayAsTheyWereWithoutRecordMode() {
        // The test JVM does not record; the log level alone decides, as before issue #139.
        assertTrue(CoopRecordMode.wireLinesAllowed());
    }

    @Test
    void theHitchLineSaysWhatRanLast() {
        assertEquals("Coop record hitch: 140 ms between campaign frames (+2 more since the last line, worst 90 ms); "
                        + "last record job: shot 30 ms ago; in the join window",
                CoopRecordMode.hitchLine(new CoopFrameGapWatch.Hitch(140L, 2, 90L), "shot 30 ms ago", true));
        assertEquals("Coop record hitch: 70 ms between campaign frames; last record job: none",
                CoopRecordMode.hitchLine(new CoopFrameGapWatch.Hitch(70L, 0, 0L), "none", false));
    }

    @Test
    void recordModeIsNotATestTool() {
        assertEquals(java.util.List.of(), CoopTestTools.active(k -> CoopRecordMode.PROPERTY.equals(k) ? "1" : null));
    }
}
