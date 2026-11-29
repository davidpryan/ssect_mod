package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.fleets.RouteManager;
import com.fs.starfarer.api.impl.campaign.fleets.SupportFleetSpawner;
import com.fs.starfarer.api.impl.campaign.intel.misc.SupportFleetIntel;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MiscCMD;
import com.fs.starfarer.api.util.Misc;
import coop.ui.CoopFeed;
import coop.util.CoopLog;

import java.awt.Color;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The host's game for {@link CoopSupportFleets}: makes a guest's support fleet the way
 * {@code MiscCMD.sendSupportFleet} does, carries out the guest's orders, and reads every support fleet
 * into the set the guest copies. Each call catches its own engine failures.
 */
final class CoopSupportFleetHostLive implements CoopSupportFleets.HostEngine {

    /** Saved: the guest's request ids already carried out, newest last, so a replay after a load is not. */
    static final String HANDLED_KEY = "coop.supportFleets.handled";
    static final int HANDLED_SAVED = 64;
    private static final Color NOTE = new Color(120, 200, 255);

    @Override
    public CoopSupportFleets.Outcome launch(CoopSupportFleets.Request request) {
        try {
            SectorAPI sector = Global.getSector();
            MiscCMD.SupportFleetType type;
            MiscCMD.SupportFleetSize size;
            try {
                type = MiscCMD.SupportFleetType.valueOf(request.type());
                size = MiscCMD.SupportFleetSize.valueOf(request.size());
            } catch (IllegalArgumentException ex) {
                return CoopSupportFleets.Outcome.failed("The host's game does not know a " + request.type() + " "
                        + request.size() + " support fleet, so none was sent.");
            }
            MarketAPI from = sector.getEconomy().getMarket(request.sourceMarketId());
            if (from == null || from.getPrimaryEntity() == null) {
                return CoopSupportFleets.Outcome.failed("The colony it was to come from is not on the host's game,"
                        + " so no support fleet was sent.");
            }
            StarSystemAPI system = findSystem(sector, request.destSystemId());
            SectorEntityToken dest = request.destEntityId().isEmpty() ? null
                    : sector.getEntityById(request.destEntityId());
            if (dest == null && system != null) {
                dest = system.getCenter();
            }
            if (dest == null) {
                return CoopSupportFleets.Outcome.failed("The host's game cannot find where the support fleet was to"
                        + " go, so none was sent.");
            }
            RouteManager.RouteData route = SupportFleetSpawner.addSupportFleetRoute(type, size, dest, from,
                    request.instant());
            if (route == null) {
                return CoopSupportFleets.Outcome.failed("The host's game could not plot the support fleet's route,"
                        + " so none was sent.");
            }
            StarSystemAPI anchor = Misc.getStarSystemForAnchor(dest);
            CoopPartnerSupportFleetIntel intel = new CoopPartnerSupportFleetIntel(route,
                    anchor == null ? system : anchor, type, size, request.id(), true);
            sector.getIntelManager().addIntel(intel, true, null);
            CoopFeed.post("Your partner called a " + type.getName().toLowerCase(Locale.ROOT) + " from "
                    + from.getName() + ".", NOTE);
            CoopLog.info(CoopSupportFleetHostLive.class, "Coop launched the guest's support fleet id=" + request.id()
                    + " type=" + type + " size=" + size + " from=" + from.getId() + " to="
                    + (anchor == null ? request.destSystemId() : anchor.getId()) + " instant=" + request.instant());
            return CoopSupportFleets.Outcome.done("");
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSupportFleetHostLive.class, "Coop could not launch the guest's support fleet", ex);
            return CoopSupportFleets.Outcome.failed("The host's game could not send the support fleet ("
                    + ex.getClass().getSimpleName() + ").");
        }
    }

    @Override
    public CoopSupportFleets.Outcome order(String entryId, CoopSupportFleets.Order order) {
        try {
            SupportFleetIntel intel = find(entryId);
            if (intel == null) {
                return CoopSupportFleets.Outcome.failed("That support fleet is no longer on the host's game.");
            }
            switch (order) {
                case FOLLOW -> {
                    CoopPartnerSupportFleetIntel ours = CoopPartnerSupportFleetIntel.adopt(intel, entryId);
                    if (ours == null || !ours.followPartner()) {
                        return CoopSupportFleets.Outcome.failed("The support fleet cannot follow you yet: it has"
                                + " not reached you on the host's game.");
                    }
                }
                case STAY -> intel.giveStayAssignment();
                case EXTEND -> intel.extendOpTime();
                case RETURN -> {
                    CampaignFleetAPI fleet = intel.getFleet();
                    if (fleet == null) {
                        return CoopSupportFleets.Outcome.failed("The support fleet is not out yet on the host's"
                                + " game, so it was not sent home.");
                    }
                    Misc.giveStandardReturnToSourceAssignments(fleet, true);
                }
            }
            return CoopSupportFleets.Outcome.done("");
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSupportFleetHostLive.class, "Coop support fleet order " + order + " failed for "
                    + entryId, ex);
            return CoopSupportFleets.Outcome.failed("The host's game could not give that order ("
                    + ex.getClass().getSimpleName() + ").");
        }
    }

    @Override
    public List<CoopSupportFleetEntry> entries() {
        List<CoopSupportFleetEntry> out = new ArrayList<>();
        for (SupportFleetIntel intel : intels()) {
            try {
                CoopSupportFleetEntry entry = entryOf(intel);
                if (entry != null) {
                    out.add(entry);
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopSupportFleetHostLive.class, "Coop could not read a support fleet for the guest", ex);
            }
        }
        return out;
    }

    static CoopSupportFleetEntry entryOf(SupportFleetIntel intel) {
        if (intel == null || intel.isEnded() || intel instanceof CoopRemoteSupportFleetIntel) {
            return null;
        }
        CoopPartnerSupportFleetIntel ours = intel instanceof CoopPartnerSupportFleetIntel p ? p : null;
        RouteManager.RouteData route = CoopSupportFleetFields.route(intel);
        String id = ours != null ? ours.coopId() : CoopSupportFleets.hostEntryId(route == null ? null : route.getSeed());
        CoopSupportFleetEntry.Phase phase = CoopSupportFleets.phaseOf(intel.isReturning(), intel.isFollowing(),
                intel.isStaying(), intel.isOrganizing(), intel.isTraveling(), intel.isWaiting());
        CampaignFleetAPI fleet = intel.getFleet();
        boolean live = fleet != null && fleet.isAlive() && !fleet.isDespawning();
        float op = ours != null ? ours.operationalDaysLeft() : CoopSupportFleetFields.operationalDays(intel);
        StarSystemAPI dest = CoopSupportFleetFields.dest(intel);
        MarketAPI source = route == null ? null : route.getMarket();
        Map<String, String> memory = new LinkedHashMap<>();
        if (live) {
            MemoryAPI fleetMemory = fleet.getMemoryWithoutUpdate();
            for (String key : CoopSupportFleetEntry.MEMORY_KEYS) {
                if (fleetMemory.contains(key)) {
                    String value = CoopSupportFleetEntry.memoryValue(fleetMemory.get(key));
                    if (value != null) {
                        memory.put(key, value);
                    }
                }
            }
        }
        boolean timed = phase == CoopSupportFleetEntry.Phase.ORGANIZING || phase == CoopSupportFleetEntry.Phase.TRAVELING;
        return new CoopSupportFleetEntry(id, ours != null && ours.requestedByGuest(), intel.getType().name(),
                intel.getSize().name(), phase, live ? fleet.getId() : "",
                timed ? wholeDays(intel.getETA()) : 0f,
                phase == CoopSupportFleetEntry.Phase.WAITING ? wholeDays(intel.getWaitTimeRemaining()) : 0f,
                phase.inControl() ? wholeDays(op) : 0f,
                dest == null ? "" : dest.getId(), dest == null ? "" : dest.getBaseName(),
                source == null ? "" : source.getId(), source == null ? "" : source.getName(),
                ours != null && ours.followsPartner(), memory);
    }

    /** Rounded up to whole days, so the set changes once a game day and not every frame. */
    static float wholeDays(float days) {
        return Float.isFinite(days) && days > 0f ? (float) Math.ceil(days) : 0f;
    }

    static List<SupportFleetIntel> intels() {
        List<SupportFleetIntel> out = new ArrayList<>();
        try {
            // A copy: the manager's list is live, and callers end and replace entries while walking it.
            for (IntelInfoPlugin plugin : new ArrayList<>(
                    Global.getSector().getIntelManager().getIntel(SupportFleetIntel.class))) {
                if (plugin instanceof SupportFleetIntel intel) {
                    out.add(intel);
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSupportFleetHostLive.class, "Coop could not list support fleets", ex);
        }
        return out;
    }

    private static SupportFleetIntel find(String entryId) {
        for (SupportFleetIntel intel : intels()) {
            if (intel.isEnded()) {
                continue;
            }
            if (intel instanceof CoopPartnerSupportFleetIntel ours) {
                if (ours.coopId().equals(entryId)) {
                    return intel;
                }
                continue;
            }
            RouteManager.RouteData route = CoopSupportFleetFields.route(intel);
            if (CoopSupportFleets.hostEntryId(route == null ? null : route.getSeed()).equals(entryId)) {
                return intel;
            }
        }
        return null;
    }

    static StarSystemAPI findSystem(SectorAPI sector, String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        for (StarSystemAPI system : sector.getStarSystems()) {
            if (id.equals(system.getId())) {
                return system;
            }
        }
        return null;
    }

    @Override
    public boolean handledBefore(String requestId) {
        return handled().contains(requestId);
    }

    @Override
    public void markHandled(String requestId) {
        List<String> ids = handled();
        if (ids.contains(requestId)) {
            return;
        }
        ids.add(requestId);
        while (ids.size() > HANDLED_SAVED) {
            ids.remove(0);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> handled() {
        try {
            Map<String, Object> data = Global.getSector().getPersistentData();
            Object value = data.get(HANDLED_KEY);
            if (value instanceof List<?> list) {
                return (List<String>) list;
            }
            List<String> fresh = new ArrayList<>();
            data.put(HANDLED_KEY, fresh);
            return fresh;
        } catch (RuntimeException | LinkageError ex) {
            return new ArrayList<>();
        }
    }
}
