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
}
