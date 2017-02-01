package data.scripts.coopcombat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

import java.awt.*;
import java.util.List;

public class CoOpEveryFrameCombatPlugin extends BaseEveryFrameCombatPlugin {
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
        shipData.setX(shipData.x + s.getCollisionRadius()); // radius should be unaffected by scale, since it's absolute vs the ship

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

        float range = -1;
        for(WeaponAPI w : activeWeapons){
            if(w.getType() == WeaponAPI.WeaponType.MISSILE){
                continue;
            }

            if(w.getRange() > range){
                range = w.getRange();
            }
        }
        if(range < 0){
            range = 1000;
        }

        Vector2f inFront = getLocationInFront(range, s.getLocation(), s.getFacing());
        AimingReticle.drawAimingReticle(s.getLocation(), inFront, range, s.getFacing(), engine, playerColor);
    }

    private void renderShipData(ShipAPI s, int weaponGroupIndex, Vector2f drawPos){
        // weapon cool down & group
        renderWeaponCoolDown(s, weaponGroupIndex, drawPos);

        float offset = CooldownRenderer.XSIZE + 40;
        offset *= Global.getCombatEngine().getViewport().getViewMult();
        drawPos.setX(drawPos.x + offset);
        // system cool down
        renderSystem(s, drawPos);
    }

    private void renderWeaponCoolDown(ShipAPI ship, int weaponGroupIndex, Vector2f drawPos){

        float percentReady = 1;
        boolean hasAmmo = true;
        for(WeaponAPI w : ship.getWeaponGroupsCopy().get(weaponGroupIndex).getWeaponsCopy()){
            percentReady = Math.min(cooldownPercent(w.getCooldown(), w.getCooldownRemaining()), percentReady);
            if(w.usesAmmo()){
                hasAmmo &= w.getAmmo() > 0;
            }
            else
            {
                hasAmmo = true;
            }
        }

        CooldownRenderer.drawCooldownIndicator(drawPos, hasAmmo ? percentReady : -1, 0);
    }

    private void renderSystem(ShipAPI ship, Vector2f drawPos){
        ShipSystemAPI s = ship.getSystem();
        if(s.getAmmo() == Integer.MAX_VALUE) {
            CooldownRenderer.drawCooldownIndicator(ship.getLocation(), cooldownPercent(s.getCooldown(), s.getCooldownRemaining()), 45);
        }
        else
        {
            float offset = CooldownRenderer.XSIZE + 12;
            offset *= Global.getCombatEngine().getViewport().getViewMult();
            int i=0;
            Vector2f loc = new Vector2f(drawPos);
            for(; i<s.getAmmo(); i++){
                CooldownRenderer.drawCooldownIndicator(loc, 1, 45);
                loc.setX(loc.x + offset);
            }
            for(; i<s.getMaxAmmo(); i++){
                CooldownRenderer.drawCooldownIndicator(loc, 0, 45);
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
