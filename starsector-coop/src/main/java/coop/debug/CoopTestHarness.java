package coop.debug;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.FleetEncounterContextPlugin.DataForEncounterSide;
import com.fs.starfarer.api.campaign.FleetEncounterContextPlugin.FleetMemberData;
import com.fs.starfarer.api.campaign.FleetEncounterContextPlugin.Status;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.InteractionDialogPlugin;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.characters.AbilityPlugin;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.impl.campaign.FleetEncounterContext;
import com.fs.starfarer.api.impl.campaign.FleetInteractionDialogPluginImpl;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.loading.HullModSpecAPI;
import com.fs.starfarer.api.loading.VariantSource;
import com.fs.starfarer.api.plugins.LevelupPlugin;
import com.fs.starfarer.api.util.MutableValue;
import coop.campaign.CoopCampaignReplicator;
import coop.campaign.CoopGift;
import coop.campaign.CoopSharedTreasury;
import coop.config.CoopArchonMode;
import coop.config.CoopOptionsPolicy;
import coop.config.CoopOptionsRegistry;
import coop.fleet.CoopFleetSnapshotFactory;
import coop.fleet.CoopGuestMirrorHandle;
import coop.fleet.CoopNpcFleetReplicator;
import coop.net.CoopConnectionRole;
import coop.net.CoopNetPump;
import coop.ui.CoopLobbyDialog;
import coop.util.CoopLog;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * Test bot verbs for the agent bridge (archon-coop/test-bot). They let the bot set up and read every
 * Archon-track check from outside the game, so a two-instance run needs nobody at either window
 * between "the campaign is loaded" and "here is the report".
 *
 * <p>Registered into {@link CoopAgentCommands}' registry, so they exist only when the bridge does:
 * {@code -Dcoop.debug.bridge=<port>}. A normal launch opens no socket and none of this runs. The
 * combat half ({@link CoopTestHarnessCombatPlugin}) is inert until {@code battle} arms a script.
 *
 * <p>Writes (wallet, XP, story points, refit, gift, option) are <em>stand-ins</em> for what a player
 * does through a screen. Each leaves a WARN {@code Coop harness ...} line so a value set by hand can
 * never pass for a desync later. They call the same engine method the screen ends in; they do not
 * prove the screen itself is wired. The bot's report marks those rows "stand-in".
 *
 * <table>
 *   <tr><th>verb</th><th>args</th><th>what</th></tr>
 *   <tr><td>harness</td><td>none</td><td>version and verb list, so the bot can tell a build without these verbs</td></tr>
 *   <tr><td>archon</td><td>none</td><td>policy values, rules in force, seeded flags, wallet, XP, level, story points, abilities,
 *       the player's standing with each faction on the intel screen</td></tr>
 *   <tr><td>option</td><td>{key, value}</td><td>host: {@link CoopOptionsPolicy#set}, the call the Coop Options page makes</td></tr>
 *   <tr><td>wallet</td><td>{add?}</td><td>read, or add signed credits to the local wallet</td></tr>
 *   <tr><td>xp</td><td>{add}</td><td>add experience, no bonus XP, level-ups on</td></tr>
 *   <tr><td>storypoints</td><td>{add}</td><td>positive adds, negative spends (no bonus XP)</td></tr>
 *   <tr><td>ships</td><td>{fleet?: own|partner}</td><td>every member's id, name, hull, hullmods, d-mods, weapons, hull and CR</td></tr>
 *   <tr><td>refit</td><td>{addHullmod, memberId?}</td><td>adds a hullmod to a non-flagship ship's variant, as the refit screen does</td></tr>
 *   <tr><td>gift</td><td>{memberId} or {commodity, quantity}</td><td>the Partner Exchange's own send calls, after its picker</td></tr>
 *   <tr><td>lobby</td><td>{press?}</td><td>read the lobby, or press ready / notready / start / startanyway / confirm / back / cancel</td></tr>
 *   <tr><td>dialog</td><td>{select?, candidates?, dismiss?, closeCore?}</td><td>read or drive the open interaction dialog; after a
 *       battle also how many of the player's own ships were lost (recovery needs the person), and closeCore shuts
 *       the loot screen the way its own close button does</td></tr>
 *   <tr><td>battle</td><td>{variants?, faction?, killEnemiesAfter?, killPartnerShips?, endAfter?, open?, unpause?,
 *       enemyDamage?, autoDeploy?}</td><td>host: spawn a hostile fleet beside the player, arm the combat script, open
 *       the encounter; with autoDeploy the battle opens with both fleets deployed and no deployment screen
 *       ({@link CoopTestAutoDeploy})</td></tr>
 *   <tr><td>combatscript</td><td>{clear?}</td><td>the armed script's state, or disarm it</td></tr>
 *   <tr><td>cleanup</td><td>none</td><td>despawn every fleet {@code battle} spawned</td></tr>
 *   <tr><td>convo</td><td>{listen?, suggest?}</td><td>Listen in on both sides: this game's own conversation as sent,
 *       the partner's as heard, the copy; listen true/false is the key or Stop listening, suggest n a click on option n
 *       of the copy ({@link coop.convo.CoopConvoBridge})</td></tr>
 * </table>
 */
public final class CoopTestHarness {

    /** Bumped when a verb's shape changes, so the bot can refuse a build it does not understand. */
    public static final int VERSION = 1;

    /** Memory flag on every fleet {@code battle} spawns, so {@code cleanup} can find them. */
    public static final String SPAWNED_FLAG = "$coopTestBotFleet";

    static final String[] ARCHON_ABILITIES = {"coop_ally", "coop_follow", "coop_exchange", "coop_teleport"};

    static final String[] SEEDED_KEYS = {
            "coop.sharedTreasury.seeded", "coop.sharedXp.seeded", "coop.sharedStoryPoints.seeded",
            "coop.sharedTreasury.settledMonth"};

    /**
     * Rules {@code archon} reports as in force or not (a covered one needs Archon mode and its own
     * switch). Every {@code CoopArchonMode.COVERED_ORDER} rule belongs here; a test holds it to that.
     */
    static final String[] RULES = {
            CoopOptionsRegistry.ARCHON_MODE, CoopOptionsRegistry.SHARED_TREASURY,
            CoopOptionsRegistry.SHARED_XP, CoopOptionsRegistry.SHARED_STORY_POINTS,
            CoopOptionsRegistry.FREE_RESPEC, CoopOptionsRegistry.ALLY_RECOVERY,
            CoopOptionsRegistry.SHARED_DESIGNS, CoopOptionsRegistry.SHARED_BLUEPRINTS,
            CoopOptionsRegistry.SHARED_PRODUCTION, CoopOptionsRegistry.SHARED_ADMINS,
            CoopOptionsRegistry.SHARED_CRISIS_METER, CoopOptionsRegistry.SHARED_MISSIONS,
            CoopOptionsRegistry.SHARED_INTEL,
            CoopOptionsRegistry.GUEST_QUESTS, CoopOptionsRegistry.GUEST_FACTION_ACTIONS,
            CoopOptionsRegistry.SHARE_STATIONS,
            CoopOptionsRegistry.NEXERELIN_COMPAT, CoopOptionsRegistry.SHARED_ABILITIES,
            CoopOptionsRegistry.SHARED_MAP_KNOWLEDGE, CoopOptionsRegistry.SHARED_TOPOGRAPHY,
            CoopOptionsRegistry.SHARED_FACTION_IDENTITY, CoopOptionsRegistry.SHARED_FLEET_DOCTRINE,
            CoopOptionsRegistry.SHARED_CONTACTS, CoopOptionsRegistry.JOINT_COMMAND,
            CoopOptionsRegistry.FRIENDLY_FLEETS_JOIN_GUEST_BATTLES,
            CoopOptionsRegistry.LISTEN_IN, CoopOptionsRegistry.PARTNER_INVENTORY,
            CoopOptionsRegistry.GUEST_SUPPORT_FLEETS};

    /** Largest single wallet, XP or story point write, so a typo cannot wreck a save. */
    static final long MAX_WALLET_DELTA = 100_000_000L;
    static final long MAX_XP_DELTA = 50_000_000L;
    static final int MAX_SP_DELTA = 100;

    /** The script {@code battle} armed, read by the combat plugin. One at a time. */
    private static volatile CoopTestCombatScript armed;

    private CoopTestHarness() {
    }

    /** Adds every verb above to the bridge's registry. */
    static void register(Map<String, CoopAgentCommands.Handler> map) {
        map.put("harness", CoopTestHarness::harness);
        map.put("archon", CoopTestHarness::archon);
        map.put("option", CoopTestHarness::option);
        map.put("wallet", CoopTestHarness::wallet);
        map.put("xp", CoopTestHarness::xp);
        map.put("storypoints", CoopTestHarness::storypoints);
        map.put("ships", CoopTestHarness::ships);
        map.put("refit", CoopTestHarness::refit);
        map.put("gift", CoopTestHarness::gift);
        map.put("lobby", CoopTestHarness::lobby);
        map.put("dialog", CoopTestHarness::dialog);
        map.put("battle", CoopTestHarness::battle);
        map.put("combatscript", CoopTestHarness::combatscript);
        map.put("cleanup", CoopTestHarness::cleanup);
        // Archon track, Listen in: both sides' state, and the key and a suggestion click.
        map.put("convo", (args, context) -> coop.convo.CoopConvoBridge.answer(args, System.currentTimeMillis()));
    }

    // ---- combat script seam -----------------------------------------------------------------------

    /** The armed script, or null; an expired arm is dropped here. */
    static CoopTestCombatScript armedScript() {
        CoopTestCombatScript script = armed;
        if (script != null && script.expired(System.currentTimeMillis())) {
            armed = null;
            CoopLog.info(CoopTestHarness.class, "Coop harness combat script expired unused: " + script.describe());
            return null;
        }
        return script;
    }

    static void disarm(String why) {
        CoopTestCombatScript script = armed;
        armed = null;
        if (script != null) {
            CoopLog.info(CoopTestHarness.class, "Coop harness combat script disarmed (" + why + "): "
                    + script.describe());
        }
    }

    // ---- verbs ------------------------------------------------------------------------------------

    static JSONObject harness(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        JSONObject out = new JSONObject();
        out.put("version", VERSION);
        Map<String, CoopAgentCommands.Handler> probe = new java.util.LinkedHashMap<>();
        register(probe);
        out.put("verbs", new JSONArray(new ArrayList<>(probe.keySet())));
        return out;
    }

    /** {@code archon}'s {@code knowledge} block: counts and the registers, mine and the partner's. */
    static JSONObject knowledgeJson(CoopNetPump pump) throws JSONException {
        JSONObject out = new JSONObject();
        coop.campaign.CoopSharedKnowledge knowledge = pump == null ? null : pump.sharedKnowledge();
        if (knowledge == null) {
            return out;
        }
        out.put("mine", knowledgeStateJson(knowledge.localState()));
        coop.campaign.CoopSharedKnowledge.State partner = knowledge.lastReceived();
        out.put("partner", partner == null ? JSONObject.NULL : knowledgeStateJson(partner));
        return out;
    }

    /**
     * Archon track {@code coop.guestSupportFleets}: what this side sent and launched, and every support
     * fleet intel on this game as the host's set encodes it ({@code entries}) or, on the guest, its
     * stand-ins ({@code standIns}, each with whether its mirror was found).
     */
    static JSONObject supportFleetsJson(CoopNetPump pump) throws JSONException {
        JSONObject out = new JSONObject();
        coop.campaign.CoopCampaignReplicator replicator = pump == null ? null : pump.campaignReplicatorForBridge();
        coop.campaign.CoopSupportFleets core = replicator == null ? null : replicator.supportFleetsForBridge();
        if (core == null) {
            return out;
        }
        out.put("sentRequests", core.sentRequests());
        out.put("sentOrders", core.sentOrders());
        out.put("launched", core.launched());
        out.put("pendingOrders", coop.campaign.CoopSupportFleets.pendingOrders());
        org.json.JSONArray rows = new org.json.JSONArray();
        for (String row : coop.campaign.CoopSupportFleetsBridge.rows()) {
            rows.put(row);
        }
        out.put("rows", rows);
        return out;
    }

    /**
     * Archon track {@code coop.partnerInventory}: whether the views are on, what this side sent, and
     * the partner's last cargo picture. {@code partner.stacks} counts stacks; {@code partner.ids}
     * names the first few, so a check can look for an item it just moved.
     */
    static JSONObject inventoryJson(CoopNetPump pump, long nowMillis) throws JSONException {
        JSONObject out = new JSONObject();
        coop.campaign.CoopPartnerInventory inventory = pump == null ? null : pump.partnerInventory();
        if (inventory == null) {
            return out;
        }
        out.put("ruleOn", inventory.ruleOn());
        out.put("viewOn", coop.campaign.CoopPartnerInventory.viewOn());
        out.put("sent", inventory.sentCount());
        out.put("lastSentAgeMs", inventory.sentCount() == 0 ? -1L : nowMillis - inventory.lastSentAt());
        // #84: open requests both ways.
        out.put("requestsOut", inventory.requests().outgoing().size());
        out.put("requestsIn", inventory.requests().incoming().size());
        coop.campaign.CoopPartnerInventory.Received received = inventory.received();
        if (received == null) {
            out.put("partner", JSONObject.NULL);
            return out;
        }
        coop.campaign.CoopPartnerInventory.Hold hold = received.hold();
        JSONObject partner = new JSONObject();
        partner.put("ageMs", nowMillis - received.receivedAtMillis());
        partner.put("stacks", hold.stacks().size());
        partner.put("truncated", hold.truncated());
        partner.put("credits", hold.credits());
        partner.put("fuel", hold.commodity("fuel"));
        partner.put("supplies", hold.commodity("supplies"));
        partner.put("crew", hold.commodity("crew"));
        partner.put("marines", hold.commodity("marines"));
        partner.put("cargoUsed", hold.cargoUsed());
        partner.put("cargoMax", hold.cargoMax());
        partner.put("summary", coop.campaign.CoopPartnerInventory.summary(hold));
        org.json.JSONArray ids = new org.json.JSONArray();
        for (int i = 0; i < hold.stacks().size() && i < 40; i++) {
            ids.put(hold.stacks().get(i).id());
        }
        partner.put("ids", ids);
        // #84: the partner's storage lockers (market ids) and spare officers (names).
        org.json.JSONArray lockers = new org.json.JSONArray();
        for (coop.campaign.CoopPartnerInventory.Locker locker : hold.storage()) {
            lockers.put(locker.marketId());
        }
        partner.put("storage", lockers);
        org.json.JSONArray officers = new org.json.JSONArray();
        for (coop.campaign.CoopPartnerInventory.Officer officer : hold.officers()) {
            officers.put(officer.name());
        }
        partner.put("spareOfficers", officers);
        out.put("partner", partner);
        return out;
    }

    static JSONObject knowledgeStateJson(coop.campaign.CoopSharedKnowledge.State state) throws JSONException {
        JSONObject out = new JSONObject();
        out.put("abilities", new org.json.JSONArray(state.abilities()));
        out.put("systems", state.systems().size());
        out.put("discovered", state.discovered().size());
        if (state.topography() != null) {
            JSONObject topo = new JSONObject();
            topo.put("own", state.topography().own());
            topo.put("cycles", state.topography().cycles());
            topo.put("progress", state.topography().progress());
            out.put("topography", topo);
        }
        if (state.identity() != null && state.identity().value() != null) {
            JSONObject identity = new JSONObject();
            identity.put("version", state.identity().version());
            identity.put("name", state.identity().value().displayName());
            identity.put("crest", state.identity().value().crest());
            out.put("identity", identity);
        }
        if (state.doctrine() != null && state.doctrine().value() != null) {
            JSONObject doctrine = new JSONObject();
            doctrine.put("version", state.doctrine().version());
            doctrine.put("value", String.valueOf(state.doctrine().value()));
            out.put("doctrine", doctrine);
        }
        out.put("contacts", new org.json.JSONArray(state.contacts().keySet()));
        return out;
    }

    static JSONObject archon(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = requireSector(context);
        CoopNetPump pump = context.pump();
        JSONObject out = new JSONObject();
        out.put("role", roleOf(pump).name());
        out.put("sessionActive", pump != null && pump.gameplaySessionActiveForBridge());

        CoopOptionsPolicy policy = CoopOptionsPolicy.active();
        JSONObject values = new JSONObject();
        JSONObject inForce = new JSONObject();
        if (policy != null) {
            for (Map.Entry<String, String> entry : policy.values().entrySet()) {
                values.put(entry.getKey(), entry.getValue());
            }
            for (String key : RULES) {
                inForce.put(key, CoopArchonMode.on(policy, key));
            }
            out.put("jointMode", String.valueOf(CoopArchonMode.jointMode(policy)));
            out.put("policyVersion", policy.version());
            out.put("pendingChanges", policy.hasPendingChanges());
        }
        out.put("policyInstalled", policy != null);
        out.put("policy", values);
        out.put("inForce", inForce);
        out.put("treasuryRunning", CoopSharedTreasury.isRunning());
        // Archon track: what the partner helpers read (HUD line, arrow, intel entry), for screenshot steps.
        out.put("partnerUi", coop.ui.CoopPartnerWatch.bridgeJson());
        // Archon track shared knowledge: this side's learned state and the partner's last one.
        out.put("knowledge", knowledgeJson(pump));
        // Archon track: the look-only cargo view of the partner (coop.partnerInventory).
        out.put("inventory", inventoryJson(pump, System.currentTimeMillis()));
        // Archon track: support fleets for both players (coop.guestSupportFleets).
        out.put("supportFleets", supportFleetsJson(pump));

        JSONObject seeded = new JSONObject();
        Map<String, Object> persistent = sector.getPersistentData();
        for (String key : SEEDED_KEYS) {
            Object value = persistent == null ? null : persistent.get(key);
            seeded.put(key, value == null ? JSONObject.NULL : String.valueOf(value));
        }
        out.put("persistent", seeded);

        CampaignFleetAPI fleet = sector.getPlayerFleet();
        if (fleet != null) {
            // Rounded down, as the shared treasury and the credits display read it: a wallet left at
            // 22,425.6 by a percentage loss is 22,425 on both copies, not 22,426 on one.
            out.put("credits", (long) Math.floor(fleet.getCargo().getCredits().get()));
            out.put("supplies", Math.round(fleet.getCargo().getSupplies()));
            out.put("fleetSize", fleet.getFleetData().getMembersListCopy().size());
            JSONObject abilities = new JSONObject();
            for (String id : ARCHON_ABILITIES) {
                AbilityPlugin ability = fleet.getAbility(id);
                JSONObject row = new JSONObject();
                row.put("present", ability != null);
                if (ability != null) {
                    row.put("active", ability.isActive());
                    row.put("activeOrInProgress", ability.isActiveOrInProgress());
                    row.put("usable", ability.isUsable());
                }
                abilities.put(id, row);
            }
            out.put("abilities", abilities);
        }
        out.put("stats", statsBlock(sector.getPlayerStats()));
        out.put("relations", relationsBlock(sector));
        return out;
    }

    /**
     * The player faction's standing with every faction the intel screen lists, -1..1 to three places.
     * The host's are canonical and reach the guest in the next {@code PLAYER_REP_SNAPSHOT}, so the two
     * blocks agree within one snapshot interval.
     */
    static JSONObject relationsBlock(SectorAPI sector) throws JSONException {
        JSONObject out = new JSONObject();
        com.fs.starfarer.api.campaign.FactionAPI player = sector.getPlayerFaction();
        if (player == null) {
            return out;
        }
        for (com.fs.starfarer.api.campaign.FactionAPI faction : sector.getAllFactions()) {
            if (faction == null || faction == player || !faction.isShowInIntelTab()) {
                continue;
            }
            out.put(String.valueOf(faction.getId()), Math.round(player.getRelationship(faction.getId()) * 1000d) / 1000d);
        }
        return out;
    }

    static JSONObject statsBlock(MutableCharacterStatsAPI stats) throws JSONException {
        JSONObject out = new JSONObject();
        if (stats == null) {
            return out;
        }
        out.put("xp", stats.getXP());
        out.put("level", stats.getLevel());
        out.put("storyPoints", stats.getStoryPoints());
        out.put("skillPoints", stats.getPoints());
        try {
            LevelupPlugin levels = Global.getSettings().getLevelupPlugin();
            if (levels != null) {
                out.put("maxLevel", levels.getMaxLevel());
                if (stats.getLevel() < levels.getMaxLevel()) {
                    out.put("xpForNextLevel", levels.getXPForLevel(stats.getLevel() + 1));
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            out.put("levelupError", ex.getClass().getSimpleName());
        }
        return out;
    }

    static JSONObject option(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        String key = requiredString(args, "key");
        if (!args.has("value")) {
            throw new IllegalArgumentException("option needs value");
        }
        String value = String.valueOf(args.get("value"));
        if (!CoopOptionsPolicy.isPolicyKey(key)) {
            throw new IllegalArgumentException(key + " is not a host policy key");
        }
        CoopNetPump pump = context.pump();
        if (roleOf(pump) != CoopConnectionRole.HOST) {
            throw new IllegalStateException("option is host-only; the guest's view of the policy is read-only");
        }
        CoopOptionsPolicy policy = CoopOptionsPolicy.active();
        if (policy == null) {
            throw new IllegalStateException("no coop policy installed yet");
        }
        String before = policy.effective(key);
        boolean changed = policy.set(key, value);
        CoopLog.warn(CoopTestHarness.class, "Coop harness option " + key + " " + before + " -> "
                + policy.effective(key) + " changed=" + changed);
        JSONObject out = new JSONObject();
        out.put("key", key);
        out.put("before", before);
        out.put("effective", policy.effective(key));
        out.put("changed", changed);
        out.put("version", policy.version());
        out.put("inForce", CoopArchonMode.on(policy, key));
        return out;
    }

    static JSONObject wallet(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        CampaignFleetAPI fleet = requirePlayerFleet(requireSector(context));
        MutableValue credits = fleet.getCargo().getCredits();
        JSONObject out = new JSONObject();
        long before = Math.round(credits.get());
        out.put("before", before);
        if (args.has("add")) {
            long delta = boundedLong(args, "add", MAX_WALLET_DELTA);
            if (delta >= 0) {
                credits.add(delta);
            } else {
                credits.subtract(-delta);
            }
            CoopLog.warn(CoopTestHarness.class, "Coop harness wallet " + before + " -> "
                    + Math.round(credits.get()) + " (add " + delta + ")");
        }
        out.put("after", Math.round(credits.get()));
        return out;
    }

    static JSONObject xp(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        MutableCharacterStatsAPI stats = requireStats(context);
        long delta = boundedLong(args, "add", MAX_XP_DELTA);
        if (delta <= 0) {
            throw new IllegalArgumentException("xp add must be positive; vanilla has no XP loss");
        }
        JSONObject out = new JSONObject();
        out.put("before", statsBlock(stats));
        stats.addXP(delta, null, false, false, true);
        out.put("after", statsBlock(stats));
        CoopLog.warn(CoopTestHarness.class, "Coop harness xp +" + delta + " -> " + stats.getXP()
                + " level " + stats.getLevel());
        return out;
    }

    static JSONObject storypoints(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        MutableCharacterStatsAPI stats = requireStats(context);
        long delta = boundedLong(args, "add", MAX_SP_DELTA);
        if (delta == 0) {
            throw new IllegalArgumentException("storypoints add must not be 0");
        }
        JSONObject out = new JSONObject();
        out.put("before", stats.getStoryPoints());
        if (delta > 0) {
            stats.addStoryPoints((int) delta);
        } else {
            if (stats.getStoryPoints() < -delta) {
                throw new IllegalStateException("only " + stats.getStoryPoints() + " story points to spend");
            }
            stats.spendStoryPoints((int) -delta, false, null, false, 0f, "coop test bot");
        }
        out.put("after", stats.getStoryPoints());
        CoopLog.warn(CoopTestHarness.class, "Coop harness story points " + out.get("before") + " -> "
                + stats.getStoryPoints());
        return out;
    }

    static JSONObject ships(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = requireSector(context);
        String which = optionalString(args, "fleet");
        CampaignFleetAPI fleet;
        if (which.isEmpty() || "own".equals(which)) {
            fleet = requirePlayerFleet(sector);
        } else if ("partner".equals(which)) {
            fleet = partnerFleet(sector);
            if (fleet == null) {
                throw new IllegalStateException("no partner fleet mirror in this campaign");
            }
        } else {
            throw new IllegalArgumentException("fleet must be own or partner, got " + which);
        }
        JSONArray rows = new JSONArray();
        for (FleetMemberAPI member : fleet.getFleetData().getMembersListCopy()) {
            rows.put(shipRow(member));
        }
        JSONObject out = new JSONObject();
        out.put("fleet", which.isEmpty() ? "own" : which);
        out.put("engineId", String.valueOf(fleet.getId()));
        out.put("count", rows.length());
        out.put("ships", rows);
        return out;
    }

    static JSONObject shipRow(FleetMemberAPI member) throws JSONException {
        JSONObject row = new JSONObject();
        row.put("memberId", String.valueOf(member.getId()));
        row.put("shipName", String.valueOf(member.getShipName()));
        row.put("hullId", String.valueOf(member.getHullId()));
        row.put("flagship", member.isFlagship());
        ShipVariantAPI variant = member.getVariant();
        if (variant != null) {
            row.put("variantId", String.valueOf(variant.getHullVariantId()));
            TreeSet<String> hullmods = new TreeSet<>(nonNull(variant.getHullMods()));
            row.put("hullmods", new JSONArray(new ArrayList<>(hullmods)));
            row.put("smods", new JSONArray(new ArrayList<>(new TreeSet<>(nonNull(variant.getSMods())))));
            List<String> dmods = new ArrayList<>();
            for (String id : hullmods) {
                HullModSpecAPI spec = hullModSpec(id);
                if (spec != null && spec.hasTag(Tags.HULLMOD_DMOD)) {
                    dmods.add(id);
                }
            }
            row.put("dmods", new JSONArray(dmods));
            JSONObject weapons = new JSONObject();
            for (String slot : new TreeSet<>(nonNull(variant.getFittedWeaponSlots()))) {
                weapons.put(slot, String.valueOf(variant.getWeaponId(slot)));
            }
            row.put("weapons", weapons);
            row.put("wings", new JSONArray(new ArrayList<>(nonNull(variant.getWings()))));
        }
        row.put("hullFraction", member.getStatus() == null ? -1d : member.getStatus().getHullFraction());
        row.put("cr", member.getRepairTracker() == null ? -1d : member.getRepairTracker().getCR());
        PersonAPI captain = member.getCaptain();
        row.put("officer", captain != null && !captain.isDefault());
        row.put("officerName", captain == null || captain.isDefault() ? "" : String.valueOf(captain.getNameString()));
        return row;
    }

    static JSONObject refit(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        CampaignFleetAPI fleet = requirePlayerFleet(requireSector(context));
        String hullmod = requiredString(args, "addHullmod");
        if (hullModSpec(hullmod) == null) {
            throw new IllegalArgumentException("no hullmod " + hullmod);
        }
        FleetMemberAPI member = pickMember(fleet, optionalString(args, "memberId"), false);
        ShipVariantAPI variant = member.getVariant().clone();
        boolean had = variant.getHullMods().contains(hullmod);
        variant.setSource(VariantSource.REFIT);
        variant.addMod(hullmod);
        member.setVariant(variant, false, true);
        fleet.getFleetData().setSyncNeeded();
        CoopLog.warn(CoopTestHarness.class, "Coop harness refit " + member.getShipName() + " ("
                + member.getId() + ") +" + hullmod + " had=" + had);
        JSONObject out = new JSONObject();
        out.put("alreadyHad", had);
        out.put("ship", shipRow(member));
        return out;
    }

    static JSONObject gift(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        final CampaignFleetAPI fleet = requirePlayerFleet(requireSector(context));
        CoopGift gift = CoopGift.active();
        if (gift == null) {
            throw new IllegalStateException("no partner exchange installed (no session?)");
        }
        JSONObject out = new JSONObject();
        out.put("canSend", gift.canSend());
        if (args.has("memberId")) {
            final FleetMemberAPI member = pickMember(fleet, requiredString(args, "memberId"), true);
            if (fleet.getFleetData().getMembersListCopy().size() < 2) {
                throw new IllegalStateException("the last ship stays with you, as in the Partner Exchange dialog");
            }
            String detail = CoopCampaignReplicator.encodeShipForGift(member);
            if (detail == null) {
                throw new IllegalStateException("that ship could not be packed up");
            }
            out.put("ship", shipRow(member));
            // Exactly the removal the Partner Exchange dialog runs after its picker.
            boolean sent = gift.giveShip(detail, () -> {
                if (member.getCaptain() != null && !member.getCaptain().isDefault()) {
                    member.setCaptain(Global.getFactory().createPerson());
                }
                fleet.getFleetData().removeFleetMember(member);
                fleet.getFleetData().setSyncNeeded();
            });
            out.put("sent", sent);
            CoopLog.warn(CoopTestHarness.class, "Coop harness gift ship " + member.getShipName() + " sent=" + sent);
            return out;
        }
        final String commodity = requiredString(args, "commodity");
        final float quantity = (float) boundedLong(args, "quantity", 100_000L);
        if (quantity <= 0f) {
            throw new IllegalArgumentException("quantity must be positive");
        }
        final CargoAPI cargo = fleet.getCargo();
        if (cargo.getCommodityQuantity(commodity) < quantity) {
            throw new IllegalStateException("only " + cargo.getCommodityQuantity(commodity) + " " + commodity
                    + " aboard");
        }
        List<CoopGift.Stack> stacks = new ArrayList<>();
        stacks.add(new CoopGift.Stack("RESOURCES", commodity, "", quantity));
        boolean sent = gift.giveCargo(stacks, () -> cargo.removeCommodity(commodity, quantity));
        out.put("sent", sent);
        out.put("commodity", commodity);
        out.put("quantity", (double) quantity);
        out.put("remaining", (double) cargo.getCommodityQuantity(commodity));
        CoopLog.warn(CoopTestHarness.class, "Coop harness gift cargo " + quantity + " " + commodity + " sent=" + sent);
        return out;
    }

    static JSONObject lobby(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = requireSector(context);
        InteractionDialogAPI dialog = currentDialog(sector);
        InteractionDialogPlugin plugin = dialog == null ? null : dialog.getPlugin();
        JSONObject out = new JSONObject();
        out.put("open", plugin instanceof CoopLobbyDialog);
        if (!(plugin instanceof CoopLobbyDialog lobby)) {
            out.put("dialog", plugin == null ? "" : plugin.getClass().getName());
            if (args.has("press")) {
                out.put("pressed", false);
                out.put("reason", "no lobby open");
            }
            return out;
        }
        out.put("available", new JSONArray(lobby.harnessAvailable()));
        if (args.has("press")) {
            String action = requiredString(args, "press").toLowerCase(Locale.ROOT);
            boolean pressed = lobby.pressForHarness(action);
            out.put("pressed", pressed);
            CoopLog.info(CoopTestHarness.class, "Coop harness lobby press " + action + " pressed=" + pressed);
            out.put("availableAfter", new JSONArray(lobby.harnessAvailable()));
        }
        return out;
    }

    static JSONObject dialog(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = requireSector(context);
        CampaignUIAPI ui = sector.getCampaignUI();
        InteractionDialogAPI dialog = currentDialog(sector);
        JSONObject out = new JSONObject();
        out.put("open", dialog != null);
        out.put("showingDialog", ui != null && ui.isShowingDialog());
        // A core screen over the dialog (a fleet encounter's loot screen is the CARGO tab), so the runner
        // knows to close it rather than wait for the dialog's options.
        String coreTab = "";
        try {
            coreTab = ui == null || ui.getCurrentCoreTab() == null ? "" : ui.getCurrentCoreTab().name();
        } catch (RuntimeException | LinkageError ex) {
            coreTab = "";
        }
        out.put("coreTab", coreTab);
        if (dialog == null) {
            if (args.has("select") || args.has("dismiss")) {
                throw new IllegalStateException("no interaction dialog open");
            }
            return out;
        }
        InteractionDialogPlugin plugin = dialog.getPlugin();
        out.put("plugin", plugin == null ? "" : plugin.getClass().getName());
        SectorEntityToken target = dialog.getInteractionTarget();
        out.put("targetId", target == null ? "" : String.valueOf(target.getId()));
        out.put("targetName", target == null ? "" : String.valueOf(target.getName()));
        OptionPanelAPI options = dialog.getOptionPanel();
        JSONArray present = new JSONArray();
        if (options != null && plugin instanceof FleetInteractionDialogPluginImpl) {
            for (FleetInteractionDialogPluginImpl.OptionId id : FleetInteractionDialogPluginImpl.OptionId.values()) {
                if (options.hasOption(id)) {
                    present.put(id.name());
                }
            }
        }
        JSONArray candidates = args.optJSONArray("candidates");
        if (options != null && candidates != null) {
            for (int i = 0; i < candidates.length(); i++) {
                String candidate = candidates.optString(i, "");
                if (!candidate.isEmpty() && options.hasOption(candidate)) {
                    present.put(candidate);
                }
            }
        }
        out.put("options", present);
        // A fleet encounter clears its options while its loot screen is up, so "open, no options" is how
        // the runner tells that screen apart from the dialog's own pages.
        out.put("hasOptions", options != null && options.hasOptions());
        if (plugin instanceof FleetInteractionDialogPluginImpl encounter) {
            out.put("postBattle", postBattle(encounter, sector.getPlayerFleet()));
        }

        if (args.optBoolean("closeCore", false)) {
            // The loot screen's own close path: it confirms what was moved (nothing, here) and calls the
            // encounter's listener, which applies the battle's after-effects and closes the dialog.
            dialog.getVisualPanel().closeCoreUI();
            out.put("closedCore", true);
            out.put("openAfter", currentDialog(sector) != null);
            CoopLog.info(CoopTestHarness.class, "Coop harness closed the core screen on " + out.optString("plugin"));
            return out;
        }
        if (args.optBoolean("dismiss", false)) {
            dialog.dismiss();
            out.put("dismissed", true);
            CoopLog.info(CoopTestHarness.class, "Coop harness dismissed dialog " + out.optString("plugin"));
            return out;
        }
        if (args.has("select")) {
            String select = requiredString(args, "select");
            Object data = optionData(plugin, options, select);
            if (data == null) {
                throw new IllegalArgumentException("no option " + select + " on " + out.optString("plugin"));
            }
            plugin.optionSelected(null, data);
            out.put("selected", select);
            CoopLog.info(CoopTestHarness.class, "Coop harness selected " + select + " on " + out.optString("plugin"));
            InteractionDialogAPI after = currentDialog(sector);
            out.put("openAfter", after != null);
        }
        return out;
    }

    /**
     * What the runner needs after a battle: how many of the player's own ships (not allies') were
     * disabled or destroyed. Declining recovery loses those for good, so the runner leaves that choice
     * to the person. Empty before a battle has been fought; never throws.
     */
    static JSONObject postBattle(FleetInteractionDialogPluginImpl encounter, CampaignFleetAPI player)
            throws JSONException {
        JSONObject out = new JSONObject();
        try {
            Object raw = encounter.getContext();
            if (!(raw instanceof FleetEncounterContext context) || player == null) {
                return out;
            }
            BattleAPI battle = context.getBattle();
            CampaignFleetAPI side = battle == null ? null : battle.getCombinedFor(player);
            DataForEncounterSide ours = null;
            for (DataForEncounterSide data : new DataForEncounterSide[]{context.getWinnerData(), context.getLoserData()}) {
                if (data != null && side != null && data.getFleet() == side) {
                    ours = data;
                }
            }
            if (ours == null) {
                return out;
            }
            JSONArray names = new JSONArray();
            out.put("ownLost", ownLosses(ours.getOwnCasualties(), names));
            out.put("ownLostNames", names);
            out.put("won", context.didPlayerWinLastEngagement());
        } catch (RuntimeException | LinkageError ex) {
            out.put("error", String.valueOf(ex));
        }
        return out;
    }

    /** Own (non-allied) ships disabled or destroyed, with their names added to {@code names}. */
    static int ownLosses(List<FleetMemberData> casualties, JSONArray names) {
        int lost = 0;
        if (casualties == null) {
            return 0;
        }
        for (FleetMemberData data : casualties) {
            FleetMemberAPI member = data == null ? null : data.getMember();
            Status status = data == null ? null : data.getStatus();
            if (member == null || member.isAlly() || (status != Status.DISABLED && status != Status.DESTROYED)) {
                continue;
            }
            lost++;
            if (names != null) {
                names.put(String.valueOf(member.getShipName()));
            }
        }
        return lost;
    }

    /** The option's data for a name: a fleet-encounter OptionId by name, else the string itself. */
    static Object optionData(InteractionDialogPlugin plugin, OptionPanelAPI options, String name) {
        if (options == null) {
            return null;
        }
        if (plugin instanceof FleetInteractionDialogPluginImpl) {
            try {
                FleetInteractionDialogPluginImpl.OptionId id = FleetInteractionDialogPluginImpl.OptionId.valueOf(name);
                if (options.hasOption(id)) {
                    return id;
                }
            } catch (IllegalArgumentException notAnOptionId) {
                // fall through to string option data
            }
        }
        return options.hasOption(name) ? name : null;
    }

    static JSONObject battle(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = requireSector(context);
        CampaignFleetAPI player = requirePlayerFleet(sector);
        CoopConnectionRole role = roleOf(context.pump());
        if (role == CoopConnectionRole.GUEST) {
            throw new IllegalStateException("battle is host-side: a fleet spawned on the guest is swept as an"
                    + " unmirrored NPC");
        }
        if (currentDialog(sector) != null) {
            throw new IllegalStateException("close the open dialog first");
        }
        String faction = optionalString(args, "faction");
        if (faction.isEmpty()) {
            faction = "pirates";
        }
        List<String> variants = new ArrayList<>();
        JSONArray requested = args.optJSONArray("variants");
        if (requested == null || requested.length() == 0) {
            variants.add("kite_Standard");
        } else {
            for (int i = 0; i < requested.length() && i < 10; i++) {
                variants.add(requested.getString(i));
            }
        }
        for (String variant : variants) {
            if (!CoopFleetSnapshotFactory.variantExists(variant)) {
                throw new IllegalArgumentException("no ship variant " + variant);
            }
        }
        CoopTestCombatScript script = CoopTestCombatScript.of(
                args.optDouble("killEnemiesAfter", 6d),
                args.optInt("killPartnerShips", 0),
                args.optDouble("endAfter", 10d),
                System.currentTimeMillis())
                .withUnpauseAtStart(args.optBoolean("unpause", false))
                .withEnemyDamage(args.optDouble("enemyDamage", 1d))
                .withAutoDeploy(args.optBoolean("autoDeploy", false));

        CampaignFleetAPI enemy = Global.getFactory().createEmptyFleet(faction, "Test Bot Raiders", true);
        for (String variant : variants) {
            FleetMemberAPI member = Global.getFactory().createFleetMember(FleetMemberType.SHIP, variant);
            enemy.getFleetData().addFleetMember(member);
            member.getRepairTracker().setCR(member.getRepairTracker().getMaxCR());
        }
        enemy.getFleetData().sort();
        enemy.getMemoryWithoutUpdate().set(SPAWNED_FLAG, true);
        enemy.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_MAKE_HOSTILE, true);
        enemy.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_MAKE_AGGRESSIVE, true);
        LocationAPI location = player.getContainingLocation();
        location.addEntity(enemy);
        enemy.setLocation(player.getLocation().x + 150f, player.getLocation().y);
        enemy.addAssignment(FleetAssignment.INTERCEPT, player, 3f);

        armed = script;
        CoopLog.warn(CoopTestHarness.class, "Coop harness battle: spawned " + enemy.getId() + " (" + faction + ", "
                + variants + ") beside " + player.getId() + "; armed " + script.describe());

        boolean shown = false;
        if (args.optBoolean("open", true)) {
            shown = sector.getCampaignUI().showInteractionDialog(enemy);
        }
        JSONObject out = new JSONObject();
        out.put("fleetId", String.valueOf(enemy.getId()));
        out.put("faction", faction);
        out.put("variants", new JSONArray(variants));
        out.put("dialogShown", shown);
        out.put("script", script.describe());
        return out;
    }

    static JSONObject combatscript(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        if (args.optBoolean("clear", false)) {
            disarm("bridge");
        }
        CoopTestCombatScript script = armedScript();
        JSONObject out = new JSONObject();
        out.put("armed", script != null);
        out.put("state", script == null ? "" : script.describe());
        out.put("lastRun", CoopTestHarnessCombatPlugin.lastRunSummary());
        return out;
    }

    static JSONObject cleanup(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = requireSector(context);
        int removed = 0;
        for (LocationAPI location : allLocations(sector)) {
            for (CampaignFleetAPI fleet : new ArrayList<>(location.getFleets())) {
                if (fleet.getMemoryWithoutUpdate().getBoolean(SPAWNED_FLAG)) {
                    fleet.despawn();
                    removed++;
                }
            }
        }
        disarm("cleanup");
        CoopLog.info(CoopTestHarness.class, "Coop harness cleanup removed " + removed + " fleet(s)");
        JSONObject out = new JSONObject();
        out.put("removed", removed);
        return out;
    }

    // ---- helpers ----------------------------------------------------------------------------------

    static List<LocationAPI> allLocations(SectorAPI sector) {
        List<LocationAPI> out = new ArrayList<>(sector.getStarSystems());
        if (sector.getHyperspace() != null) {
            out.add(sector.getHyperspace());
        }
        return out;
    }

    /** The partner's player fleet as seen here: the published guest mirror on the host, else the tagged mirror. */
    static CampaignFleetAPI partnerFleet(SectorAPI sector) {
        CampaignFleetAPI published = CoopGuestMirrorHandle.current();
        if (published != null) {
            return published;
        }
        for (LocationAPI location : allLocations(sector)) {
            for (CampaignFleetAPI fleet : location.getFleets()) {
                if (fleet != sector.getPlayerFleet() && fleet.getMemoryWithoutUpdate() != null
                        && fleet.getMemoryWithoutUpdate().getBoolean(CoopNpcFleetReplicator.PLAYER_MIRROR_TAG)) {
                    return fleet;
                }
            }
        }
        return null;
    }

    /**
     * A non-flagship member: the one named, or the first when {@code memberId} is blank and
     * {@code required} is false. The flagship is always refused, as the Partner Exchange refuses it.
     */
    static FleetMemberAPI pickMember(CampaignFleetAPI fleet, String memberId, boolean required) {
        if (memberId.isEmpty() && required) {
            throw new IllegalArgumentException("missing required argument memberId");
        }
        for (FleetMemberAPI member : fleet.getFleetData().getMembersListCopy()) {
            if (memberId.isEmpty()) {
                if (!member.isFlagship()) {
                    return member;
                }
                continue;
            }
            if (memberId.equals(member.getId())) {
                if (member.isFlagship()) {
                    throw new IllegalArgumentException("not the flagship: it stays with you");
                }
                return member;
            }
        }
        throw new IllegalArgumentException(memberId.isEmpty()
                ? "no non-flagship ship in the fleet" : "no member " + memberId);
    }

    static InteractionDialogAPI currentDialog(SectorAPI sector) {
        CampaignUIAPI ui = sector.getCampaignUI();
        return ui == null ? null : ui.getCurrentInteractionDialog();
    }

    static HullModSpecAPI hullModSpec(String id) {
        try {
            return Global.getSettings().getHullModSpec(id);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    static <T> Collection<T> nonNull(Collection<T> values) {
        return values == null ? List.of() : values;
    }

    static MutableCharacterStatsAPI requireStats(CoopAgentCommands.Context context) {
        MutableCharacterStatsAPI stats = requireSector(context).getPlayerStats();
        if (stats == null) {
            throw new IllegalStateException("no player stats");
        }
        return stats;
    }

    static CoopConnectionRole roleOf(CoopNetPump pump) {
        if (pump == null || pump.netServiceForBridge() == null) {
            return CoopConnectionRole.NONE;
        }
        CoopConnectionRole role = pump.netServiceForBridge().role();
        return role == null ? CoopConnectionRole.NONE : role;
    }

    static SectorAPI requireSector(CoopAgentCommands.Context context) {
        SectorAPI sector = context == null ? null : context.sector();
        if (sector == null) {
            throw new IllegalStateException("no campaign loaded");
        }
        return sector;
    }

    static CampaignFleetAPI requirePlayerFleet(SectorAPI sector) {
        CampaignFleetAPI player = sector.getPlayerFleet();
        if (player == null) {
            throw new IllegalStateException("no player fleet");
        }
        return player;
    }

    static String requiredString(JSONObject args, String key) {
        String value = args.optString(key, "").trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("missing required argument " + key);
        }
        return value;
    }

    static String optionalString(JSONObject args, String key) {
        String value = args.optString(key, "");
        return value == null ? "" : value.trim();
    }

    /** A whole number within +-bound; a fraction, a string or an out-of-range value is refused. */
    static long boundedLong(JSONObject args, String key, long bound) {
        if (!args.has(key)) {
            throw new IllegalArgumentException("missing required argument " + key);
        }
        Object raw = args.opt(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a number, got " + raw);
        }
        double value = number.doubleValue();
        if (Double.isNaN(value) || Double.isInfinite(value) || value != Math.rint(value)) {
            throw new IllegalArgumentException(key + " must be a whole number, got " + raw);
        }
        if (Math.abs(value) > bound) {
            throw new IllegalArgumentException(key + " must be within +-" + bound + ", got " + raw);
        }
        return (long) value;
    }
}
