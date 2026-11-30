package coop.campaign;

import com.fs.starfarer.api.campaign.CampaignClockAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignTerrainAPI;
import com.fs.starfarer.api.campaign.CustomCampaignEntityAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import coop.testing.ApiProxies;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static coop.testing.ProxyDefaults.defaultValue;

/**
 * A two-location sector (one star system, hyperspace) for the exploration watchers in
 * {@link CoopCampaignReplicator#tickWorldDeltas()}: custom entities and terrain with real memory,
 * and the player fleet standing in whichever location the test picks. Everything the other polls
 * on that tick ask for answers empty.
 */
final class FakeExploreWorld {

    /** One custom entity or terrain. {@code extra} answers any method the base proxy leaves open. */
    static final class Thing {
        final String id;
        final String type;
        final Map<String, Object> memory = new HashMap<>();
        final Set<String> tags = new HashSet<>();
        final MemoryAPI memoryProxy = ApiProxies.memory(memory);
        Function<java.lang.reflect.Method, Object> extra = m -> NO_ANSWER;
        Object plugin;
        boolean terrain;
        FakeLocation location;
        Object proxy;

        Thing(String id, String type) {
            this.id = id;
            this.type = type;
        }

        SectorEntityToken token() {
            return (SectorEntityToken) proxy;
        }
    }

    static final Object NO_ANSWER = new Object();

    final class FakeLocation {
        final String id;
        final boolean hyperspace;
        final List<Thing> things = new ArrayList<>();
        final LocationAPI proxy;

        FakeLocation(String id, boolean hyperspace) {
            this.id = id;
            this.hyperspace = hyperspace;
            this.proxy = (LocationAPI) Proxy.newProxyInstance(LocationAPI.class.getClassLoader(),
                    new Class<?>[]{LocationAPI.class}, (p, m, a) -> switch (m.getName()) {
                        case "getId" -> id;
                        case "isHyperspace" -> hyperspace;
                        case "getAllEntities" -> tokens(t -> true);
                        case "getCustomEntities" -> tokens(t -> !t.terrain);
                        case "getTerrainCopy" -> tokens(t -> t.terrain);
                        case "getEntitiesWithTag" -> tokens(t -> t.tags.contains((String) a[0]));
                        case "getPlanets", "getFleets", "getJumpPoints" -> new ArrayList<>();
                        case "removeEntity" -> {
                            things.removeIf(t -> t.proxy == a[0]);
                            yield null;
                        }
                        case "toString" -> "Location[" + id + "]";
                        case "hashCode" -> System.identityHashCode(p);
                        case "equals" -> p == a[0];
                        default -> defaultValue(m.getReturnType());
                    });
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private List tokens(java.util.function.Predicate<Thing> filter) {
            List out = new ArrayList();
            for (Thing t : things) {
                if (filter.test(t)) {
                    out.add(t.proxy);
                }
            }
            return out;
        }
    }

    final FakeLocation system = new FakeLocation("sys-1", false);
    final FakeLocation hyperspace = new FakeLocation("hyperspace", true);
    final Map<String, Object> sectorMemory = new LinkedHashMap<>();
    private FakeLocation playerAt = system;
    private SectorAPI sector;

    void putPlayerIn(FakeLocation location) {
        playerAt = location;
    }

    Thing addCustom(FakeLocation where, String id, String type) {
        return add(where, new Thing(id, type), false, CustomCampaignEntityAPI.class);
    }

    Thing addTerrain(FakeLocation where, String id, Object plugin) {
        Thing thing = new Thing(id, "terrain");
        thing.plugin = plugin;
        return add(where, thing, true, CampaignTerrainAPI.class);
    }

    private Thing add(FakeLocation where, Thing thing, boolean terrain, Class<?> type) {
        thing.terrain = terrain;
        thing.location = where;
        InvocationHandler handler = (p, m, a) -> {
            Object answer = thing.extra.apply(m);
            if (answer != NO_ANSWER) {
                return answer;
            }
            return switch (m.getName()) {
                case "getId" -> thing.id;
                case "getCustomEntityType" -> terrain ? null : thing.type;
                case "getMemoryWithoutUpdate", "getMemory" -> thing.memoryProxy;
                case "hasTag" -> thing.tags.contains((String) a[0]);
                case "getContainingLocation" -> thing.location.proxy;
                case "getPlugin", "getCustomPlugin" -> thing.plugin;
                case "isAlive" -> true;
                case "toString" -> "Thing[" + thing.id + "]";
                case "hashCode" -> System.identityHashCode(p);
                case "equals" -> p == a[0];
                default -> defaultValue(m.getReturnType());
            };
        };
        thing.proxy = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
        where.things.add(thing);
        return thing;
    }

    Thing find(FakeLocation where, String id) {
        for (Thing t : where.things) {
            if (t.id.equals(id)) {
                return t;
            }
        }
        return null;
    }

    SectorAPI sector() {
        if (sector != null) {
            return sector;
        }
        CampaignFleetAPI fleet = (CampaignFleetAPI) Proxy.newProxyInstance(
                CampaignFleetAPI.class.getClassLoader(), new Class<?>[]{CampaignFleetAPI.class},
                (p, m, a) -> switch (m.getName()) {
                    case "getContainingLocation" -> playerAt.proxy;
                    case "toString" -> "PlayerFleet";
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        EconomyAPI economy = (EconomyAPI) Proxy.newProxyInstance(EconomyAPI.class.getClassLoader(),
                new Class<?>[]{EconomyAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getMarketsCopy" -> new ArrayList<>();
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        CampaignClockAPI clock = (CampaignClockAPI) Proxy.newProxyInstance(
                CampaignClockAPI.class.getClassLoader(), new Class<?>[]{CampaignClockAPI.class},
                (p, m, a) -> switch (m.getName()) {
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        MemoryAPI memory = ApiProxies.memory(sectorMemory);
        Object listeners = ApiProxies.listenerManager(new ArrayList<>());
        sector = (SectorAPI) Proxy.newProxyInstance(SectorAPI.class.getClassLoader(),
                new Class<?>[]{SectorAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getAllLocations" -> new ArrayList<>(List.of(system.proxy, hyperspace.proxy));
                    case "getHyperspace" -> hyperspace.proxy;
                    case "getPlayerFleet" -> fleet;
                    case "getMemoryWithoutUpdate", "getMemory" -> memory;
                    case "getListenerManager" -> listeners;
                    case "getEconomy" -> economy;
                    case "getClock" -> clock;
                    case "getEntityById" -> byId((String) a[0]);
                    case "toString" -> "Sector";
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        return sector;
    }

    private Object byId(String id) {
        for (FakeLocation location : List.of(system, hyperspace)) {
            Thing thing = find(location, id);
            if (thing != null) {
                return thing.proxy;
            }
        }
        return null;
    }
}
