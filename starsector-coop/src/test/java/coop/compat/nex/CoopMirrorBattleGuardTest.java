package coop.compat.nex;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopMirrorBattleGuardTest {

    private static CoopMirrorBattleGuard.FleetFacts facts(boolean player, boolean target, boolean mirror,
                                                          boolean ally) {
        return new CoopMirrorBattleGuard.FleetFacts(player, target, mirror, ally);
    }

    @Test
    void aMirrorDraggedInLeaves() {
        List<CoopMirrorBattleGuard.FleetFacts> battle = List.of(
                facts(true, false, false, false),   // the local player
                facts(false, true, true, false),    // the NPC mirror the guest engaged
                facts(false, false, true, false),   // a second NPC mirror Nexerelin pulled in
                facts(false, false, false, false)); // a real local fleet
        assertEquals(List.of(2), CoopMirrorBattleGuard.toEject(battle));
    }

    @Test
    void anInvitedPartnerStays() {
        assertTrue(CoopMirrorBattleGuard.toEject(List.of(
                facts(true, false, false, false),
                facts(false, false, true, true))).isEmpty());
    }

    @Test
    void theEngagedFleetStaysEvenWhenItIsAMirror() {
        assertTrue(CoopMirrorBattleGuard.toEject(List.of(
                facts(true, false, false, false),
                facts(false, true, true, false))).isEmpty());
    }

    @Test
    void nullsAreIgnored() {
        assertTrue(CoopMirrorBattleGuard.toEject(null).isEmpty());
        assertTrue(CoopMirrorBattleGuard.toEject(Arrays.asList(null, facts(true, false, false, false))).isEmpty());
    }
}
