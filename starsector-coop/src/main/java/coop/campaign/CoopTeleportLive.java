package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.characters.AbilityPlugin;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import coop.fleet.CoopGuestMirrorHandle;
import coop.fleet.CoopLocations;
import coop.util.CoopLog;
import org.lwjgl.util.vector.Vector2f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The game side of {@link CoopTeleport}: reads this player's fleet and screens and moves the fleet.
 * Kept to engine calls so the rules stay in the tested core.
 *
 * <p><b>How the fleet moves.</b> Into another location (a system, or hyperspace from a system) it
 * goes through vanilla's own jump, {@code SectorAPI.doHyperspaceTransition} with a token at the
 * landing spot, exactly as Transverse Jump does: the warp-out, the location switch, the warp-in and
 * the jump listeners all run as for any jump. Within one location (two fleets far apart in hyperspace
 * is the common case) it is placed directly and its old move destination is replaced, so it does not
 * fly back.
 */
final class CoopTeleportLive implements CoopTeleport.Engine {

    /** Margin past a planet's radius; a star's corona reaches further, so a star gets more. */
    static final float PLANET_MARGIN = 50f;
    static final float STAR_MARGIN_FRACTION = 0.5f;
    static final float STAR_MARGIN = 200f;
    static final float STATION_MARGIN = 30f;

    private final BooleanSupplier host;
    private BooleanSupplier partnerInBattle = () -> false;
    private BooleanSupplier partnerBusy = () -> false;

    CoopTeleportLive(BooleanSupplier host) {
        this.host = host;
    }

    /** Wired by the pump, which owns the battle bridge and the pause coordinator. */
    void setPartnerState(BooleanSupplier inBattle, BooleanSupplier busy) {
        partnerInBattle = inBattle == null ? () -> false : inBattle;
        partnerBusy = busy == null ? () -> false : busy;
    }

    @Override
    public CoopTeleport.Fleet self() {
        SectorAPI sector = Global.getSector();
        return sector == null ? null : fleetOf(sector.getPlayerFleet());
    }

    @Override
    public CoopTeleport.Fleet partner() {
        // The handle holds the guest's mirror on the host, which is the only side that asks.
        return host.getAsBoolean() ? fleetOf(CoopGuestMirrorHandle.current()) : null;
    }

    private static CoopTeleport.Fleet fleetOf(CampaignFleetAPI fleet) {
        if (fleet == null || fleet.getLocation() == null) {
            return null;
        }
        Vector2f v = fleet.getVelocity();
        return new CoopTeleport.Fleet(CoopLocations.keyOf(fleet.getContainingLocation()),
                fleet.getLocation().x, fleet.getLocation().y, v == null ? 0f : v.x, v == null ? 0f : v.y,
                fleet.getRadius(), fleet.isInHyperspaceTransition());
    }

    @Override
    public boolean selfBusy() {
        SectorAPI sector = Global.getSector();
        CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
        return ui != null && (ui.isShowingDialog() || ui.getCurrentInteractionDialog() != null);
    }

    @Override
    public boolean partnerInBattle() {
        return partnerInBattle.getAsBoolean();
    }

    @Override
    public boolean partnerBusy() {
        return partnerBusy.getAsBoolean();
    }

    @Override
    public List<CoopTeleport.Obstacle> obstacles(String locationKey) {
        List<CoopTeleport.Obstacle> out = new ArrayList<>();
        LocationAPI location = CoopLocations.byId(Global.getSector(), locationKey);
        if (location == null) {
            return out;
        }
        for (PlanetAPI planet : location.getPlanets()) {
            if (planet == null || planet.getLocation() == null) {
                continue;
            }
            float r = planet.getRadius();
            float keepOut = planet.isStar() ? r + r * STAR_MARGIN_FRACTION + STAR_MARGIN : r + PLANET_MARGIN;
            out.add(new CoopTeleport.Obstacle(planet.getLocation().x, planet.getLocation().y, keepOut));
        }
        for (SectorEntityToken station : location.getEntitiesWithTag(Tags.STATION)) {
            if (station != null && station.getLocation() != null) {
                out.add(new CoopTeleport.Obstacle(station.getLocation().x, station.getLocation().y,
                        station.getRadius() + STATION_MARGIN));
            }
        }
        return out;
    }

    @Override
    public boolean jump(CoopTeleport.Landing landing) {
        SectorAPI sector = Global.getSector();
        CampaignFleetAPI fleet = sector == null ? null : sector.getPlayerFleet();
        LocationAPI target = CoopLocations.byId(sector, landing.locationKey());
        if (fleet == null || target == null) {
            return false;
        }
        if (target == fleet.getContainingLocation()) {
            fleet.setOrbit(null);
            fleet.setLocation(landing.x(), landing.y());
            fleet.setVelocity(0f, 0f);
            fleet.setMoveDestination(landing.x(), landing.y());
        } else {
            SectorEntityToken token = target.createToken(landing.x(), landing.y());
            sector.doHyperspaceTransition(fleet, fleet, new JumpPointAPI.JumpDestination(token, null));
        }
        CoopLog.info(CoopTeleportLive.class, "Coop teleport: " + (host.getAsBoolean() ? "host" : "guest")
                + " fleet to " + landing.locationKey() + " (" + Math.round(landing.x()) + ", "
                + Math.round(landing.y()) + ")");
        return true;
    }

    @Override
    public void notifyPlayer(String text) {
        try {
            SectorAPI sector = Global.getSector();
            CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
            if (ui != null) {
                ui.addMessage(text);
            }
        } catch (RuntimeException | LinkageError ignored) {
            // a message line is never worth failing the caller over
        }
    }

    @Override
    public void refundCooldown() {
        SectorAPI sector = Global.getSector();
        CampaignFleetAPI fleet = sector == null ? null : sector.getPlayerFleet();
        AbilityPlugin ability = fleet == null ? null : fleet.getAbility(CoopTeleportAbility.ABILITY_ID);
        if (ability instanceof CoopTeleportAbility teleport) {
            teleport.refundCooldown();
        }
    }
}
