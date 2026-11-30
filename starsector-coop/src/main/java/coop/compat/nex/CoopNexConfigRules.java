package coop.compat.nex;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The Nexerelin config values both games apply on their own side to something the two players share,
 * read for the connect check ({@code nexconfig} in {@code CoopContentFingerprint}).
 *
 * <p>Nexerelin reads {@code exerelin_config.json} into {@code exerelin.utilities.NexConfig}'s static
 * fields when the game starts, and with LunaLib installed it then overwrites most of them with the
 * player's LunaLib values ({@code LunaConfigHelper.loadConfigFromLuna}, and again whenever the player
 * changes one in the LunaLib menu). So the fields themselves are what this game is running with,
 * file and LunaLib alike, and that is what is read here, through {@link CoopNexCalls#staticField}
 * (no link against Nexerelin, no file I/O).
 *
 * <p><b>Which values.</b> The same test as the vanilla {@code settings.json} keys: a value one game
 * applies to a number the other player also sees. Prices at a market either player trades at
 * (tariffs, the ship buy price, Prism's prices); what either player's action costs or pays into the
 * shared wallet (agent salaries and the agent cap, fleet requests, insurance, prisoner ransoms, crew
 * and prisoner loot, the credit loss when a colony is lost); colony income and growth under hard
 * mode, which the colony split assumes are equal on both games; the stabilization package, which runs
 * on both games; and the ground battle rules, because a guest's capture is kept by the host. Left out
 * on purpose: everything that only the host's game runs (invasions, diplomacy, alliances, respawns,
 * colony expeditions, the strategic AI: the guest removes those sims), and per-player choices (the
 * directory key, notification filters and popups, the intel queue, dev mode).
 *
 * <p>Field names and types pinned against Nexerelin 0.12.3b ({@code NexConfig} and
 * {@code LunaConfigHelper}). A field that is missing or unreadable is written as {@code ?}, on both
 * games alike if both run the same Nexerelin.
 */
public final class CoopNexConfigRules {

    static final String NEX_CONFIG = "exerelin.utilities.NexConfig";

    /** The log line both games write when the values are read, so a refused pair can compare. */
    public static final String LOG_PREFIX = "Coop Nexerelin config: ";

    /** Field name to its declared type, in the order the log line lists them. */
    static final Map<String, Class<?>> SHARED_FIELDS = fields();

    private CoopNexConfigRules() {
    }

    private static Map<String, Class<?>> fields() {
        Map<String, Class<?>> f = new LinkedHashMap<>();
        // Prices at any market either player trades at.
        f.put("baseTariffMult", float.class);
        f.put("freeMarketTariffMult", float.class);
        f.put("buyShipBasePriceMult", float.class);
        f.put("buyShipRefundFullSP", boolean.class);
        f.put("prismTariff", float.class);
        f.put("prismBlueprintPriceMult", float.class);
        // Costs and payouts that land in the shared wallet.
        f.put("agentBaseSalary", int.class);
        f.put("agentSalaryPerLevel", int.class);
        f.put("maxAgents", int.class);
        f.put("useAgentSpecializations", boolean.class);
        f.put("agentStealAllShips", boolean.class);
        f.put("fleetRequestCostPerFP", float.class);
        f.put("fleetRequestCapMult", float.class);
        f.put("fleetRequestIncrementMult", float.class);
        f.put("playerInsuranceMult", float.class);
        f.put("legacyInsurance", boolean.class);
        f.put("prisonerBaseRansomValue", float.class);
        f.put("prisonerRansomValueIncrementPerLevel", float.class);
        f.put("prisonerRepatriateRepValue", float.class);
        f.put("prisonerLootChancePer10Fp", float.class);
        f.put("crewLootMult", float.class);
        f.put("creditLossOnColonyLossMult", float.class);
        // Colonies both games compute, and the package that runs on both.
        f.put("hardModeColonyIncomeMult", float.class);
        f.put("hardModeColonyGrowthMult", float.class);
        f.put("stabilizePackageEffect", int.class);
        // A guest's own ground battle, whose capture the host keeps.
        f.put("legacyInvasions", boolean.class);
        f.put("allowInvadeStoryCritical", boolean.class);
        f.put("allowInvadeStartingMarkets", boolean.class);
        f.put("groundBattleDamageMult", float.class);
        f.put("groundBattleGarrisonSizeMult", float.class);
        f.put("groundBattleGarrisonXP", float.class);
        f.put("groundBattleInvasionTroopSizeMult", float.class);
        f.put("groundBattleInvasionTroopXP", float.class);
        return java.util.Collections.unmodifiableMap(f);
    }

    /**
     * This game's values as {@code name=value} entries in {@link #SHARED_FIELDS} order, or an empty
     * list when Nexerelin is not enabled. Never throws.
     */
    public static List<String> live() {
        if (!CoopNexBridge.nexEnabled()) {
            return List.of();
        }
        return entries(name -> {
            try {
                return CoopNexCalls.staticField(NEX_CONFIG, name, SHARED_FIELDS.get(name));
            } catch (CoopNexCalls.NexCallException ex) {
                return null;
            }
        });
    }

    /**
     * Pure: one entry per {@link #SHARED_FIELDS} field from {@code read}; {@code null} or a throw is
     * {@code ?}. Numbers are written one way, so {@code 2} and {@code 2.0} agree, and a float is
     * written in its shortest form, so the same value from the JSON file or from LunaLib reads the same.
     */
    static List<String> entries(Function<String, Object> read) {
        List<String> out = new ArrayList<>();
        for (String name : SHARED_FIELDS.keySet()) {
            String value;
            try {
                value = canonical(read.apply(name));
            } catch (RuntimeException ex) {
                value = "?";
            }
            out.add(name + "=" + value);
        }
        return out;
    }

    static String canonical(Object value) {
        if (value == null) {
            return "?";
        }
        if (value instanceof Float || value instanceof Double) {
            // The fields are floats; a double is narrowed the way Nexerelin narrows LunaLib's.
            float f = ((Number) value).floatValue();
            if (Float.isNaN(f) || Float.isInfinite(f)) {
                return String.valueOf(f);
            }
            return f == Math.rint(f) && Math.abs(f) < 1e15f ? Long.toString((long) f) : Float.toString(f);
        }
        return String.valueOf(value);
    }
}
