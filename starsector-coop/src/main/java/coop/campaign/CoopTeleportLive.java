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
import coop.fleet.CoopEntityIds;
import coop.fleet.CoopGuestMirrorHandle;
import coop.fleet.CoopLocations;
import coop.util.CoopLog;
import org.lwjgl.util.vector.Vector2f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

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
 *
 * <p><b>Join partner at station.</b> The partner is in a dialog, so the shared clock is stopped, and
 * vanilla's jump transition is a script that only runs while time does. {@link #joinAt} therefore
 * moves the fleet at once: within one location it is the direct placement above; into another it is
 * the same switch vanilla's transition makes at its {@code SWITCHING_LOCATIONS} step
 * ({@code setCurrentLocation} first, so the fleet keeps receiving input, then the re-parent,
 * {@code setOrbit(null)}, the position and the move-destination override), followed by
 * {@code reportFleetJumped} so jump listeners still hear about it. The station's dialog opens a
 * couple of frames later, once the new location is the one on screen, through
 * {@code showInteractionDialog(entity)}, the call the test bridge's {@code dock} verb uses.
 */
final class CoopTeleportLive implements CoopTeleport.Engine {

    /** Margin past a planet's radius; a star's corona reaches further, so a star gets more. */
    static final float PLANET_MARGIN = 50f;
    static final float STAR_MARGIN_FRACTION = 0.5f;
    static final float STAR_MARGIN = 200f;
    static final float STATION_MARGIN = 30f;

    /** Frames between the move and the dock, so the new location is the one on screen. */
    static final int DOCK_DELAY_FRAMES = 2;
    /** Frames to keep asking for the dock dialog before giving up (another dialog holds the slot). */
    static final int DOCK_RETRY_FRAMES = 60;

    private final BooleanSupplier host;
    private BooleanSupplier partnerInBattle = () -> false;
    private BooleanSupplier partnerBusy = () -> false;
    private Supplier<String> partnerStationKey = () -> null;
    private Supplier<String> selfStationKey = () -> null;
    /** The station to dock at once the move has settled; null when no join is in flight. */
    private String pendingDockKey;
    private int pendingDockFrames;

    CoopTeleportLive(BooleanSupplier host) {
        this.host = host;
    }

    /** Wired by the pump, which owns the battle bridge and the pause coordinator. */
    void setPartnerState(BooleanSupplier inBattle, BooleanSupplier busy) {
        partnerInBattle = inBattle == null ? () -> false : inBattle;
        partnerBusy = busy == null ? () -> false : busy;
    }

    /**
     * Wired by the pump, which owns the interaction gate: the key of the shareable station the guest
     * is docked at, and of the one this player (the host) is docked at; null when there is none or
     * two players at one station is off.
     */
    void setStationState(Supplier<String> partnerStation, Supplier<String> selfStation) {
        partnerStationKey = partnerStation == null ? () -> null : partnerStation;
        selfStationKey = selfStation == null ? () -> null : selfStation;
    }

    @Override
    public CoopTeleport.Station partnerStation() {
        return host.getAsBoolean() ? stationOf(partnerStationKey.get()) : null;
    }

    @Override
    public CoopTeleport.Station selfStation() {
        return host.getAsBoolean() ? stationOf(selfStationKey.get()) : null;
    }

    private static CoopTeleport.Station stationOf(String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        SectorAPI sector = Global.getSector();
        SectorEntityToken entity = sector == null ? null : CoopEntityIds.byId(sector, key);
        LocationAPI location = entity == null ? null : entity.getContainingLocation();
        String locationKey = CoopLocations.keyOf(location);
        if (entity == null || entity.getLocation() == null || locationKey == null) {
            return null;
        }
        return new CoopTeleport.Station(key, locationKey, entity.getLocation().x, entity.getLocation().y,
                entity.getRadius());
    }

    @Override
    public boolean joinAt(CoopTeleport.Landing landing, String stationKey) {
        SectorAPI sector = Global.getSector();
        CampaignFleetAPI fleet = sector == null ? null : sector.getPlayerFleet();
        LocationAPI target = CoopLocations.byId(sector, landing.locationKey());
        SectorEntityToken station = sector == null ? null : CoopEntityIds.byId(sector, stationKey);
        if (fleet == null || target == null || station == null || station.getContainingLocation() != target) {
            return false;
        }
        LocationAPI from = fleet.getContainingLocation();
        SectorEntityToken leftFrom = from == null || fleet.getLocation() == null ? null
                : from.createToken(fleet.getLocation().x, fleet.getLocation().y);
        if (from != target) {
            // Vanilla's SWITCHING_LOCATIONS order: the engine's current location first, so the fleet
            // keeps receiving input in its new home (see CoopAgentCommands.teleport), then the move.
            sector.setCurrentLocation(target);
            if (from != null) {
                from.removeEntity(fleet);
            }
            target.addEntity(fleet);
        }
        fleet.setOrbit(null);
        fleet.setLocation(landing.x(), landing.y());
        fleet.setVelocity(0f, 0f);
        fleet.setMoveDestination(landing.x(), landing.y());
        fleet.setMoveDestinationOverride(landing.x(), landing.y());
        if (from != target) {
            try {
                SectorEntityToken arrival = target.createToken(landing.x(), landing.y());
                sector.reportFleetJumped(fleet, leftFrom, new JumpPointAPI.JumpDestination(arrival, null));
            } catch (RuntimeException | LinkageError ex) {
                // A listener that cannot take an instant arrival must not undo the move.
                CoopLog.warn(CoopTeleportLive.class, "Coop teleport: a jump listener failed on the"
                        + " instant join move", ex);
            }
        }
        pendingDockKey = stationKey;
        pendingDockFrames = DOCK_DELAY_FRAMES + DOCK_RETRY_FRAMES;
        CoopLog.info(CoopTeleportLive.class, "Coop teleport: " + (host.getAsBoolean() ? "host" : "guest")
                + " fleet joins its partner at " + stationKey + " in " + landing.locationKey() + " ("
                + Math.round(landing.x()) + ", " + Math.round(landing.y()) + ")"
                + (from != target ? ", instant location switch" : ""));
        return true;
    }

    /**
     * Per campaign frame: opens the station's dialog for a join in flight, a couple of frames after
     * the move. Keeps asking while another dialog holds the slot, and tells the player if it never
     * frees up.
     */
    void tickPendingDock() {
        if (pendingDockKey == null) {
            return;
        }
        int remaining = --pendingDockFrames;
        if (remaining >= DOCK_RETRY_FRAMES) {
            return;
        }
        String key = pendingDockKey;
        SectorAPI sector = Global.getSector();
        CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
        SectorEntityToken station = sector == null ? null : CoopEntityIds.byId(sector, key);
        CampaignFleetAPI fleet = sector == null ? null : sector.getPlayerFleet();
        if (ui == null || station == null || fleet == null
                || station.getContainingLocation() != fleet.getContainingLocation()) {
            dockFailed();
            return;
        }
        boolean shown = !ui.isShowingDialog() && ui.getCurrentInteractionDialog() == null
                && ui.showInteractionDialog(station);
        if (shown) {
            pendingDockKey = null;
            CoopLog.info(CoopTeleportLive.class, "Coop teleport: docked at " + key + " beside the partner");
        } else if (remaining <= 0) {
            dockFailed();
            CoopLog.warn(CoopTeleportLive.class, "Coop teleport: the dock dialog at " + key
                    + " never opened");
        }
    }

    /**
     * The fleet moved but the dock never opened. Map clicks stay held while the partner is docked, so
     * the press is given back: pressed again beside the station, the join stays put and docks.
     */
    private void dockFailed() {
        pendingDockKey = null;
        refundCooldown();
        notifyPlayer(DOCK_FAILED_TEXT);
    }

    static final String DOCK_FAILED_TEXT =
            "You are beside the station, but it did not let you dock. Press Teleport to Partner to try again.";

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
