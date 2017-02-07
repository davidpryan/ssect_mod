package data.scripts.coopcombat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

import java.awt.*;
import java.util.List;

public class CoOpEveryFrameCombatPlugin extends BaseEveryFrameCombatPlugin {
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

        List<ShipAPI> ships = engine.getShips();
        if(ships == null){
            return;
        }

        for(ShipAPI s : ships) {
            if(s == null || s.getName() == null || s.getShipAI() == null || s.getId() == null){
                continue;
            }

            CoOpShipAI ai = CoOpShipAI.getAiForId(s.getId());    // do this because calling s.getShipAI() returns a wrapper we can't do anything with
            if(ai == null){
                continue;
            }

            renderCoOpAiSpecific(s, ai.getWeaponGroupIndex(), ai.getPlayerColor());
        }

        _elapsedTime += System.currentTimeMillis() - start;
        _frameCount++;
    }

    private void renderCoOpAiSpecific(ShipAPI s, int weaponGroupIndex, Color playerColor){
        Vector2f shipData = new Vector2f(s.getLocation());
        shipData.setX(shipData.x + s.getCollisionRadius() + WG_SIZE/2); // radius should be unaffected by scale, since it's absolute vs the ship
        shipData.setY(shipData.y - 10);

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
        List<WeaponGroupAPI> weaponGroupsCopy = s.getWeaponGroupsCopy();
        List<WeaponAPI> activeWeapons = weaponGroupsCopy.get(weaponGroupIndex).getWeaponsCopy();

        for(WeaponAPI w : activeWeapons){
            float range = w.getRange();
            if(w.getType() == WeaponAPI.WeaponType.MISSILE){
                range = Math.min(1000, w.getRange());
            }

            // only get aiming pips if you can shoot
            if(!isOutOfAmmo(w)) {
                AimingReticle.drawAimingReticle(w.getLocation(), range, s.getFacing(), engine, playerColor);
            }
        }
    }

    private boolean isOutOfAmmo(WeaponAPI w){
       return w.usesAmmo() && w.getAmmo() == 0 && w.getSpec().getAmmoPerSecond() == 0;
    }

    private void renderShipData(ShipAPI s, int weaponGroupIndex, Vector2f drawPos){
        // weapon cool down & group
        renderWeaponCoolDown(s, weaponGroupIndex, drawPos);

        float offset = 50 *Global.getCombatEngine().getViewport().getViewMult();
        drawPos.setY(drawPos.y + offset);
        // system cool down
        renderSystem(s, drawPos);
    }

    private void renderWeaponCoolDown(ShipAPI ship, int weaponGroupIndex, Vector2f drawPos){

        float percentReady = 1;
        int outOfAmmoCount = 0;
        int readyToFireCount = 0;
        int usesAmmoCount = 0;

        List<WeaponAPI> weapons = ship.getWeaponGroupsCopy().get(weaponGroupIndex).getWeaponsCopy();

        for(WeaponAPI w : weapons){
            boolean outOfAmmo = isOutOfAmmo(w);
            if(w.usesAmmo()){
                usesAmmoCount++;
                outOfAmmoCount += outOfAmmo ? 1 : 0;
            }
            if(w.getCooldownRemaining() == 0){
                readyToFireCount++;
            }

            // only track the cooldowns of those that will fire again
            if(!outOfAmmo){
                percentReady = Math.min(percentReady ,cooldownPercent(w.getCooldown(), w.getCooldownRemaining()));
            }
        }

        boolean groupOutOfAmmo = false;
        if(outOfAmmoCount == weapons.size() && usesAmmoCount == weapons.size()){
            groupOutOfAmmo = true;
        }

        CooldownRenderer.drawCooldownIndicator(drawPos, groupOutOfAmmo ? -1f : percentReady, 0, weaponGroupIndex+1, WG_SIZE);

        for(WeaponAPI w : weapons){
            percentReady = Math.min(cooldownPercent(w.getCooldown(), w.getCooldownRemaining()), percentReady);
            drawPos = new Vector2f(drawPos);
            drawPos.setX(drawPos.x + 2*W_SIZE * Global.getCombatEngine().getViewport().getViewMult());

            boolean outOfAmmo = false;
            if(w.usesAmmo() && w.getAmmo() == 0){
                outOfAmmo = true;
            }



            WeaponAPI.DerivedWeaponStatsAPI stats = w.getDerivedStats();
            int burstsRemaining = -1;
            if(w.usesAmmo()){
                burstsRemaining = w.getAmmo();
//todo uncomment in .8
//                if(w.getSpec().getBurstSize() > 1){
////                    log.info("Ammo: " + w.getAmmo() + " bfd: " + stats.getBurstFireDuration() + " RoF: " + stats.getRoF());
//                    burstsRemaining /= w.getSpec().getBurstSize();
//                }
            }


            //todo if weapon disabled, indicate with a black X drawn over it
            CooldownRenderer.drawCooldownIndicator(drawPos, outOfAmmo ? -1f : cooldownPercent(w.getCooldown(), w.getCooldownRemaining()), 0, burstsRemaining, W_SIZE);
        }
    }

    private void renderSystem(ShipAPI ship, Vector2f drawPos){
        Vector2f loc = new Vector2f(drawPos);
        ShipSystemAPI s = ship.getSystem();
        if(s.getAmmo() == Integer.MAX_VALUE) {
            CooldownRenderer.drawCooldownIndicator(loc, cooldownPercent(s.getCooldown(), s.getCooldownRemaining()), 45, -1, SYSTEM_SIZE);
        }
        else
        {
            float offset = 2 *SYSTEM_SIZE * Global.getCombatEngine().getViewport().getViewMult();
            int i=0;
            for(; i<s.getAmmo(); i++){
                CooldownRenderer.drawCooldownIndicator(loc, 1, 45, -1, SYSTEM_SIZE);
                loc.setX(loc.x + offset);
            }
            for(; i<s.getMaxAmmo(); i++){
                CooldownRenderer.drawCooldownIndicator(loc, 0, 45, -1, SYSTEM_SIZE);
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

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
        log.info("CoOpEveryFrameCombatPlugin initialized");
        _elapsedTime = 0;  // might not be zero from the simulator
        _frameCount = 0;
    }
}
