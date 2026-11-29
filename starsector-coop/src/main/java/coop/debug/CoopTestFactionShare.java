package coop.debug;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.FactionProductionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.characters.AdminData;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.loading.FighterWingSpecAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import coop.campaign.CoopCampaignReplicator;
import coop.colony.CoopFactionShare;
import coop.net.CoopNetPump;
import coop.util.CoopLog;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The test runner's shared-faction check ({@code coopbot drive}, step shared): blueprints, saved
 * designs, custom production and administrators. Allowed only with
 * {@code -Dcoop.debug.bridge.verbs=test,campaign} ({@link CoopBridgeAccess#CAMPAIGN_VERBS}).
 *
 * <table>
 *   <tr><th>verb</th><th>args</th><th>what</th></tr>
 *   <tr><td>factionshare</td><td>{kind?, id?}</td><td>read only: each shared-faction source's state
 *       and digest (two games in step show the same digests), the blueprint counts, the saved
 *       designs, the order book and the administrators; with {@code kind} and {@code id}, whether this
 *       game knows that blueprint</td></tr>
 *   <tr><td>blueprint</td><td>{kind, id?, forget?}</td><td>teaches the player faction one blueprint
 *       ({@code weapon}, {@code fighter} or {@code ship}; with no id, the first by id it does not know),
 *       as a blueprint item does; with {@code forget}, removes it again from this game only (the
 *       shared set is a union, so the runner forgets it on both games)</td></tr>
 *   <tr><td>savedesign</td><td>{remove?}</td><td>saves a copy of this game's flagship as a design in
 *       the first empty slot of its hull, through the engine call the refit screen's save makes; with
 *       {@code remove} (a variant id), removes that design as the screen's remove does</td></tr>
 *   <tr><td>production</td><td>{type?, specId?, quantity, cancel?}</td><td>adds one custom production
 *       order line (WEAPON by default, the first known weapon by id) or with {@code cancel} takes it
 *       off again</td></tr>
 * </table>
 *
 * <p>Each write leaves a WARN {@code Coop harness} line, like the harness's other writes.
 */
public final class CoopTestFactionShare {

    /** Largest scripted production order. */
    static final int MAX_QUANTITY = 5;

    private CoopTestFactionShare() {
    }

    static void register(Map<String, CoopAgentCommands.Handler> map) {
        map.put("factionshare", CoopTestFactionShare::factionShare);
        map.put("blueprint", CoopTestFactionShare::blueprint);
        map.put("savedesign", CoopTestFactionShare::saveDesign);
        map.put("production", CoopTestFactionShare::production);
    }

    private static CoopCampaignReplicator replicator(CoopAgentCommands.Context context) {
        CoopNetPump pump = context.pump();
        CoopCampaignReplicator replicator = pump == null ? null : pump.campaignReplicatorForBridge();
        if (replicator == null) {
            throw new IllegalStateException("no co-op session on this game");
        }
        return replicator;
    }

    // ---- factionshare (read) -------------------------------------------------------------------------

    static JSONObject factionShare(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = CoopTestHarness.requireSector(context);
        CoopCampaignReplicator replicator = replicator(context);
        FactionAPI pf = sector.getPlayerFaction();
        JSONObject out = new JSONObject();
        JSONObject sources = new JSONObject();
        for (Map.Entry<String, CoopFactionShare.Summary> entry : replicator.factionShareSummary().entrySet()) {
            CoopFactionShare.Summary summary = entry.getValue();
            JSONObject row = new JSONObject();
            row.put("enabled", summary.enabled());
            row.put("running", summary.running());
            row.put("waitingForHost", summary.waitingForHost());
            row.put("sections", summary.sections());
            row.put("digest", summary.digest());
            row.put("pendingApplies", summary.pendingApplies());
            sources.put(entry.getKey(), row);
        }
        out.put("sources", sources);
        JSONObject blueprints = new JSONObject();
        blueprints.put("ships", pf.getKnownShips().size());
        blueprints.put("weapons", pf.getKnownWeapons().size());
        blueprints.put("fighters", pf.getKnownFighters().size());
        blueprints.put("industries", pf.getKnownIndustries().size());
        blueprints.put("hullmods", pf.getKnownHullMods().size());
        blueprints.put("priorityShips", pf.getPriorityShips().size());
        out.put("blueprints", blueprints);
        String kind = CoopTestHarness.optionalString(args, "kind");
        String id = CoopTestHarness.optionalString(args, "id");
        if (!kind.isEmpty() && !id.isEmpty()) {
            out.put("knows", known(pf, kind).contains(id));
        }
        out.put("designs", new JSONArray(replicator.savedDesignsForBridge()));
        FactionProductionAPI prod = pf.getProduction();
        JSONObject production = new JSONObject();
        MarketAPI point = prod.getGatheringPoint();
        production.put("gatheringPoint", point == null ? "" : point.getId());
        JSONArray orders = new JSONArray();
        for (FactionProductionAPI.ItemInProductionAPI item : prod.getCurrent()) {
            orders.put(item.getType() + ":" + item.getSpecId() + ":" + item.getQuantity());
        }
        production.put("orders", orders);
        out.put("production", production);
        JSONObject admins = new JSONObject();
        JSONArray roster = new JSONArray();
        for (AdminData admin : sector.getCharacterData().getAdmins()) {
            PersonAPI person = admin.getPerson();
            if (person != null) {
                roster.put(person.getId() + (admin.getMarket() == null ? "" : "@" + admin.getMarket().getId()));
            }
        }
        admins.put("roster", roster);
        out.put("admins", admins);
        return out;
    }

    private static Set<String> known(FactionAPI pf, String kind) {
        return switch (kind) {
            case "weapon" -> pf.getKnownWeapons();
            case "fighter" -> pf.getKnownFighters();
            case "ship" -> pf.getKnownShips();
            default -> throw new IllegalArgumentException("kind must be weapon, fighter or ship, got " + kind);
        };
    }

    // ---- blueprint ----------------------------------------------------------------------------------

    static JSONObject blueprint(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = CoopTestHarness.requireSector(context);
        FactionAPI pf = sector.getPlayerFaction();
        String kind = CoopTestHarness.requiredString(args, "kind");
        Set<String> known = known(pf, kind);
        String id = CoopTestHarness.optionalString(args, "id");
        boolean forget = args.optBoolean("forget", false);
        if (id.isEmpty()) {
            if (forget) {
                throw new IllegalArgumentException("forget needs the id");
            }
            id = firstUnknown(kind, known);
            if (id == null) {
                throw new IllegalStateException("the player faction already knows every " + kind);
            }
        }
        if (forget) {
            switch (kind) {
                case "weapon" -> pf.removeKnownWeapon(id);
                case "fighter" -> pf.removeKnownFighter(id);
                default -> pf.removeKnownShip(id);
            }
        } else {
            switch (kind) {
                case "weapon" -> pf.addKnownWeapon(id, true);
                case "fighter" -> pf.addKnownFighter(id, true);
                default -> pf.addKnownShip(id, true);
            }
        }
        CoopLog.warn(CoopTestFactionShare.class, "Coop harness blueprint " + (forget ? "forget " : "learn ")
                + kind + " " + id);
        JSONObject out = new JSONObject();
        out.put("kind", kind);
        out.put("id", id);
        out.put("known", known(pf, kind).contains(id));
        return out;
    }

    private static String firstUnknown(String kind, Set<String> known) {
        Set<String> ids = new TreeSet<>();
        switch (kind) {
            case "weapon" -> {
                for (WeaponSpecAPI spec : Global.getSettings().getAllWeaponSpecs()) {
                    ids.add(spec.getWeaponId());
                }
            }
            case "fighter" -> {
                for (FighterWingSpecAPI spec : Global.getSettings().getAllFighterWingSpecs()) {
                    ids.add(spec.getId());
                }
            }
            default -> {
                for (ShipHullSpecAPI spec : Global.getSettings().getAllShipHullSpecs()) {
                    ids.add(spec.getHullId());
                }
            }
        }
        for (String id : ids) {
            if (id != null && !known.contains(id)) {
                return id;
            }
        }
        return null;
    }

    // ---- savedesign ---------------------------------------------------------------------------------

    static JSONObject saveDesign(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = CoopTestHarness.requireSector(context);
        CoopCampaignReplicator replicator = replicator(context);
        String remove = CoopTestHarness.optionalString(args, "remove");
        JSONObject out = new JSONObject();
        try {
            if (!remove.isEmpty()) {
                boolean removed = replicator.removeDesignForBridge(remove);
                CoopLog.warn(CoopTestFactionShare.class, "Coop harness savedesign remove " + remove + " removed=" + removed);
                out.put("removed", removed);
                out.put("variantId", remove);
                return out;
            }
            CampaignFleetAPI fleet = CoopTestHarness.requirePlayerFleet(sector);
            FleetMemberAPI flagship = fleet.getFlagship();
            if (flagship == null || flagship.getVariant() == null) {
                throw new IllegalStateException("no flagship to save a design from");
            }
            String made = replicator.saveDesignForBridge(flagship.getVariant());
            if (made == null) {
                throw new IllegalStateException(flagship.getHullId() + " has no empty design slot");
            }
            String[] parts = made.split("\\|", 3);
            CoopLog.warn(CoopTestFactionShare.class, "Coop harness savedesign " + made);
            out.put("hull", parts[0]);
            out.put("slot", Integer.parseInt(parts[1]));
            out.put("variantId", parts[2]);
            return out;
        } catch (RuntimeException | JSONException ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new IllegalStateException("the saved-design store refused it: " + ex, ex);
        }
    }

    // ---- production ---------------------------------------------------------------------------------

    static JSONObject production(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = CoopTestHarness.requireSector(context);
        FactionAPI pf = sector.getPlayerFaction();
        FactionProductionAPI prod = pf.getProduction();
        FactionProductionAPI.ProductionItemType type;
        String typeName = CoopTestHarness.optionalString(args, "type");
        try {
            type = typeName.isEmpty() ? FactionProductionAPI.ProductionItemType.WEAPON
                    : FactionProductionAPI.ProductionItemType.valueOf(typeName);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("type must be SHIP, FIGHTER or WEAPON, got " + typeName);
        }
        String specId = CoopTestHarness.optionalString(args, "specId");
        if (specId.isEmpty()) {
            Set<String> known = switch (type) {
                case SHIP -> pf.getKnownShips();
                case FIGHTER -> pf.getKnownFighters();
                case WEAPON -> pf.getKnownWeapons();
            };
            List<String> sorted = new ArrayList<>(new TreeSet<>(known));
            if (sorted.isEmpty()) {
                throw new IllegalStateException("the player faction knows no " + type);
            }
            specId = sorted.get(0);
        }
        int quantity = (int) CoopTestHarness.boundedLong(args, "quantity", MAX_QUANTITY);
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be 1 to " + MAX_QUANTITY);
        }
        boolean cancel = args.optBoolean("cancel", false);
        if (cancel) {
            prod.removeItem(type, specId, quantity);
        } else {
            prod.addItem(type, specId, quantity);
        }
        CoopLog.warn(CoopTestFactionShare.class, "Coop harness production " + (cancel ? "cancel " : "order ")
                + type + " " + specId + " x" + quantity);
        JSONObject out = new JSONObject();
        out.put("type", type.name());
        out.put("specId", specId);
        out.put("count", prod.getCount(type, specId));
        return out;
    }
}
