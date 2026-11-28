package coop.joint;

import java.util.HashMap;
import java.util.Map;

/**
 * Cooperative Combat player 2's keys in words, for the join prompt on the other player's screen.
 * The fighting machine reads them from {@code coop.ccKeys.p2} (the keys player 2 really has there,
 * Mac keys included) and sends the sentence in the join info line. Pure.
 */
public final class JoinBattleKeys {

    private JoinBattleKeys() {
    }

    private static final Map<Integer, String> NAMES = new HashMap<>();

    static {
        String row1 = "QWERTYUIOP";
        for (int i = 0; i < row1.length(); i++) {
            NAMES.put(16 + i, String.valueOf(row1.charAt(i)));
        }
        String row2 = "ASDFGHJKL";
        for (int i = 0; i < row2.length(); i++) {
            NAMES.put(30 + i, String.valueOf(row2.charAt(i)));
        }
        String row3 = "ZXCVBNM";
        for (int i = 0; i < row3.length(); i++) {
            NAMES.put(44 + i, String.valueOf(row3.charAt(i)));
        }
        for (int digit = 1; digit <= 9; digit++) {
            NAMES.put(1 + digit, Integer.toString(digit));
        }
        NAMES.put(11, "0");
        NAMES.put(12, "-");
        NAMES.put(13, "=");
        NAMES.put(14, "Backspace");
        NAMES.put(15, "Tab");
        NAMES.put(26, "[");
        NAMES.put(27, "]");
        NAMES.put(28, "Enter");
        NAMES.put(39, ";");
        NAMES.put(40, "'");
        NAMES.put(41, "`");
        NAMES.put(43, "\\");
        NAMES.put(51, ",");
        NAMES.put(52, ".");
        NAMES.put(53, "/");
        NAMES.put(55, "Numpad *");
        NAMES.put(57, "Space");
        NAMES.put(71, "Numpad 7");
        NAMES.put(72, "Numpad 8");
        NAMES.put(73, "Numpad 9");
        NAMES.put(74, "Numpad -");
        NAMES.put(75, "Numpad 4");
        NAMES.put(76, "Numpad 5");
        NAMES.put(77, "Numpad 6");
        NAMES.put(78, "Numpad +");
        NAMES.put(79, "Numpad 1");
        NAMES.put(80, "Numpad 2");
        NAMES.put(81, "Numpad 3");
        NAMES.put(82, "Numpad 0");
        NAMES.put(83, "Numpad .");
        NAMES.put(156, "Numpad Enter");
        NAMES.put(157, "Right Ctrl");
        NAMES.put(181, "Numpad /");
        NAMES.put(184, "Right Alt");
        NAMES.put(199, "Home");
        NAMES.put(200, "Up");
        NAMES.put(201, "Page Up");
        NAMES.put(203, "Left");
        NAMES.put(205, "Right");
        NAMES.put(207, "End");
        NAMES.put(208, "Down");
        NAMES.put(209, "Page Down");
        NAMES.put(210, "Insert");
        NAMES.put(211, "Delete");
    }

    /** A key's name as printed on the keyboard, or "key N" for one this table does not know. */
    public static String name(int key) {
        String known = NAMES.get(key);
        return known != null ? known : "key " + key;
    }

    /**
     * "Fly with I, K, J and L, fire with ;, next ship with N", from player 2's keys; "" when they are
     * not known.
     */
    public static String describe(Map<?, ?> keys) {
        if (keys == null || keys.isEmpty()) {
            return "";
        }
        Integer forward = key(keys, "ACCELERATE");
        Integer back = key(keys, "ACCELERATE_BACKWARDS");
        Integer left = key(keys, "TURN_LEFT");
        Integer right = key(keys, "TURN_RIGHT");
        Integer fire = key(keys, "FIRE");
        Integer next = key(keys, "SELECT_SHIP");
        StringBuilder out = new StringBuilder();
        if (forward != null && back != null && left != null && right != null) {
            out.append("fly with ").append(name(forward)).append(", ").append(name(back)).append(", ")
                    .append(name(left)).append(" and ").append(name(right));
        }
        if (fire != null) {
            out.append(out.length() == 0 ? "" : ", ").append("fire with ").append(name(fire));
        }
        if (next != null) {
            out.append(out.length() == 0 ? "" : ", ").append("next ship with ").append(name(next));
        }
        if (out.length() > 0) {
            out.setCharAt(0, Character.toUpperCase(out.charAt(0)));
        }
        return out.toString();
    }

    private static Integer key(Map<?, ?> keys, String action) {
        Object value = keys.get(action);
        if (value instanceof Number number && number.intValue() > 0) {
            return number.intValue();
        }
        return null;
    }
}
