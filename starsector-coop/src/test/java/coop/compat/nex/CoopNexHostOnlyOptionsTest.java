package coop.compat.nex;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The guest greys out Nexerelin options that need the host's simulation. The option list is the
 * contract with Nexerelin's rules.csv, so it is pinned here: a change to it is a deliberate one.
 */
class CoopNexHostOnlyOptionsTest {

    @Test
    void onlyTheListedOptionsAreTouched() {
        FakePanel panel = new FakePanel("exerelinJoinAlliance", "marketVisitBar", "nex_donateAdmin");
        CoopNexHostOnlyOptions guard = new CoopNexHostOnlyOptions();

        assertEquals(2, guard.apply(panel));

        assertEquals(Set.of("exerelinJoinAlliance", "nex_donateAdmin"), panel.disabled);
        assertEquals(CoopNexHostOnlyOptions.TOOLTIP, panel.appenders.get("nex_donateAdmin"));
        assertFalse(panel.appenders.containsKey("marketVisitBar"));
    }

    @Test
    void aRebuiltOptionGetsItsTooltipBackButOnlyOnce() {
        FakePanel panel = new FakePanel("nex_fleetRequest_main");
        CoopNexHostOnlyOptions guard = new CoopNexHostOnlyOptions();

        guard.apply(panel);
        guard.apply(panel);
        assertEquals(1, panel.appenderCalls, "same build: the appender marks it as done");

        panel.rebuild("nex_fleetRequest_main");
        guard.apply(panel);
        assertEquals(2, panel.appenderCalls, "a click rebuilds the options without our line");
        assertTrue(panel.disabled.contains("nex_fleetRequest_main"));
    }

    @Test
    void anAppenderSomeoneElseAddedIsKept() {
        FakePanel panel = new FakePanel("nex_buyColony");
        panel.appenders.put("nex_buyColony", "Nexerelin's own text");
        CoopNexHostOnlyOptions guard = new CoopNexHostOnlyOptions();

        guard.apply(panel);

        assertEquals("Nexerelin's own text", panel.appenders.get("nex_buyColony"));
        assertTrue(panel.disabled.contains("nex_buyColony"), "still disabled");
    }

    @Test
    void aDialogWithNoneOfThemIsLeftAlone() {
        FakePanel panel = new FakePanel("marketOpenCommDir", "cmsn_askCommission");
        assertEquals(0, new CoopNexHostOnlyOptions().apply(panel));
        assertEquals(Set.of(), panel.disabled);
        assertEquals(0, new CoopNexHostOnlyOptions().apply(null));
    }

    @Test
    void theHostAndAGameWithoutNexerelinAreNeverTouched() {
        CoopNexHostOnlyOptions guard = new CoopNexHostOnlyOptions();
        assertEquals(0, guard.tick(null, false));
        // No sector at all on the guest either: nothing to look at, nothing thrown.
        assertEquals(0, guard.tick(null, true));
    }

    @Test
    void agentActionsThatActOnTheHostsMarketsAreGreyedTheRestStay() {
        // Nexerelin's agent dialog uses its CovertActionDef objects as option data, matched by
        // identity; stand-ins here.
        Object sabotage = new Object();
        Object travel = new Object();
        FakePanel panel = new FakePanel(sabotage, travel, "nex_donateAdmin");
        Map<Object, String> defs = new java.util.IdentityHashMap<>();
        defs.put(sabotage, "sabotageIndustry");

        assertEquals(2, new CoopNexHostOnlyOptions().apply(panel, defs));

        assertTrue(panel.disabled.contains(sabotage));
        assertFalse(panel.disabled.contains(travel), "travel is not in the list");
        assertEquals(CoopNexHostOnlyOptions.AGENT_TOOLTIP, panel.appenders.get(sabotage));
        assertEquals(CoopNexHostOnlyOptions.TOOLTIP, panel.appenders.get("nex_donateAdmin"));
    }

    @Test
    void theAgentListKeepsWhatWorksForOnePlayer() {
        assertEquals(List.of("destabilizeMarket", "sabotageIndustry", "destroyCommodities",
                "instigateRebellion", "infiltrateCell"), CoopNexHostOnlyOptions.AGENT_ACTIONS);
        for (String kept : List.of("travel", "raiseRelations", "lowerRelations", "procureShip",
                "procureEquipment", "findPirateBase", "recruitAgent")) {
            assertFalse(CoopNexHostOnlyOptions.AGENT_ACTIONS.contains(kept), kept);
        }
        assertTrue(CoopNexHostOnlyOptions.AGENT_TOOLTIP.length() < 200);
    }

    @Test
    void theListIsExactlyTheAuditedSet() {
        // Nexerelin 0.12.3 ids, checked against its data/campaign/rules.csv. Agents (covert ops) are
        // deliberately not here: they are a separate decision, see NEXERELIN_COMPAT.md.
        assertEquals(List.of(
                "nex_fleetRequest_main", "nex_configSF_createNew",
                "exerelinJoinAlliance", "exerelinInviteToAlliance", "exerelinMergeAlliance",
                "exerelinMergeAllianceReverse", "exerelinFormAlliance", "exerelinLeaveAlliance",
                "nex_transferMarketMainWithDialog", "nex_buyColony", "nex_cedeColony",
                "nex_grantAutonomy", "nex_revokeAutonomy", "nex_suspendAutonomy",
                "nex_suspendAutonomyRemote",
                "nex_stabilizePackage_main", "nex_donateAdmin"), CoopNexHostOnlyOptions.OPTIONS);
        assertEquals(CoopNexHostOnlyOptions.OPTIONS.size(),
                new LinkedHashSet<>(CoopNexHostOnlyOptions.OPTIONS).size(), "no duplicates");
        assertTrue(CoopNexHostOnlyOptions.TOOLTIP.length() < 200, "a tooltip line, not a page");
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
