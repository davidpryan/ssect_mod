package coop.campaign;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Guest half of the faction relation changes the guest's own game makes (Archon track, host policy
 * {@code coop.guestFactionActions}). Pure: it reads the guest's relations through {@link Relations}
 * and returns what to send.
 *
 * <p><b>The problem.</b> The host owns NPC faction relations: it diffs every pair on its economy tick
 * and sends {@code FACTION_REL_DELTA}, which the guest sets. A relation the guest's own game changes
 * (a Nexerelin agent lowering two factions' relations, a peace the guest brokered, a mod quest's
 * outcome) reached nobody, and the host's next value for that pair overwrote it.
 *
 * <p><b>The rule.</b> The watcher remembers, per NPC pair, the last value the host gave or the guest
 * reported. A scan finds every pair the guest's game moved away from that and reports the
 * <em>difference</em>, on {@code GUEST_REP_DELTA} as target type {@code FACTION_PAIR}. The host folds
 * the difference into its own value (clamped), applies it and sends the result back as an ordinary
 * {@code FACTION_REL_DELTA}, so both games end on the host's number, exactly as the guest's player
 * reputation already does. Sending a difference rather than a value is what makes a host change and
 * a guest change to the same pair in the same moment add up instead of one erasing the other.
 *
 * <ul>
 *   <li>The first scan of a session only records: what the games disagreed on before is not news.</li>
 *   <li>A value the host sends is recorded, so it is never echoed back.</li>
 *   <li>If the guest moved a pair and the host's value for it lands before the next scan, the guest's
 *       move is reported first ({@link #noteHost}), so it is not lost under the host's value.</li>
 *   <li>Pairs with the player's faction are not watched: they ride the player-reputation path.</li>
 * </ul>
 */
public final class CoopGuestRelationWatcher {

    /** Host policy key; see {@code CoopOptionsRegistry.GUEST_FACTION_ACTIONS}. */
    public static final String KEY = "coop.guestFactionActions";
    /** How often the guest looks for changes its own game made. */
    static final long SCAN_INTERVAL_MILLIS = 2000L;
    /** Smaller moves are float noise, not a change. */
    static final float EPSILON = 0.0001f;
    /** The widest legitimate move: from -1 to 1. Anything larger is refused by the host. */
    static final float MAX_DELTA = 2f;

    /** One move the guest's game made to an NPC pair. */
    public record Change(String factionA, String factionB, float delta) {
        /** The {@code targetId} on the wire: the order-independent pair key. */
        public String targetId() {
            return CoopFactionRelations.pairKey(factionA, factionB);
        }
    }

    /** The guest's NPC factions (the player's own faction left out) and their relations. */
    public interface Relations {
        List<String> npcFactionIds();

        float relationship(String factionA, String factionB);
    }

    private final Map<String, Float> known = new HashMap<>();
    private boolean seeded;
    private long lastScanAtMillis = Long.MIN_VALUE;

    /** Whether a scan is due. The first call of a session always is. */
    public boolean shouldScan(long nowMillis) {
        return lastScanAtMillis == Long.MIN_VALUE || nowMillis < lastScanAtMillis
                || nowMillis - lastScanAtMillis >= SCAN_INTERVAL_MILLIS;
    }

    /** Every NPC pair the guest's game moved since the host's or the guest's last word on it. */
    public List<Change> scan(Relations relations, long nowMillis) {
        lastScanAtMillis = nowMillis;
        List<Change> changes = new ArrayList<>();
        if (relations == null) {
            return changes;
        }
        List<String> ids = relations.npcFactionIds();
        if (ids == null) {
            return changes;
        }
        for (int i = 0; i < ids.size(); i++) {
            String a = ids.get(i);
            if (a == null || a.isBlank()) {
                continue;
            }
            for (int j = i + 1; j < ids.size(); j++) {
                String b = ids.get(j);
                if (b == null || b.isBlank() || a.equals(b)) {
                    continue;
                }
                float value = relations.relationship(a, b);
                if (!Float.isFinite(value)) {
                    continue;
                }
                String key = CoopFactionRelations.pairKey(a, b);
                Float last = known.put(key, value);
                if (!seeded || last == null) {
                    // First scan, or a faction that appeared since: a baseline, not a change.
                    continue;
                }
                float delta = value - last;
                if (Math.abs(delta) > EPSILON) {
                    changes.add(new Change(a, b, delta));
                }
            }
        }
        seeded = true;
        return changes;
    }

    /**
     * Guest: the host set this pair to {@code hostValue}. Records it, and returns the guest's own
     * move on the pair that no scan has reported yet ({@code engineValueBefore} is the guest's value
     * just before the host's lands), or null.
     */
    public Change noteHost(String factionA, String factionB, float hostValue, float engineValueBefore) {
        if (factionA == null || factionB == null || factionA.isBlank() || factionB.isBlank()) {
            return null;
        }
        String key = CoopFactionRelations.pairKey(factionA, factionB);
        Float last = known.put(key, hostValue);
        if (!seeded || last == null || !Float.isFinite(engineValueBefore)) {
            return null;
        }
        float pending = engineValueBefore - last;
        return Math.abs(pending) > EPSILON ? new Change(factionA, factionB, pending) : null;
    }

    public boolean seeded() {
        return seeded;
    }

    /** Session edge, or the policy turned off: the next scan records a fresh baseline. */
    public void reset() {
        known.clear();
        seeded = false;
        lastScanAtMillis = Long.MIN_VALUE;
    }

    // ---- Host checks -------------------------------------------------------------------------

    /** The two faction ids in a {@code FACTION_PAIR} target, or null when it is not a valid pair. */
    public static String[] parsePair(String targetId) {
        if (targetId == null) {
            return null;
        }
        int bar = targetId.indexOf('|');
        if (bar <= 0 || bar != targetId.lastIndexOf('|') || bar == targetId.length() - 1) {
            return null;
        }
        String a = targetId.substring(0, bar).trim();
        String b = targetId.substring(bar + 1).trim();
        if (a.isEmpty() || b.isEmpty() || a.equals(b)) {
            return null;
        }
        return new String[] {a, b};
    }

    /**
     * Host: whether to fold a guest's move in. Both factions must exist on the host, neither may be the
     * player's faction (that is player reputation, on its own path), and the move must be a real
     * relation change, not noise or garbage.
     */
    public static boolean acceptable(String factionA, String factionB, boolean bothExist,
                                     String playerFactionId, float delta) {
        if (factionA == null || factionB == null || factionA.equals(factionB) || !bothExist) {
            return false;
        }
        if (playerFactionId != null && (playerFactionId.equals(factionA) || playerFactionId.equals(factionB))) {
            return false;
        }
        return Float.isFinite(delta) && Math.abs(delta) > EPSILON && Math.abs(delta) <= MAX_DELTA;
    }
}
