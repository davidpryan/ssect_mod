package coop.handshake;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import coop.util.CoopLog;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Archon track: what content this game actually loaded, as one short line per category. Two PCs
 * whose {@code mod_info.json} files match can still load different ships or weapons (a hand-edited
 * CSV, a patched jar, a different build of a mod with the same version string); the mod list check
 * cannot see that and the session desyncs later with nothing in the log. This hashes the sorted
 * ids the engine loaded, plus ordnance points and hitpoints for hulls and ordnance points for
 * weapons, so a changed stat shows up as well. No file I/O, so the script sandbox allows it.
 *
 * <p>The {@code rules} category is not content but {@code settings.json}: the values both games
 * apply to something the two players share ({@link #SHARED_RULE_KEYS}). Every mod merges into that
 * file, so a hand-edited value, or a mod whose {@code settings.json} changed under an unchanged
 * version, slips past the mod list check exactly as an edited CSV does.
 *
 * <p>With Nexerelin enabled, a last {@code nexconfig} category does the same for Nexerelin's own
 * config file and LunaLib values ({@link coop.compat.nex.CoopNexConfigRules}), which no
 * {@code settings.json} key covers.
 *
 * <p>Wire form: {@code hulls=xxxxxxxxxxxx/n;weapons=...}, categories in a fixed order. Content and
 * {@code settings.json} are captured once per game launch, the Nexerelin config on every capture.
 */
public final class CoopContentFingerprint {

    /** What the manifest carries when the peer's build predates this field. */
    public static final String NOT_REPORTED = "not-reported";

    static final int HASH_CHARS = 12;

    /**
     * {@code settings.json} values each game applies on its own side to something shared: the
     * colonies' stability and industry cap, upkeep and refunds (what each of you sees on a colony
     * screen); the shared level cap and experience rate; the prices at any market either of you
     * trades at; the storage fee on the shared locker. A mismatch here does not crash anything, it
     * makes the two screens disagree about the same number, which is the divergence this whole
     * check exists to stop at the door. Each key is one vanilla reads through {@code SettingsAPI}
     * (0.98a source: {@code PopulationAndInfrastructure}, {@code PLStatLevel},
     * {@code FleetEncounterContext}, {@code Misc}). Per-player choices are left out on purpose: fleet
     * size, battle size, dev mode and everything cosmetic differ between two honest installs and
     * change nothing the other player sees.
     */
    static final List<String> SHARED_RULE_KEYS = List.of(
            "stabilityBaseValue", "maxIndustries", "overMaxIndustriesPenalty", "industryRefundFraction",
            "industryImproveBase", "baseStabilizeCost", "idleAdminSalaryMult", "minUpkeepMult",
            "upkeepReductionFromInFactionImports",
            "playerMaxLevel", "xpGainMult",
            "profitMarginFlat", "profitMarginMult", "shipWeaponSellPriceMult", "nonEconItemSellPriceMult",
            "storageFreeFraction");

    /** The log line both games write at capture, so a refused pair can see which value differs. */
    static final String RULES_LOG_PREFIX = "Coop shared rules: ";

    /**
     * The category Nexerelin's own config adds ({@code exerelin_config.json} and its LunaLib values,
     * as {@code CoopNexConfigRules} reads them). Present only when Nexerelin is enabled, so a game
     * without it fingerprints exactly as before.
     */
    static final String NEX_CONFIG_CATEGORY = "nexconfig";

    private static String cached;
    /** The Nexerelin config entries last written to the log, so an unchanged set is not relogged. */
    private static List<String> lastNexLogged;

    private CoopContentFingerprint() {
    }

    /**
     * This game's fingerprint. The loaded content and {@code settings.json} are computed on first use;
     * the Nexerelin config is read on every call, because LunaLib lets a player change it mid-game.
     * Never throws.
     */
    public static synchronized String capture() {
        String base = captureBase();
        List<String> nex;
        try {
            nex = coop.compat.nex.CoopNexConfigRules.live();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopContentFingerprint.class, "Coop could not read the Nexerelin config", ex);
            nex = List.of("unavailable");
        }
        if (nex.isEmpty()) {
            return base;
        }
        if (!nex.equals(lastNexLogged)) {
            lastNexLogged = nex;
            CoopLog.info(CoopContentFingerprint.class,
                    coop.compat.nex.CoopNexConfigRules.LOG_PREFIX + String.join(", ", nex));
        }
        return withNexConfig(base, nex);
    }

    /** Pure: {@code base} with the {@link #NEX_CONFIG_CATEGORY} category added; unchanged when empty. */
    static String withNexConfig(String base, List<String> nexEntries) {
        if (nexEntries == null || nexEntries.isEmpty()) {
            return base;
        }
        Map<String, List<String>> nex = new LinkedHashMap<>();
        nex.put(NEX_CONFIG_CATEGORY, nexEntries);
        String part = compute(nex);
        return base == null || base.isEmpty() ? part : base + ";" + part;
    }

    private static String captureBase() {
        if (cached == null) {
            try {
                Map<String, List<String>> categories = categories(Global.getSettings());
                CoopLog.info(CoopContentFingerprint.class,
                        RULES_LOG_PREFIX + String.join(", ", categories.get("rules")));
                cached = compute(categories);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopContentFingerprint.class, "Coop could not fingerprint loaded content", ex);
                cached = "unavailable";
            }
        }
        return cached;
    }

    static Map<String, List<String>> categories(SettingsAPI s) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        out.put("hulls", ids(s.getAllShipHullSpecs(), h -> h.getHullId() + ":" + h.getOrdnancePoints(null)
                + ":" + Math.round(h.getHitpoints())));
        // Not getAllVariantIds: it can include each player's own saved autofit goal variants, which
        // differ between two honest installs and would refuse every connect.
        out.put("weapons", ids(s.getAllWeaponSpecs(), w -> w.getWeaponId() + ":"
                + Math.round(w.getOrdnancePointCost(null))));
        out.put("hullmods", ids(s.getAllHullModSpecs(), h -> h.getId()));
        out.put("wings", ids(s.getAllFighterWingSpecs(), w -> w.getId()));
        out.put("commodities", ids(s.getAllCommoditySpecs(), c -> c.getId()));
        out.put("items", ids(s.getAllSpecialItemSpecs(), i -> i.getId()));
        out.put("industries", ids(s.getAllIndustrySpecs(), i -> i.getId()));
        out.put("factions", ids(s.getAllFactionSpecs(), f -> f.getId()));
        out.put("skills", new ArrayList<>(s.getSkillIds()));
        JSONObject settings = s.getSettingsJSON();
        out.put("rules", rules(settings == null ? key -> null : settings::opt));
        return out;
    }

    /**
     * One {@code key=value} entry per {@link #SHARED_RULE_KEYS} key, in that order; a key the file
     * lacks reads as an empty value on both sides alike. Numbers are written one way whichever way
     * the file spelled them, so {@code 30} and {@code 30.0} agree.
     */
    static List<String> rules(Function<String, Object> settings) {
        List<String> out = new ArrayList<>();
        for (String key : SHARED_RULE_KEYS) {
            String value;
            try {
                value = canonical(settings.apply(key));
            } catch (RuntimeException ex) {
                value = "?";
            }
            out.add(key + "=" + value);
        }
        return out;
    }

    static String canonical(Object value) {
        if (value == null || value == JSONObject.NULL) {
            return "";
        }
        if (value instanceof Number number) {
            double d = number.doubleValue();
            return d == Math.rint(d) && !Double.isInfinite(d) ? Long.toString((long) d) : Double.toString(d);
        }
        if (value instanceof JSONArray array) {
            StringBuilder out = new StringBuilder("[");
            for (int i = 0; i < array.length(); i++) {
                if (i > 0) {
                    out.append(',');
                }
                out.append(canonical(array.opt(i)));
            }
            return out.append(']').toString();
        }
        return String.valueOf(value);
    }

    private static <T> List<String> ids(Collection<T> specs, Function<T, String> id) {
        List<String> out = new ArrayList<>();
        if (specs != null) {
            for (T spec : specs) {
                try {
                    out.add(id.apply(spec));
                } catch (RuntimeException ex) {
                    out.add("?");
                }
            }
        }
        return out;
    }

    /** Pure: one hash per category, order-independent within a category. */
    public static String compute(Map<String, List<String>> categories) {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, List<String>> e : categories.entrySet()) {
            List<String> sorted = new ArrayList<>(e.getValue() == null ? List.of() : e.getValue());
            sorted.replaceAll(v -> v == null ? "" : v);
            sorted.sort(null);
            String hash = CoopChecksum.sha256Text(String.join("\n", sorted)).substring(0, HASH_CHARS);
            if (out.length() > 0) {
                out.append(';');
            }
            out.append(e.getKey()).append('=').append(hash).append('/').append(sorted.size());
        }
        return out.toString();
    }

    /** Pure: the categories that differ, as handshake diff lines. Empty when they match. */
    public static List<String> diff(String host, String guest) {
        List<String> lines = new ArrayList<>();
        if (host == null || guest == null || host.equals(guest)) {
            return lines;
        }
        Map<String, String> h = parse(host);
        Map<String, String> g = parse(guest);
        if (h.isEmpty() || g.isEmpty()) {
            lines.add("content: host=" + host + " guest=" + guest);
            return lines;
        }
        for (Map.Entry<String, String> e : h.entrySet()) {
            String other = g.get(e.getKey());
            if (!e.getValue().equals(other)) {
                lines.add("content " + e.getKey() + ": host=" + e.getValue() + " guest="
                        + (other == null ? "missing" : other) + " (" + reason(e.getKey()) + ")");
            }
        }
        for (String key : g.keySet()) {
            if (!h.containsKey(key)) {
                lines.add("content " + key + ": extra on guest");
            }
        }
        return lines;
    }

    private static String reason(String category) {
        if (NEX_CONFIG_CATEGORY.equals(category)) {
            return "the two games run Nexerelin with different exerelin_config.json or LunaLib values on"
                    + " something you share; each starsector.log lists them on its \""
                    + coop.compat.nex.CoopNexConfigRules.LOG_PREFIX.trim() + "\" line";
        }
        if ("rules".equals(category)) {
            return "the two games' settings.json differ on a value you share; each starsector.log lists"
                    + " them on its \"" + RULES_LOG_PREFIX.trim() + "\" line";
        }
        return "the two games loaded different " + category;
    }

    private static Map<String, String> parse(String fingerprint) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String part : fingerprint.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) {
                return Map.of();
            }
            out.put(part.substring(0, eq), part.substring(eq + 1));
        }
        return out;
    }
}
