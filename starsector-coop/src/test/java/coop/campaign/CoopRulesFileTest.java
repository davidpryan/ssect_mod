package coop.campaign;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the shipped {@code data/campaign/rules.csv}, which nothing else can check: the engine reads
 * it at data-load time, ten seconds before any mod code runs, and a mistake in it either throws
 * during loading or - worse - silently drops a row.
 *
 * <p>Two things are asserted. First the file's own invariants, which the header comment spells out
 * and which the engine enforces with a {@code RuntimeException}: seven columns per row, and no id
 * used twice. Duplicate ids are the trap worth a test, because our comment rows are <em>quoted</em>
 * and so survive the CSV parser and occupy an id - two identical comment lines anywhere in the file
 * are a hard load failure that no amount of reading the diff makes obvious.
 *
 * <p>Then the guest gates. The commission options are removed by one guest-only row (see
 * {@link #COMMISSION_REMOVER}). The Galatia Academy gate: every root entry into the story chain has to be present as a
 * replacement row carrying {@link CoopStoryChainGate#GUEST_RULE_CONDITION}, with the vanilla
 * conditions it was copied from still in place, so the row is unreachable on a guest and byte-for-byte
 * vanilla on the host. A sample of each row's vanilla conditions is listed here rather than the whole
 * set: enough that dropping one while transcribing is caught, without pinning prose the next game
 * version may reword.
 */
class CoopRulesFileTest {

    private static final Path RULES = Path.of("data", "campaign", "rules.csv");

    /** Every academy root entry, mapped to vanilla conditions that must have survived the copy. */
    private static final Map<String, List<String>> ACADEMY_GATE = academyGate();

    /**
     * The one row that withholds the commission options on a guest. It removes them rather than
     * replacing the rows that add them: Nexerelin ships {@code cmsn_askForCommissionOpt} and
     * {@code cmsn_resignCommissionOpt} under the vanilla ids with its own conditions, and the co-op
     * mod loads after it, so a replacement row would silently drop Nexerelin's version on the host.
     */
    private static final String COMMISSION_REMOVER = "coopGuestNoCommissionOpts";

    /** The vanilla (and Nexerelin) rows that offer the two options; the mod must not replace them. */
    private static final List<String> COMMISSION_OFFER_ROWS =
            List.of("cmsn_askForCommissionOpt", "cmsn_resignCommissionOpt");

    private static Map<String, List<String>> academyGate() {
        Map<String, List<String>> gate = new LinkedHashMap<>();
        gate.put("goToTheGABarEventOption",
                List.of("$global.daysSinceStart > 150", "!$player.metBaird", "RollProbability 0.2"));
        gate.put("goToGA_barEvent",
                List.of("$option == goToGA_barEvent"));
        gate.put("gaAddOptionMeetProvost",
                List.of("$id == station_galatia_academy", "!$player.metBaird"));
        gate.put("gaIntro2surveyOpen",
                List.of("$option == surveyPerform", "!$global.gaIntro2found", "RollProbability 0.3 score:1000"));
        gate.put("gaDHOhookStart",
                List.of("!$global.gaDHO_didInvite", "$market.daysExisted > 120",
                        "$global.daysSinceStart > 600", "RollProbability 0.3"));
        gate.put("gaDHOhookStartDev",
                List.of("!$global.gaDHO_didInvite", "$global.isDevMode"));
        gate.put("gaDHOjustFoundArrayStart",
                List.of("$oneslaughtSensorArray score:100", "!$global.gaDHO_inProgress"));
        gate.put("hamatsu_PostShipRecoverySpecial",
                List.of("$srs_memberId == hamatsu score:1000"));
        gate.put("gaDevMenuOption",
                List.of("$id == station_galatia_academy", "$global.isDevMode"));
        return gate;
    }

    @Test
    void everyRowHasTheSevenColumnsTheLoaderExpects() throws IOException {
        List<List<String>> rows = rows();

        assertEquals(List.of("id", "trigger", "conditions", "script", "text", "options", "notes"),
                rows.get(0), "header");
        for (List<String> row : rows) {
            assertEquals(7, row.size(), "wrong column count in row starting " + row.get(0));
        }
    }

    @Test
    void noIdIsUsedTwice() throws IOException {
        Set<String> seen = new LinkedHashSet<>();
        List<String> duplicates = new ArrayList<>();
        for (List<String> row : rows()) {
            String id = row.get(0);
            if (id.isEmpty()) {
                // An all-empty row is dropped by the loader; that is what our spacer lines are.
                continue;
            }
            if (!seen.add(id)) {
                duplicates.add(id);
            }
        }
        assertEquals(List.of(), duplicates,
                "duplicate ids are a RuntimeException at data load; quoted comment rows count as ids");
    }

    @Test
    void everyAcademyRootEntryIsGatedOnTheGuestFlag() throws IOException {
        assertGated(ACADEMY_GATE);
    }

    @Test
    void academyBarConversationKeepsTheRc5StoryFlag() throws IOException {
        List<String> barConversation = rows().stream()
                .filter(row -> "goToGA_barEvent".equals(row.get(0)))
                .findFirst().orElseThrow();

        assertFalse(barConversation.get(2).contains("GenGAIntroAcademician"));
        assertEquals(List.of("BeginConversation ga_recruiter", "$player.metIscare = true"),
                barConversation.get(3).lines().toList());
    }

    @Test
    void testStartUsesTheSameDifficultyRoutingAsRc5Careers() throws IOException {
        List<String> zigguratStart = rows().stream()
                .filter(row -> "coopZigguratPicked".equals(row.get(0)))
                .findFirst().orElseThrow();

        assertTrue(zigguratStart.get(2).lines().anyMatch("!$extendedMode"::equals));
        assertTrue(zigguratStart.get(3).lines().anyMatch("FireBest NGCSelectDifficulty"::equals));
    }

    /**
     * Red-team P1-5. The commission mirror's whole model is "the host signs, the guest reads one
     * memory key"; nothing enforced it, so a guest could dock at any faction market and take a
     * commission through vanilla, giving it a private salary, private bounties, and an
     * {@code $fcm_faction} its own intel would later clear out from under the mirrored value.
     */
    @Test
    void bothCommissionOptionsAreRemovedOnTheGuestOnly() throws IOException {
        List<String> row = rows().stream()
                .filter(r -> COMMISSION_REMOVER.equals(r.get(0)))
                .findFirst().orElseThrow(() -> new AssertionError("no " + COMMISSION_REMOVER + " row"));

        assertEquals("PopulateOptions", row.get(1));
        List<String> conditions = row.get(2).lines().map(String::trim).toList();
        assertTrue(conditions.contains("$isPerson"), "only person conversations offer a commission");
        // The flag itself, not its negation: this row must fire on the guest and nowhere else.
        assertTrue(conditions.contains(CoopStoryChainGate.GUEST_RULE_CONDITION.substring(1)),
                "the remover must run only where the guest flag is set");
        assertFalse(conditions.contains(CoopStoryChainGate.GUEST_RULE_CONDITION));
        assertEquals("", row.get(5), "the remover must not offer options of its own");
    }

    /**
     * The Nexerelin clash. With both mods on, a row here under a vanilla commission id replaces
     * Nexerelin's row too (same id, later mod wins), and the host loses Nexerelin's commission
     * checks ({@code Nex_Commission personCanGiveCommission}).
     */
    @Test
    void theCommissionOfferRowsAreLeftToVanillaAndNexerelin() throws IOException {
        Set<String> ids = new LinkedHashSet<>();
        for (List<String> row : rows()) {
            ids.add(row.get(0));
        }
        for (String id : COMMISSION_OFFER_ROWS) {
            assertFalse(ids.contains(id), id + " is replaced, which also replaces Nexerelin's row");
        }
    }

    @Test
    void theGatedOptionIdsTheLogNamesAreTheOnesTheCsvActuallyWithholds() throws IOException {
        List<String> script = rows().stream()
                .filter(r -> COMMISSION_REMOVER.equals(r.get(0)))
                .findFirst().orElseThrow().get(3).lines().map(String::trim).toList();
        for (String optionId : CoopStoryChainGate.GUEST_GATED_OPTIONS) {
            assertTrue(script.contains("RemoveOption " + optionId),
                    "the log names " + optionId + " but the remover does not remove it");
        }
        assertEquals(CoopStoryChainGate.GUEST_GATED_OPTIONS.size(), script.size(),
                "the remover removes something the log does not name");
    }

    private static void assertGated(Map<String, List<String>> gate) throws IOException {
        Map<String, String> conditionsById = new LinkedHashMap<>();
        for (List<String> row : rows()) {
            conditionsById.put(row.get(0), row.get(2));
        }

        for (Map.Entry<String, List<String>> entry : gate.entrySet()) {
            String id = entry.getKey();
            String conditions = conditionsById.get(id);
            assertNotNull(conditions, "no row replaces vanilla rule " + id);
            assertTrue(conditions.lines().map(String::trim)
                            .anyMatch(CoopStoryChainGate.GUEST_RULE_CONDITION::equals),
                    id + " is not gated on " + CoopStoryChainGate.GUEST_RULE_CONDITION);
            for (String vanilla : entry.getValue()) {
                assertTrue(conditions.lines().map(String::trim).anyMatch(vanilla::equals),
                        id + " lost the vanilla condition '" + vanilla + "', so the host path changed");
            }
        }
    }

    @Test
    void theGuestConditionIsSpeltTheWayTheFlagIsPublished() {
        // The rules engine reads sector memory under $global, and the leading $ is part of the key.
        assertEquals("!$global." + CoopStoryChainGate.GUEST_MEMORY_FLAG.substring(1),
                CoopStoryChainGate.GUEST_RULE_CONDITION);
    }

    /**
     * The mod's rules.csv, parsed. Quoted fields may span lines and may contain commas and doubled
     * quotes, so this is a real CSV reader rather than a split on commas.
     */
    private static List<List<String>> rows() throws IOException {
        String text = Files.readString(RULES, StandardCharsets.UTF_8);
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(field.toString());
                field.setLength(0);
            } else if (c == '\n') {
                row.add(field.toString());
                field.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else if (c != '\r') {
                field.append(c);
            }
        }
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }
}
