package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignEventListener.FleetDespawnReason;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.FleetDataAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.listeners.FleetEventListener;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.Industries;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.loading.IndustrySpecAPI;
import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.testing.ApiProxies;
import coop.testing.RecordingNetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

import static coop.testing.ProxyDefaults.defaultValue;
import static coop.testing.TestSessions.activeGuestSession;
import static coop.testing.TestSessions.activeHostSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #94 through the replicator: a station one game destroys is reported as
 * {@code WORLD_DELTA(STATION_DESTROYED)}, and the other game takes its own copy down once.
 */
class CoopCampaignReplicatorStationKillTest {

    private static final Object UNSTUBBED = new Object();

    private final AtomicLong now = new AtomicLong(10_000L);
    private final List<CampaignFleetAPI> fleets = new ArrayList<>();
    private final Map<String, MarketAPI> markets = new HashMap<>();
    private final AtomicReference<CampaignFleetAPI> player = new AtomicReference<>();

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> answer, Class<?>... more) {
        Class<?>[] types = new Class<?>[more.length + 1];
        types[0] = type;
        System.arraycopy(more, 0, types, 1, more.length);
        return (T) Proxy.newProxyInstance(type.getClassLoader(), types, (p, m, a) -> {
            switch (m.getName()) {
                case "hashCode":
                    return System.identityHashCode(p);
                case "equals":
                    return p == a[0];
                case "toString":
                    return type.getSimpleName() + "@proxy";
                default:
                    Object value = answer.apply(m.getName(), a);
                    return value == UNSTUBBED ? defaultValue(m.getReturnType()) : value;
            }
        });
    }

    private static MemoryAPI memory(Map<String, Object> values) {
        return proxy(MemoryAPI.class, (name, a) -> switch (name) {
            case "get" -> values.get((String) a[0]);
            case "contains" -> values.containsKey((String) a[0]);
            case "getBoolean" -> Boolean.TRUE.equals(values.get((String) a[0]));
            case "getString" -> values.get((String) a[0]) instanceof String s ? s : null;
            default -> UNSTUBBED;
        });
    }

    private final LocationAPI location = proxy(LocationAPI.class, (name, a) -> switch (name) {
        case "getFleets" -> new ArrayList<>(fleets);
        case "getId" -> "sys_remnant";
        case "getAllEntities" -> new ArrayList<>(fleets);
        default -> UNSTUBBED;
    });

    /** A station fleet; {@code despawns} counts despawn calls and {@code alive} flips with them. */
    private CampaignFleetAPI station(String id, String factionId, Map<String, Object> mem, AtomicInteger despawns,
                                     AtomicReference<Object> lastParam) {
        FactionAPI faction = proxy(FactionAPI.class, (name, a) -> name.equals("getId") ? factionId : UNSTUBBED);
        FleetDataAPI data = proxy(FleetDataAPI.class,
                (name, a) -> name.equals("getMembersListCopy") ? new ArrayList<>() : UNSTUBBED);
        MemoryAPI memory = memory(mem);
        AtomicReference<Boolean> abort = new AtomicReference<>(null);
        boolean[] alive = {true};
        return proxy(CampaignFleetAPI.class, (name, a) -> switch (name) {
            case "getId" -> id;
            case "isStationMode" -> true;
            case "isAlive" -> alive[0];
            case "getFaction" -> faction;
            case "getFleetData" -> data;
            case "getMemoryWithoutUpdate", "getMemory" -> memory;
            case "getContainingLocation" -> location;
            case "getAbortDespawn" -> abort.get();
            case "setAbortDespawn" -> {
                abort.set((Boolean) a[0]);
                yield null;
            }
            case "despawn" -> {
                despawns.incrementAndGet();
                lastParam.set(a == null || a.length < 2 ? null : a[1]);
                alive[0] = false;
                yield null;
            }
            default -> UNSTUBBED;
        });
    }

    @BeforeEach
    void setUp() {
        Global.setSettings(ApiProxies.whiteSettings());
        EconomyAPI economy = proxy(EconomyAPI.class,
                (name, a) -> name.equals("getMarket") ? markets.get((String) a[0]) : UNSTUBBED);
        player.set(proxy(CampaignFleetAPI.class, (name, a) -> name.equals("getId") ? "player" : UNSTUBBED));
        Global.setSector(proxy(SectorAPI.class, (name, a) -> switch (name) {
            case "getAllLocations" -> List.of(location);
            case "getEconomy" -> economy;
            case "getPlayerFleet" -> player.get();
            default -> UNSTUBBED;
        }));
    }

    @AfterEach
    void tearDown() {
        Global.setSector(null);
    }

    private static BattleAPI battle(boolean playerInvolved, boolean stationOnPlayerSide) {
        return proxy(BattleAPI.class, (name, a) -> switch (name) {
            case "isPlayerInvolved" -> playerInvolved;
            case "onPlayerSide" -> stationOnPlayerSide;
            default -> UNSTUBBED;
        });
    }

    private static List<CoopMessages.Message> deltas(RecordingNetService service) {
        List<CoopMessages.Message> out = new ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if (message.type() == CoopMessages.Type.WORLD_DELTA) {
                out.add(message);
            }
        }
        return out;
    }

    // ---- Remnant nexus ------------------------------------------------------------------------

    @Test
    void theGuestReportsTheNexusItsPlayerDestroyedOnce() {
        CampaignFleetAPI nexus = station("fleet_nexus", "remnant", new HashMap<>(), new AtomicInteger(),
                new AtomicReference<>());
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator guest = new CoopCampaignReplicator(service, activeGuestSession(), now::get);

        guest.onFleetDespawned(nexus, FleetDespawnReason.DESTROYED_BY_BATTLE, battle(true, false));
        now.addAndGet(16L);
        guest.onFleetDespawned(nexus, FleetDespawnReason.DESTROYED_BY_BATTLE, battle(true, false));

        List<CoopMessages.Message> sent = deltas(service);
        assertEquals(1, sent.size());
        assertEquals("STATION_DESTROYED", CoopMessages.requiredPayloadString(sent.get(0), "kind"));
        assertEquals("fleet:fleet_nexus", CoopMessages.requiredPayloadString(sent.get(0), "entityId"));
        CoopStationKills.Kill kill = CoopStationKills.Kill.decode("fleet:fleet_nexus",
                CoopMessages.requiredPayloadString(sent.get(0), "newStateJson"));
        assertEquals("sys_remnant", kill.systemId());
        assertEquals("remnant", kill.factionId());
    }

    @Test
    void theGuestDoesNotReportANexusItsPlayerDidNotFight() {
        CampaignFleetAPI nexus = station("fleet_nexus", "remnant", new HashMap<>(), new AtomicInteger(),
                new AtomicReference<>());
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator guest = new CoopCampaignReplicator(service, activeGuestSession(), now::get);

        guest.onFleetDespawned(nexus, FleetDespawnReason.DESTROYED_BY_BATTLE, battle(false, false));
        guest.onFleetDespawned(nexus, FleetDespawnReason.REACHED_DESTINATION, null);

        assertTrue(deltas(service).isEmpty());
    }

    @Test
    void theHostDestroysItsOwnNexusOnceAndEchoesTheReport() {
        AtomicInteger despawns = new AtomicInteger();
        AtomicReference<Object> param = new AtomicReference<>();
        fleets.add(station("fleet_nexus", "remnant", new HashMap<>(), despawns, param));
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator host = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        String payload = new CoopStationKills.Kill(CoopStationKills.Target.FLEET, "fleet_nexus", "sys_remnant",
                "remnant", "", 500L).encode();

        host.handle(CoopMessages.worldDelta("session-a", 1L, 0L, "fleet:fleet_nexus", "STATION_DESTROYED", false,
                payload, "guest-player"));
        host.handle(CoopMessages.worldDelta("session-a", 2L, 0L, "fleet:fleet_nexus", "STATION_DESTROYED", false,
                payload, "guest-player"));

        assertEquals(1, despawns.get(), "the kill runs once");
        assertTrue(param.get() instanceof CoopPartnerKillBattle, "vanilla's listeners see a player kill");
        assertEquals(2, deltas(service).size(), "the host's usual rebroadcast; the guest's ledger drops it");
    }

    @Test
    void theHostFindsTheNexusByItsSystemWhenTheIdsDiffer() {
        AtomicInteger despawns = new AtomicInteger();
        fleets.add(station("host_nexus_id", "remnant", new HashMap<>(), despawns, new AtomicReference<>()));
        CoopCampaignReplicator host = new CoopCampaignReplicator(new RecordingNetService(CoopConnectionRole.HOST),
                activeHostSession(), now::get);

        host.handle(CoopMessages.worldDelta("session-a", 1L, 0L, "fleet:guest_nexus_id", "STATION_DESTROYED",
                false, new CoopStationKills.Kill(CoopStationKills.Target.FLEET, "guest_nexus_id", "sys_remnant",
                        "remnant", "", 500L).encode(), "guest-player"));

        assertEquals(1, despawns.get());
    }

    @Test
    void theHostsOwnKillGoesToTheGuestWhichDespawnsItsCopyWithoutAPlayerBattle() {
        CampaignFleetAPI hostNexus = station("fleet_nexus", "remnant", new HashMap<>(), new AtomicInteger(),
                new AtomicReference<>());
        RecordingNetService hostService = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator host = new CoopCampaignReplicator(hostService, activeHostSession(), now::get);
        host.onFleetDespawned(hostNexus, FleetDespawnReason.DESTROYED_BY_BATTLE, battle(false, false));
        List<CoopMessages.Message> sent = deltas(hostService);
        assertEquals(1, sent.size(), "the host reports even a kill its NPC fleets made");

        AtomicInteger despawns = new AtomicInteger();
        AtomicReference<Object> param = new AtomicReference<>(UNSTUBBED);
        fleets.add(station("fleet_nexus", "remnant", new HashMap<>(), despawns, param));
        RecordingNetService guestService = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator guest = new CoopCampaignReplicator(guestService, activeGuestSession(), now::get);
        guest.handle(sent.get(0));

        assertEquals(1, despawns.get());
        assertNull(param.get(), "nothing on the guest pays for the host's kill");
        assertTrue(deltas(guestService).isEmpty(), "the guest's own listener does not bounce the replay back");
    }

    // ---- Market orbital station ---------------------------------------------------------------

    /** Installs a market whose station industry counts vanilla's kill step. */
    private CampaignFleetAPI marketStation(String marketId, boolean hidden, boolean[] disrupted,
                                           AtomicInteger listenerCalls, AtomicInteger despawns) {
        Map<String, Object> fleetMemory = new HashMap<>();
        CampaignFleetAPI fleet = station("station_fleet", "hegemony", fleetMemory, despawns, new AtomicReference<>());
        Map<String, Object> entityMemory = new HashMap<>();
        entityMemory.put(MemFlags.STATION_FLEET, fleet);
        MemoryAPI entityMem = memory(entityMemory);
        SectorEntityToken entity = proxy(SectorEntityToken.class, (name, a) -> switch (name) {
            case "hasTag" -> Tags.STATION.equals(a[0]);
            case "getMemoryWithoutUpdate" -> entityMem;
            default -> UNSTUBBED;
        });
        IndustrySpecAPI spec = proxy(IndustrySpecAPI.class, (name, a) -> switch (name) {
            case "hasTag" -> Industries.TAG_STATION.equals(a[0]);
            case "getBuildTime" -> 60f;
            default -> UNSTUBBED;
        });
        Industry industry = proxy(Industry.class, (name, a) -> switch (name) {
            case "getSpec" -> spec;
            case "isDisrupted" -> disrupted[0];
            case "setDisrupted" -> {
                disrupted[0] = true;
                yield null;
            }
            case "reportFleetDespawnedToListener" -> {
                listenerCalls.incrementAndGet();
                disrupted[0] = true;
                fleet.setAbortDespawn(true); // as OrbitalStation does
                yield null;
            }
            default -> UNSTUBBED;
        }, FleetEventListener.class);
        MarketAPI market = proxy(MarketAPI.class, (name, a) -> switch (name) {
            case "getId" -> marketId;
            case "isHidden" -> hidden;
            case "getIndustries" -> List.of(industry);
            case "getConnectedEntities" -> new LinkedHashSet<>(List.of(entity));
            default -> UNSTUBBED;
        });
        fleetMemory.put(MemFlags.STATION_MARKET, market);
        markets.put(marketId, market);
        return fleet;
    }

    @Test
    void theGuestReportsAMarketStationByTheMarketAndNeverAHiddenBase() {
        CampaignFleetAPI station = marketStation("jangala", false, new boolean[1], new AtomicInteger(),
                new AtomicInteger());
        CampaignFleetAPI base = marketStation("pirate_base", true, new boolean[1], new AtomicInteger(),
                new AtomicInteger());
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator guest = new CoopCampaignReplicator(service, activeGuestSession(), now::get);

        guest.onFleetDespawned(station, FleetDespawnReason.DESTROYED_BY_BATTLE, battle(true, false));
        guest.onFleetDespawned(base, FleetDespawnReason.DESTROYED_BY_BATTLE, battle(true, false));

        List<CoopMessages.Message> sent = deltas(service);
        assertEquals(1, sent.size());
        assertEquals("market:jangala", CoopMessages.requiredPayloadString(sent.get(0), "entityId"));
    }

    @Test
    void theHostDisruptsItsStationOnceThroughVanillasListenerAndNeverDespawnsIt() {
        boolean[] disrupted = new boolean[1];
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger despawns = new AtomicInteger();
        CampaignFleetAPI fleet = marketStation("jangala", false, disrupted, calls, despawns);
        CoopCampaignReplicator host = new CoopCampaignReplicator(new RecordingNetService(CoopConnectionRole.HOST),
                activeHostSession(), now::get);
        String first = new CoopStationKills.Kill(CoopStationKills.Target.MARKET, "jangala", "sys_core", "hegemony",
                "", 500L).encode();

        host.handle(CoopMessages.worldDelta("session-a", 1L, 0L, "market:jangala", "STATION_DESTROYED", false,
                first, "guest-player"));
        host.handle(CoopMessages.worldDelta("session-a", 2L, 0L, "market:jangala", "STATION_DESTROYED", false,
                first, "guest-player"));

        assertEquals(1, calls.get());
        assertTrue(disrupted[0]);
        assertEquals(0, despawns.get(), "a market station stays, disrupted");
        assertNull(fleet.getAbortDespawn(), "the abort flag vanilla set for its own despawn is put back");

        // A second, later kill while the station is still down does not stack another disruption.
        host.handle(CoopMessages.worldDelta("session-a", 3L, 0L, "market:jangala", "STATION_DESTROYED", false,
                new CoopStationKills.Kill(CoopStationKills.Target.MARKET, "jangala", "sys_core", "hegemony", "",
                        900L).encode(), "guest-player"));
        assertEquals(1, calls.get());
    }

    @Test
    void anUnreadableReportChangesNothing() {
        boolean[] disrupted = new boolean[1];
        AtomicInteger calls = new AtomicInteger();
        marketStation("jangala", false, disrupted, calls, new AtomicInteger());
        CoopCampaignReplicator host = new CoopCampaignReplicator(new RecordingNetService(CoopConnectionRole.HOST),
                activeHostSession(), now::get);

        host.handle(CoopMessages.worldDelta("session-a", 1L, 0L, "market:jangala", "STATION_DESTROYED", false,
                "garbage", "guest-player"));

        assertEquals(0, calls.get());
        assertFalse(disrupted[0]);
    }
}
