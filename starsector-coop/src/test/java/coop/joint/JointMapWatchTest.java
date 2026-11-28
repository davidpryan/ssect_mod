package coop.joint;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointMapWatchTest {

    @Test
    void theLinesRoundTripAndAnythingElseIsAnOrder() {
        assertEquals(Boolean.TRUE, JointMapWatch.decode(JointMapWatch.encode(true)));
        assertEquals(Boolean.FALSE, JointMapWatch.decode(JointMapWatch.encode(false)));
        assertNull(JointMapWatch.decode("JV1|maybe"));
        assertNull(JointMapWatch.decode(null));
        String order = JointOrderCodec.encode(JointOrder.untargeted(3L, JointSeat.PARTNER, JointOrderType.CANCEL,
                java.util.List.of("p:a"), ""));
        assertNull(JointMapWatch.decode(order), "an order is not a map-view line");
    }

    @Test
    void anOlderFighterSkipsTheLineAsAnUnreadableOrder() {
        assertNull(JointOrderCodec.decode(JointMapWatch.encode(true)));
    }

    @Test
    void fastWhileOpenIdleOnceClosedOrSilent() {
        JointMapWatch watch = new JointMapWatch();
        long t = 1_000_000L;
        assertEquals(JointMapWatch.IDLE_INTERVAL_MILLIS, watch.intervalMillis(t), "nobody has said anything");
        assertTrue(watch.onSignal(true, t), "just opened: send a snapshot now");
        assertEquals(JointMapWatch.WATCHED_INTERVAL_MILLIS, watch.intervalMillis(t + 100));
        assertFalse(watch.onSignal(true, t + JointMapWatch.HEARTBEAT_MILLIS), "a heartbeat is not a new open");
        assertTrue(watch.watching(t + JointMapWatch.HEARTBEAT_MILLIS + JointMapWatch.TIMEOUT_MILLIS));
        assertFalse(watch.watching(t + JointMapWatch.HEARTBEAT_MILLIS + JointMapWatch.TIMEOUT_MILLIS + 1),
                "a lost close or a dropped link falls back to the idle rate");
        watch.onSignal(true, t + 20_000L);
        watch.onSignal(false, t + 20_500L);
        assertFalse(watch.watching(t + 20_600L));
        assertEquals(JointMapWatch.IDLE_INTERVAL_MILLIS, watch.intervalMillis(t + 20_600L));
    }

    @Test
    void theHeartbeatRepeatsEveryFewSeconds() {
        assertFalse(JointMapWatch.heartbeatDue(10_000L, 10_000L + JointMapWatch.HEARTBEAT_MILLIS - 1));
        assertTrue(JointMapWatch.heartbeatDue(10_000L, 10_000L + JointMapWatch.HEARTBEAT_MILLIS));
        assertTrue(JointMapWatch.heartbeatDue(10_000L, 5_000L), "a clock that jumped back does not stall it");
        assertTrue(JointMapWatch.HEARTBEAT_MILLIS * 2 < JointMapWatch.TIMEOUT_MILLIS,
                "two lost heartbeats in a row still keep the stream fast");
    }

    @Test
    void aMapThatNeverOpenedSendsNothing() {
        java.util.List<JointHooks.Outbound> out = new java.util.ArrayList<>();
        try {
            JointHooks.setOutboundSink(out::add);
            JointMapDialog dialog = new JointMapDialog("Ayo", JointCommandMode.CO_ADMIRALS, () -> { }, () -> 50_000L);
            dialog.tickWatch();
            dialog.close();
            assertTrue(out.isEmpty(), String.valueOf(out));
        } finally {
            JointHooks.reset();
        }
    }
}
