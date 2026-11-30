package coop.compat.nex;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.RepLevel;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.characters.AdminData;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.impl.campaign.CoreReputationPlugin;
import com.fs.starfarer.api.impl.campaign.econ.RecentUnrest;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.ids.Entities;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.intel.FactionCommissionIntel;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathBaseIntel;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathCells;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathCellsIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.EventFactor;
import com.fs.starfarer.api.impl.campaign.intel.events.HostileActivityEventIntel;
import com.fs.starfarer.api.impl.campaign.rulecmd.missions.Commission;
import com.fs.starfarer.api.campaign.listeners.ListenerUtil;
import com.fs.starfarer.api.util.Misc;
import coop.compat.nex.CoopNexActions.Outcome;
import coop.compat.nex.CoopNexCalls.NexCallException;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static coop.compat.nex.CoopNexActions.*;

/**
 * The host's game for {@link CoopNexActions}: carries a guest's Nexerelin action out with
 * Nexerelin's own calls, as its dialog would have, minus the dialog. Each branch names the
 * Nexerelin 0.12.3 code it follows. Checks the guest's dialog already made (reputation, cost shown,
 * enough credits) are not made again: the partner is trusted (william, 2026-11-29), and only what
 * would crash or double-apply is checked.
 */
final class CoopNexHostLive implements CoopNexActions.HostEngine {

    static final String ALLIANCE_MANAGER = "exerelin.campaign.AllianceManager";
    static final String ALLIANCE = "exerelin.campaign.alliances.Alliance";
    static final String ALIGNMENT = "exerelin.campaign.alliances.Alliance$Alignment";
    static final String PLAYER_FACTION_STORE = "exerelin.campaign.PlayerFactionStore";
    static final String RULECMD = "com.fs.starfarer.api.impl.campaign.rulecmd.";
    static final String BUY_COLONY = RULECMD + "Nex_BuyColony";
    static final String GRANT_AUTONOMY = RULECMD + "Nex_GrantAutonomy";
    static final String DONATE_ADMIN = RULECMD + "Nex_DonateAdmin";
    static final String TRANSFER_MARKET = RULECMD + "Nex_TransferMarket";
    static final String STABILIZE_PACKAGE = RULECMD + "Nex_StabilizePackage";
    static final String FLEET_REQUEST = RULECMD + "Nex_FleetRequest";
    static final String FLEET_TYPE = FLEET_REQUEST + "$FleetType";
    static final String BUY_COLONY_INTEL = "exerelin.campaign.intel.BuyColonyIntel";
    static final String SECTOR_MANAGER = "exerelin.campaign.SectorManager";
    static final String DIPLOMACY_MANAGER = "exerelin.campaign.DiplomacyManager";
    static final String DIPLOMACY_BRAIN = "exerelin.campaign.diplomacy.DiplomacyBrain";
    static final String MARKET_UTILS = "exerelin.utilities.NexUtilsMarket";
    static final String STRING_HELPER = "exerelin.utilities.StringHelper";
    static final String REPUTATION_UTILS = "exerelin.utilities.NexUtilsReputation";
    static final String NEX_COMMISSION_INTEL = "exerelin.campaign.intel.Nex_FactionCommissionIntel";
    static final String INVASION_FLEET_MANAGER = "exerelin.campaign.fleets.InvasionFleetManager";
    static final String OFFENSIVE_FLEET_INTEL = "exerelin.campaign.intel.fleets.OffensiveFleetIntel";
    static final String RELIEF_FLEET_INTEL = "exerelin.campaign.intel.fleets.ReliefFleetIntelAlt";
    static final String INVASION_INTEL = "exerelin.campaign.intel.invasion.InvasionIntel";
    static final String REBELLION_CREATOR = "exerelin.campaign.intel.rebellion.RebellionCreator";
    static final String REBELLION_INTEL = "exerelin.campaign.intel.rebellion.RebellionIntel";
    static final String CELL_FACTOR = "exerelin.campaign.intel.agents.HACellInfiltratedFactor";

    /** Nexerelin's fleet type to the intel its dialog creates ({@code Nex_FleetRequest.launchFleet}). */
    static final java.util.Map<String, String> FLEET_INTEL = java.util.Map.of(
            "INVASION", INVASION_INTEL,
            "RAID", "exerelin.campaign.intel.raid.NexRaidIntel",
            "BASESTRIKE", "exerelin.campaign.intel.raid.BaseStrikeIntel",
            "DEFENSE", "exerelin.campaign.intel.defensefleet.DefenseFleetIntel",
            "BLOCKADE", "exerelin.campaign.intel.fleets.BlockadeWrapperIntel",
            "COLONY", "exerelin.campaign.intel.colony.ColonyExpeditionIntel");

    private final BooleanSupplier treasuryShared;
    private final Supplier<String> stateBody;

    CoopNexHostLive(BooleanSupplier treasuryShared, Supplier<String> stateBody) {
        this.treasuryShared = treasuryShared;
        this.stateBody = stateBody;
    }

    @Override
    public boolean treasuryShared() {
        return treasuryShared.getAsBoolean();
    }

    @Override
    public int credits() {
        try {
            return (int) Global.getSector().getPlayerFleet().getCargo().getCredits().get();
        } catch (RuntimeException | LinkageError ex) {
            return 0;
        }
    }

    @Override
    public void addCredits(int amount) {
        try {
            Global.getSector().getPlayerFleet().getCargo().getCredits().add(amount);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexHostLive.class, "Coop could not give back " + amount + " credits", ex);
        }
    }

    @Override
    public String stateBody() {
        return stateBody.get();
    }

    @Override
    public String taskGroupsBody() {
        return CoopNexTaskGroupsLive.groupsBody();
    }

    @Override
    public Outcome execute(CoopNexActionRecord request) {
        try {
            return run(request);
        } catch (NexCallException ex) {
            CoopLog.warn(CoopNexHostLive.class, "Coop could not run the guest's Nexerelin action "
                    + request.action() + ": " + ex.getMessage(), ex.getCause());
            return Outcome.failed("the host's game could not do that (" + ex.getMessage() + ")");
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexHostLive.class, "Coop: the guest's Nexerelin action " + request.action()
                    + " threw", ex);
            return Outcome.failed("the host's game hit an error doing that; its log has the details");
        } finally {
            try {
                CoopNexCalls.callStatic(ALLIANCE_MANAGER, "setPlayerInteractionTarget", void.class,
                        new Class<?>[] {SectorEntityToken.class}, (Object) null);
            } catch (NexCallException | RuntimeException | LinkageError ignored) {
                // Only set by alliance actions; nothing to undo when Nexerelin is not there.
            }
        }
    }

    private Outcome run(CoopNexActionRecord r) throws NexCallException {
        String action = r.action();
        if (action.startsWith("alliance.")) {
            return alliance(r);
        }
        if (action.startsWith("commission.")) {
            return commission(r);
        }
        if (action.startsWith("agent.")) {
            return agent(r);
        }
        if (action.startsWith("taskgroup.")) {
            return CoopNexTaskGroupsLive.hostExecute(r);
        }
        MarketAPI market = market(r.get(F_MARKET));
        if (market == null && !FLEET_REQUEST_ACTION.equals(action)) {
            return Outcome.failed("the host's game has no market " + r.get(F_MARKET));
        }
        return switch (action) {
            case COLONY_BUY -> buy(market);
            case COLONY_CEDE -> cede(market);
            case COLONY_TRANSFER -> transfer(market, r.get(F_FACTION), r.get(F_ENTITY), false);
            case COLONY_TRANSFER_AND_GOVERN -> transfer(market, Misc.getCommissionFactionId(), r.get(F_ENTITY), true);
            case AUTONOMY_GRANT -> autonomy(market, "grantAutonomy", "made autonomous");
            case AUTONOMY_REVOKE -> autonomy(market, "revokeAutonomy", "taken back under your control");
            case AUTONOMY_SUSPEND -> autonomy(market, "suspendAutonomy", "under your temporary control");
            case ADMIN_DONATE -> donateAdmin(market, r.get(F_ADMIN), r.get(F_ADMIN_NAME));
            case STABILIZE -> stabilize(market);
            case FLEET_REQUEST_ACTION -> fleetRequest(r);
            default -> Outcome.failed("this co-op build cannot do " + action + " on the host");
        };
    }

    private static final String FLEET_REQUEST_ACTION = CoopNexActions.FLEET_REQUEST;

    // ---- Alliances (Nex_Alliance join/invite/form/merge/leave) --------------------------------

    private Outcome alliance(CoopNexActionRecord r) throws NexCallException {
        String playerFaction = (String) CoopNexCalls.callStatic(PLAYER_FACTION_STORE, "getPlayerFactionId",
                String.class, new Class<?>[0]);
        String factionId = r.get(F_FACTION);
        MarketAPI market = market(r.get(F_MARKET));
        CoopNexCalls.callStatic(ALLIANCE_MANAGER, "setPlayerInteractionTarget", void.class,
                new Class<?>[] {SectorEntityToken.class}, market == null ? null : market.getPrimaryEntity());
        Class<?> allianceType = CoopNexCalls.type(ALLIANCE);
        Object mine = factionAlliance(playerFaction);
        Object theirs = factionId.isEmpty() ? null : factionAlliance(factionId);
        String theirName = displayName(factionId);
        switch (r.action()) {
            case ALLIANCE_JOIN -> {
                if (theirs == null) {
                    return Outcome.failed(theirName + " is not in an alliance any more");
                }
                if (mine == theirs) {
                    return Outcome.done("your faction is already in " + allianceName(theirs));
                }
                if (mine != null) {
                    CoopNexCalls.callStatic(ALLIANCE_MANAGER, "leaveAlliance", void.class,
                            new Class<?>[] {String.class, boolean.class}, playerFaction, false);
                }
                CoopNexCalls.callStatic(ALLIANCE_MANAGER, "joinAllianceStatic", void.class,
                        new Class<?>[] {String.class, allianceType}, playerFaction, theirs);
                return Outcome.done("your faction joined " + allianceName(theirs));
            }
            case ALLIANCE_INVITE -> {
                if (mine == null) {
                    return Outcome.failed("your faction is not in an alliance any more");
                }
                if (theirs == mine) {
                    return Outcome.done(theirName + " is already in " + allianceName(mine));
                }
                CoopNexCalls.callStatic(ALLIANCE_MANAGER, "joinAllianceStatic", void.class,
                        new Class<?>[] {String.class, allianceType}, factionId, mine);
                return Outcome.done(theirName + " joined " + allianceName(mine));
            }
            case ALLIANCE_FORM -> {
                if (mine != null || theirs != null) {
                    return Outcome.failed("you or " + theirName + " are already in an alliance");
                }
                Class<?> alignmentType = CoopNexCalls.type(ALIGNMENT);
                Object alignment = CoopNexCalls.callStatic(ALLIANCE_MANAGER, "getBestAlignment", alignmentType,
                        new Class<?>[] {String.class, String.class}, factionId, playerFaction);
                Object made = CoopNexCalls.callStatic(ALLIANCE_MANAGER, "createAlliance", allianceType,
                        new Class<?>[] {String.class, String.class, alignmentType}, playerFaction, factionId,
                        alignment);
                return made == null ? Outcome.failed("Nexerelin refused the new alliance")
                        : Outcome.done("formed " + allianceName(made) + " with " + theirName);
            }
            case ALLIANCE_MERGE, ALLIANCE_MERGE_REVERSE -> {
                Object first = theirs;
                Object second = CoopNexCalls.callStatic(ALLIANCE_MANAGER, "getPlayerAlliance", allianceType,
                        new Class<?>[] {boolean.class}, false);
                if (ALLIANCE_MERGE_REVERSE.equals(r.action())) {
                    Object swap = first;
                    first = second;
                    second = swap;
                }
                if (first == null || second == null || first == second) {
                    return Outcome.failed("those alliances cannot be merged any more");
                }
                Object manager = CoopNexCalls.callStatic(ALLIANCE_MANAGER, "getManager",
                        CoopNexCalls.type(ALLIANCE_MANAGER), new Class<?>[0]);
                CoopNexCalls.callVirtual(manager, ALLIANCE_MANAGER, "mergeAlliance", void.class,
                        new Class<?>[] {allianceType, allianceType}, second, first);
                return Outcome.done("merged the alliances into " + allianceName(second));
            }
            case ALLIANCE_LEAVE -> {
                if (mine == null) {
                    return Outcome.done("your faction is not in an alliance");
                }
                String name = allianceName(mine);
                CoopNexCalls.callStatic(ALLIANCE_MANAGER, "leaveAlliance", void.class,
                        new Class<?>[] {String.class, boolean.class}, playerFaction, false);
                return Outcome.done("your faction left " + name);
            }
            default -> {
                return Outcome.failed("unknown alliance action " + r.action());
            }
        }
    }

    private static Object factionAlliance(String factionId) throws NexCallException {
        return CoopNexCalls.callStatic(ALLIANCE_MANAGER, "getFactionAlliance", CoopNexCalls.type(ALLIANCE),
                new Class<?>[] {String.class}, factionId);
    }

    private static String allianceName(Object alliance) throws NexCallException {
        Object name = CoopNexCalls.callVirtual(alliance, ALLIANCE, "getName", String.class, new Class<?>[0]);
        return name == null ? "the alliance" : (String) name;
    }

    // ---- Colony deals (Nex_BuyColony buy/cede, Nex_TransferMarket transfer/transferAndGovern) ---

    private Outcome buy(MarketAPI market) throws NexCallException {
        if (market.isPlayerOwned()) {
            return Outcome.done("you already govern " + market.getName());
        }
        CoopNexCalls.callStatic(BUY_COLONY, "buy", void.class,
                new Class<?>[] {MarketAPI.class, InteractionDialogAPI.class}, market, null);
        return Outcome.done("you now govern " + market.getName());
    }

    private Outcome cede(MarketAPI market) throws NexCallException {
        if (!market.isPlayerOwned()) {
            return Outcome.done("you no longer govern " + market.getName());
        }
        CoopNexCalls.callStatic(BUY_COLONY, "setColonyPlayerOwned", void.class,
                new Class<?>[] {MarketAPI.class, boolean.class, InteractionDialogAPI.class}, market, false, null);
        Class<?> intelType = CoopNexCalls.type(BUY_COLONY_INTEL);
        Object intel = CoopNexCalls.callStatic(BUY_COLONY_INTEL, "getOngoingIntel", intelType,
                new Class<?>[] {MarketAPI.class}, market);
        if (intel != null) {
            Class<?> status = CoopNexCalls.type(BUY_COLONY_INTEL + "$Status");
            CoopNexCalls.callVirtual(intel, BUY_COLONY_INTEL, "cancel", void.class, new Class<?>[] {status},
                    CoopNexCalls.enumConstant(BUY_COLONY_INTEL + "$Status", "QUIT"));
        }
        return Outcome.done("you ceded " + market.getName());
    }

    private Outcome transfer(MarketAPI market, String newFactionId, String entityId, boolean govern)
            throws NexCallException {
        SectorAPI sector = Global.getSector();
        if (newFactionId == null || newFactionId.isEmpty() || sector.getFaction(newFactionId) == null) {
            return Outcome.failed("no faction to hand " + market.getName() + " to");
        }
        String oldFactionId = market.getFactionId();
        if (newFactionId.equals(oldFactionId)) {
            return Outcome.done(market.getName() + " already belongs to " + displayName(newFactionId));
        }
        FactionAPI newFaction = sector.getFaction(newFactionId);
        FactionAPI oldFaction = sector.getFaction(oldFactionId);
        MutableStat stat = (MutableStat) CoopNexCalls.callStatic(TRANSFER_MARKET, "getRepChange", MutableStat.class,
                new Class<?>[] {MarketAPI.class}, market);
        float repChange = stat == null ? 0f : stat.getModifiedValue() * 0.01f;
        String recent = (String) CoopNexCalls.callStatic(TRANSFER_MARKET, "getRecentlyCapturedFromId", String.class,
                new Class<?>[] {MarketAPI.class}, market);
        String original = (String) CoopNexCalls.callStatic(MARKET_UTILS, "getOriginalOwner", String.class,
                new Class<?>[] {MarketAPI.class}, market);
        if (newFactionId.equals(recent)) {
            repChange *= Global.getSettings().getFloat("nex_transferMarket_recentlyCapturedMult");
        } else if (newFactionId.equals(original)) {
            repChange *= Global.getSettings().getFloat("nex_transferMarket_originalOwnerMult");
        }
        CoopNexCalls.callStatic(SECTOR_MANAGER, "transferMarket", void.class,
                new Class<?>[] {MarketAPI.class, FactionAPI.class, FactionAPI.class, boolean.class, boolean.class,
                        List.class, float.class},
                market, newFaction, oldFaction, true, false, new ArrayList<>(List.of(newFactionId)), repChange);
        Object diplomacy = CoopNexCalls.callStatic(DIPLOMACY_MANAGER, "getManager",
                CoopNexCalls.type(DIPLOMACY_MANAGER), new Class<?>[0]);
        Object brain = CoopNexCalls.callVirtual(diplomacy, DIPLOMACY_MANAGER, "getDiplomacyBrain",
                CoopNexCalls.type(DIPLOMACY_BRAIN), new Class<?>[] {String.class}, newFactionId);
        if (brain != null) {
            CoopNexCalls.callVirtual(brain, DIPLOMACY_BRAIN, "reportDiplomacyEvent", float.class,
                    new Class<?>[] {String.class, float.class}, oldFactionId, repChange);
        }
        SectorEntityToken entity = entityId == null || entityId.isEmpty() ? null : sector.getEntityById(entityId);
        if (entity != null && Entities.STATION_BUILT_FROM_INDUSTRY.equals(entity.getCustomEntityType())) {
            entity.setFaction(newFactionId);
        }
        if (newFaction.isHostileTo(oldFaction)) {
            market.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_PLAYER_HOSTILE_ACTIVITY_NEAR_MARKET, true, 90);
        }
        if (govern) {
            CoopNexCalls.callStatic(BUY_COLONY, "buy", void.class,
                    new Class<?>[] {MarketAPI.class, int.class, InteractionDialogAPI.class}, market, 0, null);
            return Outcome.done(market.getName() + " went to " + displayName(newFactionId)
                    + ", and you govern it for them");
        }
        return Outcome.done(market.getName() + " went to " + displayName(newFactionId));
    }

    // ---- Autonomy and administrators (Nex_GrantAutonomy, Nex_DonateAdmin) --------------------

    private Outcome autonomy(MarketAPI market, String method, String result) throws NexCallException {
        CoopNexCalls.callStatic(GRANT_AUTONOMY, method, void.class, new Class<?>[] {MarketAPI.class}, market);
        return Outcome.done(market.getName() + " is " + result);
    }

    private Outcome donateAdmin(MarketAPI market, String personId, String name) throws NexCallException {
        AdminData admin = null;
        for (AdminData candidate : Global.getSector().getCharacterData().getAdmins()) {
            if (candidate != null && candidate.getPerson() != null
                    && (personId.equals(candidate.getPerson().getId())
                    || (admin == null && !name.isEmpty() && name.equals(candidate.getPerson().getNameString())))) {
                admin = candidate;
                if (personId.equals(candidate.getPerson().getId())) {
                    break;
                }
            }
        }
        if (admin == null) {
            return Outcome.failed("the host's game has no administrator " + (name.isEmpty() ? personId : name)
                    + ", so " + market.getName() + " keeps its old one there");
        }
        CoopNexCalls.callStatic(DONATE_ADMIN, "transfer", void.class,
                new Class<?>[] {AdminData.class, MarketAPI.class}, admin, market);
        return Outcome.done(admin.getPerson().getNameString() + " now runs " + market.getName());
    }

    // ---- Stabilization package (Nex_StabilizePackage deliver), market part only ---------------

    private Outcome stabilize(MarketAPI market) throws NexCallException {
        int effect = (Integer) CoopNexCalls.callStatic(STABILIZE_PACKAGE, "getStabilizePackageEffect", int.class,
                new Class<?>[] {MarketAPI.class}, market);
        RecentUnrest unrest = RecentUnrest.get(market, true);
        if (unrest != null) {
            unrest.add(-effect, string("exerelin_markets", "stabilizeRecentUnrestEntry", "Stabilization package"));
        }
        int days = 60;
        try {
            days = (Integer) CoopNexCalls.staticField(STABILIZE_PACKAGE, "STABILIZE_INTERVAL", int.class);
        } catch (NexCallException ex) {
            CoopLog.warn(CoopNexHostLive.class, "Coop: using 60 days for the stabilization cooldown: "
                    + ex.getMessage());
        }
        market.getMemoryWithoutUpdate().set("$nex_stabilizePackage_cooldown", true, days);
        return Outcome.done(market.getName() + " stabilized on the host's game too");
    }

    // ---- Fleet requests (Nex_FleetRequest.launchFleet) -----------------------------------------

    private Outcome fleetRequest(CoopNexActionRecord r) throws NexCallException {
        String typeName = r.get(F_TYPE).toUpperCase(java.util.Locale.ROOT);
        MarketAPI source = market(r.get(F_SOURCE));
        MarketAPI target = market(r.get(F_TARGET));
        if (source == null || target == null) {
            return Outcome.failed("the host's game is missing the fleet's source or target market");
        }
        FactionAPI faction = Global.getSector().getFaction(r.get(F_FACTION).isEmpty() ? "player" : r.get(F_FACTION));
        if (faction == null) {
            return Outcome.failed("the host's game has no faction " + r.get(F_FACTION));
        }
        int fp = Math.max(0, r.getInt(F_FP, 0));
        int marines = Math.max(0, r.getInt(F_MARINES, 0));
        int cost = Math.max(0, r.getInt(F_COST, 0));
        Class<?> fleetType = CoopNexCalls.type(FLEET_TYPE);
        Object type = CoopNexCalls.enumConstant(FLEET_TYPE, typeName);
        float timeToLaunch = (Float) CoopNexCalls.callStatic(FLEET_REQUEST, "getTimeToLaunch", float.class,
                new Class<?>[] {float.class, fleetType}, (float) fp, type);
        Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(cost);
        Object intel;
        if ("RELIEF".equals(typeName)) {
            intel = CoopNexCalls.callStatic(RELIEF_FLEET_INTEL, "createEvent", CoopNexCalls.type(RELIEF_FLEET_INTEL),
                    new Class<?>[] {MarketAPI.class, MarketAPI.class}, source, target);
            Object calc = CoopNexCalls.callVirtual(intel, RELIEF_FLEET_INTEL, "calcFP", int.class, new Class<?>[0]);
            fp = calc instanceof Integer i ? i : fp;
            CoopNexCalls.callVirtual(intel, RELIEF_FLEET_INTEL, "setPlayerFee", void.class,
                    new Class<?>[] {int.class}, cost);
        } else {
            String intelClass = FLEET_INTEL.get(typeName);
            if (intelClass == null) {
                return Outcome.failed("this co-op build does not know the fleet type " + typeName);
            }
            intel = CoopNexCalls.construct(intelClass, new Class<?>[] {FactionAPI.class, MarketAPI.class,
                    MarketAPI.class, float.class, float.class}, faction, source, target, (float) fp, timeToLaunch);
            CoopNexCalls.callVirtual(intel, OFFENSIVE_FLEET_INTEL, "setPlayerFee", void.class,
                    new Class<?>[] {int.class}, cost);
            CoopNexCalls.callVirtual(intel, OFFENSIVE_FLEET_INTEL, "setPlayerSpawned", void.class,
                    new Class<?>[] {boolean.class}, true);
            CoopNexCalls.callVirtual(intel, OFFENSIVE_FLEET_INTEL, "init", void.class, new Class<?>[0]);
            if ("INVASION".equals(typeName)) {
                CoopNexCalls.callVirtual(intel, INVASION_INTEL, "setMarinesTotal", void.class,
                        new Class<?>[] {int.class}, marines);
            }
        }
        Object manager = CoopNexCalls.callStatic(INVASION_FLEET_MANAGER, "getManager",
                CoopNexCalls.type(INVASION_FLEET_MANAGER), new Class<?>[0]);
        CoopNexCalls.callVirtual(manager, INVASION_FLEET_MANAGER, "modifyFleetRequestStock", void.class,
                new Class<?>[] {int.class}, -fp);
        boolean aggressive = (Boolean) CoopNexCalls.field(type, FLEET_TYPE, "isAggressive", boolean.class);
        if (aggressive && !target.getFaction().isHostileTo("player")) {
            CoreReputationPlugin.CustomRepImpact impact = new CoreReputationPlugin.CustomRepImpact();
            impact.delta = 0;
            impact.ensureAtBest = "BLOCKADE".equals(typeName) ? RepLevel.INHOSPITABLE : RepLevel.HOSTILE;
            Global.getSector().adjustPlayerReputation(new CoreReputationPlugin.RepActionEnvelope(
                    CoreReputationPlugin.RepActions.CUSTOM, impact, null, null, false), target.getFaction().getId());
        }
        return Outcome.done("a " + typeName.toLowerCase(java.util.Locale.ROOT) + " fleet of " + fp
                + " points is organizing at " + source.getName() + " for " + target.getName());
    }

    // ---- Commission (vanilla Commission accept/resign; Nex_Commission accept with Nexerelin) ----

    private Outcome commission(CoopNexActionRecord r) throws NexCallException {
        String current = Misc.getCommissionFactionId();
        if (COMMISSION_RESIGN.equals(r.action())) {
            if (current == null) {
                return Outcome.done("there is no commission to resign");
            }
            String name = displayName(current);
            Commission.resign(true, null);
            return Outcome.done("you resigned your " + name + " commission");
        }
        String factionId = r.get(F_FACTION);
        FactionAPI faction = factionId.isEmpty() ? null : Global.getSector().getFaction(factionId);
        if (faction == null) {
            return Outcome.failed("the host's game has no faction " + factionId);
        }
        if (current != null) {
            return current.equals(factionId) ? Outcome.done("you already hold a " + displayName(current) + " commission")
                    : Outcome.failed("you already hold a " + displayName(current) + " commission");
        }
        FactionCommissionIntel intel;
        if (CoopNexBridge.nexEnabled()) {
            // Nex_Commission.accept
            CoopNexCalls.callStatic(PLAYER_FACTION_STORE, "saveIndependentPlayerRelations", void.class, new Class<?>[0]);
            CoopNexCalls.callStatic(REPUTATION_UTILS, "syncPlayerRelationshipsToFaction", void.class,
                    new Class<?>[] {String.class}, factionId);
            intel = (FactionCommissionIntel) CoopNexCalls.construct(NEX_COMMISSION_INTEL,
                    new Class<?>[] {FactionAPI.class}, faction);
        } else {
            intel = new FactionCommissionIntel(faction);
        }
        intel.missionAccepted();
        intel.sendUpdateIfPlayerHasIntel(FactionCommissionIntel.UPDATE_PARAM_ACCEPTED, false);
        intel.makeRepChanges(null);
        return Outcome.done("you hold a " + faction.getDisplayName() + " commission");
    }

    // ---- Agent actions: the market part of what the guest's agent did -------------------------

    private Outcome agent(CoopNexActionRecord r) throws NexCallException {
        MarketAPI market = market(r.get(F_MARKET));
        if (market == null) {
            return Outcome.failed("the host's game has no market " + r.get(F_MARKET));
        }
        switch (r.action()) {
            case AGENT_DESTABILIZE -> {
                int loss = Math.max(0, r.getInt(F_AMOUNT, 0));
                RecentUnrest unrest = RecentUnrest.get(market, true);
                if (unrest != null && loss > 0) {
                    unrest.add(loss, r.get(F_REASON).isEmpty() ? "Agent destabilization" : r.get(F_REASON));
                }
                return Outcome.done(market.getName() + " lost " + loss + " stability on the host's game too");
            }
            case AGENT_SABOTAGE -> {
                Industry industry = market.getIndustry(r.get(F_INDUSTRY));
                if (industry == null) {
                    return Outcome.failed(market.getName() + " has no " + r.get(F_INDUSTRY) + " on the host's game");
                }
                float days = Math.max(industry.getDisruptedDays(), r.getFloat(F_DAYS, 0f));
                industry.setDisrupted(days);
                return Outcome.done(industry.getCurrentName() + " at " + market.getName()
                        + " is disrupted on the host's game too");
            }
            case AGENT_DESTROY_COMMODITIES -> {
                CommodityOnMarketAPI commodity = market.getCommodityData(r.get(F_COMMODITY));
                if (commodity == null) {
                    return Outcome.failed(market.getName() + " does not trade " + r.get(F_COMMODITY));
                }
                commodity.getAvailableStat().addTemporaryModFlat(r.getFloat(F_DAYS, 60f), r.get(F_MOD_ID),
                        r.get(F_REASON).isEmpty() ? "Agent sabotage" : r.get(F_REASON), -r.getInt(F_AMOUNT, 0));
                market.reapplyConditions();
                market.reapplyIndustries();
                return Outcome.done(commodity.getCommodity().getName() + " stocks at " + market.getName()
                        + " are down on the host's game too");
            }
            case AGENT_REBELLION -> {
                Object creator = CoopNexCalls.callStatic(REBELLION_CREATOR, "getInstance",
                        CoopNexCalls.type(REBELLION_CREATOR), new Class<?>[0]);
                Object event = CoopNexCalls.callVirtual(creator, REBELLION_CREATOR, "createRebellion",
                        CoopNexCalls.type(REBELLION_INTEL), new Class<?>[] {MarketAPI.class, String.class, boolean.class},
                        market, r.get(F_FACTION), true);
                if (event == null) {
                    return Outcome.failed("Nexerelin would not start a rebellion at " + market.getName());
                }
                CoopNexCalls.callVirtual(event, REBELLION_INTEL, "setPlayerInitiated", void.class,
                        new Class<?>[] {boolean.class}, true);
                float strength = (Float) CoopNexCalls.callVirtual(event, REBELLION_INTEL, "getRebelStrength",
                        float.class, new Class<?>[0]);
                CoopNexCalls.callVirtual(event, REBELLION_INTEL, "setRebelStrength", void.class,
                        new Class<?>[] {float.class}, strength * r.getFloat(F_MULT, 1f));
                return Outcome.done("a rebellion broke out at " + market.getName());
            }
            case AGENT_INFILTRATE -> {
                return disruptCell(market);
            }
            default -> {
                return Outcome.failed("unknown agent action " + r.action());
            }
        }
    }

    /** {@code InfiltrateCell.removeLuddicCell}: disrupt, not kill, and take the crisis points off. */
    private Outcome disruptCell(MarketAPI market) {
        MarketConditionAPI condition = market.getCondition(Conditions.PATHER_CELLS);
        if (condition == null || !(condition.getPlugin() instanceof LuddicPathCells cells) || cells.getIntel() == null) {
            return Outcome.done(market.getName() + " has no Pather cell on the host's game");
        }
        LuddicPathCellsIntel intel = cells.getIntel();
        boolean alreadyDisrupted = intel.getSleeperTimeout() > 90f;
        LuddicPathBaseIntel base = intel.getSleeperTimeout() > 0 ? null : LuddicPathCellsIntel.getClosestBase(market);
        float disruptDays = Global.getSettings().getFloat("patherCellDisruptionDuration");
        intel.makeSleeper(disruptDays * 2);
        intel.sendUpdateIfPlayerHasIntel(LuddicPathCellsIntel.UPDATE_DISRUPTED, false);
        ListenerUtil.reportCellDisrupted(intel);
        HostileActivityEventIntel activity = HostileActivityEventIntel.get();
        if (!alreadyDisrupted && activity != null && market.getFaction().isPlayerFaction()) {
            try {
                int points = -Global.getSettings().getInt("HA_patherBasePerActiveCell");
                Object factor = CoopNexCalls.construct(CELL_FACTOR, new Class<?>[] {int.class}, points);
                activity.addFactor((EventFactor) factor);
            } catch (NexCallException | RuntimeException ex) {
                CoopLog.warn(CoopNexHostLive.class, "Coop: the crisis meter keeps the cell's points: " + ex);
            }
        }
        if (base != null && !base.isEnding() && !base.isEnded() && base.isHidden()) {
            base.makeKnown();
        }
        return Outcome.done("the Pather cell at " + market.getName() + " is disrupted on the host's game too");
    }

    // ---- Helpers --------------------------------------------------------------------------------

    static MarketAPI market(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        SectorAPI sector = Global.getSector();
        return sector == null || sector.getEconomy() == null ? null : sector.getEconomy().getMarket(id);
    }

    static String displayName(String factionId) {
        try {
            FactionAPI faction = factionId == null || factionId.isEmpty() ? null : Global.getSector().getFaction(factionId);
            return faction == null ? String.valueOf(factionId) : faction.getDisplayNameWithArticle();
        } catch (RuntimeException | LinkageError ex) {
            return String.valueOf(factionId);
        }
    }

    /** Nexerelin's own text for {@code category/id}, or {@code fallback}. */
    static String string(String category, String id, String fallback) {
        try {
            Object text = CoopNexCalls.callStatic(STRING_HELPER, "getString", String.class,
                    new Class<?>[] {String.class, String.class}, category, id);
            return text == null || ((String) text).isEmpty() ? fallback : (String) text;
        } catch (NexCallException | RuntimeException | LinkageError ex) {
            return fallback;
        }
    }
}
