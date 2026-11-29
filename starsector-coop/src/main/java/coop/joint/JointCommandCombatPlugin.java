package coop.joint;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.combat.AdmiralAIPlugin;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.BattleObjectiveAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatFleetManagerAPI;
import com.fs.starfarer.api.combat.CombatTaskManagerAPI;
import com.fs.starfarer.api.combat.DeployedFleetMemberAPI;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import coop.combat.CoopPartnerPilot;
import coop.combat.CoopStalledAdvance;
import coop.util.CoopLog;
import org.lwjgl.input.Keyboard;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Joint fleet command inside a battle. Runs on the machine fighting it, registered in
 * {@code data/config/settings.json} next to {@code CoopPartnerPilotCombatPlugin}.
 *
 * <p>Each frame it may: turn wingman hotkeys into orders (the partner's keys arrive over the
 * stream as local keys), apply orders that arrived from the partner's own machine
 * ({@link JointHooks#drainRemoteOrders}), apply the shared doctrine (automatic retreat, stance),
 * guard against transfer of command into a partner ship, and stream the tactical snapshot to the
 * partner's map. All orders pass {@link JointOrderAuthority}, then {@link JointOrderPlan}, then the
 * engine through {@link JointEngineTaskPort}, and every one is answered (combat message or ack).
 *
 * <p><b>Inert</b> unless {@code coop.joint.mode} is not OFF, this is a campaign battle and the
 * partner's fleet mirror is on side 0. Orders are handled while combat is paused, as vanilla's own
 * war room does; doctrine and command-point regeneration wait for unpaused time.
 *
 * <p>Never throws: an exception escaping a combat plugin ends the player's battle.
 */
public class JointCommandCombatPlugin extends BaseEveryFrameCombatPlugin {

    private static final Color INFO = new Color(120, 220, 255);
    private static final Color REFUSED = new Color(255, 170, 90);
    private static final float ROSTER_MAX_AGE = 0.25f;
    private static final float DOCTRINE_INTERVAL = 1f;
    private static final float QUIET_ADMIRAL_AFTER = 5f;

    private CombatEngineAPI engine;
    private JointCommandSettings settings;
    private JointDoctrine doctrine = JointDoctrine.NONE;
    private JointKeyBindings partnerKeys = JointKeyBindings.none();
    private JointKeyBindings fighterKeys = JointKeyBindings.none();
    /** What the game must not see while an order modifier is held; set with the keys. */
    private JointChordGuard chordGuard = JointChordGuard.NONE;
    /**
     * Set when {@link #processInputPreCoreControls} read this frame's keys; {@code advance} reads
     * them itself only on a frame without it (the first one, before the partner check has run).
     */
    private boolean keysReadBeforeCore;
    /** Keys whose press the game did not see; their release is hidden too, modifier held or not. */
    private final Set<Integer> hiddenPresses = new HashSet<>();
    private JointOrderAuthority authority;
    private final JointStanceBook stances = new JointStanceBook();

    private Boolean partnerInBattle;
    private JointRosterReader.Snapshot snap;
    private float rosterAt = -1f;
    private float doctrineAt = -1f;
    private long tacticalSeq;
    private String battleId;

    private final Set<String> doctrineRetreated = new HashSet<>();
    private final Set<String> doctrineStanced = new HashSet<>();
    private final Set<String> transferWarned = new HashSet<>();
    private String partnerStance = "";
    private String fighterStance = "";
    private boolean partnerGaveOrders;
    private boolean admiralQuieted;
    private boolean sharedRetreatAnnounced;
    private final Set<String> sharedRetreatOrdered = new HashSet<>();
    private ShipAPI lastFighterShip;
    private boolean finished;
    private int failures;
    private final CoopStalledAdvance stall = new CoopStalledAdvance();
    /** Whether the partner's map is open; sets how often the snapshot goes out. */
    private final JointMapWatch mapWatch = new JointMapWatch();
    private long tacticalAtMillis;
    private boolean tacticalNow;
    private Boolean watchLogged;
    /** Combat clock at the last {@code advance}, so the render stand-in's clock keeps moving. */
    private float lastAdvanceNow;
    /** The partner flying a ship from their own machine ({@link JointPilotInput}). */
    private final JointRemotePilot remotePilot = new JointRemotePilot();
    private int pilotPlayer = JointRemotePilot.DEFAULT_PLAYER;
    private Boolean pilotActiveLogged;
    /**
     * {@link JointRemotePilot#KEY_TEST_AI_WHEN_AWAY} for this battle: TRUE only in a test run (the
     * bridge on and the partner on this computer), read once at {@link #init}, else null.
     */
    private Boolean testAiWhenAway;
    /** The partner's connection dropping while they fly a ship here: pause once and say so. */
    private final JointPilotDropWatch dropWatch = new JointPilotDropWatch();
    /** Whether the partner's battle view is open; the view streams only then. */
    private final JointViewWatch viewWatch = new JointViewWatch();
    private final JointViewCapture viewCapture = new JointViewCapture();
    private long viewIntervalMillis = 1000L / JointViewWatch.DEFAULT_RATE;
    private long viewAtMillis;
    private Boolean viewLogged;
    private long viewFrames;
    private long viewBytes;
    private int viewLargest;

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
        try {
            settings = JointHooks.settings();
            if (!settings.enabled()) {
                return;
            }
            doctrine = JointHooks.doctrine();
            partnerKeys = JointHooks.partnerKeys();
            fighterKeys = JointHooks.fighterKeys();
            authority = new JointOrderAuthority(settings, new JointCommandPoints(settings));
            battleId = Long.toString(System.currentTimeMillis(), 36);
            pilotPlayer = JointRemotePilot.player(JointHooks.rawSettings());
            boolean bridge = coop.debug.CoopAgentBridge.installed();
            testAiWhenAway = JointRemotePilot.testAiWhenAway(bridge, bridge && JointHooks.partnerSameComputer());
            if (bridge && testAiWhenAway == null) {
                CoopLog.warn(JointCommandCombatPlugin.class, "Coop joint remote pilot: the test bridge is on"
                        + " but the partner is on another computer, so the AI never flies their ship");
            }
            viewIntervalMillis = JointViewWatch.intervalMillis(JointHooks.rawSettings());
            int stale = JointHooks.drainRemoteOrders().size();
            if (stale > 0) {
                // Orders queued before this battle were meant for an earlier one; never replay them here.
                CoopLog.info(JointCommandCombatPlugin.class, "Coop joint command dropped " + stale
                        + " order(s) left over from before this battle");
            }
        } catch (RuntimeException | LinkageError ex) {
            settings = JointCommandSettings.DEFAULTS;
            CoopLog.warn(JointCommandCombatPlugin.class, "Coop joint command could not start", ex);
        }
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (finished || engine == null || settings == null || !settings.enabled() || authority == null) {
            return;
        }
        stall.onAdvance(System.currentTimeMillis());
        try {
            if (!engine.isInCampaign() || engine.isInCampaignSim() || engine.isSimulation()) {
                return;
            }
            if (partnerInBattle == null) {
                partnerInBattle = partnerMirrorOnOurSide();
                CoopLog.info(JointCommandCombatPlugin.class, "Coop joint command " + (partnerInBattle
                        ? "active: mode " + settings.mode() + ", cp " + settings.cpMode() : "idle: no partner fleet here (a partner who joined still flies)"));
                if (partnerInBattle) {
                    resolveKeys();
                }
            }
            if (!partnerInBattle) {
                flyWithoutJointCommand();
                return;
            }
            if (engine.isCombatOver()) {
                finish();
                return;
            }
            float now = engine.getTotalElapsedTime(true);
            lastAdvanceNow = now;
            boolean paused = engine.isPaused();
            if (!paused) {
                authority.points().advance(amount);
            }
            if (!keysReadBeforeCore) {
                handleKeys(events, now);
            }
            keysReadBeforeCore = false;
            long nowMillis = System.currentTimeMillis();
            for (String body : JointHooks.drainRemoteOrders()) {
                if (remotePilot.offer(body, nowMillis) || mapSignal(body, nowMillis)
                        || viewSignal(body, nowMillis)) {
                    continue;
                }
                JointOrder order = JointOrderCodec.decode(body);
                if (order == null) {
                    continue;
                }
                process(order, now, true);
            }
            publishRemotePilot(nowMillis);
            if (!paused && now - doctrineAt >= DOCTRINE_INTERVAL) {
                doctrineAt = now;
                applyDoctrine(now);
                applySharedRetreat(now);
            }
            guardTransfer();
            maybeQuietAdmiral();
            maybeSendTactical(nowMillis);
            maybeSendView(nowMillis);
        } catch (RuntimeException | LinkageError ex) {
            if (failures++ < 5) {
                CoopLog.warn(JointCommandCombatPlugin.class, "Coop joint command frame failed", ex);
            }
        }
    }

    /**
     * Reads the order keys before the game's own controls see them (the engine calls this ahead of
     * the tactical map and the player's ship, paused or not), so an order press never also does
     * what the key does in vanilla: Enter retreating player 1's flagship, or a Mac letter firing a
     * map shortcut. See {@link JointChordGuard}.
     */
    @Override
    public void processInputPreCoreControls(float amount, List<InputEventAPI> events) {
        if (finished || engine == null || settings == null || !settings.enabled() || authority == null
                || !Boolean.TRUE.equals(partnerInBattle)) {
            return;
        }
        try {
            if (engine.isCombatOver()) {
                return;
            }
            keysReadBeforeCore = true;
            handleKeys(events, engine.getTotalElapsedTime(true));
        } catch (RuntimeException | LinkageError ex) {
            if (failures++ < 5) {
                CoopLog.warn(JointCommandCombatPlugin.class, "Coop joint command key read failed", ex);
            }
        }
    }

    /**
     * Stands in for {@link #advance} if the engine stops calling it while combat is paused (see
     * {@link CoopStalledAdvance}): the partner's map orders still apply and its snapshot still
     * streams, which is exactly when the partner is most likely to be using the map.
     */
    @Override
    public void renderInUICoords(ViewportAPI viewport) {
        if (finished || engine == null || settings == null || !settings.enabled() || authority == null
                || partnerInBattle == null) {
            return;
        }
        long nowMillis = System.currentTimeMillis();
        if (!stall.renderShouldStandIn(nowMillis)) {
            return;
        }
        try {
            if (stall.firstStandIn()) {
                CoopLog.info(JointCommandCombatPlugin.class, "Coop joint command: advance stopped while"
                        + " paused; remote orders and the map stream continue from the render pass");
            }
            if (!partnerInBattle) {
                drainWithoutJointCommand(nowMillis);
                return;
            }
            // The engine clock may stand still with advance; the rate limit and ack timing must not.
            float now = Math.max(engine.getTotalElapsedTime(true),
                    lastAdvanceNow + stall.sinceAdvanceMillis(nowMillis) / 1000f);
            for (String body : JointHooks.drainRemoteOrders()) {
                if (remotePilot.offer(body, nowMillis) || mapSignal(body, nowMillis)
                        || viewSignal(body, nowMillis)) {
                    continue;
                }
                JointOrder order = JointOrderCodec.decode(body);
                if (order != null) {
                    process(order, now, true);
                }
            }
            publishRemotePilot(nowMillis);
            maybeSendTactical(nowMillis);
            maybeSendView(nowMillis);
        } catch (RuntimeException | LinkageError ex) {
            if (failures++ < 5) {
                CoopLog.warn(JointCommandCombatPlugin.class, "Coop joint command paused frame failed", ex);
            }
        }
    }

    // ---- orders ----------------------------------------------------------------------------------

    private JointRosterReader.Snapshot roster(float now) {
        if (snap == null || now - rosterAt >= ROSTER_MAX_AGE || now < rosterAt) {
            snap = JointRosterReader.read(engine);
            rosterAt = now;
        }
        return snap;
    }

    private JointBattlefield battlefield() {
        List<BattleObjectiveAPI> objectives = engine.getObjectives();
        return new JointBattlefield(engine.getMapWidth(), engine.getMapHeight(),
                objectives == null ? 0 : objectives.size(), engine.isCombatOver());
    }

    /** Why the last {@link #process} call applied nothing. */
    private JointRejectReason lastReason = JointRejectReason.NONE;

    /**
     * Authorize, plan, execute, answer. {@code remote} orders are answered with an ack.
     *
     * @return ships the engine confirmed; 0 with {@link #lastReason} set when nothing took
     */
    private int process(JointOrder order, float now, boolean remote) {
        JointRosterReader.Snapshot current = roster(now);
        JointVerdict verdict = authority.authorize(order, current.roster(), battlefield(), now);
        int applied = 0;
        JointRejectReason reason = verdict.reason();
        if (verdict.accepted()) {
            List<JointOrderPlan.Step> steps = JointOrderPlan.plan(verdict, current.roster(), settings.cpMode());
            JointOrderExecutor.Result result = JointOrderExecutor.run(steps,
                    new JointEngineTaskPort(engine, current.ships(), stances));
            applied = result.applied();
            if (!result.tookAny()) {
                authority.refund(verdict);
                reason = JointRejectReason.ENGINE_REFUSED;
            }
            if (result.firstError() != null) {
                CoopLog.warn(JointCommandCombatPlugin.class, "Coop joint order step failed: " + result.firstError());
            }
            if (result.tookAny()) {
                noteApplied(verdict.order());
                rosterAt = -1f; // assignments changed; re-read before the next order
            }
        }
        CoopLog.info(JointCommandCombatPlugin.class, "Coop joint order " + order.issuer() + " " + order.type()
                + " seq " + order.seq() + " subjects " + order.subjects().size() + ": "
                + (applied > 0 ? "applied to " + applied : "refused (" + reason + ")"));
        if (remote) {
            JointHooks.send(JointWire.JOINT_ORDER_ACK, JointOrderCodec.encodeAck(new JointOrderCodec.Ack(order.seq(),
                    order.issuer(), verdict.accepted() && applied > 0, applied > 0 ? JointRejectReason.NONE : reason,
                    applied, authority.points().left(order.issuer()))));
        }
        lastReason = applied > 0 ? JointRejectReason.NONE : reason;
        return applied;
    }

    private void noteApplied(JointOrder order) {
        if (order.issuer() == JointSeat.PARTNER) {
            partnerGaveOrders = true;
        }
        if (order.type() == JointOrderType.STANCE) {
            if (order.issuer() == JointSeat.PARTNER) {
                partnerStance = order.arg();
            } else if (order.issuer() == JointSeat.FIGHTER) {
                fighterStance = order.arg();
            }
        }
    }

    /**
     * Design J4: the partner's keys are a modifier plus their Cooperative Combat keys, which the
     * fork publishes in its {@code init}; that has run by the first {@code advance}. Publishing the
     * modifiers tells the fork to ignore its keys while one is held. Either modifier works on every
     * computer; the platform only orders them (the first is the one an older fork is told about).
     */
    private void resolveKeys() {
        try {
            Object published = engine.getCustomData().get(CoopPartnerPilot.COOP_COMBAT_KEYS_PREFIX + "2");
            Map<String, Integer> ccKeys = new java.util.HashMap<>();
            if (published instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    if (e.getKey() instanceof String name && e.getValue() instanceof Integer code) {
                        ccKeys.put(name, code);
                    }
                }
            }
            JointPlatform platform = JointPlatform.current();
            partnerKeys = JointHooks.partnerKeys(JointKeyBindings.fromCoopCombat(ccKeys,
                    JointKeyBindings.modifiersFor(platform)));
            if (partnerKeys.modifier() > 0) {
                engine.getCustomData().put(CoopPartnerPilot.ORDER_MODIFIER_KEY, partnerKeys.modifier());
                engine.getCustomData().put(CoopPartnerPilot.ORDER_MODIFIER_KEYS, partnerKeys.modifiers());
            }
            JointKeyBindings fighterOnly = fighterKeys.without(partnerKeys.asMap().keySet());
            int dropped = fighterKeys.asMap().size() - fighterOnly.asMap().size();
            fighterKeys = fighterOnly;
            chordGuard = JointChordGuard.of(ccKeys, partnerKeys, fighterKeys);
            CoopLog.info(JointCommandCombatPlugin.class, "Coop joint keys (" + platform + "): partner "
                    + partnerKeys.asMap().size() + " on "
                    + (ccKeys.isEmpty() ? "Cooperative Combat's default" : "their own Cooperative Combat")
                    + " keys, modifier " + partnerKeys.modifiers() + "; fighter " + fighterKeys.asMap().size()
                    + ", modifier " + fighterKeys.modifiers()
                    + (dropped > 0 ? "; " + dropped + " fighter keys left to the partner, who uses them" : "")
                    + "; with a modifier held the game does not see " + chordGuard.partnerKeys().size()
                    + " partner and " + chordGuard.fighterKeys().size() + " fighter keys");
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JointCommandCombatPlugin.class, "Coop joint command could not read the order keys", ex);
        }
    }

    private static boolean held(int keyCode) {
        if (keyCode <= 0) {
            return false;
        }
        try {
            return Keyboard.isKeyDown(keyCode);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    private void handleKeys(List<InputEventAPI> events, float now) {
        if (events == null || events.isEmpty()) {
            return;
        }
        boolean partnerModifier = partnerKeys.modifierHeld(JointCommandCombatPlugin::held);
        boolean fighterModifier = fighterKeys.modifierHeld(JointCommandCombatPlugin::held);
        // With no modifier the fork hides the partner's keys from the game by consuming them first;
        // those presses are still the partner's orders.
        boolean partnerUnmodified = partnerKeys.modifiers().isEmpty();
        for (InputEventAPI event : events) {
            if (event == null || !event.isKeyboardEvent()) {
                continue;
            }
            int code = event.getEventValue();
            if (event.isKeyUpEvent()) {
                // The game gets a release only for a press it saw.
                if (hiddenPresses.remove(code) && !event.isConsumed()) {
                    event.consume();
                }
                continue;
            }
            if (!event.isKeyDownEvent()) {
                continue;
            }
            boolean repeat = event.isRepeat();
            if (!repeat && (!event.isConsumed() || (partnerUnmodified && partnerKeys.actionFor(code) != null))
                    && order(event, code, partnerModifier, fighterModifier, now)) {
                hiddenPresses.add(code);
                continue;
            }
            if (!event.isConsumed() && chordGuard.hides(code, partnerModifier, fighterModifier)) {
                event.consume();
                if (!repeat) {
                    hiddenPresses.add(code);
                }
            } else if (!repeat && !event.isConsumed()) {
                hiddenPresses.remove(code);
            }
        }
    }

    /** Consumes a press that is an order key and gives that order; false for any other key. */
    private boolean order(InputEventAPI event, int code, boolean partnerModifier, boolean fighterModifier,
            float now) {
        JointSeat seat = null;
        JointWingman.Action action = partnerKeys.actionFor(code, partnerModifier);
        if (action != null) {
            seat = JointSeat.PARTNER;
        } else {
            action = fighterKeys.actionFor(code, fighterModifier);
            if (action != null) {
                seat = JointSeat.FIGHTER;
            }
        }
        if (action == null) {
            return false;
        }
        event.consume();
        if (action == JointWingman.Action.DEPLOY_NEXT) {
            deployNext(seat, now);
            return true;
        }
        JointRosterReader.Snapshot current = roster(now);
        String piloted = pilotedKey(seat, current);
        JointWingman.Outcome outcome = JointWingman.build(action, new JointWingman.Context(seat, current.roster(),
                piloted, targetKey(piloted, current), objectivePositions(), doctrine,
                seat == JointSeat.PARTNER ? partnerStance : fighterStance), -1L);
        if (outcome.order() == null) {
            message(label(seat) + outcome.message(), REFUSED);
            return true;
        }
        if (process(outcome.order(), now, false) > 0) {
            message(label(seat) + outcome.message(), INFO);
        } else {
            message(label(seat) + "order refused: " + lastReason.text(), REFUSED);
        }
        return true;
    }

    // ---- deploy next (design answer Q9) -----------------------------------------------------------

    private float lastDeployAt = -100f;
    private int deployCount;

    /**
     * Brings the partner's next reserve ship in. Builds on {@code CoopPartnerPilotCombatPlugin}: it
     * deploys the flagship 4 to 15 s in; this picks the flagship first too, so whichever runs first
     * wins and the other finds it already on the field.
     */
    private void deployNext(JointSeat seat, float now) {
        // Either seat deploys the partner's ships (the fighter's own go through vanilla's deployment
        // screen); the mode decides whether the fighter may (design J2).
        if (seat == null || seat == JointSeat.DOCTRINE
                || !settings.mode().canCommand(seat, JointShipOwner.PARTNER_FLEET)) {
            message(label(seat) + (seat == JointSeat.FIGHTER ? "your partner deploys their own ships"
                    : "joint command does not allow that"), REFUSED);
            return;
        }
        if (settings.sharedFullRetreat() && side0InFullRetreat()) {
            message(label(seat) + "everyone is retreating", REFUSED);
            return;
        }
        if (now - lastDeployAt < JointDeployPicker.COOLDOWN_SECONDS) {
            message(label(seat) + "one ship at a time, wait a moment", REFUSED);
            return;
        }
        CombatFleetManagerAPI side0 = engine.getFleetManager(0);
        CampaignFleetAPI mirror = partnerMirror();
        BattleAPI battle = JointRosterReader.currentBattle();
        if (side0 == null || mirror == null || battle == null) {
            message(label(seat) + "your fleet is not in this battle", REFUSED);
            return;
        }
        List<FleetMemberAPI> order = mirror.getFleetData() == null ? List.of()
                : mirror.getFleetData().getMembersListCopy();
        FleetMemberAPI flagship = coop.combat.CoopPartnerPilotCombatPlugin.partnerFlagshipOf(mirror);
        List<JointDeployPicker.Reserve> reserves = new ArrayList<>();
        Map<String, FleetMemberAPI> byId = new java.util.HashMap<>();
        for (FleetMemberAPI member : side0.getReservesCopy()) {
            if (member == null || member.getId() == null || battle.getSourceFleet(member) != mirror) {
                continue;
            }
            byId.put(member.getId(), member);
            reserves.add(new JointDeployPicker.Reserve(member.getId(), member.getShipName(),
                    flagship != null && member.getId().equals(flagship.getId()), member.isCivilian(),
                    member.isMothballed(), member.getRepairTracker() == null ? 1f : member.getRepairTracker().getCR(),
                    member.getDeploymentPointsCost(), Math.max(0, order.indexOf(member))));
        }
        JointDeployPicker.Pick pick = JointDeployPicker.pick(reserves, side0.getCurrStrength(), side0.getMaxStrength());
        if (!pick.deploys()) {
            message(label(seat) + pick.message(), REFUSED);
            CoopLog.info(JointCommandCombatPlugin.class, "Coop joint deploy refused: " + pick.message() + " ("
                    + reserves.size() + " partner reserve(s), strength " + side0.getCurrStrength() + "/"
                    + side0.getMaxStrength() + ")");
            return;
        }
        FleetMemberAPI member = byId.get(pick.reserve().memberId());
        float[] at = JointDeployPicker.entryPoint(deployCount++, engine.getMapWidth(), engine.getMapHeight());
        ShipAPI ship = side0.spawnFleetMember(member, new Vector2f(at[0], at[1]), at[2],
                CoopPartnerPilot.SPAWN_INITIAL_BURN_SECONDS);
        lastDeployAt = now;
        rosterAt = -1f;
        if (ship != null) {
            // Vanilla's own deploy path takes the member out of reserves; spawnFleetMember may not,
            // and the admiral could then deploy it a second time.
            side0.removeFromReserves(member);
            ship.setCustomData(CoopPartnerPilot.PARTNER_SHIP_KEY, Boolean.TRUE);
            if (pick.reserve().flagship()) {
                ship.setCustomData(CoopPartnerPilot.PARTNER_FLAGSHIP_KEY, Boolean.TRUE);
            }
        }
        DeployedFleetMemberAPI dfm = ship == null ? null : side0.getDeployedFleetMember(ship);
        CoopLog.info(JointCommandCombatPlugin.class, "Coop joint deploy: " + member.getShipName() + " spawned "
                + (ship != null) + ", dfm.isAlly=" + (dfm == null ? "n/a" : dfm.isAlly()) + ", strength now "
                + side0.getCurrStrength() + "/" + side0.getMaxStrength());
        message(label(seat) + (ship != null ? pick.message() : "the battle did not take the ship"),
                ship != null ? INFO : REFUSED);
    }

    private CampaignFleetAPI partnerMirror() {
        CampaignFleetAPI player = Global.getSector() == null ? null : Global.getSector().getPlayerFleet();
        BattleAPI battle = player == null ? null : player.getBattle();
        List<CampaignFleetAPI> side = battle == null ? null : battle.getSideFor(player);
        if (side != null) {
            for (CampaignFleetAPI fleet : side) {
                if (JointRosterReader.isPartnerMirror(fleet)) {
                    return fleet;
                }
            }
        }
        return null;
    }

    private String label(JointSeat seat) {
        if (seat == JointSeat.PARTNER) {
            String name = JointHooks.partnerName();
            return (name.isEmpty() ? "Partner" : name) + ": ";
        }
        return "";
    }

    /** The ship this seat flies: the player ship for the fighter, the Cooperative Combat ship for the partner. */
    private String pilotedKey(JointSeat seat, JointRosterReader.Snapshot current) {
        ShipAPI player = engine.getPlayerShip();
        String flagshipKey = null;
        for (Map.Entry<String, ShipAPI> entry : current.ships().entrySet()) {
            JointRoster.Entry e = current.roster().get(entry.getKey());
            if (e == null || !e.alive()) {
                continue;
            }
            if (seat == JointSeat.FIGHTER && entry.getValue() == player) {
                return entry.getKey();
            }
            if (seat == JointSeat.PARTNER && e.owner() == JointShipOwner.PARTNER_FLEET && e.piloted()
                    && entry.getValue() != player) {
                Map<String, Object> data = entry.getValue().getCustomData();
                if (data != null && Boolean.TRUE.equals(data.get(CoopPartnerPilot.PARTNER_FLAGSHIP_KEY))) {
                    flagshipKey = entry.getKey();
                } else if (flagshipKey == null) {
                    flagshipKey = entry.getKey();
                }
            }
        }
        return flagshipKey;
    }

    private static String targetKey(String pilotedKey, JointRosterReader.Snapshot current) {
        ShipAPI ship = pilotedKey == null ? null : current.ships().get(pilotedKey);
        ShipAPI target = ship == null ? null : ship.getShipTarget();
        if (target == null) {
            return null;
        }
        for (Map.Entry<String, ShipAPI> entry : current.ships().entrySet()) {
            if (entry.getValue() == target) {
                return entry.getKey();
            }
        }
        return null;
    }

    private List<float[]> objectivePositions() {
        List<float[]> out = new ArrayList<>();
        List<BattleObjectiveAPI> objectives = engine.getObjectives();
        if (objectives != null) {
            for (BattleObjectiveAPI o : objectives) {
                out.add(o == null || o.getLocation() == null ? null : new float[]{o.getLocation().x, o.getLocation().y});
            }
        }
        return out;
    }

    // ---- doctrine and shared retreat -------------------------------------------------------------

    private void applyDoctrine(float now) {
        if (doctrine == null) {
            return;
        }
        JointRosterReader.Snapshot current = roster(now);
        List<String> out = doctrine.retreatCandidates(current.roster(), doctrineRetreated);
        if (!out.isEmpty()) {
            doctrineRetreated.addAll(out);
            int applied = process(JointOrder.untargeted(-1L, JointSeat.DOCTRINE, JointOrderType.RETREAT, out, ""),
                    now, false);
            if (applied > 0) {
                message("Doctrine: " + applied + " damaged ship(s) retreating", INFO);
            }
        }
        if (!doctrine.stance().isEmpty()) {
            List<String> fresh = new ArrayList<>();
            for (JointRoster.Entry e : current.roster().entries()) {
                if (doctrine.covers(e.owner()) && e.fieldable() && !e.piloted() && doctrineStanced.add(e.key())) {
                    fresh.add(e.key());
                }
            }
            if (!fresh.isEmpty()) {
                process(JointOrder.untargeted(-1L, JointSeat.DOCTRINE, JointOrderType.STANCE, fresh, doctrine.stance()),
                        now, false);
            }
        }
    }

    /**
     * With {@code sharedFullRetreat}, the fighter's full retreat takes the partner's ships out too.
     * It runs on every doctrine pass while the retreat lasts, so a partner ship that deploys after it
     * began (the allied admiral, or deploy-next) is sent out as well.
     */
    private void applySharedRetreat(float now) {
        if (!settings.sharedFullRetreat() || !side0InFullRetreat()) {
            return;
        }
        List<String> partnerShips = JointDoctrine.sharedRetreatCandidates(roster(now).roster(), sharedRetreatOrdered);
        if (partnerShips.isEmpty()) {
            return;
        }
        sharedRetreatOrdered.addAll(partnerShips);
        process(JointOrder.untargeted(-1L, JointSeat.DOCTRINE, JointOrderType.RETREAT, partnerShips, ""), now, false);
        if (!sharedRetreatAnnounced) {
            sharedRetreatAnnounced = true;
            message("Full retreat: the partner's ships are leaving too", INFO);
        }
    }

    /** The fighting player ordered a full retreat (vanilla's, on the player-side task manager). */
    private boolean side0InFullRetreat() {
        CombatFleetManagerAPI side0 = engine.getFleetManager(0);
        CombatTaskManagerAPI playerTasks = side0 == null ? null : side0.getTaskManager(false);
        return playerTasks != null && playerTasks.isInFullRetreat();
    }

    // ---- guards ----------------------------------------------------------------------------------

    private void guardTransfer() {
        ShipAPI player = engine.getPlayerShip();
        if (player == null || snap == null) {
            return;
        }
        String key = null;
        for (Map.Entry<String, ShipAPI> entry : snap.ships().entrySet()) {
            if (entry.getValue() == player) {
                key = entry.getKey();
                break;
            }
        }
        JointRoster.Entry e = key == null ? null : snap.roster().get(key);
        if (e == null) {
            return;
        }
        if (e.owner() == JointShipOwner.FIGHTER_FLEET) {
            lastFighterShip = player;
            return;
        }
        if (e.owner() != JointShipOwner.PARTNER_FLEET || settings.transferRule() == JointTransferRule.ALLOW) {
            return;
        }
        if (settings.transferRule() == JointTransferRule.BLOCK && lastFighterShip != null && lastFighterShip.isAlive()
                && lastFighterShip != player) {
            engine.setPlayerShipExternal(lastFighterShip);
            message("That ship belongs to your partner; command stays with your own ship", REFUSED);
            CoopLog.info(JointCommandCombatPlugin.class, "Coop joint command blocked a transfer into partner ship " + key);
        } else if (transferWarned.add(key)) {
            message("You are now flying your partner's ship " + e.name() + "; it returns to them after the battle",
                    REFUSED);
            CoopLog.info(JointCommandCombatPlugin.class, "Coop joint command: fighter took command of partner ship " + key);
        }
    }

    private void maybeQuietAdmiral() {
        if (!settings.quietAllyAdmiral() || admiralQuieted || !partnerGaveOrders
                || engine.getTotalElapsedTime(false) < QUIET_ADMIRAL_AFTER) {
            return;
        }
        AdmiralAIPlugin admiral = engine.getFleetManager(0) == null ? null : engine.getFleetManager(0).getAdmiralAI();
        if (admiral != null) {
            admiral.setNoOrders(true);
            admiralQuieted = true;
            CoopLog.info(JointCommandCombatPlugin.class, "Coop joint command silenced the allied admiral ("
                    + admiral.getClass().getName() + ")");
        }
    }

    // ---- remote pilot ----------------------------------------------------------------------------

    /**
     * No partner fleet in this battle, so no joint command, but join any battle may still have handed
     * the partner a ship here as Cooperative Combat player 2: their keys and mouse still count, and
     * their battle view still streams. Every other line (an order, a map line) needs joint command
     * and is dropped, as it was before.
     */
    private void flyWithoutJointCommand() {
        if (engine.isCombatOver()) {
            finish();
            return;
        }
        drainWithoutJointCommand(System.currentTimeMillis());
    }

    /** The partner's pilot and battle view lines, from {@link #advance} or the paused render pass. */
    private void drainWithoutJointCommand(long nowMillis) {
        for (String body : JointHooks.drainRemoteOrders()) {
            if (!remotePilot.offer(body, nowMillis)) {
                viewSignal(body, nowMillis);
            }
        }
        publishRemotePilot(nowMillis);
        maybeSendView(nowMillis);
    }

    /**
     * Hands the partner's latest piloting input to Cooperative Combat ({@link JointRemotePilot}'s
     * custom-data contract), or takes it away once it goes stale. A screen aim (from a video of this
     * screen) is placed with this machine's own view.
     */
    private void publishRemotePilot(long nowMillis) {
        String key = JointRemotePilot.key(pilotPlayer);
        Map<String, Object> value = remotePilot.publishable(nowMillis, (fx, fy) -> {
            ViewportAPI viewport = engine.getViewport();
            if (viewport == null) {
                return null;
            }
            return JointRemotePilot.screenFractionToWorld(fx, fy, viewport.getLLX(), viewport.getLLY(),
                    viewport.getVisibleWidth(), viewport.getVisibleHeight());
        });
        Map<String, Object> data = engine.getCustomData();
        if (value == null) {
            data.remove(key);
        } else {
            data.put(key, value);
        }
        // Test runs only: lets Cooperative Combat's AI fly a partner ship whose pilot has gone quiet.
        if (testAiWhenAway == null) {
            data.remove(JointRemotePilot.KEY_TEST_AI_WHEN_AWAY);
        } else {
            data.put(JointRemotePilot.KEY_TEST_AI_WHEN_AWAY, Boolean.TRUE);
        }
        boolean active = value != null;
        watchForDroppedPartner(nowMillis, active);
        if (pilotActiveLogged == null ? active : pilotActiveLogged != active) {
            pilotActiveLogged = active;
            CoopLog.info(JointCommandCombatPlugin.class, "Coop joint remote pilot " + (active
                    ? "flying as Cooperative Combat player " + pilotPlayer
                    : "let go (no input for " + JointRemotePilot.STALE_MILLIS + " ms)")
                    + "; lines accepted " + remotePilot.acceptedCount() + ", skipped " + remotePilot.rejectedCount());
        }
    }

    /**
     * The partner flew a ship here and then nothing at all arrived from them for
     * {@link JointPilotDropWatch#DROP_AFTER_MILLIS}: their connection dropped, so their ship sits
     * idle. Pause the battle once and say why, so the player still fighting is not left wondering;
     * they unpause when ready. A partner who stepped away on purpose still pings, so this never
     * fires for that. Test runs (the AI flies a quiet partner's ship) only log and say it.
     */
    private void watchForDroppedPartner(long nowMillis, boolean flying) {
        JointPilotDropWatch.Change change = dropWatch.onFrame(nowMillis, flying, viewWatch.watching(nowMillis),
                JointHooks.partnerSilenceMillis());
        if (change == JointPilotDropWatch.Change.NONE) {
            return;
        }
        String name = JointHooks.partnerName();
        String who = name.isEmpty() ? "Your partner" : name;
        switch (change) {
            case LOST_WHILE_FLYING:
                boolean pause = testAiWhenAway == null && !engine.isPaused() && !engine.isCombatOver();
                if (pause) {
                    engine.setPaused(true);
                }
                CoopLog.info(JointCommandCombatPlugin.class, "Coop joint remote pilot: nothing from the partner for "
                        + JointPilotDropWatch.DROP_AFTER_MILLIS + " ms while they flew a ship (drop "
                        + dropWatch.drops() + ")" + (pause ? "; battle paused" : ""));
                message(who + " lost connection while flying a ship." + (pause ? " Battle paused." : "")
                        + " Their ship sits idle until they are back.", Color.ORANGE);
                break;
            case LOST:
                CoopLog.info(JointCommandCombatPlugin.class, "Coop joint: nothing from the partner for "
                        + JointPilotDropWatch.DROP_AFTER_MILLIS + " ms (drop " + dropWatch.drops() + ")");
                message("Lost contact with " + (name.isEmpty() ? "your partner" : name) + ".", Color.ORANGE);
                break;
            case BACK:
                CoopLog.info(JointCommandCombatPlugin.class, "Coop joint: the partner's traffic is back");
                message(who + " is back in contact.", Color.GREEN);
                break;
            default:
                break;
        }
    }

    // ---- battle view stream ----------------------------------------------------------------------

    /** A {@link JointViewWatch} line from the partner's battle view; false for anything else. */
    private boolean viewSignal(String body, long nowMillis) {
        Boolean open = JointViewWatch.decode(body);
        if (open == null) {
            return false;
        }
        if (viewWatch.onSignal(open, nowMillis)) {
            viewCapture.resend(); // a view that has just opened has none of the definitions
            viewAtMillis = 0L;
        }
        return true;
    }

    /** About 20 frames a second while the partner's battle view is open, none otherwise. */
    private void maybeSendView(long nowMillis) {
        boolean watching = viewWatch.watching(nowMillis);
        if (viewLogged == null ? watching : viewLogged != watching) {
            viewLogged = watching;
            if (watching) {
                CoopLog.info(JointCommandCombatPlugin.class, "Coop battle view open on the partner's side: a frame every "
                        + viewIntervalMillis + " ms");
            } else {
                logViewClosed();
            }
        }
        if (!watching) {
            return;
        }
        if (nowMillis - viewAtMillis < viewIntervalMillis && nowMillis >= viewAtMillis) {
            return;
        }
        viewAtMillis = nowMillis;
        ShipAPI pilot = JointViewCapture.shipById(engine,
                engine.getCustomData().get(JointRemotePilot.pilotShipKey(pilotPlayer)));
        JointViewFrame frame = viewCapture.capture(engine, battleId, pilot, nowMillis);
        String body = frame.encode(JointViewFrame.DEFAULT_MAX_BYTES);
        JointHooks.send(JointWire.JOINT_VIEW, body);
        if (coop.debug.CoopTestBurst.recording()) {
            coop.debug.CoopTestBurst.note("view.capturedSeq", frame.header().seq());
            coop.debug.CoopTestBurst.event("view.sent", "seq", frame.header().seq(), "wallMillis",
                    frame.header().wallMillis(), "combatMillis", frame.header().combatMillis(), "bytes", body.length());
        }
        viewFrames++;
        viewBytes += body.length();
        viewLargest = Math.max(viewLargest, body.length());
    }

    // ---- tactical stream -------------------------------------------------------------------------

    private void logViewClosed() {
        CoopLog.info(JointCommandCombatPlugin.class, "Coop battle view closed: " + viewFrames + " frames sent, about "
                + (viewFrames == 0 ? 0 : viewBytes / viewFrames) + " bytes each, largest " + viewLargest);
    }

    /** A {@link JointMapWatch} line from the partner's map; false for anything else (an order). */
    private boolean mapSignal(String body, long nowMillis) {
        Boolean open = JointMapWatch.decode(body);
        if (open == null) {
            return false;
        }
        if (mapWatch.onSignal(open, nowMillis)) {
            tacticalNow = true;
        }
        return true;
    }

    /** Fast while the partner's map is open, once a second otherwise; logs each change of rate. */
    private void maybeSendTactical(long nowMillis) {
        boolean watching = mapWatch.watching(nowMillis);
        if (watchLogged == null || watchLogged != watching) {
            watchLogged = watching;
            CoopLog.info(JointCommandCombatPlugin.class, "Coop joint map " + (watching ? "open" : "not open")
                    + " on the partner's side: tactical every " + mapWatch.intervalMillis(nowMillis) + " ms");
        }
        if (!tacticalNow && nowMillis - tacticalAtMillis < mapWatch.intervalMillis(nowMillis)
                && nowMillis >= tacticalAtMillis) {
            return;
        }
        tacticalNow = false;
        tacticalAtMillis = nowMillis;
        sendTactical();
    }

    private void sendTactical() {
        JointRosterReader.Snapshot current = roster(engine.getTotalElapsedTime(true));
        List<JointTacticalSnapshot.Objective> objectives = new ArrayList<>();
        List<BattleObjectiveAPI> list = engine.getObjectives();
        if (list != null) {
            for (int i = 0; i < list.size(); i++) {
                BattleObjectiveAPI o = list.get(i);
                if (o != null && o.getLocation() != null) {
                    objectives.add(new JointTacticalSnapshot.Objective(i, o.getLocation().x, o.getLocation().y,
                            o.getOwner(), o.getType()));
                }
            }
        }
        JointTacticalSnapshot snapshot = new JointTacticalSnapshot(battleId, ++tacticalSeq,
                (long) (engine.getTotalElapsedTime(false) * 1000f), engine.getMapWidth(), engine.getMapHeight(),
                cpLeft(JointSeat.FIGHTER, false), cpLeft(JointSeat.PARTNER, true), visibleToSide0(current), objectives);
        JointHooks.send(JointWire.JOINT_TACTICAL, snapshot.encode(JointTacticalSnapshot.DEFAULT_MAX_BYTES));
    }

    /** Enemies hidden by side 0's fog stay off the partner's map, as on the fighter's own. */
    private List<JointRoster.Entry> visibleToSide0(JointRosterReader.Snapshot current) {
        FogOfWarAPI fog = engine.getFogOfWar(0);
        if (fog == null) {
            return current.roster().entries();
        }
        return JointTacticalSnapshot.fogged(current.roster().entries(), entry -> {
            ShipAPI ship = current.ships().get(entry.key());
            return ship != null && fog.isVisible(ship);
        });
    }

    private int cpLeft(JointSeat seat, boolean allyManager) {
        if (settings.cpMode() == JointCpMode.MOD_LEDGER) {
            return authority.points().left(seat);
        }
        if (settings.cpMode() == JointCpMode.VANILLA_POOLS) {
            CombatFleetManagerAPI side0 = engine.getFleetManager(0);
            CombatTaskManagerAPI tm = side0 == null ? null : side0.getTaskManager(allyManager);
            return tm == null ? -1 : tm.getCommandPointsLeft();
        }
        return -1;
    }

    // ---- lifecycle -------------------------------------------------------------------------------

    private void finish() {
        finished = true;
        if (Boolean.TRUE.equals(viewLogged)) {
            viewLogged = false;
            logViewClosed(); // the battle ended with the partner's view still open
        }
        try {
            engine.getCustomData().remove(JointRemotePilot.key(pilotPlayer));
        } catch (RuntimeException | LinkageError ignored) {
            // the battle is ending anyway
        }
        if (snap != null && !stances.isEmpty()) {
            JointEngineTaskPort.restoreStances(snap.ships(), stances);
        }
        if (admiralQuieted) {
            AdmiralAIPlugin admiral = engine.getFleetManager(0) == null ? null : engine.getFleetManager(0).getAdmiralAI();
            if (admiral != null) {
                admiral.setNoOrders(false);
            }
        }
        snap = null;
        lastFighterShip = null;
        CoopLog.info(JointCommandCombatPlugin.class, "Coop joint command finished for battle " + battleId);
    }

    private boolean partnerMirrorOnOurSide() {
        return partnerMirror() != null;
    }

    private void message(String text, Color color) {
        try {
            if (engine.getCombatUI() != null) {
                engine.getCombatUI().addMessage(1, color, text);
            }
        } catch (RuntimeException | LinkageError ex) {
            // a missing line is not worth a battle
        }
    }
}
