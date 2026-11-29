package coop.joint;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointHooksTest {

    @AfterEach
    void reset() {
        JointHooks.reset();
        System.clearProperty(JointCommandSettings.KEY_MODE);
    }

    @Test
    void unwiredDefaultsAreInert() {
        assertFalse(JointHooks.settings().enabled());
        assertEquals(JointDoctrine.NONE, JointHooks.doctrine());
        assertEquals(JointSteeringConsent.ASK, JointHooks.steeringConsent());
        assertEquals("m1", JointHooks.ownerMemberId("m1"));
        JointHooks.send(JointWire.JOINT_ORDER, "dropped");
    }

    @Test
    void partnerOnThisComputerIsFalseUnlessTheModSaysSoAndNeverThrows() {
        assertFalse(JointHooks.partnerSameComputer(), "unwired: no test-run AI");
        JointHooks.setPartnerSameComputer(() -> true);
        assertTrue(JointHooks.partnerSameComputer());
        JointHooks.setPartnerSameComputer(() -> {
            throw new IllegalStateException("no peer");
        });
        assertFalse(JointHooks.partnerSameComputer());
        JointHooks.setPartnerSameComputer(() -> true);
        JointHooks.reset();
        assertFalse(JointHooks.partnerSameComputer(), "a new session starts with no partner");
        JointHooks.setPartnerSameComputer(null);
        assertFalse(JointHooks.partnerSameComputer());
    }

    @Test
    void partnerSilenceIsUnknownUnlessTheModMeasuresItAndNeverThrows() {
        assertEquals(-1L, JointHooks.partnerSilenceMillis(), "unwired: unknown, never a drop");
        JointHooks.setPartnerSilence(() -> 4_200L);
        assertEquals(4_200L, JointHooks.partnerSilenceMillis());
        JointHooks.setPartnerSilence(() -> {
            throw new IllegalStateException("no link");
        });
        assertEquals(-1L, JointHooks.partnerSilenceMillis());
        JointHooks.setPartnerSilence(() -> 4_200L);
        JointHooks.reset();
        assertEquals(-1L, JointHooks.partnerSilenceMillis(), "a new session starts unmeasured");
        JointHooks.setPartnerSilence(null);
        assertEquals(-1L, JointHooks.partnerSilenceMillis());
    }

    @Test
    void systemPropertiesWorkForAProbeBattle() {
        System.setProperty(JointCommandSettings.KEY_MODE, "CO_ADMIRALS");
        assertEquals(JointCommandMode.CO_ADMIRALS, JointHooks.settings().mode());
    }

    @Test
    void wiredSourcesAreUsedAndTheirFailuresContained() {
        JointHooks.setSettingsSource(() -> Map.of(JointCommandSettings.KEY_MODE, "OWN_SHIPS",
                JointSteeringConsent.KEY, "always"));
        assertTrue(JointHooks.settings().enabled());
        assertEquals(JointSteeringConsent.ALWAYS, JointHooks.steeringConsent());
        JointHooks.setSettingsSource(() -> {
            throw new IllegalStateException("options not loaded");
        });
        assertFalse(JointHooks.settings().enabled());
        JointHooks.setIdentity(id -> id.equals("mirror-1") ? "owner-1" : null);
        assertEquals("owner-1", JointHooks.ownerMemberId("mirror-1"));
        assertEquals("other", JointHooks.ownerMemberId("other"));
        JointHooks.setOutboundSink(m -> {
            throw new IllegalStateException("socket gone");
        });
        JointHooks.send(JointWire.JOINT_ORDER, "x");
    }

    @Test
    void followRequestsDriveTheMainModsToggleWhenWired() {
        assertFalse(JointHooks.hasFollowToggle());
        assertFalse(JointHooks.switchFollow(true));
        boolean[] state = {false};
        JointHooks.setFollowToggle(on -> state[0] = on, () -> state[0]);
        assertTrue(JointHooks.switchFollow(true));
        assertTrue(JointHooks.followOn());
        JointHooks.setFollowToggle(on -> {
            throw new IllegalStateException("ability missing");
        }, () -> {
            throw new IllegalStateException("ability missing");
        });
        assertFalse(JointHooks.switchFollow(false));
        assertFalse(JointHooks.followOn());
    }

    @Test
    void queuesAreBoundedAndTacticalKeepsOnlyTheLatest() {
        for (int i = 0; i < JointHooks.MAX_QUEUED + 10; i++) {
            JointHooks.offerRemoteOrder("o" + i);
        }
        List<String> drained = JointHooks.drainRemoteOrders();
        assertEquals(JointHooks.MAX_QUEUED, drained.size());
        assertEquals("o10", drained.get(0));
        assertTrue(JointHooks.drainRemoteOrders().isEmpty());
        JointHooks.offerTactical("a");
        JointHooks.offerTactical("b");
        assertEquals("b", JointHooks.takeTactical());
        assertNull(JointHooks.takeTactical());
        List<JointHooks.Outbound> out = new ArrayList<>();
        JointHooks.setOutboundSink(out::add);
        JointHooks.send(JointWire.JOINT_ORDER_ACK, "ack");
        assertEquals(new JointHooks.Outbound(JointWire.JOINT_ORDER_ACK, "ack"), out.get(0));
    }
}
