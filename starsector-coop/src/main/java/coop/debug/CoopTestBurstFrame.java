package coop.debug;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.characters.AbilityPlugin;
import coop.campaign.CoopFollowPartnerAbility;
import org.lwjgl.opengl.Display;
import org.lwjgl.util.vector.Vector2f;

/**
 * What every frame of a burst ({@link CoopTestBurst}) records about the screen itself, from the
 * render hooks: this game's own fleet or ship, the camera, whether the window has focus, and on
 * the campaign the partner's mirror fleet exactly where it is drawn this frame. The code that moves
 * things notes the rest (the motion timeline, the mirror's samples, the battle view's clock).
 * Only called while a burst records.
 */
final class CoopTestBurstFrame {

    /** How many frames the partner fleet lookup is trusted before it is made again. */
    private static final int PARTNER_RECHECK_FRAMES = 60;

    private static SectorEntityToken partner;
    private static int sincePartnerCheck = PARTNER_RECHECK_FRAMES;

    private CoopTestBurstFrame() {
    }

    /** The campaign frame being drawn now: notes, then closes the row. */
    static void campaign(ViewportAPI viewport) {
        try {
            SectorAPI sector = Global.getSector();
            if (sector != null) {
                CoopTestBurst.note("paused", sector.isPaused() ? 1 : 0);
                if (sector.getClock() != null) {
                    CoopTestBurst.note("gameMillis", sector.getClock().getTimestamp());
                }
                CampaignFleetAPI own = sector.getPlayerFleet();
                entity("own", own);
                if (own != null) {
                    AbilityPlugin follow = own.getAbility(CoopFollowPartnerAbility.ABILITY_ID);
                    CoopTestBurst.note("follow.on", follow != null && follow.isActive() ? 1 : 0);
                }
                if (++sincePartnerCheck >= PARTNER_RECHECK_FRAMES || partner == null || !partner.isAlive()) {
                    sincePartnerCheck = 0;
                    partner = CoopTestHarness.partnerFleet(sector);
                }
                entity("mirror", partner);
                camera(sector.getViewport() != null ? sector.getViewport() : viewport);
            }
            CoopTestBurst.note("focus", focused() ? 1 : 0);
        } catch (RuntimeException | LinkageError ignored) {
            // the row still closes with what was noted
        }
        CoopTestBurst.frame("campaign");
    }

    /** The battle frame being drawn now (the fighting game): notes, then closes the row. */
    static void battle(CombatEngineAPI engine, ViewportAPI viewport) {
        try {
            if (engine != null) {
                CoopTestBurst.note("paused", engine.isPaused() ? 1 : 0);
                CoopTestBurst.note("combatSeconds", engine.getTotalElapsedTime(false));
                ShipAPI own = engine.getPlayerShip();
                if (own != null && own.getLocation() != null) {
                    CoopTestBurst.note("own.x", own.getLocation().x);
                    CoopTestBurst.note("own.y", own.getLocation().y);
                    CoopTestBurst.note("own.facing", own.getFacing());
                    if (own.getVelocity() != null) {
                        CoopTestBurst.note("own.vx", own.getVelocity().x);
                        CoopTestBurst.note("own.vy", own.getVelocity().y);
                    }
                }
                camera(engine.getViewport() != null ? engine.getViewport() : viewport);
            }
            CoopTestBurst.note("focus", focused() ? 1 : 0);
        } catch (RuntimeException | LinkageError ignored) {
            // as above
        }
        CoopTestBurst.frame("battle");
    }

    /** Forgets the partner lookup (a new burst). */
    static void reset() {
        partner = null;
        sincePartnerCheck = PARTNER_RECHECK_FRAMES;
    }

    private static void entity(String prefix, SectorEntityToken e) {
        if (e == null || e.getLocation() == null) {
            return;
        }
        CoopTestBurst.note(prefix + ".x", e.getLocation().x);
        CoopTestBurst.note(prefix + ".y", e.getLocation().y);
        Vector2f v = e.getVelocity();
        if (v != null) {
            CoopTestBurst.note(prefix + ".vx", v.x);
            CoopTestBurst.note(prefix + ".vy", v.y);
        }
        CoopTestBurst.note(prefix + ".facing", e.getFacing());
    }

    private static void camera(ViewportAPI viewport) {
        if (viewport == null) {
            return;
        }
        Vector2f c = viewport.getCenter();
        if (c != null) {
            CoopTestBurst.note("cam.x", c.x);
            CoopTestBurst.note("cam.y", c.y);
        }
        CoopTestBurst.note("cam.zoom", viewport.getViewMult());
    }

    private static boolean focused() {
        try {
            return Display.isActive();
        } catch (Throwable ex) {
            return true;
        }
    }
}
