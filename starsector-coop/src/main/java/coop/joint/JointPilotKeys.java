package coop.joint;

import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Which keys and mouse buttons fly the partner's ship from the partner's own machine. The partner
 * has a whole keyboard and mouse to themselves there, so the default is a single-player layout
 * (WASD, mouse aim, left button fires, right button raises the shield) rather than Cooperative
 * Combat's second-keyboard keys. Each key is turned into a Cooperative Combat action name, which
 * {@link JointPilotInput} carries to the fighting machine.
 *
 * <p>Override with {@value #KEY}, a comma list of {@code ACTION=KEY} pairs, for example
 * {@code DECELERATE=LSHIFT,FIRE=SPACE}. A key is an LWJGL key name ({@code W}, {@code SPACE},
 * {@code LSHIFT}), a key code, or {@code MOUSE1} to {@code MOUSE3}. An action may be listed twice to
 * give it two keys; listing an action replaces its default keys.
 */
public final class JointPilotKeys {

    public static final String KEY = "coop.joint.pilotKeys";

    /** Mouse buttons are stored as negative codes: -1 left, -2 right, -3 middle. */
    public static final int MOUSE_LEFT = -1;
    public static final int MOUSE_RIGHT = -2;
    public static final int MOUSE_MIDDLE = -3;

    private final Map<String, List<Integer>> keysByAction;

    private JointPilotKeys(Map<String, List<Integer>> keysByAction) {
        Map<String, List<Integer>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<Integer>> e : keysByAction.entrySet()) {
            copy.put(e.getKey(), Collections.unmodifiableList(new ArrayList<>(e.getValue())));
        }
        this.keysByAction = Collections.unmodifiableMap(copy);
    }

    /** Single-player style layout, documented in the battle view's help text. */
    public static JointPilotKeys defaults() {
        Map<String, List<Integer>> m = new LinkedHashMap<>();
        m.put("ACCELERATE", List.of(Keyboard.KEY_W));
        m.put("ACCELERATE_BACKWARDS", List.of(Keyboard.KEY_S));
        m.put("TURN_LEFT", List.of(Keyboard.KEY_A));
        m.put("TURN_RIGHT", List.of(Keyboard.KEY_D));
        m.put("STRAFE_LEFT", List.of(Keyboard.KEY_Q));
        m.put("STRAFE_RIGHT", List.of(Keyboard.KEY_E));
        m.put("DECELERATE", List.of(Keyboard.KEY_X));
        m.put("FIRE", List.of(MOUSE_LEFT));
        m.put("TOGGLE_SHIELD_OR_PHASE_CLOAK", List.of(MOUSE_RIGHT));
        m.put("USE_SYSTEM", List.of(Keyboard.KEY_F));
        m.put("VENT_FLUX", List.of(Keyboard.KEY_V));
        m.put("NEXT_TARGET", List.of(Keyboard.KEY_R));
        m.put("PREV_TARGET", List.of(Keyboard.KEY_T));
        m.put("SELECT_GROUP", List.of(Keyboard.KEY_G));
        m.put("TOGGLE_AUTOFIRE", List.of(Keyboard.KEY_C));
        m.put("HOLD_FIRE", List.of(Keyboard.KEY_H));
        m.put("PULL_BACK_FIGHTERS", List.of(Keyboard.KEY_Z));
        m.put("SELECT_SHIP", List.of(Keyboard.KEY_N));
        return new JointPilotKeys(m);
    }

    /** The defaults with {@code text}'s pairs laid over them; unreadable pairs are skipped. */
    public static JointPilotKeys parse(String text) {
        JointPilotKeys base = defaults();
        if (text == null || text.isBlank()) {
            return base;
        }
        Map<String, List<Integer>> m = new LinkedHashMap<>();
        for (Map.Entry<String, List<Integer>> e : base.keysByAction.entrySet()) {
            m.put(e.getKey(), new ArrayList<>(e.getValue()));
        }
        java.util.Set<String> replaced = new java.util.HashSet<>();
        for (String pair : text.split(",")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String action = pair.substring(0, eq).trim().toUpperCase(Locale.ROOT);
            Integer code = keyCode(pair.substring(eq + 1));
            if (!JointPilotInput.ACTIONS.contains(action) || code == null) {
                continue;
            }
            if (replaced.add(action)) {
                m.put(action, new ArrayList<>());
            }
            if (!m.get(action).contains(code)) {
                m.get(action).add(code);
            }
        }
        return new JointPilotKeys(m);
    }

    /** A key name, key code or MOUSE1..MOUSE3; null if unknown. */
    static Integer keyCode(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim().toUpperCase(Locale.ROOT);
        if (t.isEmpty()) {
            return null;
        }
        switch (t) {
            case "MOUSE1", "LMB" -> {
                return MOUSE_LEFT;
            }
            case "MOUSE2", "RMB" -> {
                return MOUSE_RIGHT;
            }
            case "MOUSE3", "MMB" -> {
                return MOUSE_MIDDLE;
            }
            default -> {
                // fall through to names and codes
            }
        }
        try {
            int code = Integer.parseInt(t);
            return code > 0 && code < 256 ? code : null;
        } catch (NumberFormatException ignored) {
            // a name
        }
        try {
            int code = Keyboard.getKeyIndex(t);
            return code > 0 ? code : null;
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    public List<Integer> keysFor(String action) {
        List<Integer> keys = keysByAction.get(action);
        return keys == null ? List.of() : keys;
    }

    public Map<String, List<Integer>> asMap() {
        return keysByAction;
    }

    /** True if any action uses this key code (so the view consumes it instead of the dialog). */
    public boolean uses(int code) {
        for (List<Integer> keys : keysByAction.values()) {
            if (keys.contains(code)) {
                return true;
            }
        }
        return false;
    }

    /** Short human list for help text: "W accelerate, S back, ...". */
    public String describe() {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, List<Integer>> e : keysByAction.entrySet()) {
            if (e.getValue().isEmpty()) {
                continue;
            }
            if (out.length() > 0) {
                out.append(", ");
            }
            List<String> names = new ArrayList<>();
            for (int code : e.getValue()) {
                names.add(keyName(code));
            }
            out.append(String.join("/", names)).append(' ')
                    .append(e.getKey().toLowerCase(Locale.ROOT).replace('_', ' '));
        }
        return out.toString();
    }

    static String keyName(int code) {
        if (code == MOUSE_LEFT) {
            return "left mouse";
        }
        if (code == MOUSE_RIGHT) {
            return "right mouse";
        }
        if (code == MOUSE_MIDDLE) {
            return "middle mouse";
        }
        try {
            String name = Keyboard.getKeyName(code);
            return name == null ? Integer.toString(code) : name;
        } catch (RuntimeException | LinkageError ex) {
            return Integer.toString(code);
        }
    }
}
