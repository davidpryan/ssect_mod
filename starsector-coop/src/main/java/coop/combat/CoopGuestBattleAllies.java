package coop.combat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.util.Misc;
import coop.fleet.CoopMirrorTags;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Issue #51, guest side ({@code coop.friendlyFleetsJoinGuestBattles}): lets friendly host fleets join
 * the battles the guest fights, the way they join the host's.
 *
 * <p><b>What kept them out.</b> On the guest every NPC fleet is a mirror of a host fleet, and every
 * mirror carries {@code FLEET_IGNORES_OTHER_FLEETS}, the one flag vanilla's battle pull-in
 * ({@code FleetInteractionDialogPluginImpl.pullInNearbyFleets}, run once when the encounter dialog
 * opens) honours; the per-frame {@code setNoEngaging} shield is never consulted there. So a patrol
 * parked next to the guest only watched.
 *
 * <p><b>What this does.</b> Several times a second, on the guest only and only with the option on, it
 * writes a <em>posture</em> on each NPC mirror in the guest's location, the way Phase 33 writes one on
 * the partner's mirror: a mirror that is not hostile to the player, not a station, not already in a
 * battle and within the battle join range of the guest's fleet has the flag cleared and
 * {@link CoopMirrorTags#NPC_JOIN_ALLOWED_FLAG} set, so vanilla's own pull-in decides (side, sensor
 * range, the fleet AI's {@code wantsToJoin}) exactly as for a real fleet. Every other mirror keeps the
 * flag. While the guest's fleet is in a battle the posture is frozen to that battle: the mirrors on
 * the guest's side stay open and no other mirror is opened.
 *
 * <p>What happens to a mirror once it fought is not here: {@code CoopBattleBridge} names the
 * player-side mirrors at battle start (their mirrors freeze, the host holds the real fleets) and
 * reports their losses with the battle result, which the host applies once
 * ({@code CoopBattleResultReconciler}, keyed by the battle id).
 */
public final class CoopGuestBattleAllies {

    /** Re-evaluation period. Pull-in happens on the frame a dialog opens, so a few Hz is plenty. */
    static final long INTERVAL_MILLIS = 250L;
    /** Measured from the guest's fleet, vanilla measures from the fleet engaged: a little slack. */
    static final float RANGE_MARGIN = 150f;

    /** What the posture decision needs to know about one NPC mirror. */
    public record MirrorFacts(boolean sameLocation, float edgeDistance, float joinRange,
                              boolean hostileToPlayer, boolean stationMode, int members,
                              boolean inAnyBattle, boolean onPlayerSideOfPlayersBattle) {
    }

    /**
     * The posture rule, pure. Off: nobody is open. In a battle: only the mirrors already on the
     * guest's side of it stay open. Otherwise: a friendly, mobile, non-empty mirror in range that is
     * not in a battle of its own.
     */
    public static boolean mayJoin(boolean optionOn, boolean playerInBattle, MirrorFacts f) {
        if (!optionOn || f == null) {
            return false;
        }
        if (playerInBattle) {
            return f.onPlayerSideOfPlayersBattle();
        }
        return f.sameLocation() && !f.hostileToPlayer() && !f.stationMode() && f.members() > 0
                && !f.inAnyBattle() && f.edgeDistance() <= f.joinRange();
    }

    private final Map<CampaignFleetAPI, Boolean> opened = new IdentityHashMap<>();
    private long nextAtMillis;
    private List<String> battleAllyIds = List.of();

    /**
     * One pump frame, guest only. Never throws.
     *
     * @param optionOn the host policy's {@code coop.friendlyFleetsJoinGuestBattles}
     */
    public void tick(SectorAPI sector, boolean optionOn, long nowMillis) {
        if (!optionOn) {
            if (!opened.isEmpty()) {
                closeAll("the option is off");
            }
            battleAllyIds = List.of();
            return;
        }
        if (nowMillis < nextAtMillis) {
            return;
        }
        nextAtMillis = nowMillis + INTERVAL_MILLIS;
        try {
            CampaignFleetAPI player = sector == null ? null : sector.getPlayerFleet();
            LocationAPI location = player == null ? null : player.getContainingLocation();
            if (location == null) {
                closeAll("no player location");
                battleAllyIds = List.of();
                return;
            }
            BattleAPI battle = player.getBattle();
            Set<CampaignFleetAPI> keep = Collections.newSetFromMap(new IdentityHashMap<>());
            LinkedHashSet<String> allies = new LinkedHashSet<>();
            for (CampaignFleetAPI fleet : location.getFleets()) {
                String id = npcMirrorId(fleet);
                if (id.isEmpty()) {
                    continue;
                }
                MirrorFacts facts = factsOf(fleet, player, battle);
                if (battle != null && facts.onPlayerSideOfPlayersBattle()) {
                    allies.add(id);
                }
                if (mayJoin(true, battle != null, facts)) {
                    keep.add(fleet);
                    open(fleet);
                }
            }
            for (CampaignFleetAPI fleet : new ArrayList<>(opened.keySet())) {
                if (!keep.contains(fleet)) {
                    close(fleet);
                }
            }
            battleAllyIds = List.copyOf(allies);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopGuestBattleAllies.class, "Coop friendly-fleet join pass failed", ex);
        }
    }

    /**
     * The host {@code coopFleetId}s of the NPC mirrors on the guest's side of its current battle, as
     * of the last pass; empty out of battle. The pump holds their roster rebuilds while the encounter
     * dialog is open, before the battle bridge's freeze takes over at the first combat frame.
     */
    public List<String> battleAllyIds() {
        return battleAllyIds;
    }

    /** Puts the pull-in shield back on every mirror this opened (session end, option off). */
    public void closeAll(String reason) {
        if (opened.isEmpty()) {
            return;
        }
        int count = opened.size();
        for (CampaignFleetAPI fleet : new ArrayList<>(opened.keySet())) {
            close(fleet);
        }
        CoopLog.info(CoopGuestBattleAllies.class, "Coop friendly-fleet join: closed " + count
                + " mirror(s) (" + reason + ")");
    }

    int openCountForTest() {
        return opened.size();
    }

    private void open(CampaignFleetAPI fleet) {
        if (opened.put(fleet, Boolean.TRUE) != null) {
            return;
        }
        try {
            MemoryAPI memory = fleet.getMemoryWithoutUpdate();
            memory.set(CoopMirrorTags.NPC_JOIN_ALLOWED_FLAG, true);
            memory.unset(MemFlags.FLEET_IGNORES_OTHER_FLEETS);
            CoopLog.info(CoopGuestBattleAllies.class, "Coop friendly-fleet join: mirror "
                    + npcMirrorId(fleet) + " (" + safeName(fleet) + ") may join the guest's battle");
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopGuestBattleAllies.class, "Coop could not open mirror " + safeName(fleet), ex);
        }
    }

    private void close(CampaignFleetAPI fleet) {
        opened.remove(fleet);
        try {
            MemoryAPI memory = fleet.getMemoryWithoutUpdate();
            if (memory == null) {
                return;
            }
            memory.unset(CoopMirrorTags.NPC_JOIN_ALLOWED_FLAG);
            memory.set(MemFlags.FLEET_IGNORES_OTHER_FLEETS, true);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopGuestBattleAllies.class, "Coop could not close mirror " + safeName(fleet), ex);
        }
    }

    private static MirrorFacts factsOf(CampaignFleetAPI fleet, CampaignFleetAPI player, BattleAPI battle) {
        BattleAPI own = fleet.getBattle();
        boolean onPlayerSide = battle != null && own == battle && battle.isOnPlayerSide(fleet);
        float distance = Misc.getDistance(fleet.getLocation(), player.getLocation())
                - fleet.getRadius() - player.getRadius();
        FactionAPI faction = fleet.getFaction();
        boolean playerFaction = faction != null && faction.isPlayerFaction();
        float range = Misc.getBattleJoinRange() + RANGE_MARGIN;
        if (playerFaction) {
            try {
                range += Global.getSettings().getFloat("battleJoinRangePlayerFactionBonus");
            } catch (RuntimeException | LinkageError ignored) {
                // An unknown bonus only narrows the window to the plain join range.
            }
        }
        boolean hostile = faction == null || faction.isHostileTo(Factions.PLAYER);
        int members = fleet.getFleetData() == null ? 0 : fleet.getFleetData().getNumMembers();
        return new MirrorFacts(fleet.getContainingLocation() == player.getContainingLocation(),
                distance, range, hostile, fleet.isStationMode(), members, own != null, onPlayerSide);
    }

    /** The host {@code coopFleetId} of an NPC mirror, or "" for anything else. */
    static String npcMirrorId(CampaignFleetAPI fleet) {
        try {
            MemoryAPI memory = fleet == null ? null : fleet.getMemoryWithoutUpdate();
            if (memory == null || !memory.contains(CoopMirrorTags.NPC_MIRROR_TAG)) {
                return "";
            }
            Object value = memory.get(CoopMirrorTags.NPC_MIRROR_TAG);
            return value == null ? "" : String.valueOf(value);
        } catch (RuntimeException | LinkageError ex) {
            return "";
        }
    }

    private static String safeName(CampaignFleetAPI fleet) {
        try {
            return fleet.getName();
        } catch (RuntimeException | LinkageError ex) {
            return "?";
        }
    }
}
