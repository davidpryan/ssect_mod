package coop.debug;

import org.json.JSONObject;

import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Who may use the agent bridge and for what (archon-coop/test-bot, the semi-automated test run).
 *
 * <p>The bridge itself only listens on 127.0.0.1, but anything on the machine can reach that, and a
 * web page can make a browser send a line-oriented payload to a loopback port. Two launch-line
 * settings close that:
 *
 * <ul>
 *   <li>{@code -Dcoop.debug.bridge.token=<secret>}: when set, every request must carry
 *       {@code "token":"<secret>"}. {@code coop-mac.sh bridge APP on} writes a fresh random one and
 *       the test runner reads it back from the same launch line, so nothing else on the machine knows
 *       it.</li>
 *   <li>{@code -Dcoop.debug.bridge.verbs=test|all|a,b,c}: the verbs this game answers.
 *       {@code test} is {@link #TEST_VERBS}, the reads and the few presses the test runner needs;
 *       {@code campaign} in a comma list adds {@link #CAMPAIGN_VERBS}, the small reversible edits
 *       the runner's shared-campaign and trade checks make; {@code full} adds {@link #FULL_VERBS},
 *       the expanded run's test-campaign mark, seeding, host options and refit
 *       ({@code coopbot full}); {@code all} (and an absent property, which keeps the upstream MCP
 *       tool working) is every verb. {@code coop-mac.sh bridge both on} writes {@code test,campaign};
 *       {@code bridge both full} writes {@code test,campaign,full}; {@code bridge both basic} writes
 *       {@code test}.</li>
 * </ul>
 *
 * <p>Both are read once, when the bridge is built (a campaign load). Pure apart from
 * {@link #fromSystemProperties()}, so the rules are unit-tested without a game.
 */
public final class CoopBridgeAccess {

    public static final String TOKEN_PROPERTY = "coop.debug.bridge.token";
    public static final String VERBS_PROPERTY = "coop.debug.bridge.verbs";

    /**
     * What the semi-automated test needs and nothing else. Reads, the lobby and dialog presses a
     * player would make, the host-side test battle and its cleanup, the partner teleport (as the
     * ability), pause, a save and the shared-missions read. Left out on purpose: memory writes, cargo and ship grants, wallet,
     * XP and story point edits, net faults, entity spawners and every other QA lever.
     */
    public static final Set<String> TEST_VERBS = Collections.unmodifiableSet(new TreeSet<>(Set.of(
            "hello", "connect", "status", "screen", "harness", "archon", "ships", "feed",
            "lobby", "dialog", "press", "battle", "combatscript", "cleanup", "combat",
            "ability", "pause", "save", "mark", "notice", "moveaway", "screenshot", "screenshotget", "burst",
            "burstget", "missions", "convo")));

    /**
     * The shared-campaign checks ({@code coopbot drive}, steps shared and trade): a bounded wallet,
     * XP or story point change, a Partner Exchange gift, a host standing nudge, a scripted trade at
     * the market this game is docked at, a blueprint, saved design or production order for the shared
     * faction ({@link CoopTestFactionShare}), a vanilla system bounty posted and ended for the
     * shared-missions check, and the reads that check them. The runner undoes each
     * change it makes (XP aside, which vanilla cannot take back). Still left out: memory writes,
     * cargo and ship grants from nowhere, net faults, spawners and every other QA lever.
     */
    public static final Set<String> CAMPAIGN_VERBS = Collections.unmodifiableSet(new TreeSet<>(Set.of(
            "wallet", "xp", "storypoints", "gift", "rep", "intel", "cargo", "market", "dock", "trade",
            "factionshare", "blueprint", "savedesign", "production", "missionseed")));

    /**
     * The expanded run ({@code coopbot full}, {@code coop-mac.sh fulltest}) on top of the campaign
     * list: mark this campaign as a test campaign and seed it with credits, cargo and a few ships
     * ({@link CoopTestSeed}, which also refuses unless the campaign is marked and the partner's game
     * runs on this computer), switch a host rule off and on again the way the Coop Options page does
     * (for the rule-off checks), and add a hullmod to a spare ship (the refit-seen-by-the-partner
     * check). Only {@code coop-mac.sh bridge both full} writes it; {@code bridge both on} does not.
     */
    public static final Set<String> FULL_VERBS = Collections.unmodifiableSet(new TreeSet<>(Set.of(
            "testcampaign", "seed", "option", "refit")));

    /** Verbs a game answers while a battle is on screen; the campaign is not running then. */
    public static final Set<String> COMBAT_VERBS = Collections.unmodifiableSet(new TreeSet<>(Set.of(
            "hello", "combat", "combatscript", "harness", "connect", "notice", "screenshot", "screenshotget",
            "burst", "burstget")));

    private final String token;
    private final Set<String> allowed;
    private final String verbsSetting;

    CoopBridgeAccess(String token, String verbsSetting) {
        this.token = token == null || token.trim().isEmpty() ? null : token.trim();
        this.verbsSetting = verbsSetting == null || verbsSetting.trim().isEmpty()
                ? "all" : verbsSetting.trim().toLowerCase(Locale.ROOT);
        this.allowed = parseVerbs(this.verbsSetting);
    }

    /** No token, every verb: the bridge as it was before this class. */
    public static CoopBridgeAccess open() {
        return new CoopBridgeAccess(null, "all");
    }

    public static CoopBridgeAccess fromSystemProperties() {
        return new CoopBridgeAccess(System.getProperty(TOKEN_PROPERTY), System.getProperty(VERBS_PROPERTY));
    }

    /** Whether a verbs setting names the expanded run's list ({@code full} in a comma list). Pure. */
    public static boolean namesFullList(String setting) {
        if (setting == null) {
            return false;
        }
        for (String part : setting.split(",")) {
            if ("full".equals(part.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /** {@code null} for every verb, otherwise the allowed set. */
    static Set<String> parseVerbs(String setting) {
        if (setting == null || setting.isEmpty() || "all".equals(setting)) {
            return null;
        }
        if ("test".equals(setting)) {
            return TEST_VERBS;
        }
        Set<String> out = new TreeSet<>();
        for (String part : setting.split(",")) {
            String verb = part.trim().toLowerCase(Locale.ROOT);
            if ("test".equals(verb)) {
                out.addAll(TEST_VERBS);
            } else if ("campaign".equals(verb)) {
                out.addAll(CAMPAIGN_VERBS);
            } else if ("full".equals(verb)) {
                out.addAll(FULL_VERBS);
            } else if (!verb.isEmpty()) {
                out.add(verb);
            }
        }
        // hello always answers, so a client can learn what it may ask before it asks.
        out.add("hello");
        return Collections.unmodifiableSet(out);
    }

    public boolean tokenRequired() {
        return token != null;
    }

    /** Whether the verb is on the list; says nothing about the token. */
    public boolean allows(String verb) {
        return allowed == null || allowed.contains(verb);
    }

    /** The allowed verbs, or {@code null} for every verb. */
    public Set<String> allowedVerbs() {
        return allowed;
    }

    /**
     * Why this request may not run, or {@code null} when it may. The token is checked first and its
     * refusal says nothing about the verb, so a caller without it learns nothing about the list.
     */
    public String refusal(JSONObject request, String verb, boolean inCombat) {
        if (token != null) {
            String offered = request == null ? "" : request.optString("token", "");
            if (!sameSecret(token, offered)) {
                return "bad or missing token (this game's bridge needs the token from its launch line)";
            }
        }
        if (!allows(verb)) {
            return "verb '" + verb + "' is not allowed here (" + VERBS_PROPERTY + "=" + verbsSetting + ")";
        }
        if (inCombat && !COMBAT_VERBS.contains(verb)) {
            return "busy: a battle is on screen; only " + COMBAT_VERBS + " answer until it ends";
        }
        return null;
    }

    /** Constant-time comparison, so response timing says nothing about how much of a guess matched. */
    static boolean sameSecret(String expected, String offered) {
        String other = offered == null ? "" : offered;
        int diff = expected.length() ^ other.length();
        for (int i = 0; i < expected.length(); i++) {
            char theirs = i < other.length() ? other.charAt(i) : 0;
            diff |= expected.charAt(i) ^ theirs;
        }
        return diff == 0;
    }

    /** One line for the bridge's armed log line; never prints the token itself. */
    public String describe() {
        return (token == null ? "no token" : "token required") + ", verbs=" + verbsSetting;
    }
}
