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
 * the campaign the partner's mirror fleet exactly where it is drawn this frame, and in a battle the
 * ship player 2 flies as this (the fighting) game draws it, the reference the guest's battle view is
 * measured against. The code that moves
 * things notes the rest (the motion timeline, the mirror's samples, the battle view's clock).
 * Only called while a burst records.
 */
final class CoopTestBurstFrame {

    /** How many frames the partner fleet lookup is trusted before it is made again. */
    private static final int PARTNER_RECHECK_FRAMES = 60;

    private static SectorEntityToken partner;
    private static int sincePartnerCheck = PARTNER_RECHECK_FRAMES;
    private static ShipAPI player2;
    private static String player2Id = "";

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
                ShipAPI p2 = player2(engine);
                if (p2 != null && p2.getLocation() != null) {
                    CoopTestBurst.note("p2.x", p2.getLocation().x);
                    CoopTestBurst.note("p2.y", p2.getLocation().y);
                    CoopTestBurst.note("p2.facing", p2.getFacing());
                    if (p2.getVelocity() != null) {
                        CoopTestBurst.note("p2.vx", p2.getVelocity().x);
                        CoopTestBurst.note("p2.vy", p2.getVelocity().y);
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
        player2 = null;
        player2Id = "";
    }

    /**
     * The ship Cooperative Combat's player 2 flies in this battle, by the engine id the fork publishes
     * (the same key the {@code combat} verb reads); looked up again only when that id changes.
     */
    private static ShipAPI player2(CombatEngineAPI engine) {
        Object raw = engine.getCustomData() == null ? null
                : engine.getCustomData().get(coop.joint.JoinBattleWire.PILOTED_SHIP_PREFIX + "2");
        String id = raw == null ? "" : String.valueOf(raw);
        if (id.isEmpty()) {
            player2 = null;
            player2Id = "";
            return null;
        }
        if (!id.equals(player2Id) || player2 == null || !engine.isEntityInPlay(player2)) {
            player2 = null;
            player2Id = id;
            for (ShipAPI ship : engine.getShips()) {
                if (id.equals(ship.getId())) {
                    player2 = ship;
                    break;
                }
            }
        }
        return player2;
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
