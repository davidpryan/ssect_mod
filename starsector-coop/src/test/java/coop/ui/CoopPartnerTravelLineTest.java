package coop.ui;

import coop.fleet.CoopPartnerTravel;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fork #72: the partner line and the Coop Partner entry say what the partner's fleet is running. */
class CoopPartnerTravelLineTest {

    private static final String DOT = CoopHudState.SEPARATOR_DOT;

    private static CoopPartnerStatus flying(Set<String> running) {
        return withActivity(CoopPartnerStatus.Activity.NONE, "", running);
    }

    private static CoopPartnerStatus withActivity(CoopPartnerStatus.Activity activity, String detail,
                                                  Set<String> running) {
        return new CoopPartnerStatus("Alice", true, "corvus", "Corvus", false, true, 3_120f, 45f,
                activity, detail, "", 14, 182, CoopPartnerTravel.describe(running));
    }

    @Test
    void followingYouComesFirstThenTheBurnThenRunningDark() {
        assertEquals("following you, sustained burn, running dark",
                CoopPartnerTravel.describe(Set.of("go_dark", "sustained_burn", "coop_follow")));
        assertEquals("emergency burn", CoopPartnerTravel.describe(Set.of("emergency_burn", "sustained_burn")));
        assertEquals("", CoopPartnerTravel.describe(Set.of("sensor_burst")));
        assertEquals("", CoopPartnerTravel.describe(null));
    }

    @Test
    void theHudLineCarriesItWhileThePartnerIsFlying() {
        assertEquals("Partner Alice" + DOT + "Corvus, 3.1k su NE" + DOT + "following you, running dark"
                        + DOT + "14 ships",
                flying(Set.of("coop_follow", "go_dark")).hudLine(DOT));
    }

    @Test
    void aBattleOrADialogSaysMoreThanABurn() {
        String line = withActivity(CoopPartnerStatus.Activity.IN_DIALOG, "Jangala", Set.of("coop_follow"))
                .hudLine(DOT);

        assertTrue(line.contains("at Jangala"));
        assertFalse(line.contains("following"));
    }

    @Test
    void nothingRunningLeavesTheLineAsItWas() {
        CoopPartnerStatus quiet = flying(Set.of());
        CoopPartnerStatus old = new CoopPartnerStatus("Alice", true, "corvus", "Corvus", false, true, 3_120f,
                45f, CoopPartnerStatus.Activity.NONE, "", "", 14, 182);

        assertEquals(old.hudLine(DOT), quiet.hudLine(DOT));
        assertEquals("Flying.", quiet.activitySentence());
    }

    @Test
    void theIntelSentenceReadsAsASentence() {
        assertEquals("Following you.", flying(Set.of("coop_follow")).activitySentence());
        assertEquals("On sustained burn.", flying(Set.of("sustained_burn")).activitySentence());
        assertEquals("Following you, on emergency burn and running dark.",
                flying(Set.of("coop_follow", "emergency_burn", "go_dark")).activitySentence());
    }

    @Test
    void followPartnerRidesTheTickAndGetsItsOwnLabel() {
        assertEquals(Set.of("coop_follow"), CoopPartnerTravel.decode(CoopPartnerTravel.encode(Set.of("coop_follow"))));
        assertEquals("Following you", CoopPartnerTravel.label("coop_follow", "Follow Partner"));
        assertEquals("Sustained burn", CoopPartnerTravel.label("sustained_burn", "Sustained Burn"));
        assertEquals("", CoopPartnerTravel.label("go_dark", " "));
    }

    @Test
    void signalsWithoutTravelCarryAnEmptySet() {
        CoopPartnerSignals signals = new CoopPartnerSignals(null, true, "Alice", "", "");

        assertEquals(Set.of(), signals.travel());
    }
}
