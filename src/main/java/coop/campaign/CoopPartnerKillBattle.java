package coop.campaign;

import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.EngagementResultForFleetAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import org.lwjgl.util.vector.Vector2f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Archon track, shared host bounties: the battle the partner fought on its own game, described to
 * the host's {@code PersonBountyIntel.reportBattleOccurred} so the bounty pays through its own code
 * (credits, reputation, "Bounty Completed", the shared bounty level, the fleet sent home).
 *
 * <p>Vanilla pays when {@code isPlayerInvolved()}, {@code isInvolved(target)} and
 * {@code !onPlayerSide(target)} all hold and the flagship with the bounty's person aboard is gone. The
 * partner is the shared faction's other player, so on the host this reads as the player's side
 * against the target: side one is the host's player fleet, side two the target.
 *
 * <p>Handed to that one listener and nothing else. It is never registered with the engine, never
 * passed to {@code SectorAPI.reportBattleOccurred}, and changes no fleet: every mutator is a no-op.
 */
final class CoopPartnerKillBattle implements BattleAPI {

    private final CampaignFleetAPI player;
    private final CampaignFleetAPI target;

    CoopPartnerKillBattle(CampaignFleetAPI player, CampaignFleetAPI target) {
        this.player = player;
        this.target = target;
    }

    private List<CampaignFleetAPI> playerSide() {
        return player == null ? new ArrayList<>() : new ArrayList<>(List.of(player));
    }

    private List<CampaignFleetAPI> targetSide() {
        return target == null ? new ArrayList<>() : new ArrayList<>(List.of(target));
    }

    private List<CampaignFleetAPI> both() {
        List<CampaignFleetAPI> all = playerSide();
        all.addAll(targetSide());
        return all;
    }

    private boolean isPlayerFleet(CampaignFleetAPI fleet) {
        return fleet != null && fleet == player;
    }

    private boolean isTarget(CampaignFleetAPI fleet) {
        return fleet != null && fleet == target;
    }

    private List<CampaignFleetAPI> sideOf(CampaignFleetAPI fleet) {
        if (isPlayerFleet(fleet)) {
            return playerSide();
        }
        return isTarget(fleet) ? targetSide() : new ArrayList<>();
    }

    private List<CampaignFleetAPI> otherSideOf(CampaignFleetAPI fleet) {
        if (isPlayerFleet(fleet)) {
            return targetSide();
        }
        return isTarget(fleet) ? playerSide() : new ArrayList<>();
    }

    // ---- What reportBattleOccurred reads ---------------------------------------------------------

    @Override public boolean isPlayerInvolved() { return true; }
    @Override public boolean isPlayerInvolvedAtStart() { return true; }
    @Override public boolean isInvolved(CampaignFleetAPI test) { return isPlayerFleet(test) || isTarget(test); }
    @Override public boolean onPlayerSide(CampaignFleetAPI fleet) { return isPlayerFleet(fleet); }
    @Override public boolean isOnPlayerSide(CampaignFleetAPI participantOrCombined) { return isPlayerFleet(participantOrCombined); }
    @Override public float getPlayerInvolvementFraction() { return 1f; }
    @Override public boolean isDone() { return true; }
    @Override public boolean wasFleetDefeated(CampaignFleetAPI fleet, CampaignFleetAPI primaryWinner) { return isTarget(fleet); }
    @Override public boolean wasFleetVictorious(CampaignFleetAPI fleet, CampaignFleetAPI primaryWinner) { return isPlayerFleet(fleet); }

    // ---- Sides -----------------------------------------------------------------------------------

    @Override public List<CampaignFleetAPI> getSideOne() { return playerSide(); }
    @Override public List<CampaignFleetAPI> getSideTwo() { return targetSide(); }
    @Override public List<CampaignFleetAPI> getPlayerSide() { return playerSide(); }
    @Override public List<CampaignFleetAPI> getNonPlayerSide() { return targetSide(); }
    @Override public List<CampaignFleetAPI> getBothSides() { return both(); }
    @Override public List<CampaignFleetAPI> getSideFor(CampaignFleetAPI participantOrCombined) { return sideOf(participantOrCombined); }
    @Override public List<CampaignFleetAPI> getOtherSideFor(CampaignFleetAPI participantOrCombined) { return otherSideOf(participantOrCombined); }
    @Override public List<CampaignFleetAPI> getSide(BattleSide side) { return side == BattleSide.ONE ? playerSide() : side == BattleSide.TWO ? targetSide() : new ArrayList<>(); }
    @Override public List<CampaignFleetAPI> getOtherSide(BattleSide side) { return side == BattleSide.ONE ? targetSide() : side == BattleSide.TWO ? playerSide() : new ArrayList<>(); }
    @Override public List<CampaignFleetAPI> getFleetsFor(EngagementResultForFleetAPI side) { return new ArrayList<>(); }
    @Override public boolean isPlayerSide(EngagementResultForFleetAPI side) { return false; }
    @Override public boolean isPlayerSide(List<CampaignFleetAPI> side) { return side != null && side.contains(player); }
    @Override public boolean isPlayerPrimary() { return true; }
    @Override public boolean onSameSide(CampaignFleetAPI one, CampaignFleetAPI two) { return one != null && one == two; }
    @Override public boolean knowsWhoPlayerIs(List<CampaignFleetAPI> side) { return true; }
    @Override public BattleSide pickSide(CampaignFleetAPI fleet) { return isPlayerFleet(fleet) ? BattleSide.ONE : isTarget(fleet) ? BattleSide.TWO : BattleSide.NO_JOIN; }
    @Override public BattleSide pickSide(CampaignFleetAPI fleet, boolean considerPlayerTransponderStatus) { return pickSide(fleet); }

    @Override public CampaignFleetAPI getPrimary(List<CampaignFleetAPI> side) { return side == null || side.isEmpty() ? null : side.get(0); }
    @Override public CampaignFleetAPI getPrimary(List<CampaignFleetAPI> side, boolean nonPlayer) { return getPrimary(side); }
    @Override public CampaignFleetAPI getCombinedOne() { return player; }
    @Override public CampaignFleetAPI getCombinedTwo() { return target; }
    @Override public CampaignFleetAPI getCombinedFor(CampaignFleetAPI participantOrCombined) { return participantOrCombined; }
    @Override public CampaignFleetAPI getPlayerCombined() { return player; }
    @Override public CampaignFleetAPI getNonPlayerCombined() { return target; }
    @Override public CampaignFleetAPI getCombined(BattleSide side) { return side == BattleSide.ONE ? player : side == BattleSide.TWO ? target : null; }
    @Override public CampaignFleetAPI getOtherSideCombined(BattleSide side) { return side == BattleSide.ONE ? target : side == BattleSide.TWO ? player : null; }
    @Override public CampaignFleetAPI getSourceFleet(FleetMemberAPI member) { return null; }
    @Override public CampaignFleetAPI getClosestInvolvedFleetTo(CampaignFleetAPI fleet) { return isPlayerFleet(fleet) ? target : player; }
    @Override public Map<FleetMemberAPI, CampaignFleetAPI> getMemberSourceMap() { return Collections.emptyMap(); }

    // ---- Snapshots: the same two fleets ----------------------------------------------------------

    @Override public boolean hasSnapshots() { return true; }
    @Override public List<CampaignFleetAPI> getSnapshotSideOne() { return playerSide(); }
    @Override public List<CampaignFleetAPI> getSnapshotSideTwo() { return targetSide(); }
    @Override public List<CampaignFleetAPI> getSnapshotSideFor(CampaignFleetAPI participantOrCombined) { return sideOf(participantOrCombined); }
    @Override public List<CampaignFleetAPI> getSnapshotFor(List<CampaignFleetAPI> side) { return side == null ? new ArrayList<>() : new ArrayList<>(side); }
    @Override public List<CampaignFleetAPI> getSnapshotBothSides() { return both(); }
    @Override public List<CampaignFleetAPI> getOtherSideSnapshotFor(CampaignFleetAPI participantOrCombined) { return otherSideOf(participantOrCombined); }
    @Override public List<CampaignFleetAPI> getPlayerSideSnapshot() { return playerSide(); }
    @Override public List<CampaignFleetAPI> getNonPlayerSideSnapshot() { return targetSide(); }

    // ---- Stations: none --------------------------------------------------------------------------

    @Override public boolean isStationInvolved() { return false; }
    @Override public boolean isStationInvolvedOnPlayerSide() { return false; }
    @Override public boolean isStationInvolved(List<CampaignFleetAPI> side) { return false; }
    @Override public List<CampaignFleetAPI> getStationSide() { return new ArrayList<>(); }

    // ---- Everything that would change a fleet or the battle: no-ops ------------------------------

    @Override public void genCombined() { }
    @Override public void genCombinedDoNotRemoveEmpty() { }
    @Override public void genCombined(boolean withStation) { }
    @Override public void uncombine() { }
    @Override public boolean canJoin(CampaignFleetAPI fleet) { return false; }
    @Override public boolean join(CampaignFleetAPI fleet) { return false; }
    @Override public boolean join(CampaignFleetAPI fleet, BattleSide side) { return false; }
    @Override public void removeEmptyFleets() { }
    @Override public void leave(CampaignFleetAPI fleet, boolean engagedInHostilities) { }
    @Override public void takeSnapshots() { }
    @Override public void applyVisibilityMod(CampaignFleetAPI fleet) { }
    @Override public void finish(BattleSide winner) { }
    @Override public void finish(BattleSide winner, boolean engagedInHostilities) { }
    @Override public void setPlayerInvolvedAtStart(boolean playerInvolvedAtStart) { }
    @Override public void setPlayerInvolvementFraction(float playerInvolvementFraction) { }
    @Override public long getSeed() { return 0L; }
    @Override public Vector2f computeCenterOfMass() { return new Vector2f(); }
}
