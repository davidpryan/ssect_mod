package coop.ui;

import coop.net.CoopConnectionRole;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track: the feed lines a live session starts with, and when they are due. */
class CoopSessionTipsTest {

    private static CoopSessionIntelModel model(CoopConnectionRole role, String state) {
        return new CoopSessionIntelModel(role, state, "Keito", null, null, null, List.of(), null, List.of());
    }

    @Test
    void liveOnlyWithARoleAndAnActiveSession() {
        assertTrue(CoopSessionTips.live(model(CoopConnectionRole.HOST, CoopHudState.STATUS_SESSION_ACTIVE)));
        assertFalse(CoopSessionTips.live(model(CoopConnectionRole.HOST, CoopHudState.STATUS_IN_LOBBY)));
        assertFalse(CoopSessionTips.live(model(CoopConnectionRole.NONE, CoopHudState.STATUS_SESSION_ACTIVE)));
        assertFalse(CoopSessionTips.live(CoopSessionIntelModel.empty()));
        assertFalse(CoopSessionTips.live(null));
    }

    @Test
    void dueOnlyAfterTheSessionHasSettled() {
        CoopSessionTips tips = new CoopSessionTips(() -> 0L);
        CoopSessionIntelModel live = model(CoopConnectionRole.GUEST, CoopHudState.STATUS_SESSION_ACTIVE);
        assertFalse(tips.due(live, 1_000L), "the first live frame starts the wait");
        assertFalse(tips.due(live, 1_000L + CoopSessionTips.SETTLE_MILLIS - 1));
        assertTrue(tips.due(live, 1_000L + CoopSessionTips.SETTLE_MILLIS));
    }

    @Test
    void aDropRestartsTheWait() {
        CoopSessionTips tips = new CoopSessionTips(() -> 0L);
        CoopSessionIntelModel live = model(CoopConnectionRole.GUEST, CoopHudState.STATUS_SESSION_ACTIVE);
        CoopSessionIntelModel dropped = model(CoopConnectionRole.GUEST, CoopHudState.STATUS_RECONNECTING);
        assertFalse(tips.due(live, 0L));
        assertFalse(tips.due(dropped, 2_000L));
        assertFalse(tips.due(live, 3_500L), "live again: a fresh wait from here");
        assertFalse(tips.due(live, 3_500L + CoopSessionTips.SETTLE_MILLIS - 1));
        assertTrue(tips.due(live, 3_500L + CoopSessionTips.SETTLE_MILLIS));
    }

    @Test
    void neverDueInTheLobby() {
        CoopSessionTips tips = new CoopSessionTips(() -> 0L);
        CoopSessionIntelModel lobby = model(CoopConnectionRole.HOST, CoopHudState.STATUS_IN_LOBBY);
        assertFalse(tips.due(lobby, 0L));
        assertFalse(tips.due(lobby, 60_000L));
    }

    @Test
    void hostLinesSayWhereTheRulesAre() {
        List<String> lines = CoopSessionTips.lines(CoopConnectionRole.HOST, "Keito",
                List.of("Fight Alongside", "Follow Partner", "Partner Exchange"), true,
                List.of("one wallet", "experience", "story points"));
        assertEquals(List.of(
                "Co-op is live with Keito. Archon mode is on: you share one wallet, experience and story points.",
                "Co-op abilities on your ability bar: Fight Alongside, Follow Partner and Partner Exchange."
                        + " Hover over one to see what it does.",
                "You set the shared rules: Intel (E), the Coop tag, then Coop Options."), lines);
    }

    @Test
    void guestLinesSayTheHostSetsTheRules() {
        List<String> lines = CoopSessionTips.lines(CoopConnectionRole.GUEST, "", List.of("Partner Exchange"), false, List.of());
        assertEquals("Co-op is live with your partner.", lines.get(0));
        assertEquals("Co-op abilities on your ability bar: Partner Exchange. Hover over one to see what it does.",
                lines.get(1));
        assertEquals("The host sets the shared rules; read them under Intel (E), the Coop tag, then Coop Options.",
                lines.get(2));
    }

    @Test
    void noAbilityLineWhenTheFleetHasNone() {
        assertEquals(2, CoopSessionTips.lines(CoopConnectionRole.GUEST, "Ayo", List.of(), false, List.of()).size());
    }

    @Test
    void aRuleSwitchedOffAloneIsNotNamedAsShared() {
        assertEquals("Co-op is live with Ayo. Archon mode is on: you share one wallet and story points.",
                CoopSessionTips.lines(CoopConnectionRole.HOST, "Ayo", List.of(), true,
                        List.of("one wallet", "story points")).get(0));
        assertEquals("Co-op is live with Ayo. Archon mode is on.",
                CoopSessionTips.lines(CoopConnectionRole.HOST, "Ayo", List.of(), true, List.of()).get(0));
    }
}
