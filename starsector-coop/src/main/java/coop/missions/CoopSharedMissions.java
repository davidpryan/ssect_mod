package coop.missions;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.impl.campaign.intel.SystemBountyIntel;
import com.fs.starfarer.api.impl.campaign.missions.hub.BaseHubMission;
import coop.combat.CoopBattleResult;
import coop.util.CoopLog;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Archon track, shared missions ({@code coop.sharedMissions}): the one object the campaign replicator
 * owns for the feature. Both games run it the same way, because each player's game holds the
 * missions its own player took:
 *
 * <ul>
 *   <li><b>Send.</b> Every {@link CoopSharedMissionSync#POLL_INTERVAL_MILLIS}, read this game's own
 *       missions ({@link CoopMissionCapture}) and send the whole set as {@code MISSION_SET} when it
 *       changed. Turned off mid-session, one empty set clears what the partner shows.</li>
 *   <li><b>Show.</b> Turn the partner's set into {@link CoopSharedMissionIntel} entries, and on the
 *       guest make the host's mission targets in its location as hostile as the host's mission made
 *       them.</li>
 *   <li><b>One contract, one holder.</b> When both players took the same job from the same contact,
 *       the one who took it second hands it back ({@link CoopMissionRules#keepLocalCopy}).</li>
 *   <li><b>The partner's battles count</b> (host only): {@link CoopPartnerBattleCredit}.</li>
 *   <li><b>Story fights</b> (guest only): {@link #storyLocked} keeps the engagement shield up on a
 *       host story fleet so the host, whose game runs the scene after it, is the one who starts it.</li>
 * </ul>
 */
public final class CoopSharedMissions {

    /** What the feature needs from the session; the replicator implements it. */
    public interface Link {
        /** Session active and connected. */
        boolean active();

        boolean isHost();

        String localPlayerId();

        long nowMillis();

        /** Sends this side's whole set; the empty string is the empty set. */
        void send(String encodedSet);

        void feed(String line);

        /** {@code coop.sharedMissions} in force. */
        boolean policyOn();

        /** {@code coop.guestQuests} in force: the host's person bounties ride {@code BOUNTY_SET}. */
        boolean bountiesShared();

        boolean treasuryShared();

        void forwardPayout(int amount, String reason);

        /** Runs an intel change that the replicator must not read back as a local event. */
        void guarded(Runnable change);
    }

    private final CoopMissionCapture capture = new CoopMissionCapture();
    private final CoopPartnerBattleCredit credit = new CoopPartnerBattleCredit();
    private long nextPollAtMillis;
    private long nextReconcileAtMillis;
    private long nextStyleAtMillis;
    private String lastSentHash = "";
    private List<CoopSharedMission> ownSent = List.of();
    private List<CoopSharedMission> partner = List.of();
    private boolean partnerReceived;
    private CoopSharedMissionSync.TargetStyle style = CoopSharedMissionSync.TargetStyle.NONE;
    private final Set<String> handedBack = new HashSet<>();
    private final Set<String> lockNoticeShown = new HashSet<>();
    private boolean guestCleanupDone;

    /** Session start or resume: resend the whole set, reconcile at once, forget per-session state. */
    public void sessionStart() {
        nextPollAtMillis = 0L;
        nextReconcileAtMillis = 0L;
        nextStyleAtMillis = 0L;
        lastSentHash = "";
        capture.reset();
        lockNoticeShown.clear();
        guestCleanupDone = false;
    }

    /** Session end: the partner's entries go, and nothing of this session is kept. */
    public void dispose(SectorAPI sector, String localPlayerId) {
        try {
            IntelManagerAPI intel = sector == null ? null : sector.getIntelManager();
            if (intel != null) {
                int cleared = new CoopSharedMissionSync.SectorMissionWorld(intel, localPlayerId, false).clearAll();
                if (cleared > 0) {
                    CoopLog.info(CoopSharedMissions.class, "Coop cleared " + cleared + " shared missions on session end");
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedMissions.class, "Failed to clear shared missions", ex);
        }
        sessionStart();
        // The credited-battle ledger outlives a reconnect (a battle the reconcile could not finish
        // comes back after one), and ends with the session.
        credit.reset();
        partner = List.of();
        partnerReceived = false;
        ownSent = List.of();
        style = CoopSharedMissionSync.TargetStyle.NONE;
        handedBack.clear();
    }

    // ---- Every frame -----------------------------------------------------------------------------

    public void tick(Link link, SectorAPI sector) {
        if (link == null || !link.active()) {
            return;
        }
        try {
            long now = link.nowMillis();
            if (now >= nextPollAtMillis) {
                nextPollAtMillis = now + CoopSharedMissionSync.POLL_INTERVAL_MILLIS;
                poll(link, sector, now);
            }
            if (!partnerReceived) {
                return;
            }
            if (!link.isHost() && now >= nextStyleAtMillis) {
                nextStyleAtMillis = now + CoopSharedMissionSync.STYLE_INTERVAL_MILLIS;
                styleTargets(sector);
            }
            if (now >= nextReconcileAtMillis) {
                nextReconcileAtMillis = now + CoopSharedMissionSync.RECONCILE_INTERVAL_MILLIS;
                reconcile(link, sector);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedMissions.class, "Failed to sync coop shared missions", ex);
        }
    }

    private void poll(Link link, SectorAPI sector, long now) {
        if (!link.policyOn()) {
            if (lastSentHash.isEmpty()) {
                return;
            }
            // Turned off mid-session: one empty set clears what the partner shows.
            lastSentHash = "";
            ownSent = List.of();
            link.send("");
            CoopLog.info(CoopSharedMissions.class, "Coop sent an empty MISSION_SET: shared missions are off");
            return;
        }
        if (!link.isHost() && !guestCleanupDone) {
            guestCleanupDone = true;
            endGuestSystemBounties(sector);
        }
        List<CoopSharedMission> mine = capture.capture(sector, link.localPlayerId(),
                link.isHost() && link.bountiesShared(), now);
        if (mine == null) {
            return;
        }
        mine = handBackDuplicates(link, mine);
        String hash = CoopSharedMission.setHash(mine);
        if (hash.equals(lastSentHash)) {
            return;
        }
        lastSentHash = hash;
        ownSent = List.copyOf(mine);
        link.send(CoopSharedMission.encodeSet(mine));
        CoopLog.info(CoopSharedMissions.class, "Coop sent MISSION_SET missions=" + mine.size());
    }

    private void reconcile(Link link, SectorAPI sector) {
        IntelManagerAPI intel = sector == null ? null : sector.getIntelManager();
        if (intel == null) {
            return;
        }
        List<CoopSharedMission> desired = partner;
        link.guarded(() -> {
            CoopSharedMissionSync.Summary summary = CoopSharedMissionSync.apply(
                    new CoopSharedMissionSync.SectorMissionWorld(intel, link.localPlayerId(), link.isHost()), desired);
            if (!summary.isNoOp()) {
                CoopLog.info(CoopSharedMissions.class, "Coop reconciled the partner's missions " + summary);
            }
        });
    }

    private void styleTargets(SectorAPI sector) {
        CampaignFleetAPI player = sector == null ? null : sector.getPlayerFleet();
        if (player == null) {
            return;
        }
        int changed = CoopSharedMissionSync.styleTargets(player.getContainingLocation(), style);
        if (changed > 0) {
            CoopLog.info(CoopSharedMissions.class, "Coop styled " + changed + " flag(s) on the host's mission targets here");
        }
    }

    // ---- Inbound -----------------------------------------------------------------------------

    /** Stores the partner's set; the reconcile runs on the next tick. Throws on a malformed set. */
    public void handle(String encodedSet) {
        partner = List.copyOf(CoopSharedMission.decodeSet(Objects.requireNonNull(encodedSet, "encodedSet")));
        partnerReceived = true;
        style = CoopSharedMissionSync.styleOf(partner);
        nextReconcileAtMillis = 0L;
        nextStyleAtMillis = 0L;
        CoopLog.info(CoopSharedMissions.class, "Coop received MISSION_SET missions=" + partner.size());
    }

    // ---- One contract, one holder --------------------------------------------------------------

    private List<CoopSharedMission> handBackDuplicates(Link link, List<CoopSharedMission> mine) {
        if (partner.isEmpty()) {
            return mine;
        }
        List<CoopSharedMission> out = new ArrayList<>(mine.size());
        for (CoopSharedMission own : mine) {
            CoopSharedMission keep = own;
            if (own.isActive() && !own.giverId().isEmpty() && !handedBack.contains(own.id())) {
                for (CoopSharedMission theirs : partner) {
                    if (!CoopMissionRules.sameContract(own.giverId(), own.missionSpec(), own.mapEntityId(), theirs)
                            || CoopMissionRules.keepLocalCopy(own.acceptedAt(), theirs.acceptedAt(), link.isHost())) {
                        continue;
                    }
                    handedBack.add(own.id());
                    if (handBack(capture.intelFor(own.id()))) {
                        keep = own.withStage(CoopSharedMission.Stage.ENDED);
                        link.feed("Coop: your partner had already taken this job (" + own.title() + "), so your"
                                + " copy was handed back with no penalty. It stays on your intel screen as theirs.");
                        CoopLog.info(CoopSharedMissions.class, "Coop handed back a duplicate contract id=" + own.id()
                                + " spec=" + own.missionSpec() + " giver=" + own.giverId() + " partnerCopy=" + theirs.id());
                    } else {
                        CoopLog.warn(CoopSharedMissions.class, "Coop found a duplicate contract it cannot hand back"
                                + " (no abandon stage) id=" + own.id() + " spec=" + own.missionSpec());
                    }
                    break;
                }
            }
            out.add(keep);
        }
        return out;
    }

    private static final MethodHandle ABANDON_STAGE = abandonStageGetter();

    private static MethodHandle abandonStageGetter() {
        try {
            return MethodHandles.privateLookupIn(BaseHubMission.class, MethodHandles.lookup())
                    .findGetter(BaseHubMission.class, "abandonStage", Object.class);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return null;
        }
    }

    /**
     * Abandons a just-accepted mission through vanilla's own abandon stage, the one its Abandon button
     * moves to; inside vanilla's no-penalty window (a day) that costs nothing.
     */
    static boolean handBack(IntelInfoPlugin intel) {
        if (!(intel instanceof BaseHubMission mission) || ABANDON_STAGE == null) {
            return false;
        }
        try {
            Object stage = ABANDON_STAGE.invoke(mission);
            if (stage == null || mission.isEnded() || mission.isEnding()) {
                return false;
            }
            mission.setImportant(false);
            mission.setCurrentStage(stage, null, null);
            return true;
        } catch (Throwable ex) {
            CoopLog.warn(CoopSharedMissions.class, "Coop could not hand back " + intel.getClass().getName(), ex);
            return false;
        }
    }

    // ---- Guest: the host's system bounties are the ones that count ------------------------------

    /**
     * On the guest, {@code SystemBountyManager} is one of the suppressed spawner scripts, so any
     * {@code SystemBountyIntel} still in a guest save never ages out and would pay the guest's battles
     * a second time beside the host's. With shared missions the host's bounties are the guest's too,
     * so the guest's leftovers end once per session.
     */
    private static void endGuestSystemBounties(SectorAPI sector) {
        try {
            IntelManagerAPI intel = sector == null ? null : sector.getIntelManager();
            List<IntelInfoPlugin> items = intel == null ? null : intel.getIntel(SystemBountyIntel.class);
            if (items == null) {
                return;
            }
            int ended = 0;
            for (IntelInfoPlugin item : new ArrayList<>(items)) {
                if (item instanceof SystemBountyIntel bounty && !bounty.isEnded() && !bounty.isEnding()) {
                    bounty.endImmediately();
                    ended++;
                }
            }
            if (ended > 0) {
                CoopLog.info(CoopSharedMissions.class, "Coop ended " + ended + " guest system bounty(ies);"
                        + " the host's system bounties are shared instead");
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedMissions.class, "Coop could not end the guest's own system bounties", ex);
        }
    }

    // ---- Host: the partner's battles -------------------------------------------------------------

    /** Host, before the reconcile of a guest {@code BATTLE_RESULT}. Never throws. */
    public CoopPartnerBattleCredit.Outcome creditPartnerBattle(Link link, CoopBattleResult result,
                                                               Supplier<SectorAPI> sector) {
        try {
            if (link == null || result == null || !link.isHost() || !link.active() || !link.policyOn()) {
                return null;
            }
            String engaging = result.engagingPlayerId();
            if (engaging.isEmpty() || engaging.equals(link.localPlayerId())) {
                return null;
            }
            CoopPartnerBattleCredit.Outcome outcome = credit.credit(result,
                    new CoopPartnerBattleCredit.SectorBattlefield(sector), link.treasuryShared(), link::forwardPayout);
            if (outcome.credited()) {
                // Show the partner what changed now rather than at the next poll.
                nextPollAtMillis = 0L;
            }
            return outcome;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedMissions.class, "Coop shared mission battle credit failed", ex);
            return null;
        }
    }

    // ---- Guest: story fights -------------------------------------------------------------------

    /**
     * Whether the fleet the player is walking into is a host story fleet only the host may engage.
     * Shows the player why once per fleet.
     */
    public boolean storyLocked(Object engagementTarget, Link link) {
        if (!(engagementTarget instanceof CampaignFleetAPI fleet) || style.locked().isEmpty()) {
            return false;
        }
        String id;
        try {
            id = CoopSharedMissionIntel.mirrorId(fleet);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
        if (id.isEmpty() || !style.locked().contains(id)) {
            return false;
        }
        if (lockNoticeShown.add(id) && link != null) {
            link.feed("Coop: this fight is a step in your partner's story, and the scene after it can only"
                    + " play on their game. Your partner has to start it; you can join them when they do.");
        }
        return true;
    }

    // ---- Reads -----------------------------------------------------------------------------------

    /**
     * This side's value for the periodic state check ({@code CoopStateDigest.Domain.MISSIONS}): the
     * host's missions and then the guest's, each as one short hash, the side's own set as it last
     * sent it and the partner's as it last arrived. Both games end on the same two hashes once every
     * {@code MISSION_SET} has landed. Empty while the rule is off or before the partner's first set.
     */
    public String checkDigest(boolean isHost, boolean policyOn) {
        if (!policyOn || !partnerReceived) {
            return "";
        }
        String own = shortHash(ownSent);
        String theirs = shortHash(partner);
        return isHost ? own + "." + theirs : theirs + "." + own;
    }

    /** The state check's repair: the next poll sends this side's whole set again, changed or not. */
    public void resend() {
        lastSentHash = "";
        nextPollAtMillis = 0L;
    }

    private static String shortHash(List<CoopSharedMission> records) {
        String hash = CoopSharedMission.setHash(records);
        return hash.length() > 16 ? hash.substring(0, 16) : hash;
    }

    /** The partner's set as last received. */
    public List<CoopSharedMission> partnerMissions() {
        return partner;
    }

    /** This side's set as last sent. */
    public List<CoopSharedMission> ownMissions() {
        return ownSent;
    }

    public boolean partnerReceived() {
        return partnerReceived;
    }

    public CoopPartnerBattleCredit credit() {
        return credit;
    }
}
