package coop.campaign;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The shipped {@code abilities.csv} rows for the co-op buttons, checked against the files the game
 * loads them from. A typo in a plugin class or an icon path compiles and passes every other test,
 * and the game then drops the ability or shows an empty square. The ability classes themselves are
 * not loaded here (their vanilla base classes reach for {@code Global} when loaded).
 */
class CoopAbilityRowsTest {

    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final List<String> COLUMNS = List.of("name", "id", "type", "tags", "activationDays",
            "activationCooldown", "durationDays", "deactivationDays", "deactivationCooldown",
            "unlockedAtStart", "defaultForAIFleet", "musicSuppression", "uiOn", "uiOff", "uiLoop",
            "worldOn", "worldOff", "worldLoop", "icon", "plugin", "ai", "desc", "sortOrder");

    private static Map<String, Map<String, String>> rows() throws Exception {
        List<String> lines = Files.readAllLines(ROOT.resolve("data/campaign/abilities.csv"));
        assertEquals(String.join(",", COLUMNS), lines.get(0), "column order is what the game reads");
        Map<String, Map<String, String>> out = new HashMap<>();
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank()) {
                continue;
            }
            String[] cells = line.split(",", -1);
            assertEquals(COLUMNS.size(), cells.length, "no commas inside a cell: " + line);
            Map<String, String> row = new HashMap<>();
            for (int i = 0; i < cells.length; i++) {
                row.put(COLUMNS.get(i), cells[i]);
            }
            out.put(row.get("id"), row);
        }
        return out;
    }

    @Test
    void everyCoopRowPointsAtARealPluginAndAnIconTheGameLoads() throws Exception {
        String settings = Files.readString(ROOT.resolve("data/config/settings.json"));
        Map<String, Map<String, String>> rows = rows();
        assertEquals(java.util.Set.of("coop_ally", "coop_follow", "coop_exchange", "coop_teleport"),
                rows.keySet());
        for (Map<String, String> row : rows.values()) {
            String plugin = row.get("plugin");
            assertTrue(Files.exists(ROOT.resolve("src/main/java/" + plugin.replace('.', '/') + ".java")),
                    "plugin class " + plugin);
            String icon = row.get("icon");
            assertTrue(Files.exists(ROOT.resolve(icon)), "icon " + icon);
            assertTrue(settings.contains("\"" + row.get("id") + "\":\"" + icon + "\""),
                    "settings.json loads " + icon);
        }
    }

    @Test
    void teleportIsAOneShotWithADayOfCooldown() throws Exception {
        Map<String, String> row = rows().get(CoopTeleportAbility.ABILITY_ID);
        assertEquals("coop.campaign.CoopTeleportAbility", row.get("plugin"));
        assertEquals("DURATION", row.get("type"));
        // No activation, duration or deactivation time: the press turns itself off at once, which
        // is what starts the cooldown and what CoopTeleportAbility's refund relies on.
        assertEquals("", row.get("activationDays"));
        assertEquals("", row.get("durationDays"));
        assertEquals("", row.get("deactivationDays"));
        // BaseDurationAbility.getCooldownDays() reads deactivationCooldown.
        assertEquals("1", row.get("deactivationCooldown"));
        assertEquals("TRUE", row.get("unlockedAtStart"));
        assertEquals("FALSE", row.get("defaultForAIFleet"));
    }
}
