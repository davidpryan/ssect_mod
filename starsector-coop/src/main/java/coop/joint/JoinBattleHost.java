package coop.joint;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatFleetManagerAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import coop.combat.CoopBattleBridge;
import coop.combat.CoopPartnerPilot;
import coop.util.CoopLog;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Join any battle, on the fighting machine. Each combat frame (paused frames too) it reads the
 * other player's requests to fly a ship of this battle, checks them against the battle as it is
 * now, deploys a reserve if that was the pick, and hands the ship to Cooperative Combat player 2
 * through the engine's custom data ({@link JoinBattleWire}). Every {@code BATTLE_STATUS} carries the
 * join lines: who flies what, the reserves, and how the newest request went.
 *
 * <p>It needs no partner fleet in the battle: the joiner may fly any of the fighting player's ships
 * except the one they fly and their flagship, and any of their own ships when their fleet is there.
 * The fighting player is not asked; they see a line saying who now flies which ship.
 *
 * <p>Every engine call is wrapped by the bridge, and nothing here throws on a missing piece: no
 * Cooperative Combat, an old fork, no player 2 keys and no sector all end as a refusal in words.
 */
public final class JoinBattleHost implements CoopBattleBridge.JoinHost {

    static final int MAX_SHIP_LINES = 200;
    static final int MAX_RESERVE_LINES = 100;
    private static final Color INFO = new Color(120, 220, 255);
    private static final Color REFUSED = new Color(255, 190, 90);

    private String battleId = "";
    private long lastSeq = -1L;
    private JoinBattleWire.Request pending;
    private Waiting waiting;
    private JoinBattleWire.Result result;
    private Boolean ccEnabled;
    private int deployCount;
    private boolean loggedState;

    /** A request written to the engine, waiting for Cooperative Combat's answer. */
    private record Waiting(long seq, JoinBattleWire.Kind kind, String shipId, String name, long sinceMillis) {
    }

    /** What every check in one frame reads once. */
    private record Context(ShipAPI playerShip, BattleAPI battle, CampaignFleetAPI playerFleet,
                           String playerFlagshipId, Object player2Ship, Object player3Ship) {
    }

    @Override
    public void onCombatFrame(CombatEngineAPI engine, String battleId, long nowMillis) {
        if (engine == null) {
            return;
        }
        String id = battleId == null ? "" : battleId;
        if (!id.equals(this.battleId)) {
            reset(id);
        }
        if (!loggedState) {
            loggedState = true;
            CoopLog.info(JoinBattleHost.class, "Coop join: this battle can be joined: " + ccState(engine)
                    + " (Cooperative Combat " + (coopCombatEnabled() ? "on" : "off") + ", pilot requests "
                    + Boolean.TRUE.equals(engine.getCustomData().get(JoinBattleWire.CC_PILOT_REQUESTS)) + ")");
        }
        for (String line : JointHooks.drainPilotRequests()) {
            JoinBattleWire.Request request = JoinBattleWire.decodeRequest(line);
            if (request == null) {
                CoopLog.warn(JoinBattleHost.class, "Coop join: unreadable request " + line);
                continue;
            }
            if (!request.battleId().equals(id)) {
                CoopLog.info(JoinBattleHost.class, "Coop join: request " + request.seq() + " was for battle "
                        + request.battleId() + ", not " + id + "; dropped");
                continue;
            }
            if (request.seq() <= lastSeq) {
                continue;
            }
            lastSeq = request.seq();
            pending = request;
        }
        if (pending != null) {
            JoinBattleWire.Request request = pending;
            pending = null;
            start(engine, request, nowMillis);
        }
        if (waiting != null) {
            poll(engine, nowMillis);
        }
    }

    @Override
    public List<String> statusLines(CombatEngineAPI engine) {
        List<String> lines = new ArrayList<>();
        if (engine == null) {
            return lines;
        }
        Context c = context(engine);
        CombatFleetManagerAPI side0 = engine.getFleetManager(0);
        float points = side0 == null ? 0f : side0.getCurrStrength();
        float max = side0 == null ? 0f : side0.getMaxStrength();
        Object keys = engine.getCustomData().get(CoopPartnerPilot.COOP_COMBAT_KEYS_PREFIX + JoinBattleWire.JOIN_PLAYER);
        lines.add(JoinBattleWire.encodeInfo(new JoinBattleWire.Info(ccState(engine),
                JoinBattleKeys.describe(keys instanceof Map<?, ?> map ? map : null), points, max)));
        int ships = 0;
        for (ShipAPI ship : engine.getShips()) {
            if (ship == null || ship.isFighter() || ship.isDrone() || ship.isShuttlePod() || ship.getOwner() != 0
                    || ship.getId() == null) {
                continue;
            }
            if (++ships > MAX_SHIP_LINES) {
                break;
            }
            JoinBattleWire.Owner owner = ownerOf(c, ship.getFleetMember(), ship);
            lines.add(JoinBattleWire.encodeShip(new JoinBattleWire.ShipSeat(ship.getId(), pilotOf(c, ship, owner),
                    owner, hullName(ship.getHullSpec() == null ? null : ship.getHullSpec().getHullName()))));
        }
        if (side0 != null) {
            boolean fullRetreat = fullRetreat(side0);
            int reserves = 0;
            for (FleetMemberAPI member : side0.getReservesCopy()) {
                if (member == null || member.getId() == null) {
                    continue;
                }
                JoinBattleWire.Owner owner = ownerOf(c, member, null);
                if (owner == JoinBattleWire.Owner.ALLY) {
                    continue;
                }
                if (++reserves > MAX_RESERVE_LINES) {
                    break;
                }
                lines.add(JoinBattleWire.encodeReserve(new JoinBattleWire.Reserve(member.getId(), member.getShipName(),
                        hullName(member.getHullSpec() == null ? null : member.getHullSpec().getHullName()), owner,
                        reservePilot(c, member, owner, fullRetreat, points, max), member.getDeploymentPointsCost())));
            }
        }
        if (result != null) {
            lines.add(JoinBattleWire.encodeResult(result));
        }
        return lines;
    }

    @Override
    public void onBattleEnded() {
        reset("");
    }

    // ---- one request -------------------------------------------------------------------------------

    private void start(CombatEngineAPI engine, JoinBattleWire.Request request, long now) {
        String joiner = joinerName();
        CoopLog.info(JoinBattleHost.class, "Coop join: " + joiner + " asks " + request.kind() + " "
                + request.id() + " (request " + request.seq() + ")");
        String why = JoinBattleWire.ccRefusal(ccState(engine), null);
        if (!why.isEmpty()) {
            refuse(request.seq(), request.id(), "", why);
            return;
        }
        if (waiting != null) {
            // A newer pick replaces one Cooperative Combat has not answered yet.
            clearRequest(engine, waiting);
            waiting = null;
        }
        Context c = context(engine);
        switch (request.kind()) {
            case RELEASE -> send(engine, request.seq(), JoinBattleWire.Kind.RELEASE, "", "", now, "Letting go of your ship");
            case SHIP -> {
                ShipAPI ship = findShip(engine, request.id());
                if (ship == null) {
                    refuse(request.seq(), request.id(), "", "that ship is no longer in the battle");
                    return;
                }
                JoinBattleWire.Pilot pilot = pilotOf(c, ship, ownerOf(c, ship.getFleetMember(), ship));
                if (pilot != JoinBattleWire.Pilot.OPEN) {
                    refuse(request.seq(), ship.getId(), ship.getName(), JoinBattleWire.refusal(pilot, null));
                    return;
                }
                send(engine, request.seq(), JoinBattleWire.Kind.SHIP, ship.getId(), ship.getName(), now,
                        "Taking " + ship.getName());
            }
            case RESERVE -> deployAndFly(engine, request, c, now);
        }
    }

    private void deployAndFly(CombatEngineAPI engine, JoinBattleWire.Request request, Context c, long now) {
        CombatFleetManagerAPI side0 = engine.getFleetManager(0);
        FleetMemberAPI member = null;
        if (side0 != null) {
            for (FleetMemberAPI reserve : side0.getReservesCopy()) {
                if (reserve != null && request.id().equals(reserve.getId())) {
                    member = reserve;
                    break;
                }
            }
        }
        if (member == null) {
            refuse(request.seq(), request.id(), "", "that ship is no longer in reserve");
            return;
        }
        JoinBattleWire.Owner owner = ownerOf(c, member, null);
        JoinBattleWire.Pilot pilot = reservePilot(c, member, owner, fullRetreat(side0), side0.getCurrStrength(),
                side0.getMaxStrength());
        if (pilot != JoinBattleWire.Pilot.OPEN) {
            refuse(request.seq(), "", member.getShipName(), JoinBattleWire.refusal(pilot, null));
            return;
        }
        float[] at = JointDeployPicker.entryPoint(deployCount++, engine.getMapWidth(), engine.getMapHeight());
        ShipAPI ship = side0.spawnFleetMember(member, new Vector2f(at[0], at[1]), at[2],
                CoopPartnerPilot.SPAWN_INITIAL_BURN_SECONDS);
        if (ship == null || ship.getId() == null) {
            refuse(request.seq(), "", member.getShipName(), "the battle did not take the ship");
            CoopLog.warn(JoinBattleHost.class, "Coop join: spawnFleetMember returned no ship for " + member.getShipName());
            return;
        }
        // Vanilla's own deploy path takes the member out of reserves; spawnFleetMember may not, and
        // the admiral could then deploy it a second time (as in JointCommandCombatPlugin.deployNext).
        side0.removeFromReserves(member);
        if (owner == JoinBattleWire.Owner.PARTNER) {
            ship.setCustomData(CoopPartnerPilot.PARTNER_SHIP_KEY, Boolean.TRUE);
        }
        CoopLog.info(JoinBattleHost.class, "Coop join: deployed " + member.getShipName() + " from reserve for "
                + joinerName() + ", strength now " + side0.getCurrStrength() + "/" + side0.getMaxStrength());
        send(engine, request.seq(), JoinBattleWire.Kind.RESERVE, ship.getId(), member.getShipName(), now,
                "Deploying " + member.getShipName());
    }

    private void send(CombatEngineAPI engine, long seq, JoinBattleWire.Kind kind, String shipId, String name, long now,
                      String working) {
        engine.getCustomData().put(JoinBattleWire.PILOT_REQUEST_PREFIX + JoinBattleWire.JOIN_PLAYER,
                JoinBattleWire.engineRequest(seq, shipId));
        waiting = new Waiting(seq, kind, shipId, name == null ? "" : name, now);
        result = new JoinBattleWire.Result(seq, JoinBattleWire.ResultState.WORKING, shipId, name, working);
    }

    private void poll(CombatEngineAPI engine, long now) {
        Map<String, Object> data = engine.getCustomData();
        String resultKey = JoinBattleWire.PILOT_RESULT_PREFIX + JoinBattleWire.JOIN_PLAYER;
        JoinBattleWire.EngineResult answer = JoinBattleWire.decodeEngineResult(data.get(resultKey));
        Waiting w = waiting;
        if (answer != null && answer.seq() == w.seq()) {
            data.remove(resultKey);
            waiting = null;
            String joiner = joinerName();
            if (!answer.ok()) {
                refuse(w.seq(), w.shipId(), w.name(), answer.detail().isBlank()
                        ? "Cooperative Combat would not hand it over" : answer.detail());
                return;
            }
            if (w.kind() == JoinBattleWire.Kind.RELEASE) {
                ShipAPI released = findShip(engine, answer.detail());
                String name = released == null ? "" : released.getName();
                result = new JoinBattleWire.Result(w.seq(), JoinBattleWire.ResultState.RELEASED, answer.detail(), name,
                        name.isEmpty() ? "You are not flying a ship" : "The AI flies " + name + " again");
                message(engine, joiner + (name.isEmpty() ? " stopped flying" : " handed " + name + " back to the AI"), INFO);
            } else {
                result = new JoinBattleWire.Result(w.seq(), JoinBattleWire.ResultState.OK, w.shipId(), w.name(),
                        "You fly " + w.name());
                message(engine, joiner + " now flies " + w.name(), INFO);
            }
            CoopLog.info(JoinBattleHost.class, "Coop join: Cooperative Combat answered request " + w.seq() + ": "
                    + result.state() + " " + result.name());
            return;
        }
        if (now - w.sinceMillis() >= JoinBattleWire.ANSWER_TIMEOUT_MILLIS || now < w.sinceMillis()) {
            clearRequest(engine, w);
            waiting = null;
            refuse(w.seq(), w.shipId(), w.name(), "Cooperative Combat did not take the ship in time");
            CoopLog.warn(JoinBattleHost.class, "Coop join: no answer from Cooperative Combat to request " + w.seq()
                    + " within " + JoinBattleWire.ANSWER_TIMEOUT_MILLIS + " ms");
        }
    }

    private static void clearRequest(CombatEngineAPI engine, Waiting w) {
        String key = JoinBattleWire.PILOT_REQUEST_PREFIX + JoinBattleWire.JOIN_PLAYER;
        if (JoinBattleWire.engineRequest(w.seq(), w.shipId()).equals(engine.getCustomData().get(key))) {
            engine.getCustomData().remove(key);
        }
    }

    private void refuse(long seq, String shipId, String name, String why) {
        result = new JoinBattleWire.Result(seq, JoinBattleWire.ResultState.REFUSED, shipId, name, why);
        CoopLog.info(JoinBattleHost.class, "Coop join: request " + seq + " refused: " + why);
    }

    // ---- what the battle looks like ------------------------------------------------------------------

    private Context context(CombatEngineAPI engine) {
        Map<String, Object> data = engine.getCustomData();
        CampaignFleetAPI playerFleet = null;
        String flagshipId = null;
        try {
            playerFleet = Global.getSector() == null ? null : Global.getSector().getPlayerFleet();
            FleetMemberAPI flagship = playerFleet == null ? null : playerFleet.getFlagship();
            flagshipId = flagship == null ? null : flagship.getId();
        } catch (RuntimeException | LinkageError ex) {
            // no sector: every owner falls back to the ship's own flags
        }
        return new Context(engine.getPlayerShip(), JointRosterReader.currentBattle(), playerFleet, flagshipId,
                data.get(JoinBattleWire.PILOTED_SHIP_PREFIX + 2), data.get(JoinBattleWire.PILOTED_SHIP_PREFIX + 3));
    }

    private static JoinBattleWire.Owner ownerOf(Context c, FleetMemberAPI member, ShipAPI ship) {
        if (c.battle() != null && member != null) {
            try {
                CampaignFleetAPI source = c.battle().getSourceFleet(member);
                if (source != null) {
                    if (source == c.playerFleet()) {
                        return JoinBattleWire.Owner.FIGHTER;
                    }
                    return JointRosterReader.isPartnerMirror(source) ? JoinBattleWire.Owner.PARTNER
                            : JoinBattleWire.Owner.ALLY;
                }
            } catch (RuntimeException | LinkageError ex) {
                // fall back to the ship's flags
            }
        }
        if (ship == null) {
            return JoinBattleWire.Owner.ALLY;
        }
        Map<String, Object> data = ship.getCustomData();
        if (data != null && Boolean.TRUE.equals(data.get(CoopPartnerPilot.PARTNER_SHIP_KEY))) {
            return JoinBattleWire.Owner.PARTNER;
        }
        return ship.isAlly() ? JoinBattleWire.Owner.ALLY : JoinBattleWire.Owner.FIGHTER;
    }

    private static JoinBattleWire.Pilot pilotOf(Context c, ShipAPI ship, JoinBattleWire.Owner owner) {
        FleetMemberAPI member = ship.getFleetMember();
        boolean flagship = owner == JoinBattleWire.Owner.FIGHTER && isFighterFlagship(c, member);
        boolean stationOrModule = ship.isStation() || ship.isStationModule() || ship.getParentStation() != null;
        boolean flownByCc;
        try {
            flownByCc = JointRosterReader.flownByCoopCombat(ship);
        } catch (RuntimeException | LinkageError ex) {
            flownByCc = false;
        }
        return JoinBattleWire.deployedPilot(ship.isAlive() && !ship.isHulk(), ship == c.playerShip(),
                JoinBattleWire.ccPlayerOf(ship.getId(), c.player2Ship(), c.player3Ship()), flownByCc, owner,
                stationOrModule, flagship, ship.isRetreating(), ship.getShipAI() != null);
    }

    private static JoinBattleWire.Pilot reservePilot(Context c, FleetMemberAPI member, JoinBattleWire.Owner owner,
                                                     boolean fullRetreat, float points, float max) {
        float cr = member.getRepairTracker() == null ? 1f : member.getRepairTracker().getCR();
        return JoinBattleWire.reservePilot(owner, isFighterFlagship(c, member), member.isMothballed(), cr,
                fullRetreat, member.getDeploymentPointsCost(), points, max);
    }

    private static boolean isFighterFlagship(Context c, FleetMemberAPI member) {
        if (member == null) {
            return false;
        }
        if (c.playerFlagshipId() != null && c.playerFlagshipId().equals(member.getId())) {
            return true;
        }
        try {
            return c.playerFlagshipId() == null && member.isFlagship();
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    private static boolean fullRetreat(CombatFleetManagerAPI side0) {
        try {
            return side0 != null && side0.getTaskManager(false) != null && side0.getTaskManager(false).isInFullRetreat();
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    private static ShipAPI findShip(CombatEngineAPI engine, String shipId) {
        if (shipId == null || shipId.isEmpty()) {
            return null;
        }
        for (ShipAPI ship : engine.getShips()) {
            if (ship != null && shipId.equals(ship.getId())) {
                return ship;
            }
        }
        return null;
    }

    private JoinBattleWire.CcState ccState(CombatEngineAPI engine) {
        Map<String, Object> data = engine.getCustomData();
        return JoinBattleWire.ccState(coopCombatEnabled(),
                Boolean.TRUE.equals(data.get(JoinBattleWire.CC_PILOT_REQUESTS)),
                data.get(CoopPartnerPilot.COOP_COMBAT_KEYS_PREFIX + JoinBattleWire.JOIN_PLAYER) != null);
    }

    private boolean coopCombatEnabled() {
        if (ccEnabled == null) {
            try {
                ccEnabled = Global.getSettings() != null && Global.getSettings().getModManager()
                        .isModEnabled(CoopPartnerPilot.COOP_COMBAT_MOD_ID);
            } catch (RuntimeException | LinkageError ex) {
                ccEnabled = Boolean.FALSE;
            }
        }
        return ccEnabled;
    }

    private static String hullName(String raw) {
        return raw == null ? "" : raw;
    }

    private static String joinerName() {
        String name = JointHooks.partnerName();
        return name == null || name.isBlank() ? "Your partner" : name.trim();
    }

    private static void message(CombatEngineAPI engine, String text, Color color) {
        try {
            if (engine.getCombatUI() != null) {
                engine.getCombatUI().addMessage(1, color, text);
            }
        } catch (RuntimeException | LinkageError ex) {
            // a missing line is cosmetic
        }
    }

    private void reset(String battleId) {
        this.battleId = battleId;
        lastSeq = -1L;
        pending = null;
        waiting = null;
        result = null;
        deployCount = 0;
        loggedState = false;
    }
}
