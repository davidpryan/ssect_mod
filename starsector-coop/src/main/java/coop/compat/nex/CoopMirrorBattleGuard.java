package coop.compat.nex;

import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import coop.fleet.CoopMirrorTags;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.List;

/**
 * Puts mirrors back out of a battle that pulled them in (Archon track, {@code coop.nexerelinCompat}).
 *
 * <p><b>Why.</b> A mirror is a copy of a fleet the other engine owns: an NPC fleet on the guest, the
 * partner's fleet on either side. Its only shield against vanilla's battle pull-in is
 * {@code FLEET_IGNORES_OTHER_FLEETS}, which vanilla checks first. Nexerelin's
 * {@code NexFleetInteractionDialogPluginImpl.shouldPullInFleet} pulls in any fleet whose AI has no
 * current assignment <em>before</em> it reads that flag, and mirrors have no assignments, so on the
 * guest every mirror within join range joined the guest's battle. Their losses were applied to a copy,
 * the host never heard, and the fleet came back whole on the next snapshot.
 *
 * <p><b>What it does.</b> While the local player's fleet is in a battle, any mirror in that battle that
 * is not the fleet the dialog was opened with, and whose owner has not invited it
 * ({@link CoopMirrorTags#ALLY_ALLOWED_FLAG}, Phase 33's {@code coop_ally}), leaves it. The host's
 * threat watcher already does this for the partner's mirror; this covers NPC mirrors on the guest and
 * the host's mirror there. Both roles, every frame, cheap: a battle has a handful of fleets.
 *
 * <p>It acts only while an interaction dialog is open, because that is when pull-in happens and the
 * dialog's target is how the engaged fleet is told apart. The dialog may still list the fleet as
 * joining for the frame before this runs; the battle that resolves does not have it.
 */
public final class CoopMirrorBattleGuard {

    /** What the guard knows about one fleet in the player's battle. */
    public record FleetFacts(boolean localPlayer, boolean dialogTarget, boolean mirror,
                             boolean allyAllowed) {
    }

    private int ejected;

    /** Indexes, into {@code fleets}, of the fleets that must leave. */
    public static List<Integer> toEject(List<FleetFacts> fleets) {
        List<Integer> out = new ArrayList<>();
        if (fleets == null) {
            return out;
        }
        for (int i = 0; i < fleets.size(); i++) {
            FleetFacts facts = fleets.get(i);
            if (facts != null && facts.mirror() && !facts.localPlayer() && !facts.dialogTarget()
                    && !facts.allyAllowed()) {
                out.add(i);
            }
        }
        return out;
    }

    /** One frame. Never throws. */
    public void tick(SectorAPI sector) {
        if (sector == null) {
            return;
        }
        try {
            CampaignFleetAPI player = sector.getPlayerFleet();
            BattleAPI battle = player == null ? null : player.getBattle();
            if (battle == null) {
                return;
            }
            SectorEntityToken target = dialogTarget(sector);
            if (target == null) {
                // Pull-in happens while the battle dialog is open. Without one there is no way to
                // tell the fleet the player engaged from the ones dragged along, so do nothing.
                return;
            }
            List<CampaignFleetAPI> fleets = new ArrayList<>(battle.getBothSides());
            List<FleetFacts> facts = new ArrayList<>(fleets.size());
            for (CampaignFleetAPI fleet : fleets) {
                facts.add(factsOf(fleet, player, target, battle));
            }
            for (int index : toEject(facts)) {
                CampaignFleetAPI fleet = fleets.get(index);
                if (fleet.getBattle() != battle) {
                    continue;
                }
                battle.leave(fleet, false);
                ejected++;
                CoopLog.warn(CoopMirrorBattleGuard.class, "Coop put mirror " + fleet.getId()
                        + " back out of the local battle (eject #" + ejected + "): a battle dialog"
                        + " pulled it in past FLEET_IGNORES_OTHER_FLEETS");
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopMirrorBattleGuard.class, "Coop mirror battle guard failed", ex);
        }
    }

    public int ejectedCount() {
        return ejected;
    }

    private static FleetFacts factsOf(CampaignFleetAPI fleet, CampaignFleetAPI player,
                                      SectorEntityToken target, BattleAPI battle) {
        MemoryAPI memory = fleet == null ? null : fleet.getMemoryWithoutUpdate();
        boolean mirror = memory != null && (memory.getBoolean(CoopMirrorTags.PLAYER_MIRROR_TAG)
                || memory.contains(CoopMirrorTags.NPC_MIRROR_TAG));
        boolean ally = memory != null && memory.getBoolean(CoopMirrorTags.ALLY_ALLOWED_FLAG);
        // Issue #51: a friendly NPC mirror coop.friendlyFleetsJoinGuestBattles opened to the pull-in
        // stays, but only on the player's own side; on the other side it is ejected as before.
        if (!ally && memory != null && memory.getBoolean(CoopMirrorTags.NPC_JOIN_ALLOWED_FLAG)) {
            ally = onPlayerSide(battle, fleet, player);
        }
        return new FleetFacts(fleet == player, fleet != null && fleet == target, mirror, ally);
    }

    private static boolean onPlayerSide(BattleAPI battle, CampaignFleetAPI fleet, CampaignFleetAPI player) {
        try {
            return battle != null && fleet != null && player != null && battle.isOnPlayerSide(fleet);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    private static SectorEntityToken dialogTarget(SectorAPI sector) {
        try {
            InteractionDialogAPI dialog = sector.getCampaignUI() == null ? null
                    : sector.getCampaignUI().getCurrentInteractionDialog();
            return dialog == null ? null : dialog.getInteractionTarget();
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }
}
