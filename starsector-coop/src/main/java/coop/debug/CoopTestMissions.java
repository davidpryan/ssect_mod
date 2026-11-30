package coop.debug;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.intel.SystemBountyIntel;
import com.fs.starfarer.api.impl.campaign.intel.SystemBountyManager;
import coop.campaign.CoopCampaignReplicator;
import coop.missions.CoopSharedMission;
import coop.missions.CoopSharedMissionIntel;
import coop.missions.CoopSharedMissions;
import coop.net.CoopNetPump;
import coop.util.CoopLog;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The test runner's shared-missions check ({@code coopbot drive}, step shared): what each game sends
 * and shows, and one vanilla mission to watch cross.
 *
 * <table>
 *   <tr><th>verb</th><th>args</th><th>what</th></tr>
 *   <tr><td>missions</td><td>{}</td><td>read only ({@link CoopBridgeAccess#TEST_VERBS}): this game's own
 *       missions as last sent in {@code MISSION_SET}, the partner's as last received, the partner
 *       entries on this intel screen, and how many partner battles the host has credited; also the
 *       shared intel ({@code ownIntel}, {@code partnerIntel}, {@code intelAlreadyHere})</td></tr>
 *   <tr><td>missionseed</td><td>{action: add|end, marketId?}</td><td>{@code test,campaign} only
 *       ({@link CoopBridgeAccess#CAMPAIGN_VERBS}): {@code add} posts a vanilla system bounty at a
 *       market (the one named, else the nearest in this location that is not the player's), the same
 *       {@code SystemBountyIntel} vanilla's own manager posts; {@code end} ends every bounty this verb
 *       posted. Each leaves a WARN {@code Coop harness missionseed} line.</td></tr>
 * </table>
 */
public final class CoopTestMissions {

    /** The bounties {@code missionseed add} posted this run, so {@code end} ends only those. */
    private static final List<SystemBountyIntel> SEEDED = new ArrayList<>();

    private CoopTestMissions() {
    }

    static void register(Map<String, CoopAgentCommands.Handler> map) {
        map.put("missions", CoopTestMissions::missions);
        map.put("missionseed", CoopTestMissions::missionseed);
    }

    // ---- missions -----------------------------------------------------------------------------------

    static JSONObject missions(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = CoopTestHarness.requireSector(context);
        CoopNetPump pump = context.pump();
        CoopCampaignReplicator replicator = pump == null ? null : pump.campaignReplicatorForBridge();
        JSONObject out = new JSONObject();
        out.put("policy", coop.config.CoopArchonMode.on(coop.config.CoopOptionsRegistry.SHARED_MISSIONS));
        out.put("intelPolicy", coop.config.CoopArchonMode.on(coop.config.CoopOptionsRegistry.SHARED_INTEL));
        if (replicator == null) {
            out.put("own", new JSONArray());
            out.put("partner", new JSONArray());
            out.put("ownIntel", new JSONArray());
            out.put("partnerIntel", new JSONArray());
        } else {
            CoopSharedMissions shared = replicator.sharedMissions();
            out.put("own", rows(shared.ownMissions()));
            out.put("partner", rows(shared.partnerMissions()));
            out.put("partnerReceived", shared.partnerReceived());
            out.put("credited", shared.credit().creditedCount());
            // Shared intel (#140): what went out, what came in, and how many copies were left out
            // because this game holds the same entry itself.
            out.put("ownIntel", rows(shared.ownIntel()));
            out.put("partnerIntel", rows(shared.partnerIntel()));
            out.put("intelAlreadyHere", shared.intelDeduped());
        }
        JSONArray entries = new JSONArray();
        IntelManagerAPI intel = sector.getIntelManager();
        List<IntelInfoPlugin> items = intel == null ? null : intel.getIntel(CoopSharedMissionIntel.class);
        if (items != null) {
            for (IntelInfoPlugin item : items) {
                if (item instanceof CoopSharedMissionIntel entry) {
                    JSONObject row = row(entry.record());
                    row.put("isEnding", entry.isEnding());
                    row.put("isEnded", entry.isEnded());
                    entries.put(row);
                }
            }
        }
        out.put("entries", entries);
        return out;
    }

    static JSONArray rows(List<CoopSharedMission> missions) throws JSONException {
        JSONArray rows = new JSONArray();
        if (missions != null) {
            for (CoopSharedMission m : missions) {
                rows.put(row(m));
            }
        }
        return rows;
    }

    static JSONObject row(CoopSharedMission m) throws JSONException {
        JSONObject row = new JSONObject();
        row.put("id", m.id());
        row.put("owner", m.ownerId());
        row.put("kind", m.kind().name());
        row.put("stage", m.stage().name());
        row.put("class", m.className().substring(m.className().lastIndexOf('.') + 1));
        row.put("title", m.title());
        row.put("spec", m.missionSpec());
        row.put("giver", m.giverName());
        row.put("daysLeft", m.daysLeft());
        row.put("subject", m.subject());
        row.put("reward", m.reward());
        row.put("mapEntityId", m.mapEntityId());
        row.put("targets", new JSONArray(m.targetFleetIds()));
        row.put("hostile", new JSONArray(m.hostileFleetIds()));
        row.put("locked", new JSONArray(m.lockedFleetIds()));
        row.put("bullets", m.bullets().size());
        row.put("descriptionLines", m.description().size());
        return row;
    }

    // ---- missionseed --------------------------------------------------------------------------------

    static JSONObject missionseed(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = CoopTestHarness.requireSector(context);
        String action = args.optString("action", "add").trim().toLowerCase(java.util.Locale.ROOT);
        JSONObject out = new JSONObject();
        out.put("action", action);
        switch (action) {
            case "add" -> {
                CampaignFleetAPI fleet = CoopTestHarness.requirePlayerFleet(sector);
                MarketAPI market = pickMarket(sector, fleet, args.optString("marketId", "").trim());
                SystemBountyIntel bounty = new SystemBountyIntel(market);
                if (bounty.isEnded()) {
                    throw new IllegalStateException(market.getName() + " is the player's own market; vanilla posts"
                            + " no system bounty there");
                }
                SystemBountyManager manager = SystemBountyManager.getInstance();
                if (manager != null) {
                    // Aged and ended by vanilla's own manager, like the ones it posts itself.
                    manager.addActive(bounty);
                }
                SEEDED.add(bounty);
                CoopLog.warn(CoopTestMissions.class, "Coop harness missionseed: posted a system bounty at "
                        + market.getName() + " (" + market.getId() + ")");
                out.put("marketId", market.getId());
                out.put("market", market.getName());
                out.put("baseBounty", (int) bounty.getBaseBounty());
                out.put("managed", manager != null);
                out.put("seeded", SEEDED.size());
            }
            case "end" -> {
                int ended = 0;
                for (SystemBountyIntel bounty : SEEDED) {
                    if (!bounty.isEnded()) {
                        bounty.endImmediately();
                        ended++;
                    }
                }
                SEEDED.clear();
                CoopLog.warn(CoopTestMissions.class, "Coop harness missionseed: ended " + ended + " seeded bounty(ies)");
                out.put("ended", ended);
            }
            default -> throw new IllegalArgumentException("action must be add or end, got " + action);
        }
        return out;
    }

    private static MarketAPI pickMarket(SectorAPI sector, CampaignFleetAPI fleet, String wanted) {
        EconomyAPI economy = sector.getEconomy();
        if (economy == null) {
            throw new IllegalStateException("no economy yet");
        }
        if (!wanted.isEmpty()) {
            MarketAPI market = economy.getMarket(wanted);
            if (market == null) {
                throw new IllegalArgumentException("no market with id " + wanted);
            }
            return market;
        }
        Vector2f from = fleet.getLocation();
        MarketAPI market = CoopTestCampaign.nearest(economy.getMarkets(fleet.getContainingLocation()), m -> {
            if (m == null || m.getFaction() == null || m.getFaction().isPlayerFaction() || m.getPrimaryEntity() == null) {
                return Double.NaN;
            }
            Vector2f at = m.getPrimaryEntity().getLocation();
            return at == null || from == null ? Double.NaN : Math.hypot(at.x - from.x, at.y - from.y);
        });
        if (market == null) {
            throw new IllegalStateException("no market here that is not the player's; pass marketId");
        }
        return market;
    }
}
