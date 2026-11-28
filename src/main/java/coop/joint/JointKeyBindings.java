package coop.joint;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;

/**
 * Key codes (LWJGL {@code Keyboard.KEY_*}) for the wingman hotkeys. Over Parsec or Steam Remote
 * Play the partner's keys arrive on the fighting machine as local keys, so these work with no
 * network code at all.
 *
 * <p>Design J4: the partner's orders are <b>the modifier plus their Cooperative Combat keys</b>, read
 * from what the Cooperative Combat fork publishes for player 2 ({@code coop.ccKeys.p2}), so they
 * follow whatever the player set there (on a Mac the fork's own Mac layout); with nothing published,
 * Cooperative Combat's shipped defaults. While a modifier is held the fork ignores those keys for the
 * ship ({@code coop.orderModifierKeys}), so a press never also turns, fires or vents.
 *
 * <p>The modifier is <b>Right Ctrl or Right Option</b> (Right Alt on a PC), either one, on every
 * computer: a Mac keyboard has no Right Ctrl, and a partner on a Mac typing over Parsec into a PC
 * arrives as Right Alt. The computer the game runs on ({@link JointPlatform}) only picks which one
 * the messages name, and which one an older fork that knows a single key is told about.
 *
 * <p>Design J2: the fighting player's fallback is the modifier plus the navigation block (Home, End,
 * Page Up, Page Down, Delete, arrows), ordering the partner's ships. A Mac keyboard has the arrows
 * but reaches the rest only with fn, so on a Mac 8, 9, 0, backslash and delete work too. The
 * fighter's keys share none with the partner's, so the plugin knows who pressed.
 *
 * <p>Overrides: client options {@code coop.joint.partnerKeys} / {@code coop.joint.fighterKeys}, text
 * such as {@code "ESCORT_ME=199,CANCEL_ALL=209,MODIFIER=157"}. An action given a key loses its other
 * keys; the first {@code MODIFIER} replaces the default pair and any further one adds a key;
 * {@code MODIFIER=0} needs no modifier.
 */
public final class JointKeyBindings {

    public static final String KEY_PARTNER = "coop.joint.partnerKeys";
    public static final String KEY_FIGHTER = "coop.joint.fighterKeys";

    /** LWJGL {@code KEY_RCONTROL}. */
    public static final int RIGHT_CTRL = 157;
    /** LWJGL {@code KEY_RMENU}: Right Option on a Mac keyboard, Right Alt on a PC keyboard. */
    public static final int RIGHT_OPTION = 184;

    /** Cooperative Combat 3.10's default player 2 keys (LunaSettings.csv), by action name. */
    public static final Map<String, Integer> COOP_COMBAT_P2_DEFAULT_KEYS = Map.ofEntries(
            Map.entry("SELECT_SHIP", 210), Map.entry("TURN_LEFT", 75), Map.entry("TURN_RIGHT", 77),
            Map.entry("STRAFE_LEFT", 71), Map.entry("STRAFE_RIGHT", 73), Map.entry("ACCELERATE", 72),
            Map.entry("ACCELERATE_BACKWARDS", 80), Map.entry("DECELERATE", 76), Map.entry("FIRE", 82),
            Map.entry("SELECT_GROUP", 28), Map.entry("TOGGLE_AUTOFIRE", 55), Map.entry("VENT_FLUX", 181),
            Map.entry("TOGGLE_SHIELD_OR_PHASE_CLOAK", 78), Map.entry("HOLD_FIRE", 74),
            Map.entry("USE_SYSTEM", 83), Map.entry("NEXT_TARGET", 27), Map.entry("PREV_TARGET", 26),
            Map.entry("PULL_BACK_FIGHTERS", 81));

    /** The same codes as a set, for collision checks. */
    public static final Set<Integer> COOP_COMBAT_P2_DEFAULTS = Set.copyOf(COOP_COMBAT_P2_DEFAULT_KEYS.values());

    /**
     * The Cooperative Combat fork's player 2 keys on a Mac keyboard, which has no numpad or Insert
     * (the fork's {@code MacKeys}; it publishes them as {@code coop.ccKeys.p2}, so this copy is only
     * for collision checks): I and K forward and back, J and L turn, H and ' strafe, M slow down,
     * ; fire, N pilot next ship, comma shield, period system, / vent, - hold fire, = autofire,
     * P fighters; Enter and the brackets as on a PC.
     */
    public static final Map<String, Integer> COOP_COMBAT_P2_MAC_KEYS = Map.ofEntries(
            Map.entry("SELECT_SHIP", 49), Map.entry("TURN_LEFT", 36), Map.entry("TURN_RIGHT", 38),
            Map.entry("STRAFE_LEFT", 35), Map.entry("STRAFE_RIGHT", 40), Map.entry("ACCELERATE", 23),
            Map.entry("ACCELERATE_BACKWARDS", 37), Map.entry("DECELERATE", 50), Map.entry("FIRE", 39),
            Map.entry("SELECT_GROUP", 28), Map.entry("TOGGLE_AUTOFIRE", 13), Map.entry("VENT_FLUX", 53),
            Map.entry("TOGGLE_SHIELD_OR_PHASE_CLOAK", 51), Map.entry("HOLD_FIRE", 12),
            Map.entry("USE_SYSTEM", 52), Map.entry("NEXT_TARGET", 27), Map.entry("PREV_TARGET", 26),
            Map.entry("PULL_BACK_FIGHTERS", 25));

    /**
     * Which Cooperative Combat key, held with the modifier, gives which order. Chosen to echo what
     * the key does for the ship: fire = engage my target, decelerate = form on me, back = rally on
     * me, hold fire = cancel, vent = retreat the damaged, forward = all-out attack, shield = defend
     * the nearest objective, weapon group = cycle stance, pilot next ship = deploy the next ship.
     */
    public static final Map<String, JointWingman.Action> FROM_COOP_COMBAT;

    private static final Map<JointWingman.Action, Integer> NAV_BLOCK;
    /** The fighter's extra keys on a Mac, where Home to Page Down need fn. */
    private static final Map<JointWingman.Action, Integer> MAC_EXTRA;

    static {
        Map<String, JointWingman.Action> cc = new LinkedHashMap<>();
        cc.put("FIRE", JointWingman.Action.ENGAGE_MY_TARGET);
        cc.put("DECELERATE", JointWingman.Action.ESCORT_ME);
        cc.put("ACCELERATE_BACKWARDS", JointWingman.Action.RALLY_ON_ME);
        cc.put("HOLD_FIRE", JointWingman.Action.CANCEL_ALL);
        cc.put("VENT_FLUX", JointWingman.Action.RETREAT_DAMAGED);
        cc.put("ACCELERATE", JointWingman.Action.FULL_ASSAULT);
        cc.put("TOGGLE_SHIELD_OR_PHASE_CLOAK", JointWingman.Action.DEFEND_NEAREST_OBJECTIVE);
        cc.put("SELECT_GROUP", JointWingman.Action.CYCLE_STANCE);
        cc.put("SELECT_SHIP", JointWingman.Action.DEPLOY_NEXT);
        FROM_COOP_COMBAT = Collections.unmodifiableMap(cc);

        Map<JointWingman.Action, Integer> d = new EnumMap<>(JointWingman.Action.class);
        d.put(JointWingman.Action.ESCORT_ME, 199);          // Home
        d.put(JointWingman.Action.ENGAGE_MY_TARGET, 201);   // Page Up
        d.put(JointWingman.Action.RALLY_ON_ME, 207);        // End
        d.put(JointWingman.Action.CANCEL_ALL, 209);         // Page Down
        d.put(JointWingman.Action.RETREAT_DAMAGED, 211);    // Delete
        d.put(JointWingman.Action.FULL_ASSAULT, 200);       // Up arrow
        d.put(JointWingman.Action.DEFEND_NEAREST_OBJECTIVE, 208); // Down arrow
        d.put(JointWingman.Action.CYCLE_STANCE, 205);       // Right arrow
        d.put(JointWingman.Action.DEPLOY_NEXT, 203);        // Left arrow
        NAV_BLOCK = Collections.unmodifiableMap(d);

        Map<JointWingman.Action, Integer> mac = new EnumMap<>(JointWingman.Action.class);
        mac.put(JointWingman.Action.ESCORT_ME, 9);          // 8 (Home is fn + Left)
        mac.put(JointWingman.Action.ENGAGE_MY_TARGET, 10);  // 9 (Page Up is fn + Up)
        mac.put(JointWingman.Action.RALLY_ON_ME, 11);       // 0 (End is fn + Right)
        mac.put(JointWingman.Action.CANCEL_ALL, 43);        // backslash (Page Down is fn + Down)
        mac.put(JointWingman.Action.RETREAT_DAMAGED, 14);   // delete (the PC Delete is fn + delete)
        MAC_EXTRA = Collections.unmodifiableMap(mac);
    }

    private final Map<Integer, JointWingman.Action> byKey;
    private final List<Integer> modifiers;

    private JointKeyBindings(Map<Integer, JointWingman.Action> byKey, List<Integer> modifiers) {
        this.byKey = Collections.unmodifiableMap(byKey);
        this.modifiers = cleanModifiers(modifiers);
    }

    /**
     * Either modifier, on every computer; the one this kind of keyboard has comes first, which is
     * the one messages name and an older fork is told about.
     */
    public static List<Integer> modifiersFor(JointPlatform platform) {
        return platform == JointPlatform.MAC ? List.of(RIGHT_OPTION, RIGHT_CTRL) : List.of(RIGHT_CTRL, RIGHT_OPTION);
    }

    /** Either modifier plus Cooperative Combat's shipped player 2 keys, for this computer. */
    public static JointKeyBindings partnerDefaults() {
        return partnerDefaults(JointPlatform.current());
    }

    public static JointKeyBindings partnerDefaults(JointPlatform platform) {
        return fromCoopCombat(null, modifiersFor(platform));
    }

    /** One modifier plus the player's own Cooperative Combat keys. */
    public static JointKeyBindings fromCoopCombat(Map<String, Integer> ccKeys, int modifier) {
        return fromCoopCombat(ccKeys, List.of(modifier));
    }

    /**
     * The modifiers plus the player's own Cooperative Combat keys.
     *
     * @param ccKeys action name to key code as the fork publishes it; null or empty uses the shipped
     *               defaults, and an action missing from it falls back to its shipped key
     */
    public static JointKeyBindings fromCoopCombat(Map<String, Integer> ccKeys, List<Integer> modifiers) {
        Map<JointWingman.Action, Integer> actions = new EnumMap<>(JointWingman.Action.class);
        FROM_COOP_COMBAT.forEach((ccAction, order) -> {
            Integer code = ccKeys == null ? null : ccKeys.get(ccAction);
            if (code == null || code <= 0) {
                code = COOP_COMBAT_P2_DEFAULT_KEYS.get(ccAction);
            }
            actions.put(order, code);
        });
        Map<Integer, JointWingman.Action> map = new LinkedHashMap<>();
        addAll(map, actions);
        return new JointKeyBindings(map, modifiers);
    }

    /** The fighting player's fallback for ordering the partner's ships, for this computer. */
    public static JointKeyBindings fighterDefaults() {
        return fighterDefaults(JointPlatform.current());
    }

    /** Either modifier plus the navigation block, and on a Mac 8, 9, 0, backslash and delete too. */
    public static JointKeyBindings fighterDefaults(JointPlatform platform) {
        Map<Integer, JointWingman.Action> map = new LinkedHashMap<>();
        addAll(map, NAV_BLOCK);
        if (platform == JointPlatform.MAC) {
            addAll(map, MAC_EXTRA);
        }
        return new JointKeyBindings(map, modifiersFor(platform));
    }

    /** No hotkeys at all. */
    public static JointKeyBindings none() {
        return new JointKeyBindings(Map.of(), List.of());
    }

    private static void addAll(Map<Integer, JointWingman.Action> map, Map<JointWingman.Action, Integer> actions) {
        actions.forEach((action, key) -> {
            if (key != null && key > 0) {
                map.putIfAbsent(key, action);
            }
        });
    }

    private static List<Integer> cleanModifiers(Collection<Integer> modifiers) {
        List<Integer> out = new ArrayList<>();
        if (modifiers != null) {
            for (Integer code : modifiers) {
                if (code != null && code > 0 && code <= 255 && !out.contains(code)) {
                    out.add(code);
                }
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** These bindings without the given keys (the partner's, which win a shared key). */
    public JointKeyBindings without(Set<Integer> keys) {
        Map<Integer, JointWingman.Action> map = new LinkedHashMap<>(byKey);
        if (keys != null) {
            map.keySet().removeAll(keys);
        }
        return new JointKeyBindings(map, modifiers);
    }

    /**
     * Parses {@code ACTION=code} pairs over {@code base}. A pair that does not parse is skipped; an
     * action given a key loses its other keys, and a key already bound moves to it; code 0 unbinds
     * the action. The first {@code MODIFIER=code} replaces the base modifiers, a further one adds a
     * key, and {@code MODIFIER=0} clears them (no modifier needed).
     */
    public static JointKeyBindings parse(String text, JointKeyBindings base) {
        Map<Integer, JointWingman.Action> map = new LinkedHashMap<>();
        List<Integer> modifiers = new ArrayList<>();
        if (base != null) {
            map.putAll(base.byKey);
            modifiers.addAll(base.modifiers);
        }
        boolean modifierGiven = false;
        if (text != null) {
            for (String pair : text.split("[,;\\s]+")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                try {
                    String name = pair.substring(0, eq).trim().toUpperCase(Locale.ROOT);
                    int code = Integer.parseInt(pair.substring(eq + 1).trim());
                    if (code < 0 || code > 255) {
                        continue;
                    }
                    if (name.equals("MODIFIER")) {
                        if (!modifierGiven || code == 0) {
                            modifiers.clear();
                        }
                        modifierGiven = true;
                        if (code > 0) {
                            modifiers.add(code);
                        }
                        continue;
                    }
                    JointWingman.Action action = JointWingman.Action.valueOf(name);
                    map.values().removeIf(existing -> existing == action);
                    map.remove(code);
                    if (code > 0) {
                        map.put(code, action);
                    }
                } catch (IllegalArgumentException ex) {
                    // skip the bad pair, keep the rest
                }
            }
        }
        return new JointKeyBindings(map, modifiers);
    }

    /** The first modifier (the one messages name), or 0 for none. */
    public int modifier() {
        return modifiers.isEmpty() ? 0 : modifiers.get(0);
    }

    /** Every key that counts as the modifier; empty when none is needed. */
    public List<Integer> modifiers() {
        return modifiers;
    }

    /** Whether any modifier is held, or true when none is needed. */
    public boolean modifierHeld(IntPredicate isDown) {
        if (modifiers.isEmpty()) {
            return true;
        }
        if (isDown == null) {
            return false;
        }
        for (int code : modifiers) {
            if (isDown.test(code)) {
                return true;
            }
        }
        return false;
    }

    /** The action for a key press, or null; with a modifier, only while one is held. */
    public JointWingman.Action actionFor(int keyCode, boolean modifierHeld) {
        if (!modifiers.isEmpty() && !modifierHeld) {
            return null;
        }
        return byKey.get(keyCode);
    }

    /** The action bound to a key, ignoring the modifier (for listings and tests). */
    public JointWingman.Action actionFor(int keyCode) {
        return byKey.get(keyCode);
    }

    public Map<Integer, JointWingman.Action> asMap() {
        return byKey;
    }
}
