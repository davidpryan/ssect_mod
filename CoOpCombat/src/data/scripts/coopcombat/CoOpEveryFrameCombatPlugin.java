package data.scripts.coopcombat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import data.scripts.coopcombat.util.Helpers;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

import java.awt.*;
import java.util.List;

public final class CoOpEveryFrameCombatPlugin extends BaseEveryFrameCombatPlugin {
    private static final int WG_SIZE = 25;
    private static final int W_SIZE = 18;
    private static final int SYSTEM_SIZE = 15;

    private static Logger log = CoOpCombatModPlugin.getLogger();
    private static long _elapsedTime = 0;
    private static long _frameCount = 0;

    public static void logAndReset(){
        if(_elapsedTime > 0) {
            log.info("total time in CoOpEveryFrameCombatPlugin: " + _elapsedTime + "ms  FrameCount: " + _frameCount + " Mean Time Per Frame: " + (_elapsedTime / (double) _frameCount) + "ms");
        }
        _elapsedTime = 0;
        _frameCount = 0;
    }

    private CombatEngineAPI engine;

    @Override
    public void renderInWorldCoords(ViewportAPI viewport) {

        if(engine == null){
            return;
        }

        long start = System.currentTimeMillis();

        try {
            if(engine.isCombatOver()){
                CoOpShipAI.resetWeaponGroupsAutoFire();
            }

            List<ShipAPI> ships = engine.getShips();
            if (ships == null) {
                return;
            }

            for (ShipAPI s : ships) {
                if (s == null || s.getName() == null || s.isShuttlePod() || s.getShipAI() == null || s.getId() == null) {
                    continue;
                }

                CoOpShipAI ai = CoOpShipAI.getAiForId(s.getId());    // do this because calling s.getShipAI() returns a wrapper we can't do anything with
                if (ai == null) {
                    continue;
                }

                renderCoOpAiSpecific(s, ai.getWeaponGroupIndex(), ai.getPlayerColor());
            }
        } catch (Exception e){
            log.error("Error processing CoOpEveryFrameCombatPlugin.renderInWorldCoords  reason: " + e.getMessage(), e);
            Helpers.logCombatErrorMessage("Error while rendering coop combat mod UI, see log for details");
        }

        _elapsedTime += System.currentTimeMillis() - start;
        _frameCount++;
    }

    private void renderCoOpAiSpecific(ShipAPI s, int weaponGroupIndex, Color playerColor){
        Vector2f shipData = new Vector2f(s.getLocation());
        shipData.setX(shipData.x + s.getCollisionRadius()/2 + WG_SIZE/2);
        shipData.setY(shipData.y - 2 - WG_SIZE/2);

        // ship info
        renderShipData(s, weaponGroupIndex, shipData);

        // reticle
        renderReticle(s, weaponGroupIndex, playerColor);

        // targeted ship
        if(s.getShipTarget() != null){
            TargetedShip.drawTargetedShip(s.getShipTarget(), engine, playerColor);
        }
    }

    private void renderReticle(ShipAPI s, int weaponGroupIndex, Color playerColor){
        List<WeaponGroupAPI> weaponsGroup = s.getWeaponGroupsCopy();
        if(weaponsGroup == null || weaponGroupIndex >= weaponsGroup.size()){
            return;
        }
        List<WeaponAPI> activeWeapons = weaponsGroup.get(weaponGroupIndex).getWeaponsCopy();

        for(WeaponAPI w : activeWeapons){
            boolean isMissile = w.getType() == WeaponAPI.WeaponType.MISSILE;

            float range = w.getRange();
            if(isMissile){
                range = Math.min(1000, w.getRange());
            }

            // only get aiming pips if you can shoot
            if(!isOutOfAmmo(w) &&
                (frontFacingIsInArc(w, s.getFacing()) || isMissile)) // missiles can 'seek' don't need to point forward. Usually.
            {
                AimingReticle.drawAimingReticle(w.getLocation(), range, s.getFacing(), engine, playerColor);
            }
        }
    }

    private static boolean frontFacingIsInArc(WeaponAPI w, float shipFacing){
        float tolerance = 1.5f;
        float minArc = w.getArcFacing() - w.getArc()/2 - tolerance;
        float maxArc = w.getArcFacing() + w.getArc()/2 + tolerance;

        return 0f > minArc && 0f < maxArc;
    }

    private boolean isOutOfAmmo(WeaponAPI w){
       return w.usesAmmo() && w.getAmmo() == 0 && w.getSpec().getAmmoPerSecond() == 0;
    }

    private void renderShipData(ShipAPI s, int weaponGroupIndex, Vector2f drawPos){
        // system cool down
        renderSystem(s, drawPos);

        float offset = -30 *Global.getCombatEngine().getViewport().getViewMult();
        drawPos.setY(drawPos.y + offset);

        // weapon cool down & group
        renderWeaponCoolDown(s, weaponGroupIndex, drawPos);
    }

    private void renderWeaponCoolDown(ShipAPI s, int weaponGroupIndex, Vector2f drawPos){
        List<WeaponGroupAPI> weaponsGroup = s.getWeaponGroupsCopy();
        if(weaponsGroup == null || weaponGroupIndex >= weaponsGroup.size()){
            return;
        }

        List<WeaponAPI> weapons = weaponsGroup.get(weaponGroupIndex).getWeaponsCopy();
        CooldownRenderer.drawCooldownIndicator(drawPos, -1f, 0, weaponGroupIndex+1, WG_SIZE, false);

        // render a cooldown for each individual weapon
        for(WeaponAPI w : weapons){
            drawPos = new Vector2f(drawPos);
            drawPos.setX(drawPos.x + 1.75f*W_SIZE * Global.getCombatEngine().getViewport().getViewMult());

            int burstsRemaining = -1;
            if(w.usesAmmo()){
                burstsRemaining = w.getAmmo();
                if(w.getSpec().getBurstSize() > 1){
                    burstsRemaining /= w.getSpec().getBurstSize();
                }
            }

            CooldownRenderer.drawCooldownIndicator(drawPos, isOutOfAmmo(w) ? 0f : cooldownPercent(w), 0, burstsRemaining, W_SIZE, w.isDisabled());
        }
    }

    private void renderSystem(ShipAPI ship, Vector2f drawPos){
        Vector2f loc = new Vector2f(drawPos);
        ShipSystemAPI s = ship.getSystem();
        if(s.getAmmo() == Integer.MAX_VALUE) {
            CooldownRenderer.drawCooldownIndicator(loc, cooldownPercent(s.getCooldown(), s.getCooldownRemaining()), 45, -1, SYSTEM_SIZE, false);
        }
        else
        {
            float offset = 2 *SYSTEM_SIZE * Global.getCombatEngine().getViewport().getViewMult();
            int i=0;
            for(; i<s.getAmmo(); i++){
                CooldownRenderer.drawCooldownIndicator(loc, 1, 45, -1, SYSTEM_SIZE, false);
                loc.setX(loc.x + offset);
            }
            for(; i<s.getMaxAmmo(); i++){
                CooldownRenderer.drawCooldownIndicator(loc, 0, 45, -1, SYSTEM_SIZE, false);
                loc.setX(loc.x + offset);
            }
        }
    }

    private static float cooldownPercent(float coolDown, float cooldownRemaining){
        if(cooldownRemaining == 0){
            return 1f;
        }
        else
        {
            return (coolDown  - cooldownRemaining) / coolDown;
        }
    }

    private static float cooldownPercent(WeaponAPI w){
        if(w.isDisabled()){
            return .25f;
        }

        // if we're out of ammo, we can't be ready to fire
        if(w.usesAmmo() && w.getAmmo() == 0 && w.getSpec().getAmmoPerSecond() > 0){
            return .25f;
        } else {
            return cooldownPercent(w.getCooldown(), w.getCooldownRemaining());
        }
    }

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
        log.info("CoOpEveryFrameCombatPlugin initialized");
        _elapsedTime = 0;  // might not be zero from the simulator
        _frameCount = 0;
    }
}
