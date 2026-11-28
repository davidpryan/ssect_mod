package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JoinBattleKeysTest {

    @Test
    void thePcDefaults() {
        Map<String, Integer> pc = new HashMap<>();
        pc.put("ACCELERATE", 72);
        pc.put("ACCELERATE_BACKWARDS", 80);
        pc.put("TURN_LEFT", 75);
        pc.put("TURN_RIGHT", 77);
        pc.put("FIRE", 82);
        pc.put("SELECT_SHIP", 210);
        assertEquals("Fly with Numpad 8, Numpad 2, Numpad 4 and Numpad 6, fire with Numpad 0, next ship with Insert",
                JoinBattleKeys.describe(pc));
    }

    @Test
    void theMacKeys() {
        Map<String, Integer> mac = new HashMap<>(JointKeyBindings.COOP_COMBAT_P2_MAC_KEYS);
        assertEquals("Fly with I, K, J and L, fire with ;, next ship with N", JoinBattleKeys.describe(mac));
    }

    @Test
    void unknownOrMissing() {
        assertEquals("", JoinBattleKeys.describe(null));
        assertEquals("", JoinBattleKeys.describe(Map.of()));
        assertEquals("Fire with key 250", JoinBattleKeys.describe(Map.of("FIRE", 250)));
        assertEquals("Next ship with N", JoinBattleKeys.describe(Map.of("SELECT_SHIP", 49, "FIRE", 0)));
    }
}
