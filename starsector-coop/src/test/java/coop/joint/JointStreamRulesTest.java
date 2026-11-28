package coop.joint;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The battle stream's pure rules: settings, the JS1 watch line, pacing, the frame body. */
class JointStreamRulesTest {

    @AfterEach
    void reset() {
        JointHooks.reset();
    }

    // ---- settings --------------------------------------------------------------------------------

    @Test
    void settingsDefaultToTheMeasuredMediumPreset() {
        JointStreamSettings s = JointStreamSettings.fromMap(Map.of());
        assertTrue(s.enabled());
        assertEquals(960, s.width());
        assertEquals(15, s.fps());
        assertEquals(0.5f, s.quality(), 1e-6);
        assertEquals(2, s.inFlight());
        assertFalse(s.encodeThread());
        assertFalse(s.pbo());
        assertEquals(67L, s.intervalMillis());
        assertEquals(JointStreamSettings.DEFAULTS, JointStreamSettings.fromMap(null));
    }

    @Test
    void aPresetSetsEverythingAndSingleKeysOverrideIt() {
        JointStreamSettings low = JointStreamSettings.fromMap(Map.of(JointStreamSettings.KEY_PRESET, "LOW"));
        assertEquals(640, low.width());
        assertEquals(12, low.fps());
        JointStreamSettings high = JointStreamSettings.fromMap(Map.of(JointStreamSettings.KEY_PRESET, "high",
                JointStreamSettings.KEY_FPS, "30", JointStreamSettings.KEY_THREAD, "on",
                JointStreamSettings.KEY_PBO, "true", JointStreamSettings.KEY_ENABLED, "false"));
        assertEquals(1280, high.width());
        assertEquals(30, high.fps());
        assertTrue(high.encodeThread());
        assertTrue(high.pbo());
        assertFalse(high.enabled());
        assertEquals(JointStreamSettings.MEDIUM, JointStreamSettings.preset("nonsense"));
    }

    @Test
    void settingsAreClampedAndGarbageFallsBack() {
        JointStreamSettings s = JointStreamSettings.fromMap(Map.of(JointStreamSettings.KEY_WIDTH, "99999",
                JointStreamSettings.KEY_FPS, "-3", JointStreamSettings.KEY_QUALITY, "NaN",
                JointStreamSettings.KEY_IN_FLIGHT, "40", JointStreamSettings.KEY_ENABLED, "maybe"));
        assertEquals(JointStreamSettings.MAX_WIDTH, s.width());
        assertEquals(JointStreamSettings.MIN_FPS, s.fps());
        assertEquals(0.5f, s.quality(), 1e-6);
        assertEquals(JointStreamSettings.MAX_IN_FLIGHT, s.inFlight());
        assertTrue(s.enabled());
        assertEquals(961 & ~1, new JointStreamSettings(true, 961, 15, 0.5f, 2, false, false).width());
    }

    @Test
    void captureKeepsTheScreensShapeAndNeverUpscales() {
        JointStreamSettings s = JointStreamSettings.DEFAULTS;
        assertArrayEquals(new int[]{960, 540}, s.captureSize(1920, 1080));
        assertArrayEquals(new int[]{960, 600}, s.captureSize(2880, 1800)); // a Retina MacBook
        assertArrayEquals(new int[]{800, 600}, s.captureSize(800, 600));
        assertArrayEquals(new int[]{0, 0}, s.captureSize(0, 600));
        int[] odd = s.captureSize(1366, 767);
        assertEquals(0, odd[0] % 2);
        assertEquals(0, odd[1] % 2);
    }

    // ---- JS1 watch line --------------------------------------------------------------------------

    @Test
    void watchLinesRoundTripAndRefuseGarbage() {
        assertEquals("JS1|open|42", JointStreamWatch.encodeOpen(42));
        assertEquals("JS1|open|0", JointStreamWatch.encodeOpen(-5));
        assertEquals(new JointStreamWatch.Signal(true, 42), JointStreamWatch.decode("JS1|open|42"));
        assertEquals(new JointStreamWatch.Signal(false, 0), JointStreamWatch.decode(JointStreamWatch.encodeClosed()));
        assertNull(JointStreamWatch.decode("JS1|open|x"));
        assertNull(JointStreamWatch.decode("JS1|open|-1"));
        assertNull(JointStreamWatch.decode("JS1|ajar"));
        assertNull(JointStreamWatch.decode("JV1|open"));
        assertNull(JointStreamWatch.decode(null));
        assertTrue(JointStreamWatch.isLine("JS1|whatever"));
        assertFalse(JointStreamWatch.isLine("JK1|1|2|||0|0|0"));
    }

    @Test
    void theFighterStopsWatchingSoonAfterTheLastWord() {
        JointStreamWatch w = new JointStreamWatch();
        assertFalse(w.watching(0));
        assertTrue(w.onSignal(new JointStreamWatch.Signal(true, 5), 1_000));
        assertFalse(w.onSignal(new JointStreamWatch.Signal(true, 4), 1_100), "already open");
        assertEquals(5, w.ackSeq(), "acks never go backwards");
        assertTrue(w.watching(1_100 + JointStreamWatch.TIMEOUT_MILLIS));
        assertFalse(w.watching(1_101 + JointStreamWatch.TIMEOUT_MILLIS));
        assertFalse(w.watching(500), "a clock that went back does not count as watching");
        w.onSignal(new JointStreamWatch.Signal(false, 0), 1_200);
        assertFalse(w.watching(1_200));
        assertFalse(w.onSignal(null, 1_300));
    }

    @Test
    void thePartnerHeartbeatAndAckRateAreBounded() {
        assertTrue(JointStreamWatch.heartbeatDue(0, JointStreamWatch.HEARTBEAT_MILLIS));
        assertFalse(JointStreamWatch.heartbeatDue(0, JointStreamWatch.HEARTBEAT_MILLIS - 1));
        assertTrue(JointStreamWatch.heartbeatDue(5_000, 4_000));
        assertTrue(JointStreamWatch.HEARTBEAT_MILLIS * 3 < JointStreamWatch.TIMEOUT_MILLIS,
                "two lost heartbeats must not stop the stream");
        assertFalse(JointStreamWatch.ackAllowed(1_000, 1_010));
        assertTrue(JointStreamWatch.ackAllowed(1_000, 1_000 + 1000 / JointStreamWatch.MAX_ACKS_PER_SECOND));
    }

    @Test
    void streamLinesNeverReachTheOrderQueue() {
        JointHooks.offerRemoteOrder("JS1|open|3");
        JointHooks.offerRemoteOrder("JK1|1|2|FIRE|-|||0");
        JointHooks.offerRemoteOrder("JV1|open");
        assertEquals(List.of("JS1|open|3"), JointHooks.drainStreamSignals());
        assertEquals(List.of("JK1|1|2|FIRE|-|||0", "JV1|open"), JointHooks.drainRemoteOrders());
        assertEquals(List.of(), JointHooks.drainStreamSignals());
    }

    @Test
    void everyJointLineTagIsDistinct() {
        // JOINT_ORDER alone carries six kinds of line, and each is routed by its tag: two features
        // that pick the same tag silently starve one of them (join any battle and the remote pilot
        // both used JP1 once).
        List<String> tags = List.of(JointOrderCodec.ORDER_TAG, JointOrderCodec.ACK_TAG, JointFleetRequest.TAG,
                JointFleetRequest.REPLY_TAG, JointDoctrine.TAG, JointMapWatch.TAG, JointViewWatch.TAG,
                JointPilotInput.TAG, JoinBattleWire.REQUEST_TAG, JointStreamWatch.TAG, JointFrameCodec.TAG,
                JointFrameCodec.NOTICE_TAG);
        assertEquals(tags.size(), new java.util.HashSet<>(tags).size(), "duplicate tag in " + tags);
    }

    @Test
    void eachOrderLineReachesItsOwnReader() {
        String order = JointOrderCodec.encode(JointOrder.untargeted(3L, JointSeat.PARTNER, JointOrderType.CANCEL,
                List.of("p:a"), ""));
        String map = JointMapWatch.encode(true);
        String pilot = new JointPilotInput(1L, 0L, java.util.Set.of("FIRE"), JointPilotInput.AIM_NONE, 0f, 0f, 0L)
                .encode();
        String join = JoinBattleWire.encodeRequest(new JoinBattleWire.Request("b1", 7, JoinBattleWire.Kind.SHIP, "s1"));
        String watch = JointStreamWatch.encodeOpen(5L);
        for (String body : List.of(order, map, pilot, join, watch)) {
            JointHooks.offerRemoteOrder(body);
        }
        assertEquals(List.of(watch), JointHooks.drainStreamSignals());
        assertEquals(List.of(join), JointHooks.drainPilotRequests());
        List<String> orders = JointHooks.drainRemoteOrders();
        assertEquals(List.of(order, map, pilot), orders);
        JointRemotePilot remote = new JointRemotePilot();
        assertFalse(remote.offer(order, 0L));
        assertFalse(remote.offer(map, 0L));
        assertTrue(remote.offer(pilot, 0L), "the remote pilot takes its own line");
    }

    @Test
    void framesAreLatestWinsAndTheFlushHookIsContained() {
        assertNull(JointHooks.takeFrame());
        JointHooks.offerFrame("a");
        JointHooks.offerFrame("b");
        JointHooks.offerFrame("");
        assertEquals("b", JointHooks.takeFrame());
        assertNull(JointHooks.takeFrame());
        int[] flushed = {0};
        JointHooks.setFlush(() -> flushed[0]++);
        JointHooks.flush();
        assertEquals(1, flushed[0]);
        JointHooks.setFlush(() -> {
            throw new IllegalStateException("socket gone");
        });
        JointHooks.flush();
        JointHooks.reset();
        JointHooks.flush();
        assertEquals(1, flushed[0]);
    }

    // ---- pacing ---------------------------------------------------------------------------------

    @Test
    void thePacerWaitsForTheIntervalAndForAcks() {
        long t = 1_000_000L;
        JointStreamPacer p = new JointStreamPacer(t);
        assertTrue(p.due(t, 66, 2), "first frame goes at once");
        p.onCaptured(t);
        long s1 = p.nextSeq(t);
        assertEquals(t, s1, "seqs start at the battle's wall clock");
        assertFalse(p.due(t + 10, 66, 2));
        assertTrue(p.due(t + 66, 66, 2));
        p.onCaptured(t + 66);
        p.nextSeq(t + 66);
        assertEquals(2, p.unacked());
        assertFalse(p.due(t + 140, 66, 2), "two in flight: wait for an ack");
        p.onAck(s1, t + 150);
        assertEquals(1, p.unacked());
        assertTrue(p.due(t + 150, 66, 2));
    }

    @Test
    void acksFromAnotherBattleOrTheFutureAreIgnored() {
        JointStreamPacer p = new JointStreamPacer(5_000_000L);
        p.nextSeq(5_000_000L);
        p.onAck(4_999_000L, 5_000_010L); // the last battle's frames
        assertEquals(1, p.unacked());
        p.onAck(9_999_999L, 5_000_010L); // beyond anything sent
        assertEquals(1, p.unacked());
        p.onAck(5_000_000L, 5_000_020L);
        assertEquals(0, p.unacked());
        p.onAck(5_000_000L, 5_000_030L);
        assertEquals(0, p.unacked());
    }

    @Test
    void aStalledWindowLetsOneProbeFrameThroughPerStallPeriod() {
        long t = 10_000_000L;
        JointStreamPacer p = new JointStreamPacer(t);
        p.nextSeq(t);
        p.nextSeq(t);
        assertFalse(p.windowOpen(t + JointStreamPacer.STALL_MILLIS - 1, 2));
        assertTrue(p.windowOpen(t + JointStreamPacer.STALL_MILLIS, 2));
        p.nextSeq(t + JointStreamPacer.STALL_MILLIS);
        assertEquals(1, p.stalls());
        assertFalse(p.windowOpen(t + JointStreamPacer.STALL_MILLIS + 10, 2), "one probe, then wait again");
    }

    @Test
    void captureSoonSkipsTheIntervalButNotTheWindow() {
        long t = 2_000_000L;
        JointStreamPacer p = new JointStreamPacer(t);
        p.onCaptured(t);
        p.nextSeq(t);
        p.captureSoon();
        assertTrue(p.due(t + 1, 1_000, 2));
        p.nextSeq(t + 1);
        p.captureSoon();
        assertFalse(p.due(t + 2, 1_000, 2));
    }

    // ---- frame body ------------------------------------------------------------------------------

    @Test
    void frameBodiesRoundTrip() {
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, 1, 2, 3, (byte) 0xFB, (byte) 0xFF, (byte) 0xD9, 99, 98};
        String body = JointFrameCodec.encode(7, 123456, 960, 540, 1920, 1080, 4, jpeg, 8);
        assertNotNull(body);
        assertTrue(body.startsWith("JI1|7|123456|960|540|1920|1080|4|"));
        assertFalse(body.contains("+") || body.contains("/") || body.contains("="),
                "URL-safe base64 without padding needs no JSON escape");
        JointFrameCodec.Frame f = JointFrameCodec.decode(body);
        assertNotNull(f);
        assertEquals(7, f.seq());
        assertEquals(1920, f.sourceWidth());
        assertEquals(4, f.encodeMillis());
        assertArrayEquals(java.util.Arrays.copyOf(jpeg, 8), f.jpeg());
        JointFrameCodec.Frame header = JointFrameCodec.decodeHeader(body);
        assertNotNull(header);
        assertNull(header.jpeg());
    }

    @Test
    void unreadableOrOversizedBodiesAreRefused() {
        assertNull(JointFrameCodec.encode(1, 0, 10, 10, 10, 10, 0, null, 0));
        assertNull(JointFrameCodec.encode(1, 0, 10, 10, 10, 10, 0, new byte[4], 5));
        byte[] huge = new byte[JointFrameCodec.MAX_BODY_CHARS];
        assertNull(JointFrameCodec.encode(1, 0, 10, 10, 10, 10, 0, huge, huge.length));
        assertNull(JointFrameCodec.decode("JI1|1|0|10|10|10|10|0|!!!not base64"));
        assertNull(JointFrameCodec.decode("JI1|0|0|10|10|10|10|0|AAAAAA"), "seq 0 is never sent");
        assertNull(JointFrameCodec.decode("JI1|1|0|0|10|10|10|0|AAAAAA"));
        assertNull(JointFrameCodec.decode("JI1|1|0|10|10|10|10|AAAAAA"), "a field missing");
        assertNull(JointFrameCodec.decode("JF2|1|0|10|10|10|10|0|AAAAAA"));
        assertNull(JointFrameCodec.decode(null));
    }

    @Test
    void noticesCarryAReasonAndAreNotFrames() {
        String notice = JointFrameCodec.encodeNotice("turned off\nhere");
        assertEquals("turned off here", JointFrameCodec.decodeNotice(notice));
        assertNull(JointFrameCodec.decode(notice));
        assertNull(JointFrameCodec.decodeNotice("JI1|1|2|3"));
        assertTrue(JointFrameCodec.encodeNotice("x".repeat(1000)).length() < 400);
    }

    // ---- panel geometry --------------------------------------------------------------------------

    @Test
    void thePictureKeepsItsShapeInsideThePanel() {
        assertArrayEquals(new float[]{0f, 100f, 1600f, 900f}, JointStreamPanel.fit(0f, 0f, 1600f, 1100f, 16f / 9f), 0.01f);
        assertArrayEquals(new float[]{100f, 0f, 800f, 600f}, JointStreamPanel.fit(0f, 0f, 1000f, 600f, 4f / 3f), 0.01f);
        assertArrayEquals(new float[]{5f, 5f, 10f, 10f}, JointStreamPanel.fit(5f, 5f, 10f, 10f, Float.NaN), 0.01f);
    }

    @Test
    void theMouseMapsToFractionsOfTheFightersScreen() {
        float[] drawn = {100f, 50f, 800f, 450f};
        assertArrayEquals(new float[]{0f, 0f}, JointStreamPanel.normalized(100f, 50f, drawn), 1e-6f);
        assertArrayEquals(new float[]{0.5f, 0.5f}, JointStreamPanel.normalized(500f, 275f, drawn), 1e-6f);
        assertArrayEquals(new float[]{1f, 1f}, JointStreamPanel.normalized(900f, 500f, drawn), 1e-6f);
        assertTrue(Float.isNaN(JointStreamPanel.normalized(99f, 60f, drawn)[0]), "off the picture: no aim");
        assertTrue(Float.isNaN(JointStreamPanel.normalized(10f, 10f, new float[]{0f, 0f, 0f, 0f})[0]));
    }

    @Test
    void theStreamTakesNearlyTheWholeScreen() {
        float[] size = JointMapDialog.streamSize(2560f, 1440f);
        assertEquals(2560f - 2 * JointMapDialog.STREAM_MARGIN, size[0], 0.01f);
        assertEquals(1440f - 2 * JointMapDialog.STREAM_MARGIN, size[1], 0.01f);
        assertArrayEquals(new float[]{1024f, 700f}, JointMapDialog.streamSize(Float.NaN, -1f), 0.01f);
        assertArrayEquals(new float[]{400f, 300f}, JointMapDialog.streamSize(100f, 100f), 0.01f);
    }
}
