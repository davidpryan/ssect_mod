package coop.colony;

import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MonthlyReport;
import coop.net.CoopMessages;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static coop.testing.ProxyDefaults.defaultValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The colony edges around the shared faction: an engine-aborted construction refund paid once, the
 * guest holding custom production for the host, admin salaries in the colony split, and the
 * {@code COLONY_MGMT} share field.
 */
class CoopColonyShareEdgesTest {

    // ---- Construction refunds ------------------------------------------------------------------

    @Test
    void anEngineAbortedItemIsRefundedOnceBetweenBothGames() {
        FakeQueues engine = new FakeQueues();
        engine.queue("market_eos", new CoopConstructionRefunds.Item("orbitalworks", 25_001));
        CoopConstructionRefunds refunds = new CoopConstructionRefunds(engine);
        refunds.tick(false);

        engine.queues.get("market_eos").clear();
        long aborted = refunds.tick(false);

        assertEquals(25_001L, aborted);
        assertEquals(List.of(12_501L), engine.deducted, "the partner's half of the refund goes back");
    }

    @Test
    void anItemThatStartedBuildingIsNotAnAbort() {
        FakeQueues engine = new FakeQueues();
        engine.queue("market_eos", new CoopConstructionRefunds.Item("orbitalworks", 25_000));
        CoopConstructionRefunds refunds = new CoopConstructionRefunds(engine);
        refunds.tick(false);

        engine.queues.get("market_eos").clear();
        engine.present.add("market_eos/orbitalworks");

        assertEquals(0L, refunds.tick(false));
        assertEquals(List.of(), engine.deducted);
    }

    @Test
    void aRemovalWhileTheColonyScreenIsOpenIsThePlayersOwn() {
        FakeQueues engine = new FakeQueues();
        engine.queue("market_eos", new CoopConstructionRefunds.Item("orbitalworks", 25_000));
        CoopConstructionRefunds refunds = new CoopConstructionRefunds(engine);
        refunds.tick(false);

        engine.queues.get("market_eos").clear();
        assertEquals(0L, refunds.tick(true));
        assertEquals(0L, refunds.tick(false), "the baseline moved on while the screen was open");
        assertEquals(List.of(), engine.deducted);
    }

    @Test
    void aPartnersColonyEditIsNotAnAbort() {
        FakeQueues engine = new FakeQueues();
        engine.queue("market_eos", new CoopConstructionRefunds.Item("orbitalworks", 25_000));
        CoopConstructionRefunds refunds = new CoopConstructionRefunds(engine);
        refunds.tick(false);

        engine.queues.get("market_eos").clear();
        refunds.forget("market_eos");

        assertEquals(0L, refunds.tick(false));
    }

    @Test
    void duplicatesAreCountedAsAMultiset() {
        CoopConstructionRefunds.Item a = new CoopConstructionRefunds.Item("mining", 10);
        CoopConstructionRefunds.Item b = new CoopConstructionRefunds.Item("mining", 10);

        assertEquals(List.of(b), CoopConstructionRefunds.removed(List.of(a, b), List.of(a)));
        assertEquals(List.of(), CoopConstructionRefunds.removed(List.of(a), List.of(a, b)));
    }

    @Test
    void anUnknownIndustryStateIsNotAnAbortAndAResetOnlyTakesABaseline() {
        FakeQueues engine = new FakeQueues();
        engine.queue("market_eos", new CoopConstructionRefunds.Item("orbitalworks", 25_000));
        CoopConstructionRefunds refunds = new CoopConstructionRefunds(engine);
        refunds.tick(false);
        engine.queues.get("market_eos").clear();
        engine.throwOnLookup = true;

        assertEquals(0L, refunds.tick(false));

        engine.throwOnLookup = false;
        engine.queue("market_eos", new CoopConstructionRefunds.Item("orbitalworks", 25_000));
        refunds.tick(false);
        refunds.reset();
        engine.queues.get("market_eos").clear();
        assertEquals(0L, refunds.tick(false), "the first tick after a reset is a baseline");
    }

    // ---- Production hold -----------------------------------------------------------------------

    @Test
    void theGuestHoldsItsGatheringPointOnlyForTheMonthEnd() {
        FakeGathering engine = new FakeGathering(market("market_eos"));
        CoopProductionHold hold = new CoopProductionHold(engine, () -> true);

        hold.reportEconomyTick(3);
        assertSame(engine.point, engine.original, "a mid-month step leaves it alone");

        hold.reportEconomyTick(engine.lastIterIndex());
        assertNull(engine.point, "vanilla's custom production finds no gathering point and does nothing");
        assertSame(engine.original, hold.held());

        hold.reportEconomyMonthEnd();
        assertSame(engine.original, engine.point);
        assertNull(hold.held());
    }

    @Test
    void theHostAndARuleOffNeverHold() {
        FakeGathering engine = new FakeGathering(market("market_eos"));
        CoopProductionHold hold = new CoopProductionHold(engine, () -> false);

        hold.reportEconomyTick(engine.lastIterIndex());

        assertSame(engine.original, engine.point);
    }

    @Test
    void aHeldPointIsPutBackEvenIfTheMonthEndNeverCame() {
        FakeGathering engine = new FakeGathering(market("market_eos"));
        CoopProductionHold hold = new CoopProductionHold(engine, () -> true);
        hold.reportEconomyTick(engine.lastIterIndex());

        hold.release();
        hold.release();

        assertSame(engine.original, engine.point);
        assertEquals(2, engine.sets, "one hold, one restore");
    }

    @Test
    void aGatheringPointThePlayerPickedMeanwhileIsKept() {
        FakeGathering engine = new FakeGathering(market("market_eos"));
        CoopProductionHold hold = new CoopProductionHold(engine, () -> true);
        hold.reportEconomyTick(engine.lastIterIndex());
        MarketAPI picked = market("market_yama");
        engine.point = picked;

        hold.release();

        assertSame(picked, engine.point);
    }

    // ---- Admin salaries in the colony split ----------------------------------------------------

    @Test
    void sharedAdminSalariesCountAsColonyUpkeep() {
        MonthlyReport report = new MonthlyReport();
        MonthlyReport.FDNode eos = report.getNode(MonthlyReport.OUTPOSTS, "market_eos");
        eos.custom = playerMarket("market_eos");
        eos.income = 30_000f;
        eos.upkeep = 5_000f;
        MonthlyReport.FDNode admin = report.getNode(MonthlyReport.OUTPOSTS, MonthlyReport.ADMIN);
        admin.custom = MonthlyReport.ADMIN;
        admin.upkeep = 9_000f;
        report.computeTotals();

        assertEquals(5_000f, CoopColonyIncome.settledColonyTotals(report, false).upkeep());
        CoopColonyIncome.MonthTotals shared = CoopColonyIncome.settledColonyTotals(report, true);
        assertEquals(14_000f, shared.upkeep());
        assertEquals(16_000f, shared.net());
        assertEquals(1, shared.colonyCount(), "the salary node is not a colony");
    }

    // ---- Wire ----------------------------------------------------------------------------------

    @Test
    void aShareReportRidesColonyMgmtUnderItsOwnField() {
        String report = new CoopFactionShare.Report("S", "design", "onslaught", "p1:e:1",
                "0|custom|svd_x|a\\|b\n1|empty \"quoted\" \\ back").encode();

        CoopMessages.Message message = CoopMessages.factionShare("s1", 4L, 0L, report);

        assertEquals(CoopMessages.Type.COLONY_MGMT, message.type());
        assertEquals("share", CoopMessages.FACTION_SHARE_FIELD);
        assertEquals(report, CoopMessages.optionalPayloadString(message, CoopMessages.FACTION_SHARE_FIELD, null));
        assertNull(CoopMessages.optionalPayloadString(message, "mgmt", null), "never read as a colony edit");
    }

    // ---- Fakes ---------------------------------------------------------------------------------

    private static MarketAPI market(String id) {
        return (MarketAPI) Proxy.newProxyInstance(MarketAPI.class.getClassLoader(), new Class<?>[]{MarketAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getId" -> id;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "market:" + id;
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static MarketAPI playerMarket(String id) {
        return (MarketAPI) Proxy.newProxyInstance(MarketAPI.class.getClassLoader(), new Class<?>[]{MarketAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getId" -> id;
                    case "isPlayerOwned" -> true;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "market:" + id;
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static final class FakeQueues implements CoopConstructionRefunds.Engine {
        final Map<String, List<CoopConstructionRefunds.Item>> queues = new LinkedHashMap<>();
        final Set<String> present = new LinkedHashSet<>();
        final List<Long> deducted = new ArrayList<>();
        boolean throwOnLookup;

        void queue(String market, CoopConstructionRefunds.Item item) {
            queues.computeIfAbsent(market, k -> new ArrayList<>()).add(item);
        }

        @Override
        public Map<String, List<CoopConstructionRefunds.Item>> queues() {
            Map<String, List<CoopConstructionRefunds.Item>> out = new LinkedHashMap<>();
            queues.forEach((k, v) -> out.put(k, new ArrayList<>(v)));
            return out;
        }

        @Override
        public boolean hasIndustry(String marketId, String industryId) {
            if (throwOnLookup) {
                throw new IllegalStateException("market gone");
            }
            return present.contains(marketId + "/" + industryId);
        }

        @Override
        public long deduct(long amount) {
            deducted.add(amount);
            return amount;
        }
    }

    private static final class FakeGathering implements CoopProductionHold.Engine {
        final MarketAPI original;
        MarketAPI point;
        int sets;

        FakeGathering(MarketAPI original) {
            this.original = original;
            this.point = original;
        }

        @Override
        public MarketAPI gatheringPoint() {
            return point;
        }

        @Override
        public void setGatheringPoint(MarketAPI market) {
            sets++;
            point = market;
        }

        @Override
        public int lastIterIndex() {
            return 9;
        }
    }
}
