package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.fleets.RouteManager;
import com.fs.starfarer.api.impl.campaign.intel.misc.SupportFleetIntel;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MiscCMD;
import com.fs.starfarer.api.util.Misc;
import coop.fleet.CoopMirrorTags;
import coop.ui.CoopFeed;
import coop.util.CoopLog;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The guest's game for {@link CoopSupportFleets}: turns the guest's own vanilla support fleet request
 * into one for the host, keeps a {@link CoopRemoteSupportFleetIntel} per fleet in the host's set, and
 * copies each fleet's support memory onto the guest's mirror of it, so the game's own conversations
 * with that mirror work. Each call catches its own engine failures.
 */
final class CoopSupportFleetGuestLive implements CoopSupportFleets.GuestEngine {

    private static final Color OK = new Color(120, 220, 120);
    private static final Color NOT_OK = new Color(255, 170, 0);

    @Override
    public List<CoopSupportFleets.Request> takeNewRequests() {
        List<CoopSupportFleets.Request> out = new ArrayList<>();
        for (SupportFleetIntel intel : CoopSupportFleetHostLive.intels()) {
            // Only the vanilla class is the guest's own request; the stand-ins are the host's fleets.
            if (intel.getClass() != SupportFleetIntel.class || intel.isEnded()) {
                continue;
            }
            try {
                CoopSupportFleets.Request request = requestOf(intel);
                if (request == null) {
                    continue;
                }
                end(intel);
                out.add(request);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopSupportFleetGuestLive.class, "Coop could not forward a support fleet request", ex);
            }
        }
        return out;
    }

    private static CoopSupportFleets.Request requestOf(SupportFleetIntel intel) {
        RouteManager.RouteData route = CoopSupportFleetFields.route(intel);
        if (route == null || intel.getType() == null || intel.getSize() == null) {
            return null;
        }
        StarSystemAPI dest = CoopSupportFleetFields.dest(intel);
        List<RouteManager.RouteSegment> segments = route.getSegments();
        // SupportFleetSpawner: prep at the colony, travel to the system's distress jump point, wait there.
        SectorEntityToken waitAt = null;
        if (segments != null && segments.size() > 2 && segments.get(2) != null) {
            waitAt = segments.get(2).from;
        }
        if (waitAt == null && segments != null && segments.size() > 1 && segments.get(1) != null) {
            waitAt = segments.get(1).to;
        }
        boolean instant = segments != null && segments.size() > 1 && segments.get(1) != null
                && segments.get(1).elapsed > 0f;
        MarketAPI source = route.getMarket();
        return new CoopSupportFleets.Request(CoopSupportFleets.guestRequestId(route.getSeed()),
                intel.getType().name(), intel.getSize().name(), waitAt == null ? "" : waitAt.getId(),
                dest == null ? "" : dest.getId(), source == null ? "" : source.getId(), instant);
    }

    /** Ends the guest's own copy: its route would never become a fleet on this game. */
    private static void end(SupportFleetIntel intel) {
        RouteManager.RouteData route = CoopSupportFleetFields.route(intel);
        if (route != null) {
            try {
                RouteManager.getInstance().removeRoute(route);
                route.expire();
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopSupportFleetGuestLive.class, "Coop could not remove the guest's support fleet route", ex);
            }
        }
        intel.endImmediately();
        Global.getSector().getIntelManager().removeIntel(intel);
    }

    @Override
    public List<String> takeReturnsSeen() {
        List<String> out = new ArrayList<>();
        for (CoopRemoteSupportFleetIntel standIn : standIns().values()) {
            CampaignFleetAPI mirror = standIn.mirror();
            if (mirror == null) {
                continue;
            }
            try {
                MemoryAPI memory = mirror.getMemoryWithoutUpdate();
                if (!memory.contains(Misc.FLEET_RETURNING_TO_DESPAWN)) {
                    continue;
                }
                // The guest's resupply or "go home" ran on the mirror: send it to the host's fleet, and
                // take back what it did to the mirror, which only shows where the host's fleet is.
                memory.unset(Misc.FLEET_RETURNING_TO_DESPAWN);
                mirror.clearAssignments();
                out.add(standIn.coopId());
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopSupportFleetGuestLive.class, "Coop could not read a support fleet mirror", ex);
            }
        }
        return out;
    }

    @Override
    public void apply(List<CoopSupportFleetEntry> entries) {
        try {
            SectorAPI sector = Global.getSector();
            Map<String, CoopRemoteSupportFleetIntel> have = standIns();
            for (CoopSupportFleetEntry entry : entries) {
                CoopRemoteSupportFleetIntel standIn = have.remove(entry.id());
                if (standIn == null) {
                    standIn = create(sector, entry);
                    if (standIn == null) {
                        continue;
                    }
                } else {
                    standIn.update(entry);
                }
                stamp(standIn);
            }
            for (CoopRemoteSupportFleetIntel gone : have.values()) {
                gone.endImmediately();
                sector.getIntelManager().removeIntel(gone);
                CoopLog.info(CoopSupportFleetGuestLive.class, "Coop support fleet " + gone.coopId()
                        + " ended on the host's game");
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSupportFleetGuestLive.class, "Coop could not apply the host's support fleets", ex);
        }
    }

    private static CoopRemoteSupportFleetIntel create(SectorAPI sector, CoopSupportFleetEntry entry) {
        MiscCMD.SupportFleetType type;
        MiscCMD.SupportFleetSize size;
        try {
            type = MiscCMD.SupportFleetType.valueOf(entry.type());
            size = MiscCMD.SupportFleetSize.valueOf(entry.size());
        } catch (IllegalArgumentException ex) {
            CoopLog.warn(CoopSupportFleetGuestLive.class, "Coop skipped a support fleet of unknown kind "
                    + entry.type() + "/" + entry.size());
            return null;
        }
        CoopRemoteSupportFleetIntel standIn = new CoopRemoteSupportFleetIntel(
                CoopSupportFleetHostLive.findSystem(sector, entry.destSystemId()), type, size, entry);
        sector.getIntelManager().addIntel(standIn, true, null);
        CoopLog.info(CoopSupportFleetGuestLive.class, "Coop added the host's support fleet " + entry.id()
                + " guestOwned=" + entry.guestOwned() + " phase=" + entry.phase());
        return standIn;
    }

    @Override
    public void refresh() {
        try {
            for (CoopRemoteSupportFleetIntel standIn : standIns().values()) {
                stamp(standIn);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSupportFleetGuestLive.class, "Coop support fleet refresh failed", ex);
        }
    }

    /** Finds the mirror again if it changed, and copies the host fleet's support memory onto it. */
    private static void stamp(CoopRemoteSupportFleetIntel standIn) {
        CoopSupportFleetEntry entry = standIn.entry();
        CampaignFleetAPI mirror = standIn.mirror();
        if (!entry.hasFleet()) {
            standIn.setMirror(null);
            return;
        }
        if (!isMirrorOf(mirror, entry.fleetId())) {
            mirror = findMirror(entry.fleetId());
            standIn.setMirror(mirror);
        }
        if (mirror == null) {
            return;
        }
        MemoryAPI memory = mirror.getMemoryWithoutUpdate();
        for (String key : CoopSupportFleetEntry.MEMORY_KEYS) {
            Object want = CoopSupportFleetEntry.memoryObject(entry.memory().get(key));
            if (want == null) {
                if (memory.contains(key)) {
                    memory.unset(key);
                }
            } else if (!want.equals(memory.get(key))) {
                memory.set(key, want);
            }
        }
    }

    private static boolean isMirrorOf(CampaignFleetAPI fleet, String fleetId) {
        if (fleet == null || !fleet.isAlive() || fleet.getContainingLocation() == null) {
            return false;
        }
        Object tag = fleet.getMemoryWithoutUpdate().get(CoopMirrorTags.NPC_MIRROR_TAG);
        return fleetId.equals(tag);
    }

    /** The guest's mirror of the host's fleet: its own location first, then hyperspace, then the rest. */
    private static CampaignFleetAPI findMirror(String fleetId) {
        SectorAPI sector = Global.getSector();
        List<LocationAPI> order = new ArrayList<>();
        CampaignFleetAPI player = sector.getPlayerFleet();
        if (player != null && player.getContainingLocation() != null) {
            order.add(player.getContainingLocation());
        }
        if (sector.getHyperspace() != null && !order.contains(sector.getHyperspace())) {
            order.add(sector.getHyperspace());
        }
        for (StarSystemAPI system : sector.getStarSystems()) {
            if (!order.contains(system)) {
                order.add(system);
            }
        }
        for (LocationAPI location : order) {
            for (CampaignFleetAPI fleet : location.getFleets()) {
                if (fleet != null && fleet != player && isMirrorOf(fleet, fleetId)) {
                    return fleet;
                }
            }
        }
        return null;
    }

    static Map<String, CoopRemoteSupportFleetIntel> standIns() {
        Map<String, CoopRemoteSupportFleetIntel> out = new HashMap<>();
        try {
            // A copy: the manager's list is live, and a twin is removed from it below.
            for (IntelInfoPlugin plugin : new ArrayList<>(Global.getSector().getIntelManager()
                    .getIntel(CoopRemoteSupportFleetIntel.class))) {
                if (plugin instanceof CoopRemoteSupportFleetIntel standIn && !standIn.isEnded()) {
                    CoopRemoteSupportFleetIntel twin = out.put(standIn.coopId(), standIn);
                    if (twin != null) {
                        // Two for one fleet (a save from a crash mid-apply): keep one.
                        twin.endImmediately();
                        Global.getSector().getIntelManager().removeIntel(twin);
                    }
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSupportFleetGuestLive.class, "Coop could not list support fleet stand-ins", ex);
        }
        return out;
    }

    @Override
    public void notice(String text, boolean ok) {
        CoopFeed.post("Support fleet: " + text, ok ? OK : NOT_OK);
    }
}
