package coop.joint;

import coop.campaign.CoopDelimited;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Shared fleet doctrine: rules both players agree on once, applied to both fleets in every joint
 * battle without anyone issuing an order. Host-owned and replicated like any policy; the
 * {@code JD1} line below is its wire and save form. Either player edits it (design J8): the host
 * writes the policy, and a guest's edit reaches the host as {@link JointWire#JOINT_DOCTRINE}
 * ({@link JointDoctrineEdit}).
 *
 * @param retreatHullBelow  automatic retreat when hull drops under this fraction; 0 = off
 * @param retreatCrBelow    automatic retreat when combat readiness drops under this fraction; 0 = off
 * @param stance            personality the AI captains fight with ("timid".."reckless"); blank =
 *                          each officer's own
 * @param fighterFleet      the doctrine covers the fighting player's ships
 * @param partnerFleet      the doctrine covers the partner's ships
 */
public record JointDoctrine(float retreatHullBelow, float retreatCrBelow, String stance, boolean fighterFleet,
                            boolean partnerFleet) {

    public static final String TAG = "JD1";
    public static final String KEY = "coop.joint.doctrine";
    /** Vanilla's {@code Personalities} ids, timid to reckless. */
    public static final List<String> STANCES = List.of("timid", "cautious", "steady", "aggressive", "reckless");

    public static final JointDoctrine NONE = new JointDoctrine(0f, 0f, "", false, false);

    public JointDoctrine {
        retreatHullBelow = JointRoster.clamp01(retreatHullBelow);
        retreatCrBelow = JointRoster.clamp01(retreatCrBelow);
        stance = normalizeStance(stance);
    }

    public boolean covers(JointShipOwner owner) {
        return (owner == JointShipOwner.FIGHTER_FLEET && fighterFleet)
                || (owner == JointShipOwner.PARTNER_FLEET && partnerFleet);
    }

    public boolean autoRetreatOn() {
        return (retreatHullBelow > 0f || retreatCrBelow > 0f) && (fighterFleet || partnerFleet);
    }

    /**
     * Ships the doctrine wants out: covered, fieldable, not human-piloted, below a threshold, and not
     * already ordered out by an earlier pass ({@code alreadyOrdered}).
     */
    public List<String> retreatCandidates(JointRoster roster, Set<String> alreadyOrdered) {
        List<String> out = new ArrayList<>();
        if (!autoRetreatOn() || roster == null) {
            return out;
        }
        for (JointRoster.Entry entry : roster.entries()) {
            if (!covers(entry.owner()) || !entry.fieldable() || entry.piloted()
                    || (alreadyOrdered != null && alreadyOrdered.contains(entry.key()))) {
                continue;
            }
            boolean hullLow = retreatHullBelow > 0f && entry.hullLevel() < retreatHullBelow;
            boolean crLow = retreatCrBelow > 0f && entry.cr() < retreatCrBelow;
            if (hullLow || crLow) {
                out.add(entry.key());
            }
        }
        return out;
    }

    /**
     * Shared full retreat (design J9): the partner's ships still to send out, every fieldable one
     * not already ordered out. Called on every doctrine pass while side 0 is in full retreat, so a
     * ship that deploys after the retreat began (the allied admiral, or deploy-next) leaves too.
     */
    public static List<String> sharedRetreatCandidates(JointRoster roster, Set<String> alreadyOrdered) {
        List<String> out = new ArrayList<>();
        if (roster == null) {
            return out;
        }
        for (JointRoster.Entry entry : roster.entries()) {
            if (entry.owner() == JointShipOwner.PARTNER_FLEET && entry.fieldable()
                    && (alreadyOrdered == null || !alreadyOrdered.contains(entry.key()))) {
                out.add(entry.key());
            }
        }
        return out;
    }

    /** The stance after {@code current} in the cycle steady, aggressive, cautious, officers' own. */
    public static String nextStance(String current) {
        return switch (normalizeStance(current)) {
            case "" -> "steady";
            case "steady" -> "aggressive";
            case "aggressive" -> "cautious";
            default -> "";
        };
    }

    public static String normalizeStance(String stance) {
        if (stance == null) {
            return "";
        }
        String normal = stance.trim().toLowerCase(Locale.ROOT);
        return STANCES.contains(normal) ? normal : "";
    }

    public String encode() {
        return TAG + "|" + JointOrderCodec.number(retreatHullBelow * 100f) + "|"
                + JointOrderCodec.number(retreatCrBelow * 100f) + "|" + CoopDelimited.field(stance) + "|"
                + (fighterFleet ? "1" : "0") + "|" + (partnerFleet ? "1" : "0");
    }

    /** Lenient: unreadable text is {@link #NONE}, so a bad option never breaks a battle. */
    public static JointDoctrine decode(String line) {
        JointDoctrine doctrine = parseOrNull(line);
        return doctrine == null ? NONE : doctrine;
    }

    /** Strict: null for anything that is not a readable {@code JD1} line. */
    public static JointDoctrine parseOrNull(String line) {
        if (line == null || !line.startsWith(TAG + "|")) {
            return null;
        }
        try {
            List<String> parts = CoopDelimited.split(line);
            if (parts.size() < 6) {
                return null;
            }
            float hull = Float.parseFloat(parts.get(1));
            float cr = Float.parseFloat(parts.get(2));
            if (!Float.isFinite(hull) || !Float.isFinite(cr)) {
                return null;
            }
            return new JointDoctrine(hull / 100f, cr / 100f, parts.get(3), "1".equals(parts.get(4)),
                    "1".equals(parts.get(5)));
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
