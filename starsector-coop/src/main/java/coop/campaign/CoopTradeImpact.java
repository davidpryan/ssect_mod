package coop.campaign;

import com.fs.starfarer.api.campaign.SubmarketPlugin;
import com.fs.starfarer.api.campaign.SubmarketPlugin.PlayerEconomyImpactMode;
import com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.SubmarketAPI;
import com.fs.starfarer.api.impl.campaign.submarkets.BaseSubmarketPlugin;

import coop.util.CoopLog;

/**
 * Issue #11 (fork): a commodity trade's effect on the market's price, replayed on the other game.
 *
 * <p>Vanilla keeps a trade's price effect on the market's commodity, not in the shop's cargo:
 * {@code BaseSubmarketPlugin.reportPlayerMarketTransaction} adds a trade mod to
 * {@code CommodityOnMarketAPI} for every commodity stack sold or bought, for
 * {@code TRADE_IMPACT_DAYS}, through the channel the submarket's {@link PlayerEconomyImpactMode}
 * picks. {@code MARKET_SNAPSHOT} copies cargo only, and {@code MARKET_TXN} used to move cargo only,
 * so a sale lowered the price on the seller's game alone. This class is that vanilla rule, applied
 * to a line the partner reported.
 *
 * <p><b>Apply-once.</b> The mod's source is derived from the wire line ({@link #source}), and
 * {@code MutableStatWithTempMods} replaces a mod under a source it already holds, so a line that is
 * delivered twice moves the price once.
 *
 * <p>What stays with the trader, by design: the player's own "recently sold here" penalty and the
 * smuggling suspicion ({@code PlayerTradeDataForSubmarket}), which belong to the player who traded.
 */
public final class CoopTradeImpact {

    /** Which of the commodity's three trade-mod stats vanilla writes. */
    public enum Channel {
        /** {@code addTradeMod}: both directions move the price. */
        BOTH,
        /** {@code addTradeModPlus}: only an increase in availability counts. */
        PLUS,
        /** {@code addTradeModMinus}: only a decrease in availability counts. */
        MINUS
    }

    /** Vanilla's value, used when the static cannot be read. */
    static final float DEFAULT_DAYS = 120f;

    private static final String SOURCE_PREFIX = "coop_trade_";

    private CoopTradeImpact() {
    }

    /**
     * Vanilla's channel for one stack ({@code BaseSubmarketPlugin.java:186-226}).
     *
     * @param sold true when the player sold to the market, false when the player bought from it
     */
    public static Channel channel(PlayerEconomyImpactMode mode, boolean sold) {
        PlayerEconomyImpactMode m = mode == null ? PlayerEconomyImpactMode.NONE : mode;
        if (m == PlayerEconomyImpactMode.BOTH) {
            return Channel.BOTH;
        }
        if (sold) {
            return m == PlayerEconomyImpactMode.PLAYER_SELL_ONLY ? Channel.PLUS : Channel.MINUS;
        }
        return m == PlayerEconomyImpactMode.PLAYER_BUY_ONLY ? Channel.MINUS : Channel.PLUS;
    }

    /**
     * The quantity vanilla passes to the trade mod: the stack size times the plugin's impact
     * multiplier, positive for a sale and negative for a purchase. Zero when there is nothing to add
     * (vanilla skips a stack whose scaled size is not positive).
     *
     * @param marketTxnQty the {@code MARKET_TXN} sign convention: {@code > 0} bought from the market,
     *                     {@code < 0} sold to it
     */
    public static float quantity(int marketTxnQty, float impactMult) {
        float scaled = Math.abs(marketTxnQty) * impactMult;
        if (!(scaled > 0f)) {
            return 0f;
        }
        return marketTxnQty < 0 ? scaled : -scaled;
    }

    /** A stable mod source for one wire line, so a repeat delivery replaces rather than stacks. */
    public static String source(String senderId, long seq, boolean sold) {
        return SOURCE_PREFIX + (sold ? "sell_" : "buy_") + (senderId == null ? "" : senderId) + "_" + seq;
    }

    /**
     * Adds the price effect of one reported commodity line to this game's copy of the market.
     * Nothing for a submarket that does not take part in the economy (storage, local resources),
     * exactly as vanilla. Never throws.
     *
     * @return true when a trade mod was written
     */
    public static boolean apply(MarketAPI market, String submarketId, String commodityId,
                                int marketTxnQty, String source) {
        if (market == null || submarketId == null || commodityId == null || marketTxnQty == 0) {
            return false;
        }
        try {
            SubmarketAPI submarket = market.getSubmarket(submarketId);
            SubmarketPlugin plugin = submarket == null ? null : submarket.getPlugin();
            if (plugin == null || !plugin.isParticipatesInEconomy()) {
                return false;
            }
            float qty = quantity(marketTxnQty, plugin.getPlayerTradeImpactMult());
            if (qty == 0f) {
                return false;
            }
            CommodityOnMarketAPI com = market.getCommodityData(commodityId);
            if (com == null) {
                return false;
            }
            float days = days();
            switch (channel(plugin.getPlayerEconomyImpactMode(), marketTxnQty < 0)) {
                case BOTH -> com.addTradeMod(source, qty, days);
                case PLUS -> com.addTradeModPlus(source, qty, days);
                case MINUS -> com.addTradeModMinus(source, qty, days);
            }
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopTradeImpact.class, "Coop could not add the partner's trade impact at market="
                    + safeId(market) + " submarket=" + submarketId + " commodity=" + commodityId, ex);
            return false;
        }
    }

    /** Whether a submarket's trades move the market's prices at all, read on the sending side. */
    public static boolean participates(SubmarketAPI submarket) {
        try {
            SubmarketPlugin plugin = submarket == null ? null : submarket.getPlugin();
            return plugin != null && plugin.isParticipatesInEconomy();
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    private static float days() {
        try {
            float days = BaseSubmarketPlugin.TRADE_IMPACT_DAYS;
            return days > 0f ? days : DEFAULT_DAYS;
        } catch (RuntimeException | LinkageError ex) {
            return DEFAULT_DAYS;
        }
    }

    private static String safeId(MarketAPI market) {
        try {
            return market.getId();
        } catch (RuntimeException | LinkageError ex) {
            return "?";
        }
    }
}
