package coop.handshake;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import coop.util.CoopLog;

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
 * <p>Wire form: {@code hulls=xxxxxxxxxxxx/n;weapons=...}, categories in a fixed order. Captured once
 * per game launch.
 */
public final class CoopContentFingerprint {

    /** What the manifest carries when the peer's build predates this field. */
    public static final String NOT_REPORTED = "not-reported";

    static final int HASH_CHARS = 12;
    private static String cached;

    private CoopContentFingerprint() {
    }

    /** This game's fingerprint; computed on first use. Never throws. */
    public static synchronized String capture() {
        if (cached == null) {
            try {
                cached = compute(categories(Global.getSettings()));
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
        return out;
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
                        + (other == null ? "missing" : other)
                        + " (the two games loaded different " + e.getKey() + ")");
            }
        }
        for (String key : g.keySet()) {
            if (!h.containsKey(key)) {
                lines.add("content " + key + ": extra on guest");
            }
        }
        return lines;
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
