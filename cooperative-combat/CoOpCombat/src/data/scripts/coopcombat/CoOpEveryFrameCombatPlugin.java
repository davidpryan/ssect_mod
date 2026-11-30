package data.scripts.coopcombat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.combat.entities.Ship;
import data.scripts.coopcombat.settings.ActionKeyIndex;
import data.scripts.coopcombat.settings.CoOpConfig;
import data.scripts.coopcombat.settings.PlayerConfig;
import data.scripts.coopcombat.util.Helpers;
import data.scripts.coopcombat.util.KeyGuard;
import data.scripts.coopcombat.util.PartnerShips;
import data.scripts.coopcombat.util.KeyToCommand;
import data.scripts.coopcombat.util.RemotePilot;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

import java.util.*;
import java.util.List;

public final class CoOpEveryFrameCombatPlugin extends BaseEveryFrameCombatPlugin {

    private static final Logger log = CoOpCombatModPlugin.getLogger();
    private static long _elapsedTime = 0;
    private static long _frameCount = 0;

    public static void logAndReset(){
        if(_frameCount == 0 || _elapsedTime == 0){
            return;
        }

        log.info("total time in CoOpEveryFrameCombatPlugin: " + _elapsedTime + "ms  FrameCount: " + _frameCount + " Mean Time Per Frame: " + (_elapsedTime / (double) _frameCount) + "ms");
        _elapsedTime = 0;
        _frameCount = 0;

        if(_playerAiData != null) {
            for (PlayerAiData aiData : _playerAiData) {
                if (aiData == null || aiData.currentShip == null || aiData.playerConfig == null) {
                    continue;
                }
                aiData.currentShip.resetDefaultAI(); // defensive

                // save our last used ship for next battle
                setLastUsedShipName(aiData.playerConfig.playerId, aiData.currentShip);
            }
        }

        _playerAiData = new ArrayList<>();
        _shipDefaultAutofire = new HashMap<>();
    }

    // what ships the current players are assigned
    private static List<PlayerAiData> _playerAiData = new ArrayList<>();

    // default autofire state per weapon group, keyed by ship ID, captured the first time each ship is seen
    private static Map<String, boolean[]> _shipDefaultAutofire = new HashMap<>();

    private final int _maxCycleTargets = CoOpConfig.getMaxCycleTargets();
    private final int _maxCycleTargetRange = CoOpConfig.getMaxCycleTargetRange();

    private final IntervalUtil _shipScanInterval = new IntervalUtil(0.25f, 0.25f);
    private CombatEngineAPI engine;
    /** Read once per battle: whether a flying player's keys are hidden from the game (KeyGuard). */
    private boolean _hideKeysFromGame = true;
    private boolean _hideKeysFailureLogged;
    /** starsector-coop issue #110: rate limit for {@link #advance} failures. */
    private long _advanceFailures;
    private long _nextAdvanceFailureLogAt;

    /**
     * Hides every key bound by a player who is flying a ship from the game's own controls and the
     * tactical map, so player 2's Enter never retreats player 1's flagship and the Mac letters never
     * pick map orders (KeyGuard). Runs before the core controls; the ships read the keyboard
     * directly, so they still fly.
     */
    @Override
    public void processInputPreCoreControls(float amount, List<InputEventAPI> events) {
        if (engine == null || !_hideKeysFromGame || events == null || events.isEmpty() || _playerAiData.isEmpty()) {
            return;
        }
        try {
            List<Collection<Integer>> flying = new ArrayList<>();
            for (PlayerAiData aiData : _playerAiData) {
                if (aiData.currentShip != null && aiData.currentShip.isAlive() && getCoOpAi(aiData.currentShip) != null) {
                    flying.add(aiData.boundKeys);
                }
            }
            if (flying.isEmpty()) {
                return;
            }
            Map<String, Object> data = engine.getCustomData();
            Object modifierList = data.get(PartnerShips.ORDER_MODIFIER_KEYS);
            Object modifierSingle = data.get(PartnerShips.ORDER_MODIFIER_KEY);
            List<Object> modifiers = new ArrayList<>();
            if (modifierList instanceof Collection) modifiers.addAll((Collection<?>) modifierList);
            if (modifierSingle != null) modifiers.add(modifierSingle);
            Set<Integer> hidden = KeyGuard.keysToHide(flying, modifiers);
            boolean modifierHeld = PartnerShips.orderModifierHeld(modifierList, modifierSingle,
                    org.lwjgl.input.Keyboard::isKeyDown);
            for (InputEventAPI event : events) {
                if (event == null || event.isConsumed() || !event.isKeyboardEvent()) continue;
                if (KeyGuard.hide(event.getEventValue(), hidden, modifierHeld)) {
                    event.consume();
                }
            }
        } catch (Throwable t) {
            if (!_hideKeysFailureLogged) {
                _hideKeysFailureLogged = true;
                log.warn("Could not hide the players' keys from the game; they also reach player 1's controls", t);
            }
        }
    }

    @Override
    public void renderInWorldCoords(ViewportAPI viewport) {
        if(engine == null){
            return;
        }

        long start = System.currentTimeMillis();

        try {
            handleShipChange(engine);

            for (PlayerAiData aiData : _playerAiData) {
                CoOpShipAI ai = getCoOpAi(aiData.currentShip);
                if (ai == null) {
                    continue;
                }

                handleCycleTarget(aiData);
                PlayerShip.render(aiData.currentShip, ai.getWeaponGroupIndex(), aiData.playerConfig.playerColor, engine);
                // starsector-coop pairing: show everyone where a remote pilot is aiming
                Vector2f remoteAim = RemotePilot.aimNow(aiData.playerConfig.playerId);
                if (remoteAim != null) {
                    PlayerShip.renderRemoteAim(remoteAim, aiData.playerConfig.playerColor, viewport);
                }
            }
        } catch (Exception e){
            log.error("Error processing CoOpEveryFrameCombatPlugin.renderInWorldCoords  reason: " + e.getMessage(), e);
            Helpers.logCombatErrorMessage("Error while rendering coop combat mod UI, see log for details");
        }

        _elapsedTime += System.currentTimeMillis() - start;
        _frameCount++;
    }

    /**
     * starsector-coop issue #110: a bare engine callback, so nothing may leave it. A failure skips
     * this scan (the next one runs a quarter second later) and is logged at most once a minute.
     */
    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        try {
            advanceUnguarded(amount);
        } catch (RuntimeException | LinkageError ex) {
            _advanceFailures++;
            long now = System.currentTimeMillis();
            if (now >= _nextAdvanceFailureLogAt) {
                _nextAdvanceFailureLogAt = now + 60_000L;
                log.warn("Coop combat frame scan failed (" + _advanceFailures + " so far); skipped it,"
                        + " the battle carries on", ex);
            }
        }
    }

    private void advanceUnguarded(float amount) {
        if (engine == null) return;
        if (engine.isPaused()) return;

        // scan all the ships on the battlefield, if we haven't seen that ship before it must be newly deployed
        // so get its default weapon group autofire enablement
        _shipScanInterval.advance(amount);
        if (!_shipScanInterval.intervalElapsed()) return;

        for (ShipAPI ship : engine.getShips()) {
            if (ship == null || ship.getId() == null) continue;
            if (ship.getOwner() != 0) continue; // only track our ships that are big enough
            if (ship.getHullSize().ordinal() < ShipAPI.HullSize.FRIGATE.ordinal()) continue;
            if (_shipDefaultAutofire.containsKey(ship.getId())) continue;

            // this saves as a side effect
            getDefaultAutoFireForShip(ship);
        }
    }

    private static CoOpShipAI getCoOpAi(ShipAPI s){
        if(s == null){
            return null;
        }

        ShipAIPlugin pluginAi = s.getShipAI();

        if(!(pluginAi instanceof Ship.ShipAIWrapper)){
            return null;
        }
        // starsector-coop pairing: any mod-supplied ship AI is wrapped the same way, so check before
        // casting; a blind cast threw ClassCastException every frame on such a ship.
        Object inner = ((Ship.ShipAIWrapper)pluginAi).getAI();
        return inner instanceof CoOpShipAI ? (CoOpShipAI) inner : null;
    }

    //See if the players have requested to use a different ship than the one they currently have
    private void handleShipChange(CombatEngineAPI engine){
        handlePilotRequests(engine);
        for(PlayerAiData aiData : _playerAiData){
            playerShipSelect(engine, aiData);
        }
        publishPilotedShips(engine);
    }

    /**
     * starsector-coop pairing, join any battle: starsector-coop asks for a ship on behalf of the other
     * player, who flies it over a stream with this player's keys (STARSECTOR_COOP_PAIRING.md).
     * Runs here, in the render pass, so a pick made while combat is paused lands at once.
     */
    private void handlePilotRequests(CombatEngineAPI engine){
        Map<String, Object> data = engine.getCustomData();
        for (int playerId = 2; playerId <= 3; playerId++) {
            String requestKey = PartnerShips.PILOT_REQUEST_PREFIX + playerId;
            Object raw = data.get(requestKey);
            if (raw == null) continue;
            PartnerShips.PilotRequest request = PartnerShips.parsePilotRequest(raw);
            if (request == null) {
                data.remove(requestKey);
                continue;
            }
            PlayerAiData aiData = aiDataFor(playerId);
            if (aiData == null) {
                answerPilotRequest(data, playerId, request.seq, false, "player " + playerId + " has no keys set in Cooperative Combat");
                continue;
            }
            if (request.isRelease()) {
                ShipAPI old = aiData.currentShip;
                aiData.currentShip = null;
                if (old != null) old.resetDefaultAI();
                aiData.autoPilotDone = true;
                aiData.pilotRequested = true;
                answerPilotRequest(data, playerId, request.seq, true, old == null ? "" : old.getId());
                log.info("Player " + playerId + " let go of " + (old == null ? "no ship" : old.getName()) + " (starsector-coop request " + request.seq + ")");
                continue;
            }
            ShipAPI ship = null;
            for (ShipAPI s : engine.getShips()) {
                if (s != null && request.shipId.equals(s.getId())) {
                    ship = s;
                    break;
                }
            }
            int flownBy = 0;
            for (PlayerAiData other : _playerAiData) {
                if (other != aiData && other.currentShip != null && other.currentShip == ship) {
                    flownBy = other.playerConfig.playerId;
                }
            }
            PartnerShips.PilotDecision decision = PartnerShips.decidePilot(ship != null, ship != null && ship.isAlive(),
                    ship != null && ship.getOwner() == 0, ship != null && ship == engine.getPlayerShip(),
                    ship != null && ship.getAI() != null, flownBy, ship != null && ship == aiData.currentShip);
            if (decision.waitForAi) continue; // just deployed: try again next frame
            if (!decision.assign) {
                answerPilotRequest(data, playerId, request.seq, false, decision.refusal);
                log.info("Player " + playerId + " cannot take " + request.shipId + ": " + decision.refusal);
                continue;
            }
            if (aiData.currentShip != ship) {
                ShipAPI old = aiData.currentShip;
                aiData.currentShip = ship;
                if (old != null) old.resetDefaultAI();
                ship.setShipAI(new CoOpShipAI(ship, aiData.playerConfig, getDefaultAutoFireForShip(ship)));
                Global.getSoundPlayer().playUISound("ui_button_pressed",1f, 0.5f);
            }
            // the auto-pilot hand-off and the last-ship restore must not undo the pick
            aiData.autoPilotDone = true;
            aiData.pilotRequested = true;
            answerPilotRequest(data, playerId, request.seq, true, ship.getId());
            log.info("Player " + playerId + " now flies " + ship.getName() + " (starsector-coop request " + request.seq + ")");
        }
    }

    private static void answerPilotRequest(Map<String, Object> data, int playerId, long seq, boolean ok, String detail){
        data.remove(PartnerShips.PILOT_REQUEST_PREFIX + playerId);
        data.put(PartnerShips.PILOT_RESULT_PREFIX + playerId, PartnerShips.pilotResult(seq, ok, detail));
    }

    /** starsector-coop pairing: which ship each player flies, so its ship list can say so. */
    private void publishPilotedShips(CombatEngineAPI engine){
        Map<String, Object> data = engine.getCustomData();
        for (PlayerAiData aiData : _playerAiData) {
            String key = PartnerShips.PILOTED_SHIP_PREFIX + aiData.playerConfig.playerId;
            if (aiData.currentShip != null && aiData.currentShip.isAlive() && getCoOpAi(aiData.currentShip) != null) {
                data.put(key, aiData.currentShip.getId());
            } else {
                data.remove(key);
            }
        }
    }

    private static PlayerAiData aiDataFor(int playerId){
        for (PlayerAiData aiData : _playerAiData) {
            if (aiData.playerConfig != null && aiData.playerConfig.playerId == playerId) return aiData;
        }
        return null;
    }

    private void playerShipSelect(CombatEngineAPI engine, PlayerAiData aiData){
        // if key is pressed, select the next ship that doesn't have an AI
        if(aiData.selectShipCommand.shouldGiveCommand()) {
            ShipAPI currentShip = aiData.currentShip;
            ShipAPI newShip = getNextShip(selectableFor(aiData, getCoOpCapableShips(engine)), currentShip);
            aiData.currentShip = newShip;

            // we don't restore the ship auto fire settings, the AI can set them to whatever it thinks make sense
            if(currentShip != null){
                currentShip.resetDefaultAI();
            }

            // enable new AI
            if(newShip != null){
                newShip.setShipAI(new CoOpShipAI(aiData.currentShip, aiData.playerConfig, getDefaultAutoFireForShip(aiData.currentShip)));
            }

            Global.getSoundPlayer().playUISound("ui_button_pressed",1f, 0.5f);
        }

        // starsector-coop pairing: hand a ship-less player the partner's flagship once it is deployed
        else if(PartnerShips.inAutoPilotWindow(engine.getTotalElapsedTime(false),
                aiData.playerConfig.autoPilotPartnerFlagship, aiData.autoPilotDone, aiData.currentShip != null)
                && findFreePartnerFlagship(engine) != null){
            ShipAPI s = findFreePartnerFlagship(engine);
            aiData.currentShip = s;
            aiData.autoPilotDone = true;
            s.setShipAI(new CoOpShipAI(s, aiData.playerConfig, getDefaultAutoFireForShip(s)));
            Global.getSoundPlayer().playUISound("ui_button_pressed",1f, 0.5f);
            log.info("Player " + aiData.playerConfig.playerId + " auto-piloting partner flagship " + s.getName());
        }

        // if the player doesn't have a ship, and it's near the beginning of battle, try to give them the last ship they had
        else if(aiData.currentShip == null && aiData.lastUsedShipName != null && !aiData.pilotRequested &&
                engine.getTotalElapsedTime(false) > 1 && engine.getTotalElapsedTime(false) < 2
                // starsector-coop pairing: not while the partner's flagship hand-off is still to come
                && PartnerShips.mayRestoreLastShip(aiData.playerConfig.autoPilotPartnerFlagship,
                        aiData.autoPilotDone, anyPartnerShip(engine))){
            // starsector-coop pairing: "partner ships only" applies here too
            for (ShipAPI s : selectableFor(aiData, getCoOpCapableShips(engine))) {

                // compare based on name, it's the only stable thing between combats, and ensure no one else is somehow using it
                if (s.getName().equals(aiData.lastUsedShipName) && getCoOpAi(s) == null){
                    aiData.currentShip = s;
                    s.setShipAI(new CoOpShipAI(s, aiData.playerConfig, getDefaultAutoFireForShip(aiData.currentShip)));
                    // starsector-coop pairing: two fleets can share a ship name; take one ship, or the
                    // first would keep a player AI that nobody is flying
                    break;
                }
            }
        }
    }

    // Gets the auto fire status for a ship from our cache if we have it.  If not we compute it and cache it.
    private boolean[] getDefaultAutoFireForShip(ShipAPI ship){
        boolean[] ret = _shipDefaultAutofire.get(ship.getId());
        if(ret == null){
            List<WeaponGroupAPI> groups = ship.getWeaponGroupsCopy();
            if (groups == null) return new boolean[0];

            ret = new boolean[groups.size()];
            for (int i = 0; i < groups.size(); i++) {
                ret[i] = groups.get(i).isAutofiring();
            }

            _shipDefaultAutofire.put(ship.getId(), ret);
        }

        return ret;
    }

    /** starsector-coop pairing: the partner's flagship if it is deployed and nobody is flying it. */
    private ShipAPI findFreePartnerFlagship(CombatEngineAPI engine){
        for (ShipAPI s : getCoOpCapableShips(engine)) {
            if (s.getCustomData() != null && Boolean.TRUE.equals(s.getCustomData().get(PartnerShips.PARTNER_FLAGSHIP_KEY))
                    && getCoOpAi(s) == null){
                return s;
            }
        }
        return null;
    }

    /** starsector-coop pairing: whether any ship in this battle is tagged as the partner's. */
    private boolean anyPartnerShip(CombatEngineAPI engine){
        for (ShipAPI s : getCoOpCapableShips(engine)) {
            if (s.getCustomData() != null && Boolean.TRUE.equals(s.getCustomData().get(PartnerShips.PARTNER_SHIP_KEY))) {
                return true;
            }
        }
        return false;
    }

    /** starsector-coop pairing: narrows the cycle to the partner's ships when the player asked for it. */
    private static List<ShipAPI> selectableFor(PlayerAiData aiData, List<ShipAPI> ships){
        return PartnerShips.selectable(ships, new PartnerShips.Tagged<ShipAPI>() {
            @Override
            public boolean isPartner(ShipAPI ship) {
                return ship.getCustomData() != null
                        && Boolean.TRUE.equals(ship.getCustomData().get(PartnerShips.PARTNER_SHIP_KEY));
            }
        }, aiData.playerConfig.partnerShipsOnly);
    }

    private List<ShipAPI> getCoOpCapableShips(CombatEngineAPI engine){
        // get all our ships that could have a coop AI assigned to them
        List<ShipAPI> allShips = engine.getShips();
        List<ShipAPI> ships = new ArrayList<>(allShips.size());
        for (ShipAPI s : allShips) {
            // if we ever want PvP back, just need to modify the below logic to allow players to select enemy ships
            // Main player's ship has no AI
            if(s != null && s.getName() != null && !s.isShuttlePod() && s.getId() != null && !s.isFighter() && !s.isDrone() && s.isAlive() && s.getOwner() == 0 && s.getAI() != null){
                ships.add(s);
            }
        }

        // sort ships so as we do this in different frames, the order is the same
        Collections.sort(ships, new Comparator<ShipAPI>() {
            @Override
            public int compare(ShipAPI o1, ShipAPI o2) {
                return o1.getName().compareTo(o2.getName());
            }
        });

        return ships;
    }

    // gets the next "available" ship in our list of ships, can be null if we're at the end
    private ShipAPI getNextShip(List<ShipAPI> ships, ShipAPI currentShip){
        // get our currently selected ship index; if not found (e.g. ship died), start from 0
        int playerShipIndex = 0;
        if(currentShip != null) {
            boolean found = false;
            for (; playerShipIndex < ships.size(); playerShipIndex++) {
                if (ships.get(playerShipIndex).getId().equals(currentShip.getId())) {
                    found = true;
                    break;
                }
            }
            if (!found) playerShipIndex = 0;
        }

        // our in-use shipIds, so we don't have two players trying to control the same ship
        List<String> inUseShipIds = new ArrayList<>();
        for(PlayerAiData aiData : _playerAiData){
            if(aiData.currentShip == null){
                continue;
            }
            inUseShipIds.add(aiData.currentShip.getId());
        }

        // get the next available ship
        for(; playerShipIndex<ships.size(); playerShipIndex++){
            ShipAPI current = ships.get(playerShipIndex);
            if(inUseShipIds.contains(current.getId())){ // if this ship is already selected by a player
                continue;
            }

            return current;
        }

        return null;
    }

    private void handleCycleTarget(PlayerAiData aiData){
        if(aiData.currentShip == null){
            return;
        }

        boolean next = aiData.nextTargetCommand.shouldGiveCommand();
        boolean prev = aiData.prevTargetCommand.shouldGiveCommand();

        // cycle through which ship is targeted.  Have to do this since there's no mouse to specify.
        if (next || prev) {
            List<ShipDistancePair> allEnemyShips = getEnemyShips(aiData.currentShip); // enemy ships sorted by distance
            List<ShipAPI> nearbyEnemyShips = new ArrayList<>(_maxCycleTargets);

            for (ShipDistancePair sdp : allEnemyShips) {
                // limit to the 10 closest, no one wants to cycle through more than that
                if (nearbyEnemyShips.size() < _maxCycleTargets && sdp.distance < Math.pow(_maxCycleTargetRange, 2)) {
                    nearbyEnemyShips.add(sdp.ship);
                } else {
                    break;
                }
            }

            if (nearbyEnemyShips.size() > 0) {
                Collections.sort(nearbyEnemyShips, new Comparator<ShipAPI>() {
                    public int compare(ShipAPI s1, ShipAPI s2) {
                        return s1.getId().compareTo(s2.getId()); // doesn't matter the order, just needs to be consistent
                    }
                });

                int targetIndex = nearbyEnemyShips.indexOf(aiData.currentShip.getShipTarget());
                if(next) {
                    targetIndex++; // go to next ship
                } else if(prev){
                    targetIndex--;
                }

                if(aiData.currentShip.getShipTarget() == null){ // if we don't have anything set, start at the beginning or end
                    if(next) {
                        aiData.currentShip.setShipTarget(nearbyEnemyShips.get(0));
                    } else if (prev){
                        aiData.currentShip.setShipTarget(nearbyEnemyShips.get(nearbyEnemyShips.size() - 1));
                    }
                } else if (targetIndex >= nearbyEnemyShips.size() || targetIndex < 0) { // at the end, clear target
                    aiData.currentShip.setShipTarget(null);
                } else {
                    aiData.currentShip.setShipTarget(nearbyEnemyShips.get(targetIndex));
                }
            }
        }
    }

    private List<ShipDistancePair> getEnemyShips(ShipAPI ship){ // nearest to furthest
        List<ShipDistancePair> shipsAndDistance = new ArrayList<>(20);
        for(ShipAPI enemyShip : Global.getCombatEngine().getShips()){
            if(enemyShip.getOwner() == ship.getOwner() || !enemyShip.isAlive() || enemyShip.isFighter() || enemyShip.isDrone() || enemyShip.isShuttlePod() || enemyShip.isAlly()){
                continue;
            }

            float distance = Helpers.getDistanceSquared(ship.getLocation(), enemyShip.getLocation());
            shipsAndDistance.add(new ShipDistancePair(enemyShip, distance));
        }

        Collections.sort(shipsAndDistance);

        return shipsAndDistance;
    }

    /** starsector-coop pairing: lets it put partner fleet orders on this player's keys. */
    private static void publishKeysForStarsectorCoop(CombatEngineAPI engine, PlayerConfig playerConfig) {
        try {
            java.util.Map<String, Integer> keys = new java.util.HashMap<>();
            for (java.util.Map.Entry<String, ActionKeyIndex> e : playerConfig.actionToKey.entrySet()) {
                if (e.getValue() != null) {
                    keys.put(e.getKey(), e.getValue().index);
                }
            }
            engine.getCustomData().put(PartnerShips.KEYS_PREFIX + playerConfig.playerId,
                    PartnerShips.publishedKeys(keys));
        } catch (Throwable t) {
            log.warn("Could not publish player " + playerConfig.playerId + " keys for starsector-coop", t);
        }
    }

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
        log.info("CoOpEveryFrameCombatPlugin initialized");
        _elapsedTime = 0;  // logAndReset not guaranteed to have been called from the simulator
        _frameCount = 0;
        _playerAiData = new ArrayList<>();
        _shipDefaultAutofire = new HashMap<>();
        // starsector-coop pairing: this build takes pilot requests (join any battle)
        engine.getCustomData().put(PartnerShips.PILOT_REQUESTS_KEY, Boolean.TRUE);
        _hideKeysFromGame = CoOpConfig.hideKeysFromGame();
        _hideKeysFailureLogged = false;

        try {
            // setup our select ship commands
            for(PlayerConfig playerConfig : CoOpConfig.getPlayerConfigs()){
                ActionKeyIndex selectShipAction = playerConfig.getKeyForAction("SELECT_SHIP");
                if(selectShipAction == null) continue;
                KeyToCommand selectShipCommand = new KeyToCommand(selectShipAction.index, true, playerConfig.playerId, "SELECT_SHIP");

                ActionKeyIndex nextTargetAction = playerConfig.getKeyForAction("NEXT_TARGET");
                if(nextTargetAction == null) continue;
                KeyToCommand nextTargetCommand = new KeyToCommand(nextTargetAction.index, true, playerConfig.playerId, "NEXT_TARGET");

                ActionKeyIndex prevTargetAction = playerConfig.getKeyForAction("PREV_TARGET");
                if(prevTargetAction == null) continue;
                KeyToCommand prevTargetCommand = new KeyToCommand(prevTargetAction.index, true, playerConfig.playerId, "PREV_TARGET");

                PlayerAiData aiData = new PlayerAiData(playerConfig, selectShipCommand, nextTargetCommand, prevTargetCommand, getLastUsedShipName(playerConfig.playerId));
                _playerAiData.add(aiData);
                log.info(aiData);
                log.info("Player " + playerConfig.playerId + " keys: "
                        + (playerConfig.macKeys ? "Mac keys for any left at the PC defaults" : "as set") + " "
                        + playerConfig.actionToKey.values());
                publishKeysForStarsectorCoop(engine, playerConfig);
            }
        } catch (Exception e){
            log.error("Error in CoOpEveryFrameCombatPlugin.init  reason: " + e.getMessage(), e);
            Helpers.logCombatErrorMessage("Error while configuring player `SELECT_SHIP` command. See log for details");
        }

        if(_playerAiData.size() == 0){
            Helpers.logCombatErrorMessage("No valid Co-Op configs could be located.  See log for details.");
        }
    }

    private static String getLastUsedShipName(int playerId){
        return (String) Global.getSector().getPersistentData().get("CoOpShipPlayer" + playerId);
    }

    private static void setLastUsedShipName(int playerId, ShipAPI ship){
        String key = "CoOpShipPlayer" + playerId;
        if(ship == null){
            Global.getSector().getPersistentData().remove(key); // no ship at the end, remove it
        } else {
            // use name not Id, Id isn't stable
            Global.getSector().getPersistentData().put("CoOpShipPlayer" + playerId, ship.getName());
        }
    }

    private static class PlayerAiData {
        public final PlayerConfig playerConfig;
        public final KeyToCommand selectShipCommand;
        public final KeyToCommand nextTargetCommand;
        public final KeyToCommand prevTargetCommand;
        public final String lastUsedShipName;
        public ShipAPI currentShip;
        /** starsector-coop pairing: the flagship hand-off happens at most once per battle. */
        public boolean autoPilotDone;
        /** starsector-coop pairing: starsector-coop picked this player's ship; no restore after that. */
        public boolean pilotRequested;
        /** Every key this player has bound, for KeyGuard. */
        public final List<Integer> boundKeys = new ArrayList<>();

        public PlayerAiData(PlayerConfig playerConfig, KeyToCommand selectShipCommand, KeyToCommand nextTargetCommand, KeyToCommand prevTargetCommand, String lastUsedShipName){
            this.playerConfig = playerConfig;
            for (ActionKeyIndex key : playerConfig.actionToKey.values()) {
                boundKeys.add(key.index);
            }
            this.selectShipCommand = selectShipCommand;
            this.nextTargetCommand = nextTargetCommand;
            this.prevTargetCommand = prevTargetCommand;
            this.lastUsedShipName = lastUsedShipName;
        }

        @Override
        public String toString() {
            return "PlayerAiData{" +
                    "playerId=" + playerConfig.playerId +
                    ", selectShipCommand=" + selectShipCommand +
                    ", nextTargetCommand=" + nextTargetCommand +
                    ", prevTargetCommand=" + prevTargetCommand +
                    ", lastUsedShipName='" + lastUsedShipName + '\'' +
                    ", currentShip=" + currentShip +
                    '}';
        }
    }

    private static class ShipDistancePair implements Comparable<ShipDistancePair>{
        public ShipAPI ship;
        public float distance;

        public ShipDistancePair(ShipAPI ship, float distance) {
            this.ship = ship;
            this.distance = distance;
        }

        @Override
        public int compareTo(ShipDistancePair shipDistancePair) {
            return Float.compare(this.distance, shipDistancePair.distance);
        }
    }
}
