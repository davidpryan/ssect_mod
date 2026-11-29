package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.FactoryAPI;
import com.fs.starfarer.api.campaign.CampaignUIAPI.CoreUITradeMode;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlayerMarketTransaction;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.SubmarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Submarkets;
import com.fs.starfarer.api.impl.campaign.submarkets.StoragePlugin;
import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.testing.ProxyDefaults;
import coop.testing.RecordingNetService;
import coop.testing.TestSessions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.*;

/** #111: two entity-only lockers, with real capture/apply and simulated wire redelivery. */
class CoopEntityMarketStorageTest {
    private static final String ID = "corvus_abandoned_station_market";

    @AfterEach
    void clearGlobal() {
        Global.setSector(null);
        Global.setFactory(null);
    }

    @Test
    void dockGetsCanonicalSnapshotAndGuestDepositReachesHostOnceAcrossResume() {
        World host = new World(ID, 0);
        World guest = new World(ID, 0);
        RecordingNetService hostNet = new RecordingNetService(CoopConnectionRole.HOST);
        RecordingNetService guestNet = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator h = new CoopCampaignReplicator(hostNet,
                TestSessions.activeHostSession(), () -> 1000L);
        CoopCampaignReplicator g = new CoopCampaignReplicator(guestNet,
                TestSessions.activeGuestSession(), () -> 1000L);

        // The host has never docked. No economy registration, no unlock flag, no dialog.
        Global.setSector(guest.sector);
        g.onPlayerOpenedMarket(guest.market, true);
        CoopMessages.Message open = guestNet.lastOfType(CoopMessages.Type.MARKET_OPEN);
        assertNotNull(open);
        Global.setSector(host.sector);
        h.handle(open);
        CoopMessages.Message snapshot = hostNet.lastOfType(CoopMessages.Type.MARKET_SNAPSHOT);
        assertNotNull(snapshot, "an entity-only market must answer MARKET_OPEN, without a timeout");
        assertEquals(Submarkets.SUBMARKET_STORAGE,
                CoopMessages.requiredPayloadString(snapshot, "submarketId"));
        Global.setSector(guest.sector);
        g.handle(snapshot);

        // Vanilla already moved the goods locally; its sold stack is the deposit report.
        guest.cargo.supplies = 10;
        g.onPlayerMarketTransaction(guest.transaction(10, 0));
        List<CoopMessages.Message> lines = guestNet.sent.stream()
                .filter(m -> m.type() == CoopMessages.Type.MARKET_TXN).toList();
        assertEquals(1, lines.size(), "one guest storage action sends one transaction line");
        CoopMessages.Message deposit = lines.get(0);
        Global.setSector(host.sector);
        h.handle(deposit);
        h.rearmSessionBaselines();
        h.handle(deposit); // a partially written frame re-delivered on the resumed connection
        assertEquals(10, host.cargo.supplies, "redelivery cannot duplicate the deposit");
        assertEquals(1, host.cargo.adds);

        // Two deliberate, identical actions carry different sequences and both count.
        h.handle(CoopMessages.marketTxn("session-a", 900L, 1000L, ID,
                Submarkets.SUBMARKET_STORAGE, "COMMODITY", "supplies", -10, 0f, "guest-player"));
        assertEquals(20, host.cargo.supplies);

        // A host withdrawal is followed by the guest's next dock/snapshot.
        host.cargo.supplies -= 5;
        hostNet.sent.clear();
        h.handle(open);
        Global.setSector(guest.sector);
        g.handle(hostNet.lastOfType(CoopMessages.Type.MARKET_SNAPSHOT));
        assertEquals(15, guest.cargo.supplies);
        assertEquals(1, guestNet.sent.stream()
                .filter(m -> m.type() == CoopMessages.Type.MARKET_TXN).count(),
                "applying the host snapshot must not echo a second guest transaction");
    }

    @Test
    void guestWithdrawalAndItsRedeliveryRemoveCargoOnlyOnce() {
        World host = new World(ID, 20);
        World guest = new World(ID, 15);
        RecordingNetService net = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator g = new CoopCampaignReplicator(net,
                TestSessions.activeGuestSession(), () -> 1000L);
        Global.setSector(guest.sector);
        g.onPlayerMarketTransaction(guest.transaction(0, 5));
        CoopMessages.Message withdrawal = net.lastOfType(CoopMessages.Type.MARKET_TXN);
        assertNotNull(withdrawal);
        Global.setSector(host.sector);
        CoopCampaignReplicator h = hostReplicator();
        h.handle(withdrawal);
        h.handle(withdrawal);
        assertEquals(15, host.cargo.supplies);
        assertEquals(1, host.cargo.removes);
    }

    @Test
    void oldGuestLockerTakesHostQuantityRatherThanInventingAnAutomaticMerge() {
        World guest = new World(ID, 25);
        Global.setSector(guest.sector);
        new CoopCampaignReplicator(new RecordingNetService(CoopConnectionRole.GUEST),
                TestSessions.activeGuestSession(), () -> 1000L)
                .handle(CoopMessages.marketSnapshot("session-a", 8L, 1000L, ID,
                        Submarkets.SUBMARKET_STORAGE, 1,
                        CoopMarketSync.encodeStock(List.of(new CoopMarketSync.StockItem(
                                CoopMarketSync.ItemKind.COMMODITY, "supplies", 7, 0f)))));
        assertEquals(7, guest.cargo.supplies,
                "host stays canonical; old guest-only items must be recovered before connecting");
    }

    @Test
    void remoteUnlockReachesEntityPluginEvenWithoutAnEconomyOrOpenDialog() {
        World host = new World(ID, 0);
        host.economy = null;
        host.plugin.setPlayerPaidToUnlock(false);
        Global.setSector(host.sector);
        new CoopStorageUnlockSync(CoopStorageUnlockSync.liveEngine()).applyRemote(ID);
        assertTrue(CoopStorageUnlock.pluginPaid(host.market));
        assertTrue(CoopStorageUnlock.flagSet(host.sector, ID));
    }

    @Test
    void economyWinsAndEntityLookupMatchesMarketIdRatherThanEntityId() {
        World w = new World(ID, 0);
        Global.setSector(w.sector);
        CoopStorageUnlockSync.Engine lookup = CoopStorageUnlockSync.liveEngine();
        assertSame(w.market, lookup.findMarket(ID));
        assertNull(lookup.findMarket("corvus_abandoned_station"));
        assertNull(lookup.findMarket("unknown"));
        assertNull(lookup.findMarket(null));
        assertNull(lookup.findMarket(""));
        MarketAPI registered = proxy(MarketAPI.class, (n, a) -> n.equals("getId") ? ID : null);
        w.economy = proxy(EconomyAPI.class, (n, a) -> n.equals("getMarket") ? registered : null);
        assertSame(registered, lookup.findMarket(ID));
    }

    @Test
    void unknownHostMarketDoesNotMutateAnotherEntityLocker() {
        World w = new World(ID, 20);
        Global.setSector(w.sector);
        hostReplicator().handle(CoopMessages.marketTxn("session-a", 8L, 1000L, "unknown",
                Submarkets.SUBMARKET_STORAGE, "COMMODITY", "supplies", -10, 0f, "guest-player"));
        assertEquals(20, w.cargo.supplies);
        assertEquals(0, w.cargo.adds);
    }

    @Test
    void removedOrRebuiltEntityMarketsAreResolvedAfresh() {
        World w = new World(ID, 0);
        Global.setSector(w.sector);
        CoopStorageUnlockSync.Engine lookup = CoopStorageUnlockSync.liveEngine();
        assertSame(w.market, lookup.findMarket(ID));
        w.entities.clear();
        assertNull(lookup.findMarket(ID), "a removed station must not leave a cached locker");
        World rebuilt = new World(ID, 9);
        w.entities.addAll(rebuilt.entities);
        assertSame(rebuilt.market, lookup.findMarket(ID));
    }

    private static CoopCampaignReplicator hostReplicator() {
        return new CoopCampaignReplicator(new RecordingNetService(CoopConnectionRole.HOST),
                TestSessions.activeHostSession(), () -> 1000L);
    }

    private static final class World {
        final Map<String, Object> data = new HashMap<>();
        final StoragePlugin plugin = new StoragePlugin();
        final Hold cargo;
        final MarketAPI market;
        final SectorAPI sector;
        final List<SectorEntityToken> entities = new ArrayList<>();
        EconomyAPI economy = proxy(EconomyAPI.class, (n, a) -> null);

        World(String id, int supplies) {
            cargo = new Hold(supplies);
            plugin.setPlayerPaidToUnlock(true); // vanilla's abandoned-station helper
            SubmarketAPI storage = proxy(SubmarketAPI.class, (n, a) -> switch (n) {
                case "getSpecId" -> Submarkets.SUBMARKET_STORAGE;
                case "getCargo" -> cargo.api;
                case "getCargoNullOk" -> null; // the host has never opened this locker
                case "getPlugin" -> plugin;
                default -> null;
            });
            market = proxy(MarketAPI.class, (n, a) -> switch (n) {
                case "getId" -> id;
                case "hasSubmarket" -> Submarkets.SUBMARKET_STORAGE.equals(a[0]);
                case "getSubmarket" -> Submarkets.SUBMARKET_STORAGE.equals(a[0]) ? storage : null;
                default -> null;
            });
            SectorEntityToken station = proxy(SectorEntityToken.class, (n, a) -> switch (n) {
                case "getId" -> "corvus_abandoned_station";
                case "getMarket" -> market;
                default -> null;
            });
            entities.add(station);
            LocationAPI corvus = proxy(LocationAPI.class,
                    (n, a) -> n.equals("getAllEntities") ? entities : null);
            // First location is empty hyperspace; lookup must inspect the later system too.
            LocationAPI hyperspace = proxy(LocationAPI.class,
                    (n, a) -> n.equals("getAllEntities") ? List.of() : null);
            sector = proxy(SectorAPI.class, (n, a) -> switch (n) {
                case "getEconomy" -> economy;
                case "getAllLocations" -> List.of(hyperspace, corvus);
                case "getPersistentData" -> data;
                default -> null;
            });
        }

        PlayerMarketTransaction transaction(int deposited, int withdrawn) {
            Global.setFactory(proxy(FactoryAPI.class,
                    (n, a) -> n.equals("createCargo") ? new Hold(0).api : null));
            PlayerMarketTransaction txn = new PlayerMarketTransaction(market,
                    market.getSubmarket(Submarkets.SUBMARKET_STORAGE), CoreUITradeMode.OPEN);
            txn.setSold(new Hold(deposited).api);
            txn.setBought(new Hold(withdrawn).api);
            return txn;
        }
    }

    private static final class Hold {
        int supplies;
        int adds;
        int removes;
        final CargoAPI api;

        Hold(int initial) {
            supplies = initial;
            api = proxy(CargoAPI.class, (n, a) -> switch (n) {
                case "getStacksCopy" -> supplies == 0 ? List.of() : List.of(stack(supplies));
                case "getCommodityQuantity" -> (float) supplies;
                case "addCommodity" -> {
                    supplies += ((Number) a[1]).intValue();
                    adds++;
                    yield null;
                }
                case "removeCommodity" -> {
                    supplies -= ((Number) a[1]).intValue();
                    removes++;
                    yield null;
                }
                default -> null;
            });
        }
    }

    private static CargoStackAPI stack(int quantity) {
        return proxy(CargoStackAPI.class, (n, a) -> switch (n) {
            case "isCommodityStack" -> true;
            case "getCommodityId" -> "supplies";
            case "getSize" -> (float) quantity;
            default -> null;
        });
    }

    private static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> fn) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (p, m, a) -> {
                    if (m.getName().equals("equals")) return p == a[0];
                    if (m.getName().equals("hashCode")) return System.identityHashCode(p);
                    Object result = fn.apply(m.getName(), a);
                    return result == null ? ProxyDefaults.defaultValue(m.getReturnType()) : result;
                }));
    }
}
