package coop.joint;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Design J8: either player edits the shared doctrine, one setting per button press. Pure: the
 * Coop Options page draws these four controls, and the host's policy is the one copy of the
 * result.
 *
 * <p>How an edit travels: on the host a press writes the policy ({@link JointDoctrine#KEY}), which
 * the campaign save keeps and {@code OPTIONS_SNAPSHOT} carries to the guest. On the guest a press
 * sends the whole new line as {@link JointWire#JOINT_DOCTRINE}; the host checks it with
 * {@link #acceptRemote} and writes it, latest wins, and the snapshot brings it back.
 */
public final class JointDoctrineEdit {

    /** One control: what a press changes. */
    public enum Field { HULL, CR, STANCE, COVERAGE }

    /** Which fleets the doctrine covers. "Fighting" is the fleet whose battle it is. */
    public enum Coverage { BOTH, JOINING_FLEET, FIGHTING_FLEET }

    /** Hull lines a press steps through, in percent; 0 is off. */
    public static final List<Integer> HULL_STEPS = List.of(0, 20, 30, 40, 50);
    /** Combat-readiness lines a press steps through, in percent; 0 is off. */
    public static final List<Integer> CR_STEPS = List.of(0, 20, 30, 40);

    private JointDoctrineEdit() {
    }

    /** The doctrine after one press on {@code field}. */
    public static JointDoctrine cycle(JointDoctrine current, Field field) {
        JointDoctrine d = current == null ? JointDoctrine.NONE : current;
        float hull = d.retreatHullBelow();
        float cr = d.retreatCrBelow();
        String stance = d.stance();
        Coverage coverage = coverage(d);
        switch (field) {
            case HULL -> hull = nextStep(HULL_STEPS, hull) / 100f;
            case CR -> cr = nextStep(CR_STEPS, cr) / 100f;
            case STANCE -> stance = JointDoctrine.nextStance(stance);
            case COVERAGE -> coverage = Coverage.values()[(coverage.ordinal() + 1) % Coverage.values().length];
            default -> {
                // no other controls
            }
        }
        return new JointDoctrine(hull, cr, stance, coverage != Coverage.JOINING_FLEET,
                coverage != Coverage.FIGHTING_FLEET);
    }

    /**
     * What a doctrine covers as the page shows it. A doctrine that covers neither fleet (the shipped
     * "nothing set") reads as both, because that is what the first rule a player sets will cover.
     */
    public static Coverage coverage(JointDoctrine d) {
        if (d == null) {
            return Coverage.BOTH;
        }
        if (d.partnerFleet() && !d.fighterFleet()) {
            return Coverage.JOINING_FLEET;
        }
        if (d.fighterFleet() && !d.partnerFleet()) {
            return Coverage.FIGHTING_FLEET;
        }
        return Coverage.BOTH;
    }

    /** Whether any rule is set at all. */
    public static boolean anyRule(JointDoctrine d) {
        return d != null && (d.retreatHullBelow() > 0f || d.retreatCrBelow() > 0f || !d.stance().isEmpty());
    }

    /** The stored form: "" for nothing set, so a reset and a never-touched doctrine look the same. */
    public static String canonical(JointDoctrine d) {
        return d == null || d.equals(JointDoctrine.NONE) ? "" : d.encode();
    }

    /**
     * Host side of {@link JointWire#JOINT_DOCTRINE}: the line to write, or null to ignore the
     * message. A blank body clears the doctrine.
     */
    public static String acceptRemote(String body) {
        if (body == null) {
            return null;
        }
        String trimmed = body.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        JointDoctrine d = JointDoctrine.parseOrNull(trimmed);
        return d == null ? null : canonical(d);
    }

    /** The control's name on the page. */
    public static String label(Field field) {
        return switch (field) {
            case HULL -> "Retreat ships below this hull";
            case CR -> "Retreat ships below this combat readiness";
            case STANCE -> "Combat stance";
            case COVERAGE -> "Applies to";
        };
    }

    /** The control's current value as the page shows it. */
    public static String valueText(JointDoctrine d, Field field) {
        JointDoctrine doctrine = d == null ? JointDoctrine.NONE : d;
        return switch (field) {
            case HULL -> percentOrOff(doctrine.retreatHullBelow());
            case CR -> percentOrOff(doctrine.retreatCrBelow());
            case STANCE -> stanceText(doctrine.stance());
            case COVERAGE -> coverageText(coverage(doctrine));
        };
    }

    /** The whole doctrine in one line, for the option row and the change feed line. */
    public static String describe(JointDoctrine d) {
        if (!anyRule(d)) {
            return "off";
        }
        List<String> parts = new ArrayList<>();
        List<String> retreat = new ArrayList<>();
        if (d.retreatHullBelow() > 0f) {
            retreat.add(percent(d.retreatHullBelow()) + " hull");
        }
        if (d.retreatCrBelow() > 0f) {
            retreat.add(percent(d.retreatCrBelow()) + " combat readiness");
        }
        if (!retreat.isEmpty()) {
            parts.add("retreat below " + String.join(" or ", retreat));
        }
        if (!d.stance().isEmpty()) {
            parts.add(d.stance() + " stance");
        }
        parts.add(coverageText(coverage(d)));
        return String.join(", ", parts);
    }

    static String coverageText(Coverage coverage) {
        return switch (coverage) {
            case BOTH -> "both fleets";
            case JOINING_FLEET -> "only the fleet that joins the other's battle";
            case FIGHTING_FLEET -> "only the fleet whose battle it is";
        };
    }

    static String stanceText(String stance) {
        String s = JointDoctrine.normalizeStance(stance);
        return s.isEmpty() ? "each officer's own" : s;
    }

    private static String percentOrOff(float fraction) {
        return fraction > 0f ? percent(fraction) : "off";
    }

    private static String percent(float fraction) {
        return String.format(Locale.ROOT, "%d%%", Math.round(fraction * 100f));
    }

    /** The next step after {@code fraction}: the first step above it, or off after the last. */
    static int nextStep(List<Integer> steps, float fraction) {
        int now = Math.round(JointRoster.clamp01(fraction) * 100f);
        for (int step : steps) {
            if (step > now) {
                return step;
            }
        }
        return steps.get(0);
    }
}
