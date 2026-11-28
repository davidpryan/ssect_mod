package coop.joint;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Wingman hotkeys: one key press becomes one joint order, relative to the ship the presser flies.
 * Works for the partner over a stream with no network code. Pure.
 *
 * <p>"Wingmen" are {@link JointRoster#wingmenOf}: for the partner their own fleet (design J3), for
 * the fighting player the partner's fleet, which vanilla's war room does not show (design J2). The
 * command mode still decides whether the order is allowed.
 */
public final class JointWingman {

    public enum Action {
        /** Nearest wingmen (up to {@link #ESCORT_COUNT}) escort the ship I fly. */
        ESCORT_ME,
        /** All wingmen engage my current target. */
        ENGAGE_MY_TARGET,
        /** All wingmen rally where I am. */
        RALLY_ON_ME,
        /** All wingmen defend the objective nearest me. */
        DEFEND_NEAREST_OBJECTIVE,
        /** All wingmen drop their orders. */
        CANCEL_ALL,
        /** Wingmen below the doctrine's hull or CR line retreat (50% hull if the doctrine has none). */
        RETREAT_DAMAGED,
        /** All wingmen cancel orders and attack. */
        FULL_ASSAULT,
        /** Wingmen's stance: steady, aggressive, cautious, officers' own, repeat. */
        CYCLE_STANCE,
        /**
         * Bring my next reserve ship in (design answer Q9). Not an order: the combat plugin handles it
         * with {@link JointDeployPicker} and {@code spawnFleetMember}, so {@link #build} refuses it.
         */
        DEPLOY_NEXT
    }

    public static final int ESCORT_COUNT = 3;
    public static final float DEFAULT_RETREAT_HULL = 0.5f;

    /**
     * @param pilotedKey     roster key of the ship the presser flies, or null (none yet)
     * @param targetKey      roster key of that ship's current target ({@code getShipTarget}), or null
     * @param objectives     objective positions as {x, y} pairs, in engine order
     * @param currentStance  the wingmen's current stance (blank = officers' own)
     */
    public record Context(JointSeat seat, JointRoster roster, String pilotedKey, String targetKey,
                          List<float[]> objectives, JointDoctrine doctrine, String currentStance) {
    }

    /** {@code order} is null when nothing can be sent; {@code message} says why, or what was sent. */
    public record Outcome(JointOrder order, String message) {
    }

    private JointWingman() {
    }

    public static Outcome build(Action action, Context ctx, long seq) {
        if (action == null || ctx == null || ctx.roster() == null || ctx.seat() == null) {
            return new Outcome(null, "No battle to command");
        }
        List<JointRoster.Entry> wingmen = ctx.roster().wingmenOf(ctx.seat());
        wingmen.removeIf(entry -> entry.key().equals(ctx.pilotedKey()) || entry.retreating());
        if (wingmen.isEmpty() && action != Action.CANCEL_ALL && action != Action.DEPLOY_NEXT) {
            return new Outcome(null, "No wingmen to command");
        }
        JointRoster.Entry me = ctx.pilotedKey() == null ? null : ctx.roster().get(ctx.pilotedKey());
        JointSeat seat = ctx.seat();
        switch (action) {
            case ESCORT_ME -> {
                if (me == null || !me.alive()) {
                    return new Outcome(null, "Fly a ship first");
                }
                List<JointRoster.Entry> nearest = new ArrayList<>(wingmen);
                nearest.sort(Comparator.comparingDouble(e -> e.distanceSquaredTo(me.x(), me.y())));
                List<String> picked = keys(nearest.subList(0, Math.min(ESCORT_COUNT, nearest.size())));
                String size = picked.size() >= 3 ? "HEAVY" : picked.size() == 2 ? "MEDIUM" : "LIGHT";
                return new Outcome(JointOrder.atShip(seq, seat, JointOrderType.ESCORT, picked, me.key(), size),
                        picked.size() + " escorting you");
            }
            case ENGAGE_MY_TARGET -> {
                JointRoster.Entry target = ctx.targetKey() == null ? null : ctx.roster().get(ctx.targetKey());
                if (target == null || !target.alive() || target.owner() != JointShipOwner.ENEMY) {
                    return new Outcome(null, "Target an enemy ship first");
                }
                return new Outcome(JointOrder.atShip(seq, seat, JointOrderType.ENGAGE, keys(wingmen), target.key(), ""),
                        "Wingmen engaging your target");
            }
            case RALLY_ON_ME -> {
                if (me == null || !me.alive()) {
                    return new Outcome(null, "Fly a ship first");
                }
                return new Outcome(JointOrder.atPoint(seq, seat, JointOrderType.RALLY, keys(wingmen), me.x(), me.y()),
                        "Wingmen rallying on you");
            }
            case DEFEND_NEAREST_OBJECTIVE -> {
                int index = nearestObjective(ctx.objectives(), me);
                if (index < 0) {
                    return new Outcome(null, "No objective on this map");
                }
                return new Outcome(JointOrder.atObjective(seq, seat, JointOrderType.DEFEND, keys(wingmen), index),
                        "Wingmen defending the nearest objective");
            }
            case CANCEL_ALL -> {
                if (wingmen.isEmpty()) {
                    return new Outcome(null, "No wingmen to command");
                }
                return new Outcome(JointOrder.untargeted(seq, seat, JointOrderType.CANCEL, keys(wingmen), ""),
                        "Wingmen back on their own judgement");
            }
            case RETREAT_DAMAGED -> {
                JointDoctrine doctrine = ctx.doctrine() == null ? JointDoctrine.NONE : ctx.doctrine();
                float hullLine = doctrine.retreatHullBelow() > 0f ? doctrine.retreatHullBelow() : DEFAULT_RETREAT_HULL;
                float crLine = doctrine.retreatCrBelow();
                List<String> hurt = new ArrayList<>();
                for (JointRoster.Entry entry : wingmen) {
                    if (entry.hullLevel() < hullLine || (crLine > 0f && entry.cr() < crLine)) {
                        hurt.add(entry.key());
                    }
                }
                if (hurt.isEmpty()) {
                    return new Outcome(null, "No wingman is badly damaged");
                }
                return new Outcome(JointOrder.untargeted(seq, seat, JointOrderType.RETREAT, hurt, ""),
                        hurt.size() + " damaged wingmen retreating");
            }
            case FULL_ASSAULT -> {
                return new Outcome(JointOrder.untargeted(seq, seat, JointOrderType.CANCEL, keys(wingmen), ""),
                        "Wingmen: all-out attack");
            }
            case CYCLE_STANCE -> {
                String next = JointDoctrine.nextStance(ctx.currentStance());
                return new Outcome(JointOrder.untargeted(seq, seat, JointOrderType.STANCE, keys(wingmen), next),
                        "Wingmen stance: " + (next.isEmpty() ? "officers' own" : next));
            }
            case DEPLOY_NEXT -> {
                return new Outcome(null, "Deploy is handled by the combat plugin");
            }
            default -> {
                return new Outcome(null, "Unknown command");
            }
        }
    }

    private static int nearestObjective(List<float[]> objectives, JointRoster.Entry me) {
        if (objectives == null || objectives.isEmpty()) {
            return -1;
        }
        float px = me == null ? 0f : me.x();
        float py = me == null ? 0f : me.y();
        int best = -1;
        float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < objectives.size(); i++) {
            float[] o = objectives.get(i);
            if (o == null || o.length < 2) {
                continue;
            }
            float d = (o[0] - px) * (o[0] - px) + (o[1] - py) * (o[1] - py);
            if (d < bestDist) {
                bestDist = d;
                best = i;
            }
        }
        return best;
    }

    private static List<String> keys(List<JointRoster.Entry> entries) {
        List<String> out = new ArrayList<>(entries.size());
        for (JointRoster.Entry entry : entries) {
            out.add(entry.key());
        }
        return out;
    }
}
