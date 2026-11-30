package coop.campaign;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.combat.MutableStat.StatMod;
import com.fs.starfarer.api.combat.MutableStatWithTempMods;
import com.fs.starfarer.api.impl.campaign.econ.ShippingDisruption;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;

import coop.util.CoopLog;

/**
 * Fork issue #81: the host's shipping disruption from lost trade fleets, on the guest's markets.
 *
 * <p>Vanilla puts it there from {@code EconomyFleetRouteManager} when a trade fleet is lost: the
 * {@code shipping_disruption} condition (its lost-shipping total takes accessibility off the market,
 * {@code ShippingDisruption.apply}) and {@code sh_loss*} temporary flat mods on commodity
 * availability ("Recent incoming shipment lost"). The guest's game runs no
 * {@code EconomyFleetRouteManager} (it is a suppressed spawner), so none of it happened there.
 *
 * <p>The host reads, per market, the condition's lost-shipping total, its time left and the
 * {@code sh_loss*} sum per commodity ({@link #capture}); the set rides {@code EXPEDITION_WARNING}
 * under {@code shipping}, sent when it changes. The guest makes its markets match ({@link #apply}):
 * one lost-shipping mod for the host's total, the host's time left, one {@link #COMMODITY_SOURCE}
 * mod per commodity, and none of it on a market the host's set no longer names.
 *
 * <p>The time left is sent but is not part of the change test ({@link #setHash}, {@link #same}): it
 * counts down every day on both games by itself, and comparing it would send a set every day.
 */
public final class CoopShippingDisruption {

    /** The availability mod the guest writes; vanilla's prefix, so vanilla's tooltip lists it. */
    static final String COMMODITY_SOURCE = "sh_loss_coop";
    /** The lost-shipping mod the guest writes. */
    static final String LOST_SOURCE = "coop_sh_lost";
    /** Vanilla's duration for both, used for the guest's copies (the host's set refreshes them). */
    static final float DURATION_DAYS = 90f;
    private static final float LOST_EPSILON = 0.01f;

    /**
     * One market's disruption.
     *
     * @param lostUnits    the condition's lost-shipping total (0 when only commodities are short)
     * @param daysLeft     the condition's disruption time left
     * @param commodityLoss commodity id to the size of its {@code sh_loss*} availability penalty
     */
    public record Entry(String marketId, float lostUnits, float daysLeft, Map<String, Integer> commodityLoss) {
        public Entry {
            Objects.requireNonNull(marketId, "marketId");
            commodityLoss = commodityLoss == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(commodityLoss));
        }

        boolean empty() {
            return lostUnits <= LOST_EPSILON && commodityLoss.isEmpty();
        }
    }

    /** What the guest's reconcile reads and writes. */
    public interface World {
        /** Market ids where this game shows any shipping disruption now. */
        List<String> disruptedMarketIds();

        /** This game's disruption at a market, or null when there is none or no such market. */
        Entry read(String marketId);

        /** Makes the market show exactly this; false when there is no such market. */
        boolean write(Entry entry);

        /** Takes every trace of a disruption off the market. */
        void clear(String marketId);
    }

    private CoopShippingDisruption() {
    }

    // ---------------------------------------------------------------- codec

    /** One line per market: {@code id|lost|daysLeft|commodity|amount|...}. */
    public static String encodeSet(List<Entry> entries) {
        StringBuilder out = new StringBuilder();
        for (Entry entry : sorted(entries)) {
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(CoopDelimited.field(entry.marketId())).append('|').append(entry.lostUnits())
                    .append('|').append(entry.daysLeft());
            for (Map.Entry<String, Integer> loss : entry.commodityLoss().entrySet()) {
                out.append('|').append(CoopDelimited.field(loss.getKey())).append('|').append(loss.getValue());
            }
        }
        return out.toString();
    }

    /** The reverse of {@link #encodeSet}. Throws {@link IllegalArgumentException} on a bad line. */
    public static List<Entry> decodeSet(String text) {
        List<Entry> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        for (String line : text.split("\n")) {
            if (line.isEmpty()) {
                continue;
            }
            List<String> fields = CoopDelimited.split(line);
            if (fields.size() < 3 || fields.size() % 2 == 0) {
                throw new IllegalArgumentException("Bad shipping disruption line: " + line);
            }
            try {
                Map<String, Integer> losses = new TreeMap<>();
                for (int i = 3; i < fields.size(); i += 2) {
                    losses.put(fields.get(i), Integer.parseInt(fields.get(i + 1).trim()));
                }
                out.add(new Entry(fields.get(0), Float.parseFloat(fields.get(1).trim()),
                        Float.parseFloat(fields.get(2).trim()), losses));
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Bad shipping disruption number: " + line, ex);
            }
        }
        return out;
    }

    /** The change test: markets, lost totals and commodity losses, without the time left. */
    public static String setHash(List<Entry> entries) {
        StringBuilder out = new StringBuilder();
        for (Entry entry : sorted(entries)) {
            out.append(entry.marketId()).append('=').append(Math.round(entry.lostUnits() * 100f))
                    .append(entry.commodityLoss()).append(';');
        }
        return Integer.toHexString(out.toString().hashCode()) + ":" + out.length();
    }

    private static List<Entry> sorted(List<Entry> entries) {
        List<Entry> out = new ArrayList<>(entries == null ? List.of() : entries);
        out.removeIf(Objects::isNull);
        out.sort((a, b) -> a.marketId().compareTo(b.marketId()));
        return out;
    }

    /** Whether the local copy already shows what the host has (time left aside). */
    static boolean same(Entry local, Entry wanted) {
        if (local == null) {
            return wanted.empty();
        }
        return Math.abs(local.lostUnits() - wanted.lostUnits()) <= LOST_EPSILON
                && local.commodityLoss().equals(wanted.commodityLoss());
    }

    // ---------------------------------------------------------------- guest reconcile

    /** Guest: makes this game's markets show the host's set. Returns the number of changes. */
    public static int apply(World world, List<Entry> desired) {
        if (world == null || desired == null) {
            return 0;
        }
        int steps = 0;
        Map<String, Entry> wanted = new LinkedHashMap<>();
        for (Entry entry : desired) {
            if (entry != null && !entry.empty()) {
                wanted.put(entry.marketId(), entry);
            }
        }
        for (Entry entry : wanted.values()) {
            if (!same(world.read(entry.marketId()), entry) && world.write(entry)) {
                steps++;
            }
        }
        for (String marketId : new ArrayList<>(world.disruptedMarketIds())) {
            if (!wanted.containsKey(marketId)) {
                world.clear(marketId);
                steps++;
            }
        }
        return steps;
    }

    // ---------------------------------------------------------------- the engine

    /** Host: every economy market's disruption now, or null when the economy cannot be read. */
    public static List<Entry> capture(EconomyAPI economy) {
        if (economy == null) {
            return null;
        }
        try {
            SectorWorld world = new SectorWorld(economy);
            List<Entry> out = new ArrayList<>();
            for (String id : world.disruptedMarketIds()) {
                Entry entry = world.read(id);
                if (entry != null && !entry.empty()) {
                    out.add(entry);
                }
            }
            return out;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopShippingDisruption.class, "Coop could not read shipping disruption", ex);
            return null;
        }
    }

    /** {@link World} over a live economy. */
    public static final class SectorWorld implements World {
        private static MethodHandle lostGetter;
        private static boolean resolved;

        private final EconomyAPI economy;

        public SectorWorld(EconomyAPI economy) {
            this.economy = economy;
        }

        @Override
        public List<String> disruptedMarketIds() {
            List<String> out = new ArrayList<>();
            List<MarketAPI> markets = economy == null ? null : economy.getMarketsCopy();
            if (markets == null) {
                return out;
            }
            for (MarketAPI market : markets) {
                if (market != null && market.getId() != null && !market.isHidden()
                        && (market.getCondition(Conditions.SHIPPING_DISRUPTION) != null
                        || !commodityLoss(market).isEmpty())) {
                    out.add(market.getId());
                }
            }
            return out;
        }

        @Override
        public Entry read(String marketId) {
            MarketAPI market = economy == null ? null : economy.getMarket(marketId);
            if (market == null) {
                return null;
            }
            float lost = 0f;
            float daysLeft = 0f;
            ShippingDisruption plugin = plugin(market);
            if (plugin != null) {
                MutableStatWithTempMods stat = lostStat(plugin);
                lost = stat == null ? 0f : stat.getModifiedValue();
                daysLeft = plugin.getDisruptionTimeLeft();
            }
            Map<String, Integer> losses = commodityLoss(market);
            if (plugin == null && losses.isEmpty()) {
                return null;
            }
            return new Entry(marketId, lost, daysLeft, losses);
        }

        @Override
        public boolean write(Entry entry) {
            MarketAPI market = economy == null ? null : economy.getMarket(entry.marketId());
            if (market == null) {
                return false;
            }
            if (entry.lostUnits() > LOST_EPSILON || entry.daysLeft() > 0f) {
                ShippingDisruption plugin = ShippingDisruption.getDisruption(market);
                MutableStatWithTempMods stat = lostStat(plugin);
                if (stat != null) {
                    for (String source : new ArrayList<>(stat.getMods().keySet())) {
                        stat.removeTemporaryMod(source);
                    }
                    if (entry.lostUnits() > LOST_EPSILON) {
                        stat.addTemporaryModFlat(DURATION_DAYS, LOST_SOURCE, entry.lostUnits());
                    }
                }
                plugin.setDisruptionTimeLeft(Math.max(entry.daysLeft(), 0f));
                plugin.unapply(plugin.getModId());
                plugin.apply(plugin.getModId());
            }
            writeCommodityLoss(market, entry.commodityLoss());
            return true;
        }

        @Override
        public void clear(String marketId) {
            MarketAPI market = economy == null ? null : economy.getMarket(marketId);
            if (market == null) {
                return;
            }
            writeCommodityLoss(market, Map.of());
            MarketConditionAPI condition = market.getCondition(Conditions.SHIPPING_DISRUPTION);
            if (condition != null) {
                if (condition.getPlugin() instanceof ShippingDisruption plugin) {
                    plugin.unapply(plugin.getModId());
                }
                market.removeSpecificCondition(condition.getIdForPluginModifications());
            }
        }

        private static ShippingDisruption plugin(MarketAPI market) {
            MarketConditionAPI condition = market.getCondition(Conditions.SHIPPING_DISRUPTION);
            return condition != null && condition.getPlugin() instanceof ShippingDisruption plugin ? plugin : null;
        }

        /** Commodity id to the size of its {@code sh_loss*} penalty, zero ones left out. */
        static Map<String, Integer> commodityLoss(MarketAPI market) {
            Map<String, Integer> out = new TreeMap<>();
            List<CommodityOnMarketAPI> commodities = market.getCommoditiesCopy();
            if (commodities == null) {
                return out;
            }
            for (CommodityOnMarketAPI com : commodities) {
                if (com == null || com.getId() == null || com.getAvailableStat() == null) {
                    continue;
                }
                float sum = 0f;
                for (Map.Entry<String, StatMod> mod : com.getAvailableStat().getFlatMods().entrySet()) {
                    if (mod.getKey() != null && mod.getKey().startsWith(ShippingDisruption.COMMODITY_LOSS_PREFIX)
                            && mod.getValue() != null) {
                        sum += mod.getValue().value;
                    }
                }
                int size = Math.round(Math.abs(sum));
                if (size != 0) {
                    out.put(com.getId(), size);
                }
            }
            return out;
        }

        static void writeCommodityLoss(MarketAPI market, Map<String, Integer> wanted) {
            List<CommodityOnMarketAPI> commodities = market.getCommoditiesCopy();
            if (commodities == null) {
                return;
            }
            for (CommodityOnMarketAPI com : commodities) {
                if (com == null || com.getId() == null || com.getAvailableStat() == null) {
                    continue;
                }
                MutableStatWithTempMods stat = com.getAvailableStat();
                for (String key : new ArrayList<>(stat.getFlatMods().keySet())) {
                    if (key != null && key.startsWith(ShippingDisruption.COMMODITY_LOSS_PREFIX)) {
                        stat.removeTemporaryMod(key);
                        stat.unmodifyFlat(key);
                    }
                }
                Integer size = wanted.get(com.getId());
                if (size != null && size > 0) {
                    stat.addTemporaryModFlat(DURATION_DAYS, COMMODITY_SOURCE, "Recent incoming shipment lost", -size);
                }
            }
        }

        static MutableStatWithTempMods lostStat(ShippingDisruption plugin) {
            if (!resolved) {
                resolved = true;
                try {
                    lostGetter = MethodHandles.privateLookupIn(ShippingDisruption.class, MethodHandles.lookup())
                            .findGetter(ShippingDisruption.class, "shippingLost", MutableStatWithTempMods.class);
                } catch (Throwable t) {
                    lostGetter = null;
                    CoopLog.warn(CoopShippingDisruption.class, "Shipping disruption totals cannot be read on this game", t);
                }
            }
            if (lostGetter == null || plugin == null) {
                return null;
            }
            try {
                return (MutableStatWithTempMods) lostGetter.invoke(plugin);
            } catch (Throwable t) {
                return null;
            }
        }
    }
}
