package coop.missions;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Archon track, shared missions: the partner's half. Turns the set the other game sent into this
 * game's {@link CoopSharedMissionIntel} entries, and makes the owner's mission targets look here the
 * way the owner's mission made them look there.
 *
 * <p>The reconcile is {@code CoopBountySync}'s: the inbound set is the whole truth, applied by add,
 * update and remove, and applying the same set twice plans nothing. Unlike the bounties it runs on
 * both games, because each player's game holds its own missions and sends them.
 */
public final class CoopSharedMissionSync {

    /** How often a side reads its own missions. */
    public static final long POLL_INTERVAL_MILLIS = 2000L;
    /** How often the partner's entries are reconciled and their staleness timers refreshed. */
    public static final long RECONCILE_INTERVAL_MILLIS = 3000L;
    /** How often the owner's target flags are re-applied to the mirrors in this player's location. */
    public static final long STYLE_INTERVAL_MILLIS = 1000L;

    /** Marks a mirror this class made hostile, so it is only ever undone where it was done. */
    static final String STYLED_HOSTILE = "$coopMissionHostile";
    static final String STYLED_LOW_REP = "$coopMissionLowRep";

    private CoopSharedMissionSync() {
    }

    // ---- Reconcile -----------------------------------------------------------------------------

    public enum ActionType { REMOVE, UPDATE, ADD }

    public record Action(ActionType type, CoopSharedMission record) {
        public Action {
            type = Objects.requireNonNull(type, "type");
            record = Objects.requireNonNull(record, "record");
        }
    }

    /** Removes first, then updates, then adds; duplicates collapse last-wins. */
    public static List<Action> plan(Collection<CoopSharedMission> desired, Collection<CoopSharedMission> local) {
        Map<String, CoopSharedMission> want = byId(desired);
        Map<String, CoopSharedMission> have = byId(local);
        List<Action> plan = new ArrayList<>();
        for (Map.Entry<String, CoopSharedMission> entry : have.entrySet()) {
            if (!want.containsKey(entry.getKey())) {
                plan.add(new Action(ActionType.REMOVE, entry.getValue()));
            }
        }
        List<Action> adds = new ArrayList<>();
        for (Map.Entry<String, CoopSharedMission> entry : want.entrySet()) {
            CoopSharedMission mine = have.get(entry.getKey());
            if (mine == null) {
                adds.add(new Action(ActionType.ADD, entry.getValue()));
            } else if (!mine.equals(entry.getValue())) {
                plan.add(new Action(ActionType.UPDATE, entry.getValue()));
            }
        }
        plan.addAll(adds);
        return plan;
    }

    private static Map<String, CoopSharedMission> byId(Collection<CoopSharedMission> records) {
        Map<String, CoopSharedMission> byId = new LinkedHashMap<>();
        if (records != null) {
            for (CoopSharedMission record : records) {
                if (record != null) {
                    byId.put(record.id(), record);
                }
            }
        }
        return byId;
    }

    public record Summary(int added, int updated, int removed) {
        public boolean isNoOp() {
            return added == 0 && updated == 0 && removed == 0;
        }

        @Override
        public String toString() {
            return "added=" + added + " updated=" + updated + " removed=" + removed;
        }
    }

    /** This game's entries for the partner's missions, behind a seam so {@link #apply} is pure. */
    public interface MissionWorld {
        List<CoopSharedMission> localMissions();

        void add(CoopSharedMission record);

        void update(CoopSharedMission record);

        void remove(CoopSharedMission record);

        void touchAll();
    }

    public static Summary apply(MissionWorld world, Collection<CoopSharedMission> desired) {
        Objects.requireNonNull(world, "world");
        int added = 0;
        int updated = 0;
        int removed = 0;
        for (Action action : plan(desired, world.localMissions())) {
            switch (action.type()) {
                case REMOVE -> {
                    world.remove(action.record());
                    removed++;
                }
                case UPDATE -> {
                    world.update(action.record());
                    updated++;
                }
                case ADD -> {
                    world.add(action.record());
                    added++;
                }
            }
        }
        world.touchAll();
        return new Summary(added, updated, removed);
    }

    /**
     * The partner's entries in this game's intel manager, read fresh on every call. One world holds
     * the partner's missions, another its shared intel ({@link CoopSharedMission.Kind#INTEL}); each
     * sees only its own kind, so reconciling one set never removes the other's entries.
     */
    public static final class SectorMissionWorld implements MissionWorld {
        private final IntelManagerAPI intel;
        private final String localPlayerId;
        private final boolean localIsHost;
        private final boolean intelEntries;
        private final java.util.function.LongToDoubleFunction elapsedDaysSince;

        public SectorMissionWorld(IntelManagerAPI intel, String localPlayerId, boolean localIsHost) {
            this(intel, localPlayerId, localIsHost, false, null);
        }

        /**
         * @param intelEntries true for the shared-intel world
         * @param elapsedDaysSince this game's clock: in-game days since an owner timestamp (the two
         *                         clocks are the shared clock), or null when unknown; for which
         *                         arrivals are news
         */
        public SectorMissionWorld(IntelManagerAPI intel, String localPlayerId, boolean localIsHost,
                                  boolean intelEntries, java.util.function.LongToDoubleFunction elapsedDaysSince) {
            this.intel = Objects.requireNonNull(intel, "intel");
            this.localPlayerId = localPlayerId == null ? "" : localPlayerId;
            this.localIsHost = localIsHost;
            this.intelEntries = intelEntries;
            this.elapsedDaysSince = elapsedDaysSince;
        }

        private List<CoopSharedMissionIntel> everyKind() {
            List<CoopSharedMissionIntel> found = new ArrayList<>();
            List<IntelInfoPlugin> items = intel.getIntel(CoopSharedMissionIntel.class);
            if (items == null) {
                return found;
            }
            for (IntelInfoPlugin item : items) {
                if (item instanceof CoopSharedMissionIntel entry && !entry.isEnded()) {
                    found.add(entry);
                }
            }
            return found;
        }

        private List<CoopSharedMissionIntel> all() {
            List<CoopSharedMissionIntel> found = new ArrayList<>();
            for (CoopSharedMissionIntel entry : everyKind()) {
                if ((entry.record().kind() == CoopSharedMission.Kind.INTEL) == intelEntries) {
                    found.add(entry);
                }
            }
            return found;
        }

        private List<CoopSharedMissionIntel> live() {
            List<CoopSharedMissionIntel> found = new ArrayList<>();
            for (CoopSharedMissionIntel entry : all()) {
                if (!entry.isEnding()) {
                    found.add(entry);
                }
            }
            return found;
        }

        @Override
        public List<CoopSharedMission> localMissions() {
            List<CoopSharedMission> records = new ArrayList<>();
            for (CoopSharedMissionIntel entry : live()) {
                records.add(entry.record());
            }
            return records;
        }

        @Override
        public void add(CoopSharedMission record) {
            // An entry for the same mission still fading from an earlier removal goes first.
            for (CoopSharedMissionIntel entry : all()) {
                if (entry.isEnding() && entry.missionId().equals(record.id())) {
                    entry.endImmediately();
                    intel.removeIntel(entry);
                }
            }
            // A new partner mission is news, the same notification vanilla gives an accepted one; one
            // that is already over when it first arrives (a reconnect) is not. Shared intel is news
            // only when its owner saw it within the last day, so a session start does not pop one
            // line per old report.
            boolean quiet = intelEntries
                    ? !CoopIntelShareRules.announcesOnAdd(record.isActive(), daysSince(record.acceptedAt()))
                    : !record.isActive();
            intel.addIntel(new CoopSharedMissionIntel(record, localPlayerId, localIsHost), quiet);
        }

        @Override
        public void update(CoopSharedMission record) {
            for (CoopSharedMissionIntel entry : live()) {
                if (entry.missionId().equals(record.id())) {
                    entry.update(record);
                }
            }
        }

        @Override
        public void remove(CoopSharedMission record) {
            for (CoopSharedMissionIntel entry : live()) {
                if (entry.missionId().equals(record.id())) {
                    if (intelEntries) {
                        // The owner's entry went, or this game now holds its own copy: the partner's
                        // goes without a notice, as an ended vanilla entry leaves the list.
                        entry.endImmediately();
                        intel.removeIntel(entry);
                    } else {
                        entry.markGone();
                    }
                }
            }
        }

        private float daysSince(long ownerVisibleAt) {
            if (elapsedDaysSince == null || ownerVisibleAt <= 0L) {
                return -1f;
            }
            try {
                return (float) elapsedDaysSince.applyAsDouble(ownerVisibleAt);
            } catch (RuntimeException | LinkageError ex) {
                return -1f;
            }
        }

        @Override
        public void touchAll() {
            for (CoopSharedMissionIntel entry : live()) {
                entry.touch();
            }
        }

        /** Session teardown: no partner mission or intel copy, of either kind, survives into a solo load. */
        public int clearAll() {
            int cleared = 0;
            for (CoopSharedMissionIntel entry : everyKind()) {
                entry.endImmediately();
                intel.removeIntel(entry);
                cleared++;
            }
            return cleared;
        }
    }

    // ---- The owner's targets, as the owner's mission made them --------------------------------

    /** What the partner's game does to the mirrors of one side's live mission targets. */
    public record TargetStyle(Set<String> hostile, Set<String> lowRep, Set<String> locked) {
        public static final TargetStyle NONE = new TargetStyle(Set.of(), Set.of(), Set.of());

        public boolean isEmpty() {
            return hostile.isEmpty() && lowRep.isEmpty() && locked.isEmpty();
        }
    }

    /** The flags of every live mission in the set; an ended mission's fleet is left alone. */
    public static TargetStyle styleOf(Collection<CoopSharedMission> missions) {
        Set<String> hostile = new LinkedHashSet<>();
        Set<String> lowRep = new LinkedHashSet<>();
        Set<String> locked = new LinkedHashSet<>();
        if (missions != null) {
            for (CoopSharedMission m : missions) {
                if (m == null || !m.isActive()) {
                    continue;
                }
                hostile.addAll(m.hostileFleetIds());
                lowRep.addAll(m.lowRepFleetIds());
                locked.addAll(m.lockedFleetIds());
            }
        }
        return new TargetStyle(Set.copyOf(hostile), Set.copyOf(lowRep), Set.copyOf(locked));
    }

    /**
     * Puts vanilla's {@code $cfai_makeHostile} and {@code $lowRepImpact} on the mirrors in this
     * player's location whose owner fleet carries them, and takes off what this class put on a mirror
     * whose mission has ended. A mirror carries none of the owner fleet's memory, so without this the
     * partner's copy of a mission target reads neutral and cannot be attacked, and attacking it would
     * cost the full standing. Returns how many mirrors changed.
     */
    public static int styleTargets(LocationAPI here, TargetStyle style) {
        if (here == null || style == null) {
            return 0;
        }
        List<CampaignFleetAPI> fleets;
        try {
            fleets = here.getFleets();
        } catch (RuntimeException | LinkageError ex) {
            return 0;
        }
        if (fleets == null) {
            return 0;
        }
        int changed = 0;
        for (CampaignFleetAPI fleet : fleets) {
            try {
                String id = CoopSharedMissionIntel.mirrorId(fleet);
                if (id.isEmpty()) {
                    continue;
                }
                MemoryAPI memory = fleet.getMemoryWithoutUpdate();
                if (memory == null) {
                    continue;
                }
                if (apply(memory, MemFlags.MEMORY_KEY_MAKE_HOSTILE, STYLED_HOSTILE, style.hostile().contains(id))) {
                    changed++;
                }
                if (apply(memory, MemFlags.MEMORY_KEY_LOW_REP_IMPACT, STYLED_LOW_REP, style.lowRep().contains(id))) {
                    changed++;
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopSharedMissionSync.class, "Coop could not style a shared mission target", ex);
            }
        }
        return changed;
    }

    /** Sets or clears one vanilla flag on a mirror; only ever clears a flag this class set. */
    static boolean apply(MemoryAPI memory, String flag, String marker, boolean wanted) {
        boolean styled = memory.getBoolean(marker);
        if (wanted) {
            if (styled && memory.getBoolean(flag)) {
                return false;
            }
            memory.set(flag, true);
            memory.set(marker, true);
            return true;
        }
        if (!styled) {
            return false;
        }
        memory.unset(flag);
        memory.unset(marker);
        return true;
    }
}
