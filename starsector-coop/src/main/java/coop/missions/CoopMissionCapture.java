package coop.missions;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.campaign.listeners.FleetEventListener;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.intel.BaseMissionIntel;
import com.fs.starfarer.api.impl.campaign.intel.PersonBountyIntel;
import com.fs.starfarer.api.impl.campaign.intel.SystemBountyIntel;
import com.fs.starfarer.api.impl.campaign.missions.hub.BaseHubMission;
import com.fs.starfarer.api.impl.campaign.missions.hub.HubMission;
import com.fs.starfarer.api.util.Misc;
import coop.fleet.CoopMirrorTags;
import coop.util.CoopLog;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Archon track, shared missions: reads this game's own missions, bounties and story steps out of the
 * intel manager into {@link CoopSharedMission} records for {@code MISSION_SET}.
 *
 * <p>Which entries count is {@link CoopMissionRules#classify}'s call. The words are vanilla's own: the
 * entry draws its list line and its description into a {@link CoopTextTooltip}, which writes the text
 * down instead of drawing it. That is the expensive part, so it runs at most every
 * {@link #TEXT_REFRESH_MILLIS} per entry and whenever the entry's stage changes; the cheap facts
 * (stage, days left, map location, target fleets) are read on every poll.
 *
 * <p>Target fleets come from one pass over the sector's fleets: a fleet is a mission's target when
 * the mission listens to it ({@code getEventListeners}, how bounties watch their fleet) or when the
 * mission made it important ({@code $missionImportant} with the mission's reason, how contact
 * missions mark theirs). Never throws; an entry that cannot be read is skipped with a warning.
 */
public final class CoopMissionCapture {

    /** How often an entry's text is drawn again when nothing else about it changed. */
    public static final long TEXT_REFRESH_MILLIS = 10_000L;
    /** Width handed to {@code createSmallDescription}; only wrapping decisions read it. */
    static final float DESCRIPTION_WIDTH = 400f;

    private record CachedText(long drawnAtMillis, CoopSharedMission.Stage stage, String title,
                              List<CoopMissionLine> bullets, List<CoopMissionLine> description) {
    }

    private final Map<IntelInfoPlugin, CachedText> textCache = new IdentityHashMap<>();
    /** The last capture's entries by id, for the duplicate hand-back. */
    private final Map<String, IntelInfoPlugin> lastById = new HashMap<>();
    private final Map<Class<?>, List<String>> chainCache = new HashMap<>();
    private final Set<String> warnedClasses = new LinkedHashSet<>();
    /** Entries whose words this pass may still draw; negative is no limit (the missions' pass). */
    private int drawsLeft = -1;
    /** How old drawn words may get before they are drawn again. */
    private long refreshMillis = TEXT_REFRESH_MILLIS;

    /** Drops every cached text; session edges. */
    public void reset() {
        textCache.clear();
        lastById.clear();
        warnedClasses.clear();
    }

    /**
     * This game's missions as records, or {@code null} when the intel manager could not be read (no
     * reading, which must not go out as "no missions").
     *
     * @param skipPersonBounties true when {@code BOUNTY_SET} already carries the person bounties
     */
    public List<CoopSharedMission> capture(SectorAPI sector, String ownerId, boolean skipPersonBounties,
                                           long nowMillis) {
        IntelManagerAPI intel;
        try {
            intel = sector == null ? null : sector.getIntelManager();
        } catch (RuntimeException | LinkageError ex) {
            intel = null;
        }
        if (intel == null) {
            return null;
        }
        List<IntelInfoPlugin> all;
        try {
            all = intel.getIntel();
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
        if (all == null) {
            return null;
        }
        FleetIndex fleets = FleetIndex.read(sector);
        lastById.clear();
        List<CoopSharedMission> records = new ArrayList<>();
        Map<String, Integer> seenIds = new HashMap<>();
        Set<IntelInfoPlugin> live = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (IntelInfoPlugin item : new ArrayList<>(all)) {
            if (item == null) {
                continue;
            }
            try {
                CoopSharedMission.Kind kind = CoopMissionRules.classify(facts(item));
                if (kind == null || (skipPersonBounties && item instanceof PersonBountyIntel)) {
                    continue;
                }
                live.add(item);
                String className = item.getClass().getName();
                long visibleAt = visibleAt(item);
                String base = CoopMissionRules.missionId(className, visibleAt, 0);
                int ordinal = seenIds.merge(base, 1, Integer::sum) - 1;
                String id = CoopMissionRules.missionId(className, visibleAt, ordinal);
                records.add(read(item, id, ownerId, kind, fleets, nowMillis, ""));
                lastById.put(id, item);
            } catch (RuntimeException | LinkageError ex) {
                String name = item.getClass().getName();
                if (warnedClasses.add(name)) {
                    CoopLog.warn(CoopMissionCapture.class, "Coop could not read one mission for sharing: " + name, ex);
                }
            }
        }
        textCache.keySet().retainAll(live);
        return CoopSharedMission.fitToBudget(records, CoopSharedMission.MAX_SET_CHARS);
    }

    /**
     * What one shared-intel pass read: this game's entries for the partner, and the
     * {@link CoopIntelShareRules#subjectKey} of every entry this game itself shows, which is how a
     * partner copy of an entry this game already holds is left out.
     */
    public record IntelCapture(List<CoopSharedMission> records, Set<String> localSubjects) {
    }

    /**
     * Shared intel ({@code coop.sharedIntel}): this game's own intel entries that
     * {@link CoopIntelShareRules#classify} shares, as {@link CoopSharedMission.Kind#INTEL} records,
     * or {@code null} when the intel manager could not be read. At most
     * {@link CoopIntelShareRules#MAX_DRAWS_PER_POLL} entries have their words drawn per pass; an
     * entry not drawn yet waits for a later pass, one drawn before keeps its last words.
     *
     * @param coveredElsewhere true for an entry another co-op path already carries to the partner
     */
    public IntelCapture captureIntel(SectorAPI sector, String ownerId, boolean localIsHost, long nowMillis,
                                     java.util.function.Predicate<IntelInfoPlugin> coveredElsewhere) {
        List<IntelInfoPlugin> all;
        try {
            IntelManagerAPI intel = sector == null ? null : sector.getIntelManager();
            all = intel == null ? null : intel.getIntel();
        } catch (RuntimeException | LinkageError ex) {
            all = null;
        }
        if (all == null) {
            return null;
        }
        lastById.clear();
        refreshMillis = CoopIntelShareRules.TEXT_REFRESH_MILLIS;
        drawsLeft = CoopIntelShareRules.MAX_DRAWS_PER_POLL;
        FleetIndex noFleets = new FleetIndex();
        List<CoopSharedMission> records = new ArrayList<>();
        Set<String> subjects = new LinkedHashSet<>();
        Map<String, Integer> seenIds = new HashMap<>();
        Set<IntelInfoPlugin> live = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        try {
            for (IntelInfoPlugin item : new ArrayList<>(all)) {
                if (item == null || item.getClass().getName().startsWith("coop.")) {
                    // The mod's own entries (a partner copy among them) are never sent and never
                    // stand for an entry this game holds.
                    continue;
                }
                try {
                    CoopMissionRules.IntelFacts facts = facts(item);
                    CoopIntelShareRules.Verdict verdict = CoopIntelShareRules.classify(facts, localIsHost, false);
                    if (verdict == CoopIntelShareRules.Verdict.HIDDEN || verdict == CoopIntelShareRules.Verdict.MOD_OWN) {
                        continue;
                    }
                    String subject = subjectOf(item);
                    subjects.add(subject);
                    if (!verdict.shares() || (coveredElsewhere != null && coveredElsewhere.test(item))) {
                        continue;
                    }
                    live.add(item);
                    String className = item.getClass().getName();
                    long visibleAt = visibleAt(item);
                    String base = CoopMissionRules.missionId(className, visibleAt, 0);
                    int ordinal = seenIds.merge(base, 1, Integer::sum) - 1;
                    String id = CoopMissionRules.missionId(className, visibleAt, ordinal);
                    CoopSharedMission record = read(item, id, ownerId, CoopSharedMission.Kind.INTEL, noFleets,
                            nowMillis, subject);
                    if (record != null) {
                        records.add(record);
                        lastById.put(id, item);
                    }
                } catch (RuntimeException | LinkageError ex) {
                    String name = item.getClass().getName();
                    if (warnedClasses.add(name)) {
                        CoopLog.warn(CoopMissionCapture.class, "Coop could not read one intel entry for sharing: " + name, ex);
                    }
                }
            }
        } finally {
            drawsLeft = -1;
            refreshMillis = TEXT_REFRESH_MILLIS;
        }
        textCache.keySet().retainAll(live);
        return new IntelCapture(CoopSharedMission.fitToBudget(records, CoopIntelShareRules.MAX_SET_CHARS,
                CoopIntelShareRules.MAX_RECORDS), java.util.Collections.unmodifiableSet(subjects));
    }

    /** {@link CoopIntelShareRules#subjectKey} of one live entry: class, title, marker entity. */
    static String subjectOf(IntelInfoPlugin item) {
        String title = "";
        try {
            title = text(item.getSmallDescriptionTitle());
        } catch (RuntimeException | LinkageError ignored) {
            // A title that cannot be read is the empty title on both games.
        }
        String entity = "";
        try {
            SectorEntityToken where = item.getMapLocation(null);
            entity = where == null ? "" : text(where.getId());
        } catch (RuntimeException | LinkageError ignored) {
            // No marker.
        }
        return CoopIntelShareRules.subjectKey(item.getClass().getName(), title, entity);
    }

    /** The live entry the last capture read under {@code id}, or null. */
    public IntelInfoPlugin intelFor(String id) {
        return id == null ? null : lastById.get(id);
    }

    /** What {@link CoopMissionRules#classify} needs, read off one entry. */
    CoopMissionRules.IntelFacts facts(IntelInfoPlugin item) {
        Class<?> cls = item.getClass();
        List<String> chain = chainCache.computeIfAbsent(cls, CoopMissionCapture::classChain);
        Package pkg = cls.getPackage();
        Collection<String> tags;
        try {
            Set<String> read = item.getIntelTags(null);
            tags = read == null ? List.of() : new ArrayList<>(read);
        } catch (RuntimeException | LinkageError ex) {
            tags = List.of();
        }
        String missionState = item instanceof BaseMissionIntel mission && mission.getMissionState() != null
                ? mission.getMissionState().name() : "";
        return new CoopMissionRules.IntelFacts(chain, pkg == null ? "" : pkg.getName(), tags,
                item.isHidden(), item.isEnded(), missionState);
    }

    static List<String> classChain(Class<?> cls) {
        List<String> chain = new ArrayList<>();
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            chain.add(c.getSimpleName());
        }
        return List.copyOf(chain);
    }

    private static long visibleAt(IntelInfoPlugin item) {
        Long ts = item.getPlayerVisibleTimestamp();
        return ts == null ? 0L : ts;
    }

    /** One record, or null when its words have not been drawn yet and this pass may draw no more. */
    private CoopSharedMission read(IntelInfoPlugin item, String id, String ownerId, CoopSharedMission.Kind kind,
                                   FleetIndex fleets, long nowMillis, String subject) {
        CoopSharedMission.Stage stage = stage(item);
        String spec = "";
        String giverId = "";
        String giverName = "";
        if (item instanceof HubMission hub) {
            spec = text(hub.getMissionId());
            PersonAPI giver = hub.getPerson();
            if (giver != null) {
                giverId = text(giver.getId());
                giverName = giver.getNameString();
            }
        } else if (item instanceof PersonBountyIntel bounty && bounty.getPerson() != null) {
            giverName = bounty.getPerson().getNameString();
        }
        CachedText words = text(item, stage, nowMillis);
        if (words == null) {
            return null;
        }
        String factionId = "";
        try {
            FactionAPI faction = item.getFactionForUIColors();
            factionId = faction == null ? "" : text(faction.getId());
        } catch (RuntimeException | LinkageError ignored) {
            // Colours only.
        }
        String mapEntityId = "";
        String mapLocationId = "";
        try {
            SectorEntityToken where = item.getMapLocation(null);
            if (where != null) {
                mapEntityId = text(where.getId());
                LocationAPI loc = where.getContainingLocation();
                if (loc instanceof StarSystemAPI system && system.getCenter() != null) {
                    mapLocationId = text(system.getCenter().getId());
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
            // No marker on the partner's map, nothing else lost.
        }
        float days = daysLeft(item);
        int daysLeft = stage.isOver() ? -1 : CoopSharedMission.bucketDays(days);
        int ring = -1;
        if (daysLeft >= 0) {
            try {
                ring = CoopSharedMission.bucketFraction(item.getTimeRemainingFraction());
            } catch (RuntimeException | LinkageError ignored) {
                ring = -1;
            }
        }
        List<String> targets = fleets.targetsOf(item, item instanceof HubMission hub ? hub.getMissionId() : null);
        List<String> hostile = new ArrayList<>();
        List<String> locked = new ArrayList<>();
        List<String> lowRep = new ArrayList<>();
        for (String fleetId : targets) {
            FleetIndex.Flags flags = fleets.flags(fleetId);
            if (flags == null) {
                continue;
            }
            if (flags.hostile()) {
                hostile.add(fleetId);
            }
            if (flags.lowRep()) {
                lowRep.add(fleetId);
            }
            if (CoopMissionRules.storyLocked(flags.defeatTriggers())) {
                locked.add(fleetId);
            }
        }
        List<String> tags;
        try {
            Set<String> read = item.getIntelTags(null);
            tags = read == null ? List.of() : new ArrayList<>(read);
        } catch (RuntimeException | LinkageError ex) {
            tags = List.of();
        }
        String icon = "";
        try {
            icon = text(item.getIcon());
        } catch (RuntimeException | LinkageError ignored) {
            // The partner's entry falls back to a generic icon.
        }
        return new CoopSharedMission(id, ownerId, kind, stage, item.getClass().getName(), spec, giverId,
                giverName, words.title(), icon, factionId, item.isImportant(), mapEntityId, mapLocationId,
                daysLeft, ring, reward(item), tags, words.bullets(), words.description(), targets, hostile,
                locked, lowRep, visibleAt(item), subject);
    }

    // ---- Stage --------------------------------------------------------------------------------

    static CoopSharedMission.Stage stage(IntelInfoPlugin item) {
        Boolean hubSuccess = null;
        if (item instanceof BaseHubMission hub && hub.getResult() != null) {
            hubSuccess = hub.getResult().success;
        }
        String missionState = item instanceof BaseMissionIntel mission && mission.getMissionState() != null
                ? mission.getMissionState().name() : "";
        String bountyResult = "";
        if (item instanceof PersonBountyIntel bounty && bounty.getResult() != null && bounty.getResult().type != null) {
            bountyResult = bounty.getResult().type.name();
        }
        return CoopMissionRules.stageOf(item.isEnding() || item.isEnded(), hubSuccess, missionState, bountyResult);
    }

    // ---- Text ---------------------------------------------------------------------------------

    private CachedText text(IntelInfoPlugin item, CoopSharedMission.Stage stage, long nowMillis) {
        CachedText cached = textCache.get(item);
        if (cached != null && cached.stage() == stage && nowMillis - cached.drawnAtMillis() < refreshMillis
                && nowMillis >= cached.drawnAtMillis()) {
            return cached;
        }
        if (drawsLeft == 0) {
            // This pass has drawn its share: old words for now, or wait for a later pass.
            return cached;
        }
        if (drawsLeft > 0) {
            drawsLeft--;
        }
        String fallback = "";
        try {
            fallback = text(item.getSmallDescriptionTitle());
        } catch (RuntimeException | LinkageError ignored) {
            // The list line's first row is the usual title anyway.
        }
        CoopMissionRules.ListText list = CoopMissionRules.splitListInfo(listLines(item), fallback);
        CachedText fresh = new CachedText(nowMillis, stage, list.title(), list.bullets(), descriptionLines(item));
        textCache.put(item, fresh);
        return fresh;
    }

    /** What the entry draws as its line in the intel list: its name, then its bullets. */
    static List<CoopMissionLine> listLines(IntelInfoPlugin item) {
        CoopTextTooltip tooltip = new CoopTextTooltip();
        try {
            item.createIntelInfo(tooltip, IntelInfoPlugin.ListInfoMode.INTEL);
        } catch (RuntimeException | LinkageError ex) {
            // Whatever was drawn before the failure is still the owner's words.
        }
        return tooltip.lines();
    }

    /** What the entry draws in its description panel. */
    static List<CoopMissionLine> descriptionLines(IntelInfoPlugin item) {
        CoopTextTooltip tooltip = new CoopTextTooltip();
        try {
            if (item.hasSmallDescription()) {
                item.createSmallDescription(tooltip, DESCRIPTION_WIDTH, 0f);
            }
        } catch (RuntimeException | LinkageError ex) {
            // Keep the lines drawn so far.
        }
        return tooltip.lines();
    }

    // ---- Numbers ------------------------------------------------------------------------------

    private static final MethodHandle HUB_TIME_LIMIT = hubField("timeLimit");
    private static final MethodHandle HUB_ELAPSED = hubField("elapsed");

    private static MethodHandle hubField(String name) {
        try {
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(BaseHubMission.class, MethodHandles.lookup());
            return lookup.findGetter(BaseHubMission.class, name,
                    name.equals("elapsed") ? float.class : BaseHubMission.TimeLimitData.class);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return null;
        }
    }

    /** Days left on the entry's own timer, or -1 for none. */
    static float daysLeft(IntelInfoPlugin item) {
        try {
            if (item instanceof BaseHubMission hub && HUB_TIME_LIMIT != null && HUB_ELAPSED != null) {
                Object limit = HUB_TIME_LIMIT.invoke(hub);
                if (limit instanceof BaseHubMission.TimeLimitData data) {
                    return data.days - (float) HUB_ELAPSED.invoke(hub);
                }
                return -1f;
            }
            if (item instanceof BaseMissionIntel mission) {
                Float duration = mission.getDuration();
                return duration == null ? -1f : duration - mission.getElapsedDays();
            }
            if (item instanceof SystemBountyIntel bounty) {
                return bounty.isCommerceMode() ? -1f : bounty.getDuration() - bounty.getElapsedDays();
            }
            if (item instanceof PersonBountyIntel bounty) {
                return bounty.getDuration() - bounty.getElapsedDays();
            }
        } catch (Throwable ex) {
            // MethodHandle.invoke declares Throwable; a timer that cannot be read is "no timer".
            return -1f;
        }
        return -1f;
    }

    static int reward(IntelInfoPlugin item) {
        try {
            if (item instanceof BaseHubMission hub) {
                return Math.max(0, hub.getCreditsReward());
            }
            if (item instanceof PersonBountyIntel bounty) {
                return (int) Math.max(0f, bounty.getBountyCredits());
            }
            if (item instanceof SystemBountyIntel bounty) {
                return (int) Math.max(0f, bounty.getBaseBounty());
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Shown only.
        }
        return 0;
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    // ---- Target fleets ------------------------------------------------------------------------

    /**
     * One pass over every fleet in the sector: who listens to it, which missions made it important,
     * and the flags a partner's copy needs. Built once per capture.
     */
    static final class FleetIndex {
        record Flags(boolean hostile, boolean lowRep, List<String> defeatTriggers) {
        }

        private final Map<Object, List<String>> byListener = new IdentityHashMap<>();
        private final Map<String, List<String>> byReason = new HashMap<>();
        private final Map<String, Flags> flags = new LinkedHashMap<>();

        static final String IMPORTANT_PREFIX = MemFlags.ENTITY_MISSION_IMPORTANT + "_";

        static FleetIndex read(SectorAPI sector) {
            FleetIndex index = new FleetIndex();
            if (sector == null) {
                return index;
            }
            CampaignFleetAPI player;
            List<LocationAPI> locations;
            try {
                player = sector.getPlayerFleet();
                locations = sector.getAllLocations();
            } catch (RuntimeException | LinkageError ex) {
                return index;
            }
            if (locations == null) {
                return index;
            }
            for (LocationAPI location : locations) {
                List<CampaignFleetAPI> fleets;
                try {
                    fleets = location == null ? null : location.getFleets();
                } catch (RuntimeException | LinkageError ex) {
                    continue;
                }
                if (fleets == null) {
                    continue;
                }
                for (CampaignFleetAPI fleet : fleets) {
                    try {
                        if (fleet == null || fleet == player) {
                            continue;
                        }
                        index.add(fleet);
                    } catch (RuntimeException | LinkageError ignored) {
                        // One unreadable fleet is not a reason to lose the others.
                    }
                }
            }
            return index;
        }

        private void add(CampaignFleetAPI fleet) {
            MemoryAPI memory = fleet.getMemoryWithoutUpdate();
            if (memory != null && (memory.contains(CoopMirrorTags.PLAYER_MIRROR_TAG)
                    || memory.contains(CoopMirrorTags.NPC_MIRROR_TAG))) {
                // A mirror of the partner's fleets is the partner's to report.
                return;
            }
            String id = fleet.getId();
            if (id == null || id.isEmpty()) {
                return;
            }
            boolean any = false;
            List<FleetEventListener> listeners = fleet.getEventListeners();
            if (listeners != null) {
                for (FleetEventListener listener : listeners) {
                    if (listener != null) {
                        byListener.computeIfAbsent(listener, k -> new ArrayList<>()).add(id);
                        any = true;
                    }
                }
            }
            if (memory != null && memory.getBoolean(MemFlags.ENTITY_MISSION_IMPORTANT)) {
                Collection<String> required = memory.getRequired(MemFlags.ENTITY_MISSION_IMPORTANT);
                if (required != null) {
                    for (String key : required) {
                        if (key != null && key.startsWith(IMPORTANT_PREFIX) && memory.getBoolean(key)) {
                            byReason.computeIfAbsent(key.substring(IMPORTANT_PREFIX.length()),
                                    k -> new ArrayList<>()).add(id);
                            any = true;
                        }
                    }
                }
            }
            if (any) {
                List<String> triggers = Misc.getDefeatTriggers(fleet, false);
                flags.put(id, new Flags(memory != null && memory.getBoolean(MemFlags.MEMORY_KEY_MAKE_HOSTILE),
                        memory != null && memory.getBoolean(MemFlags.MEMORY_KEY_LOW_REP_IMPACT),
                        triggers == null ? List.of() : List.copyOf(triggers)));
            }
        }

        /** The fleets this entry listens to or made important, in a stable order. */
        List<String> targetsOf(Object intel, String reason) {
            Set<String> ids = new LinkedHashSet<>(byListener.getOrDefault(intel, List.of()));
            if (reason != null && !reason.isEmpty()) {
                ids.addAll(byReason.getOrDefault(reason, List.of()));
            }
            return new ArrayList<>(ids);
        }

        Flags flags(String fleetId) {
            return flags.get(fleetId);
        }
    }
}
