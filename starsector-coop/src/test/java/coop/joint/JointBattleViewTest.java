package coop.joint;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The partner's battle view: frame codec and budget, the stream switch, playback, the session. */
class JointBattleViewTest {

    @AfterEach
    void clearHooks() {
        JointHooks.reset();
    }

    // ---- fixtures --------------------------------------------------------------------------------

    private static JointViewFrame.Header header(long seq, long wall, long combat, boolean paused) {
        return new JointViewFrame.Header("b1", seq, wall, combat, paused, 12000f, 9000f, 2, 1);
    }

    private static JointViewFrame.Ship ship(int n, float x, float y, float facing, float vx, float vy, float... angles) {
        return new JointViewFrame.Ship(n, x, y, facing, vx, vy, 80, 30, 10, "e", 100, facing, 90f, angles);
    }

    private static JointViewFrame frame(long seq, long wall, long combat, boolean paused, List<JointViewFrame.Ship> ships,
                                        List<JointViewFrame.Shot> shots, List<JointViewFrame.Blast> blasts) {
        return new JointViewFrame(header(seq, wall, combat, paused), null, List.of(), List.of(), List.of(), List.of(),
                ships, null, List.of(), blasts, List.of(), shots, List.of());
    }

    private static JointViewFrame full() {
        JointViewFrame.ShipDef def = new JointViewFrame.ShipDef(2, 0, "pa", 3, "graphics/ships/hammerhead.png", 96f,
                112.5f, 48f, 56.2f, 70f, 4f, -1f, 0xFF66CCFF, 0x4066CCFF, "ISS Pipe | Wrench", "Hammerhead");
        JointViewFrame.WeaponDef gun = new JointViewFrame.WeaponDef(2, 0, "heavymauler", 30f, -12f, false, 8f, 14.5f,
                "graphics/weapons/heavy_mauler_turret_base.png", "");
        JointViewFrame.EngineDef nozzle = new JointViewFrame.EngineDef(2, 0, -50f, 0f, 180f, 12f, 30f, 0xFFFFA040);
        JointViewFrame.ShotDef bolt = new JointViewFrame.ShotDef(1, 'b', "", 0xFFFFFFFF, 0xC0FF8040, 30f, 6f, 0f, 0f);
        JointViewFrame.Pilot pilot = new JointViewFrame.Pilot(2, 70, 85, "Accelerated Ammo Feeder", 'c', 43, 0, 0, 1,
                List.of(new JointViewFrame.Group(2, false), new JointViewFrame.Group(1, true)), 5,
                List.of(new JointViewFrame.Gun(0, 40, 60, 25, false)));
        return new JointViewFrame(header(9L, 5000L, 61_234L, false),
                new JointViewFrame.Background("graphics/backgrounds/background4.jpg", 0xFF101820),
                List.of(def), List.of(gun), List.of(nozzle), List.of(bolt),
                List.of(ship(2, 100.4f, -250.6f, 91f, 20f, 0f, 87f), ship(5, 900f, 400f, 270f, 0f, -30f)), pilot,
                List.of(new JointTacticalSnapshot.Objective(0, 0f, 0f, 1, "nav_buoy")),
                List.of(new JointViewFrame.Blast(300f, 300f, 80f, 0xFFFFAA50)),
                List.of(new JointViewFrame.Beam(0f, 0f, 500f, 10f, 12.5f, 0xFFFFFFFF, 0xFF80C0FF, 90)),
                List.of(new JointViewFrame.Shot(1, 150f, -240f, 600f, 10f, 1f, 100)),
                List.of(new JointViewFrame.Rock(-800f, 50f, 40f, 33f)));
    }

    // ---- codec -----------------------------------------------------------------------------------

    @Test
    void aFullFrameRoundTrips() {
        JointViewFrame back = JointViewFrame.decode(full().encode(JointViewFrame.DEFAULT_MAX_BYTES));
        assertNotNull(back);
        assertEquals("b1", back.header().battleId());
        assertEquals(9L, back.header().seq());
        assertEquals(5000L, back.header().wallMillis());
        assertEquals(61_234L, back.header().combatMillis());
        assertEquals(2, back.header().pilot());
        assertEquals("graphics/backgrounds/background4.jpg", back.background().sprite());
        JointViewFrame.ShipDef d = back.shipDefs().get(0);
        assertEquals("ISS Pipe | Wrench", d.name(), "a name with the field separator survives");
        assertTrue(d.has('p') && d.has('a') && !d.has('c'));
        assertEquals(112.5f, d.height(), 0.001f, "sprite sizes keep one decimal");
        assertEquals(56.2f, d.centerY(), 0.001f);
        assertEquals(0x4066CCFF, d.innerColor(), "colours keep their alpha");
        assertEquals("heavymauler", back.weaponDefs().get(0).weaponId());
        assertEquals(14.5f, back.weaponDefs().get(0).centerY(), 0.001f);
        assertEquals(180f, back.engineDefs().get(0).angle(), 0.001f);
        assertEquals('b', back.shotDefs().get(0).kind());
        assertEquals(0xC0FF8040, back.shotDefs().get(0).fringe());
        assertEquals(2, back.ships().size());
        JointViewFrame.Ship s = back.ships().get(0);
        assertEquals(100f, s.x(), 0.001f, "positions travel as whole units");
        assertEquals(-251f, s.y(), 0.001f);
        assertEquals(87f, s.angles()[0], 0.001f);
        assertEquals(0, back.ships().get(1).angles().length);
        JointViewFrame.Pilot p = back.pilot();
        assertEquals("Accelerated Ammo Feeder", p.system());
        assertEquals('c', p.state());
        assertEquals(43, p.cooldownTenths());
        assertEquals(2, p.groups().size());
        assertTrue(p.groups().get(1).autofire());
        assertEquals(40, p.guns().get(0).ammo());
        assertEquals(5, p.target());
        assertEquals("nav_buoy", back.objectives().get(0).type());
        assertEquals(1, back.blasts().size());
        assertEquals(12.5f, back.beams().get(0).width(), 0.001f);
        assertEquals(600f, back.shots().get(0).vx(), 0.001f);
        assertEquals(40f, back.rocks().get(0).radius(), 0.001f);
    }

    @Test
    void anOverfullFrameDropsTheFarShotsFirstAndKeepsShipsAndPilot() {
        List<JointViewFrame.Shot> shots = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            shots.add(new JointViewFrame.Shot(1, i, i, 100f, 100f, 45f, 100));
        }
        JointViewFrame big = new JointViewFrame(header(1L, 0L, 0L, false), null, List.of(), List.of(), List.of(),
                List.of(), List.of(ship(2, 0f, 0f, 0f, 0f, 0f), ship(3, 10f, 10f, 0f, 0f, 0f)), full().pilot(),
                List.of(), List.of(), List.of(), shots, List.of());
        String text = big.encode(2_000);
        assertTrue(text.length() <= 2_000);
        JointViewFrame back = JointViewFrame.decode(text);
        assertNotNull(back);
        assertEquals(2, back.ships().size());
        assertNotNull(back.pilot());
        assertTrue(back.shots().size() > 0 && back.shots().size() < 500);
        assertEquals(0f, back.shots().get(0).x(), 0.001f, "the nearest (first) shots are the ones kept");
    }

    @Test
    void badInputNeverThrows() {
        assertNull(JointViewFrame.decode(null));
        assertNull(JointViewFrame.decode("JP1|1|2"));
        assertNull(JointViewFrame.decode("H|b1|x|0|0|0|0|0|0|0"));
        JointViewFrame back = JointViewFrame.decode("H|b1|1|0|0|0|100|100|-1|-1\nS|2|nope\nZ|future|record\n"
                + "S|3|1|2|3|0|0|50|0|0||100|0|0|\nP|1|NaN|0|0|0|0|100");
        assertNotNull(back);
        assertEquals(1, back.ships().size(), "the unreadable ship is skipped, the good one kept");
        assertEquals(3, back.ships().get(0).n());
        assertEquals(0, back.shots().size(), "a non-finite number is not a position");
        assertEquals(0xFFFFFFFF, JointViewFrame.parseRgba("zz"));
        assertEquals(0xFF123456, JointViewFrame.parseRgba("123456"));
        assertEquals("12345680", JointViewFrame.rgba(0x80123456));
    }

    // ---- the stream switch -----------------------------------------------------------------------

    @Test
    void theViewWatchLineIsItsOwnTagInsideJointOrder() {
        Set<String> tags = Set.of(JointViewWatch.TAG, JointMapWatch.TAG, JointPilotInput.TAG, JoinBattleWire.REQUEST_TAG);
        assertEquals(4, tags.size(), "every line inside JOINT_ORDER has its own tag");
        String open = JointViewWatch.encode(true);
        assertNull(JointMapWatch.decode(open));
        assertNull(JointPilotInput.decode(open));
        assertFalse(JoinBattleWire.isRequest(open));
        assertNull(JointOrderCodec.decode(open));
        assertNull(JointViewWatch.decode(JointMapWatch.encode(true)));
        assertNull(JointViewWatch.decode(new JointPilotInput(1L, 2L, Set.of("FIRE"), JointPilotInput.AIM_NONE, 0f, 0f,
                0L).encode()));
        JointHooks.reset();
        try {
            JointHooks.offerRemoteOrder(open);
            assertTrue(JointHooks.drainPilotRequests().isEmpty(), "not mistaken for a join request");
            assertEquals(List.of(open), JointHooks.drainRemoteOrders());
        } finally {
            JointHooks.reset();
        }
    }

    @Test
    void theViewWatchOpensTimesOutAndSetsTheRate() {
        assertEquals(Boolean.TRUE, JointViewWatch.decode(JointViewWatch.encode(true)));
        assertEquals(Boolean.FALSE, JointViewWatch.decode(JointViewWatch.encode(false)));
        assertNull(JointViewWatch.decode("JV1|open"), "the map's line is not the view's");
        assertNull(JointViewWatch.decode(null));
        JointViewWatch w = new JointViewWatch();
        assertFalse(w.watching(0L));
        assertTrue(w.onSignal(true, 1_000L), "first open: send every definition again");
        assertFalse(w.onSignal(true, 2_000L), "a heartbeat is not a new open");
        assertTrue(w.watching(2_000L + JointViewWatch.TIMEOUT_MILLIS));
        assertFalse(w.watching(2_001L + JointViewWatch.TIMEOUT_MILLIS), "a dropped link stops the stream");
        w.onSignal(false, 3_000L);
        assertFalse(w.watching(3_000L));
        assertEquals(50L, JointViewWatch.intervalMillis(Map.of()));
        assertEquals(33L, JointViewWatch.intervalMillis(Map.of(JointViewWatch.KEY_RATE, "30")));
        assertEquals(33L, JointViewWatch.intervalMillis(Map.of(JointViewWatch.KEY_RATE, "500")), "capped at 30");
        assertEquals(200L, JointViewWatch.intervalMillis(Map.of(JointViewWatch.KEY_RATE, "1")), "at least 5");
        assertEquals(50L, JointViewWatch.intervalMillis(Map.of(JointViewWatch.KEY_RATE, "fast")));
    }

    @Test
    void definitionsGoNewFirstThenRepeatOldestFirst() {
        JointViewDefSchedule s = new JointViewDefSchedule();
        List<String> present = List.of("G", "D1", "D2", "D3");
        List<String> first = s.pick(present, 0L, 2, 2);
        assertEquals(List.of("G", "D1"), first, "never-sent ones, in the caller's order, capped");
        first.forEach(k -> s.sent(k, 0L));
        List<String> second = s.pick(present, 100L, 5, 5);
        assertEquals(List.of("D2", "D3"), second, "nothing is due again yet");
        second.forEach(k -> s.sent(k, 100L));
        assertTrue(s.pick(present, 2_000L, 5, 5).isEmpty());
        List<String> stale = s.pick(present, 3_050L, 5, 1);
        assertEquals(1, stale.size());
        assertTrue(stale.get(0).equals("G") || stale.get(0).equals("D1"), "the oldest repeats first");
        s.reset();
        assertEquals(4, s.pick(present, 3_100L, 9, 9).size(), "a reopened view needs everything again");
    }

    // ---- playback --------------------------------------------------------------------------------

    @Test
    void theClockPlaysBackALittleBehindTheNewestFrame() {
        JointViewClock c = new JointViewClock();
        assertEquals(Long.MIN_VALUE, c.showAt(0L));
        // The fighter's clock is 10 000 ms ahead of ours and frames take 20 to 40 ms to arrive.
        for (int i = 0; i < 20; i++) {
            long sent = 10_000L + i * 50L;
            c.onFrame(sent, sent - 10_000L + (i % 2 == 0 ? 20 : 40));
        }
        long now = 10_000L + 19 * 50L - 10_000L + 40;
        long show = c.showAt(now);
        assertTrue(c.delayMillis() >= JointViewClock.MIN_DELAY_MILLIS && c.delayMillis() <= 150L, "" + c.delayMillis());
        long newest = 10_000L + 19 * 50L;
        assertTrue(show < newest && show > newest - 200L, "shows " + (newest - show) + " ms behind the newest frame");
        long later = c.showAt(now + 16L);
        assertEquals(16L, later - show, 2L, "between frames the picture runs at real time");
    }

    @Test
    void aSteadyStreamPlaysBackAtRealTimeEveryDrawnFrame() {
        // Frames every 50 ms on the fighter's clock, 2 to 40 ms in flight, drawn at an uneven ~60 fps
        // with fractional times. The window maximum wanders as its best sample ages out; playback
        // must not follow that wander with a speed change, only ever drift at the 3% slew.
        JointViewClock c = new JointViewClock();
        java.util.Random random = new java.util.Random(11L);
        double now = 0.0;
        double nextSent = 5_000.0;
        double previousNow = Double.NaN;
        double previousShow = Double.NaN;
        int exact = 0;
        int drawn = 0;
        double slowest = Double.POSITIVE_INFINITY;
        double fastest = 0.0;
        java.util.PriorityQueue<long[]> inFlight = new java.util.PriorityQueue<>((x, y) -> Long.compare(x[0], y[0]));
        for (int i = 0; i < 60 * 30; i++) {
            now += 14.0 + random.nextDouble() * 5.0;
            while (nextSent - 5_000.0 <= now) {
                inFlight.add(new long[] {Math.round(nextSent - 5_000.0 + 2 + random.nextDouble() * 38), Math.round(nextSent)});
                nextSent += 50.0;
            }
            while (!inFlight.isEmpty() && inFlight.peek()[0] <= now) {
                c.onFrame(inFlight.poll()[1], (long) Math.floor(now));
            }
            double show = c.showAt(now);
            if (i > 120 && !Double.isNaN(previousShow)) {
                double speed = (show - previousShow) / (now - previousNow);
                slowest = Math.min(slowest, speed);
                fastest = Math.max(fastest, speed);
                drawn++;
                if (Math.abs(speed - 1.0) < 1e-9) {
                    exact++;
                }
            }
            previousNow = now;
            previousShow = show;
        }
        assertTrue(slowest >= 1.0 - JointViewClock.PLAY_SLEW - 1e-9 && fastest <= 1.0 + JointViewClock.PLAY_SLEW + 1e-9,
                "playback speed " + slowest + ".." + fastest);
        assertTrue(exact > drawn * 0.9, "real time on " + exact + " of " + drawn + " frames");
    }

    @Test
    void aJitteryLinkWidensTheDelayAndACleanOneDoesNot() {
        JointViewClock clean = new JointViewClock();
        JointViewClock jittery = new JointViewClock();
        java.util.Random random = new java.util.Random(5L);
        for (int i = 0; i < 400; i++) {
            long sent = 10_000L + i * 50L;
            clean.onFrame(sent, sent - 10_000L + 20 + random.nextInt(10));
            // Wi-Fi-like: most frames quick, a fifth of them 60 to 160 ms slower than the fastest.
            long late = random.nextInt(5) == 0 ? 60 + random.nextInt(100) : random.nextInt(15);
            jittery.onFrame(sent, sent - 10_000L + 20 + late);
        }
        long base = Math.round(clean.intervalMillis() * 2.2 + 15.0);
        assertEquals(base, clean.delayMillis(), "a clean link keeps the interval rule");
        assertTrue(jittery.jitterMillis() >= 60L, "the jitter seen: " + jittery.jitterMillis());
        assertTrue(jittery.delayMillis() > base + 25L, "a jittery link waits longer: " + jittery.delayMillis());
        assertTrue(jittery.delayMillis() <= JointViewClock.MAX_DELAY_MILLIS);
    }

    @Test
    void aRareTcpStallIsCoastedOverNotWaitedFor() {
        JointViewClock c = new JointViewClock();
        long hold = Long.MIN_VALUE;
        for (int i = 0; i < 200; i++) {
            long sent = 10_000L + i * 50L;
            long arrived = sent - 10_000L + 25;
            if (i == 120) {
                hold = arrived + 300; // a lost segment: this frame and those behind it wait for the retransmit
            }
            c.onFrame(sent, Math.max(arrived, hold));
        }
        assertEquals(Math.round(c.intervalMillis() * 2.2 + 15.0), c.delayMillis(),
                "one stall in ten seconds does not add lag for the rest of them");
    }

    @Test
    void aFractionalFrameTimeIsShownFractionally() {
        JointViewClock c = new JointViewClock();
        assertTrue(Double.isNaN(c.showAt(0.0)));
        c.onFrame(10_000L, 0L);
        c.onFrame(10_050L, 50L);
        double first = c.showAt(50.0);
        assertEquals(0.25, c.showAt(50.25) - first, 1e-9);
        assertEquals(10_000.0 - c.delayMillis(), c.offsetMillis() - c.delayMillis(), 1e-9);
        assertEquals(first - 50.0, c.playOffsetMillis(), 1e-9);
    }

    @Test
    void aNewRouteJumpsAndASmallWanderIsLeftAlone() {
        JointViewClock c = new JointViewClock();
        long sent = 10_000L;
        double now = 0.0;
        for (int i = 0; i < 20; i++, sent += 50L, now += 50.0) {
            c.onFrame(sent, (long) now);
        }
        double before = c.showAt(now);
        // The fastest trip gets 20 ms quicker: inside the dead zone, so nothing moves.
        c.onFrame(sent, (long) now - 20L);
        assertEquals(16.0, c.showAt(now + 16.0) - before, 1e-9);
        // The clocks disagree by 400 ms more after a re-route: past the snap, so one jump.
        for (int i = 0; i < 50; i++) {
            sent += 50L;
            now += 50.0;
            c.onFrame(sent + 400L, (long) now);
        }
        double after = c.showAt(now);
        c.showAt(now + 16.0);
        assertEquals(sent + 400.0 - c.delayMillis(), after, 30.0, "playback sits a delay behind the new newest frame");
    }

    @Test
    void theSessionReadsItsFrameTimeOnceBeforeDecoding() {
        long[] wall = {10_000L};
        double[] precise = {10_000.75};
        int[] reads = {0};
        List<String> inbox = new ArrayList<>();
        JointViewSession s = new JointViewSession(JointPilotKeys.defaults(), null, () -> wall[0], () -> {
            reads[0]++;
            return precise[0];
        }, () -> {
            assertEquals(1, reads[0], "the frame time is read before the inbox is decoded");
            List<String> out = new ArrayList<>(inbox);
            inbox.clear();
            return out;
        }, line -> { });
        assertTrue(Double.isNaN(s.frameMillis()));
        s.tick(null, false);
        assertEquals(10_000.75, s.frameMillis(), 0.0);
        assertEquals(1, reads[0]);
    }

    @Test
    void shipsMoveSmoothlyBetweenFramesAndTheShorterWayRound() {
        JointViewModel m = new JointViewModel();
        // Same clocks, frames arrive instantly: playback runs delayMillis behind.
        m.offer(frame(1L, 1_000L, 0L, false, List.of(ship(2, 0f, 0f, 350f, 100f, 0f, 350f)), List.of(), List.of()), 1_000L);
        m.offer(frame(2L, 1_050L, 50L, false, List.of(ship(2, 10f, 0f, 10f, 100f, 0f, 10f)), List.of(), List.of()), 1_050L);
        long delay = m.clock().delayMillis();
        JointViewModel.Scene s = m.scene(1_025L + delay);
        assertNotNull(s);
        JointViewModel.ShownShip p = s.pilotShip();
        assertNotNull(p, "ship 2 is the pilot's in the header");
        assertEquals(5f, p.state().x(), 0.6f);
        float facing = ((p.state().facing() % 360f) + 360f) % 360f;
        assertTrue(facing < 1f || facing > 359f, "350 to 10 goes through 0, not through 180: " + facing);
        assertEquals(facing, ((p.weaponAngle(0) % 360f) + 360f) % 360f, 0.6f);
        assertEquals(80, p.state().hull());
    }

    @Test
    void withNoNewerFrameShipsCoastBrieflyThenHoldAndPauseHoldsAtOnce() {
        JointViewModel m = new JointViewModel();
        m.offer(frame(1L, 1_000L, 0L, false, List.of(ship(2, 0f, 0f, 0f, 100f, 0f)), List.of(), List.of()), 1_000L);
        m.offer(frame(2L, 1_050L, 50L, false, List.of(ship(2, 5f, 0f, 0f, 100f, 0f)), List.of(), List.of()), 1_050L);
        long delay = m.clock().delayMillis();
        JointViewModel.Scene coast = m.scene(1_150L + delay);
        assertEquals(5f + 100f * 0.1f, coast.pilotShip().state().x(), 1f, "100 ms past the newest frame at 100 su/s");
        JointViewModel.Scene held = m.scene(5_000L + delay);
        assertEquals(5f + 100f * JointViewModel.MAX_COAST_MILLIS / 1000f, held.pilotShip().state().x(), 1f,
                "a stalled link stops the ship rather than flying it off");

        JointViewModel paused = new JointViewModel();
        paused.offer(frame(1L, 1_000L, 0L, true, List.of(ship(2, 0f, 0f, 0f, 100f, 0f)),
                List.of(new JointViewFrame.Shot(1, 0f, 0f, 500f, 0f, 0f, 100)), List.of()), 1_000L);
        JointViewModel.Scene still = paused.scene(1_200L + paused.clock().delayMillis());
        assertEquals(0f, still.pilotShip().state().x(), 0.001f, "a paused battle does not drift");
    }

    @Test
    void definitionsAreKeptForTheBattleAndReplacedWhole() {
        JointViewModel m = new JointViewModel();
        JointViewFrame f = full();
        assertTrue(m.offer(f, 1_000L));
        assertEquals(1, m.shipDefCount());
        JointViewModel.Scene s = m.scene(1_000L);
        JointViewModel.ShownShip p = s.pilotShip();
        assertNotNull(p.def(), "the definition sent once stays");
        assertEquals(1, p.weapons().size());
        assertEquals(1, p.engines().size());
        assertEquals(1, s.shots().size(), "a shot with a known kind is drawn");
        assertFalse(m.offer(f, 1_010L), "the same frame twice is skipped");
        JointViewFrame redefined = new JointViewFrame(header(10L, 5_050L, 61_284L, false), null, f.shipDefs(),
                List.of(), List.of(), List.of(), f.ships(), null, List.of(), List.of(), List.of(), List.of(), List.of());
        m.offer(redefined, 1_050L);
        assertTrue(m.scene(1_060L).pilotShip().weapons().isEmpty(), "a new definition replaces the old weapons");
        JointViewFrame other = new JointViewFrame(new JointViewFrame.Header("b2", 1L, 0L, 0L, false, 1f, 1f, -1, -1),
                null, List.of(), List.of(), List.of(), List.of(), List.of(), null, List.of(), List.of(), List.of(),
                List.of(), List.of());
        assertTrue(m.offer(other, 2_000L), "a new battle starts over even with a lower seq");
        assertEquals(0, m.shipDefCount());
    }

    @Test
    void explosionsShowOnceAndFade() {
        JointViewModel m = new JointViewModel();
        m.offer(frame(1L, 1_000L, 0L, false, List.of(), List.of(), List.of()), 1_000L);
        long delay = m.clock().delayMillis();
        assertTrue(m.scene(1_000L + delay).blasts().isEmpty());
        m.offer(frame(2L, 1_050L, 50L, false, List.of(),
                List.of(), List.of(new JointViewFrame.Blast(0f, 0f, 50f, 0xFFFFAA50))), 1_050L);
        assertEquals(1, m.scene(1_060L + delay).blasts().size());
        assertEquals(1, m.scene(1_100L + delay).blasts().size(), "still burning, not added twice");
        assertTrue(m.scene(1_060L + delay + JointViewModel.BLAST_MILLIS + 5L).blasts().isEmpty());
    }

    // ---- the partner's session -------------------------------------------------------------------

    @Test
    void theSessionOpensHeartbeatsFliesAndLetsGo() {
        long[] now = {10_000L};
        List<String> sent = new ArrayList<>();
        List<String> inbox = new ArrayList<>();
        Set<Integer> down = new HashSet<>();
        JointPilotCapture.Source source = new JointPilotCapture.Source() {
            @Override
            public boolean keyDown(int code) {
                return down.contains(code);
            }

            @Override
            public boolean mouseDown(int button) {
                return down.contains(-1 - button);
            }
        };
        JointViewSession s = new JointViewSession(JointPilotKeys.defaults(), source, () -> now[0], () -> {
            List<String> out = new ArrayList<>(inbox);
            inbox.clear();
            return out;
        }, sent::add);
        s.tick(null, true);
        assertTrue(sent.isEmpty(), "nothing goes out before the view opens");
        s.open();
        assertEquals("JW1|open", sent.get(0));
        inbox.add(full().encode(0));
        down.add(Keyboard.KEY_W);
        down.add(JointPilotKeys.MOUSE_LEFT);
        s.tick(new float[]{120f, -40f}, true);
        assertTrue(s.model().hasPicture());
        JointPilotInput line = JointPilotInput.decode(sent.get(sent.size() - 1));
        assertNotNull(line);
        assertEquals(Set.of("ACCELERATE", "FIRE"), line.actions());
        assertEquals(JointPilotInput.AIM_WORLD, line.aimKind());
        assertEquals(120f, line.aimX(), 0.001f);
        assertEquals(9L, line.ackSeq(), "the newest frame shown rides back as the ack");
        now[0] += JointViewWatch.HEARTBEAT_MILLIS;
        s.tick(new float[]{120f, -40f}, true);
        assertTrue(sent.contains("JW1|open") && sent.stream().filter("JW1|open"::equals).count() == 2,
                "the open view repeats itself");
        int before = sent.size();
        s.tick(null, false);
        JointPilotInput released = JointPilotInput.decode(sent.get(sent.size() - 1));
        assertTrue(sent.size() > before && released != null && released.actions().isEmpty(),
                "a window in the background lets go of everything");
        s.close();
        assertEquals("JW1|closed", sent.get(sent.size() - 1));
        int after = sent.size();
        s.close();
        assertEquals(after, sent.size(), "closing twice says nothing more");
    }

    @Test
    void hooksKeepOnlyTheLastFewFrames() {
        for (int i = 0; i < JointHooks.MAX_QUEUED_VIEWS + 5; i++) {
            JointHooks.offerView("H|f" + i);
        }
        JointHooks.offerView(null);
        List<String> got = JointHooks.drainViews();
        assertEquals(JointHooks.MAX_QUEUED_VIEWS, got.size());
        assertEquals("H|f" + (JointHooks.MAX_QUEUED_VIEWS + 4), got.get(got.size() - 1));
        assertTrue(JointHooks.drainViews().isEmpty());
    }

    // ---- small pure helpers ----------------------------------------------------------------------

    @Test
    void offsetsTurnIntoTheShipsOwnFrame() {
        float[] ahead = JointViewCapture.toLocal(0f, 10f, 90f);
        assertEquals(10f, ahead[0], 0.001f, "straight ahead of a ship facing up is +x");
        assertEquals(0f, ahead[1], 0.001f);
        float[] left = JointViewCapture.toLocal(-10f, 0f, 90f);
        assertEquals(10f, left[1], 0.001f, "to the left of a ship facing up is +y");
        assertEquals(0, JointViewCapture.pct(Float.NaN));
        assertEquals(100, JointViewCapture.pct(1.7f));
        float[] size = JointBattleViewWindow.viewSize(1920f, 1080f);
        assertEquals(1920f - 2 * JointBattleViewWindow.VIEW_MARGIN, size[0], 0.001f);
        float[] fallback = JointBattleViewWindow.viewSize(Float.NaN, -1f);
        assertTrue(fallback[0] >= 400f && fallback[1] >= 300f);
    }
}
