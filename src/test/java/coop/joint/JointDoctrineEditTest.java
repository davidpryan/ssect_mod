package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointDoctrineEditTest {

    @Test
    void theHullLineStepsUpThenBackToOff() {
        JointDoctrine d = JointDoctrine.NONE;
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            d = JointDoctrineEdit.cycle(d, JointDoctrineEdit.Field.HULL);
            seen.add(JointDoctrineEdit.valueText(d, JointDoctrineEdit.Field.HULL));
        }
        assertEquals(List.of("20%", "30%", "40%", "50%", "off"), seen);
        assertEquals("20%", JointDoctrineEdit.valueText(JointDoctrineEdit.cycle(
                new JointDoctrine(0.07f, 0f, "", true, true), JointDoctrineEdit.Field.HULL), JointDoctrineEdit.Field.HULL),
                "a hand-written line steps to the next step above it");
    }

    @Test
    void theFirstRuleCoversBothFleetsSoItIsNeverSetForNobody() {
        JointDoctrine d = JointDoctrineEdit.cycle(JointDoctrine.NONE, JointDoctrineEdit.Field.CR);
        assertEquals(0.2f, d.retreatCrBelow(), 1e-6);
        assertTrue(d.fighterFleet() && d.partnerFleet());
        assertTrue(d.autoRetreatOn());
    }

    @Test
    void coverageCyclesBothThenTheJoiningFleetThenTheFightingFleet() {
        JointDoctrine d = JointDoctrineEdit.cycle(JointDoctrine.NONE, JointDoctrineEdit.Field.HULL);
        d = JointDoctrineEdit.cycle(d, JointDoctrineEdit.Field.COVERAGE);
        assertTrue(d.partnerFleet() && !d.fighterFleet(), "joining fleet = the partner's");
        d = JointDoctrineEdit.cycle(d, JointDoctrineEdit.Field.COVERAGE);
        assertTrue(d.fighterFleet() && !d.partnerFleet());
        d = JointDoctrineEdit.cycle(d, JointDoctrineEdit.Field.COVERAGE);
        assertTrue(d.fighterFleet() && d.partnerFleet());
        assertEquals(0.2f, d.retreatHullBelow(), 1e-6, "other settings are kept");
    }

    @Test
    void stanceCyclesThroughTheOfficersOwn() {
        JointDoctrine d = JointDoctrine.NONE;
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            d = JointDoctrineEdit.cycle(d, JointDoctrineEdit.Field.STANCE);
            seen.add(JointDoctrineEdit.valueText(d, JointDoctrineEdit.Field.STANCE));
        }
        assertEquals(List.of("steady", "aggressive", "cautious", "each officer's own"), seen);
    }

    @Test
    void describeReadsLikeASentence() {
        assertEquals("off", JointDoctrineEdit.describe(JointDoctrine.NONE));
        assertEquals("retreat below 30% hull or 20% combat readiness, steady stance, both fleets",
                JointDoctrineEdit.describe(new JointDoctrine(0.3f, 0.2f, "steady", true, true)));
        assertEquals("aggressive stance, only the fleet that joins the other's battle",
                JointDoctrineEdit.describe(new JointDoctrine(0f, 0f, "aggressive", false, true)));
    }

    @Test
    void theHostAcceptsOnlyReadableLinesAndStoresNothingSetAsEmpty() {
        JointDoctrine d = new JointDoctrine(0.3f, 0f, "steady", true, true);
        assertEquals(d.encode(), JointDoctrineEdit.acceptRemote(d.encode()));
        assertEquals("", JointDoctrineEdit.acceptRemote("  "), "blank clears it");
        assertEquals("", JointDoctrineEdit.acceptRemote(JointDoctrine.NONE.encode()));
        assertNull(JointDoctrineEdit.acceptRemote(null));
        assertNull(JointDoctrineEdit.acceptRemote("rm -rf"));
        assertNull(JointDoctrineEdit.acceptRemote("JD1|NaN|0||1|1"));
        assertNull(JointDoctrineEdit.acceptRemote("JD1|30"));
        assertEquals("JD1|100|0||1|1", JointDoctrineEdit.acceptRemote("JD1|250|0|wild|1|1"),
                "out-of-range values are clamped and an unknown stance is dropped");
    }

    @Test
    void theHostWritesAPartnersEditAndAGuestIgnoresOne() {
        try {
            List<String> written = new ArrayList<>();
            boolean[] owner = {true};
            JointHooks.setDoctrineWriter(() -> owner[0], line -> written.add(line));
            String line = new JointDoctrine(0.4f, 0f, "", true, true).encode();
            JointHooks.offerDoctrine(line);
            JointHooks.offerDoctrine("garbage");
            assertEquals(List.of(line), written);
            owner[0] = false;
            JointHooks.offerDoctrine(line);
            assertEquals(1, written.size(), "a guest holds no copy, so it writes nothing");
        } finally {
            JointHooks.reset();
        }
    }

    @Test
    void aGuestsEditTravelsAsTheWholeLine() {
        try {
            List<JointHooks.Outbound> out = new ArrayList<>();
            JointHooks.setOutboundSink(out::add);
            JointDoctrine d = new JointDoctrine(0.3f, 0f, "", true, false);
            JointHooks.proposeDoctrine(d);
            JointHooks.proposeDoctrine(JointDoctrine.NONE);
            assertEquals(List.of(new JointHooks.Outbound(JointWire.JOINT_DOCTRINE, d.encode()),
                    new JointHooks.Outbound(JointWire.JOINT_DOCTRINE, "")), out);
            assertFalse(out.get(0).body().isEmpty());
        } finally {
            JointHooks.reset();
        }
    }
}
