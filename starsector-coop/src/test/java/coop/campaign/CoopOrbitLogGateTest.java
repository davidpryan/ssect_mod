package coop.campaign;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CoopOrbitLogGateTest {

    private final CoopOrbitLogGate gate = new CoopOrbitLogGate();

    @Test
    void anUnchangedLocationIsLoggedOnceAMinuteWithTheAppliesItStoodFor() {
        assertEquals("", gate.admit("corvus", 12, 12, 0L));
        for (int second = 1; second < 60; second++) {
            assertNull(gate.admit("corvus", 12, 12, second * 1000L), "second " + second);
        }
        assertEquals(" (+59 unchanged)", gate.admit("corvus", 12, 12, 60_000L));
    }

    @Test
    void aChangeOfCountsIsLoggedAtOnce() {
        gate.admit("corvus", 12, 12, 0L);
        assertNull(gate.admit("corvus", 12, 12, 1_000L));
        assertEquals(" (+1 unchanged)", gate.admit("corvus", 12, 11, 2_000L), "a body stopped resolving");
        assertNull(gate.admit("corvus", 12, 11, 3_000L));
    }

    @Test
    void eachLocationKeepsItsOwnSchedule() {
        assertEquals("", gate.admit("corvus", 12, 12, 0L));
        assertEquals("", gate.admit("askonia", 30, 30, 500L));
        assertNull(gate.admit("corvus", 12, 12, 1_000L));
        assertNull(gate.admit("askonia", 30, 30, 1_500L));
    }

    @Test
    void aClockThatSteppedBackLogsRatherThanStayingSilent() {
        gate.admit("corvus", 12, 12, 100_000L);
        assertEquals("", gate.admit("corvus", 12, 12, 5_000L));
    }

    @Test
    void theOldestLocationIsForgottenPastTheCap() {
        for (int i = 0; i <= CoopOrbitLogGate.MAX_LOCATIONS; i++) {
            gate.admit("system-" + i, 1, 1, 0L);
        }
        assertEquals("", gate.admit("system-0", 1, 1, 1_000L), "forgotten, so logged as new");
        assertNull(gate.admit("system-" + CoopOrbitLogGate.MAX_LOCATIONS, 1, 1, 1_000L));
    }
}
