package coop.missions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Archon track, shared intel ({@code coop.sharedIntel}, issue #140): which of a game's own intel
 * entries the partner sees as a read-only copy, and which partner copies this game shows. Every rule
 * is a pure function of plain facts, so the whole decision is unit-tested without a game.
 *
 * <p><b>What the feature is.</b> The generic path for every intel kind no other co-op path already
 * shares: reports and news, raids and expeditions on other factions, discoveries (hypershunts,
 * cryosleepers, wormholes, derelicts, distress calls), survey data, deals, production reports and
 * Nexerelin's own entries. The owner's game draws the entry's words ({@link CoopMissionCapture}, the
 * same capture the shared missions use) and the partner shows them as a {@link CoopSharedMissionIntel}
 * of kind {@link CoopSharedMission.Kind#INTEL}. The copy runs no script, has no buttons and listens
 * to nothing, so it cannot pay, progress or change anything: <b>every reward stays on the owner's
 * game and is paid once there.</b>
 *
 * <p><b>Opt-outs</b>, each for a reason (see {@link #COVERED_ELSEWHERE}, {@link #LOCAL_ONLY} and
 * {@link #HOST_WORLD}):
 * <ul>
 *   <li>Missions, bounties, story steps and the commission never take this path, whatever their
 *       state: they are {@code MISSION_SET}'s, which owns their rewards and their one-holder rule
 *       ({@link #isMissionPath}).</li>
 *   <li>Kinds another co-op path already shares, so they would show twice.</li>
 *   <li>Kinds that are about one install or one player's own screen.</li>
 *   <li>From the guest, the world events the host's game simulates: the guest's spawners for them
 *       are suppressed, so a guest copy is a stale or diverged leftover, and the host's is the one
 *       both players see.</li>
 * </ul>
 *
 * <p><b>Once each.</b> When this game holds the same entry itself (the same class about the same
 * thing, {@link #subjectKey}), its own copy is the one shown and the partner's is not
 * ({@link #visibleHere}). Both games apply the same rule, so each player sees one entry.
 */
public final class CoopIntelShareRules {

    private CoopIntelShareRules() {
    }

    /** Intel entries one side sends; a long campaign holds a few hundred, most of them old. */
    public static final int MAX_RECORDS = 120;
    /** Characters one side's intel set may use, beside {@link CoopSharedMission#MAX_SET_CHARS}. */
    public static final int MAX_SET_CHARS = 250_000;
    /** Entries whose words are drawn again per poll; the rest keep their last words until later. */
    public static final int MAX_DRAWS_PER_POLL = 12;
    /** How often one intel entry's words are drawn again when nothing else changed. */
    public static final long TEXT_REFRESH_MILLIS = 30_000L;
    /** A partner entry this new (in-game days since its owner saw it) arrives with a notification. */
    public static final float NEWS_DAYS = 1f;

    /**
     * Kinds another co-op path already shows on both games: contacts ({@code coop.sharedContacts}),
     * the event meters (the colony crisis meter, {@code coop.sharedCrisisMeter}, and the topography
     * survey, {@code coop.sharedTopography}, are both {@code BaseEventIntel}), pirate and Pather bases
     * and their activity ({@code BASE_SET}), the Pather cells on the guest's markets
     * ({@code CoopMirroredCellsIntel}), NPC wars ({@code CoopHostilities}), support fleets
     * ({@code CoopSupportFleets}), warning beacons (shared knowledge adds the beacon's own entry), and
     * the commission (a mission, but listed here too because Nexerelin's subclass carries no tag).
     */
    static final Set<String> COVERED_ELSEWHERE = Set.of(
            "ContactIntel", "BaseEventIntel", "PirateBaseIntel", "LuddicPathBaseIntel", "PirateActivityIntel",
            "LuddicPathCellsIntel", "FactionHostilityIntel", "SupportFleetIntel", "WarningBeaconIntel",
            "FactionCommissionIntel");

    /**
     * Kinds that belong to one install or to one player's own screen: transient notifications, codex
     * and simulator unlock news, the tutorial, an officer's promotion offer, Nexerelin's personal
     * settings page and its milestone tracker (each player has one; story points are shared on their
     * own path).
     */
    static final Set<String> LOCAL_ONLY = Set.of(
            "MessageIntel", "NewMessagesIntel", "CodexUpdateIntel", "SimUpdateIntel", "TutorialMissionIntel",
            "PromoteOfficerIntel", "PersonalConfigIntel", "MilestoneTracker");

    /**
     * World events the host's game simulates and the guest's does not (its spawners are on the
     * suppressor's list, or Nexerelin's state arrives from the host): raids, expeditions,
     * inspections and fleet groups, trade fleet departures, decivilisation, and Nexerelin's
     * diplomacy, invasions, rebellions, alliances, market transfers and faction spawns. Shared from
     * the host only.
     */
    static final Set<String> HOST_WORLD = Set.of(
            "RaidIntel", "FleetGroupIntel", "TradeFleetDepartureIntel", "DecivIntel",
            "AllianceIntel", "AllianceVoteIntel", "MarketTransferIntel", "FactionSpawnedOrEliminatedIntel",
            "VictoryScoreboardIntel", "NexPirateActivity", "RespawnBaseIntel");

    /** Nexerelin packages whose entries are host world events, like {@link #HOST_WORLD}. */
    static final List<String> HOST_WORLD_PACKAGES = List.of(
            "exerelin.campaign.intel.diplomacy", "exerelin.campaign.intel.invasion",
            "exerelin.campaign.intel.rebellion", "exerelin.campaign.intel.specialforces",
            "exerelin.campaign.intel.defensefleet", "exerelin.campaign.intel.fleets",
            "exerelin.campaign.intel.raid", "exerelin.campaign.intel.satbomb",
            "exerelin.campaign.intel.hostileactivity");

    /** Why an entry is or is not shared; the log and the bridge name it. */
    public enum Verdict {
        SHARE,
        HIDDEN,
        MOD_OWN,
        MISSION_PATH,
        COVERED_ELSEWHERE,
        LOCAL_ONLY,
        HOST_WORLD;

        public boolean shares() {
            return this == SHARE;
        }
    }

    /**
     * Whether this game sends {@code facts}' entry to the partner. {@code coveredElsewhere} is the
     * live check that another path already carries this very entry (on the host, a raid on a player
     * colony is the guest's expedition warning).
     */
    public static Verdict classify(CoopMissionRules.IntelFacts facts, boolean localIsHost, boolean coveredElsewhere) {
        if (facts == null || facts.hidden() || facts.ended()) {
            return Verdict.HIDDEN;
        }
        String pkg = facts.packageName() == null ? "" : facts.packageName();
        if (pkg.equals("coop") || pkg.startsWith("coop.")) {
            return Verdict.MOD_OWN;
        }
        if (isMissionPath(facts)) {
            return Verdict.MISSION_PATH;
        }
        List<String> chain = chain(facts);
        if (coveredElsewhere || anyIn(chain, COVERED_ELSEWHERE)) {
            return Verdict.COVERED_ELSEWHERE;
        }
        if (anyIn(chain, LOCAL_ONLY)) {
            return Verdict.LOCAL_ONLY;
        }
        if (!localIsHost && (anyIn(chain, HOST_WORLD) || inHostWorldPackage(pkg))) {
            return Verdict.HOST_WORLD;
        }
        return Verdict.SHARE;
    }

    /**
     * Whether the entry is the shared missions' to carry: anything {@link CoopMissionRules#classify}
     * shares, and also every mission class or mission tag in any state (an intel-board offer still
     * posted is the mission pool's, not a report), so no job ever travels on two paths.
     */
    public static boolean isMissionPath(CoopMissionRules.IntelFacts facts) {
        if (facts == null) {
            return false;
        }
        if (CoopMissionRules.classify(facts) != null) {
            return true;
        }
        if (anyIn(chain(facts), CoopMissionRules.MISSION_CLASSES) || chain(facts).contains("BaseCustomBounty")) {
            return true;
        }
        Collection<String> tags = facts.tags() == null ? List.of() : facts.tags();
        return tags.contains(CoopMissionRules.TAG_MISSIONS) || tags.contains(CoopMissionRules.TAG_ACCEPTED)
                || tags.contains(CoopMissionRules.TAG_BOUNTY) || tags.contains(CoopMissionRules.TAG_STORY)
                || tags.contains(CoopMissionRules.TAG_COMMISSION);
    }

    static boolean inHostWorldPackage(String pkg) {
        for (String prefix : HOST_WORLD_PACKAGES) {
            if (pkg.equals(prefix) || pkg.startsWith(prefix + ".")) {
                return true;
            }
        }
        return false;
    }

    private static List<String> chain(CoopMissionRules.IntelFacts facts) {
        return facts.classChain() == null ? List.of() : facts.classChain();
    }

    private static boolean anyIn(List<String> chain, Set<String> names) {
        for (String name : chain) {
            if (names.contains(name)) {
                return true;
            }
        }
        return false;
    }

    // ---- Once each -----------------------------------------------------------------------------

    /**
     * What an entry is about, the same on both games for the same entry: its class, its title and
     * the entity its map marker sits on. The intel's own id is not shared between two engines; these
     * three are (entity ids and the seeded world are the same on both, and the title is the entry's
     * own words). Case and spacing do not count.
     */
    public static String subjectKey(String className, String title, String mapEntityId) {
        return norm(className) + "|" + norm(title) + "|" + norm(mapEntityId);
    }

    private static String norm(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /**
     * The partner's intel entries this game shows: every one except those this game already holds
     * itself ({@code localSubjects}, the {@link #subjectKey} of each of this game's own visible
     * entries). Records that are not intel are dropped, so a malformed or mixed set cannot slip a
     * mission past {@code MISSION_SET}'s rules.
     */
    public static List<CoopSharedMission> visibleHere(Collection<CoopSharedMission> partner,
                                                      Collection<String> localSubjects) {
        List<CoopSharedMission> out = new ArrayList<>();
        if (partner == null) {
            return out;
        }
        Set<String> local = localSubjects == null ? Set.of() : Set.copyOf(localSubjects);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (CoopSharedMission record : partner) {
            if (record == null || record.kind() != CoopSharedMission.Kind.INTEL) {
                continue;
            }
            if (!record.subject().isEmpty() && local.contains(record.subject())) {
                continue;
            }
            if (seen.add(record.id())) {
                out.add(record);
            }
        }
        return out;
    }

    /** Only the records of one set's own kind: missions on the mission path, intel on this one. */
    public static List<CoopSharedMission> onlyMissions(Collection<CoopSharedMission> records) {
        List<CoopSharedMission> out = new ArrayList<>();
        if (records != null) {
            for (CoopSharedMission record : records) {
                if (record != null && record.kind() != CoopSharedMission.Kind.INTEL) {
                    out.add(record);
                }
            }
        }
        return out;
    }

    /**
     * Whether a partner entry arrives with vanilla's notification: only news (seen by its owner within
     * {@link #NEWS_DAYS}), so a session start or a reconnect does not pop one line per old report.
     */
    public static boolean announcesOnAdd(boolean active, float daysSinceOwnerSawIt) {
        return active && daysSinceOwnerSawIt >= 0f && daysSinceOwnerSawIt < NEWS_DAYS;
    }
}
