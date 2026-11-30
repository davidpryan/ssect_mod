package coop.combat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Issue #6: every ship of one battle, as the fighting machine has seen it, so the partner's
 * {@code BATTLE_STATUS} counts the whole battle and not just what is on the map this moment.
 *
 * <p>A ship that leaves {@code engine.getShips()} (it retreated off the map, or the engine removed
 * its wreck or blew it up with no hulk) stays in every later snapshot with its last state, or
 * {@link CoopBattleStatus.ShipState#RETREATED} when it was last seen retreating. The kill feed is
 * the same set difference it always was, with "retreated" for those instead of "destroyed".
 *
 * <p>Hull pieces and station modules never reach this class: the capture skips them, because one
 * destroyed ship can break into several pieces and a station is one ship with many modules.
 *
 * <p>Pure: one instance per battle on the fighting machine, cleared when the next one begins.
 */
public final class CoopBattleRoster {

    /** One ship in this capture: its record and whether it is retreating right now. */
    public record Seen(CoopBattleStatus.ShipRecord record, boolean retreating) {
    }

    private final Map<String, CoopBattleStatus.ShipRecord> lastRecord = new LinkedHashMap<>();
    private final Set<String> lastRetreating = new LinkedHashSet<>();
    private final Set<String> present = new LinkedHashSet<>();
    private final Map<String, CoopBattleStatus.ShipRecord> departed = new LinkedHashMap<>();
    private final int capacity;

    /** @param capacity the most ships one snapshot carries (present first, then departed) */
    public CoopBattleRoster(int capacity) {
        this.capacity = Math.max(1, capacity);
    }

    /** Forgets the battle; the next capture starts a new one. */
    public void clear() {
        lastRecord.clear();
        lastRetreating.clear();
        present.clear();
        departed.clear();
    }

    /**
     * Takes one capture and returns the snapshot's ship list: the ships on the map in capture order,
     * then every ship that left earlier in the battle. Kill-feed lines for the ships that left since
     * the previous capture go into {@code feedOut}.
     */
    public List<CoopBattleStatus.ShipRecord> capture(List<Seen> seen, List<String> feedOut) {
        Map<String, Seen> now = new LinkedHashMap<>();
        if (seen != null) {
            for (Seen s : seen) {
                if (s != null && s.record() != null && !now.containsKey(s.record().shipId())) {
                    now.put(s.record().shipId(), s);
                }
            }
        }
        for (String id : present) {
            if (now.containsKey(id)) {
                continue;
            }
            CoopBattleStatus.ShipRecord last = lastRecord.get(id);
            if (last == null) {
                continue;
            }
            boolean retreated = lastRetreating.contains(id) && last.state() == CoopBattleStatus.ShipState.ALIVE;
            CoopBattleStatus.ShipState state = retreated ? CoopBattleStatus.ShipState.RETREATED
                    : last.state() == CoopBattleStatus.ShipState.ALIVE ? CoopBattleStatus.ShipState.DESTROYED
                    : last.state();
            departed.put(id, withState(last, state));
            if (feedOut != null) {
                feedOut.add(feedName(last) + (retreated ? " retreated" : " destroyed"));
            }
        }
        present.clear();
        lastRetreating.clear();
        List<CoopBattleStatus.ShipRecord> out = new ArrayList<>();
        for (Seen s : now.values()) {
            String id = s.record().shipId();
            departed.remove(id); // back on the map (a ship can re-enter after a retreat order is lifted)
            present.add(id);
            lastRecord.put(id, s.record());
            if (s.retreating()) {
                lastRetreating.add(id);
            }
            if (out.size() < capacity) {
                out.add(s.record());
            }
        }
        for (CoopBattleStatus.ShipRecord gone : departed.values()) {
            if (out.size() >= capacity) {
                break;
            }
            out.add(gone);
        }
        return out;
    }

    private static CoopBattleStatus.ShipRecord withState(CoopBattleStatus.ShipRecord r, CoopBattleStatus.ShipState state) {
        float hull = state == CoopBattleStatus.ShipState.DESTROYED ? 0f : r.hullFraction();
        return new CoopBattleStatus.ShipRecord(r.shipId(), r.hullId(), r.name(), r.enemy(), hull, 0f, state);
    }

    private static String feedName(CoopBattleStatus.ShipRecord r) {
        return (r.enemy() ? "Enemy " : "") + r.name();
    }

    /**
     * The end banner's tally of one side: "3 of 5 ships standing, 1 lost, 1 retreated", or "" for no
     * ships. Lost is destroyed or disabled; a side with none lost or retreated reads as before.
     */
    public static String summary(List<CoopBattleStatus.ShipRecord> side) {
        if (side == null || side.isEmpty()) {
            return "";
        }
        int alive = 0;
        int lost = 0;
        int retreated = 0;
        for (CoopBattleStatus.ShipRecord ship : side) {
            switch (ship.state()) {
                case ALIVE -> alive++;
                case RETREATED -> retreated++;
                default -> lost++;
            }
        }
        StringBuilder out = new StringBuilder();
        out.append(alive).append(" of ").append(side.size()).append(side.size() == 1 ? " ship" : " ships")
                .append(" standing");
        if (lost > 0) {
            out.append(", ").append(lost).append(" lost");
        }
        if (retreated > 0) {
            out.append(", ").append(retreated).append(" retreated");
        }
        return out.toString();
    }
}
