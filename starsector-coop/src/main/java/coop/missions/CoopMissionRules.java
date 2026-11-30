package coop.missions;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Archon track, shared missions: every decision the feature makes, as pure functions of plain facts,
 * so each rule is unit-tested without a game. The live classes ({@link CoopMissionCapture},
 * {@link CoopPartnerBattleCredit}, {@link CoopSharedMissions}) only read the facts and act.
 */
public final class CoopMissionRules {

    private CoopMissionRules() {
    }

    // ---- Which intel entries are missions ------------------------------------------------------

    /** Vanilla's intel tab tags that mean "a job you hold" ({@code Tags.INTEL_*}). */
    static final String TAG_MISSIONS = "Missions";
    static final String TAG_ACCEPTED = "Accepted";
    static final String TAG_BOUNTY = "Bounties";
    static final String TAG_STORY = "Story";
    static final String TAG_COMMISSION = "Commission";

    /**
     * Classes (simple names, the concrete class or any superclass) that are a mission, bounty or
     * story step whatever their tags say. {@code BaseHubMission} is every contact, bar and story
     * mission since 0.95 (an offer is not in the intel manager; an accepted one is);
     * {@code BaseMissionIntel} the older intel-board jobs and the bar delivery.
     */
    static final Set<String> MISSION_CLASSES = Set.of(
            "BaseHubMission", "BaseMissionIntel", "PersonBountyIntel", "SystemBountyIntel",
            "FactionCommissionIntel", "BaseBarEventIntel", "PlanetaryShieldIntel", "ScientistAICoreIntel",
            "TriTachLoanIntel", "BaseHistorianOffer");

    /**
     * Never shared as a mission, even when tagged like one. Contacts are the contact-list work; the
     * colony crisis and topography meters are events, not jobs; bases ride the base set
     * ({@code BASE_SET}) and their bounty is paid through the partner battle credit; logs and
     * markers are the player's own notes.
     */
    static final Set<String> EXCLUDED_CLASSES = Set.of(
            "ContactIntel", "BaseEventIntel", "PirateBaseIntel", "LuddicPathBaseIntel", "LuddicPathCellsIntel",
            "PirateActivityIntel", "FleetLogIntel", "MessageIntel", "NewMessagesIntel", "CommSnifferIntel",
            "GateIntel", "LuddicShrineIntel", "WarningBeaconIntel", "SupportFleetIntel",
            "TradeFleetDepartureIntel", "FactionHostilityIntel", "PromoteOfficerIntel");

    /** What the capture knows about one intel entry. */
    public record IntelFacts(List<String> classChain, String packageName, Collection<String> tags,
                             boolean hidden, boolean ended, String missionState) {
    }

    /**
     * The kind this entry is shared as, or {@code null} when it is not shared. The mod's own intel
     * (every class under {@code coop.}) is never shared back, or a partner's mirror would echo.
     */
    public static CoopSharedMission.Kind classify(IntelFacts facts) {
        if (facts == null || facts.hidden() || facts.ended()) {
            return null;
        }
        String pkg = facts.packageName() == null ? "" : facts.packageName();
        if (pkg.equals("coop") || pkg.startsWith("coop.")) {
            return null;
        }
        List<String> chain = facts.classChain() == null ? List.of() : facts.classChain();
        for (String name : chain) {
            if (EXCLUDED_CLASSES.contains(name)) {
                return null;
            }
        }
        String state = facts.missionState() == null ? "" : facts.missionState().toUpperCase(Locale.ROOT);
        // An intel-board job still on offer is an offer, not a mission anyone holds.
        if (state.equals("POSTED") || state.equals("CANCELLED")) {
            return null;
        }
        Collection<String> tags = facts.tags() == null ? List.of() : facts.tags();
        boolean byClass = false;
        for (String name : chain) {
            if (MISSION_CLASSES.contains(name)) {
                byClass = true;
                break;
            }
        }
        boolean byTag = tags.contains(TAG_MISSIONS) || tags.contains(TAG_ACCEPTED) || tags.contains(TAG_BOUNTY)
                || tags.contains(TAG_STORY) || tags.contains(TAG_COMMISSION);
        if (!byClass && !byTag) {
            return null;
        }
        if (tags.contains(TAG_STORY)) {
            return CoopSharedMission.Kind.STORY;
        }
        if (chain.contains("FactionCommissionIntel") || tags.contains(TAG_COMMISSION)) {
            return CoopSharedMission.Kind.COMMISSION;
        }
        if (tags.contains(TAG_BOUNTY) || chain.contains("PersonBountyIntel") || chain.contains("SystemBountyIntel")
                || chain.contains("BaseCustomBounty")) {
            return CoopSharedMission.Kind.BOUNTY;
        }
        return CoopSharedMission.Kind.MISSION;
    }

    /**
     * Where the owner's copy is. {@code hubSuccess} is a HubMission's result ({@code null} before it
     * has one), {@code missionState} a {@code BaseMissionIntel}'s state name, {@code bountyResult} a
     * person bounty's result type name; each is empty or null when the intel is not of that kind.
     */
    public static CoopSharedMission.Stage stageOf(boolean ending, Boolean hubSuccess, String missionState,
                                                 String bountyResult) {
        String state = missionState == null ? "" : missionState.toUpperCase(Locale.ROOT);
        switch (state) {
            case "COMPLETED" -> {
                return CoopSharedMission.Stage.COMPLETED;
            }
            case "FAILED" -> {
                return CoopSharedMission.Stage.FAILED;
            }
            case "ABANDONED", "CANCELLED" -> {
                return CoopSharedMission.Stage.ENDED;
            }
            default -> {
            }
        }
        String bounty = bountyResult == null ? "" : bountyResult.toUpperCase(Locale.ROOT);
        if (bounty.startsWith("END_PLAYER")) {
            return CoopSharedMission.Stage.COMPLETED;
        }
        if (bounty.equals("END_TIME")) {
            return CoopSharedMission.Stage.EXPIRED;
        }
        if (bounty.equals("END_OTHER")) {
            return CoopSharedMission.Stage.ENDED;
        }
        if (hubSuccess != null) {
            return hubSuccess ? CoopSharedMission.Stage.COMPLETED : CoopSharedMission.Stage.FAILED;
        }
        return ending ? CoopSharedMission.Stage.ENDED : CoopSharedMission.Stage.ACTIVE;
    }

    /**
     * The id a mission travels under: the owner's intel class and the moment its player first saw it
     * (vanilla saves that timestamp with the intel, so the id survives a save and reload).
     * {@code ordinal} tells apart entries of one class made visible in the same frame (system bounties
     * posted at once), counted in the intel manager's own order, which a save also keeps.
     */
    public static String missionId(String className, long visibleAt, int ordinal) {
        String base = (className == null || className.isEmpty() ? "intel" : className) + "@" + Math.max(0L, visibleAt);
        return ordinal <= 0 ? base : base + "#" + (ordinal + 1);
    }

    /**
     * Splits what the owner's {@code createIntelInfo} drew into the list title (vanilla's first line
     * is the entry's name) and the bullets under it.
     */
    public record ListText(String title, List<CoopMissionLine> bullets) {
    }

    public static ListText splitListInfo(List<CoopMissionLine> lines, String fallbackTitle) {
        String title = "";
        List<CoopMissionLine> bullets = new java.util.ArrayList<>();
        if (lines != null) {
            for (CoopMissionLine line : lines) {
                if (line == null || line.text().isBlank()) {
                    continue;
                }
                if (title.isEmpty() && line.kind() != CoopMissionLine.Kind.BULLET) {
                    title = line.text().trim();
                    continue;
                }
                bullets.add(line);
            }
        }
        if (title.isEmpty()) {
            title = fallbackTitle == null ? "" : fallbackTitle.trim();
        }
        return new ListText(title.isEmpty() ? "Mission" : title, bullets);
    }

    // ---- One contract, one holder --------------------------------------------------------------

    /**
     * Whether {@code partner} is the same contract as a mission this game holds: the same contact's
     * same job ({@code HubMission.getMissionId}, the spec id, and the giver's person id) at the same
     * place when both name one. Both players see the same first offers from a shared contact (the
     * board is seeded from the shared bar seed), so without this both could take it and be paid
     * twice for one job. The place keeps two different jobs of one kind from one contact apart.
     */
    public static boolean sameContract(String localGiverId, String localSpec, String localMapEntityId,
                                       CoopSharedMission partner) {
        return sameContract(localGiverId, "", localSpec, localMapEntityId, partner);
    }

    /**
     * {@link #sameContract(String, String, String, CoopSharedMission)}, with the giver also matched
     * by name (#56): market people and contacts are minted per engine ({@code Misc.genUID()} is a
     * per-sector counter), so the same officer usually has a different person id on each game, and
     * an id-only match let both players run and be paid for one job.
     */
    public static boolean sameContract(String localGiverId, String localGiverName, String localSpec,
                                       String localMapEntityId, CoopSharedMission partner) {
        if (partner == null || !partner.isActive() || partner.kind() == CoopSharedMission.Kind.STORY) {
            return false;
        }
        if (localGiverId == null || localGiverId.isEmpty() || localSpec == null || localSpec.isEmpty()) {
            return false;
        }
        if (!localSpec.equals(partner.missionSpec())) {
            return false;
        }
        if (!localGiverId.equals(partner.giverId()) && !sameName(localGiverName, partner.giverName())) {
            return false;
        }
        String here = localMapEntityId == null ? "" : localMapEntityId;
        return here.isEmpty() || partner.mapEntityId().isEmpty() || here.equals(partner.mapEntityId());
    }

    private static boolean sameName(String a, String b) {
        String x = a == null ? "" : a.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        String y = b == null ? "" : b.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        return !x.isEmpty() && x.equals(y);
    }

    /**
     * Whether this game keeps its copy of a contract both players took. The earlier acceptance keeps
     * it; on a tie (or when a time is unknown) the host's copy stands. Both games evaluate the same
     * rule on the same two facts, so exactly one copy survives.
     */
    public static boolean keepLocalCopy(long localAcceptedAt, long partnerAcceptedAt, boolean localIsHost) {
        if (localAcceptedAt > 0L && partnerAcceptedAt > 0L && localAcceptedAt != partnerAcceptedAt) {
            return localAcceptedAt < partnerAcceptedAt;
        }
        return localIsHost;
    }

    // ---- The partner's battle, on the host -----------------------------------------------------

    /** Where a battle listener was found: on one of the battle's fleets, or the global list. */
    public enum ListenerScope {
        ON_FLEET,
        GLOBAL
    }

    /**
     * Fork issue #112: vanilla global battle listeners that are not intel but carry crisis or deal
     * logic, and are safe to tell about the partner's battle. Each returns at once unless
     * {@code battle.isPlayerInvolved()}, then reads only {@code getNonPlayerSideSnapshot()} and the
     * snapshot losses, which {@code CoopPartnerBattle} provides for the partner's fight. The guest
     * has no copy of either (the colony crisis and the protection deal are the host's), so the
     * partner's battle would otherwise count nowhere.
     * <ul>
     *   <li>{@code TriTachyonHostileActivityFactor}: destroying Tri-Tachyon commerce raiders and
     *       traders serving a Tri-Tachyon colony adds progress toward ending the commerce raiding.</li>
     *   <li>{@code HA_CMD$StationKingScript}: attacking the fleets of a pirate base the faction pays
     *       for protection ends the deal (with a null dialog it only skips the text panel).</li>
     * </ul>
     */
    public static final Set<String> GLOBAL_NON_INTEL_TOLD = Set.of(
            "com.fs.starfarer.api.impl.campaign.intel.events.TriTachyonHostileActivityFactor",
            "com.fs.starfarer.api.impl.campaign.rulecmd.HA_CMD$StationKingScript");

    /** Nexerelin's story-point milestones; see {@link #notifies}. */
    public static final String NEX_MILESTONES = "exerelin.campaign.intel.MilestoneTracker";

    /**
     * Whether the host tells this listener about the partner's battle. Intel entries only (missions,
     * bounties, the commission, the colony crisis): they are the listeners that pay or progress, and
     * they are what vanilla would have told had the host fought the battle itself. On a quest fleet
     * ({@code $missionImportant}) every listener counts, so a mod's quest logic that is not an intel
     * class still hears about its fleet. Never the mod's own classes, never the person bounty (its
     * own credit path runs first and pays it), never the topography meter (its progress is shared
     * on its own path, so counting the partner's battle here would count it twice), and never
     * Nexerelin's milestone tracker ({@link #NEX_MILESTONES}): it is an intel that awards story
     * points for "first battle", "first capital kill" and the like, the partner's own tracker already
     * awards them for the partner's battle, and story points are shared, so the host's copy hearing
     * the same battle would pay the same milestone twice. A short list of vanilla global listeners
     * that are not intel is told as well ({@link #GLOBAL_NON_INTEL_TOLD}, fork issue #112).
     */
    public static boolean notifies(ListenerScope scope, String className, boolean isIntel,
                                   boolean fleetMissionImportant) {
        String name = className == null ? "" : className;
        if (name.startsWith("coop.")) {
            return false;
        }
        String simple = name.substring(name.lastIndexOf('.') + 1);
        if (simple.equals("PersonBountyIntel") || simple.equals("HyperspaceTopographyEventIntel")
                || name.equals(NEX_MILESTONES)) {
            return false;
        }
        if (isIntel) {
            return true;
        }
        if (scope == ListenerScope.GLOBAL && GLOBAL_NON_INTEL_TOLD.contains(name)) {
            return true;
        }
        return scope == ListenerScope.ON_FLEET && fleetMissionImportant;
    }

    /**
     * Vanilla's {@code HubMissionWithTriggers.triggerFleetAddDefeatTriggerPermanent} sends a beaten
     * fleet home; it advances nothing, so a fleet whose only trigger is that one is not story-locked.
     */
    static final String GO_AWAY_TRIGGER = "GoAwayAfterDefeatTrigger";

    /**
     * Whether only the owner may start a battle against this fleet: it carries a vanilla defeat
     * trigger, which vanilla fires as a rules dialog on the victory screen of the game that fought
     * it. On the partner's game that dialog has no mission to talk to, so a partner's win would
     * despawn the fleet with the story step never taken.
     */
    public static boolean storyLocked(Collection<String> defeatTriggers) {
        if (defeatTriggers == null) {
            return false;
        }
        for (String trigger : defeatTriggers) {
            if (trigger != null && !trigger.isEmpty() && !trigger.equals(GO_AWAY_TRIGGER)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the partner won its battle; the result carries vanilla's {@code WIN} / {@code LOSS}. */
    public static boolean partnerWon(String outcome) {
        String o = outcome == null ? "" : outcome.trim().toUpperCase(Locale.ROOT);
        if (o.contains("DISENGAGE") || o.contains("LOSS") || o.contains("LOSE") || o.contains("DEFEAT")) {
            return false;
        }
        return o.contains("WIN") || o.contains("VICTOR");
    }

    /**
     * Which side of the partner's battle a host fleet the result names was on. The result lists every
     * host fleet in the fight without its side; one that is neither hostile to the player nor made
     * hostile by a mission fought beside the partner (an escort, an ally that joined).
     */
    public static boolean onPartnerSide(boolean hostileToPlayer, boolean madeHostile) {
        return !hostileToPlayer && !madeHostile;
    }

    /** {@code CREDITS_GRANT} reason for a payout forwarded to the partner with separate wallets. */
    public static String grantReason(String battleId) {
        String reason = coop.campaign.CoopCreditTransfer.REASON_MISSION + ":" + (battleId == null ? "" : battleId);
        return reason.length() <= 64 ? reason : reason.substring(0, 64);
    }

    /** Separate wallets: a payout the host's listeners made for the partner's battle goes on to them. */
    public static boolean forwardsPayout(long paid, boolean treasuryShared) {
        return paid > 0L && !treasuryShared;
    }
}
