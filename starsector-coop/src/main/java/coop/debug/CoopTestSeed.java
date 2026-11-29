package coop.debug;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.CommoditySpecAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.fleet.RepairTrackerAPI;
import coop.fleet.CoopFleetSnapshotFactory;
import coop.net.CoopNetPump;
import coop.util.CoopLog;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The expanded test run's set-up verbs ({@code coopbot full}): mark this campaign as a test
 * campaign, then give it money, cargo and a few ships so the run can trade, gift and fight without
 * running dry. On the bridge's {@link CoopBridgeAccess#FULL_VERBS} list only, which only
 * {@code coop-mac.sh bridge both full} writes.
 *
 * <table>
 *   <tr><th>verb</th><th>args</th><th>what</th></tr>
 *   <tr><td>testcampaign</td><td>{mark?}</td><td>read whether this campaign is marked as a test
 *       campaign and what was seeded; with {@code mark: true}, mark it (for good)</td></tr>
 *   <tr><td>seed</td><td>{credits?, commodities?: {id: units}, ships?: [variantId]}</td><td>add
 *       credits, cargo and ready ships to this game's own fleet, within {@link #MAX_CREDITS},
 *       {@link #MAX_UNITS} and {@link #MAX_SHIPS} a call</td></tr>
 * </table>
 *
 * <p>Three gates, each checked on every call ({@link #refusal}):
 * <ol>
 *   <li>A co-op session is live, so the partner's address is known.</li>
 *   <li>The partner's game runs on this computer ({@link CoopTestTools#sameComputer}): a test run is
 *       two copies on one Mac, real play is two computers, so a {@code full} list left on the launch
 *       line of a copy that is then played for real can seed nothing.</li>
 *   <li>For {@code seed}: the campaign carries the test mark. The runner marks it only after the
 *       person said it is a test save or a copy ({@code coop-mac.sh testsave}), and the mark stays in
 *       the save: every later co-op session on it says, in the test tools' orange, that it is a test
 *       campaign ({@link #noticeLines}). A seeded campaign can never pass for a real one.</li>
 * </ol>
 *
 * <p>Every change leaves a WARN {@code Coop harness seed} line, and the save keeps a running total
 * of what was seeded under {@link #SEEDED_KEY}. The pure parts (the gates, the bounds, the notice) are
 * unit-tested without a game.
 */
public final class CoopTestSeed {

    /** Persistent-data key of the mark: the date and how it was set. Stays in the save for good. */
    public static final String MARK_KEY = "coop.testCampaign";
    /** Persistent-data key of the running seeded total, one readable line. */
    public static final String SEEDED_KEY = "coop.testCampaign.seeded";

    /** Most credits one {@code seed} call adds. */
    public static final long MAX_CREDITS = 5_000_000L;
    /** Most units of one commodity one call adds. */
    public static final long MAX_UNITS = 5_000L;
    /** Most ships one call adds. */
    public static final int MAX_SHIPS = 4;
    /** Most different commodities one call names. */
    public static final int MAX_COMMODITIES = 8;

    private CoopTestSeed() {
    }

    static void register(Map<String, CoopAgentCommands.Handler> map) {
        map.put("testcampaign", CoopTestSeed::testcampaign);
        map.put("seed", CoopTestSeed::seed);
    }

    /**
     * Why a mark or a seed may not run, or {@code null} when it may. Pure.
     *
     * @param needMark true for {@code seed}, which also needs the campaign already marked
     */
    public static String refusal(boolean sessionActive, boolean sameComputer, boolean marked, boolean needMark) {
        if (!sessionActive) {
            return "no live co-op session: the test run seeds only once both games are connected";
        }
        if (!sameComputer) {
            return "the partner's game is on another computer: test seeding runs only with both games on this"
                    + " computer, so it never reaches real play";
        }
        if (needMark && !marked) {
            return "this campaign is not marked as a test campaign: the runner marks it first (testcampaign"
                    + " mark=true), and only on a test save or a copy";
        }
        return null;
    }

    /**
     * The feed lines a session on a marked campaign shows, in the test tools' orange; empty for every
     * other campaign. Pure.
     */
    public static List<String> noticeLines(Object mark, Object seeded) {
        if (mark == null || String.valueOf(mark).isBlank()) {
            return List.of();
        }
        String what = seeded == null || String.valueOf(seeded).isBlank() ? ""
                : " A test run gave it " + seeded + ".";
        return List.of("This campaign is marked as a co-op test campaign (" + mark + ")." + what
                + " Keep it for testing; play for real on a save of your own.");
    }

    /** {@link #noticeLines(Object, Object)} for a live sector; empty when it cannot be read. */
    public static List<String> noticeLines(SectorAPI sector) {
        try {
            Map<String, Object> data = sector == null ? null : sector.getPersistentData();
            return data == null ? List.of() : noticeLines(data.get(MARK_KEY), data.get(SEEDED_KEY));
        } catch (RuntimeException | LinkageError ex) {
            return List.of();
        }
    }

    /** The running total after adding this call's amounts to the previous line. Pure. */
    static String addToTotal(String previous, long credits, Map<String, Long> units, int ships) {
        Map<String, Long> total = parseTotal(previous);
        if (credits > 0) {
            total.merge("credits", credits, Long::sum);
        }
        for (Map.Entry<String, Long> entry : units.entrySet()) {
            if (entry.getValue() > 0) {
                total.merge(entry.getKey(), entry.getValue(), Long::sum);
            }
        }
        if (ships > 0) {
            total.merge("ships", (long) ships, Long::sum);
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Long> entry : total.entrySet()) {
            parts.add(entry.getValue() + " " + entry.getKey());
        }
        return String.join(", ", parts);
    }

    /** "1000000 credits, 500 supplies, 2 ships" back into its parts, in order; junk is skipped. Pure. */
    static Map<String, Long> parseTotal(String line) {
        Map<String, Long> out = new LinkedHashMap<>();
        if (line == null || line.isBlank()) {
            return out;
        }
        for (String part : line.split(",")) {
            String[] bits = part.trim().split(" ", 2);
            if (bits.length != 2) {
                continue;
            }
            try {
                out.merge(bits[1].trim(), Long.parseLong(bits[0].trim()), Long::sum);
            } catch (NumberFormatException ex) {
                // A hand-edited or older line: that part is simply not carried over.
            }
        }
        return out;
    }

    /** The commodities to add, validated: at most {@link #MAX_COMMODITIES}, each 1..{@link #MAX_UNITS}. */
    static Map<String, Long> units(JSONObject args) throws JSONException {
        Map<String, Long> out = new LinkedHashMap<>();
        JSONObject raw = args.optJSONObject("commodities");
        if (raw == null) {
            return out;
        }
        Iterator<?> keys = raw.keys();
        while (keys.hasNext()) {
            String id = String.valueOf(keys.next()).trim();
            if (id.isEmpty()) {
                continue;
            }
            if (out.size() >= MAX_COMMODITIES) {
                throw new IllegalArgumentException("at most " + MAX_COMMODITIES + " commodities a call");
            }
            long units = CoopTestHarness.boundedLong(raw, id, MAX_UNITS);
            if (units <= 0) {
                throw new IllegalArgumentException(id + " must be 1.." + MAX_UNITS + " units, got " + units);
            }
            out.put(id, units);
        }
        return out;
    }

    /** The ship variants to add, validated against the count limit (existence is checked live). */
    static List<String> variants(JSONObject args) throws JSONException {
        List<String> out = new ArrayList<>();
        JSONArray raw = args.optJSONArray("ships");
        if (raw == null) {
            return out;
        }
        if (raw.length() > MAX_SHIPS) {
            throw new IllegalArgumentException("at most " + MAX_SHIPS + " ships a call, got " + raw.length());
        }
        for (int i = 0; i < raw.length(); i++) {
            String id = raw.getString(i).trim();
            if (!id.isEmpty()) {
                out.add(id);
            }
        }
        return out;
    }

    // ---- live verbs -----------------------------------------------------------------------------

    private static boolean sessionActive(CoopNetPump pump) {
        return pump != null && pump.gameplaySessionActiveForBridge();
    }

    private static boolean partnerHere(CoopNetPump pump) {
        try {
            coop.net.CoopNetService service = pump == null ? null : pump.netServiceForBridge();
            return service != null && CoopTestTools.sameComputer(service.activePeerAddress());
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    private static JSONObject state(SectorAPI sector, CoopNetPump pump) throws JSONException {
        Map<String, Object> data = sector.getPersistentData();
        Object mark = data == null ? null : data.get(MARK_KEY);
        Object seeded = data == null ? null : data.get(SEEDED_KEY);
        JSONObject out = new JSONObject();
        out.put("marked", mark != null);
        out.put("mark", mark == null ? "" : String.valueOf(mark));
        out.put("seeded", seeded == null ? "" : String.valueOf(seeded));
        out.put("sessionActive", sessionActive(pump));
        out.put("partnerOnThisComputer", partnerHere(pump));
        return out;
    }

    static JSONObject testcampaign(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = CoopTestHarness.requireSector(context);
        CoopNetPump pump = context.pump();
        JSONObject out = state(sector, pump);
        if (!args.optBoolean("mark", false)) {
            return out;
        }
        if (out.getBoolean("marked")) {
            out.put("markedNow", false);
            return out;
        }
        String why = refusal(out.getBoolean("sessionActive"), out.getBoolean("partnerOnThisComputer"), false, false);
        if (why != null) {
            throw new IllegalStateException(why);
        }
        String date = sector.getClock() == null ? "?" : sector.getClock().getDateString();
        String mark = "marked by the full test run on " + date;
        sector.getPersistentData().put(MARK_KEY, mark);
        CoopLog.warn(CoopTestSeed.class, "Coop harness testcampaign: this campaign is now a test campaign (" + mark
                + "); the full test run may seed it");
        JSONObject now = state(sector, pump);
        now.put("markedNow", true);
        return now;
    }

    static JSONObject seed(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = CoopTestHarness.requireSector(context);
        CampaignFleetAPI fleet = CoopTestHarness.requirePlayerFleet(sector);
        CoopNetPump pump = context.pump();
        JSONObject gate = state(sector, pump);
        String why = refusal(gate.getBoolean("sessionActive"), gate.getBoolean("partnerOnThisComputer"),
                gate.getBoolean("marked"), true);
        if (why != null) {
            throw new IllegalStateException(why);
        }
        long credits = args.has("credits") ? CoopTestHarness.boundedLong(args, "credits", MAX_CREDITS) : 0L;
        if (credits < 0) {
            throw new IllegalArgumentException("credits must be 0.." + MAX_CREDITS + ", got " + credits);
        }
        Map<String, Long> units = units(args);
        List<String> variants = variants(args);
        for (String id : units.keySet()) {
            CommoditySpecAPI spec = Global.getSettings().getCommoditySpec(id);
            if (spec == null) {
                throw new IllegalArgumentException("no commodity " + id);
            }
        }
        for (String variant : variants) {
            if (!CoopFleetSnapshotFactory.variantExists(variant)) {
                throw new IllegalArgumentException("no ship variant " + variant);
            }
        }
        if (credits == 0 && units.isEmpty() && variants.isEmpty()) {
            throw new IllegalArgumentException("seed needs credits, commodities or ships");
        }

        CargoAPI cargo = fleet.getCargo();
        JSONObject out = new JSONObject();
        long before = (long) Math.floor(cargo.getCredits().get());
        if (credits > 0) {
            cargo.getCredits().add(credits);
        }
        out.put("creditsBefore", before);
        out.put("creditsAfter", (long) Math.floor(cargo.getCredits().get()));
        JSONObject cargoOut = new JSONObject();
        for (Map.Entry<String, Long> entry : units.entrySet()) {
            cargo.addCommodity(entry.getKey(), entry.getValue());
            cargoOut.put(entry.getKey(), Math.round(cargo.getCommodityQuantity(entry.getKey())));
        }
        out.put("cargo", cargoOut);
        JSONArray added = new JSONArray();
        for (String variant : variants) {
            FleetMemberAPI member = Global.getFactory().createFleetMember(FleetMemberType.SHIP, variant);
            if (member == null) {
                throw new IllegalStateException("the fleet factory returned no ship for " + variant);
            }
            fleet.getFleetData().addFleetMember(member);
            RepairTrackerAPI repair = member.getRepairTracker();
            if (repair != null) {
                repair.setMothballed(false);
                repair.setCR(repair.getMaxCR());
            }
            if (member.getStatus() != null) {
                member.getStatus().repairFully();
            }
            added.put(CoopTestHarness.shipRow(member));
        }
        if (!variants.isEmpty()) {
            fleet.getFleetData().setSyncNeeded();
        }
        out.put("ships", added);
        Object previous = sector.getPersistentData().get(SEEDED_KEY);
        String total = addToTotal(previous == null ? "" : String.valueOf(previous), credits, units, variants.size());
        sector.getPersistentData().put(SEEDED_KEY, total);
        out.put("seededTotal", total);
        CoopLog.warn(CoopTestSeed.class, "Coop harness seed: +" + credits + " credits, " + units + ", ships "
                + variants + " on a marked test campaign; seeded so far: " + total);
        return out;
    }
}
