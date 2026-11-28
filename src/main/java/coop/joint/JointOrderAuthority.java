package coop.joint;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Decides, on the fighting machine, whether a joint order is allowed, and narrows it to the ships
 * that can take it. One instance per battle. Pure: no game types, fully unit-tested.
 *
 * <p>Orders with {@code seq <= 0} were issued on this machine (hotkeys) and cannot be replayed, so
 * they skip the duplicate check; remote orders carry positive seqs.
 *
 * <p>Checks, in order: joint command on, battle not over, not a replay (seq), rate limit, subjects
 * (exist, alive, not stations, owned per {@link JointCommandMode}, not human-piloted), target (kind,
 * side, bounds), command points. An accepted verdict has already spent its points; call
 * {@link #refund} if the engine then refuses the order.
 */
public final class JointOrderAuthority {

    private final JointCommandSettings settings;
    private final JointCommandPoints points;
    private final Map<JointSeat, Long> lastSeq = new EnumMap<>(JointSeat.class);
    private final Map<JointSeat, Deque<Float>> recent = new EnumMap<>(JointSeat.class);

    public JointOrderAuthority(JointCommandSettings settings, JointCommandPoints points) {
        this.settings = settings;
        this.points = points;
    }

    public JointCommandSettings settings() {
        return settings;
    }

    public JointCommandPoints points() {
        return points;
    }

    /**
     * @param now combat seconds including pause ({@code getTotalElapsedTime(true)}), so orders given
     *            while paused are still rate limited
     */
    public JointVerdict authorize(JointOrder order, JointRoster roster, JointBattlefield field, float now) {
        if (order == null || order.type() == null || order.issuer() == null) {
            return JointVerdict.reject(order, JointRejectReason.MALFORMED);
        }
        JointSeat seat = order.issuer();
        if (!settings.enabled()) {
            return JointVerdict.reject(order, JointRejectReason.DISABLED);
        }
        if (field != null && field.combatOver()) {
            return JointVerdict.reject(order, JointRejectReason.BATTLE_OVER);
        }
        if (seat != JointSeat.DOCTRINE) {
            Long last = lastSeq.get(seat);
            if (order.seq() > 0 && last != null && order.seq() <= last) {
                return JointVerdict.reject(order, JointRejectReason.DUPLICATE);
            }
            if (!underRateLimit(seat, now)) {
                return JointVerdict.reject(order, JointRejectReason.RATE_LIMITED);
            }
        }
        JointRoster ships = roster == null ? JointRoster.empty() : roster;

        JointRejectReason targetProblem = checkTarget(order, ships, field);
        if (targetProblem != JointRejectReason.NONE) {
            return remember(JointVerdict.reject(order, targetProblem), now);
        }

        List<String> subjects;
        if (order.type().fleetWide()) {
            subjects = new ArrayList<>();
            for (JointRoster.Entry entry : ships.commandableBy(seat, settings.mode())) {
                subjects.add(entry.key());
            }
            if (subjects.isEmpty() && order.type().shape() != JointOrderType.Shape.MARK) {
                return remember(JointVerdict.reject(order, JointRejectReason.NO_SUBJECTS), now);
            }
        } else {
            SubjectCheck check = checkSubjects(order, ships, seat);
            if (check.reason != JointRejectReason.NONE) {
                return remember(JointVerdict.reject(order, check.reason), now);
            }
            subjects = check.kept;
        }

        int cost = seat == JointSeat.DOCTRINE ? 0 : order.type().defaultCost();
        if (!points.trySpend(seat, cost)) {
            return remember(JointVerdict.reject(order, JointRejectReason.NO_COMMAND_POINTS), now);
        }
        return remember(JointVerdict.accept(order.withSubjects(subjects), points.metered() ? cost : 0), now);
    }

    /** Gives back an accepted verdict's points when the engine did not take the order. */
    public void refund(JointVerdict verdict) {
        if (verdict != null && verdict.accepted() && verdict.cost() > 0 && verdict.order() != null) {
            points.refund(verdict.order().issuer(), verdict.cost());
        }
    }

    private JointVerdict remember(JointVerdict verdict, float now) {
        JointOrder order = verdict.order();
        if (order != null && order.issuer() != null && order.issuer() != JointSeat.DOCTRINE) {
            if (order.seq() > 0) {
                lastSeq.merge(order.issuer(), order.seq(), Math::max);
            }
            recent.computeIfAbsent(order.issuer(), k -> new ArrayDeque<>()).addLast(now);
        }
        return verdict;
    }

    private boolean underRateLimit(JointSeat seat, float now) {
        Deque<Float> times = recent.computeIfAbsent(seat, k -> new ArrayDeque<>());
        while (!times.isEmpty() && now - times.peekFirst() >= 1f) {
            times.removeFirst();
        }
        return times.size() < settings.maxOrdersPerSecond();
    }

    private record SubjectCheck(JointRejectReason reason, List<String> kept) {
    }

    private SubjectCheck checkSubjects(JointOrder order, JointRoster roster, JointSeat seat) {
        Set<String> unique = new LinkedHashSet<>(order.subjects());
        unique.remove(order.targetKind() == JointTargetKind.SHIP ? order.targetRef() : null);
        if (unique.isEmpty()) {
            return new SubjectCheck(JointRejectReason.NO_SUBJECTS, List.of());
        }
        List<String> kept = new ArrayList<>();
        JointRejectReason firstProblem = JointRejectReason.NONE;
        boolean sawPiloted = false;
        for (String key : unique) {
            JointRoster.Entry entry = roster.get(key);
            JointRejectReason problem;
            if (entry == null) {
                problem = JointRejectReason.UNKNOWN_SHIP;
            } else if (!entry.alive()) {
                problem = JointRejectReason.SHIP_LOST;
            } else if (entry.station()) {
                problem = JointRejectReason.STATION;
            } else if (!settings.mode().canCommand(seat, entry.owner())) {
                problem = JointRejectReason.NOT_YOURS;
            } else if (entry.piloted()) {
                sawPiloted = true;
                continue;
            } else {
                kept.add(key);
                continue;
            }
            if (firstProblem == JointRejectReason.NONE) {
                firstProblem = problem;
            }
        }
        if (!kept.isEmpty()) {
            return new SubjectCheck(JointRejectReason.NONE, kept);
        }
        if (firstProblem != JointRejectReason.NONE) {
            return new SubjectCheck(firstProblem, List.of());
        }
        return new SubjectCheck(sawPiloted ? JointRejectReason.PILOTED_ONLY : JointRejectReason.NO_SUBJECTS,
                List.of());
    }

    private static JointRejectReason checkTarget(JointOrder order, JointRoster roster, JointBattlefield field) {
        JointOrderType type = order.type();
        JointTargetKind kind = order.targetKind();
        if (type.requiredTarget() == JointTargetKind.NONE) {
            return JointRejectReason.NONE;
        }
        if (!type.acceptsTarget(kind)) {
            return JointRejectReason.BAD_TARGET;
        }
        switch (kind) {
            case SHIP -> {
                JointRoster.Entry target = roster.get(order.targetRef());
                if (target == null) {
                    return JointRejectReason.UNKNOWN_SHIP;
                }
                if (!target.alive()) {
                    return JointRejectReason.SHIP_LOST;
                }
                boolean wantsEnemy = type != JointOrderType.ESCORT;
                if (wantsEnemy != (target.owner() == JointShipOwner.ENEMY)) {
                    return JointRejectReason.BAD_TARGET;
                }
                return JointRejectReason.NONE;
            }
            case OBJECTIVE -> {
                int index = order.objectiveIndex();
                int count = field == null ? 0 : field.objectiveCount();
                return index >= 0 && index < count ? JointRejectReason.NONE : JointRejectReason.BAD_TARGET;
            }
            case POINT -> {
                return field == null || field.contains(order.x(), order.y())
                        ? JointRejectReason.NONE : JointRejectReason.OUT_OF_BOUNDS;
            }
            default -> {
                return JointRejectReason.BAD_TARGET;
            }
        }
    }
}
