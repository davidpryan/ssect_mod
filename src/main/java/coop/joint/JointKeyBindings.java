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
 * <p>Defaults sit on the navigation block next to Cooperative Combat's player 2 numpad, and never
 * reuse a key that Cooperative Combat or vanilla's combat controls bind by default. Override with
 * the client option {@code coop.joint.partnerKeys}, text such as {@code "ESCORT_ME=199,CANCEL_ALL=209"}.
 */
public final class JointKeyBindings {

    public static final String KEY_PARTNER = "coop.joint.partnerKeys";
    public static final String KEY_FIGHTER = "coop.joint.fighterKeys";

    /** Cooperative Combat 3.10's default player 2 keys (LunaSettings.csv), kept clear by the defaults. */
    public static final Set<Integer> COOP_COMBAT_P2_DEFAULTS = Set.of(210, 75, 77, 71, 73, 72, 80, 76, 82, 28,
            55, 181, 78, 74, 83, 27, 26, 81);

    private static final Map<JointWingman.Action, Integer> PARTNER_DEFAULTS;

    static {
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
        PARTNER_DEFAULTS = Collections.unmodifiableMap(d);
    }

    private final Map<Integer, JointWingman.Action> byKey;

    private JointKeyBindings(Map<Integer, JointWingman.Action> byKey) {
        this.byKey = Collections.unmodifiableMap(byKey);
    }

    public static JointKeyBindings partnerDefaults() {
        return fromActions(PARTNER_DEFAULTS);
    }

    /** The fighting player has the mouse and vanilla's war room, so no hotkeys unless configured. */
    public static JointKeyBindings none() {
        return new JointKeyBindings(Map.of());
    }

    private static JointKeyBindings fromActions(Map<JointWingman.Action, Integer> actions) {
        Map<Integer, JointWingman.Action> map = new LinkedHashMap<>();
        actions.forEach((action, key) -> {
            if (key != null && key > 0) {
                map.putIfAbsent(key, action);
            }
        });
        return new JointKeyBindings(map);
    }

    /**
     * Parses {@code ACTION=code} pairs over {@code base}. A pair that does not parse is skipped; a key
     * given twice keeps the first action; code 0 unbinds the action.
     */
    public static JointKeyBindings parse(String text, JointKeyBindings base) {
        Map<JointWingman.Action, Integer> actions = new EnumMap<>(JointWingman.Action.class);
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
                    JointWingman.Action action = JointWingman.Action.valueOf(
                            pair.substring(0, eq).trim().toUpperCase(Locale.ROOT));
                    int code = Integer.parseInt(pair.substring(eq + 1).trim());
                    if (code < 0 || code > 255) {
                        continue;
                    }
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
        return fromActions(actions);
    }

    public JointWingman.Action actionFor(int keyCode) {
        return byKey.get(keyCode);
    }

    public Map<Integer, JointWingman.Action> asMap() {
        return byKey;
    }
}
