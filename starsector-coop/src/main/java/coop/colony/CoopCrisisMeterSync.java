package coop.colony;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.EventFactor;
import com.fs.starfarer.api.impl.campaign.intel.events.HostileActivityEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.HostileActivityFactor;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Archon track ({@code coop.sharedCrisisMeter}): reads the host's colony crisis meter into a
 * {@link CoopCrisisMeter} and keeps the guest's one read-only page ({@link CoopCrisisMeterIntel}) in
 * step with the last one received.
 *
 * <p><b>Host read.</b> Only getters: progress, the maximum, the month's change, the stages, the factor
 * table and the hardest-hit systems, the same things vanilla's page shows. The read happens on a slow
 * tick ({@link #HOST_POLL_INTERVAL_MILLIS}); the meter itself only moves on economy ticks.
 *
 * <p><b>Guest page.</b> One entry at most. {@link #apply} is the pure decision (show, update, clear)
 * over the {@link MeterWorld} seam, so it is unit-tested; {@link SectorMeterWorld} is the engine half.
 */
public final class CoopCrisisMeterSync {

    private CoopCrisisMeterSync() {
    }

    /** Host read cadence. Slower than the warnings' 1 s: the meter only moves on economy ticks. */
    public static final long HOST_POLL_INTERVAL_MILLIS = 5_000L;

    // ---- Host read ---------------------------------------------------------------------------------

    /**
     * The host's meter as a blob: {@code ""} when there is none (no colonies yet), {@code null} when it
     * could not be read this time, which the caller treats as "keep what was sent last".
     */
    public static String captureHostBlob() {
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null) {
                return null;
            }
            HostileActivityEventIntel intel = HostileActivityEventIntel.get();
            if (intel == null || intel.isEnding() || intel.isEnded()) {
                return "";
            }
            return capture(intel).encode();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCrisisMeterSync.class, "Coop crisis meter: could not read the host's meter", ex);
            return null;
        }
    }

    private static CoopCrisisMeter capture(HostileActivityEventIntel intel) {
        List<CoopCrisisMeter.Stage> stages = new ArrayList<>();
        List<BaseEventIntel.EventStageData> stageData = intel.getStages();
        if (stageData != null) {
            for (BaseEventIntel.EventStageData stage : stageData) {
                if (stage == null || stage.id == null) {
                    continue;
                }
                stages.add(new CoopCrisisMeter.Stage(String.valueOf(stage.id), stage.progress,
                        stage.wasEverReached, rolledThreat(stage)));
            }
        }
        List<CoopCrisisMeter.Factor> factors = new ArrayList<>();
        List<EventFactor> factorList = intel.getFactors();
        if (factorList != null) {
            for (EventFactor factor : factorList) {
                CoopCrisisMeter.Factor read = readFactor(intel, factor);
                if (read != null) {
                    factors.add(read);
                }
            }
        }
        return new CoopCrisisMeter(intel.getProgress(), intel.getMaxProgress(), intel.getMonthlyProgress(),
                stages, factors, systems(intel));
    }

    /** The threat a randomized stage rolled (vanilla names it on its own page), else "". */
    private static String rolledThreat(BaseEventIntel.EventStageData stage) {
        try {
            if (stage.rollData instanceof HostileActivityEventIntel.HAERandomEventData data
                    && data.factor != null) {
                String name = data.factor.getNameForThreatList(true);
                return name == null ? "" : name;
            }
        } catch (RuntimeException | LinkageError ex) {
            // A mod's factor that cannot name itself: the stage still shows, without a threat.
        }
        return "";
    }

    private static CoopCrisisMeter.Factor readFactor(HostileActivityEventIntel intel, EventFactor factor) {
        if (factor == null) {
            return null;
        }
        try {
            if (factor.isExpired() || !factor.shouldShow(intel)) {
                return null;
            }
            String desc = factor.getDesc(intel);
            if (desc == null || desc.isBlank()) {
                return null;
            }
            return new CoopCrisisMeter.Factor(desc, factor.getProgress(intel), factor.isOneTime());
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    /** The hardest-hit systems, most dangerous first, as vanilla's own table lists them. */
    private static List<CoopCrisisMeter.SystemDanger> systems(HostileActivityEventIntel intel) {
        List<CoopCrisisMeter.SystemDanger> out = new ArrayList<>();
        try {
            List<HostileActivityEventIntel.HAEStarSystemDangerData> data = intel.computePlayerSystemDangerData();
            if (data == null) {
                return out;
            }
            List<HostileActivityEventIntel.HAEStarSystemDangerData> sorted = new ArrayList<>(data);
            sorted.removeIf(d -> d == null || d.system == null);
            sorted.sort((a, b) -> Float.compare(b.sortMag, a.sortMag));
            for (HostileActivityEventIntel.HAEStarSystemDangerData system : sorted) {
                if (out.size() >= CoopCrisisMeter.MAX_SYSTEMS) {
                    break;
                }
                out.add(new CoopCrisisMeter.SystemDanger(systemName(system.system),
                        intel.getDangerString(system.maxMag), threats(system)));
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCrisisMeterSync.class, "Coop crisis meter: could not read the system dangers", ex);
        }
        return out;
    }

    private static String systemName(StarSystemAPI system) {
        String name = system.getBaseName();
        return name == null || name.isBlank() ? String.valueOf(system.getName()) : name;
    }

    /** The three strongest threats in a system, by name, strongest first. */
    private static String threats(HostileActivityEventIntel.HAEStarSystemDangerData system) {
        if (system.factorData == null) {
            return "";
        }
        List<HostileActivityEventIntel.HAEFactorDangerData> sorted = new ArrayList<>(system.factorData);
        sorted.removeIf(d -> d == null || d.factor == null || d.mag <= 0f);
        sorted.sort((a, b) -> Float.compare(b.mag, a.mag));
        List<String> names = new ArrayList<>();
        for (HostileActivityEventIntel.HAEFactorDangerData data : sorted) {
            if (names.size() >= 3) {
                break;
            }
            try {
                HostileActivityFactor factor = data.factor;
                String name = factor.getNameForThreatList(true);
                if (name != null && !name.isBlank() && !names.contains(name)) {
                    names.add(name);
                }
            } catch (RuntimeException | LinkageError ex) {
                // Skip a threat that cannot name itself.
            }
        }
        return String.join(", ", names);
    }

    // ---- Guest page --------------------------------------------------------------------------------

    /** What one guest pass did to the page. */
    public enum Action { NONE, SHOW, UPDATE, CLEAR }

    /** The guest's page, as the decision sees it. {@link SectorMeterWorld} is the engine half. */
    public interface MeterWorld {
        /** The blob the page shows now, or {@code null} when there is no page. */
        String shownBlob();

        void show(String blob);

        void update(String blob);

        void clear();

        /** Refreshes the page's staleness timer; runs on every pass while a session is live. */
        void touch();
    }

    /**
     * Puts the page in step with the host's last blob: no meter clears it, a new one shows it, a
     * changed one updates it. Idempotent.
     */
    public static Action apply(MeterWorld world, String desired) {
        Objects.requireNonNull(world, "world");
        String want = desired == null ? "" : desired;
        String have = world.shownBlob();
        Action action;
        if (want.isEmpty()) {
            action = have == null ? Action.NONE : Action.CLEAR;
        } else if (have == null) {
            action = Action.SHOW;
        } else {
            action = have.equals(want) ? Action.NONE : Action.UPDATE;
        }
        switch (action) {
            case SHOW -> world.show(want);
            case UPDATE -> world.update(want);
            case CLEAR -> world.clear();
            case NONE -> { }
        }
        if (action != Action.CLEAR && !want.isEmpty()) {
            world.touch();
        }
        return action;
    }

    /** Engine half of {@link MeterWorld}. Guest only. */
    public static final class SectorMeterWorld implements MeterWorld {
        private final IntelManagerAPI intel;

        public SectorMeterWorld(IntelManagerAPI intel) {
            this.intel = Objects.requireNonNull(intel, "intel");
        }

        /** Live pages, read fresh each time so a page that ended itself is simply gone. */
        private List<CoopCrisisMeterIntel> pages() {
            List<CoopCrisisMeterIntel> found = new ArrayList<>();
            List<IntelInfoPlugin> items = intel.getIntel(CoopCrisisMeterIntel.class);
            if (items == null) {
                return found;
            }
            for (IntelInfoPlugin item : items) {
                if (item instanceof CoopCrisisMeterIntel page && !page.isEnding() && !page.isEnded()) {
                    found.add(page);
                }
            }
            return found;
        }

        @Override
        public String shownBlob() {
            List<CoopCrisisMeterIntel> pages = pages();
            return pages.isEmpty() ? null : pages.get(0).blob();
        }

        @Override
        public void show(String blob) {
            // No pop-up: the page comes back at every session start, and the attacks themselves
            // announce through their own warnings.
            intel.addIntel(new CoopCrisisMeterIntel(blob), true);
        }

        @Override
        public void update(String blob) {
            List<CoopCrisisMeterIntel> pages = pages();
            for (int i = 0; i < pages.size(); i++) {
                if (i == 0) {
                    pages.get(i).update(blob);
                } else {
                    // Only one page belongs here; a second (an old save's) goes.
                    pages.get(i).endImmediately();
                    intel.removeIntel(pages.get(i));
                }
            }
        }

        @Override
        public void clear() {
            clearAll();
        }

        @Override
        public void touch() {
            for (CoopCrisisMeterIntel page : pages()) {
                page.touch();
            }
        }

        /** Session end: the page goes, so it cannot sit in a save loaded solo. */
        public int clearAll() {
            int cleared = 0;
            for (CoopCrisisMeterIntel page : pages()) {
                page.endImmediately();
                intel.removeIntel(page);
                cleared++;
            }
            return cleared;
        }
    }
}
