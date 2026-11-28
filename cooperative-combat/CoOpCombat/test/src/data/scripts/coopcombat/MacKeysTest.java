package data.scripts.coopcombat;

import data.scripts.coopcombat.util.MacKeys;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Player 2's Mac keys, without the game. */
public class MacKeysTest {

    /** Keys a MacBook keyboard lacks: numpad, Insert, Home, End, Page Up and Down, forward Delete, Right Ctrl. */
    private static final Set<Integer> NOT_ON_A_MACBOOK = new HashSet<>(Arrays.asList(71, 72, 73, 74, 75, 76, 77,
            78, 79, 80, 81, 82, 83, 55, 181, 156, 210, 199, 201, 207, 209, 211, 157));

    /** Vanilla combat keys (W S A D Q E C R V Z F T G X U O Tab Space Esc ` 1 to 7) and Shift, Ctrl, Alt, Cmd. */
    private static final Set<Integer> VANILLA = new HashSet<>(Arrays.asList(17, 31, 30, 32, 16, 18, 46, 19, 47,
            44, 33, 20, 34, 45, 22, 24, 15, 57, 1, 41, 2, 3, 4, 5, 6, 7, 8, 42, 54, 29, 157, 56, 184, 219, 220));

    @Test
    public void automaticMeansMacKeysOnlyOnAMac() {
        assertTrue(MacKeys.useMacKeys("Automatic", "Mac OS X"));
        assertFalse(MacKeys.useMacKeys("Automatic", "Windows 11"));
        assertTrue("an unreadable choice is Automatic", MacKeys.useMacKeys(null, "Mac OS X"));
        assertFalse(MacKeys.useMacKeys(null, null));
        assertFalse("a PC keyboard plugged into a Mac", MacKeys.useMacKeys("PC", "Mac OS X"));
        assertTrue("a partner typing on a Mac over Parsec", MacKeys.useMacKeys("Mac", "Windows 11"));
        assertTrue(MacKeys.useMacKeys(" mac ", "Linux"));
    }

    @Test
    public void theMacKeysAreAllOnAMacBookAndNoneIsAVanillaKey() {
        assertEquals(MacKeys.P2_PC_DEFAULTS.keySet(), MacKeys.P2_MAC_KEYS.keySet());
        assertEquals(18, new HashSet<>(MacKeys.P2_MAC_KEYS.values()).size());
        for (Map.Entry<String, Integer> e : MacKeys.P2_MAC_KEYS.entrySet()) {
            assertFalse(e.getKey() + " is not on a MacBook", NOT_ON_A_MACBOOK.contains(e.getValue()));
            assertFalse(e.getKey() + " is a vanilla key", VANILLA.contains(e.getValue()));
        }
    }

    @Test
    public void onlyKeysAtTheirPcDefaultMove() {
        Map<String, Integer> keys = new HashMap<>(MacKeys.P2_PC_DEFAULTS);
        keys.put("FIRE", 57); // the player chose Space for fire
        Map<String, Integer> out = MacKeys.apply(keys, MacKeys.P2_PC_DEFAULTS, MacKeys.P2_MAC_KEYS);
        assertEquals(Integer.valueOf(57), out.get("FIRE"));
        assertEquals(Integer.valueOf(23), out.get("ACCELERATE"));
        assertEquals(Integer.valueOf(49), out.get("SELECT_SHIP"));
        assertEquals(Integer.valueOf(28), out.get("SELECT_GROUP"));
    }

    @Test
    public void aChangedKeyKeepsItsMacKeyFromMoving() {
        Map<String, Integer> keys = new HashMap<>(MacKeys.P2_PC_DEFAULTS);
        keys.put("FIRE", 23); // the player put fire on I, the Mac accelerate key
        Map<String, Integer> out = MacKeys.apply(keys, MacKeys.P2_PC_DEFAULTS, MacKeys.P2_MAC_KEYS);
        assertEquals(Integer.valueOf(23), out.get("FIRE"));
        assertEquals("accelerate stays on Numpad 8 rather than share I", Integer.valueOf(72), out.get("ACCELERATE"));
    }

    @Test
    public void onlyPlayerTwoHasMacKeys() {
        assertTrue(MacKeys.macKeysFor(3).isEmpty());
        assertTrue(MacKeys.pcDefaultsFor(3).isEmpty());
        assertEquals(MacKeys.P2_MAC_KEYS, MacKeys.macKeysFor(2));
    }

    @Test
    public void pcDefaultsMatchLunaSettingsAndBothPlayersHaveTheChoice() throws Exception {
        File csv = new File("data/config/LunaSettings.csv");
        assertTrue("run from CoOpCombat/: " + csv.getAbsolutePath(), csv.isFile());
        Map<String, Integer> p2 = new HashMap<>();
        Set<String> layouts = new HashSet<>();
        try (BufferedReader in = new BufferedReader(new FileReader(csv))) {
            String line;
            while ((line = in.readLine()) != null) {
                List<String> cells = Arrays.asList(line.split(",", -1));
                if (cells.size() < 4) {
                    continue;
                }
                if (cells.get(0).endsWith("_KEY_LAYOUT")) {
                    assertEquals("Radio", cells.get(2));
                    assertEquals(MacKeys.AUTOMATIC, cells.get(3));
                    assertTrue(line.contains("\"Automatic, PC, Mac\""));
                    layouts.add(cells.get(0));
                } else if (cells.get(0).startsWith("p2_") && cells.get(2).equals("Keycode")) {
                    p2.put(cells.get(0).substring(3), Integer.parseInt(cells.get(3)));
                }
            }
        }
        assertEquals(MacKeys.P2_PC_DEFAULTS, p2);
        assertEquals(new HashSet<>(Arrays.asList("p2_KEY_LAYOUT", "p3_KEY_LAYOUT")), layouts);
    }
}
