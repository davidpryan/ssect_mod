package coop.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track: the Cooperative Combat contract and the flagship deploy window. */
class CoopPartnerPilotTest {

    @Test
    void deployCheckWaitsForTheAlliedAdmiral() {
        assertFalse(CoopPartnerPilot.shouldCheckDeploy(1f, false, true));
        assertTrue(CoopPartnerPilot.shouldCheckDeploy(4f, false, true));
    }

    @Test
    void deployCheckRunsOnceAndNotLate() {
        assertFalse(CoopPartnerPilot.shouldCheckDeploy(6f, true, true));
        assertFalse(CoopPartnerPilot.shouldCheckDeploy(30f, false, true));
    }

    @Test
    void noFlagshipMeansNoCheck() {
        assertFalse(CoopPartnerPilot.shouldCheckDeploy(6f, false, false));
    }

    @Test
    void keysMatchTheCooperativeCombatFork() {
        // The fork reads these literals; changing one here breaks the pairing silently.
        assertEquals("coop.partnerShip", CoopPartnerPilot.PARTNER_SHIP_KEY);
        assertEquals("coop.partnerFlagship", CoopPartnerPilot.PARTNER_FLAGSHIP_KEY);
        assertEquals("CoOpCombat", CoopPartnerPilot.COOP_COMBAT_MOD_ID);
        assertEquals("coop.orderModifierKey", CoopPartnerPilot.ORDER_MODIFIER_KEY);
        assertEquals("coop.orderModifierKeys", CoopPartnerPilot.ORDER_MODIFIER_KEYS);
        assertEquals("coop.ccKeys.p", CoopPartnerPilot.COOP_COMBAT_KEYS_PREFIX);
        // Join any battle: the fork's PartnerShips.PILOT_* keys.
        assertEquals("coop.ccPilotRequests", coop.joint.JoinBattleWire.CC_PILOT_REQUESTS);
        assertEquals("coop.pilotRequest.p", coop.joint.JoinBattleWire.PILOT_REQUEST_PREFIX);
        assertEquals("coop.pilotResult.p", coop.joint.JoinBattleWire.PILOT_RESULT_PREFIX);
        assertEquals("coop.pilotedShip.p", coop.joint.JoinBattleWire.PILOTED_SHIP_PREFIX);
        // The fork's request and answer strings.
        assertEquals("7|ship_12", coop.joint.JoinBattleWire.engineRequest(7, "ship_12"));
        assertEquals("8|", coop.joint.JoinBattleWire.engineRequest(8, ""));
        assertTrue(coop.joint.JoinBattleWire.decodeEngineResult("7|OK|ship_12").ok());
        assertFalse(coop.joint.JoinBattleWire.decodeEngineResult("7|REFUSED|player 3 is flying it").ok());
    }

    @Test
    void macLayoutMatchesTheCooperativeCombatFork() {
        // The fork's MacKeys.P2_MAC_KEYS; only the collision checks here rely on this copy.
        java.util.Map<String, Integer> mac = coop.joint.JointKeyBindings.COOP_COMBAT_P2_MAC_KEYS;
        assertEquals(18, mac.size());
        assertEquals(39, mac.get("FIRE"));
        assertEquals(49, mac.get("SELECT_SHIP"));
        assertEquals(23, mac.get("ACCELERATE"));
        assertEquals(50, mac.get("DECELERATE"));
        assertEquals(51, mac.get("TOGGLE_SHIELD_OR_PHASE_CLOAK"));
        assertEquals(28, mac.get("SELECT_GROUP"));
    }

    @Test
    void ownerHintNamesThePilot() {
        assertTrue(CoopPartnerPilot.ownerHint("Ayo").contains("Ayo's screen"));
        assertTrue(CoopPartnerPilot.ownerHint(" ").contains("your partner's screen"));
    }

    @Test
    void aHeldBackFlagshipIsPushedInOnlyIfItCanFight() {
        assertTrue(CoopPartnerPilot.canForceDeploy(false, 0.7f));
        assertFalse(CoopPartnerPilot.canForceDeploy(true, 0.7f), "mothballed");
        assertFalse(CoopPartnerPilot.canForceDeploy(false, 0f), "no combat readiness");
        assertFalse(CoopPartnerPilot.canForceDeploy(false, Float.NaN));
    }

    /** Mirror members are "engine id = owner id" pairs here: "e1=o1". */
    private static String ownerOf(String member) {
        return member.substring(member.indexOf('=') + 1);
    }

    @Test
    void theReportedFlagshipBeatsTheEnginesGuess() {
        java.util.List<String> mirror = java.util.List.of("e1=o1", "e2=o2", "e3=o3");
        // The partner flies their frigate (o3); the engine would have picked the first ship.
        assertEquals("e3=o3", CoopPartnerPilot.pickFlagship(mirror, CoopPartnerPilotTest::ownerOf, "o3", "e1=o1"));
    }

    @Test
    void withNoUsableReportTheEnginesFlagshipStands() {
        java.util.List<String> mirror = java.util.List.of("e1=o1", "e2=o2");
        assertEquals("e1=o1", CoopPartnerPilot.pickFlagship(mirror, CoopPartnerPilotTest::ownerOf, null, "e1=o1"));
        assertEquals("e1=o1", CoopPartnerPilot.pickFlagship(mirror, CoopPartnerPilotTest::ownerOf, " ", "e1=o1"));
        // A stale report from an earlier session names no ship here.
        assertEquals("e1=o1", CoopPartnerPilot.pickFlagship(mirror, CoopPartnerPilotTest::ownerOf, "o9", "e1=o1"));
        assertEquals(null, CoopPartnerPilot.pickFlagship(mirror, CoopPartnerPilotTest::ownerOf, "o9", null));
    }

    @Test
    void aThrowingLookupSkipsThatShip() {
        java.util.List<String> mirror = java.util.List.of("bad", "e2=o2");
        java.util.function.Function<String, String> lookup = m -> {
            if (m.equals("bad")) {
                throw new IllegalStateException("no mapping");
            }
            return ownerOf(m);
        };
        assertEquals("e2=o2", CoopPartnerPilot.pickFlagship(mirror, lookup, "o2", null));
    }

    @Test
    void theReportIsRememberedAndForgotten() {
        try {
            CoopPartnerPilot.notePartnerFlagship(" o5 ");
            assertEquals("o5", CoopPartnerPilot.partnerFlagshipOwnerId());
            CoopPartnerPilot.notePartnerFlagship("");
            assertEquals(null, CoopPartnerPilot.partnerFlagshipOwnerId());
        } finally {
            CoopPartnerPilot.notePartnerFlagship(null);
        }
    }
}
