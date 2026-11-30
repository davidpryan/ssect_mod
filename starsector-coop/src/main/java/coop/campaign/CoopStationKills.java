package coop.campaign;

import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignEventListener.FleetDespawnReason;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.listeners.FleetEventListener;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.util.Misc;
import coop.fleet.CoopLocations;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Issue #94: a station fleet one player destroys goes down on the other game too.
 *
 * <p>Station fleets are never mirrored ({@code CoopNpcFleetReplicator} skips {@code isStationMode()}
 * fleets and the guest's suppressor keeps its own), so each game fights the station it generated and
 * a {@code BATTLE_RESULT}, which names fleets by mirror id, says nothing about it. Instead the game
 * where the station died reports it as {@code WORLD_DELTA(STATION_DESTROYED)} under a key both games
 * can resolve from generation-time state:
 *
 * <ul>
 *   <li>{@code market:<market id>}, for a market's orbital station. The receiving game runs the
 *       station industry's own {@code reportFleetDespawnedToListener}
 *       ({@code OrbitalStation.java:613}: disrupt for half the build time, rebuild the station
 *       fleet) and never despawns the fleet, exactly as vanilla's kill leaves it.</li>
 *   <li>{@code fleet:<fleet id>}, for a station with no market, such as a Remnant nexus. The
 *       receiving game despawns its station as destroyed in battle, which is what ends the
 *       {@code RemnantStationFleetManager} spawning from it ({@code SourceBasedFleetManager} drops a
 *       source that is no longer alive). The fleet id is a generation-time id; where the two games
 *       do not share it the system, faction and hull in the payload pick the one station that
 *       matches, and two candidates match none.</li>
 * </ul>
 *
 * <p>Hidden pirate and Pather bases are out of scope: their markets are hidden and never keyed here,
 * {@code CoopBaseAuthority} handles them (#95).
 *
 * <p>Who reports: the guest, for a station its own player destroyed (it runs no NPC battles); the
 * host, for any station destroyed in a battle on its game, its player's or an NPC fleet's, because
 * the host's world is canonical. Applying a kill is idempotent three ways: the ledger's latest-wins
 * payload (the kill's game time) absorbs duplicates and the host's echo, {@link #markApplied} keeps
 * one kill from running twice, and the engine step does nothing to a station that is already down
 * (an industry already disrupted, a fleet no longer alive).
 */
public final class CoopStationKills {

    static final String MARKET_PREFIX = "market:";
    static final String FLEET_PREFIX = "fleet:";
    /**
     * Real-time window in which a second report of one station is the same kill. Vanilla can despawn
     * an emptied station fleet every frame ({@code OrbitalStation.java:618}), and the despawn listener
     * would otherwise report each one.
     */
    static final long SAME_KILL_WINDOW_MILLIS = 30_000L;

    private final Map<String, Long> lastLocalReportMillis = new HashMap<>();
    private final Set<String> applied = new LinkedHashSet<>();

    /** Which kind of station a key names. */
    public enum Target { MARKET, FLEET }

    /**
     * One station kill.
     *
     * @param id       the market id (wire id: the host's for a mapped market) or the fleet id
     * @param systemId the system the station was in, for the fleet fallback and the logs
     * @param stamp    the game time of the kill on the reporting game; makes each kill a distinct
     *                 latest-wins payload
     */
    public record Kill(Target target, String id, String systemId, String factionId, String hullId, long stamp) {
        public Kill {
            Objects.requireNonNull(target, "target");
            id = CoopDelimited.normalize(id);
            if (id.isEmpty()) {
                throw new IllegalArgumentException("station kill needs an id");
            }
            systemId = CoopDelimited.normalize(systemId);
            factionId = CoopDelimited.normalize(factionId);
            hullId = CoopDelimited.normalize(hullId);
        }

        /** The {@code WORLD_DELTA} entity id. */
        public String entityId() {
            return (target == Target.MARKET ? MARKET_PREFIX : FLEET_PREFIX) + id;
        }

        /** The {@code WORLD_DELTA} payload: system, faction, hull, stamp. */
        public String encode() {
            return CoopDelimited.field(systemId) + '|' + CoopDelimited.field(factionId) + '|'
                    + CoopDelimited.field(hullId) + '|' + stamp;
        }

        public CoopWorldDelta toDelta(String actingPlayerId) {
            return new CoopWorldDelta(entityId(), CoopWorldDelta.Kind.STATION_DESTROYED, false, encode(),
                    actingPlayerId);
        }

        /** Parses a delta's entity id and payload, or {@code null} when either is malformed. */
        public static Kill decode(String entityId, String payload) {
            if (entityId == null) {
                return null;
            }
            Target target;
            String id;
            if (entityId.startsWith(MARKET_PREFIX)) {
                target = Target.MARKET;
                id = entityId.substring(MARKET_PREFIX.length());
            } else if (entityId.startsWith(FLEET_PREFIX)) {
                target = Target.FLEET;
                id = entityId.substring(FLEET_PREFIX.length());
            } else {
                return null;
            }
            if (id.isEmpty()) {
                return null;
            }
            List<String> fields = CoopDelimited.split(payload == null ? "" : payload);
            if (fields.size() != 4) {
                return null;
            }
            long stamp;
            try {
                stamp = Long.parseLong(fields.get(3));
            } catch (NumberFormatException ex) {
                return null;
            }
            return new Kill(target, id, fields.get(0), fields.get(1), fields.get(2), stamp);
        }
    }

    /**
     * What the despawn listener knows about a dying fleet, read off the engine by
     * {@link #factsOf}; the decision on it is {@link #killFrom}.
     *
     * @param marketId     the station's market ({@code Misc.getStationMarket}), or empty
     * @param marketHidden the market is hidden: a pirate or Pather base (#95), never keyed here
     * @param battle       despawned {@code DESTROYED_BY_BATTLE} with a {@link BattleAPI} param
     * @param playerInvolved the local player fought in that battle
     * @param onPlayerSide the station was on the local player's side
     */
    public record StationFacts(boolean station, boolean battle, boolean playerInvolved, boolean onPlayerSide,
                               String marketId, boolean marketHidden, String fleetId, String systemId,
                               String factionId, String hullId) {
    }

    /**
     * The kill a station's despawn reports, or {@code null} for none. A guest reports only kills
     * its own player made; the host also reports a station its NPC fleets destroyed. A station on the
     * local player's side is never reported (its loss is not a kill by the player), and a hidden
     * market's station is #95's.
     */
    public static Kill killFrom(StationFacts facts, boolean host, long stamp) {
        if (facts == null || !facts.station() || !facts.battle() || facts.onPlayerSide()) {
            return null;
        }
        if (!facts.playerInvolved() && !host) {
            return null;
        }
        String marketId = CoopDelimited.normalize(facts.marketId());
        if (!marketId.isEmpty()) {
            if (facts.marketHidden()) {
                return null;
            }
            return new Kill(Target.MARKET, marketId, facts.systemId(), facts.factionId(), facts.hullId(), stamp);
        }
        String fleetId = CoopDelimited.normalize(facts.fleetId());
        if (fleetId.isEmpty()) {
            return null;
        }
        return new Kill(Target.FLEET, fleetId, facts.systemId(), facts.factionId(), facts.hullId(), stamp);
    }

    /**
     * Admits a locally detected kill for reporting: false for a second report of the same station
     * within {@link #SAME_KILL_WINDOW_MILLIS}.
     */
    public boolean admitLocal(Kill kill, long nowMillis) {
        if (kill == null) {
            return false;
        }
        Long last = lastLocalReportMillis.get(kill.entityId());
        if (last != null && nowMillis - last < SAME_KILL_WINDOW_MILLIS && nowMillis >= last) {
            return false;
        }
        lastLocalReportMillis.put(kill.entityId(), nowMillis);
        return true;
    }

    /** True the first time this kill (station key and stamp) is applied here; false after. */
    public boolean markApplied(Kill kill) {
        return kill != null && applied.add(kill.entityId() + "@" + kill.stamp());
    }

    /** Session edge: forgets the report window. Applied kills stay, so a replay cannot run one twice. */
    public void reset() {
        lastLocalReportMillis.clear();
    }

    // ---- Fleet key matching -------------------------------------------------------------------

    /** A live station fleet on this game, for {@link #pick}. */
    public record Candidate(String fleetId, String systemId, String factionId, String hullId) {
    }

    /**
     * The fleet id on this game that a {@link Target#FLEET} kill names: the same id if this game has
     * it, else the one station in the kill's system with its faction and hull. {@code null} when
     * there is none or more than one, because guessing between two would destroy the wrong one.
     */
    public static String pick(Kill kill, Collection<Candidate> candidates) {
        if (kill == null || kill.target() != Target.FLEET || candidates == null) {
            return null;
        }
        for (Candidate candidate : candidates) {
            if (candidate != null && kill.id().equals(candidate.fleetId())) {
                return candidate.fleetId();
            }
        }
        if (kill.systemId().isEmpty()) {
            return null;
        }
        String found = null;
        for (Candidate candidate : candidates) {
            if (candidate == null || !kill.systemId().equals(candidate.systemId())
                    || !kill.factionId().equals(CoopDelimited.normalize(candidate.factionId()))
                    || !kill.hullId().equals(CoopDelimited.normalize(candidate.hullId()))) {
                continue;
            }
            if (found != null) {
                return null;
            }
            found = candidate.fleetId();
        }
        return found;
    }

    // ---- Engine -------------------------------------------------------------------------------

    /** Reads a despawning fleet into {@link StationFacts}; {@code null} for anything not a station. */
    public static StationFacts factsOf(CampaignFleetAPI fleet, FleetDespawnReason reason, Object param) {
        if (fleet == null || !fleet.isStationMode()) {
            return null;
        }
        boolean battle = reason == FleetDespawnReason.DESTROYED_BY_BATTLE && param instanceof BattleAPI;
        boolean involved = false;
        boolean playerSide = false;
        if (param instanceof BattleAPI b) {
            involved = b.isPlayerInvolved();
            playerSide = involved && b.onPlayerSide(fleet);
        }
        MarketAPI market = Misc.getStationMarket(fleet);
        LocationAPI location = fleet.getContainingLocation();
        return new StationFacts(true, battle, involved, playerSide,
                market == null ? "" : market.getId(), market != null && market.isHidden(), fleet.getId(),
                location == null ? "" : CoopLocations.keyOf(location),
                fleet.getFaction() == null ? "" : fleet.getFaction().getId(), hullOf(fleet));
    }

    static String hullOf(CampaignFleetAPI fleet) {
        try {
            List<FleetMemberAPI> members = fleet.getFleetData().getMembersListCopy();
            for (FleetMemberAPI member : members) {
                if (member != null && member.getHullSpec() != null) {
                    return member.getHullSpec().getBaseHullId();
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            // An empty or odd fleet: no hull for the fallback match.
        }
        return "";
    }

    /** What applying a kill did, for the log. */
    public enum Applied { DISRUPTED, DESPAWNED, ALREADY_DOWN, NOT_FOUND, SKIPPED }

    /**
     * Runs a remote kill on this game. {@code localMarketId} is the kill's market id translated to
     * this game's id. The param handed to vanilla's listeners is, on the host ({@code host}), a
     * {@link CoopPartnerKillBattle} with its player on the winning side (the guest is the shared
     * faction's other player, so a listener reading the kill credits the player); on the guest
     * {@code null}, so nothing pays twice.
     */
    public static Applied applyOnEngine(SectorAPI sector, Kill kill, String localMarketId, boolean host) {
        if (sector == null || kill == null) {
            return Applied.SKIPPED;
        }
        if (kill.target() == Target.MARKET) {
            MarketAPI market = sector.getEconomy() == null ? null : sector.getEconomy().getMarket(localMarketId);
            if (market == null || market.isHidden()) {
                return market == null ? Applied.NOT_FOUND : Applied.SKIPPED;
            }
            Industry industry = Misc.getStationIndustry(market);
            if (industry == null) {
                return Applied.NOT_FOUND;
            }
            if (industry.isDisrupted()) {
                return Applied.ALREADY_DOWN;
            }
            CampaignFleetAPI station = Misc.getStationFleet(market);
            if (station != null && industry instanceof FleetEventListener listener) {
                // Vanilla's own kill step. It ends with setAbortDespawn(true) for the despawn that
                // called it; there is no despawn here, so the flag goes back to what it was.
                Boolean abort = station.getAbortDespawn();
                listener.reportFleetDespawnedToListener(station, FleetDespawnReason.DESTROYED_BY_BATTLE,
                        host ? partnerBattle(sector, station) : null);
                station.setAbortDespawn(abort);
            }
            if (!industry.isDisrupted()) {
                // A station industry that does not take the listener (a mod's): vanilla's numbers.
                industry.setDisrupted(industry.getSpec().getBuildTime() * 0.5f, true);
            }
            return Applied.DISRUPTED;
        }
        LocationAPI location = CoopLocations.byId(sector, kill.systemId());
        List<CampaignFleetAPI> stations = new ArrayList<>();
        List<Candidate> candidates = new ArrayList<>();
        Collection<LocationAPI> where = location != null ? List.of(location) : CoopLocations.all(sector);
        for (LocationAPI loc : where) {
            if (loc == null || loc.getFleets() == null) {
                continue;
            }
            for (CampaignFleetAPI fleet : loc.getFleets()) {
                if (fleet == null || !fleet.isStationMode() || !fleet.isAlive()
                        || Misc.getStationMarket(fleet) != null) {
                    continue;
                }
                stations.add(fleet);
                candidates.add(new Candidate(fleet.getId(), CoopLocations.keyOf(loc),
                        fleet.getFaction() == null ? "" : fleet.getFaction().getId(), hullOf(fleet)));
            }
        }
        String id = pick(kill, candidates);
        if (id == null) {
            return Applied.NOT_FOUND;
        }
        for (CampaignFleetAPI fleet : stations) {
            if (id.equals(fleet.getId())) {
                fleet.despawn(FleetDespawnReason.DESTROYED_BY_BATTLE, host ? partnerBattle(sector, fleet) : null);
                return Applied.DESPAWNED;
            }
        }
        return Applied.ALREADY_DOWN;
    }

    private static BattleAPI partnerBattle(SectorAPI sector, CampaignFleetAPI station) {
        CampaignFleetAPI player = sector.getPlayerFleet();
        return player == null ? null : new CoopPartnerKillBattle(player, station);
    }
}
