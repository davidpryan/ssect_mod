package coop.debug;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatFleetManagerAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetGoal;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.mission.FleetSide;
import coop.util.CoopLog;
import org.lwjgl.util.vector.Vector2f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Test bot: runs the script the bridge's {@code battle} verb armed inside the next campaign battle
 * (see {@link CoopTestCombatScript}). Registered in {@code data/config/settings.json} like the other
 * coop combat plugins and inert unless a script is armed, which only the bridge can do, which exists
 * only under {@code -Dcoop.debug.bridge}. Title-screen battles, missions and the refit simulator are
 * never touched.
 *
 * <p>The campaign does not advance during a battle, so the bridge is silent until it ends. Everything
 * this plugin sees goes to the log as {@code Coop harness combat ...} lines, which the bot reads
 * afterwards: a census every two seconds (who is on the field, whether the engine is paused, whether
 * the deployment screen is up) and one line per scripted step.
 */
public final class CoopTestHarnessCombatPlugin extends BaseEveryFrameCombatPlugin {

    static final float CENSUS_SECONDS = 2f;

    private static volatile String lastRun = "";

    private CombatEngineAPI engine;
    private float nextCensusAt = 0f;

    /** The previous scripted battle's final state, for the bridge's {@code combatscript} read. */
    static String lastRunSummary() {
        return lastRun;
    }

    /** True while this plugin has the engine's pre-deploy switch on (until its first frame). */
    private boolean preDeployOn;

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
        // The expanded run's battle with nobody at the deployment screen: vanilla decides how the
        // battle opens right after every plugin's init, so this is the one moment to ask for it.
        CoopTestCombatScript script = CoopTestHarness.armedScript();
        if (script == null || !script.autoDeploy() || engine == null) {
            return;
        }
        try {
            if (!campaignBattle(engine)) {
                script.noteAutoDeploy("skipped: not a campaign battle");
                return;
            }
            String why = CoopTestAutoDeploy.set(engine, true);
            preDeployOn = why == null;
            script.noteAutoDeploy(why == null ? "applied" : "failed: " + why);
            CoopLog.info(CoopTestHarnessCombatPlugin.class, "Coop harness combat auto-deploy "
                    + (why == null ? "on: both fleets deploy at once, no deployment screen" : "failed: " + why));
        } catch (RuntimeException | LinkageError ex) {
            script.noteAutoDeploy("failed: " + ex);
            CoopLog.warn(CoopTestHarnessCombatPlugin.class, "Coop harness combat auto-deploy failed", ex);
        }
    }

    private static boolean campaignBattle(CombatEngineAPI e) {
        return e.isInCampaign() && !e.isInCampaignSim() && !e.isSimulation() && !e.isMission();
    }

    /** The switch goes off on the first frame: the battle has opened by then, deployed or not. */
    private void endPreDeploy() {
        if (!preDeployOn) {
            return;
        }
        preDeployOn = false;
        CombatEngineAPI e = engine != null ? engine : Global.getCombatEngine();
        String why = CoopTestAutoDeploy.set(e, false);
        if (why != null) {
            CoopLog.warn(CoopTestHarnessCombatPlugin.class, "Coop harness combat could not turn the pre-deploy"
                    + " switch off again (" + why + "); the engine is rebuilt for the next battle anyway");
        }
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        endPreDeploy();
        // The agent bridge's frame hook is a campaign script, and the campaign does not run during a
        // battle; pumping it here keeps the test runner's combat reads answering. Free (one null
        // check) when no bridge is installed, which is every launch without -Dcoop.debug.bridge.
        try {
            CoopAgentBridge.advanceFromCombat(amount);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopTestHarnessCombatPlugin.class, "Coop agent bridge combat frame failed", ex);
        }
        showRunnerNotice();
        if (CoopTestBurst.recording()) {
            CoopTestBurst.note("amount", amount);
        }
        CoopTestCombatScript script = CoopTestHarness.armedScript();
        if (script == null && !CoopSelfTest.recording()) {
            return;
        }
        CombatEngineAPI e = engine != null ? engine : Global.getCombatEngine();
        if (e == null || !e.isInCampaign() || e.isInCampaignSim() || e.isSimulation() || e.isMission()) {
            return;
        }
        if (script == null) {
            record(e);
            return;
        }
        try {
            run(e, script);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopTestHarnessCombatPlugin.class, "Coop harness combat step failed; disarming", ex);
            lastRun = "failed: " + ex + " | " + script.describe();
            CoopTestHarness.disarm("error");
        }
    }

    /**
     * Self-test recording (no script armed): the same census, every two seconds, into the log and into
     * {@link CoopSelfTest}'s timeline, and nothing on the field is touched.
     */
    private void record(CombatEngineAPI e) {
        float now = e.getTotalElapsedTime(true);
        if (battleStartedAt < 0f) {
            battleStartedAt = now;
            battleId = String.valueOf(System.currentTimeMillis());
            nextCensusAt = now;
        }
        if (now < nextCensusAt) {
            return;
        }
        nextCensusAt = now + CENSUS_SECONDS;
        Census census = census(e);
        CoopLog.info(CoopTestHarnessCombatPlugin.class, "Coop selftest battle census t="
                + Math.round(now - battleStartedAt) + " " + census.line());
        try {
            org.json.JSONObject row = new org.json.JSONObject();
            row.put("battle", battleId);
            row.put("t", System.currentTimeMillis());
            row.put("elapsed", Math.round(now - battleStartedAt));
            row.put("player", census.player.size());
            row.put("allies", census.allies.size());
            row.put("enemies", census.enemies.size());
            row.put("playerReserves", census.playerReserves);
            row.put("enemyReserves", census.enemyReserves);
            row.put("paused", census.paused);
            row.put("deploymentDialog", census.deploymentDialog);
            row.put("goal", census.playerGoal);
            CoopSelfTest.battleRow(row);
        } catch (org.json.JSONException ex) {
            // A census row the bundled org.json would not take is simply not recorded.
        }
    }

    private float battleStartedAt = -1f;
    private String battleId = "";

    private void run(CombatEngineAPI e, CoopTestCombatScript script) {
        float now = e.getTotalElapsedTime(true);
        if (!script.started()) {
            script.start(now);
            nextCensusAt = now;
            CoopLog.info(CoopTestHarnessCombatPlugin.class, "Coop harness combat script started: "
                    + script.describe());
        }
        Census census = census(e);
        if (script.enemyDamage() < 1f) {
            int softened = soften(e, script.enemyDamage());
            if (softened > 0) {
                CoopLog.info(CoopTestHarnessCombatPlugin.class, "Coop harness combat: " + softened
                        + " enemy ship(s) now deal " + Math.round(script.enemyDamage() * 100f) + "% damage");
            }
        }
        if (script.unpauseNow(now, census.paused, census.deploymentDialog, e.isUIShowingDialog())) {
            e.setPaused(false);
            CoopLog.info(CoopTestHarnessCombatPlugin.class, "Coop harness combat unpaused the battle after the"
                    + " deployment screen (the runner asked for unpause)");
        }
        if (now >= nextCensusAt) {
            nextCensusAt = now + CENSUS_SECONDS;
            CoopLog.info(CoopTestHarnessCombatPlugin.class, "Coop harness combat census t="
                    + Math.round(script.elapsed(now)) + " " + census.line());
        }
        for (CoopTestCombatScript.Step step : script.due(now, census.enemies.size(), census.enemyReserves)) {
            switch (step) {
                case DEPLOY_ENEMY_RESERVES -> {
                    int spawned = deployEnemyReserves(e);
                    script.markReservesDeployed();
                    CoopLog.info(CoopTestHarnessCombatPlugin.class, "Coop harness combat deployed "
                            + spawned + " enemy reserve ship(s)");
                }
                case KILL_ENEMIES -> {
                    int killed = 0;
                    for (ShipAPI ship : census.enemies) {
                        destroy(e, ship);
                        killed++;
                    }
                    script.markEnemiesKilled(killed);
                    CoopLog.info(CoopTestHarnessCombatPlugin.class, "Coop harness combat destroyed "
                            + killed + " enemy ship(s)");
                }
                case KILL_PARTNER -> {
                    ShipAPI victim = census.allies.isEmpty() ? null : census.allies.get(0);
                    String memberId = null;
                    if (victim != null) {
                        FleetMemberAPI member = victim.getFleetMember();
                        memberId = member == null ? "?" : String.valueOf(member.getId());
                        destroy(e, victim);
                        census.allies.remove(victim);
                    }
                    script.markPartnerKilled(memberId);
                    CoopLog.info(CoopTestHarnessCombatPlugin.class, "Coop harness combat destroyed partner ship "
                            + (victim == null ? "none (no allied ship on the field)"
                            : victim.getName() + " member=" + memberId));
                }
                case END -> {
                    e.endCombat(1f, FleetSide.PLAYER);
                    script.markEnded();
                    lastRun = script.describe();
                    CoopLog.info(CoopTestHarnessCombatPlugin.class, "Coop harness combat ended (player wins): "
                            + script.describe());
                    CoopTestHarness.disarm("battle ended");
                }
            }
        }
    }

    /**
     * The runner's battle screenshot, if the late plugin the verb added has not taken it within
     * {@link CoopTestScreenshot#LATE_GRACE_MILLIS} (a shot armed in the campaign just as the battle
     * opened has none). This plugin draws before later-added overlays, so it is the fallback only.
     */
    @Override
    public void renderInUICoords(com.fs.starfarer.api.combat.ViewportAPI viewport) {
        if (CoopTestBurst.recording()) {
            CoopTestBurstFrame.battle(Global.getCombatEngine(), viewport);
        }
        if (CoopTestScreenshot.isArmed()) {
            CoopTestScreenshot.captureIfArmed("battle (early layer)", CoopTestScreenshot.LATE_GRACE_MILLIS);
        }
    }

    private long noticeShown = -1L;

    /**
     * The test runner's line ({@link coop.ui.CoopTestRunNotice}) as a battle message, once per new
     * line: the campaign HUD row does not draw in combat, and "deploy your ships" is said here.
     * Free when no bridge is installed.
     */
    private void showRunnerNotice() {
        if (!CoopAgentBridge.installed()) {
            return;
        }
        long version = coop.ui.CoopTestRunNotice.version();
        if (version == noticeShown) {
            return;
        }
        noticeShown = version;
        String line = coop.ui.CoopTestRunNotice.current(System.currentTimeMillis());
        CombatEngineAPI e = engine != null ? engine : Global.getCombatEngine();
        if (line.isEmpty() || e == null || e.getCombatUI() == null) {
            return;
        }
        try {
            e.getCombatUI().addMessage(1, coop.ui.CoopTestRunNotice.yourTurn() ? CoopTestDrive.TURN_COLOR
                    : java.awt.Color.LIGHT_GRAY, line);
        } catch (RuntimeException | LinkageError ex) {
            // A message log that refuses costs the person one line, not the battle.
        }
    }

    private static void destroy(CombatEngineAPI e, ShipAPI ship) {
        e.applyDamage(ship, ship.getLocation(), 1.0e7f, DamageType.HIGH_EXPLOSIVE, 0f, true, false, null, false);
    }

    private static int deployEnemyReserves(CombatEngineAPI e) {
        CombatFleetManagerAPI enemy = e.getFleetManager(FleetSide.ENEMY);
        if (enemy == null) {
            return 0;
        }
        int spawned = 0;
        float y = e.getMapHeight() * 0.5f - 1500f;
        float x = -1000f;
        for (FleetMemberAPI member : enemy.getReservesCopy()) {
            enemy.spawnFleetMember(member, new Vector2f(x, y), 270f, 0f);
            x += 500f;
            spawned++;
        }
        return spawned;
    }

    /** Live, non-fighter, non-module ships on each side. */
    static final class Census {
        final List<ShipAPI> player = new ArrayList<>();
        final List<ShipAPI> allies = new ArrayList<>();
        final List<ShipAPI> enemies = new ArrayList<>();
        int playerReserves;
        int enemyReserves;
        boolean paused;
        boolean deploymentDialog;
        String playerGoal = "";

        String line() {
            return "player=" + player.size() + " allies=" + allies.size() + " enemies=" + enemies.size()
                    + " playerReserves=" + playerReserves + " enemyReserves=" + enemyReserves
                    + " paused=" + paused + " deploymentDialog=" + deploymentDialog + " goal=" + playerGoal;
        }
    }

    /**
     * Whether the partner's keys reach player 2 right now: the input {@link coop.joint.JointRemotePilot}
     * publishes while lines keep coming, and removes 600 ms after the last. Their window has to have
     * focus for any to come, so a runner that times a recording on "player 2 flies" waits on this.
     */
    static org.json.JSONObject player2Input(Map<String, Object> customData) throws org.json.JSONException {
        org.json.JSONObject out = new org.json.JSONObject();
        Object value = customData == null ? null : customData.get(coop.joint.JointRemotePilot.key(2));
        out.put("live", value instanceof Map);
        org.json.JSONArray held = new org.json.JSONArray();
        if (value instanceof Map<?, ?> map && map.get("actions") instanceof java.util.Collection<?> actions) {
            for (Object action : actions) {
                held.put(String.valueOf(action));
            }
        }
        out.put("held", held);
        return out;
    }

    /**
     * The bridge's {@code combat} read: who is on the field, which ship each player flies, whether the
     * deployment screen is up, and the armed script. Runs inside {@link #advance} (the bridge is
     * pumped from there), so the engine is the live one.
     */
    static org.json.JSONObject combatReport() throws org.json.JSONException {
        org.json.JSONObject out = new org.json.JSONObject();
        CombatEngineAPI e = Global.getCombatEngine();
        out.put("inCombat", e != null);
        if (e == null) {
            return out;
        }
        boolean campaign = e.isInCampaign() && !e.isInCampaignSim() && !e.isSimulation() && !e.isMission();
        out.put("campaignBattle", campaign);
        out.put("elapsed", Math.round(e.getTotalElapsedTime(true)));
        Census c = census(e);
        out.put("player", c.player.size());
        out.put("allies", c.allies.size());
        out.put("enemies", c.enemies.size());
        out.put("playerReserves", c.playerReserves);
        out.put("enemyReserves", c.enemyReserves);
        out.put("paused", c.paused);
        out.put("deploymentDialog", c.deploymentDialog);
        out.put("goal", c.playerGoal);
        ShipAPI flagship = e.getPlayerShip();
        // Which ship Cooperative Combat's player 2 (the partner who joined) flies, as the fork
        // publishes it: the engine id under coop.pilotedShip.p2, or nothing.
        Object p2 = e.getCustomData() == null ? null
                : e.getCustomData().get(coop.joint.JoinBattleWire.PILOTED_SHIP_PREFIX + "2");
        String p2Id = p2 == null ? "" : String.valueOf(p2);
        out.put("player2ShipId", p2Id);
        out.put("player2Input", player2Input(e.getCustomData()));
        out.put("playerShip", flagship == null ? "" : String.valueOf(flagship.getName()));
        org.json.JSONArray ships = new org.json.JSONArray();
        List<ShipAPI> friendly = new ArrayList<>(c.player);
        friendly.addAll(c.allies);
        for (ShipAPI ship : friendly) {
            org.json.JSONObject row = new org.json.JSONObject();
            row.put("name", String.valueOf(ship.getName()));
            row.put("hull", ship.getHullSpec() == null ? "" : String.valueOf(ship.getHullSpec().getHullId()));
            row.put("ally", ship.isAlly());
            FleetMemberAPI member = ship.getFleetMember();
            row.put("memberId", member == null ? "" : String.valueOf(member.getId()));
            Object partner = ship.getCustomData() == null ? null
                    : ship.getCustomData().get(coop.combat.CoopPartnerPilot.PARTNER_SHIP_KEY);
            row.put("partnerShip", Boolean.TRUE.equals(partner));
            row.put("playerShip", ship == flagship);
            row.put("player2Ship", !p2Id.isEmpty() && p2Id.equals(ship.getId()));
            row.put("hull%", Math.round(ship.getHullLevel() * 100f));
            ships.put(row);
        }
        out.put("ships", ships);
        CoopTestCombatScript script = CoopTestHarness.armedScript();
        out.put("script", script == null ? "" : script.describe());
        out.put("autoDeploy", script == null || !script.autoDeploy() ? "" : script.autoDeployResult());
        out.put("lastRun", lastRun);
        return out;
    }

    /** Custom data key on an enemy ship the script has already softened. */
    static final String SOFTENED_KEY = "coop_test_harness_softened";

    /**
     * Scales the weapon damage of every enemy ship and fighter on the field that is not yet scaled;
     * returns how many it changed this frame. Ships that deploy later are caught on their first frame.
     */
    private static int soften(CombatEngineAPI e, float share) {
        int changed = 0;
        for (ShipAPI ship : e.getShips()) {
            if (ship == null || ship.getOwner() != 1 || ship.getCustomData().containsKey(SOFTENED_KEY)) {
                continue;
            }
            ship.setCustomData(SOFTENED_KEY, Boolean.TRUE);
            MutableShipStatsAPI stats = ship.getMutableStats();
            if (stats == null) {
                continue;
            }
            stats.getBallisticWeaponDamageMult().modifyMult(SOFTENED_KEY, share);
            stats.getEnergyWeaponDamageMult().modifyMult(SOFTENED_KEY, share);
            stats.getMissileWeaponDamageMult().modifyMult(SOFTENED_KEY, share);
            stats.getBeamWeaponDamageMult().modifyMult(SOFTENED_KEY, share);
            if (!ship.isFighter()) {
                changed++;
            }
        }
        return changed;
    }

    private static Census census(CombatEngineAPI e) {
        Census c = new Census();
        for (ShipAPI ship : e.getShips()) {
            if (ship == null || !ship.isAlive() || ship.isHulk() || ship.isFighter() || ship.isStationModule()) {
                continue;
            }
            if (ship.getOwner() == 1) {
                c.enemies.add(ship);
            } else if (ship.getOwner() == 0) {
                if (ship.isAlly()) {
                    c.allies.add(ship);
                } else {
                    c.player.add(ship);
                }
            }
        }
        CombatFleetManagerAPI mine = e.getFleetManager(FleetSide.PLAYER);
        CombatFleetManagerAPI theirs = e.getFleetManager(FleetSide.ENEMY);
        c.playerReserves = mine == null ? 0 : mine.getReservesCopy().size();
        c.enemyReserves = theirs == null ? 0 : theirs.getReservesCopy().size();
        c.paused = e.isPaused();
        c.deploymentDialog = e.getCombatUI() != null && e.getCombatUI().isShowingDeploymentDialog();
        FleetGoal goal = mine == null ? null : mine.getGoal();
        c.playerGoal = goal == null ? "" : goal.name();
        return c;
    }
}
