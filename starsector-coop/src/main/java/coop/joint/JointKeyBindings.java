package coop.joint;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Key codes (LWJGL {@code Keyboard.KEY_*}) for the wingman hotkeys. Over Parsec or Steam Remote
 * Play the partner's keys arrive on the fighting machine as local keys, so these work with no
 * network code at all.
 *
 * <p>Design J4: the partner's orders are <b>Right Ctrl plus their Cooperative Combat keys</b>, read
 * from what the Cooperative Combat fork publishes for player 2 ({@code coop.ccKeys.p2}), so they
 * follow whatever the player set there; with nothing published, Cooperative Combat's shipped
 * defaults. While Right Ctrl is held the fork ignores those keys for the ship
 * ({@code coop.orderModifierKey}), so a press never also turns, fires or vents.
 *
 * <p>Design J2: the fighting player's fallback is Right Ctrl plus the navigation block (Home, End,
 * Page Up, Page Down, Delete, arrows), ordering the partner's ships. The two sets share no key, so
 * the plugin knows who pressed.
 *
 * <p>Overrides: client options {@code coop.joint.partnerKeys} / {@code coop.joint.fighterKeys}, text
 * such as {@code "ESCORT_ME=199,CANCEL_ALL=209,MODIFIER=157"}; {@code MODIFIER=0} needs no modifier.
 */
public final class JointKeyBindings {

    public static final String KEY_PARTNER = "coop.joint.partnerKeys";
    public static final String KEY_FIGHTER = "coop.joint.fighterKeys";

    /** LWJGL {@code KEY_RCONTROL}. */
    public static final int RIGHT_CTRL = 157;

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
     * Which Cooperative Combat key, held with the modifier, gives which order. Chosen to echo what
     * the key does for the ship: fire = engage my target, decelerate = form on me, back = rally on
     * me, hold fire = cancel, vent = retreat the damaged, forward = all-out attack, shield = defend
     * the nearest objective, weapon group = cycle stance, pilot next ship = deploy the next ship.
     */
    public static final Map<String, JointWingman.Action> FROM_COOP_COMBAT;

    private static final Map<JointWingman.Action, Integer> NAV_BLOCK;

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
    }

    private final Map<Integer, JointWingman.Action> byKey;
    private final int modifier;

    private JointKeyBindings(Map<Integer, JointWingman.Action> byKey, int modifier) {
        this.byKey = Collections.unmodifiableMap(byKey);
        this.modifier = Math.max(0, modifier);
    }

    /** Right Ctrl plus Cooperative Combat's shipped player 2 keys. */
    public static JointKeyBindings partnerDefaults() {
        return fromCoopCombat(null, RIGHT_CTRL);
    }

    /**
     * Right Ctrl plus the player's own Cooperative Combat keys.
     *
     * @param ccKeys action name to key code as the fork publishes it; null or empty uses the shipped
     *               defaults, and an action missing from it falls back to its shipped key
     */
    public static JointKeyBindings fromCoopCombat(Map<String, Integer> ccKeys, int modifier) {
        Map<JointWingman.Action, Integer> actions = new EnumMap<>(JointWingman.Action.class);
        FROM_COOP_COMBAT.forEach((ccAction, order) -> {
            Integer code = ccKeys == null ? null : ccKeys.get(ccAction);
            if (code == null || code <= 0) {
                code = COOP_COMBAT_P2_DEFAULT_KEYS.get(ccAction);
            }
            actions.put(order, code);
        });
        return fromActions(actions, modifier);
    }

    /** The fighting player's fallback for ordering the partner's ships: Right Ctrl plus the navigation block. */
    public static JointKeyBindings fighterDefaults() {
        return fromActions(NAV_BLOCK, RIGHT_CTRL);
    }

    /** No hotkeys at all. */
    public static JointKeyBindings none() {
        return new JointKeyBindings(Map.of(), 0);
    }

    private static JointKeyBindings fromActions(Map<JointWingman.Action, Integer> actions, int modifier) {
        Map<Integer, JointWingman.Action> map = new LinkedHashMap<>();
        actions.forEach((action, key) -> {
            if (key != null && key > 0) {
                map.putIfAbsent(key, action);
            }
        });
        return new JointKeyBindings(map, modifier);
    }

    /**
     * Parses {@code ACTION=code} pairs over {@code base}. A pair that does not parse is skipped; a key
     * given twice keeps the first action; code 0 unbinds the action; {@code MODIFIER=code} sets the
     * key that must be held ({@code 0} for none).
     */
    public static JointKeyBindings parse(String text, JointKeyBindings base) {
        Map<JointWingman.Action, Integer> actions = new EnumMap<>(JointWingman.Action.class);
        int modifier = base == null ? 0 : base.modifier;
        if (base != null) {
            base.byKey.forEach((key, action) -> actions.put(action, key));
        }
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
                        modifier = code;
                        continue;
                    }
                    JointWingman.Action action = JointWingman.Action.valueOf(name);
                    actions.remove(action);
                    if (code > 0) {
                        actions.values().removeIf(existing -> existing == code);
                        actions.put(action, code);
                    }
                } catch (IllegalArgumentException ex) {
                    // skip the bad pair, keep the rest
                }
            }
        }
        return fromActions(actions, modifier);
    }

    /** The key that must be held for these bindings, or 0 for none. */
    public int modifier() {
        return modifier;
    }

    /** The action for a key press, or null; with a modifier, only while it is held. */
    public JointWingman.Action actionFor(int keyCode, boolean modifierHeld) {
        if (modifier > 0 && !modifierHeld) {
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
