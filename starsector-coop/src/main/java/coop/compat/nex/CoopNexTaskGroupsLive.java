package coop.compat.nex;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.AICoreOfficerPlugin;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.RuleBasedDialog;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemKeys;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.OfficerDataAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.fleets.RouteManager.RouteData;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;
import com.fs.starfarer.api.impl.campaign.rulecmd.FireBest;
import com.fs.starfarer.api.util.Misc;
import coop.campaign.CoopFleetMemberCodec;
import coop.compat.nex.CoopNexActions.Outcome;
import coop.compat.nex.CoopNexCalls.NexCallException;
import coop.compat.nex.CoopNexTaskGroups.Group;
import coop.compat.nex.CoopNexTaskGroups.Officer;
import coop.compat.nex.CoopNexTaskGroups.Payload;
import coop.compat.nex.CoopNexTaskGroups.Ship;
import coop.fleet.CoopGuestMirrorHandle;
import coop.fleet.CoopMirrorTags;
import coop.util.CoopLog;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static coop.compat.nex.CoopNexActions.F_MARKET;
import static coop.compat.nex.CoopNexTaskGroups.*;

/**
 * The game side of {@link CoopNexTaskGroups}: Nexerelin's task group calls on the host, the guest's
 * "Create" in Nexerelin's screen, and the guest's stand-ins ({@link CoopNexTaskGroupIntel}). Every
 * Nexerelin call is by name ({@link CoopNexCalls}) and follows Nexerelin 0.12.3's own code, named at
 * each call: {@code Nex_SpecialForcesConfig} (beginCreate, done, transferShips, disband),
 * {@code Nex_SpecialForcesCommands} (generateTask, giveWaitOrder, giveFollowOrder, autoAssign) and
 * {@code PlayerSpecialForcesIntel}.
 */
final class CoopNexTaskGroupsLive {

    static final String SF_PACKAGE = "exerelin.campaign.intel.specialforces.";
    static final String SF_INTEL = SF_PACKAGE + "SpecialForcesIntel";
    static final String PSF_INTEL = SF_PACKAGE + "PlayerSpecialForcesIntel";
    static final String ROUTE_AI = SF_PACKAGE + "SpecialForcesRouteAI";
    static final String TASK = ROUTE_AI + "$SpecialForcesTask";
    static final String COMMANDS = "com.fs.starfarer.api.impl.campaign.rulecmd.salvage.Nex_SpecialForcesCommands";
    static final String VISUAL_PANEL = "com.fs.starfarer.api.impl.campaign.rulecmd.Nex_VisualCustomPanel";

    /** Nexerelin's memory keys on the temporary fleet and the dialog ({@code beginCreate}). */
    static final String MEM_TEMP_FLEET = "$nex_psf_isTempFleet";
    static final String MEM_SF_INTEL = "$nex_sfIntel";
    static final String MEM_CREATE = "$nex_psf_create";
    static final String MEM_ORIG_TARGET = "$nex_psf_origInteractionTarget";
    /** Tag Nexerelin's wait order puts on its token ({@code giveWaitOrder}). */
    static final String PLAYER_LOCATION_TAG = "nex_player_location_token";
    /** The host's save: create requests already carried out. */
    static final String LEDGER_KEY = "coop_nexTaskGroupRequests";
    /** {@code giveFollowOrder} and {@code giveWaitOrder}: "until told otherwise". */
    static final float OPEN_ENDED_DAYS = 99999f + 1f;
    static final String HYPERSPACE = "hyperspace";

    static final String SENT_LINE = "Co-op: sent to the host's game, which runs every task group. The"
            + " group appears in both players' intel once it is made.";

    private CoopNexTaskGroupsLive() {
    }

    // =============================================================================================
    // Host
    // =============================================================================================

    static Outcome hostExecute(CoopNexActionRecord request) throws NexCallException {
        return switch (request.action()) {
            case CoopNexActions.TASKGROUP_CREATE -> hostCreate(request);
            case CoopNexActions.TASKGROUP_ORDER -> hostOrder(request);
            case CoopNexActions.TASKGROUP_DISBAND -> hostDisband(request);
            default -> Outcome.failed("not a task group action");
        };
    }

    /** {@code Nex_SpecialForcesConfig.beginCreate}, the guest's ship transfers, then {@code done}. */
    static Outcome hostCreate(CoopNexActionRecord request) throws NexCallException {
        List<String> ledger = ledger();
        if (ledger != null && ledger.contains(request.id())) {
            return Outcome.done("the task group was already made on the host's game");
        }
        Payload payload = Payload.decode(request.get(F_PAYLOAD));
        String problem = payload.problemForCreate(Global.getSettings().getMaxShipsInFleet());
        if (problem != null) {
            return Outcome.failed(problem + "; your ships are back in your fleet");
        }
        MarketAPI market = CoopNexHostLive.market(request.get(F_MARKET));
        if (market == null || market.getPrimaryEntity() == null) {
            return Outcome.failed("the host's game has no market " + request.get(F_MARKET)
                    + " to base the task group at; your ships are back in your fleet");
        }
        // Everything is built before anything is touched, so a refusal leaves the host as it was.
        Map<String, PersonAPI> officers = new LinkedHashMap<>();
        for (Officer officer : payload.officers()) {
            PersonAPI person = CoopFleetMemberCodec.buildPerson(officer.detail());
            if (person == null) {
                return Outcome.failed("an officer could not be rebuilt on the host's game; your ships are back"
                        + " in your fleet");
            }
            officers.put(officer.id(), person);
        }
        FactionAPI player = Global.getSector().getPlayerFaction();
        List<FleetMemberAPI> members = new ArrayList<>();
        for (Ship ship : payload.ships()) {
            FleetMemberAPI member = CoopFleetMemberCodec.buildShip(ship.detail());
            if (member == null) {
                return Outcome.failed("a ship could not be built on the host's game (a mod missing there?);"
                        + " your ships are back in your fleet");
            }
            PersonAPI captain = captainFor(ship, officers, player.getId());
            if (captain != null) {
                member.setCaptain(captain);
            }
            members.add(member);
        }
        PersonAPI commander = officers.get(payload.commander());
        FleetMemberAPI flagship = members.get(payload.flagship());

        Object psf = CoopNexCalls.construct(PSF_INTEL, new Class<?>[] {MarketAPI.class, FactionAPI.class},
                market, player);
        CampaignFleetAPI temp = (CampaignFleetAPI) CoopNexCalls.callVirtual(psf, PSF_INTEL, "createTempFleet",
                CampaignFleetAPI.class, new Class<?>[0]);
        for (PersonAPI person : officers.values()) {
            temp.getFleetData().addOfficer(person);
        }
        for (FleetMemberAPI member : members) {
            temp.getFleetData().addFleetMember(member);
        }
        // Nex_SpecialForcesConfig.setCommander / setFlagship.
        temp.setCommander(commander);
        CoopNexCalls.callVirtual(psf, PSF_INTEL, "setCommander", void.class, new Class<?>[] {PersonAPI.class},
                commander);
        temp.getFleetData().setFlagship(flagship);
        CoopNexCalls.callVirtual(psf, PSF_INTEL, "setFlagship", void.class, new Class<?>[] {FleetMemberAPI.class},
                flagship);
        // transferShips: notifyShipsAdded keeps Nexerelin's backup of the members and their variants.
        CoopNexCalls.callVirtual(psf, PSF_INTEL, "notifyShipsAdded", void.class, new Class<?>[] {Collection.class},
                members);
        temp.getFleetData().sort();
        temp.forceSync();
        // done: init starts the route, adds the intel and registers it with the manager.
        CoopNexCalls.callVirtual(psf, PSF_INTEL, "init", void.class, new Class<?>[] {PersonAPI.class}, commander);
        if (ledger != null) {
            CoopNexTaskGroups.firstTime(ledger, request.id(), LEDGER_CAPACITY);
        }
        CoopLog.info(CoopNexTaskGroupsLive.class, "Coop made the guest's Nexerelin task group id=" + request.id()
                + " ships=" + members.size() + " officers=" + officers.size() + " at " + market.getId());
        return Outcome.done("task group made at " + market.getName() + " with " + members.size() + " ships");
    }

    /** {@code Nex_SpecialForcesCommands}: generateTask then assignTask; autoAssign picks one. */
    static Outcome hostOrder(CoopNexActionRecord request) throws NexCallException {
        BaseIntelPlugin psf = find(request.get(F_GROUP));
        if (psf == null) {
            return Outcome.failed("that task group is gone");
        }
        String order = request.get(F_ORDER);
        if (!ORDERS.contains(order)) {
            return Outcome.failed("this co-op build does not know the order " + order);
        }
        Class<?> aiType = CoopNexCalls.type(ROUTE_AI);
        Class<?> taskType = CoopNexCalls.type(TASK);
        Object ai = CoopNexCalls.callVirtual(psf, SF_INTEL, "getRouteAI", aiType, new Class<?>[0]);
        Object task;
        if (ORDER_AUTO.equals(order)) {
            task = CoopNexCalls.callVirtual(ai, ROUTE_AI, "pickTask", taskType, new Class<?>[] {boolean.class}, false);
            if (task == null) {
                return Outcome.done(name(psf) + " has nothing better to do and keeps its task");
            }
        } else {
            SectorEntityToken target = orderTarget(order, request);
            if (target == null) {
                return Outcome.failed(ORDER_FOLLOW.equals(order) || ORDER_WAIT.equals(order)
                        ? "the host's game cannot see your fleet right now; try again in a moment"
                        : "the host's game has no such place");
            }
            String type = ORDER_FOLLOW.equals(order) ? ORDER_FOLLOW : ORDER_WAIT.equals(order) ? ORDER_ORBIT : order;
            Object commands = CoopNexCalls.construct(COMMANDS, new Class<?>[0]);
            task = CoopNexCalls.callVirtual(commands, COMMANDS, "generateTask", taskType,
                    new Class<?>[] {String.class, SectorEntityToken.class}, type, target);
            if (ORDER_FOLLOW.equals(order) || ORDER_WAIT.equals(order)) {
                setTaskTime(taskType, task, OPEN_ENDED_DAYS);
            }
        }
        CoopNexCalls.callVirtual(ai, ROUTE_AI, "assignTask", void.class, new Class<?>[] {taskType}, task);
        Object text = CoopNexCalls.callVirtual(task, TASK, "getText", String.class, new Class<?>[0]);
        return Outcome.done(name(psf) + ": " + text);
    }

    private static SectorEntityToken orderTarget(String order, CoopNexActionRecord request) {
        SectorAPI sector = Global.getSector();
        switch (order) {
            case ORDER_PATROL -> {
                StarSystemAPI system = system(sector, request.get(F_SYSTEM));
                return system == null ? null : system.getCenter();
            }
            case ORDER_ORBIT, ORDER_DESPAWN -> {
                MarketAPI market = CoopNexHostLive.market(request.get(F_MARKET));
                return market == null ? null : market.getPrimaryEntity();
            }
            case ORDER_FOLLOW -> {
                // giveFollowOrder follows Global.getSector().getPlayerFleet(): for the guest, its mirror.
                return CoopGuestMirrorHandle.current();
            }
            case ORDER_WAIT -> {
                String where = request.get(F_LOCATION);
                LocationAPI location = HYPERSPACE.equals(where) ? sector.getHyperspace() : system(sector, where);
                if (location == null) {
                    return null;
                }
                // giveWaitOrder: a token at the player's spot, tagged so the AI holds there.
                SectorEntityToken token = location.createToken(request.getFloat(F_X, 0f), request.getFloat(F_Y, 0f));
                token.addTag(PLAYER_LOCATION_TAG);
                return token;
            }
            default -> {
                return null;
            }
        }
    }

    /** {@code task.time = 99999 + 1}: a public field, set through a lookup (no java.lang.reflect). */
    private static void setTaskTime(Class<?> taskType, Object task, float days) throws NexCallException {
        try {
            MethodHandles.publicLookup().findSetter(taskType, "time", float.class).invoke(task, days);
        } catch (Throwable ex) {
            throw new NexCallException("SpecialForcesTask.time could not be set: " + ex, ex);
        }
    }

    /**
     * {@code PlayerSpecialForcesIntel.disband}, with the group merging into the fleet of whoever gave
     * the order: the ships, officers and cargo are taken off the group's fleet and sent back, and
     * Nexerelin's own disband then ends the group and despawns its now empty fleet.
     */
    @SuppressWarnings("unchecked")
    static Outcome hostDisband(CoopNexActionRecord request) throws NexCallException {
        BaseIntelPlugin psf = find(request.get(F_GROUP));
        if (psf == null) {
            return Outcome.failed("that task group is gone");
        }
        CampaignFleetAPI fleet = (CampaignFleetAPI) CoopNexCalls.field(psf, PSF_INTEL, "fleet", CampaignFleetAPI.class);
        if (fleet == null) {
            fleet = (CampaignFleetAPI) CoopNexCalls.field(psf, PSF_INTEL, "tempFleet", CampaignFleetAPI.class);
        }
        if (fleet == null) {
            return Outcome.failed("the host's game cannot find that task group's fleet");
        }
        Set<FleetMemberAPI> dead = (Set<FleetMemberAPI>) CoopNexCalls.callVirtual(psf, PSF_INTEL, "getDeadMembers",
                Set.class, new Class<?>[0]);
        List<FleetMemberAPI> members = new ArrayList<>(fleet.getFleetData().getMembersListCopy());
        List<FleetMemberAPI> lost = dead == null ? List.of() : new ArrayList<>(dead);
        for (FleetMemberAPI member : lost) {
            // disband: "so they don't vanish if not repaired immediately".
            member.getRepairTracker().performRepairsFraction(0.001f);
        }
        List<FleetMemberAPI> all = new ArrayList<>(members);
        all.addAll(lost);
        List<PersonAPI> officerPeople = new ArrayList<>();
        for (OfficerDataAPI data : fleet.getFleetData().getOfficersCopy()) {
            if (data.getPerson() != null && !data.getPerson().isAICore()) {
                officerPeople.add(data.getPerson());
            }
        }
        Payload payload = capture(name(psf), all, officerPeople, fleet.getCommander(), null, fleet);
        if (payload == null) {
            return Outcome.failed("the host's game could not read the task group's ships; it was not disbanded");
        }
        // Take everything off, then let Nexerelin end the group with nothing left to hand to the host.
        for (PersonAPI person : officerPeople) {
            fleet.getFleetData().removeOfficer(person);
        }
        for (FleetMemberAPI member : members) {
            fleet.getFleetData().removeFleetMember(member);
        }
        if (dead != null) {
            dead.clear();
        }
        fleet.getCargo().clear();
        CoopNexCalls.callVirtual(psf, PSF_INTEL, "disband", void.class, new Class<?>[0]);
        CoopLog.info(CoopNexTaskGroupsLive.class, "Coop disbanded Nexerelin task group " + request.get(F_GROUP)
                + " into the guest's fleet: ships=" + payload.ships().size());
        return new Outcome(true, name(psf) + " disbanded: " + payload.ships().size() + " ships join your fleet",
                Map.of(F_PAYLOAD, payload.encode()));
    }

    /** The host's live groups for the guest; {@code null} without Nexerelin. */
    static String groupsBody() {
        if (!CoopNexBridge.nexEnabled()) {
            return null;
        }
        try {
            List<Group> groups = new ArrayList<>();
            for (BaseIntelPlugin psf : activeGroups()) {
                groups.add(describe(psf));
            }
            return CoopNexTaskGroups.encodeGroups(groups);
        } catch (NexCallException | RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexTaskGroupsLive.class, "Coop could not list the host's Nexerelin task groups", ex);
            return null;
        }
    }

    private static Group describe(BaseIntelPlugin psf) throws NexCallException {
        String id = String.valueOf(CoopNexCalls.callVirtual(psf, PSF_INTEL, "getId", String.class, new Class<?>[0]));
        PersonAPI commander = (PersonAPI) CoopNexCalls.callVirtual(psf, SF_INTEL, "getCommander", PersonAPI.class,
                new Class<?>[0]);
        RouteData route = (RouteData) CoopNexCalls.callVirtual(psf, SF_INTEL, "getRoute", RouteData.class,
                new Class<?>[0]);
        CampaignFleetAPI fleet = route == null ? null : route.getActiveFleet();
        if (fleet == null) {
            fleet = (CampaignFleetAPI) CoopNexCalls.field(psf, PSF_INTEL, "tempFleet", CampaignFleetAPI.class);
        }
        String task = "";
        Object ai = CoopNexCalls.callVirtual(psf, SF_INTEL, "getRouteAI", CoopNexCalls.type(ROUTE_AI), new Class<?>[0]);
        if (ai != null) {
            Object current = CoopNexCalls.callVirtual(ai, ROUTE_AI, "getCurrentTask", CoopNexCalls.type(TASK),
                    new Class<?>[0]);
            if (current != null) {
                task = String.valueOf(CoopNexCalls.callVirtual(current, TASK, "getText", String.class, new Class<?>[0]));
            }
        }
        boolean spawned = route != null && route.getActiveFleet() != null;
        String where = "";
        if (spawned && fleet.getContainingLocation() != null) {
            where = fleet.getContainingLocation().getName();
        } else if (route != null && route.getMarket() != null) {
            where = "near " + route.getMarket().getName();
        }
        return new Group(id, name(psf), commander == null ? "" : commander.getNameString(),
                fleet == null ? 0 : fleet.getFleetData().getNumMembers(), fleet == null ? 0 : fleet.getFleetPoints(),
                task, where, spawned ? fleet.getId() : "");
    }

    /** {@code PlayerSpecialForcesIntel.getActiveIntelList}. */
    static List<BaseIntelPlugin> activeGroups() throws NexCallException {
        List<BaseIntelPlugin> out = new ArrayList<>();
        Class<?> type = CoopNexCalls.type(PSF_INTEL);
        for (IntelInfoPlugin intel : Global.getSector().getIntelManager().getIntel(type)) {
            if (intel instanceof BaseIntelPlugin psf && !intel.isEnding() && !intel.isEnded()) {
                out.add(psf);
            }
        }
        return out;
    }

    static BaseIntelPlugin find(String id) throws NexCallException {
        if (id == null || id.isEmpty()) {
            return null;
        }
        for (BaseIntelPlugin psf : activeGroups()) {
            if (id.equals(CoopNexCalls.callVirtual(psf, PSF_INTEL, "getId", String.class, new Class<?>[0]))) {
                return psf;
            }
        }
        return null;
    }

    /** {@code SpecialForcesIntel.getName}: public there, protected on {@link BaseIntelPlugin}. */
    static String name(BaseIntelPlugin psf) {
        try {
            return String.valueOf(CoopNexCalls.callVirtual(psf, SF_INTEL, "getName", String.class, new Class<?>[0]));
        } catch (NexCallException ex) {
            return "Task group";
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> ledger() {
        try {
            Map<String, Object> data = Global.getSector().getPersistentData();
            Object list = data.get(LEDGER_KEY);
            if (!(list instanceof List<?>)) {
                list = new ArrayList<String>();
                data.put(LEDGER_KEY, list);
            }
            return (List<String>) list;
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    private static StarSystemAPI system(SectorAPI sector, String id) {
        if (sector == null || id == null || id.isEmpty()) {
            return null;
        }
        for (StarSystemAPI system : sector.getStarSystems()) {
            if (id.equals(system.getId())) {
                return system;
            }
        }
        return null;
    }

    // =============================================================================================
    // Both: a fleet's worth of ships to text and back
    // =============================================================================================

    /** Null when a ship or an officer could not be read. */
    static Payload capture(String name, List<FleetMemberAPI> members, List<PersonAPI> officers, PersonAPI commander,
                           FleetMemberAPI flagship, CampaignFleetAPI cargoOf) {
        List<Officer> outOfficers = new ArrayList<>();
        Map<String, Boolean> listed = new HashMap<>();
        for (PersonAPI person : officers) {
            if (!addOfficer(outOfficers, listed, person)) {
                return null;
            }
        }
        List<Ship> ships = new ArrayList<>();
        int flagshipIndex = -1;
        for (FleetMemberAPI member : members) {
            String detail = CoopFleetMemberCodec.encodeShip(member);
            if (detail == null) {
                return null;
            }
            PersonAPI captain = member.getCaptain();
            String ref = "";
            if (captain != null && !captain.isDefault()) {
                if (captain.isAICore()) {
                    ref = CAPTAIN_AI_CORE + (captain.getAICoreId() == null ? "" : captain.getAICoreId());
                } else {
                    // A captain kept on the ship (not in the fleet's officers): sent as an officer too.
                    if (!addOfficer(outOfficers, listed, captain)) {
                        return null;
                    }
                    ref = CAPTAIN_OFFICER + captain.getId();
                }
            }
            if (member == flagship) {
                flagshipIndex = ships.size();
            }
            ships.add(new Ship(detail, ref));
        }
        Map<String, Integer> cargo = new LinkedHashMap<>();
        if (cargoOf != null && cargoOf.getCargo() != null) {
            for (CargoStackAPI stack : cargoOf.getCargo().getStacksCopy()) {
                if (stack.isCommodityStack() && stack.getSize() >= 1f) {
                    cargo.merge(stack.getCommodityId(), (int) stack.getSize(), Integer::sum);
                }
            }
        }
        String commanderId = commander == null || !listed.containsKey(commander.getId()) ? "" : commander.getId();
        return new Payload(name, ships, outOfficers, commanderId, flagshipIndex, cargo);
    }

    private static boolean addOfficer(List<Officer> out, Map<String, Boolean> listed, PersonAPI person) {
        if (person == null || listed.containsKey(person.getId())) {
            return true;
        }
        String detail = CoopFleetMemberCodec.encodePerson(person);
        if (detail == null) {
            return false;
        }
        listed.put(person.getId(), true);
        out.add(new Officer(person.getId(), detail));
        return true;
    }

    private static PersonAPI captainFor(Ship ship, Map<String, PersonAPI> officers, String factionId) {
        if (!ship.officerId().isEmpty()) {
            return officers.get(ship.officerId());
        }
        String core = ship.aiCoreId();
        if (core.isEmpty()) {
            return null;
        }
        try {
            AICoreOfficerPlugin plugin = Misc.getAICoreOfficerPlugin(core);
            return plugin == null ? null : plugin.createPerson(core, factionId, new Random());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexTaskGroupsLive.class, "Coop could not rebuild AI core captain " + core, ex);
            return null;
        }
    }

    /** Adds a payload's ships, officers and cargo to this game's player fleet. Returns ships added. */
    static int addToPlayerFleet(Payload payload) {
        CampaignFleetAPI fleet = Global.getSector() == null ? null : Global.getSector().getPlayerFleet();
        if (fleet == null || payload == null) {
            return 0;
        }
        Map<String, PersonAPI> officers = new LinkedHashMap<>();
        for (Officer officer : payload.officers()) {
            PersonAPI person = CoopFleetMemberCodec.buildPerson(officer.detail());
            if (person != null) {
                officers.put(officer.id(), person);
                fleet.getFleetData().addOfficer(person);
            }
        }
        int added = 0;
        for (Ship ship : payload.ships()) {
            FleetMemberAPI member = CoopFleetMemberCodec.buildShip(ship.detail());
            if (member == null) {
                CoopLog.warn(CoopNexTaskGroupsLive.class, "Coop could not rebuild a task group ship on this game");
                continue;
            }
            PersonAPI captain = captainFor(ship, officers, fleet.getFaction() == null ? "player" : fleet.getFaction().getId());
            if (captain != null) {
                member.setCaptain(captain);
            }
            fleet.getFleetData().addFleetMember(member);
            added++;
        }
        for (Map.Entry<String, Integer> stack : payload.cargo().entrySet()) {
            try {
                fleet.getCargo().addCommodity(stack.getKey(), stack.getValue());
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopNexTaskGroupsLive.class, "Coop skipped task group cargo " + stack.getKey(), ex);
            }
        }
        fleet.getFleetData().setSyncNeeded();
        fleet.forceSync();
        return added;
    }

    // =============================================================================================
    // Guest
    // =============================================================================================

    /**
     * The guest pressed "Create" in Nexerelin's task group screen (co-op's rules row in place of
     * {@code Nex_SpecialForcesConfig done}). Sends the temporary fleet to the host's game and closes
     * the screen as {@code done} would; the ships are now the host's group's. Returns false, with a
     * line in the dialog and nothing changed, when the fleet cannot be sent.
     */
    static boolean guestCreate(InteractionDialogAPI dialog, Map<String, MemoryAPI> memoryMap) {
        TextPanelAPI text = dialog.getTextPanel();
        MemoryAPI local = memoryMap == null ? null : memoryMap.get(MemKeys.LOCAL);
        SectorEntityToken target = dialog.getInteractionTarget();
        if (!(target instanceof CampaignFleetAPI temp) || local == null
                || !temp.getMemoryWithoutUpdate().getBoolean(MEM_TEMP_FLEET)) {
            say(text, "Co-op could not find the task group being made; nothing was sent.", false);
            return false;
        }
        SectorEntityToken origin = local.getEntity(MEM_ORIG_TARGET);
        MarketAPI market = origin == null ? null : origin.getMarket();
        if (market == null) {
            say(text, "Co-op could not tell which market this task group is made at; nothing was sent.", false);
            return false;
        }
        List<PersonAPI> officers = new ArrayList<>();
        for (OfficerDataAPI data : temp.getFleetData().getOfficersCopy()) {
            if (data.getPerson() != null && !data.getPerson().isAICore()) {
                officers.add(data.getPerson());
            }
        }
        List<FleetMemberAPI> members = temp.getFleetData().getMembersListCopy();
        Payload payload = capture("", members, officers, temp.getCommander(), temp.getFlagship(), null);
        String problem = payload == null ? "a ship or an officer could not be read" : payload.problemForCreate(
                Global.getSettings().getMaxShipsInFleet());
        if (problem != null) {
            say(text, "Co-op: " + problem + "; nothing was sent.", false);
            return false;
        }
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put(F_MARKET, CoopNexDialogRequests.wireId(market.getId()));
        fields.put(F_PAYLOAD, payload.encode());
        String id = CoopNexActions.queue(CoopNexActions.TASKGROUP_CREATE, fields);
        CoopNexTaskGroups.remember(id, payload);

        // As Nex_SpecialForcesConfig.done, minus sf.init: the group starts on the host's game. The
        // local intel was never added to the intel manager; ending it stops it from ever starting.
        Object local_sf = temp.getMemoryWithoutUpdate().get(MEM_SF_INTEL);
        if (local_sf instanceof BaseIntelPlugin intel) {
            intel.endImmediately();
        }
        for (FleetMemberAPI member : members) {
            temp.getFleetData().removeFleetMember(member);
        }
        for (PersonAPI person : officers) {
            temp.getFleetData().removeOfficer(person);
        }
        local.unset(MEM_CREATE);
        dialog.setInteractionTarget(origin);
        if (dialog.getPlugin() instanceof RuleBasedDialog rules) {
            rules.updateMemory();
        }
        try {
            CoopNexCalls.callStatic(VISUAL_PANEL, "clearPanel", void.class,
                    new Class<?>[] {InteractionDialogAPI.class, Map.class}, dialog, memoryMap);
        } catch (NexCallException ex) {
            CoopLog.warn(CoopNexTaskGroupsLive.class, "Coop could not clear Nexerelin's panel: " + ex.getMessage());
        }
        say(text, SENT_LINE, true);
        FireBest.fire(null, dialog, memoryMap, "PickGreeting");
        return true;
    }

    /** The guest: what an answer means for its ships ({@link CoopNexTaskGroups#onAnswer}). */
    static void guestAnswered(CoopNexActionRecord answer) {
        CoopNexTaskGroups.Decision decision = CoopNexTaskGroups.onAnswer(answer);
        if (decision.effect() == CoopNexTaskGroups.Effect.NONE) {
            return;
        }
        try {
            int added = addToPlayerFleet(decision.payload());
            CoopLog.info(CoopNexTaskGroupsLive.class, "Coop " + decision.effect() + " task group ships for "
                    + answer.id() + ": " + added + " of " + decision.payload().ships().size());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexTaskGroupsLive.class, "Coop could not add task group ships for " + answer.id(), ex);
        }
    }

    /** The guest: one stand-in per host group. */
    static void guestApplyGroups(String body) {
        try {
            SectorAPI sector = Global.getSector();
            Map<String, CoopNexTaskGroupIntel> have = standIns();
            CoopNexTaskGroups.Plan plan = CoopNexTaskGroups.plan(have.keySet(), CoopNexTaskGroups.decodeGroups(body));
            for (Group group : plan.add()) {
                CoopNexTaskGroupIntel standIn = new CoopNexTaskGroupIntel(group);
                sector.getIntelManager().addIntel(standIn, true, null);
            }
            for (Group group : plan.update()) {
                have.get(group.id()).update(group);
            }
            for (String gone : plan.end()) {
                CoopNexTaskGroupIntel standIn = have.get(gone);
                standIn.endImmediately();
                sector.getIntelManager().removeIntel(standIn);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexTaskGroupsLive.class, "Coop could not show the host's task groups", ex);
        }
    }

    static Map<String, CoopNexTaskGroupIntel> standIns() {
        Map<String, CoopNexTaskGroupIntel> out = new LinkedHashMap<>();
        for (IntelInfoPlugin plugin : new ArrayList<>(Global.getSector().getIntelManager()
                .getIntel(CoopNexTaskGroupIntel.class))) {
            if (plugin instanceof CoopNexTaskGroupIntel standIn && !standIn.isEnded()) {
                CoopNexTaskGroupIntel twin = out.put(standIn.groupId(), standIn);
                if (twin != null) {
                    twin.endImmediately();
                    Global.getSector().getIntelManager().removeIntel(twin);
                }
            }
        }
        return out;
    }

    /** The guest's mirror of the host's fleet, by the tag the NPC mirror carries. */
    static CampaignFleetAPI mirror(String fleetId) {
        SectorAPI sector = Global.getSector();
        if (sector == null || fleetId == null || fleetId.isEmpty()) {
            return null;
        }
        List<LocationAPI> order = new ArrayList<>();
        if (sector.getPlayerFleet() != null && sector.getPlayerFleet().getContainingLocation() != null) {
            order.add(sector.getPlayerFleet().getContainingLocation());
        }
        order.add(sector.getHyperspace());
        order.addAll(sector.getStarSystems());
        for (LocationAPI location : order) {
            if (location == null) {
                continue;
            }
            for (CampaignFleetAPI fleet : location.getFleets()) {
                if (fleet != null && fleet.isAlive()
                        && fleetId.equals(fleet.getMemoryWithoutUpdate().get(CoopMirrorTags.NPC_MIRROR_TAG))) {
                    return fleet;
                }
            }
        }
        return null;
    }

    static void say(TextPanelAPI text, String line, boolean ok) {
        if (text == null) {
            return;
        }
        text.setFontSmallInsignia();
        text.addPara(line, ok ? Misc.getHighlightColor() : Misc.getNegativeHighlightColor());
        text.setFontInsignia();
    }
}
