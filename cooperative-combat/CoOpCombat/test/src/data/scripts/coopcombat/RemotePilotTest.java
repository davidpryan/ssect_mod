package data.scripts.coopcombat;

import data.scripts.coopcombat.util.RemotePilot;
import org.junit.Test;
import org.lwjgl.util.vector.Vector2f;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** starsector-coop pairing: a player flying from another computer (contract and aiming math). */
public class RemotePilotTest {

    private static Map<String, Object> data(long at, float[] aim, String... actions) {
        Map<String, Object> entry = new HashMap<>();
        entry.put("actions", new HashSet<>(Arrays.asList(actions)));
        entry.put("atMillis", at);
        if (aim != null) {
            entry.put("aim", aim);
        }
        Map<String, Object> custom = new HashMap<>();
        custom.put(RemotePilot.KEY_PREFIX + 2, entry);
        return custom;
    }

    @Test
    public void heldActionsAndAimAreReadForTheRightSeatOnly() {
        Map<String, Object> custom = data(1000L, new float[]{50f, -20f}, "FIRE", "ACCELERATE");
        assertTrue(RemotePilot.held(custom, 2, "FIRE", 1100L));
        assertFalse(RemotePilot.held(custom, 2, "VENT_FLUX", 1100L));
        assertFalse("player 3 is not player 2", RemotePilot.held(custom, 3, "FIRE", 1100L));
        Vector2f aim = RemotePilot.aim(custom, 2, 1100L);
        assertNotNull(aim);
        assertEquals(50f, aim.x, 0.001f);
        assertEquals(-20f, aim.y, 0.001f);
        assertTrue(RemotePilot.active(custom, 2, 1100L));
    }

    @Test
    public void staleOrMalformedEntriesHoldNothing() {
        Map<String, Object> custom = data(1000L, new float[]{1f, 1f}, "FIRE");
        assertFalse("a dropped link lets go", RemotePilot.held(custom, 2, "FIRE", 1000L + RemotePilot.STALE_MILLIS + 1));
        assertNull(RemotePilot.aim(custom, 2, 1000L + RemotePilot.STALE_MILLIS + 1));
        custom.put(RemotePilot.KEY_PREFIX + 2, "not a map");
        assertFalse(RemotePilot.held(custom, 2, "FIRE", 1000L));
        assertFalse(RemotePilot.held(null, 2, "FIRE", 1000L));
        Map<String, Object> noAim = data(1000L, null, "FIRE");
        assertNull(RemotePilot.aim(noAim, 2, 1000L));
        Map<String, Object> badAim = data(1000L, new float[]{Float.NaN, 0f});
        assertNull(RemotePilot.aim(badAim, 2, 1000L));
        assertFalse("no action name, nothing to hold", RemotePilot.held(custom, 2, null, 1000L));
    }

    private static Map<String, Object> testRun(Map<String, Object> custom) {
        custom.put(RemotePilot.KEY_TEST_AI_WHEN_AWAY, Boolean.TRUE);
        return custom;
    }

    @Test
    public void theTestRunKeyMatchesStarsectorCoop() {
        assertEquals("coop.remotePilot.testAiWhenAway", RemotePilot.KEY_TEST_AI_WHEN_AWAY);
    }

    @Test
    public void inANormalGameAQuietRemotePlayerIsNeverAway() {
        Map<String, Object> custom = data(1000L, null, "FIRE");
        assertFalse(RemotePilot.away(custom, 2, 1000L));
        custom.remove(RemotePilot.KEY_PREFIX + 2);
        assertFalse("no test bridge: the ship waits for its player",
                RemotePilot.away(custom, 2, 1000L + 10 * RemotePilot.AWAY_AFTER_MILLIS));
        custom.put(RemotePilot.KEY_TEST_AI_WHEN_AWAY, "true");
        assertFalse("only Boolean.TRUE counts", RemotePilot.away(custom, 2, 1000L + 10 * RemotePilot.AWAY_AFTER_MILLIS));
    }

    @Test
    public void aSeatNobodyFlewFromAnotherComputerIsNeverAway() {
        Map<String, Object> custom = testRun(new HashMap<>());
        assertFalse(RemotePilot.away(custom, 2, 0L));
        assertFalse(RemotePilot.away(custom, 2, 60_000L));
        assertFalse("no engine data", RemotePilot.away(null, 2, 60_000L));
        assertFalse("player 1 is this keyboard", RemotePilot.away(testRun(data(1000L, null, "FIRE")), 1, 1000L));
    }

    @Test
    public void inATestRunARemotePlayerWhoStopsSendingIsAwayAfterTheLimitAndBackOnTheirNextInput() {
        Map<String, Object> custom = testRun(data(1000L, null));
        assertFalse("live input, even with nothing held", RemotePilot.away(custom, 2, 1100L));
        // Their window went to the background: starsector-coop stops publishing the entry.
        custom.remove(RemotePilot.KEY_PREFIX + 2);
        assertFalse("a moment's silence keeps the ship theirs",
                RemotePilot.away(custom, 2, 1100L + RemotePilot.AWAY_AFTER_MILLIS - 1));
        assertTrue(RemotePilot.away(custom, 2, 1100L + RemotePilot.AWAY_AFTER_MILLIS));
        assertFalse("another seat is not away", RemotePilot.away(custom, 3, 1100L + RemotePilot.AWAY_AFTER_MILLIS));
        // They are back.
        long back = 20_000L;
        custom.putAll(data(back, null, "ACCELERATE"));
        assertFalse(RemotePilot.away(custom, 2, back + 10L));
        custom.remove(RemotePilot.KEY_PREFIX + 2);
        assertFalse("the clock restarts from their latest input",
                RemotePilot.away(custom, 2, back + 10L + RemotePilot.AWAY_AFTER_MILLIS - 1));
    }

    @Test
    public void inATestRunAStaleEntryCountsAsSilence() {
        Map<String, Object> custom = testRun(data(1000L, null, "FIRE"));
        assertFalse(RemotePilot.away(custom, 2, 1000L));
        long later = 1000L + RemotePilot.AWAY_AFTER_MILLIS;
        assertTrue("an entry left behind past its stale limit is no input", RemotePilot.away(custom, 2, later));
    }
}
