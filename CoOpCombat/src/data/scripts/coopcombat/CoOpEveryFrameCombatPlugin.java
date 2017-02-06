package data.scripts.coopcombat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

import java.awt.*;
import java.util.List;

public class CoOpEveryFrameCombatPlugin extends BaseEveryFrameCombatPlugin {
    private static final int WG_SIZE = 20;
    private static final int SYSTEM_SIZE = 15;

    private CombatEngineAPI engine;
    private static Logger log = CoOpCombatModPlugin.getLogger();


    @Override
    public void renderInWorldCoords(ViewportAPI viewport) {
        if(engine == null){
            return;
        }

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
            if(!w.usesAmmo() || w.getAmmo() > 0) {
                AimingReticle.drawAimingReticle(w.getLocation(), range, s.getFacing(), engine, playerColor);
            }
        }
    }

    private void renderShipData(ShipAPI s, int weaponGroupIndex, Vector2f drawPos){
        // weapon cool down & group
        renderWeaponCoolDown(s, weaponGroupIndex, drawPos);

        float offset = 50 *Global.getCombatEngine().getViewport().getViewMult();
        drawPos.setX(drawPos.x + offset);
        // system cool down
        renderSystem(s, drawPos);
    }

    private void renderWeaponCoolDown(ShipAPI ship, int weaponGroupIndex, Vector2f drawPos){

        float percentReady = 1;
        int outOfAmmoCount = 0;
        int usesAmmoCount = 0;

        List<WeaponAPI> weapons = ship.getWeaponGroupsCopy().get(weaponGroupIndex).getWeaponsCopy();

        for(WeaponAPI w : weapons){
            percentReady = Math.min(cooldownPercent(w.getCooldown(), w.getCooldownRemaining()), percentReady);
            if(w.usesAmmo()){
                usesAmmoCount++;
                outOfAmmoCount += w.getAmmo() == 0 ? 1 : 0;
            }
        }

        boolean groupOutOfAmmo = false;
        if(outOfAmmoCount == weapons.size() && usesAmmoCount == weapons.size()){
            groupOutOfAmmo = true;
        }

        CooldownRenderer.drawCooldownIndicator(drawPos, groupOutOfAmmo ? -1f : percentReady, 0, weaponGroupIndex+1, WG_SIZE);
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

    public static Vector2f getLocationInFront(float distance, Vector2f location, double angle){
        double angleAsRadians = Math.toRadians(angle);
//        log.debug("Location: " +location+ "Angle: " + angle + "  as radians: " + angleAsRadians);
        // if this turns into a perf bottleneck, compute every few frames, cache the answer.
        return new Vector2f(location.x + (float)(distance * Math.cos(angleAsRadians)), location.y + (float)(distance * Math.sin(angleAsRadians)));
    }

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
        log.info("CoOpEveryFrameCombatPlugin initialized");
    }
}
