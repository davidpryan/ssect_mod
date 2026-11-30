package coop.fleet;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.events.nearby.DistressCallNormalAssignmentAI;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.util.Misc;

import coop.campaign.CoopDelimited;
import coop.handshake.CoopChecksum;
import coop.util.CoopLog;

/**
 * The handful of host fleet memory flags that decide what a fleet has to say, copied onto the
 * guest's mirror of that fleet, plus the guest's conversation outcomes sent back so the host's real
 * fleet follows.
 *
 * <p>A mirror carries none of the host fleet's memory, so the guest's own dialog with it fell back
 * to a plain greeting. Three vanilla conversations need a flag on the fleet itself:
 * <ul>
 *   <li>a <b>ship in distress</b> ({@code $distress}, {@code $distressTurnHostile}, and the
 *       {@code $ne_eventRef} its rules call into; {@code NearbyEventsEvent.callEvent}) asking to buy
 *       fuel or offering crew;</li>
 *   <li>a <b>distress-call responder</b> ({@code $distressResponse}; {@code DistressResponse}) that
 *       comes to help a fleet that called for it, the guest's own call included;</li>
 *   <li>a <b>scavenger</b> ({@code $isScavenger}) that buys salvage and, since RC9, sells
 *       hyperspace topography data.</li>
 * </ul>
 *
 * <p>The host sends the set of flagged fleets with its world news (EXPEDITION_WARNING's
 * {@code fleetTalk} field). The guest writes a flag only when the host's value for that fleet
 * changes, so a flag the guest's own dialog took off its mirror stays off. When the guest's dialog
 * ends a distress or response, the guest reports it as a {@code WORLD_DELTA(FLEET_TALK)} and the
 * host runs the same vanilla steps on its real fleet: it stops asking for help, sends its crew-freed
 * ships off, or goes home. Trade itself stays with the player who made it, like every other trade.
 *
 * <p>Only the four flags below are ever copied. The support fleet sync owns the
 * {@code $supportFleet*} and {@code $resuppliedPlayer} keys, and nothing here writes or reads them.
 */
public final class CoopFleetTalk {

    /** Vanilla's handle from a ship in distress to the event whose {@code callEvent} runs its rules. */
    public static final String DISTRESS_EVENT_REF = "$ne_eventRef";
    /** rules.csv's {@code dstr_acceptCrewSel} sets this on the fleet when the player takes its crew. */
    public static final String TOOK_CREW_FLAG = "$playerTookDistressCrewRecently";

    public static final String UNDISTRESS = "undistress";
    public static final String CREW = "crew";
    public static final String UNRESPOND = "unrespond";
    /**
     * Fork #113: the guest's dialog made this fleet non-hostile for a reason ({@code nh+|reason|days},
     * days {@code -1} for no expiry) or took that reason off again ({@code nh-|reason}). Vanilla's
     * {@code MakeOtherFleetNonHostile} and {@code MakeNearbyFleetsNonHostile} write it, behind the
     * Pather tithe, pirate tribute, bluffs and "comply" answers; the host's NPC AI honours it toward
     * the guest's player-faction mirror ({@code TacticalModule.isHostileTo}).
     */
    public static final String NON_HOSTILE_SET = "nh+";
    public static final String NON_HOSTILE_CLEAR = "nh-";
    /** A re-set reason whose expiry grew by more than this many days is reported again. */
    static final float NON_HOSTILE_EXTEND_DAYS = 0.5f;

    /** The copied flags. Each has a one-letter code on the wire. */
    public enum Flag {
        DISTRESS('D', "$distress"),
        DISTRESS_TURN_HOSTILE('H', "$distressTurnHostile"),
        DISTRESS_RESPONSE('R', "$distressResponse"),
        SCAVENGER('S', MemFlags.MEMORY_KEY_SCAVENGER);

        private final char code;
        private final String key;

        Flag(char code, String key) {
            this.code = code;
            this.key = key;
        }

        public char code() {
            return code;
        }

        public String key() {
            return key;
        }
    }

    /** The codes of the flags a fleet carries, in a fixed order, so equal sets compare equal. */
    public static String codesOf(java.util.function.Predicate<String> hasKey) {
        StringBuilder codes = new StringBuilder();
        for (Flag flag : Flag.values()) {
            if (hasKey.test(flag.key())) {
                codes.append(flag.code());
            }
        }
        return codes.toString();
    }

    static boolean has(String codes, Flag flag) {
        return codes != null && codes.indexOf(flag.code()) >= 0;
    }

    /** Keeps only known codes, in the fixed order. */
    static String canonical(String codes) {
        return codesOf(key -> {
            for (Flag flag : Flag.values()) {
                if (flag.key().equals(key)) {
                    return has(codes, flag);
                }
            }
            return false;
        });
    }

    // ---- Codec ---------------------------------------------------------------------------------

    /** One {@code fleetId|codes} line per flagged fleet, sorted. A fleet with no flags is left out. */
    public static String encodeSet(Map<String, String> flagged) {
        List<String> lines = new ArrayList<>();
        if (flagged != null) {
            for (Map.Entry<String, String> entry : new TreeMap<>(flagged).entrySet()) {
                String codes = canonical(entry.getValue());
                if (entry.getKey() == null || entry.getKey().isEmpty() || codes.isEmpty()) {
                    continue;
                }
                lines.add(CoopDelimited.field(entry.getKey()) + "|" + codes);
            }
        }
        return String.join("\n", lines);
    }

    public static Map<String, String> decodeSet(String encoded) {
        Map<String, String> flagged = new LinkedHashMap<>();
        if (encoded == null || encoded.isEmpty()) {
            return flagged;
        }
        for (String line : encoded.split("\n", -1)) {
            List<String> fields = CoopDelimited.split(line);
            if (fields.size() < 2 || fields.get(0).isEmpty()) {
                throw new IllegalArgumentException("Malformed fleet talk line: " + line);
            }
            String codes = canonical(fields.get(1));
            if (!codes.isEmpty()) {
                flagged.put(fields.get(0), codes);
            }
        }
        return flagged;
    }

    public static String setHash(Map<String, String> flagged) {
        return CoopChecksum.sha256Text(encodeSet(flagged));
    }

    // ---- Host: capture -------------------------------------------------------------------------

    /**
     * Every real NPC fleet carrying one of the flags, keyed by its id (the mirror's
     * {@code $coopNpcFleetId}). Skips the player, every co-op mirror and stations, the same filter the
     * fleet replicator uses. Returns null when the sector cannot be read, which keeps the last set.
     */
    public static Map<String, String> captureHost(SectorAPI sector) {
        if (sector == null) {
            return null;
        }
        Map<String, String> flagged = new TreeMap<>();
        try {
            CampaignFleetAPI player = sector.getPlayerFleet();
            CoopLocations.forEach(sector, location -> {
                List<CampaignFleetAPI> fleets = location.getFleets();
                if (fleets == null) {
                    return;
                }
                for (CampaignFleetAPI fleet : fleets) {
                    if (fleet == null || fleet == player || fleet.getId() == null || fleet.isStationMode()) {
                        continue;
                    }
                    MemoryAPI memory = fleet.getMemoryWithoutUpdate();
                    if (memory == null || memory.contains(CoopMirrorTags.NPC_MIRROR_TAG)
                            || memory.getBoolean(CoopMirrorTags.PLAYER_MIRROR_TAG)) {
                        continue;
                    }
                    String codes = codesOf(memory::getBoolean);
                    if (!codes.isEmpty()) {
                        flagged.put(fleet.getId(), codes);
                    }
                }
            });
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopFleetTalk.class, "Coop could not read the host's fleet talk flags", ex);
            return null;
        }
        return flagged;
    }

    // ---- Host: the guest's outcomes ------------------------------------------------------------

    /** Applies one guest outcome to the host's real fleet. Returns what it did, for the log. */
    public String applyOnHost(SectorAPI sector, String fleetId, String outcome) {
        CampaignFleetAPI fleet = hostFleet(sector, fleetId);
        if (fleet == null) {
            CoopLog.info(CoopFleetTalk.class, "Coop FLEET_TALK " + outcome + " for " + fleetId
                    + ": no such host fleet (gone already)");
            return "none";
        }
        String done = applyOutcome(new EngineFleet(fleet), outcome);
        CoopLog.info(CoopFleetTalk.class, "Coop FLEET_TALK " + outcome + " fleet=" + fleetId + " -> " + done);
        return done;
    }

    private static CampaignFleetAPI hostFleet(SectorAPI sector, String fleetId) {
        if (sector == null || fleetId == null || fleetId.isEmpty()) {
            return null;
        }
        SectorEntityToken entity;
        try {
            entity = CoopEntityIds.byId(sector, fleetId);
        } catch (RuntimeException ex) {
            return null;
        }
        if (!(entity instanceof CampaignFleetAPI fleet) || fleet == sector.getPlayerFleet()) {
            return null;
        }
        MemoryAPI memory = fleet.getMemoryWithoutUpdate();
        if (memory != null && (memory.contains(CoopMirrorTags.NPC_MIRROR_TAG)
                || memory.getBoolean(CoopMirrorTags.PLAYER_MIRROR_TAG))) {
            return null;
        }
        return fleet;
    }

    /** What the host's real fleet has to offer {@link #applyOutcome}. */
    public interface HostFleet {
        boolean has(String key);

        /** {@code DistressCallNormalAssignmentAI.undistress}: stop asking; its AI then goes home. */
        void undistress();

        /** {@code DistressCallNormalAssignmentAI.scuttleShips} with vanilla's crew count. */
        void scuttleForCrew();

        /** The four steps of {@code DistressResponse.unrespond}. */
        void unrespond();

        /**
         * Fork #113: {@code MakeOtherFleetNonHostile}'s memory steps on the real fleet: set or clear
         * the reason, and on a set also clear the same reason's make-hostile flags.
         */
        default void setNonHostile(String reason, boolean value, float days) {
        }
    }

    /** One non-hostile outcome on the wire (fork #113). */
    public record NonHostile(boolean set, String reason, float days) {
        public NonHostile {
            reason = reason == null ? "" : reason.trim();
            if (reason.isEmpty() || reason.indexOf('|') >= 0 || reason.indexOf('\n') >= 0) {
                throw new IllegalArgumentException("bad non-hostile reason: " + reason);
            }
            if (!set || Float.isNaN(days) || days < 0f) {
                days = -1f;
            }
        }

        public String encode() {
            if (!set) {
                return NON_HOSTILE_CLEAR + "|" + reason;
            }
            return NON_HOSTILE_SET + "|" + reason + "|"
                    + (days < 0f ? "-1" : String.format(java.util.Locale.ROOT, "%.2f", days));
        }

        /**
         * The wire form with a report number on the end. {@code FLEET_TALK} is latest-wins on the
         * payload, so the same tithe paid again later, at the same length, would otherwise read as
         * a duplicate and be dropped.
         */
        public String encode(long reportNumber) {
            return encode() + "|" + reportNumber;
        }

        /** Null for anything that is not a well-formed non-hostile outcome (older outcomes included). */
        public static NonHostile decode(String outcome) {
            if (outcome == null) {
                return null;
            }
            String[] parts = outcome.split("\\|", -1);
            try {
                if ((parts.length == 2 || parts.length == 3) && NON_HOSTILE_CLEAR.equals(parts[0])) {
                    return new NonHostile(false, parts[1], -1f);
                }
                if ((parts.length == 3 || parts.length == 4) && NON_HOSTILE_SET.equals(parts[0])) {
                    return new NonHostile(true, parts[1], Float.parseFloat(parts[2]));
                }
            } catch (IllegalArgumentException ex) {
                return null;
            }
            return null;
        }
    }

    /**
     * Fork #113, pure: what changed between two readings of a mirror's non-hostile reasons
     * ({@code reason -> days left}, {@code -1} for none). A new reason, or one re-set with a longer
     * life, is a set; a reason gone is a clear. The plain countdown of a standing reason is neither.
     */
    public static List<NonHostile> nonHostileChanges(Map<String, Float> before, Map<String, Float> after) {
        Map<String, Float> was = before == null ? Map.of() : before;
        Map<String, Float> now = after == null ? Map.of() : after;
        List<NonHostile> changes = new ArrayList<>();
        for (Map.Entry<String, Float> entry : new TreeMap<>(now).entrySet()) {
            String reason = entry.getKey();
            float days = entry.getValue() == null ? -1f : entry.getValue();
            Float old = was.get(reason);
            boolean changed = old == null
                    || (days < 0f && old >= 0f)
                    || (days >= 0f && old >= 0f && days > old + NON_HOSTILE_EXTEND_DAYS);
            if (changed && validReason(reason)) {
                changes.add(new NonHostile(true, reason, days));
            }
        }
        for (String reason : new TreeMap<>(was).keySet()) {
            if (!now.containsKey(reason) && validReason(reason)) {
                changes.add(new NonHostile(false, reason, -1f));
            }
        }
        return changes;
    }

    private static boolean validReason(String reason) {
        return reason != null && !reason.trim().isEmpty() && reason.indexOf('|') < 0
                && reason.indexOf('\n') < 0;
    }

    /**
     * Pure decision: each outcome only acts while the fleet still has the flag it ends, so a repeat
     * (or the host having got there first) does nothing.
     */
    public static String applyOutcome(HostFleet fleet, String outcome) {
        Objects.requireNonNull(fleet, "fleet");
        String what = CoopDelimited.normalize(outcome).trim();
        NonHostile nonHostile = NonHostile.decode(what);
        if (nonHostile != null) {
            fleet.setNonHostile(nonHostile.reason(), nonHostile.set(), nonHostile.days());
            return nonHostile.set() ? NON_HOSTILE_SET : NON_HOSTILE_CLEAR;
        }
        switch (what) {
            case UNDISTRESS -> {
                if (!fleet.has(Flag.DISTRESS.key())) {
                    return "none";
                }
                fleet.undistress();
                return UNDISTRESS;
            }
            case CREW -> {
                if (!fleet.has(Flag.DISTRESS.key())) {
                    return "none";
                }
                fleet.undistress();
                fleet.scuttleForCrew();
                return CREW;
            }
            case UNRESPOND -> {
                if (!fleet.has(Flag.DISTRESS_RESPONSE.key())) {
                    return "none";
                }
                fleet.unrespond();
                return UNRESPOND;
            }
            default -> {
                return "unknown";
            }
        }
    }

    /** The engine side of {@link HostFleet}: vanilla's own static steps, called on the real fleet. */
    static final class EngineFleet implements HostFleet {
        private final CampaignFleetAPI fleet;

        EngineFleet(CampaignFleetAPI fleet) {
            this.fleet = fleet;
        }

        @Override
        public boolean has(String key) {
            MemoryAPI memory = fleet.getMemoryWithoutUpdate();
            return memory != null && memory.contains(key);
        }

        @Override
        public void undistress() {
            DistressCallNormalAssignmentAI.undistress(fleet);
        }

        @Override
        public void scuttleForCrew() {
            // The count NearbyEventsEvent.initDistress offers. A take that leads to the scuttle is one
            // where the player took all of it, and the mirror's roster is the host's, so this is the
            // same number the guest's game used.
            int crew = (int) (fleet.getFleetData().getMinCrew() * 0.33f);
            DistressCallNormalAssignmentAI.scuttleShips(fleet, crew);
        }

        @Override
        public void setNonHostile(String reason, boolean value, float days) {
            MemoryAPI memory = fleet.getMemoryWithoutUpdate();
            if (memory == null) {
                return;
            }
            if (value) {
                Misc.setFlagWithReason(memory, MemFlags.MEMORY_KEY_MAKE_HOSTILE, reason, false, days);
                Misc.setFlagWithReason(memory, MemFlags.MEMORY_KEY_MAKE_HOSTILE_WHILE_TOFF, reason, false, days);
            }
            boolean stillSet = Misc.setFlagWithReason(memory, MemFlags.MEMORY_KEY_MAKE_NON_HOSTILE, reason,
                    value, days);
            if (stillSet && fleet.getAI() instanceof com.fs.starfarer.api.campaign.ai.ModularFleetAIAPI ai) {
                ai.getTacticalModule().forceTargetReEval();
            }
        }

        @Override
        public void unrespond() {
            Misc.clearTarget(fleet, true);
            Misc.makeUnimportant(fleet, "distressResponse");
            fleet.getMemoryWithoutUpdate().unset(Flag.DISTRESS_RESPONSE.key());
            Misc.giveStandardReturnToSourceAssignments(fleet);
        }
    }

    // ---- Guest: mirrors ------------------------------------------------------------------------

    /** One mirror's memory, as the guest reconcile needs it. */
    public interface MirrorMemory {
        /** The host fleet id this mirror stands for. */
        String fleetId();

        boolean has(String key);

        void set(String key, Object value);

        void unset(String key);

        /**
         * Fork #113: the reasons this mirror is non-hostile for, {@code reason -> days left}
         * ({@code -1} for no expiry), as {@code Misc.setFlagWithReason} keeps them.
         */
        default Map<String, Float> nonHostileReasons() {
            return Map.of();
        }
    }

    /** Where the guest's outcomes go: a {@code WORLD_DELTA(FLEET_TALK)} to the host. */
    public interface Outbox {
        void report(String fleetId, String outcome);
    }

    /** Per mirror: the codes this class last wrote, which may lack D when no event was there to bind. */
    private final Map<String, String> applied = new LinkedHashMap<>();
    /** {@code fleetId|outcome} already reported this session for a mirror that is still here. */
    private final Set<String> reported = new HashSet<>();
    /** Mirrors whose crew was taken while they were still in distress (a take too small to end it). */
    private final Set<String> crewTakenWhileDistressed = new HashSet<>();
    /** Fork #113: per mirror, the non-hostile reasons last read and reported. */
    private final Map<String, Map<String, Float>> nonHostileSeen = new LinkedHashMap<>();
    private long nonHostileReports;

    /**
     * Guest: brings each mirror's flags to the host's, and reports what the guest's own dialogs
     * ended. {@code distressEvent} is this game's {@code NearbyEventsEvent}, which a ship in distress
     * needs as its {@code $ne_eventRef}; with none, its distress is left off until there is one.
     * Returns how many flags changed.
     */
    public int reconcileGuest(Map<String, String> desired, Collection<MirrorMemory> mirrors,
                              Object distressEvent, Outbox outbox) {
        Objects.requireNonNull(mirrors, "mirrors");
        Map<String, String> want = desired == null ? Map.of() : desired;
        Set<String> seen = new HashSet<>();
        int changes = 0;
        for (MirrorMemory mirror : mirrors) {
            String id = mirror == null ? null : mirror.fleetId();
            if (id == null || id.isEmpty() || !seen.add(id)) {
                continue;
            }
            String had = applied.getOrDefault(id, "");
            reportOutcomes(id, had, mirror, outbox);
            reportNonHostile(id, mirror, outbox);
            String wanted = canonical(want.getOrDefault(id, ""));
            if (wanted.equals(had)) {
                continue;
            }
            StringBuilder now = new StringBuilder();
            for (Flag flag : Flag.values()) {
                boolean hostHas = has(wanted, flag);
                boolean wrote = has(had, flag);
                if (hostHas && !wrote) {
                    if (flag == Flag.DISTRESS) {
                        if (distressEvent == null) {
                            continue;
                        }
                        mirror.set(DISTRESS_EVENT_REF, distressEvent);
                    }
                    mirror.set(flag.key(), true);
                    changes++;
                } else if (!hostHas && wrote) {
                    mirror.unset(flag.key());
                    if (flag == Flag.DISTRESS) {
                        mirror.unset(DISTRESS_EVENT_REF);
                    }
                    changes++;
                }
                if (hostHas) {
                    now.append(flag.code());
                }
            }
            if (now.length() == 0) {
                applied.remove(id);
            } else {
                applied.put(id, now.toString());
            }
        }
        // A mirror that is gone takes its record with it, so one made again later is written afresh.
        applied.keySet().retainAll(seen);
        reported.removeIf(key -> !seen.contains(key.substring(0, key.lastIndexOf('|'))));
        crewTakenWhileDistressed.retainAll(seen);
        nonHostileSeen.keySet().retainAll(seen);
        return changes;
    }

    /**
     * Fork #113: nothing in {@code $cfai_*} reaches a mirror from the host, so every non-hostile
     * reason a mirror carries was put there on this game, by this player's dialog with it (paying the
     * tithe, handing over tribute, a bluff, complying). Each change goes to the host's real fleet,
     * which otherwise stays hostile and catches the guest again.
     */
    private void reportNonHostile(String id, MirrorMemory mirror, Outbox outbox) {
        Map<String, Float> now;
        try {
            now = mirror.nonHostileReasons();
        } catch (RuntimeException | LinkageError ex) {
            return;
        }
        Map<String, Float> current = now == null ? Map.of() : Map.copyOf(now);
        Map<String, Float> before = nonHostileSeen.getOrDefault(id, Map.of());
        if (current.equals(before)) {
            return;
        }
        if (outbox != null) {
            for (NonHostile change : nonHostileChanges(before, current)) {
                outbox.report(id, change.encode(++nonHostileReports));
            }
        }
        if (current.isEmpty()) {
            nonHostileSeen.remove(id);
        } else {
            nonHostileSeen.put(id, current);
        }
    }

    /**
     * A flag this class wrote that the mirror no longer has was taken off by this player's own
     * dialog: vanilla's {@code undistress} or {@code unrespond} ran on the mirror. Taking crew ends a
     * distress only when the player took all that was offered, and then vanilla also scuttles ships;
     * a smaller take leaves the distress on, which is how the two are told apart.
     */
    private void reportOutcomes(String id, String had, MirrorMemory mirror, Outbox outbox) {
        if (has(had, Flag.DISTRESS)) {
            boolean distressed = mirror.has(Flag.DISTRESS.key());
            boolean tookCrew = mirror.has(TOOK_CREW_FLAG);
            if (distressed && tookCrew) {
                crewTakenWhileDistressed.add(id);
            }
            if (!distressed) {
                report(id, tookCrew && !crewTakenWhileDistressed.contains(id) ? CREW : UNDISTRESS, outbox);
            }
        }
        if (has(had, Flag.DISTRESS_RESPONSE) && !mirror.has(Flag.DISTRESS_RESPONSE.key())) {
            report(id, UNRESPOND, outbox);
        }
    }

    private void report(String id, String outcome, Outbox outbox) {
        if (outbox != null && reported.add(id + "|" + outcome)) {
            outbox.report(id, outcome);
        }
    }

    /** Session end: forget every mirror. */
    public void reset() {
        applied.clear();
        reported.clear();
        crewTakenWhileDistressed.clear();
        nonHostileSeen.clear();
    }

    /** Diagnostics and tests: the codes last written on a mirror. */
    public String appliedCodes(String fleetId) {
        return applied.getOrDefault(fleetId, "");
    }

    /** The engine side of {@link MirrorMemory}, for one NPC mirror. */
    public static MirrorMemory mirrorMemory(CampaignFleetAPI fleet) {
        if (fleet == null) {
            return null;
        }
        MemoryAPI memory = fleet.getMemoryWithoutUpdate();
        if (memory == null || !memory.contains(CoopMirrorTags.NPC_MIRROR_TAG)) {
            return null;
        }
        Object tag = memory.get(CoopMirrorTags.NPC_MIRROR_TAG);
        String id = tag == null ? "" : String.valueOf(tag);
        return new MirrorMemory() {
            @Override
            public String fleetId() {
                return id;
            }

            @Override
            public boolean has(String key) {
                return memory.contains(key);
            }

            @Override
            public void set(String key, Object value) {
                memory.set(key, value);
            }

            @Override
            public void unset(String key) {
                memory.unset(key);
            }

            @Override
            public Map<String, Float> nonHostileReasons() {
                Map<String, Float> reasons = new TreeMap<>();
                String key = MemFlags.MEMORY_KEY_MAKE_NON_HOSTILE;
                Set<String> required = memory.getRequired(key);
                if (required == null) {
                    return reasons;
                }
                String prefix = key + "_";
                for (String requiredKey : required) {
                    if (requiredKey == null || !requiredKey.startsWith(prefix)
                            || !memory.getBoolean(requiredKey)) {
                        continue;
                    }
                    float left = memory.getExpire(requiredKey);
                    reasons.put(requiredKey.substring(prefix.length()), left < 0f ? -1f : left);
                }
                return reasons;
            }
        };
    }

    /** Every NPC mirror on this (guest) engine. */
    public static List<MirrorMemory> guestMirrors(SectorAPI sector) {
        List<MirrorMemory> mirrors = new ArrayList<>();
        if (sector == null) {
            return mirrors;
        }
        CoopLocations.forEach(sector, location -> {
            List<CampaignFleetAPI> fleets = location.getFleets();
            if (fleets == null) {
                return;
            }
            for (CampaignFleetAPI fleet : fleets) {
                MirrorMemory mirror = mirrorMemory(fleet);
                if (mirror != null) {
                    mirrors.add(mirror);
                }
            }
        });
        return mirrors;
    }

    /** This game's {@code NearbyEventsEvent}, or null. */
    public static Object localDistressEvent(SectorAPI sector) {
        try {
            if (sector == null || sector.getEventManager() == null) {
                return null;
            }
            for (Object event : sector.getEventManager().getOngoingEvents()) {
                if (event instanceof com.fs.starfarer.api.impl.campaign.events.nearby.NearbyEventsEvent) {
                    return event;
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            // No event manager to ask: the distress flag waits for the next pass.
        }
        return null;
    }
}
