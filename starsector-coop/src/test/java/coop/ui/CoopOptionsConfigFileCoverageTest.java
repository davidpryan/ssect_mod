package coop.ui;

import coop.config.CoopArchonMode;
import coop.config.CoopOptionsPolicy;
import coop.config.CoopOptionsRegistry;
import coop.config.CoopOptionsRegistry.Option;
import coop.config.CoopOptionsStore;
import coop.net.CoopConnectionRole;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #147: every setting on the Coop Options page can also be set from the settings file
 * ({@code saves/common/coop_options.json.data}).
 *
 * <p>The page's rows are built from {@link CoopOptionsRegistry}, so a setting added to the registry
 * (the #146 pause toggles, say) gets its config key, its file round trip and its row in one go. What
 * this test catches is the rest: a row whose key the file layer would refuse or drop, a menu-only
 * block (the shared doctrine) or Archon rule without a file-backed key, a session rule the host's
 * menu change would not write back, and a key missing from the player-facing table in
 * {@code docs/player/INSTALL.md}.
 */
class CoopOptionsConfigFileCoverageTest {

    private static final Path INSTALL_MD = Path.of("").toAbsolutePath().resolve("docs/player/INSTALL.md");

    /** Both file layers in memory; the user file is what the page writes. */
    private static final class MemorySource implements CoopOptionsStore.JsonSource {
        JSONObject common;

        @Override
        public JSONObject shipped() {
            return null;
        }

        @Override
        public JSONObject common() {
            return common;
        }

        @Override
        public boolean writeCommon(JSONObject json) {
            common = json;
            return true;
        }
    }

    /** A view reader with nothing set anywhere: every row at its default. */
    private static final class DefaultReader implements CoopOptionsView.Reader {
        private final boolean withPolicy;

        DefaultReader(boolean withPolicy) {
            this.withPolicy = withPolicy;
        }

        @Override
        public String policyValue(String key) {
            return withPolicy ? CoopOptionsRegistry.require(key).defaultValue() : null;
        }

        @Override
        public boolean policyPending(String key) {
            return false;
        }

        @Override
        public String localValue(String key) {
            return CoopOptionsRegistry.require(key).defaultValue();
        }

        @Override
        public boolean commandLine(String key) {
            return false;
        }

        @Override
        public boolean userFile(String key) {
            return false;
        }
    }

    /**
     * Every key the page can show, in every role and session state, plus the blocks the page draws
     * outside the generic rows (the shared doctrine) and the Archon rule lists.
     */
    private static Set<String> menuKeys() {
        Set<String> keys = new LinkedHashSet<>();
        for (CoopConnectionRole role : CoopConnectionRole.values()) {
            for (boolean session : new boolean[] {false, true}) {
                for (boolean withPolicy : new boolean[] {false, true}) {
                    CoopOptionsView view = CoopOptionsView.of(role, session, new DefaultReader(withPolicy));
                    for (CoopOptionsView.Section section : view.sections()) {
                        for (CoopOptionsView.Row row : section.rows()) {
                            keys.add(row.key());
                        }
                    }
                }
            }
        }
        keys.add(CoopOptionsRegistry.JOINT_DOCTRINE);
        keys.addAll(CoopOptionsView.ARCHON_SECTION_ORDER);
        keys.addAll(CoopArchonMode.COVERED_ORDER);
        return keys;
    }

    /** A valid value for {@code option} that is not its default, so a round trip proves something. */
    private static String otherValue(Option option) {
        String def = option.defaultValue();
        switch (option.type()) {
            case BOOL:
                return Boolean.parseBoolean(def) ? "false" : "true";
            case INT:
                return String.valueOf(String.valueOf(option.max()).equals(def) ? option.min() : option.max());
            case ENUM:
                for (String allowed : option.allowedValues()) {
                    if (!allowed.equalsIgnoreCase(def)) {
                        return allowed;
                    }
                }
                return def;
            case STRING:
            default:
                return CoopOptionsRegistry.JOINT_DOCTRINE.equals(option.key())
                        ? "JD1|30|30|STEADY|1|1" : "copied-" + option.key();
        }
    }

    @Test
    void thePageShowsSettings() {
        assertTrue(menuKeys().size() > 40, "the page should list dozens of settings: " + menuKeys());
    }

    @Test
    void everyMenuSettingHasAFileBackedConfigKey() {
        Set<String> fileBacked = new LinkedHashSet<>();
        for (Option option : CoopOptionsRegistry.fileBackedOptions()) {
            fileBacked.add(option.key());
        }
        List<String> missing = new ArrayList<>();
        for (String key : menuKeys()) {
            Option option = CoopOptionsRegistry.option(key);
            if (option == null || option.dOnly() || !fileBacked.contains(key)) {
                missing.add(key);
            }
        }
        assertTrue(missing.isEmpty(), "menu settings with no settings-file key: " + missing);
    }

    @Test
    void everyMenuSettingRoundTripsThroughTheSettingsFile() {
        MemorySource source = new MemorySource();
        CoopOptionsStore writer = new CoopOptionsStore(source, key -> null);
        Map<String, String> expected = new LinkedHashMap<>();
        for (String key : menuKeys()) {
            Option option = CoopOptionsRegistry.require(key);
            String value = otherValue(option);
            boolean written = option.tier() == CoopOptionsRegistry.Tier.POLICY
                    ? writer.writeNewCampaignDefault(key, value)
                    : writer.writeOverride(key, value);
            assertTrue(written, key + " was not written to the settings file");
            expected.put(key, value);
        }

        // A fresh store over the same file: what the game reads at its next start, or on another PC.
        CoopOptionsStore reader = new CoopOptionsStore(source, key -> null);
        for (Map.Entry<String, String> entry : expected.entrySet()) {
            assertEquals(entry.getValue(), reader.string(entry.getKey()), entry.getKey());
            assertEquals(CoopOptionsStore.Source.COMMON, reader.sourceOf(entry.getKey()), entry.getKey());
        }

        // And the session rules in it seed a new campaign.
        Map<String, Object> save = new HashMap<>();
        CoopOptionsPolicy policy = new CoopOptionsPolicy(() -> true, () -> save);
        assertTrue(policy.ensureSeeded(reader));
        for (Map.Entry<String, String> entry : expected.entrySet()) {
            if (CoopOptionsPolicy.isPolicyKey(entry.getKey())) {
                assertEquals(entry.getValue(), policy.effective(entry.getKey()), entry.getKey());
            }
        }
    }

    @Test
    void aNewCampaignDefaultIsRefusedForKeysThatAreNotSessionRules() {
        MemorySource source = new MemorySource();
        CoopOptionsStore store = new CoopOptionsStore(source, key -> null);
        assertFalse(store.writeNewCampaignDefault(CoopOptionsRegistry.HUD_CORNER, "BL"));
        assertFalse(store.writeNewCampaignDefault(CoopOptionsRegistry.NEW_GAME_SEED, "123"));
        assertFalse(store.writeNewCampaignDefault("coop.noSuchSetting", "true"));
        assertEquals(null, source.common);
    }

    @Test
    void aNullNewCampaignDefaultDropsTheKeyAndKeepsTheRest() throws Exception {
        MemorySource source = new MemorySource();
        source.common = new JSONObject()
                .put(CoopOptionsRegistry.SHARED_XP, false)
                .put(CoopOptionsRegistry.HUD_CORNER, "BL")
                .put("coop.fromANewerBuild", "kept");
        CoopOptionsStore store = new CoopOptionsStore(source, key -> null);
        assertTrue(store.writeNewCampaignDefault(CoopOptionsRegistry.SHARED_XP, null));
        assertFalse(source.common.has(CoopOptionsRegistry.SHARED_XP));
        assertEquals("BL", source.common.getString(CoopOptionsRegistry.HUD_CORNER));
        assertEquals("kept", source.common.getString("coop.fromANewerBuild"));
    }

    @Test
    void badKeysAndValuesInTheFileFallBackToDefaultsWithoutThrowing() throws Exception {
        MemorySource source = new MemorySource();
        JSONObject bad = new JSONObject().put("coop.noSuchSetting", true).put("not even coop", 3);
        for (String key : menuKeys()) {
            Option option = CoopOptionsRegistry.require(key);
            if (option.type() != CoopOptionsRegistry.Type.STRING) {
                bad.put(key, "definitely-not-valid");
            }
        }
        source.common = bad;
        CoopOptionsStore store = new CoopOptionsStore(source, key -> null);
        for (String key : menuKeys()) {
            Option option = CoopOptionsRegistry.require(key);
            if (option.type() == CoopOptionsRegistry.Type.STRING) {
                continue;
            }
            String value = assertDoesNotThrow(() -> store.string(key), key);
            assertEquals(option.defaultValue(), value, key);
        }
        Map<String, Object> save = new HashMap<>();
        CoopOptionsPolicy policy = new CoopOptionsPolicy(() -> true, () -> save);
        assertDoesNotThrow(() -> policy.ensureSeeded(store));
    }

    @Test
    void everyMenuSettingIsInThePlayerTable() throws IOException {
        String text = Files.readString(INSTALL_MD, StandardCharsets.UTF_8);
        Set<String> documented = new LinkedHashSet<>();
        Matcher matcher = Pattern.compile("(?m)^\\| `(coop\\.[^`]+)` \\|").matcher(text);
        while (matcher.find()) {
            documented.add(matcher.group(1));
        }
        List<String> missing = new ArrayList<>();
        for (String key : menuKeys()) {
            if (!documented.contains(key)) {
                missing.add(key);
            }
        }
        assertTrue(missing.isEmpty(), "docs/player/INSTALL.md \"Every setting\" has no row for " + missing);
    }
}
