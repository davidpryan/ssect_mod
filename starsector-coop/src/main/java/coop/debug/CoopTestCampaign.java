package coop.debug;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlayerMarketTransaction;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.SubmarketPlugin;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.SubmarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Commodities;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.Submarkets;
import coop.campaign.CoopCampaignReplicator;
import coop.fleet.CoopLocations;
import coop.net.CoopConnectionRole;
import coop.net.CoopNetPump;
import coop.util.CoopLog;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/**
 * The test runner's trade check ({@code coopbot drive}, step trade): dock at a market and make one
 * small trade there, with no click. Allowed only with {@code -Dcoop.debug.bridge.verbs=test,campaign}
 * ({@link CoopBridgeAccess#CAMPAIGN_VERBS}).
 *
 * <table>
 *   <tr><th>verb</th><th>args</th><th>what</th></tr>
 *   <tr><td>dock</td><td>{marketId?, jump?}</td><td>puts this game's own fleet beside a market's planet or
 *       station and opens its dock dialog, as arriving there does. With no id, the nearest market in
 *       this location that trades with the player; with {@code jump}, one in another location is
 *       reached by vanilla's own jump first (answers {@code jumping}; ask again once it lands)</td></tr>
 *   <tr><td>trade</td><td>{quantity, commodity?, submarket?}</td><td>at the docked market: buys
 *       {@code quantity} (positive) or sells it (negative) on the open market, moving the goods and the
 *       credits and reporting the transaction to every campaign listener, the co-op one included</td></tr>
 * </table>
 *
 * <p>The trade is a stand-in for the trade screen, like the harness's other writes: it calls the
 * engine's own transaction report, so the co-op market sync and the shared treasury see exactly what
 * they see after a real one, but it does not prove the screen itself is wired. Its price is the
 * market's player price with the shop's tariff on top (buying) or taken off (selling), which is close
 * to the screen's figure, not a copy of it. Each one leaves a WARN {@code Coop harness trade} line.
 */
public final class CoopTestCampaign {

    /** Largest scripted trade, in units. */
    static final int MAX_TRADE = 100;
    /** How far outside the planet or station's radius {@code dock} parks the fleet. */
    static final float DOCK_MARGIN = 150f;
    /** What a trade with no commodity named picks, in this order: the first the shop (or hold) has. */
    static final List<String> TRADE_COMMODITIES = List.of(Commodities.SUPPLIES, Commodities.FUEL, Commodities.FOOD);
    /** The shops a scripted trade may use: the ones the co-op market sync shares, storage aside. */
    static final List<String> TRADE_SUBMARKETS = List.of(Submarkets.SUBMARKET_OPEN, Submarkets.SUBMARKET_BLACK,
            Submarkets.GENERIC_MILITARY);

    private CoopTestCampaign() {
    }

    static void register(Map<String, CoopAgentCommands.Handler> map) {
        map.put("dock", CoopTestCampaign::dock);
        map.put("trade", CoopTestCampaign::trade);
    }

    // ---- dock ---------------------------------------------------------------------------------------

    static JSONObject dock(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = CoopTestHarness.requireSector(context);
        CampaignFleetAPI fleet = CoopTestHarness.requirePlayerFleet(sector);
        CoopNetPump pump = context.pump();
        if (pump == null || !pump.sessionPlayableForBridge()) {
            throw new IllegalStateException("dock needs a session past the lobby");
        }
        String wanted = CoopTestHarness.optionalString(args, "marketId");
        InteractionDialogAPI open = CoopTestHarness.currentDialog(sector);
        if (open != null) {
            MarketAPI here = marketOf(open.getInteractionTarget());
            if (here != null && (wanted.isEmpty() || wanted.equals(here.getId()))) {
                JSONObject out = marketBlock(here);
                out.put("docked", true);
                out.put("already", true);
                return out;
            }
            throw new IllegalStateException("close the open dialog first");
        }
        if (!"CAMPAIGN".equals(CoopAgentCommands.currentStateName())) {
            throw new IllegalStateException("dock needs the campaign map on screen");
        }
        if (fleet.isInHyperspaceTransition()) {
            JSONObject out = new JSONObject();
            out.put("jumping", true);
            out.put("docked", false);
            return out;
        }
        boolean jump = args.optBoolean("jump", false);
        MarketAPI market;
        if (!wanted.isEmpty()) {
            EconomyAPI economy = sector.getEconomy();
            market = economy == null ? null : economy.getMarket(wanted);
            if (market == null) {
                throw new IllegalArgumentException("no market with id " + wanted);
            }
            String why = refusalToTrade(market);
            if (why != null) {
                throw new IllegalStateException(market.getName() + " " + why);
            }
        } else {
            market = nearestMarket(sector, fleet, false);
            if (market == null && jump) {
                market = nearestMarket(sector, fleet, true);
            }
            if (market == null) {
                throw new IllegalStateException("no market here trades with the player ("
                        + CoopLocations.keyOf(fleet.getContainingLocation()) + "); pass jump:true for the nearest one"
                        + " anywhere");
            }
        }
        SectorEntityToken entity = market.getPrimaryEntity();
        LocationAPI there = entity.getContainingLocation();
        float[] spot = besidePoint(entity.getLocation().x, entity.getLocation().y, entity.getRadius(),
                fleet.getLocation().x, fleet.getLocation().y);
        JSONObject out = marketBlock(market);
        if (there != fleet.getContainingLocation()) {
            if (!jump) {
                throw new IllegalStateException(market.getName() + " is in " + CoopLocations.keyOf(there)
                        + "; pass jump:true to go there first");
            }
            SectorEntityToken token = there.createToken(spot[0], spot[1]);
            sector.doHyperspaceTransition(fleet, fleet, new JumpPointAPI.JumpDestination(token, null));
            CoopLog.warn(CoopTestCampaign.class, "Coop harness dock: own fleet jumps to " + CoopLocations.keyOf(there)
                    + " for " + market.getId());
            out.put("jumping", true);
            out.put("docked", false);
            return out;
        }
        fleet.setOrbit(null);
        fleet.setLocation(spot[0], spot[1]);
        fleet.setVelocity(0f, 0f);
        fleet.setMoveDestination(spot[0], spot[1]);
        CampaignUIAPI ui = sector.getCampaignUI();
        boolean shown = ui != null && ui.showInteractionDialog(entity);
        CoopLog.warn(CoopTestCampaign.class, "Coop harness dock at " + market.getId() + " (" + market.getName()
                + ") shown=" + shown);
        out.put("docked", shown);
        out.put("jumping", false);
        return out;
    }

    /** The nearest market that trades with the player: in this location, or (anywhere) by hyperspace distance. */
    private static MarketAPI nearestMarket(SectorAPI sector, CampaignFleetAPI fleet, boolean anywhere) {
        EconomyAPI economy = sector.getEconomy();
        if (economy == null) {
            return null;
        }
        List<MarketAPI> markets = anywhere ? economy.getMarketsCopy() : economy.getMarkets(fleet.getContainingLocation());
        Vector2f from = anywhere ? fleet.getLocationInHyperspace() : fleet.getLocation();
        return nearest(markets, market -> {
            if (market == null || refusalToTrade(market) != null) {
                return Double.NaN;
            }
            Vector2f at = anywhere ? market.getLocationInHyperspace() : market.getPrimaryEntity().getLocation();
            return at == null || from == null ? Double.NaN : Math.hypot(at.x - from.x, at.y - from.y);
        });
    }

    /** The item with the smallest finite distance, or null; NaN marks one that does not qualify. */
    static <T> T nearest(List<T> items, ToDoubleFunction<T> distance) {
        T best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        if (items == null) {
            return null;
        }
        for (T item : items) {
            double d = distance.applyAsDouble(item);
            if (!Double.isNaN(d) && d < bestDistance) {
                best = item;
                bestDistance = d;
            }
        }
        return best;
    }

    /** Why the player cannot trade at this market, or null: hidden, not a real market, hostile, no open shop. */
    static String refusalToTrade(MarketAPI market) {
        if (market.getPrimaryEntity() == null || market.getPrimaryEntity().getContainingLocation() == null) {
            return "has no planet or station to dock at";
        }
        if (market.isHidden() || market.isPlanetConditionMarketOnly() || !market.isInEconomy()) {
            return "is not an open market";
        }
        if (!market.hasSubmarket(Submarkets.SUBMARKET_OPEN)) {
            return "has no open market";
        }
        if (market.getFaction() != null && market.getFaction().isHostileTo(Factions.PLAYER)) {
            return "is hostile to the player";
        }
        return null;
    }

    /** A spot just outside the entity's radius, on the side the fleet comes from. */
    static float[] besidePoint(float ex, float ey, float radius, float fromX, float fromY) {
        double dx = fromX - ex;
        double dy = fromY - ey;
        double length = Math.hypot(dx, dy);
        double ux = length > 1 ? dx / length : 1d;
        double uy = length > 1 ? dy / length : 0d;
        double reach = Math.max(0f, radius) + DOCK_MARGIN;
        return new float[]{(float) (ex + ux * reach), (float) (ey + uy * reach)};
    }

    private static MarketAPI marketOf(SectorEntityToken target) {
        try {
            return target == null ? null : target.getMarket();
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    private static JSONObject marketBlock(MarketAPI market) throws JSONException {
        JSONObject out = new JSONObject();
        out.put("marketId", String.valueOf(market.getId()));
        out.put("marketName", String.valueOf(market.getName()));
        out.put("factionId", String.valueOf(market.getFactionId()));
        SectorEntityToken entity = market.getPrimaryEntity();
        out.put("entityId", entity == null ? "" : String.valueOf(entity.getId()));
        out.put("locationId", entity == null ? "" : String.valueOf(CoopLocations.keyOf(entity.getContainingLocation())));
        return out;
    }

    // ---- trade --------------------------------------------------------------------------------------

    static JSONObject trade(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = CoopTestHarness.requireSector(context);
        CampaignFleetAPI fleet = CoopTestHarness.requirePlayerFleet(sector);
        CoopNetPump pump = context.pump();
        if (pump == null || !pump.sessionPlayableForBridge()) {
            throw new IllegalStateException("trade needs a session past the lobby");
        }
        InteractionDialogAPI dialog = CoopTestHarness.currentDialog(sector);
        MarketAPI market = dialog == null ? null : marketOf(dialog.getInteractionTarget());
        if (market == null) {
            throw new IllegalStateException("dock at a market first (dock)");
        }
        String specId = CoopTestHarness.optionalString(args, "submarket");
        if (specId.isEmpty()) {
            specId = Submarkets.SUBMARKET_OPEN;
        }
        if (!TRADE_SUBMARKETS.contains(specId)) {
            throw new IllegalArgumentException("submarket must be one of " + TRADE_SUBMARKETS + ", got " + specId);
        }
        SubmarketAPI submarket = market.hasSubmarket(specId) ? market.getSubmarket(specId) : null;
        if (submarket == null || submarket.getPlugin() == null) {
            throw new IllegalStateException(market.getName() + " has no " + specId + " shop");
        }
        int quantity = (int) CoopTestHarness.boundedLong(args, "quantity", MAX_TRADE);
        if (quantity == 0) {
            throw new IllegalArgumentException("quantity must not be 0 (positive buys, negative sells)");
        }
        boolean buy = quantity > 0;
        int units = Math.abs(quantity);

        CoopConnectionRole role = CoopTestHarness.roleOf(pump);
        CoopCampaignReplicator replicator = pump.campaignReplicatorForBridge();
        if (role == CoopConnectionRole.GUEST) {
            String pending = replicator == null ? null : replicator.marketSyncPendingForBridge();
            if (pending != null) {
                throw new IllegalStateException("still waiting for the host's stock of " + pending
                        + " (the trade screens are held shut until it lands); try again in a moment");
            }
            if (replicator != null && !replicator.submarketStockedForBridge(market, specId)) {
                throw new IllegalStateException("this game has no stock for " + market.getName() + " yet");
            }
        } else if (replicator != null) {
            // The host's stock is generated the way a dock generates it, as the market verb does.
            replicator.captureMarketStockForBridge(market, specId, true);
        }

        CargoAPI shop = submarket.getCargo();
        CargoAPI hold = fleet.getCargo();
        SubmarketPlugin plugin = submarket.getPlugin();
        String commodity = CoopTestHarness.optionalString(args, "commodity");
        if (commodity.isEmpty()) {
            commodity = pickCommodity(TRADE_COMMODITIES, units,
                    id -> (double) (buy ? shop.getCommodityQuantity(id) : hold.getCommodityQuantity(id)),
                    id -> plugin.isIllegalOnSubmarket(id, buy ? SubmarketPlugin.TransferAction.PLAYER_BUY
                            : SubmarketPlugin.TransferAction.PLAYER_SELL));
            if (commodity == null) {
                throw new IllegalStateException((buy ? "the shop has" : "this fleet holds") + " fewer than " + units
                        + " of each of " + TRADE_COMMODITIES);
            }
        }
        if (plugin.isIllegalOnSubmarket(commodity, buy ? SubmarketPlugin.TransferAction.PLAYER_BUY
                : SubmarketPlugin.TransferAction.PLAYER_SELL)) {
            throw new IllegalStateException(commodity + " cannot be " + (buy ? "bought" : "sold") + " here");
        }
        float shopBefore = shop.getCommodityQuantity(commodity);
        float holdBefore = hold.getCommodityQuantity(commodity);
        if (buy && shopBefore < units) {
            throw new IllegalStateException("the shop has only " + shopBefore + " " + commodity);
        }
        if (!buy && holdBefore < units) {
            throw new IllegalStateException("this fleet holds only " + holdBefore + " " + commodity);
        }
        float base = buy ? market.getSupplyPrice(commodity, units, true) : market.getDemandPrice(commodity, units, true);
        long price = tradePrice(base, submarket.getTariff(), buy);
        long creditsBefore = (long) Math.floor(hold.getCredits().get());
        if (buy && creditsBefore < price) {
            throw new IllegalStateException("only " + creditsBefore + " credits for a " + price + " credit trade");
        }

        PlayerMarketTransaction transaction = new PlayerMarketTransaction(market, submarket,
                CampaignUIAPI.CoreUITradeMode.OPEN);
        CargoAPI moved = Global.getFactory().createCargo(true);
        moved.addCommodity(commodity, units);
        CargoAPI nothing = Global.getFactory().createCargo(true);
        transaction.setBought(buy ? moved : nothing);
        transaction.setSold(buy ? nothing : moved);
        transaction.setCreditValue(buy ? -price : price);
        if (buy) {
            shop.removeCommodity(commodity, units);
            hold.addCommodity(commodity, units);
            hold.getCredits().subtract(price);
        } else {
            hold.removeCommodity(commodity, units);
            shop.addCommodity(commodity, units);
            hold.getCredits().add(price);
        }
        sector.reportPlayerMarketTransaction(transaction);
        CoopLog.warn(CoopTestCampaign.class, "Coop harness trade at " + market.getId() + "/" + specId + ": "
                + (buy ? "bought " : "sold ") + units + " " + commodity + " for " + price + " credits");

        JSONObject out = marketBlock(market);
        out.put("role", role.name());
        out.put("submarket", specId);
        out.put("commodity", commodity);
        out.put("quantity", quantity);
        out.put("price", price);
        out.put("shopBefore", (double) shopBefore);
        out.put("shopAfter", (double) shop.getCommodityQuantity(commodity));
        out.put("holdBefore", (double) holdBefore);
        out.put("holdAfter", (double) hold.getCommodityQuantity(commodity));
        out.put("creditsBefore", creditsBefore);
        out.put("creditsAfter", (long) Math.floor(hold.getCredits().get()));
        return out;
    }

    /** The first commodity with at least {@code units} on hand that is not illegal here, or null. */
    static String pickCommodity(List<String> order, int units, ToDoubleFunction<String> onHand,
                                java.util.function.Predicate<String> illegal) {
        for (String id : order) {
            if (onHand.applyAsDouble(id) >= units && !illegal.test(id)) {
                return id;
            }
        }
        return null;
    }

    /** Whole credits for a trade: the player price with the tariff added (buying) or taken off (selling). */
    static long tradePrice(float base, float tariff, boolean buy) {
        double t = Float.isNaN(tariff) ? 0d : Math.max(0d, Math.min(1d, tariff));
        double total = Math.max(0d, base) * (buy ? 1d + t : 1d - t);
        return Math.round(total);
    }
}
