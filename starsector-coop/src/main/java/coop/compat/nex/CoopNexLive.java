package coop.compat.nex;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.util.Misc;
import coop.compat.nex.CoopNexCalls.NexCallException;
import coop.ui.CoopFeed;
import coop.util.CoopLog;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

import static coop.compat.nex.CoopNexActions.*;

/**
 * The guest's game for {@link CoopNexActions}, plus the reads both games need: the host's
 * {@link CoopNexState} and the guest's agents for {@link CoopNexAgentWatcher}. Market ids cross the
 * wire as the host's ids ({@code CoopMarketIds}); the two functions passed in translate.
 */
final class CoopNexLive implements CoopNexActions.GuestEngine {

    static final String AGENT_INTEL = "exerelin.campaign.intel.agents.AgentIntel";
    static final String COVERT_ACTION = "exerelin.campaign.intel.agents.CovertActionIntel";
    static final String ACTION_RESULT = "exerelin.campaign.CovertOpsManager$CovertActionResult";
    static final String AGENTS = "exerelin.campaign.intel.agents.";

    /** Nexerelin's agent action classes whose market part the host applies, to their action names. */
    static final Map<String, String> AGENT_ACTION_CLASSES = Map.of(
            AGENTS + "DestabilizeMarket", AGENT_DESTABILIZE,
            AGENTS + "SabotageIndustry", AGENT_SABOTAGE,
            AGENTS + "DestroyCommodityStocks", AGENT_DESTROY_COMMODITIES,
            AGENTS + "InstigateRebellion", AGENT_REBELLION,
            AGENTS + "InfiltrateCell", AGENT_INFILTRATE);

    private static final Color OK = new Color(120, 220, 120);
    private static final Color NOT_OK = new Color(255, 170, 0);

    private final UnaryOperator<String> toWire;
    private final UnaryOperator<String> toLocal;
    private boolean warnedState;

    CoopNexLive(UnaryOperator<String> toWire, UnaryOperator<String> toLocal) {
        this.toWire = toWire;
        this.toLocal = toLocal;
    }

    // ---- GuestEngine --------------------------------------------------------------------------

    @Override
    public void notice(String text, boolean ok) {
        CoopFeed.post("Partner's game (Nexerelin): " + text, ok ? OK : NOT_OK);
    }

    @Override
    public void pay(int credits) {
        try {
            Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(credits);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexLive.class, "Coop could not take " + credits + " credits", ex);
        }
    }

    @Override
    public void applyState(String body) {
        if (!CoopNexBridge.nexEnabled()) {
            return;
        }
        CoopNexState host = CoopNexState.decode(body);
        try {
            applyAlliances(host.alliances());
        } catch (NexCallException | RuntimeException | LinkageError ex) {
            warnState("alliances", ex);
        }
        try {
            applyMarkets(host);
        } catch (RuntimeException | LinkageError ex) {
            warnState("governed colonies", ex);
        }
    }

    @Override
    public void applyTaskGroups(String body) {
        if (CoopNexBridge.nexEnabled()) {
            CoopNexTaskGroupsLive.guestApplyGroups(body);
        }
    }

    @Override
    public void answered(CoopNexActionRecord answer) {
        CoopNexTaskGroupsLive.guestAnswered(answer);
    }

    private void warnState(String what, Throwable ex) {
        if (!warnedState) {
            warnedState = true;
            CoopLog.warn(CoopNexLive.class, "Coop could not copy the host's Nexerelin " + what, ex);
        }
    }

    private void applyAlliances(List<CoopNexState.Alliance> host) throws NexCallException {
        List<CoopNexState.AllianceStep> steps = CoopNexState.planAlliances(host, readAlliances());
        if (steps.isEmpty()) {
            return;
        }
        Class<?> allianceType = CoopNexCalls.type(CoopNexHostLive.ALLIANCE);
        Class<?> managerType = CoopNexCalls.type(CoopNexHostLive.ALLIANCE_MANAGER);
        Object manager = CoopNexCalls.callStatic(CoopNexHostLive.ALLIANCE_MANAGER, "getManager", managerType,
                new Class<?>[0]);
        for (CoopNexState.AllianceStep step : steps) {
            Object alliance = step.alliance().isEmpty() ? null : CoopNexCalls.callStatic(
                    CoopNexHostLive.ALLIANCE_MANAGER, "getAllianceByName", allianceType,
                    new Class<?>[] {String.class}, step.alliance());
            switch (step.kind()) {
                case DISSOLVE -> {
                    if (alliance != null) {
                        CoopNexCalls.callVirtual(manager, CoopNexHostLive.ALLIANCE_MANAGER, "dissolveAlliance",
                                void.class, new Class<?>[] {allianceType, boolean.class}, alliance, true);
                    }
                }
                case LEAVE -> CoopNexCalls.callStatic(CoopNexHostLive.ALLIANCE_MANAGER, "leaveAlliance", void.class,
                        new Class<?>[] {String.class, boolean.class, boolean.class}, step.faction(), true, true);
                case CREATE -> {
                    Class<?> alignmentType = CoopNexCalls.type(CoopNexHostLive.ALIGNMENT);
                    Object alignment = null;
                    try {
                        alignment = CoopNexCalls.enumConstant(CoopNexHostLive.ALIGNMENT, step.alignment());
                    } catch (NexCallException ex) {
                        // Nexerelin picks one at random for a null alignment.
                    }
                    CoopNexCalls.callStatic(CoopNexHostLive.ALLIANCE_MANAGER, "createAlliance", allianceType,
                            new Class<?>[] {String.class, String.class, alignmentType, String.class},
                            step.faction(), step.other(), alignment, step.alliance());
                }
                case JOIN -> {
                    if (alliance != null) {
                        CoopNexCalls.callVirtual(manager, CoopNexHostLive.ALLIANCE_MANAGER, "joinAlliance", void.class,
                                new Class<?>[] {String.class, allianceType, boolean.class}, step.faction(), alliance,
                                true);
                    }
                }
                case PERMA -> {
                    if (alliance != null) {
                        CoopNexCalls.callVirtual(alliance, CoopNexHostLive.ALLIANCE, "addPermaMember", void.class,
                                new Class<?>[] {String.class}, step.faction());
                    }
                }
            }
        }
        CoopLog.info(CoopNexLive.class, "Coop guest copied the host's alliances: " + steps.size() + " step(s) "
                + steps);
    }

    private void applyMarkets(CoopNexState host) {
        List<CoopNexState.MarketStep> steps = CoopNexState.planMarkets(host, readMarkets(toWire));
        for (CoopNexState.MarketStep step : steps) {
            MarketAPI market = CoopNexHostLive.market(toLocal.apply(step.marketId()));
            if (market == null) {
                continue;
            }
            try {
                switch (step.kind()) {
                    case GOVERN, UNGOVERN -> CoopNexCalls.callStatic(CoopNexHostLive.BUY_COLONY,
                            "setColonyPlayerOwned", void.class, new Class<?>[] {MarketAPI.class, boolean.class,
                                    int.class, com.fs.starfarer.api.campaign.InteractionDialogAPI.class},
                            market, step.kind() == CoopNexState.MarketStep.Kind.GOVERN, 0, null);
                    case GRANT_AUTONOMY -> CoopNexCalls.callStatic(CoopNexHostLive.GRANT_AUTONOMY, "grantAutonomy",
                            void.class, new Class<?>[] {MarketAPI.class}, market);
                    case REVOKE_AUTONOMY -> CoopNexCalls.callStatic(CoopNexHostLive.GRANT_AUTONOMY, "revokeAutonomy",
                            void.class, new Class<?>[] {MarketAPI.class}, market);
                }
                CoopLog.info(CoopNexLive.class, "Coop guest copied the host's " + step.kind() + " of "
                        + market.getId());
            } catch (NexCallException ex) {
                CoopLog.warn(CoopNexLive.class, "Coop guest could not copy " + step.kind() + " of " + market.getId()
                        + ": " + ex.getMessage(), ex.getCause());
            }
        }
    }

    // ---- Reads -------------------------------------------------------------------------------

    /** The host's state body, or {@code null} without Nexerelin. */
    static String hostStateBody(UnaryOperator<String> toWire) {
        if (!CoopNexBridge.nexEnabled()) {
            return null;
        }
        try {
            return CoopNexState.fromHost(readAlliances(), readMarkets(toWire)).encode();
        } catch (NexCallException | RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexLive.class, "Coop could not read the host's Nexerelin state: " + ex);
            return null;
        }
    }

    static List<CoopNexState.Alliance> readAlliances() throws NexCallException {
        Object list = CoopNexCalls.callStatic(CoopNexHostLive.ALLIANCE_MANAGER, "getAllianceList", List.class,
                new Class<?>[0]);
        List<CoopNexState.Alliance> out = new ArrayList<>();
        if (!(list instanceof Collection<?> alliances)) {
            return out;
        }
        for (Object alliance : alliances) {
            String name = (String) CoopNexCalls.callVirtual(alliance, CoopNexHostLive.ALLIANCE, "getName",
                    String.class, new Class<?>[0]);
            Object alignment = CoopNexCalls.callVirtual(alliance, CoopNexHostLive.ALLIANCE, "getAlignment",
                    CoopNexCalls.type(CoopNexHostLive.ALIGNMENT), new Class<?>[0]);
            out.add(new CoopNexState.Alliance(name, alignment == null ? "" : ((Enum<?>) alignment).name(),
                    strings(CoopNexCalls.callVirtual(alliance, CoopNexHostLive.ALLIANCE, "getMembersCopy", Set.class,
                            new Class<?>[0])),
                    strings(CoopNexCalls.callVirtual(alliance, CoopNexHostLive.ALLIANCE, "getPermaMembersCopy",
                            Set.class, new Class<?>[0]))));
        }
        return out;
    }

    private static List<String> strings(Object collection) {
        List<String> out = new ArrayList<>();
        if (collection instanceof Collection<?> items) {
            for (Object item : items) {
                if (item instanceof String s) {
                    out.add(s);
                }
            }
        }
        return out;
    }

    /** Every colonized market in the economy, by wire id. */
    static List<CoopNexState.MarketView> readMarkets(UnaryOperator<String> toWire) {
        List<CoopNexState.MarketView> out = new ArrayList<>();
        SectorAPI sector = Global.getSector();
        if (sector == null || sector.getEconomy() == null) {
            return out;
        }
        for (MarketAPI market : sector.getEconomy().getMarketsCopy()) {
            if (market == null || market.getId() == null || market.isPlanetConditionMarketOnly()
                    || !market.isInEconomy()) {
                continue;
            }
            out.add(new CoopNexState.MarketView(toWire.apply(market.getId()),
                    Factions.PLAYER.equals(market.getFactionId()), market.isPlayerOwned(),
                    market.getMemoryWithoutUpdate().getBoolean("$nex_autonomySuspended")));
        }
        return out;
    }

    // ---- The guest's agents --------------------------------------------------------------------

    /** Every action of the five kinds the guest's agents hold, as {@link CoopNexAgentWatcher} needs it. */
    List<CoopNexAgentWatcher.Seen> scanAgents() {
        List<CoopNexAgentWatcher.Seen> out = new ArrayList<>();
        if (!CoopNexBridge.nexEnabled()) {
            return out;
        }
        try {
            Class<?> agentType = CoopNexCalls.type(AGENT_INTEL);
            Class<?> actionType = CoopNexCalls.type(COVERT_ACTION);
            for (IntelInfoPlugin intel : Global.getSector().getIntelManager().getIntel()) {
                if (!agentType.isInstance(intel)) {
                    continue;
                }
                List<Object> actions = new ArrayList<>();
                Object queue = CoopNexCalls.field(intel, AGENT_INTEL, "actionQueue", List.class);
                if (queue instanceof Collection<?> items) {
                    actions.addAll(items);
                }
                Object last = CoopNexCalls.field(intel, AGENT_INTEL, "lastAction", actionType);
                if (last != null && !actions.contains(last)) {
                    actions.add(last);
                }
                for (Object action : actions) {
                    String name = action == null ? null : AGENT_ACTION_CLASSES.get(action.getClass().getName());
                    if (name != null) {
                        out.add(seen(action, name));
                    }
                }
            }
        } catch (NexCallException | RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexLive.class, "Coop guest could not read its agents: " + ex);
        }
        return out;
    }

    private CoopNexAgentWatcher.Seen seen(Object action, String name) throws NexCallException {
        Object result = CoopNexCalls.callVirtual(action, COVERT_ACTION, "getResult", CoopNexCalls.type(ACTION_RESULT),
                new Class<?>[0]);
        if (result == null) {
            return new CoopNexAgentWatcher.Seen(action, name, false, false, Map.of());
        }
        boolean success = (Boolean) CoopNexCalls.callVirtual(result, ACTION_RESULT, "isSuccessful", boolean.class,
                new Class<?>[0]);
        if (!success) {
            return new CoopNexAgentWatcher.Seen(action, name, true, false, Map.of());
        }
        Map<String, String> fields = new LinkedHashMap<>();
        MarketAPI market = (MarketAPI) CoopNexCalls.callVirtual(action, COVERT_ACTION, "getMarket", MarketAPI.class,
                new Class<?>[0]);
        fields.put(F_MARKET, market == null ? "" : toWire.apply(market.getId()));
        String type = action.getClass().getName();
        switch (name) {
            case AGENT_DESTABILIZE -> {
                fields.put(F_AMOUNT, String.valueOf(CoopNexCalls.field(action, type, "stabilityLoss", int.class)));
                String reason = CoopNexHostLive.string("exerelin_marketConditions", "agentDestabilization",
                        "Agent destabilization");
                boolean detected = (Boolean) CoopNexCalls.callVirtual(result, ACTION_RESULT, "isDetected",
                        boolean.class, new Class<?>[0]);
                FactionAPI agentFaction = (FactionAPI) CoopNexCalls.callVirtual(action, COVERT_ACTION,
                        "getAgentFaction", FactionAPI.class, new Class<?>[0]);
                if (detected && agentFaction != null) {
                    reason = agentFaction.getDisplayName() + " " + Misc.lcFirst(reason);
                }
                fields.put(F_REASON, reason);
            }
            case AGENT_SABOTAGE -> {
                Industry industry = (Industry) CoopNexCalls.field(action, type, "industry", Industry.class);
                fields.put(F_INDUSTRY, industry == null ? "" : industry.getId());
                fields.put(F_DAYS, String.valueOf(CoopNexCalls.field(action, type, "disruptTime", float.class)));
            }
            case AGENT_DESTROY_COMMODITIES -> {
                fields.put(F_COMMODITY, String.valueOf(CoopNexCalls.field(action, type, "commodityId", String.class)));
                fields.put(F_DAYS, String.valueOf(CoopNexCalls.field(action, type, "duration", float.class)));
                fields.put(F_AMOUNT, String.valueOf(CoopNexCalls.field(action, type, "effect", int.class)));
                Object agentIntel = CoopNexCalls.callVirtual(action, COVERT_ACTION, "getAgent",
                        CoopNexCalls.type(AGENT_INTEL), new Class<?>[0]);
                PersonAPI agent = agentIntel == null ? null : (PersonAPI) CoopNexCalls.callVirtual(agentIntel,
                        AGENT_INTEL, "getAgent", PersonAPI.class, new Class<?>[0]);
                fields.put(F_MOD_ID, "agent_" + (agent == null ? UUID.randomUUID().toString() : agent.getId()));
                fields.put(F_REASON, CoopNexHostLive.string("nex_agentActions", "commodityDestroyModDesc",
                        "Agent sabotage"));
            }
            case AGENT_REBELLION -> {
                FactionAPI agentFaction = (FactionAPI) CoopNexCalls.callVirtual(action, COVERT_ACTION,
                        "getAgentFaction", FactionAPI.class, new Class<?>[0]);
                fields.put(F_FACTION, agentFaction == null ? Factions.PLAYER : agentFaction.getId());
                fields.put(F_MULT, String.valueOf(CoopNexCalls.callVirtual(action, COVERT_ACTION,
                        "getEffectMultForLevel", float.class, new Class<?>[0])));
            }
            default -> {
                // Infiltrating a cell needs only the market.
            }
        }
        return new CoopNexAgentWatcher.Seen(action, name, true, true, fields);
    }
}
