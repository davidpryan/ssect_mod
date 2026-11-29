package coop.joint;

import org.junit.jupiter.api.Test;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The partner flying a ship from their own machine: line codec, keys, send rate, fighter side. */
class JointRemotePilotTest {

    // ---- the line --------------------------------------------------------------------------------

    @Test
    void aLineRoundTripsAndDropsUnknownActions() {
        JointPilotInput in = new JointPilotInput(7L, 1234L, new LinkedHashSet<>(List.of("FIRE", "ACCELERATE", "WARP")),
                JointPilotInput.AIM_WORLD, 120.4f, -88.6f, 42L);
        assertEquals(Set.of("FIRE", "ACCELERATE"), in.actions(), "an unknown action never reaches the fork");
        JointPilotInput back = JointPilotInput.decode(in.encode());
        assertNotNull(back);
        assertEquals(7L, back.seq());
        assertEquals(1234L, back.sentMillis());
        assertEquals(in.actions(), back.actions());
        assertEquals(JointPilotInput.AIM_WORLD, back.aimKind());
        assertEquals(120f, back.aimX(), 0.001f, "world aim travels as whole units");
        assertEquals(-89f, back.aimY(), 0.001f);
        assertEquals(42L, back.ackSeq());
    }

    @Test
    void screenAimIsClampedAndKeepsItsFraction() {
        JointPilotInput in = new JointPilotInput(1L, 0L, Set.of(), JointPilotInput.AIM_SCREEN, 0.25137f, 1.4f, 0L);
        assertEquals(1f, in.aimY(), "a point off the video is clamped onto it");
        JointPilotInput back = JointPilotInput.decode(in.encode());
        assertNotNull(back);
        assertEquals(0.2514f, back.aimX(), 0.0001f);
        assertEquals(1f, back.aimY(), 0.0001f);
    }

    @Test
    void noAimAndEmptyActionsRoundTrip() {
        JointPilotInput in = new JointPilotInput(3L, 9L, Set.of(), JointPilotInput.AIM_NONE, 5f, 5f, 0L);
        JointPilotInput back = JointPilotInput.decode(in.encode());
        assertNotNull(back);
        assertTrue(back.actions().isEmpty());
        assertFalse(back.hasAim());
    }

    @Test
    void aPilotLineIsNeverAnOrderAndAnOrderIsNeverAPilotLine() {
        String line = new JointPilotInput(1L, 0L, Set.of("FIRE"), JointPilotInput.AIM_NONE, 0f, 0f, 0L).encode();
        assertNull(JointOrderCodec.decode(line), "an older fighter skips it as an unreadable order");
        assertNull(JointMapWatch.decode(line));
        String order = JointOrderCodec.encode(JointOrder.untargeted(3L, JointSeat.PARTNER, JointOrderType.CANCEL,
                List.of("p:a"), ""));
        assertFalse(JointPilotInput.isPilotLine(order));
        assertFalse(JointPilotInput.isPilotLine(JointMapWatch.encode(true)));
        assertTrue(JointPilotInput.isPilotLine("JK1|garbage"), "an unreadable pilot line is still consumed");
        assertNull(JointPilotInput.decode("JK1|garbage"));
        assertNull(JointPilotInput.decode("JK1|x|1|FIRE|-|||0"));
        // join any battle's requests ride the same JOINT_ORDER queue: neither may read as the other
        assertFalse(JoinBattleWire.isRequest(line), "a pilot line is never a join request");
        String join = JoinBattleWire.encodeRequest(new JoinBattleWire.Request("b1", 7, JoinBattleWire.Kind.SHIP, "s1"));
        assertFalse(JointPilotInput.isPilotLine(join), "a join request is never a pilot line");
    }

    @Test
    void nonFiniteAimMeansNoAim() {
        JointPilotInput in = new JointPilotInput(1L, 0L, Set.of(), JointPilotInput.AIM_WORLD, Float.NaN, 1f, 0L);
        assertFalse(in.hasAim());
    }

    // ---- the partner's keys ----------------------------------------------------------------------

    @Test
    void defaultsAreASinglePlayerLayout() {
        JointPilotKeys keys = JointPilotKeys.defaults();
        assertEquals(List.of(Keyboard.KEY_W), keys.keysFor("ACCELERATE"));
        assertEquals(List.of(JointPilotKeys.MOUSE_LEFT), keys.keysFor("FIRE"));
        assertEquals(List.of(JointPilotKeys.MOUSE_RIGHT), keys.keysFor("TOGGLE_SHIELD_OR_PHASE_CLOAK"));
        assertEquals(JointPilotInput.ACTIONS.size(), keys.asMap().size(), "every Cooperative Combat action has a key");
        assertTrue(keys.uses(Keyboard.KEY_F));
        assertFalse(keys.uses(Keyboard.KEY_ESCAPE), "Esc stays free to close the view");
        assertFalse(keys.uses(Keyboard.KEY_TAB), "Tab stays free for the view's own toggle");
    }

    @Test
    void overridesReplaceAnActionsKeysAndSkipNonsense() {
        JointPilotKeys keys = JointPilotKeys.parse("fire=SPACE, FIRE=MOUSE1, DECELERATE=LSHIFT, BOGUS=K, VENT_FLUX=???, USE_SYSTEM=33");
        assertEquals(List.of(Keyboard.KEY_SPACE, JointPilotKeys.MOUSE_LEFT), keys.keysFor("FIRE"));
        assertEquals(List.of(Keyboard.KEY_LSHIFT), keys.keysFor("DECELERATE"));
        assertEquals(List.of(Keyboard.KEY_V), keys.keysFor("VENT_FLUX"), "an unreadable key keeps the default");
        assertEquals(List.of(33), keys.keysFor("USE_SYSTEM"));
        assertEquals(JointPilotKeys.defaults().keysFor("ACCELERATE"), keys.keysFor("ACCELERATE"));
        assertEquals(JointPilotKeys.defaults().asMap(), JointPilotKeys.parse("").asMap());
    }

    @Test
    void captureReadsHeldKeysAndButtonsAndHonoursSuppression() {
        Set<Integer> down = new HashSet<>(List.of(Keyboard.KEY_W, Keyboard.KEY_D));
        Set<Integer> buttons = new HashSet<>(List.of(0));
        JointPilotCapture capture = new JointPilotCapture(JointPilotKeys.defaults(), new JointPilotCapture.Source() {
            @Override
            public boolean keyDown(int code) {
                return down.contains(code);
            }

            @Override
            public boolean mouseDown(int button) {
                return buttons.contains(button);
            }
        });
        assertEquals(Set.of("ACCELERATE", "TURN_RIGHT", "FIRE"), capture.held(null));
        assertEquals(Set.of("ACCELERATE", "FIRE"), capture.held(Set.of(Keyboard.KEY_D)));
        down.clear();
        buttons.clear();
        assertTrue(capture.held(null).isEmpty());
    }

    // ---- the sender ------------------------------------------------------------------------------

    @Test
    void changesGoAtOnceAimIsRateLimitedAndHeartbeatsKeepTheShipFlying() {
        long[] now = {10_000L};
        List<String> sent = new ArrayList<>();
        JointPilotSender sender = new JointPilotSender(() -> now[0], sent::add);
        assertTrue(sender.tick(Set.of("ACCELERATE"), JointPilotInput.AIM_WORLD, 0f, 0f, 0L), "first frame goes");
        now[0] += 5;
        assertFalse(sender.tick(Set.of("ACCELERATE"), JointPilotInput.AIM_WORLD, 0f, 0f, 0L), "nothing new");
        assertTrue(sender.tick(Set.of("ACCELERATE", "FIRE"), JointPilotInput.AIM_WORLD, 0f, 0f, 0L),
                "a new action goes at once");
        now[0] += 5;
        assertFalse(sender.tick(Set.of("ACCELERATE", "FIRE"), JointPilotInput.AIM_WORLD, 300f, 0f, 0L),
                "aim moves wait for the aim interval");
        now[0] += JointPilotSender.AIM_INTERVAL_MILLIS;
        assertTrue(sender.tick(Set.of("ACCELERATE", "FIRE"), JointPilotInput.AIM_WORLD, 300f, 0f, 0L));
        now[0] += JointPilotSender.HELD_HEARTBEAT_MILLIS - 1;
        assertFalse(sender.tick(Set.of("ACCELERATE", "FIRE"), JointPilotInput.AIM_WORLD, 300f, 0f, 0L));
        now[0] += 1;
        assertTrue(sender.tick(Set.of("ACCELERATE", "FIRE"), JointPilotInput.AIM_WORLD, 300f, 0f, 0L),
                "a heartbeat while held");
        assertTrue(JointPilotSender.HELD_HEARTBEAT_MILLIS < JointRemotePilot.STALE_MILLIS / 2,
                "two lost heartbeats in a row must not let go of the ship");
        long lastSeq = JointPilotInput.decode(sent.get(sent.size() - 1)).seq();
        assertEquals(sent.size(), lastSeq, "sequence numbers count every line");
        sender.release();
        JointPilotInput released = JointPilotInput.decode(sent.get(sent.size() - 1));
        assertTrue(released.actions().isEmpty());
        assertFalse(released.hasAim());
    }

    @Test
    void idleSendsSlowly() {
        long[] now = {0L};
        List<String> sent = new ArrayList<>();
        JointPilotSender sender = new JointPilotSender(() -> now[0], sent::add);
        sender.tick(Set.of(), JointPilotInput.AIM_NONE, 0f, 0f, 0L);
        now[0] += JointPilotSender.HELD_HEARTBEAT_MILLIS;
        assertFalse(sender.tick(Set.of(), JointPilotInput.AIM_NONE, 0f, 0f, 0L));
        now[0] = JointPilotSender.IDLE_HEARTBEAT_MILLIS;
        assertTrue(sender.tick(Set.of(), JointPilotInput.AIM_NONE, 0f, 0f, 0L));
    }

    // ---- the fighter's side ----------------------------------------------------------------------

    @Test
    void theFighterPublishesTheLatestLineAndLetsGoWhenItGoesStale() {
        JointRemotePilot pilot = new JointRemotePilot();
        long t = 50_000L;
        assertFalse(pilot.offer("not a pilot line", t));
        assertTrue(pilot.offer(line(2, Set.of("FIRE"), JointPilotInput.AIM_WORLD, 100f, 200f), t));
        assertTrue(pilot.offer(line(1, Set.of("ACCELERATE"), JointPilotInput.AIM_NONE, 0f, 0f), t + 10),
                "an older line is consumed but not used");
        Map<String, Object> value = pilot.publishable(t + 20, null);
        assertNotNull(value);
        assertEquals(Set.of("FIRE"), value.get("actions"));
        assertArrayEquals(new float[]{100f, 200f}, (float[]) value.get("aim"));
        assertEquals(t, value.get("atMillis"));
        assertEquals(2L, value.get("seq"));
        assertNull(pilot.publishable(t + JointRemotePilot.STALE_MILLIS + 1, null), "no line for a while: let go");
        assertFalse(pilot.active(t + JointRemotePilot.STALE_MILLIS + 1));
    }

    @Test
    void aRestartedPartnerIsAcceptedAfterSilence() {
        JointRemotePilot pilot = new JointRemotePilot();
        pilot.offer(line(500, Set.of(), JointPilotInput.AIM_NONE, 0f, 0f), 0L);
        pilot.offer(line(1, Set.of("FIRE"), JointPilotInput.AIM_NONE, 0f, 0f), 100L);
        assertEquals(500L, pilot.latest().seq());
        pilot.offer(line(1, Set.of("FIRE"), JointPilotInput.AIM_NONE, 0f, 0f), 100L + JointRemotePilot.RESTART_SILENCE_MILLIS);
        assertEquals(1L, pilot.latest().seq(), "after a second of silence a lower sequence is a new partner session");
    }

    @Test
    void aScreenAimIsPlacedWithTheFightersView() {
        JointRemotePilot pilot = new JointRemotePilot();
        pilot.offer(line(1, Set.of(), JointPilotInput.AIM_SCREEN, 0.5f, 0.25f), 0L);
        Map<String, Object> value = pilot.publishable(1L,
                (fx, fy) -> JointRemotePilot.screenFractionToWorld(fx, fy, -1000f, -500f, 2000f, 1000f));
        assertArrayEquals(new float[]{0f, -250f}, (float[]) value.get("aim"));
        assertNull(pilot.publishable(1L, null).get("aim"), "without a view a screen aim is dropped, not guessed");
    }

    @Test
    void playerSettingAcceptsOnlyCooperativeCombatSeats() {
        assertEquals(2, JointRemotePilot.player(Map.of()));
        assertEquals(3, JointRemotePilot.player(Map.of(JointRemotePilot.KEY_PLAYER, "3")));
        assertEquals(2, JointRemotePilot.player(Map.of(JointRemotePilot.KEY_PLAYER, "1")));
        assertEquals(2, JointRemotePilot.player(Map.of(JointRemotePilot.KEY_PLAYER, "two")));
        assertEquals("coop.remotePilot.p2", JointRemotePilot.key(2));
    }

    @Test
    void theAiMayFlyAQuietPartnersShipOnlyInATestRun() {
        assertEquals("coop.remotePilot.testAiWhenAway", JointRemotePilot.KEY_TEST_AI_WHEN_AWAY,
                "the key Cooperative Combat's RemotePilot.KEY_TEST_AI_WHEN_AWAY reads");
        assertEquals(Boolean.TRUE, JointRemotePilot.testAiWhenAway(true, true));
        assertNull(JointRemotePilot.testAiWhenAway(false, true), "a normal game never lets the AI take the ship");
        assertNull(JointRemotePilot.testAiWhenAway(false, false));
        assertNull(JointRemotePilot.testAiWhenAway(true, false),
                "a bridge flag left on for a real partner on another computer never lets the AI take their ship");
    }

    private static String line(long seq, Set<String> actions, char kind, float x, float y) {
        return new JointPilotInput(seq, 0L, actions, kind, x, y, 0L).encode();
    }
}
