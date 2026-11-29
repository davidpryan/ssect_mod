package coop.missions;

import com.fs.starfarer.api.campaign.CampaignEventListener;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.listeners.FleetEventListener;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.missions.hub.BaseHubMission;
import coop.combat.CoopBattleResult;
import coop.combat.CoopBattleResultReconciler;
import coop.fleet.CoopMirrorTags;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Archon track, shared missions: the host tells its own missions about the battle the partner fought
 * against the host's fleets, before the battle result's reconcile removes the dead ships.
 *
 * <p>Vanilla pays a system bounty, a commission bounty, a contact bounty or a mission kill only from
 * {@code reportBattleOccurred} with a battle the local player was in. The partner's battle happens on
 * the partner's game against mirrors of the host's fleets, so without this the host's reconcile just
 * despawned the dead fleets: a system bounty paid nothing, the commission paid nothing, and a contact
 * bounty whose target despawned unpaid failed outright.
 *
 * <p>The order is the point, and {@link #credit} pins it:
 * <ol>
 *   <li><b>Prepare.</b> Each host fleet the result names takes a fresh {@code FleetDataAPI} snapshot,
 *       then loses the ships the partner destroyed (the reconcile's own roster diff, so the reconcile
 *       that follows finds nothing left to remove). A fleet the partner wiped out loses every ship
 *       but is not despawned here; the reconcile does that.</li>
 *   <li><b>Notify.</b> A {@link CoopPartnerBattle} goes to the listeners vanilla would have told:
 *       those on each fleet, then the global ones, filtered by {@link CoopMissionRules#notifies}.</li>
 *   <li><b>Settle.</b> Every mission that heard about it checks its stages now, so a contact bounty's
 *       "completed" flag turns into a completed mission before the reconcile's despawn could fail it.</li>
 *   <li><b>Despawn with the battle.</b> A destroyed fleet a mission listens to is despawned here, with
 *       the partner's battle as the despawn parameter, as vanilla does after its own battle. A pirate
 *       or Luddic Path base pays its bounty only from that despawn
 *       ({@code param instanceof BattleAPI}); the reconcile's own despawn passes null, because the
 *       battle happened on another engine. The reconcile then finds the fleet already gone.</li>
 *   <li><b>Pay once.</b> What the listeners paid landed in the host's wallet. With the shared treasury
 *       on that is the shared wallet; with separate wallets the same amount goes on to the partner, who
 *       fought.</li>
 * </ol>
 *
 * <p>Each battle is credited at most once ({@link #creditedCount}): a result the reconcile could not
 * finish comes back for a retry, and paying it again would pay twice.
 */
public final class CoopPartnerBattleCredit {

    /** The engine work, behind a seam so the order and the once-only rule are unit-tested. */
    public interface Battlefield {
        long credits();

        /** Snapshots and early rosters; false when none of the result's fleets is on this game. */
        boolean prepare(CoopBattleResult result);

        /** Tells the listeners; returns the missions that heard about it. */
        List<Object> notifyListeners(CoopBattleResult result, boolean partnerWon);

        /** Lets each notified mission check its stages; returns how many changed stage. */
        int settle(List<Object> notified);

        /**
         * Despawns the mission fleets the partner destroyed, with the partner's battle as the despawn
         * parameter, the way vanilla despawns a fleet it beat; returns how many.
         */
        int despawnDestroyed(CoopBattleResult result);
    }

    /** Forwards a payout to the partner with separate wallets. */
    public interface Payout {
        void forward(int amount, String reason);
    }

    /** What one credit did. */
    public record Outcome(boolean credited, int listenersTold, int stagesChanged, long paid, boolean forwarded) {
        static final Outcome NONE = new Outcome(false, 0, 0, 0L, false);
    }

    /** Battles credited this session; bounded, oldest dropped. */
    private final Set<String> credited = new LinkedHashSet<>();
    static final int MAX_REMEMBERED = 256;

    public void reset() {
        credited.clear();
    }

    public int creditedCount() {
        return credited.size();
    }

    public boolean hasCredited(String battleId) {
        return battleId != null && credited.contains(battleId);
    }

    /**
     * Credits one partner battle. The caller has already checked the policy, the role and that the
     * partner fought it. Never throws.
     */
    public Outcome credit(CoopBattleResult result, Battlefield field, boolean treasuryShared, Payout payout) {
        if (result == null || field == null || result.battleId().isEmpty() || result.involvedFleetIds().isEmpty()) {
            return Outcome.NONE;
        }
        if (credited.contains(result.battleId())) {
            return Outcome.NONE;
        }
        try {
            long before = field.credits();
            if (!field.prepare(result)) {
                return Outcome.NONE;
            }
            remember(result.battleId());
            List<Object> notified = field.notifyListeners(result, CoopMissionRules.partnerWon(result.outcome()));
            int changed = field.settle(notified);
            int despawned = field.despawnDestroyed(result);
            long paid = field.credits() - before;
            boolean forwarded = false;
            if (CoopMissionRules.forwardsPayout(paid, treasuryShared) && payout != null) {
                payout.forward((int) Math.min(Integer.MAX_VALUE, paid), CoopMissionRules.grantReason(result.battleId()));
                forwarded = true;
            }
            CoopLog.info(CoopPartnerBattleCredit.class, "Coop credited the partner's battle to the host's missions"
                    + " battleId=" + result.battleId() + " listeners=" + notified.size() + " stageChanges=" + changed
                    + " despawned=" + despawned + " paid=" + paid + (forwarded ? " (forwarded)" : ""));
            return new Outcome(true, notified.size(), changed, paid, forwarded);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopPartnerBattleCredit.class, "Coop partner battle credit failed battleId="
                    + result.battleId(), ex);
            return Outcome.NONE;
        }
    }

    private void remember(String battleId) {
        credited.add(battleId);
        while (credited.size() > MAX_REMEMBERED) {
            String oldest = credited.iterator().next();
            credited.remove(oldest);
        }
    }

    // ---- Live engine ---------------------------------------------------------------------------

    /** The host's sector. */
    public static final class SectorBattlefield implements Battlefield {
        private final Supplier<SectorAPI> sector;
        private final CoopBattleResultReconciler.EngineFleets rosters;
        private List<CampaignFleetAPI> enemies = List.of();
        private List<CampaignFleetAPI> allies = List.of();
        private CoopPartnerBattle battle;

        public SectorBattlefield(Supplier<SectorAPI> sector) {
            this.sector = Objects.requireNonNull(sector, "sector");
            this.rosters = new CoopBattleResultReconciler.EngineFleets(sector, () -> { }, id -> { });
        }

        @Override
        public long credits() {
            SectorAPI s = sector.get();
            CampaignFleetAPI player = s == null ? null : s.getPlayerFleet();
            if (player == null || player.getCargo() == null || player.getCargo().getCredits() == null) {
                return 0L;
            }
            return (long) player.getCargo().getCredits().get();
        }

        @Override
        public boolean prepare(CoopBattleResult result) {
            SectorAPI s = sector.get();
            if (s == null) {
                return false;
            }
            CampaignFleetAPI player = s.getPlayerFleet();
            List<CampaignFleetAPI> foundEnemies = new ArrayList<>();
            List<CampaignFleetAPI> foundAllies = new ArrayList<>();
            List<String> ids = result.involvedFleetIds();
            for (String id : ids) {
                CampaignFleetAPI fleet = find(s, id, player);
                if (fleet == null) {
                    continue;
                }
                if (CoopMissionRules.onPartnerSide(hostileToPlayer(fleet), madeHostile(fleet))) {
                    foundAllies.add(fleet);
                } else {
                    foundEnemies.add(fleet);
                }
            }
            if (foundEnemies.isEmpty() && foundAllies.isEmpty()) {
                return false;
            }
            for (CampaignFleetAPI fleet : concat(foundEnemies, foundAllies)) {
                try {
                    fleet.getFleetData().takeSnapshot();
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopPartnerBattleCredit.class, "Coop could not snapshot a fleet in the partner's battle", ex);
                }
            }
            for (String destroyed : result.destroyedFleetIds()) {
                emptyFleet(concat(foundEnemies, foundAllies), destroyed);
            }
            for (CoopBattleResult.SurvivingFleet survivor : result.survivingFleets()) {
                if (survivor.members().isEmpty()) {
                    emptyFleet(concat(foundEnemies, foundAllies), survivor.coopFleetId());
                } else {
                    rosters.applySurvivingRoster(survivor.coopFleetId(), survivor.members());
                }
            }
            enemies = foundEnemies;
            allies = foundAllies;
            return true;
        }

        private static List<CampaignFleetAPI> concat(List<CampaignFleetAPI> a, List<CampaignFleetAPI> b) {
            List<CampaignFleetAPI> all = new ArrayList<>(a);
            all.addAll(b);
            return all;
        }

        private static void emptyFleet(List<CampaignFleetAPI> fleets, String id) {
            for (CampaignFleetAPI fleet : fleets) {
                if (!id.equals(fleet.getId())) {
                    continue;
                }
                try {
                    for (FleetMemberAPI member : fleet.getFleetData().getMembersListCopy()) {
                        fleet.getFleetData().removeFleetMember(member);
                    }
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopPartnerBattleCredit.class, "Coop could not clear a fleet the partner destroyed", ex);
                }
            }
        }

        private static CampaignFleetAPI find(SectorAPI s, String id, CampaignFleetAPI player) {
            if (id == null || id.isEmpty()) {
                return null;
            }
            List<LocationAPI> locations = s.getAllLocations();
            if (locations == null) {
                return null;
            }
            for (LocationAPI location : locations) {
                List<CampaignFleetAPI> fleets = location == null ? null : location.getFleets();
                if (fleets == null) {
                    continue;
                }
                for (CampaignFleetAPI fleet : fleets) {
                    if (fleet != null && fleet != player && id.equals(fleet.getId())) {
                        return fleet;
                    }
                }
            }
            return null;
        }

        private static boolean hostileToPlayer(CampaignFleetAPI fleet) {
            FactionAPI faction = fleet.getFaction();
            return faction != null && faction.isHostileTo(Factions.PLAYER);
        }

        private static boolean madeHostile(CampaignFleetAPI fleet) {
            MemoryAPI memory = fleet.getMemoryWithoutUpdate();
            return memory != null && memory.getBoolean(MemFlags.MEMORY_KEY_MAKE_HOSTILE);
        }

        /** The partner's player-fleet mirror in the battle's location, else the host's own fleet. */
        private CampaignFleetAPI partnerFleet(SectorAPI s) {
            CampaignFleetAPI any = !enemies.isEmpty() ? enemies.get(0) : allies.isEmpty() ? null : allies.get(0);
            LocationAPI where = any == null ? null : any.getContainingLocation();
            if (where != null) {
                for (CampaignFleetAPI fleet : where.getFleets()) {
                    MemoryAPI memory = fleet == null ? null : fleet.getMemoryWithoutUpdate();
                    if (memory != null && memory.contains(CoopMirrorTags.PLAYER_MIRROR_TAG)) {
                        return fleet;
                    }
                }
            }
            return s.getPlayerFleet();
        }

        @Override
        public List<Object> notifyListeners(CoopBattleResult result, boolean partnerWon) {
            SectorAPI s = sector.get();
            List<Object> notified = new ArrayList<>();
            if (s == null) {
                return notified;
            }
            CampaignFleetAPI partner = partnerFleet(s);
            List<CampaignFleetAPI> playerSide = new ArrayList<>();
            playerSide.add(partner);
            playerSide.addAll(allies);
            CoopPartnerBattle battle = new CoopPartnerBattle(playerSide, enemies, partnerWon);
            this.battle = battle;
            CampaignFleetAPI winner = partnerWon ? partner : (enemies.isEmpty() ? partner : enemies.get(0));
            Set<Object> told = Collections.newSetFromMap(new IdentityHashMap<>());
            for (CampaignFleetAPI fleet : concat(enemies, allies)) {
                List<FleetEventListener> listeners = fleet.getEventListeners();
                if (listeners == null) {
                    continue;
                }
                MemoryAPI memory = fleet.getMemoryWithoutUpdate();
                boolean important = memory != null && memory.getBoolean(MemFlags.ENTITY_MISSION_IMPORTANT);
                for (FleetEventListener listener : new ArrayList<>(listeners)) {
                    if (listener == null || !CoopMissionRules.notifies(CoopMissionRules.ListenerScope.ON_FLEET,
                            listener.getClass().getName(), listener instanceof IntelInfoPlugin, important)) {
                        continue;
                    }
                    tell(listener, fleet, winner, battle);
                    if (told.add(listener)) {
                        notified.add(listener);
                    }
                }
            }
            List<FleetEventListener> global = s.getListenerManager().getListeners(FleetEventListener.class);
            if (global != null) {
                for (FleetEventListener listener : new ArrayList<>(global)) {
                    if (listener == null || !CoopMissionRules.notifies(CoopMissionRules.ListenerScope.GLOBAL,
                            listener.getClass().getName(), listener instanceof IntelInfoPlugin, false)) {
                        continue;
                    }
                    tell(listener, null, winner, battle);
                    if (told.add(listener)) {
                        notified.add(listener);
                    }
                }
            }
            return notified;
        }

        private static void tell(FleetEventListener listener, CampaignFleetAPI fleet, CampaignFleetAPI winner,
                                 CoopPartnerBattle battle) {
            try {
                listener.reportBattleOccurred(fleet, winner, battle);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopPartnerBattleCredit.class, "Coop mission listener " + listener.getClass().getName()
                        + " failed on the partner's battle", ex);
            }
        }

        @Override
        public int settle(List<Object> notified) {
            int changed = 0;
            if (notified == null) {
                return 0;
            }
            for (Object listener : notified) {
                if (!(listener instanceof BaseHubMission mission) || mission.isEnded() || mission.isEnding()) {
                    continue;
                }
                try {
                    Object before = mission.getCurrentStage();
                    mission.checkStageChangesAndTriggers(null, null);
                    if (before != mission.getCurrentStage()) {
                        changed++;
                    }
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopPartnerBattleCredit.class, "Coop mission " + mission.getClass().getName()
                            + " failed its stage check after the partner's battle", ex);
                }
            }
            return changed;
        }

        @Override
        public int despawnDestroyed(CoopBattleResult result) {
            if (battle == null || result == null) {
                return 0;
            }
            Set<String> gone = new LinkedHashSet<>(result.destroyedFleetIds());
            for (CoopBattleResult.SurvivingFleet survivor : result.survivingFleets()) {
                if (survivor.members().isEmpty()) {
                    gone.add(survivor.coopFleetId());
                }
            }
            int despawned = 0;
            for (CampaignFleetAPI fleet : concat(enemies, allies)) {
                try {
                    if (!gone.contains(fleet.getId()) || !heardByAMission(fleet)) {
                        continue;
                    }
                    fleet.despawn(CampaignEventListener.FleetDespawnReason.DESTROYED_BY_BATTLE, battle);
                    despawned++;
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopPartnerBattleCredit.class, "Coop could not despawn a mission fleet the"
                            + " partner destroyed; the reconcile will", ex);
                }
            }
            return despawned;
        }

        /** Whether a listener {@link #notifyListeners} would tell listens to this fleet. */
        private static boolean heardByAMission(CampaignFleetAPI fleet) {
            List<FleetEventListener> listeners = fleet.getEventListeners();
            if (listeners == null) {
                return false;
            }
            MemoryAPI memory = fleet.getMemoryWithoutUpdate();
            boolean important = memory != null && memory.getBoolean(MemFlags.ENTITY_MISSION_IMPORTANT);
            for (FleetEventListener listener : listeners) {
                if (listener != null && CoopMissionRules.notifies(CoopMissionRules.ListenerScope.ON_FLEET,
                        listener.getClass().getName(), listener instanceof IntelInfoPlugin, important)) {
                    return true;
                }
            }
            return false;
        }
    }
}
