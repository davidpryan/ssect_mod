package data.scripts.coopcombat.util;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Player 2's keys on a Mac keyboard, which has no numpad and no Insert key (added with the
 * starsector-coop pairing, but it helps any Mac player).
 *
 * <p>Each player has a LunaLib choice {@code pN_KEY_LAYOUT}: {@link #AUTOMATIC} uses the Mac keys
 * when the game runs on a Mac, {@link #PC} always uses the keys as set, and {@link #MAC} uses the
 * Mac keys on any computer (for a partner typing on a Mac keyboard over Parsec into a PC). Only a key
 * still at its shipped PC default moves, so a key the player changed is used as set, and a Mac key
 * that a changed key already uses is left alone.
 */
public final class MacKeys {

    private MacKeys() {
    }

    public static final String AUTOMATIC = "Automatic";
    public static final String PC = "PC";
    public static final String MAC = "Mac";

    /** Player 2's shipped keys, exactly as in LunaSettings.csv (numpad, Insert, Enter, brackets). */
    public static final Map<String, Integer> P2_PC_DEFAULTS;

    /**
     * Player 2's keys on a Mac: I and K forward and back, J and L turn, H and ' strafe, M slow down,
     * ; fire, N pilot next ship, comma shield, period system, / vent, - hold fire, = autofire,
     * P fighters; Enter and the brackets as on a PC. Checked against RC9's default controls: none
     * moves player 1's ship (H is vanilla's raise-flux key only in dev mode), but N, I, M, H and L are
     * tactical-map shortcuts (cancel assignment, command menu entries), and Enter, on a PC too, is
     * player 1's retreat key when their flagship is in the retreat zone. While player 2 flies a ship
     * the combat plugin hides their keys from the game (KeyGuard), so vanilla does not act on them.
     */
    public static final Map<String, Integer> P2_MAC_KEYS;

    static {
        Map<String, Integer> pc = new HashMap<>();
        pc.put("SELECT_SHIP", 210);
        pc.put("TURN_LEFT", 75);
        pc.put("TURN_RIGHT", 77);
        pc.put("STRAFE_LEFT", 71);
        pc.put("STRAFE_RIGHT", 73);
        pc.put("ACCELERATE", 72);
        pc.put("ACCELERATE_BACKWARDS", 80);
        pc.put("DECELERATE", 76);
        pc.put("FIRE", 82);
        pc.put("SELECT_GROUP", 28);
        pc.put("TOGGLE_AUTOFIRE", 55);
        pc.put("VENT_FLUX", 181);
        pc.put("TOGGLE_SHIELD_OR_PHASE_CLOAK", 78);
        pc.put("HOLD_FIRE", 74);
        pc.put("USE_SYSTEM", 83);
        pc.put("NEXT_TARGET", 27);
        pc.put("PREV_TARGET", 26);
        pc.put("PULL_BACK_FIGHTERS", 81);
        P2_PC_DEFAULTS = Collections.unmodifiableMap(pc);

        Map<String, Integer> mac = new HashMap<>();
        mac.put("SELECT_SHIP", 49);                    // N
        mac.put("TURN_LEFT", 36);                      // J
        mac.put("TURN_RIGHT", 38);                     // L
        mac.put("STRAFE_LEFT", 35);                    // H
        mac.put("STRAFE_RIGHT", 40);                   // '
        mac.put("ACCELERATE", 23);                     // I
        mac.put("ACCELERATE_BACKWARDS", 37);           // K
        mac.put("DECELERATE", 50);                     // M
        mac.put("FIRE", 39);                           // ;
        mac.put("SELECT_GROUP", 28);                   // Enter (return), as on a PC
        mac.put("TOGGLE_AUTOFIRE", 13);                // =
        mac.put("VENT_FLUX", 53);                      // /
        mac.put("TOGGLE_SHIELD_OR_PHASE_CLOAK", 51);   // ,
        mac.put("HOLD_FIRE", 12);                      // -
        mac.put("USE_SYSTEM", 52);                     // .
        mac.put("NEXT_TARGET", 27);                    // ], as on a PC
        mac.put("PREV_TARGET", 26);                    // [, as on a PC
        mac.put("PULL_BACK_FIGHTERS", 25);             // P
        P2_MAC_KEYS = Collections.unmodifiableMap(mac);
    }

    /** Whether an {@code os.name} value is macOS. */
    public static boolean isMac(String osName) {
        if (osName == null) {
            return false;
        }
        String os = osName.toLowerCase(Locale.ROOT);
        return os.startsWith("mac") || os.contains("os x") || os.contains("darwin");
    }

    /** The computer this game runs on, as {@code os.name}; null if it cannot be read. */
    public static String osName() {
        try {
            return System.getProperty("os.name");
        } catch (Throwable t) {
            return null;
        }
    }

    /** Whether the Mac keys apply, for a {@code pN_KEY_LAYOUT} value (null or unknown is Automatic). */
    public static boolean useMacKeys(String layout, String osName) {
        String choice = layout == null ? AUTOMATIC : layout.trim();
        if (choice.equalsIgnoreCase(PC)) {
            return false;
        }
        if (choice.equalsIgnoreCase(MAC)) {
            return true;
        }
        return isMac(osName);
    }

    /** The shipped PC keys of a player; only player 2 ships with keys. */
    public static Map<String, Integer> pcDefaultsFor(int playerId) {
        return playerId == 2 ? P2_PC_DEFAULTS : Collections.<String, Integer>emptyMap();
    }

    /** The Mac keys of a player; only player 2 has them. */
    public static Map<String, Integer> macKeysFor(int playerId) {
        return playerId == 2 ? P2_MAC_KEYS : Collections.<String, Integer>emptyMap();
    }

    /**
     * The keys with every one still at its PC default moved to its Mac key, unless a key the player
     * changed already uses that Mac key.
     */
    public static Map<String, Integer> apply(Map<String, Integer> keys, Map<String, Integer> pcDefaults,
                                             Map<String, Integer> macKeys) {
        Map<String, Integer> out = new HashMap<>();
        if (keys == null) {
            return out;
        }
        out.putAll(keys);
        Set<String> moving = new HashSet<>();
        Set<Integer> staying = new HashSet<>();
        for (Map.Entry<String, Integer> e : keys.entrySet()) {
            Integer pc = pcDefaults == null ? null : pcDefaults.get(e.getKey());
            Integer mac = macKeys == null ? null : macKeys.get(e.getKey());
            if (e.getValue() != null && pc != null && mac != null && e.getValue().intValue() == pc.intValue()) {
                moving.add(e.getKey());
            } else if (e.getValue() != null) {
                staying.add(e.getValue());
            }
        }
        for (String action : moving) {
            Integer mac = macKeys.get(action);
            if (!staying.contains(mac)) {
                out.put(action, mac);
            }
        }
        return out;
    }
}
