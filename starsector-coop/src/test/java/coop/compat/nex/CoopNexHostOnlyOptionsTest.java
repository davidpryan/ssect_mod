package coop.compat.nex;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The guest greys out only the Nexerelin option that still cannot reach the host's game: creating a
 * player task group. Every other one is sent to the host ({@link CoopNexActions}); the list is the
 * contract, so it is pinned.
 */
class CoopNexHostOnlyOptionsTest {

    @Test
    void onlyTheTaskGroupOptionIsStillHostOnly() {
        assertEquals(List.of("nex_configSF_createNew"), CoopNexHostOnlyOptions.OPTIONS);
        assertTrue(CoopNexHostOnlyOptions.TOOLTIP.length() < 200, "a tooltip line, not a page");
    }

    @Test
    void everyOptionThatUsedToBeGreyedIsNowSentToTheHost() {
        // The options this class greyed before william's 2026-11-29 answer. Each is now either a
        // forwarding row's option (or the menu leading to one) and must not be greyed.
        FakePanel panel = new FakePanel("nex_fleetRequest_main", "exerelinJoinAlliance",
                "exerelinInviteToAlliance", "exerelinMergeAlliance", "exerelinMergeAllianceReverse",
                "exerelinFormAlliance", "exerelinLeaveAlliance", "nex_transferMarketMainWithDialog",
                "nex_buyColony", "nex_cedeColony", "nex_grantAutonomy", "nex_revokeAutonomy",
                "nex_suspendAutonomy", "nex_suspendAutonomyRemote", "nex_stabilizePackage_main",
                "nex_donateAdmin");

        assertEquals(0, new CoopNexHostOnlyOptions().apply(panel));
        assertEquals(Set.of(), panel.disabled);
    }

    @Test
    void theTaskGroupOptionIsGreyedWithItsLine() {
        FakePanel panel = new FakePanel("nex_configSF_createNew", "marketVisitBar");

        assertEquals(1, new CoopNexHostOnlyOptions().apply(panel));

        assertEquals(Set.of("nex_configSF_createNew"), panel.disabled);
        assertEquals(CoopNexHostOnlyOptions.TOOLTIP, panel.appenders.get("nex_configSF_createNew"));
        assertFalse(panel.appenders.containsKey("marketVisitBar"));
    }

    @Test
    void aRebuiltOptionGetsItsTooltipBackButOnlyOnce() {
        FakePanel panel = new FakePanel("nex_configSF_createNew");
        CoopNexHostOnlyOptions guard = new CoopNexHostOnlyOptions();

        guard.apply(panel);
        guard.apply(panel);
        assertEquals(1, panel.appenderCalls, "same build: the appender marks it as done");

        panel.rebuild("nex_configSF_createNew");
        guard.apply(panel);
        assertEquals(2, panel.appenderCalls, "a click rebuilds the options without our line");
        assertTrue(panel.disabled.contains("nex_configSF_createNew"));
    }

    @Test
    void anAppenderSomeoneElseAddedIsKept() {
        FakePanel panel = new FakePanel("nex_configSF_createNew");
        panel.appenders.put("nex_configSF_createNew", "Nexerelin's own text");

        new CoopNexHostOnlyOptions().apply(panel);

        assertEquals("Nexerelin's own text", panel.appenders.get("nex_configSF_createNew"));
        assertTrue(panel.disabled.contains("nex_configSF_createNew"), "still disabled");
    }

    @Test
    void theHostAndAGameWithoutNexerelinAreNeverTouched() {
        CoopNexHostOnlyOptions guard = new CoopNexHostOnlyOptions();
        assertEquals(0, guard.tick(null, false));
        assertEquals(0, guard.tick(null, true));
        assertEquals(0, guard.apply(null));
    }

    private static final class FakePanel implements CoopNexHostOnlyOptions.Panel {
        final Set<Object> present = new HashSet<>();
        final Set<Object> disabled = new HashSet<>();
        final Map<Object, String> appenders = new HashMap<>();
        int appenderCalls;

        FakePanel(Object... ids) {
            present.addAll(List.of(ids));
        }

        void rebuild(Object... ids) {
            present.clear();
            disabled.clear();
            appenders.clear();
            present.addAll(List.of(ids));
        }

        @Override
        public boolean hasOption(Object id) {
            return present.contains(id);
        }

        @Override
        public void disable(Object id) {
            disabled.add(id);
        }

        @Override
        public boolean hasTooltipAppender(Object id) {
            return appenders.containsKey(id);
        }

        @Override
        public void addTooltipLine(Object id, String text) {
            appenderCalls++;
            appenders.put(id, text);
        }
    }
}
