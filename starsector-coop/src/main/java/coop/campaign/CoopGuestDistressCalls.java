package coop.campaign;

import com.fs.starfarer.api.campaign.CampaignClockAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.intel.misc.DistressCallIntel;
import coop.ambient.CoopDistressBridge;
import coop.ambient.CoopDistressBridge.Call;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The guest's own random distress calls (#93), shown on the guest from the host's roll.
 *
 * <p><b>Why.</b> Vanilla's {@code NearbyEventsEvent.maybeSpawnDistressCall} rolls only around
 * {@code getPlayerFleet()}. The guest's copy cannot make a real call: its route manager is suppressed,
 * so the fleet behind a call never spawned there. The fork now suppresses the guest's roll and the
 * host rolls a second time around the guest's mirror, with the native body and the host's timers and
 * randomness. The host's {@code RouteManager} presence fork spawns the call's fleet when the guest comes
 * near, NPC replication shows it to the guest and {@code CoopFleetTalk} gives it its distress
 * conversation, whose outcome runs once on the host.
 *
 * <p><b>How.</b> The fork records the call in the host sector's memory
 * ({@link CoopDistressBridge#recordGuestCall}); the host's one-second warning poll reads that record and
 * {@code EXPEDITION_WARNING} carries it under {@code distressCalls}. The guest's five-second pass
 * {@link #apply applies} it: each call it has not seen yet becomes a vanilla {@code DistressCallIntel}
 * for the same system, and the call's id is remembered in the guest sector's memory so a resend, a
 * reconnect or a reload never shows it twice. A call older than {@link #SHOW_DAYS} when it first reaches
 * the guest is remembered but not shown: its fleet has given up waiting by then.
 */
public final class CoopGuestDistressCalls {
    /** Guest sector memory key: the ids of the calls already handled, joined by {@code ,}. */
    public static final String SEEN_KEY = "$coopGuestDistressSeen";
    /** A distress route waits 30 to 40 days at the jump point; older calls are not worth showing. */
    public static final float SHOW_DAYS = 30f;

    private CoopGuestDistressCalls() {
    }

    /** What the guest's game offers the reconcile. */
    public interface World {
        /** The ids already handled. */
        Set<String> seen();

        void setSeen(Set<String> ids);

        /** Days since the host's timestamp on this game's (shared) clock. */
        float ageDays(long timestamp);

        /** Shows vanilla's distress call for the system; false when the system is not in this game. */
        boolean show(String systemId);
    }

    /** One step of a reconcile. */
    public enum Step { SHOW, SKIP_OLD }

    public record Action(Step step, Call call) {
    }

    /**
     * The decision, pure: every call in {@code desired} that is not in {@code seen}, in the host's order,
     * to show or (too old) to skip.
     */
    public static List<Action> plan(List<Call> desired, Set<String> seen, java.util.function.LongToDoubleFunction age) {
        List<Action> out = new ArrayList<>();
        for (Call call : desired) {
            if (seen.contains(call.id())) continue;
            double days = age.applyAsDouble(call.timestamp());
            out.add(new Action(days > SHOW_DAYS ? Step.SKIP_OLD : Step.SHOW, call));
        }
        return out;
    }

    /**
     * Guest: brings the shown calls in line with the host's record. A call whose system is missing or
     * whose intel throws stays unseen and is tried again next pass. The remembered set is trimmed to the
     * host's record, which drops a call only after vanilla's intel would have ended.
     *
     * @return the number of calls shown
     */
    public static int apply(World world, String encoded) {
        List<Call> desired = CoopDistressBridge.decode(encoded);
        Set<String> before = world.seen();
        Set<String> seen = new LinkedHashSet<>(before);
        int shown = 0;
        for (Action action : plan(desired, seen, world::ageDays)) {
            if (action.step() == Step.SKIP_OLD) {
                seen.add(action.call().id());
                continue;
            }
            try {
                if (world.show(action.call().systemId())) {
                    seen.add(action.call().id());
                    shown++;
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopGuestDistressCalls.class,
                        "Failed to show a distress call from " + action.call().systemId(), ex);
            }
        }
        Set<String> live = new LinkedHashSet<>();
        for (Call call : desired) live.add(call.id());
        seen.retainAll(live);
        if (!seen.equals(before)) world.setSeen(seen);
        return shown;
    }

    static String encodeSeen(Set<String> ids) {
        return String.join(",", ids);
    }

    static Set<String> decodeSeen(Object raw) {
        Set<String> out = new LinkedHashSet<>();
        if (!(raw instanceof String s) || s.isEmpty()) return out;
        for (String id : s.split(",", -1)) {
            if (!id.isEmpty()) out.add(id);
        }
        return out;
    }

    /** The guest's live game. */
    public static final class SectorWorld implements World {
        private final SectorAPI sector;

        public SectorWorld(SectorAPI sector) {
            this.sector = Objects.requireNonNull(sector, "sector");
        }

        private MemoryAPI memory() {
            return sector.getMemoryWithoutUpdate();
        }

        @Override
        public Set<String> seen() {
            MemoryAPI memory = memory();
            return decodeSeen(memory == null ? null : memory.get(SEEN_KEY));
        }

        @Override
        public void setSeen(Set<String> ids) {
            MemoryAPI memory = memory();
            if (memory == null) return;
            if (ids.isEmpty()) memory.unset(SEEN_KEY);
            else memory.set(SEEN_KEY, encodeSeen(ids));
        }

        @Override
        public float ageDays(long timestamp) {
            CampaignClockAPI clock = sector.getClock();
            return clock == null ? 0f : clock.getElapsedDaysSince(timestamp);
        }

        @Override
        public boolean show(String systemId) {
            StarSystemAPI system = null;
            for (StarSystemAPI candidate : sector.getStarSystems()) {
                if (systemId.equals(candidate.getId())) {
                    system = candidate;
                    break;
                }
            }
            IntelManagerAPI intel = sector.getIntelManager();
            if (system == null || intel == null) return false;
            intel.addIntel(new DistressCallIntel(system));
            CoopLog.info(CoopGuestDistressCalls.class, "Coop showed the host's distress call from " + systemId);
            return true;
        }
    }
}
