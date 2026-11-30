package coop.campaign;

import com.fs.starfarer.api.FactoryAPI;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignUIAPI.CoreUITradeMode;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.PlayerMarketTransaction;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SubmarketPlugin;
import com.fs.starfarer.api.campaign.SubmarketPlugin.PlayerEconomyImpactMode;
import com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.SubmarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Submarkets;
import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.testing.ProxyDefaults;
import coop.testing.RecordingNetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static coop.testing.TestSessions.activeGuestSession;
import static coop.testing.TestSessions.activeHostSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fork issue #11: a commodity trade's price effect reaches the other game, once. */
class CoopTradeImpactTest {

    @AfterEach
    void clearGlobals() {
        Global.setSector(null);
        Global.setFactory(null);
    }

    // ---- the vanilla rule --------------------------------------------------------------------

    @Test
    void channelsFollowBaseSubmarketPlugin() {
        assertEquals(CoopTradeImpact.Channel.BOTH, CoopTradeImpact.channel(PlayerEconomyImpactMode.BOTH, true));
        assertEquals(CoopTradeImpact.Channel.BOTH, CoopTradeImpact.channel(PlayerEconomyImpactMode.BOTH, false));
        assertEquals(CoopTradeImpact.Channel.PLUS,
                CoopTradeImpact.channel(PlayerEconomyImpactMode.PLAYER_SELL_ONLY, true));
        assertEquals(CoopTradeImpact.Channel.PLUS,
                CoopTradeImpact.channel(PlayerEconomyImpactMode.PLAYER_SELL_ONLY, false));
        assertEquals(CoopTradeImpact.Channel.MINUS,
                CoopTradeImpact.channel(PlayerEconomyImpactMode.PLAYER_BUY_ONLY, true));
        assertEquals(CoopTradeImpact.Channel.MINUS,
                CoopTradeImpact.channel(PlayerEconomyImpactMode.PLAYER_BUY_ONLY, false));
        assertEquals(CoopTradeImpact.Channel.MINUS, CoopTradeImpact.channel(PlayerEconomyImpactMode.NONE, true));
        assertEquals(CoopTradeImpact.Channel.PLUS, CoopTradeImpact.channel(PlayerEconomyImpactMode.NONE, false));
    }

    @Test
    void aSaleIsPositiveAPurchaseNegativeAndTheMultiplierScales() {
        assertEquals(300f, CoopTradeImpact.quantity(-300, 1f));
        assertEquals(-150f, CoopTradeImpact.quantity(300, 0.5f));
        assertEquals(0f, CoopTradeImpact.quantity(300, 0f), "vanilla skips a stack whose scaled size is not positive");
    }

    @Test
    void theSourceNamesTheWireLine() {
        assertEquals(CoopTradeImpact.source("g", 7L, true), CoopTradeImpact.source("g", 7L, true));
        assertFalse(CoopTradeImpact.source("g", 7L, true).equals(CoopTradeImpact.source("g", 8L, true)));
    }

    // ---- guest to host -----------------------------------------------------------------------

    @Test
    void aGuestSaleMovesTheHostsPriceOnceEvenWhenDeliveredTwice() {
        World world = new World(true);
        Global.setSector(world.sector);
        CoopCampaignReplicator host = new CoopCampaignReplicator(
                new RecordingNetService(CoopConnectionRole.HOST), activeHostSession(), () -> 5678L);

        CoopMessages.Message sale = CoopMessages.marketTxn("session-a", 7L, 5000L, "sindria",
                Submarkets.SUBMARKET_OPEN, "COMMODITY", "food", -3000, 0f, "guest-player");
        host.handle(sale);
        host.handle(sale);

        assertEquals(1, world.mods.size(), "one line, one trade mod: " + world.mods);
        assertEquals("addTradeModPlus:3000.0", world.mods.values().iterator().next(),
                "the open market's mode is PLAYER_SELL_ONLY, so a sale is a positive Plus mod");
    }

    @Test
    void aGuestStorageMoveDoesNotMoveThePrice() {
        World world = new World(false);
        Global.setSector(world.sector);
        CoopCampaignReplicator host = new CoopCampaignReplicator(
                new RecordingNetService(CoopConnectionRole.HOST), activeHostSession(), () -> 5678L);

        host.handle(CoopMessages.marketTxn("session-a", 7L, 5000L, "sindria",
                Submarkets.SUBMARKET_OPEN, "COMMODITY", "food", -3000, 0f, "guest-player"));

        assertTrue(world.mods.isEmpty(), "a submarket outside the economy moves no price: " + world.mods);
    }

    // ---- host to guest -----------------------------------------------------------------------

    @Test
    void theHostsOwnSaleIsSentAndTheGuestAppliesItOnce() {
        World world = new World(true);
        Global.setSector(world.sector);
        RecordingNetService hostService = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator host = new CoopCampaignReplicator(hostService, activeHostSession(), () -> 5678L);

        host.onPlayerMarketTransaction(world.sale("food", 500));

        List<CoopMessages.Message> lines = hostService.sent.stream()
                .filter(m -> m.type() == CoopMessages.Type.MARKET_TXN).toList();
        assertEquals(1, lines.size(), "one stack, one line: " + hostService.sent);
        assertEquals(-500L, CoopMessages.requiredPayloadLong(lines.get(0), "qty"));
        assertEquals("food", CoopMessages.requiredPayloadString(lines.get(0), "itemId"));
        assertTrue(world.mods.isEmpty(), "the host's own engine already moved its price itself");

        CoopCampaignReplicator guest = new CoopCampaignReplicator(
                new RecordingNetService(CoopConnectionRole.GUEST), activeGuestSession(), () -> 5678L);
        guest.handle(lines.get(0));
        guest.handle(lines.get(0));

        assertEquals(1, world.mods.size(), "applied once on the guest: " + world.mods);
        assertEquals("addTradeModPlus:500.0", world.mods.values().iterator().next());
    }

    @Test
    void theHostSendsNothingForATradeOutsideTheEconomy() {
        World world = new World(false);
        Global.setSector(world.sector);
        RecordingNetService hostService = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator host = new CoopCampaignReplicator(hostService, activeHostSession(), () -> 5678L);

        host.onPlayerMarketTransaction(world.sale("food", 500));

        assertTrue(hostService.sent.stream().noneMatch(m -> m.type() == CoopMessages.Type.MARKET_TXN),
                "storage-like submarkets have no price effect to send: " + hostService.sent);
    }

    // ---- harness -----------------------------------------------------------------------------

    /** One market, "sindria", whose open submarket does (or does not) take part in the economy. */
    private static final class World {
        final Map<String, String> mods = new HashMap<>();
        final SectorAPI sector;
        final MarketAPI market;
        final SubmarketAPI submarket;

        World(boolean participates) {
            CommodityOnMarketAPI com = fake(CommodityOnMarketAPI.class, Map.of(
                    "addTradeMod", args -> record(args, "addTradeMod"),
                    "addTradeModPlus", args -> record(args, "addTradeModPlus"),
                    "addTradeModMinus", args -> record(args, "addTradeModMinus")));
            SubmarketPlugin plugin = fake(SubmarketPlugin.class, Map.of(
                    "isParticipatesInEconomy", args -> participates,
                    "getPlayerTradeImpactMult", args -> 1f,
                    "getPlayerEconomyImpactMode", args -> PlayerEconomyImpactMode.PLAYER_SELL_ONLY));
            submarket = fake(SubmarketAPI.class, Map.of(
                    "getPlugin", args -> plugin,
                    "getSpecId", args -> Submarkets.SUBMARKET_OPEN));
            Map<String, Answer> marketAnswers = new HashMap<>();
            marketAnswers.put("getId", args -> "sindria");
            marketAnswers.put("hasSubmarket", args -> Submarkets.SUBMARKET_OPEN.equals(args[0]));
            marketAnswers.put("getSubmarket", args -> Submarkets.SUBMARKET_OPEN.equals(args[0]) ? submarket : null);
            marketAnswers.put("getCommodityData", args -> com);
            market = fake(MarketAPI.class, marketAnswers);
            EconomyAPI economy = fake(EconomyAPI.class, Map.of("getMarket", args -> market));
            sector = fake(SectorAPI.class, Map.of("getEconomy", args -> economy));
        }

        private Object record(Object[] args, String method) {
            mods.put((String) args[0], method + ":" + args[1]);
            return null;
        }

        PlayerMarketTransaction sale(String commodityId, int size) {
            Global.setFactory(fake(FactoryAPI.class, Map.of()));
            PlayerMarketTransaction transaction =
                    new PlayerMarketTransaction(market, submarket, CoreUITradeMode.OPEN);
            CargoStackAPI stack = fake(CargoStackAPI.class, Map.of(
                    "isCommodityStack", args -> true,
                    "getCommodityId", args -> commodityId,
                    "getSize", args -> (float) size));
            transaction.setSold(fake(CargoAPI.class, Map.of(
                    "getStacksCopy", args -> new ArrayList<>(List.of(stack)))));
            transaction.setCreditValue(1000f);
            return transaction;
        }
    }

    private interface Answer {
        Object answer(Object[] args);
    }

    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type, Map<String, Answer> answers) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> {
                    Object[] safeArgs = args == null ? new Object[0] : args;
                    switch (method.getName()) {
                        case "toString":
                            return "Fake" + type.getSimpleName();
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "equals":
                            return proxy == safeArgs[0];
                        default:
                            break;
                    }
                    Answer answer = answers.get(method.getName());
                    return answer == null ? ProxyDefaults.defaultValue(method.getReturnType())
                            : answer.answer(safeArgs);
                });
    }
}
