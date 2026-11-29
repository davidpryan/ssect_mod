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
    void recordModeIsNotATestTool() {
        assertEquals(java.util.List.of(), CoopTestTools.active(k -> CoopRecordMode.PROPERTY.equals(k) ? "1" : null));
    }
}
