package coop.combat;

import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Issue #51, host side ({@code coop.friendlyFleetsJoinGuestBattles}): holds the host's real fleets in
 * place while their mirrors fight in the guest's battle, so a fleet is never in two places at once and
 * cannot lose ships in a host fight that the guest's result would then not know about.
 *
 * <p>The guest names the friendly mirrors on its side in {@code BATTLE_BEGIN}'s optional
 * {@code allyFleetIds}. The hold starts then and ends exactly once, at the first of:
 * <ul>
 *   <li>the battle's {@code BATTLE_RESULT} was handled (its ally losses applied, or there were none);</li>
 *   <li>{@link #AFTER_END_CAP_MILLIS} after {@code BATTLE_END}: the result never came (lost link, a
 *       guest that sat in the salvage screen far longer than any real one). The guest's mirror freeze
 *       thaws on its own timeout, so the host's state is the truth again, as Phase 14 rules;</li>
 *   <li>{@link #TOTAL_CAP_MILLIS} after the start, whatever else happened;</li>
 *   <li>the session ending ({@link #releaseAll}).</li>
 * </ul>
 * A newer battle naming the same fleet takes it over; releasing the older battle then leaves it held.
 *
 * <p>The state machine is pure; what "hold" means for an engine fleet is the {@link Pinner}'s job.
 */
public final class CoopPartnerBattleAllyHold {

    static final long AFTER_END_CAP_MILLIS = 300_000L;
    static final long TOTAL_CAP_MILLIS = 1_800_000L;

    /** What holding a fleet means for the engine. Every call must be safe to repeat. */
    public interface Pinner {
        /** Records where the fleet is now and starts holding it there. */
        void capture(String coopFleetId);

        /** One frame of holding: put it back, keep it out of other battles. */
        void pin(String coopFleetId);

        /** Gives the fleet back to its AI, undoing only what {@link #capture}/{@link #pin} did. */
        void release(String coopFleetId);
    }

    private static final class Held {
        final List<String> ids;
        final long startedAtMillis;
        long endedAtMillis = -1L;

        Held(List<String> ids, long startedAtMillis) {
            this.ids = ids;
            this.startedAtMillis = startedAtMillis;
        }
    }

    private final Pinner pinner;
    private final Map<String, Held> byBattle = new LinkedHashMap<>();
    /** coopFleetId -> the battle currently holding it. */
    private final Map<String, String> ownerOf = new LinkedHashMap<>();

    public CoopPartnerBattleAllyHold(Pinner pinner) {
        this.pinner = Objects.requireNonNull(pinner, "pinner");
    }

    /** {@code BATTLE_BEGIN} with allies. A repeat of the same battle id is ignored. */
    public void begin(String battleId, List<String> allyFleetIds, long nowMillis) {
        if (battleId == null || battleId.isEmpty() || allyFleetIds == null || byBattle.containsKey(battleId)) {
            return;
        }
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (String id : allyFleetIds) {
            if (id != null && !id.isEmpty()) {
                ids.add(id);
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        byBattle.put(battleId, new Held(List.copyOf(ids), nowMillis));
        for (String id : ids) {
            boolean alreadyHeld = ownerOf.containsKey(id);
            ownerOf.put(id, battleId);
            if (!alreadyHeld) {
                pinner.capture(id);
            }
        }
        CoopLog.info(CoopPartnerBattleAllyHold.class, "Coop holding " + ids.size() + " host fleet(s)"
                + " in place for the partner's battle battleId=" + battleId + " fleets=" + ids);
    }

    /** {@code BATTLE_END}: starts the after-end cap. */
    public void noteEnded(String battleId, long nowMillis) {
        Held held = battleId == null ? null : byBattle.get(battleId);
        if (held != null && held.endedAtMillis < 0) {
            held.endedAtMillis = nowMillis;
        }
    }

    /** The battle's result was handled. Returns the fleets given back. */
    public List<String> release(String battleId, String reason) {
        Held held = battleId == null ? null : byBattle.remove(battleId);
        if (held == null) {
            return List.of();
        }
        List<String> released = new ArrayList<>();
        for (String id : held.ids) {
            if (battleId.equals(ownerOf.get(id))) {
                ownerOf.remove(id);
                pinner.release(id);
                released.add(id);
            }
        }
        CoopLog.info(CoopPartnerBattleAllyHold.class, "Coop released " + released.size()
                + " held host fleet(s) battleId=" + battleId + " (" + reason + ")");
        return released;
    }

    /** One frame: expire capped holds, then pin every fleet still held. */
    public void tick(long nowMillis) {
        if (byBattle.isEmpty()) {
            return;
        }
        for (String battleId : new ArrayList<>(byBattle.keySet())) {
            Held held = byBattle.get(battleId);
            if (nowMillis - held.startedAtMillis >= TOTAL_CAP_MILLIS) {
                release(battleId, "total cap");
            } else if (held.endedAtMillis >= 0 && nowMillis - held.endedAtMillis >= AFTER_END_CAP_MILLIS) {
                release(battleId, "no result after the battle ended");
            }
        }
        for (String id : ownerOf.keySet()) {
            pinner.pin(id);
        }
    }

    /** Session end: every fleet goes back to its AI. */
    public void releaseAll(String reason) {
        for (String battleId : new ArrayList<>(byBattle.keySet())) {
            release(battleId, reason);
        }
    }

    public Set<String> heldIds() {
        return new LinkedHashSet<>(ownerOf.keySet());
    }

    public boolean holds(String battleId) {
        return byBattle.containsKey(battleId);
    }
}
