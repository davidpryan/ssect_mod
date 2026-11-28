package coop.joint;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * One sample of the partner's piloting input, sent from the partner's machine to the fighting
 * machine so the partner can fly a ship in a battle that only runs on the other computer. It drives
 * Cooperative Combat's player 2 through engine custom data ({@link JointRemotePilot}), the same
 * seat a second keyboard would.
 *
 * <p>It rides inside a {@link JointWire#JOINT_ORDER} body, like {@link JointMapWatch}'s line, because
 * {@code JOINT_ORDER} is the one message the fighting machine reads during combat. An older fighter
 * decodes it as an unreadable order and skips it.
 *
 * <pre>
 * JK1|seq|sentMillis|actions|aimKind|aimX|aimY|ackSeq
 * </pre>
 *
 * <ul>
 *   <li>{@code actions}: comma list of Cooperative Combat action names that are held
 *       ({@link #ACTIONS}); unknown names are dropped.</li>
 *   <li>{@code aimKind}: {@code w} world coordinates, {@code s} a point on the fighter's own screen as
 *       0..1 fractions from the bottom left (a video stream of that screen), {@code -} no aim.</li>
 *   <li>{@code ackSeq}: the last view or video frame the partner showed, for flow control and round
 *       trip time; 0 when there is none.</li>
 * </ul>
 */
public record JointPilotInput(long seq, long sentMillis, Set<String> actions, char aimKind, float aimX, float aimY,
                              long ackSeq) {

    public static final String TAG = "JK1"; // JP1 is join any battle's request (JoinBattleWire)

    public static final char AIM_NONE = '-';
    public static final char AIM_WORLD = 'w';
    public static final char AIM_SCREEN = 's';

    /** The Cooperative Combat actions a partner may hold (its {@code PlayerConfig} list). */
    public static final List<String> ACTIONS = List.of(
            "TURN_LEFT", "TURN_RIGHT", "STRAFE_LEFT", "STRAFE_RIGHT", "ACCELERATE", "ACCELERATE_BACKWARDS",
            "DECELERATE", "FIRE", "SELECT_GROUP", "TOGGLE_AUTOFIRE", "VENT_FLUX", "TOGGLE_SHIELD_OR_PHASE_CLOAK",
            "HOLD_FIRE", "USE_SYSTEM", "NEXT_TARGET", "PREV_TARGET", "PULL_BACK_FIGHTERS", "SELECT_SHIP");

    private static final Set<String> KNOWN = Set.copyOf(ACTIONS);

    public JointPilotInput {
        Set<String> kept = new LinkedHashSet<>();
        if (actions != null) {
            for (String a : actions) {
                if (a != null && KNOWN.contains(a)) {
                    kept.add(a);
                }
            }
        }
        actions = Collections.unmodifiableSet(kept);
        if (aimKind != AIM_WORLD && aimKind != AIM_SCREEN) {
            aimKind = AIM_NONE;
        }
        if (!Float.isFinite(aimX) || !Float.isFinite(aimY)) {
            aimKind = AIM_NONE;
            aimX = 0f;
            aimY = 0f;
        }
        if (aimKind == AIM_SCREEN) {
            aimX = Math.max(0f, Math.min(1f, aimX));
            aimY = Math.max(0f, Math.min(1f, aimY));
        }
        ackSeq = Math.max(0L, ackSeq);
    }

    public boolean hasAim() {
        return aimKind != AIM_NONE;
    }

    public String encode() {
        StringBuilder out = new StringBuilder(64);
        out.append(TAG).append('|').append(seq).append('|').append(sentMillis).append('|');
        boolean first = true;
        for (String a : actions) {
            if (!first) {
                out.append(',');
            }
            out.append(a);
            first = false;
        }
        out.append('|').append(aimKind).append('|');
        if (hasAim()) {
            out.append(aimKind == AIM_SCREEN ? fraction(aimX) : Math.round(aimX)).append('|')
                    .append(aimKind == AIM_SCREEN ? fraction(aimY) : Math.round(aimY));
        } else {
            out.append('|');
        }
        out.append('|').append(ackSeq);
        return out.toString();
    }

    private static String fraction(float v) {
        return Float.toString(Math.round(v * 10000f) / 10000f);
    }

    /** True for a body that is a pilot line (even an unreadable one), so it is never read as an order. */
    public static boolean isPilotLine(String body) {
        return body != null && body.startsWith(TAG + "|");
    }

    /** The line, or null if it is not a pilot line or cannot be read. */
    public static JointPilotInput decode(String body) {
        if (!isPilotLine(body)) {
            return null;
        }
        String[] f = body.split("\\|", -1);
        if (f.length < 8) {
            return null;
        }
        try {
            long seq = Long.parseLong(f[1].trim());
            long sent = Long.parseLong(f[2].trim());
            Set<String> actions = new LinkedHashSet<>();
            for (String a : f[3].split(",")) {
                String name = a.trim();
                if (!name.isEmpty()) {
                    actions.add(name);
                }
            }
            char kind = f[4].isEmpty() ? AIM_NONE : f[4].charAt(0);
            float x = 0f;
            float y = 0f;
            if (kind == AIM_WORLD || kind == AIM_SCREEN) {
                x = Float.parseFloat(f[5].trim());
                y = Float.parseFloat(f[6].trim());
            }
            long ack = f[7].trim().isEmpty() ? 0L : Long.parseLong(f[7].trim());
            return new JointPilotInput(seq, sent, actions, kind, x, y, ack);
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
