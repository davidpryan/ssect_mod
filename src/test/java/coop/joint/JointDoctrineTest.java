package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static coop.joint.JointShipOwner.FIGHTER_FLEET;
import static coop.joint.JointShipOwner.PARTNER_FLEET;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointDoctrineTest {

    @Test
    void roundTrips() {
        JointDoctrine d = new JointDoctrine(0.3f, 0.25f, "Aggressive", true, false);
        assertEquals("aggressive", d.stance());
        assertEquals(d, JointDoctrine.decode(d.encode()));
    }

    @Test
    void garbageIsNoDoctrine() {
        assertEquals(JointDoctrine.NONE, JointDoctrine.decode(null));
        assertEquals(JointDoctrine.NONE, JointDoctrine.decode("JD1|a|b"));
        assertEquals("", new JointDoctrine(0f, 0f, "berserk", true, true).stance());
        assertFalse(JointDoctrine.NONE.autoRetreatOn());
    }

    @Test
    void retreatCandidatesRespectScopeThresholdsAndHistory() {
        JointRoster roster = JointRoster.of(List.of(
                JointTestShips.hurt("p:low", PARTNER_FLEET, 0.2f, 0.7f),
                JointTestShips.hurt("p:tired", PARTNER_FLEET, 0.9f, 0.1f),
                JointTestShips.hurt("p:fine", PARTNER_FLEET, 0.9f, 0.7f),
                JointTestShips.hurt("f:low", FIGHTER_FLEET, 0.2f, 0.7f),
                JointTestShips.hurt("p:done", PARTNER_FLEET, 0.1f, 0.1f)));
        JointDoctrine partnerOnly = new JointDoctrine(0.3f, 0.2f, "", false, true);
        assertEquals(List.of("p:low", "p:tired"), partnerOnly.retreatCandidates(roster, Set.of("p:done")));
        JointDoctrine both = new JointDoctrine(0.3f, 0f, "", true, true);
        assertEquals(List.of("p:low", "f:low", "p:done"), both.retreatCandidates(roster, Set.of()));
        assertTrue(new JointDoctrine(0.3f, 0f, "", true, false).covers(FIGHTER_FLEET));
    }

    @Test
    void stanceCycleReturnsToOfficers() {
        assertEquals("steady", JointDoctrine.nextStance(""));
        assertEquals("aggressive", JointDoctrine.nextStance("steady"));
        assertEquals("cautious", JointDoctrine.nextStance("aggressive"));
        assertEquals("", JointDoctrine.nextStance("cautious"));
        assertEquals("", JointDoctrine.nextStance("reckless"));
    }
    @Test
    void sharedRetreatKeepsPullingPartnerShipsThatDeployLater() {
        JointRoster first = JointRoster.of(List.of(
                JointTestShips.ship("p:a", PARTNER_FLEET), JointTestShips.ship("f:a", FIGHTER_FLEET),
                JointTestShips.dead("p:gone", PARTNER_FLEET), JointTestShips.station("p:station", PARTNER_FLEET)));
        Set<String> ordered = new java.util.HashSet<>(JointDoctrine.sharedRetreatCandidates(first, Set.of()));
        assertEquals(Set.of("p:a"), ordered, "only fieldable partner ships; the fighter retreats its own");
        JointRoster later = JointRoster.of(List.of(
                JointTestShips.ship("p:a", PARTNER_FLEET), JointTestShips.ship("p:late", PARTNER_FLEET)));
        assertEquals(List.of("p:late"), JointDoctrine.sharedRetreatCandidates(later, ordered),
                "a ship deployed after the retreat began is sent out on the next pass, once");
        assertTrue(JointDoctrine.sharedRetreatCandidates(null, ordered).isEmpty());
    }

    @Test
    void theStrictParserRefusesWhatTheLenientOneTurnsIntoNone() {
        assertEquals(null, JointDoctrine.parseOrNull("JD1|x|0||1|1"));
        assertEquals(JointDoctrine.NONE, JointDoctrine.decode("JD1|x|0||1|1"));
        assertEquals(new JointDoctrine(0.3f, 0f, "steady", true, false),
                JointDoctrine.parseOrNull("JD1|30|0|steady|1|0"));
    }
}
