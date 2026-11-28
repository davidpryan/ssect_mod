package data.scripts.coopcombat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.util.IntervalUtil;
import data.scripts.coopcombat.settings.ActionKeyIndex;
import data.scripts.coopcombat.settings.CoOpConfig;
import data.scripts.coopcombat.settings.PlayerConfig;
import data.scripts.coopcombat.util.Helpers;
import data.scripts.coopcombat.util.KeyToCommand;
import data.scripts.coopcombat.util.RemotePilot;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

import java.util.*;
import java.util.List;

/**
 * Allows keyboard inputs to control a ship that isn't the players ship (main player is considered player1).
 * There are a major differences for piloting a coop ship vs the ship player1 has.
 * Those differences, and their respective solutions are:
 *   * No mouse to control where a shield faces - Use an AI to "aim" the shield
 *   * No mouse to control where weapons aim - Weapons can only aim directly forward
 *   * No mouse to select targets for weapons -  A new "cycle targets" command
 *   * No visual indicator of which weapon groups are selected - Remember with your brain
 *   * No visual indicator of cool downs - Spam press what ever action key you want triggered
 */
@SuppressWarnings("ALL")
public final class CoOpShipAI implements ShipAIPlugin
{
    private static final Set<String> COMMANDS_TO_TOGGLE = new HashSet<>(Arrays.asList(
            ShipCommand.SELECT_GROUP.name(),
            ShipCommand.TOGGLE_AUTOFIRE.name(),
            ShipCommand.VENT_FLUX.name(),
            ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK.name(),
            ShipCommand.HOLD_FIRE.name(),
            ShipCommand.USE_SYSTEM.name(),
            ShipCommand.PULL_BACK_FIGHTERS.name(),
            "NEXT_TARGET",
            "PREV_TARGET"
    ));

    private static Logger log = CoOpCombatModPlugin.getLogger();
    private static long _elapsedTime = 0;
    private static long _frameCount = 0;

    public static void logAndReset(){
        if(_elapsedTime > 0) {
            log.info("total time in CoOpShipAI: " + _elapsedTime + "ms  FrameCount: " + _frameCount + " Mean Time Per Frame: " + (_elapsedTime / (double) _frameCount) + "ms");
        }
        _elapsedTime = 0;
        _frameCount = 0;
    }

    // things beyond this distance aren't considered for our calculations that looks for enemies.
    // all distances are squared
    private double distanceToCare = Math.pow(CoOpConfig.getMaxCycleTargetRange(), 2);

    private final ShipAPI ship;
    /** starsector-coop pairing: the seat, so a remote pilot's keys and mouse reach this ship. */
    private final int playerId;

    private final KeyToCommand[] keysToCommand;

    // For these ship commands to work they have to do more than just execute ship.giveCommand, we we check them separately
    private KeyToCommand shield;

    private KeyToCommand system;

    // weapon group selection related members
    private KeyToCommand selectWeaponGroup;
    private int weaponGroupIndex = 0;
    private final boolean[] isWeaponGroupDefaultAutoFire;
    private boolean enterWeaponGroup;

    // Can only execute one auto-fire command per frame, so we have a queue to manage it
    private LinkedList<Integer> autoFireCommandQueue = new LinkedList<>();

    // use a shield AI to keep our shield pointed in the proper direction since we can't use the mouse
    private final boolean useShieldDirectionAi;
    private final IntervalUtil shieldCheckInterval = new IntervalUtil(0.1f, 0.25f);

    // starsector-coop pairing: the ship's own AI flies it while the remote player for this seat is
    // away (RemotePilot.away), and hands it back the moment their input returns (pN_AI_WHEN_AWAY).
    private final boolean aiWhenAway;
    private ShipAIPlugin awayAi;
    private boolean awayAiFailed;
    private boolean awayAiFlying;

    public CoOpShipAI(ShipAPI ship, PlayerConfig playerConfig, boolean[] isWeaponGroupDefaultAutoFire)
    {
        _elapsedTime = 0;  // might not be zero from the simulator
        _frameCount = 0;

        this.ship = ship;
        this.playerId = playerConfig == null ? 0 : playerConfig.playerId;
        this.isWeaponGroupDefaultAutoFire = isWeaponGroupDefaultAutoFire;
        this.aiWhenAway = playerConfig != null && playerConfig.aiWhenAway;

        // build the list of keys the user has defined to check for press
        List<KeyToCommand> keysToCommandList = new ArrayList<>();
        for(ShipCommand sc : ShipCommand.values()){
            if(sc.name().equals("USE_SELECTED_GROUP")){ // don't evaluate deprecated, use string here to avoid compilation warn
                continue;
            }

            // look for all configs in settings.json that are ours
            ActionKeyIndex aki = playerConfig.getKeyForAction(sc.name());
            if(aki == null) continue;
            KeyToCommand ktc = new KeyToCommand(aki.index, sc, COMMANDS_TO_TOGGLE.contains(sc.name()), playerConfig.playerId);

            if(sc == ShipCommand.USE_SYSTEM){
                system = ktc;
            } else if(sc == ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK){
                shield = ktc;
            } else if(sc == ShipCommand.SELECT_GROUP){
                selectWeaponGroup = ktc;
            } else {
                keysToCommandList.add(ktc);
            }

            log.info(ktc);
        }
        keysToCommand = keysToCommandList.toArray(new KeyToCommand[0]);

        this.useShieldDirectionAi = ship.getShield() != null && ship.getShield().getType() == ShieldAPI.ShieldType.OMNI;
        log.info("Using shield direction AI: " + useShieldDirectionAi);

        // we just took control, set the weapon groups to their default state
        restoreDefaultAutofire();

        // but no matter what the default state, no auto fire for group 0 when we take control
        // don't defer it, or we'll end up writing to the queue twice and mucking things up
        enterWeaponGroup(ship.getWeaponGroupsCopy());
    }

    @Override
    public void advance(float amount)
    {
        if (Global.getCombatEngine() == null) return;
        if (Global.getCombatEngine().isPaused()) return;
        if(ship == null) return;

        try {
            long start = System.currentTimeMillis();

            // starsector-coop pairing: the remote player for this seat has gone away; the AI flies.
            if (aiWhenAway && RemotePilot.awayNow(playerId)) {
                if (flyWhileAway(amount)) {
                    _elapsedTime += System.currentTimeMillis() - start;
                    _frameCount++;
                    return;
                }
            } else if (awayAiFlying) {
                handBackFromAway();
            }

            // NOTE: Can't seem to give commands while game is paused, seems to be a limitation of ShipAPI.giveCommand

            // switching weapons group, we can't disable and enable autofire in different groups in the same frame
            // so break it up into entering & exiting
            List<WeaponGroupAPI> weaponGroupsCopy = ship.getWeaponGroupsCopy();
            if (enterWeaponGroup) {
                enterWeaponGroup(weaponGroupsCopy);
                enterWeaponGroup = false;
            }

            if (selectWeaponGroup != null && selectWeaponGroup.shouldGiveCommand()) {
                restoreDefaultAutofire();
                exitWeaponGroup(weaponGroupsCopy);
                enterWeaponGroup = true;
            }

            // starsector-coop pairing: a player flying from another computer has a mouse. Its aim point
            // is the ship's cursor, so the engine turns the selected group's turrets toward it (at their
            // own turn rate, inside their arcs) and an omni shield faces it, exactly as for player 1.
            Vector2f remoteAim = RemotePilot.aimNow(playerId);
            if (remoteAim != null) {
                ship.getMouseTarget().set(remoteAim.x, remoteAim.y);
            } else if (weaponGroupsCopy != null && weaponGroupIndex < weaponGroupsCopy.size()) {
                // keep the active weapons pointed forward.  If we have weapons.
                // Can't do this via setting the cursor since that messes with the shield facing
                for (WeaponAPI w : weaponGroupsCopy.get(weaponGroupIndex).getWeaponsCopy()) {
                    w.setCurrAngle(ship.getFacing());
                }
            }

            Vector2f inFront = remoteAim != null ? remoteAim
                    : getLocationInFront(1000, ship.getLocation(), ship.getFacing());

            shieldCheckInterval.advance(amount);

            // each frame, check all keys that are defined, see if they are pressed, if so perform that action.
            // this is everything not explicitly handled below
            for (KeyToCommand ktc : keysToCommand) {
                if (ktc.shouldGiveCommand()) {
                    ship.giveCommand(ktc.shipCommand, inFront, weaponGroupIndex);
                }
            }

            // watch for system activation
            if (system != null && system.shouldGiveCommand()) {
                Vector2f systemTarget = remoteAim != null ? remoteAim
                        : ship.getShipTarget() != null ? ship.getShipTarget().getLocation() : inFront;
                ship.getMouseTarget().set(systemTarget.getX(), systemTarget.getY());
                ship.useSystem();
            }

            // shields or phase
            if (shield != null && shield.shouldGiveCommand()) {
                ship.giveCommand(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK, null, 0);
            }

            // aim our shield (a remote pilot's mouse already aims it, above)
            if (remoteAim == null && useShieldDirectionAi && ship.getShield() != null && ship.getShield().isOn() && shieldCheckInterval.intervalElapsed()) {
                // get nearest threat
                Vector2f threatLocation = getNearestPrimaryThreat(ship.getLocation());

                // set shield facing
                if (threatLocation == null) {
                    ship.getMouseTarget().set(inFront.getX(), inFront.getY());
                } else {
                    ship.getMouseTarget().set(threatLocation.getX(), threatLocation.getY());
                }
            }

            executeNextAutoFireCommand();

            _elapsedTime += System.currentTimeMillis() - start;
            _frameCount++;
        } catch(Throwable t) {
            log.error("Error processing frame", t);
            Helpers.logCombatErrorMessage("Error in coop combat mod, please look for exception in log and post to forum");
        }
    }

    /**
     * starsector-coop pairing: one frame of the ship's own AI while the remote player is away. The
     * weapon groups go back to their default autofire first, as when a player hands a ship back.
     *
     * @return false if no AI could be made, so the frame runs as before (nothing held)
     */
    private boolean flyWhileAway(float amount) {
        ShipAIPlugin ai = awayAi();
        if (ai == null) {
            return false;
        }
        if (!awayAiFlying) {
            awayAiFlying = true;
            restoreDefaultAutofire();
            ai.forceCircumstanceEvaluation();
            log.info("starsector-coop pairing: player " + playerId + " sent no input for "
                    + RemotePilot.AWAY_AFTER_MILLIS / 1000 + " s; the AI flies " + ship.getName()
                    + " until they are back");
        }
        executeNextAutoFireCommand();
        ai.advance(amount);
        return true;
    }

    /** starsector-coop pairing: the remote player is back; their keys fly the ship from this frame. */
    private void handBackFromAway() {
        awayAiFlying = false;
        if (awayAi != null) {
            awayAi.cancelCurrentManeuver();
        }
        List<WeaponGroupAPI> groups = ship.getWeaponGroupsCopy();
        if (groups != null && weaponGroupIndex < groups.size()) {
            ship.giveCommand(ShipCommand.SELECT_GROUP, null, weaponGroupIndex); // the AI may have picked another
        }
        restoreDefaultAutofire();
        enterWeaponGroup = true;
        log.info("starsector-coop pairing: player " + playerId + " is back; they fly " + ship.getName() + " again");
    }

    /** The AI that flies while the remote player is away: the one the game would pick for this ship. */
    private ShipAIPlugin awayAi() {
        if (awayAi == null && !awayAiFailed) {
            try {
                ShipAIPlugin picked = null;
                try {
                    picked = Global.getSettings().pickShipAIPlugin(ship.getFleetMember(), ship);
                } catch (Throwable ignored) {
                    // no mod picks one; the default below is what the game would use
                }
                awayAi = picked != null ? picked : Global.getSettings().createDefaultShipAI(ship, new ShipAIConfig());
            } catch (Throwable t) {
                awayAiFailed = true;
                log.warn("starsector-coop pairing: could not make an AI to fly " + ship.getName()
                        + " while player " + playerId + " is away", t);
            }
        }
        return awayAi;
    }

    // Can only execute one auto-fire command per frame, so we have a queue to manage it
    // worth noting is if the AI is unassigned it wont get calls to advance() and this queue will never get processed
    private void addAutoFireCommandQueue(int i){
        if(!autoFireCommandQueue.contains(i)) { // no dupes, would cause thrashing
            autoFireCommandQueue.addLast(i);
        }
    }

    private void executeNextAutoFireCommand(){
        if(autoFireCommandQueue.size() > 0) {
            int group = autoFireCommandQueue.removeFirst();
            ship.giveCommand(ShipCommand.TOGGLE_AUTOFIRE, null, group);
        }
    }

    // this should be done before altering auto-fire state based on issue described here: http://fractalsoftworks.com/forum/index.php?topic=11598.msg273015#msg273015
    // reset them all, not just the one we're messing with out of defensiveness
    // Call before handing the ship back to the default AI.
    // enterWeaponGroup() disables autofire on the active group so the player can fire manually;
    public void restoreDefaultAutofire(){
        autoFireCommandQueue.clear(); // pending queue is no longer relevant
        List<WeaponGroupAPI> weaponGroups = ship.getWeaponGroupsCopy();
        if(weaponGroups == null) return;
        for(int i=0; i<weaponGroups.size() && i<isWeaponGroupDefaultAutoFire.length; i++){
            if(weaponGroups.get(i).isAutofiring() != isWeaponGroupDefaultAutoFire[i]){
                addAutoFireCommandQueue(i);
            }
        }
    }

    private void exitWeaponGroup(List<WeaponGroupAPI> weaponGroupsCopy){
        if(weaponGroupsCopy == null || weaponGroupIndex >= weaponGroupsCopy.size()){
            return;
        }

        weaponGroupIndex++;
        if(weaponGroupIndex >= weaponGroupsCopy.size()){
            weaponGroupIndex = 0;
        }
        ship.giveCommand(selectWeaponGroup.shipCommand, null, weaponGroupIndex);

        log.debug("PRESSED: " + selectWeaponGroup + " Current active weapon group is: " + weaponGroupIndex + " (indexed from 0)");
    }

    private void enterWeaponGroup(List<WeaponGroupAPI> weaponGroupsCopy){
        if(weaponGroupsCopy == null || weaponGroupIndex >= weaponGroupsCopy.size()){
            return;
        }

        // when we select a new weapons group, we won't be able to fire the guns if auto-fire is enabled
        // so we need to disable it if it's enabled, but then when we leave the group, we need to reset it to its last state
        WeaponGroupAPI wg = weaponGroupsCopy.get(weaponGroupIndex);
        if(wg.isAutofiring()){
            addAutoFireCommandQueue(weaponGroupIndex);
        }

        for(WeaponAPI w : wg.getWeaponsCopy()){
            w.beginSelectionFlash();
        }
    }

    public int getWeaponGroupIndex(){
        return weaponGroupIndex;
    }

    public int getPlayerId(){
        return playerId;
    }

    //Can be called outside the AI
    @Override
    public void setDoNotFireDelay(float amount) {
        if (awayAiFlying && awayAi != null) {
            awayAi.setDoNotFireDelay(amount);
        }
    }

    //Only called when Player puts ship back under AI control
    @Override
    public void forceCircumstanceEvaluation() {
    }

    //Only gets set via other scripts here, but can be caught by other AI scripts (carriers or healing drones, for example).
    @Override
    public boolean needsRefit() {
        return awayAiFlying && awayAi != null && awayAi.needsRefit();
    }

	@Override
	public ShipwideAIFlags getAIFlags() {
        if (awayAiFlying && awayAi != null) {
            return awayAi.getAIFlags(); // starsector-coop pairing: the AI flying while the player is away
        }
		return new ShipwideAIFlags();
	}

    @Override
    public void cancelCurrentManeuver() {
        if (awayAiFlying && awayAi != null) {
            awayAi.cancelCurrentManeuver();
        }
    }

    @Override
    public ShipAIConfig getConfig() {
        if (awayAiFlying && awayAi != null) {
            return awayAi.getConfig();
        }
        ShipAIConfig ret = new ShipAIConfig();
        return ret;
    }

    /** starsector-coop pairing: whether the ship's own AI is flying because the remote player is away. */
    public boolean isAwayAiFlying() {
        return awayAiFlying;
    }

    public static Vector2f getLocationInFront(float distance, Vector2f location, double angle){
        double angleAsRadians = Math.toRadians(angle);
//        log.debug("Location: " +location+ "Angle: " + angle + "  as radians: " + angleAsRadians);
	    // if this turns into a perf bottleneck, compute every few frames, cache the answer.
        return new Vector2f(location.x + (float)(distance * Math.cos(angleAsRadians)), location.y + (float)(distance * Math.sin(angleAsRadians)));
    }

    // you could really go down the rabbit hole here and get into coding up an "AI"
    private Vector2f getNearestPrimaryThreat(Vector2f shipLocation){
        // threat could be a missile or ship, but for now we are super naive and just go with nearestShip ship
        ShipAPI nearestShip = null;
        float nearestShipDistance = Float.MAX_VALUE;

        ShipAPI nearestFighter = null;
        float nearestFighterDistance = Float.MAX_VALUE;

        for(ShipAPI ship : Global.getCombatEngine().getShips()){
            if(ship.getOwner() == this.ship.getOwner() || !ship.isAlive() || ship.getId().equals(this.ship.getId())){
                continue;
            }

            float distance = Helpers.getDistanceSquared(shipLocation, ship.getLocation());

            if(ship.isFighter() || ship.isDrone()){
                if(distance < nearestFighterDistance){
                    nearestFighter = ship;
                    nearestFighterDistance = distance;
                }
            }
            else
            {
                if(distance < nearestShipDistance){
                    nearestShip = ship;
                    nearestShipDistance = distance;
                }
            }
        }

        if(nearestShipDistance > distanceToCare){
            nearestShip = null;
        }

        // no ships, use a fighter.
        if(nearestShip == null){
            nearestShip = nearestFighter;
        }

        if(nearestShip == null){
            return null;
        }

        return nearestShip.getLocation();
    }
}