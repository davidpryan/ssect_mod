package data.scripts.coopcombat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import data.scripts.coopcombat.settings.CoOpConfig;
import org.lwjgl.util.vector.Vector2f;

import java.awt.*;
import java.util.List;

public final class PlayerShip {

    static final int WG_SIZE = 25;
    private static final int W_SIZE = 18;
    private static final int SYSTEM_SIZE = 15;

    static final float FLUX_BAR_WIDTH  = 70f;
    static final float FLUX_BAR_HEIGHT = 7f;

    public static void render(ShipAPI ship, int weaponGroupIndex, Color playerColor, CombatEngineAPI engine) {
        Vector2f shipData = new Vector2f(ship.getLocation());
        shipData.setX(shipData.x + ship.getCollisionRadius() / 2 + WG_SIZE / 2f);
        shipData.setY(shipData.y - 2 - WG_SIZE / 2f);

        renderShipData(ship, weaponGroupIndex, shipData);
        renderReticle(ship, weaponGroupIndex, playerColor, engine);

        if (ship.getShipTarget() != null) {
            TargetedShip.drawTargetedShip(ship.getShipTarget(), engine, playerColor);
        }
    }

    /**
     * starsector-coop pairing: a small crosshair where a player flying from another computer aims, in
     * world coordinates, sized to stay readable at any zoom.
     */
    public static void renderRemoteAim(Vector2f aim, Color playerColor, ViewportAPI viewport) {
        float mult = viewport == null ? 1f : Math.max(0.25f, viewport.getViewMult());
        float r = 14f * mult;
        org.lwjgl.opengl.GL11.glPushAttrib(org.lwjgl.opengl.GL11.GL_ALL_ATTRIB_BITS);
        try {
            org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_TEXTURE_2D);
            org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_BLEND);
            org.lwjgl.opengl.GL11.glBlendFunc(org.lwjgl.opengl.GL11.GL_SRC_ALPHA, org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA);
            org.lwjgl.opengl.GL11.glColor4f(playerColor.getRed() / 255f, playerColor.getGreen() / 255f,
                    playerColor.getBlue() / 255f, 0.85f);
            org.lwjgl.opengl.GL11.glBegin(org.lwjgl.opengl.GL11.GL_LINE_LOOP);
            for (int i = 0; i < 16; i++) {
                double a = Math.PI * 2 * i / 16;
                org.lwjgl.opengl.GL11.glVertex2f(aim.x + (float) Math.cos(a) * r, aim.y + (float) Math.sin(a) * r);
            }
            org.lwjgl.opengl.GL11.glEnd();
            org.lwjgl.opengl.GL11.glBegin(org.lwjgl.opengl.GL11.GL_LINES);
            org.lwjgl.opengl.GL11.glVertex2f(aim.x - r * 1.6f, aim.y);
            org.lwjgl.opengl.GL11.glVertex2f(aim.x - r * 0.5f, aim.y);
            org.lwjgl.opengl.GL11.glVertex2f(aim.x + r * 0.5f, aim.y);
            org.lwjgl.opengl.GL11.glVertex2f(aim.x + r * 1.6f, aim.y);
            org.lwjgl.opengl.GL11.glVertex2f(aim.x, aim.y - r * 1.6f);
            org.lwjgl.opengl.GL11.glVertex2f(aim.x, aim.y - r * 0.5f);
            org.lwjgl.opengl.GL11.glVertex2f(aim.x, aim.y + r * 0.5f);
            org.lwjgl.opengl.GL11.glVertex2f(aim.x, aim.y + r * 1.6f);
            org.lwjgl.opengl.GL11.glEnd();
        } finally {
            org.lwjgl.opengl.GL11.glPopAttrib();
        }
    }

    private static void renderReticle(ShipAPI s, int weaponGroupIndex, Color playerColor, CombatEngineAPI engine) {
        List<WeaponGroupAPI> weaponsGroup = s.getWeaponGroupsCopy();
        if (weaponsGroup == null || weaponGroupIndex >= weaponsGroup.size()) return;
        List<WeaponAPI> activeWeapons = weaponsGroup.get(weaponGroupIndex).getWeaponsCopy();

        for (WeaponAPI w : activeWeapons) {
            boolean isMissile = w.getType() == WeaponAPI.WeaponType.MISSILE;
            float range = isMissile ? Math.min(1000, w.getRange()) : w.getRange();

            // missiles can 'seek' so don't need to point forward. Usually.
            if (!isOutOfAmmo(w) && (frontFacingIsInArc(w) || isMissile)) {
                AimingReticle.drawAimingReticle(w.getLocation(), range, s.getFacing(), engine, playerColor);
            }
        }
    }

    private static boolean frontFacingIsInArc(WeaponAPI w) {
        float tolerance = 1.5f;
        float minArc = w.getArcFacing() - w.getArc() / 2 - tolerance;
        float maxArc = w.getArcFacing() + w.getArc() / 2 + tolerance;
        return 0f > minArc && 0f < maxArc;
    }

    private static boolean isOutOfAmmo(WeaponAPI w) {
        return w.usesAmmo() && w.getAmmo() == 0 && w.getSpec().getAmmoPerSecond() == 0;
    }

    private static void renderShipData(ShipAPI s, int weaponGroupIndex, Vector2f drawPos) {
        float viewMult = Global.getCombatEngine().getViewport().getViewMult();

        // flux bar above system indicator
        renderShipDataFluxBar(s, drawPos, viewMult);

        // system cool down
        renderSystem(s, drawPos);

        float offset = -30 * viewMult;
        drawPos.setY(drawPos.y + offset);

        // weapon cool down & group
        renderWeaponCoolDown(s, weaponGroupIndex, drawPos);
    }

    private static void renderShipDataFluxBar(ShipAPI s, Vector2f drawPos, float viewMult) {
        float barWidth  = FLUX_BAR_WIDTH  * viewMult;
        float barHeight = FLUX_BAR_HEIGHT * viewMult;
        Vector2f pos = new Vector2f(drawPos.x, drawPos.y + (SYSTEM_SIZE + 4f) * viewMult);
        renderFluxBar(s, pos, barWidth, barHeight);
    }

    static void renderFluxBar(ShipAPI s, Vector2f pos, float barWidth, float barHeight) {
        float fluxLevel = s.getFluxLevel();

        // background
        SpriteAPI bg = Global.getSettings().getSprite("misc", "CoOp_White");
        bg.setColor(new Color(20, 20, 20, 160));
        bg.setSize(barWidth, barHeight);
        bg.renderAtCenter(pos.x + barWidth / 2f, pos.y);

        if (fluxLevel > 0f) {
            Color fluxColor;
            if (s.getFluxTracker().isOverloaded()) {
                fluxColor = new Color(255, 25, 25, 220);
            } else if (fluxLevel >= 0.75f) {
                fluxColor = new Color(255, 75, 0, 220);
            } else if (fluxLevel >= 0.5f) {
                fluxColor = new Color(255, 200, 0, 220);
            } else {
                fluxColor = new Color(25, 180, 255, 220);
            }

            float fillWidth = barWidth * fluxLevel;
            SpriteAPI fill = Global.getSettings().getSprite("misc", "CoOp_White");
            fill.setColor(fluxColor);
            fill.setSize(fillWidth, barHeight);
            fill.renderAtCenter(pos.x + fillWidth / 2f, pos.y);
        }

        // end-of-bar marker at full capacity
        float lineWidth = 2f * Global.getCombatEngine().getViewport().getViewMult();
        SpriteAPI marker = Global.getSettings().getSprite("misc", "CoOp_White");
        marker.setColor(CoOpConfig.ReadyColor);
        marker.setSize(lineWidth, barHeight);
        marker.renderAtCenter(pos.x + barWidth - lineWidth / 2f, pos.y);
    }

    private static void renderWeaponCoolDown(ShipAPI s, int weaponGroupIndex, Vector2f drawPos) {
        List<WeaponGroupAPI> weaponsGroup = s.getWeaponGroupsCopy();
        if (weaponsGroup == null || weaponGroupIndex >= weaponsGroup.size()) return;

        List<WeaponAPI> weapons = weaponsGroup.get(weaponGroupIndex).getWeaponsCopy();
        CooldownRenderer.drawCooldownIndicator(drawPos, -1f, 0, weaponGroupIndex + 1, WG_SIZE, false);

        for (WeaponAPI w : weapons) {
            drawPos = new Vector2f(drawPos);
            drawPos.setX(drawPos.x + 1.75f * W_SIZE * Global.getCombatEngine().getViewport().getViewMult());

            int burstsRemaining = -1;
            if (w.usesAmmo()) {
                burstsRemaining = w.getAmmo();
                if (w.getSpec().getBurstSize() > 1) {
                    burstsRemaining /= w.getSpec().getBurstSize();
                }
            }

            CooldownRenderer.drawCooldownIndicator(drawPos, isOutOfAmmo(w) ? 0f : cooldownPercent(w), 0, burstsRemaining, W_SIZE, w.isDisabled());
        }
    }

    private static void renderSystem(ShipAPI ship, Vector2f drawPos) {
        Vector2f loc = new Vector2f(drawPos);
        ShipSystemAPI s = ship.getSystem();
        if (s == null) return;
        if (s.getAmmo() == Integer.MAX_VALUE) {
            CooldownRenderer.drawCooldownIndicator(loc, cooldownPercent(s.getCooldown(), s.getCooldownRemaining()), 45, -1, SYSTEM_SIZE, false);
        } else {
            float offset = 2 * SYSTEM_SIZE * Global.getCombatEngine().getViewport().getViewMult();
            int i = 0;
            for (; i < s.getAmmo(); i++) {
                CooldownRenderer.drawCooldownIndicator(loc, 1, 45, -1, SYSTEM_SIZE, false);
                loc.setX(loc.x + offset);
            }
            for (; i < s.getMaxAmmo(); i++) {
                CooldownRenderer.drawCooldownIndicator(loc, 0, 45, -1, SYSTEM_SIZE, false);
                loc.setX(loc.x + offset);
            }
        }
    }

    private static float cooldownPercent(float coolDown, float cooldownRemaining) {
        if (cooldownRemaining == 0) return 1f;
        return (coolDown - cooldownRemaining) / coolDown;
    }

    private static float cooldownPercent(WeaponAPI w) {
        if (w.isDisabled()) return .25f;
        if (w.usesAmmo() && w.getAmmo() == 0 && w.getSpec().getAmmoPerSecond() > 0) return .25f;
        return cooldownPercent(w.getCooldown(), w.getCooldownRemaining());
    }
}
