package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointOrderSeqTest {

    @Test
    void neverRepeatsAndNeverFallsBehindTheClock() {
        long[] clock = {1_000L};
        JointOrderSeq seqs = new JointOrderSeq(() -> clock[0]);
        assertEquals(1_000L, seqs.getAsLong());
        assertEquals(1_001L, seqs.getAsLong(), "same millisecond: still rises");
        clock[0] = 5_000L;
        assertEquals(5_000L, seqs.getAsLong());
        clock[0] = 10L; // the clock went backwards
        assertEquals(5_001L, seqs.getAsLong());
    }

    @Test
    void aBrokenClockStillCounts() {
        JointOrderSeq seqs = new JointOrderSeq(() -> {
            throw new IllegalStateException("no clock");
        });
        assertEquals(1L, seqs.getAsLong());
        assertEquals(2L, seqs.getAsLong());
    }

    private static JointTacticalSnapshot snapshot() {
        return new JointTacticalSnapshot("b", 1L, 0L, 10000f, 10000f, -1, -1,
                JointTestShips.standard().entries(), List.of());
    }

    /**
     * The bug: the partner's map dialog is rebuilt whenever another coop dialog took the slot, and a
     * fresh map started again at seq 1, so the fighting machine refused each order as a replay.
     */
    @Test
    void aReopenedMapIsNotRefusedAsAReplay() {
        JointOrderSeq shared = new JointOrderSeq(() -> 0L);
        JointCommandSettings settings = JointTestShips.settings(JointCommandMode.OWN_SHIPS, JointCpMode.FREE);
        JointOrderAuthority authority = new JointOrderAuthority(settings, new JointCommandPoints(settings));
        JointRoster roster = JointTestShips.standard();

        JointTacticalMapModel first = new JointTacticalMapModel(JointSeat.PARTNER, JointCommandMode.OWN_SHIPS, shared);
        first.setViewport(1000f, 1000f);
        first.offerSnapshot(snapshot());
        first.selectAll();
        first.arm(JointOrderType.CANCEL, "", 0f);
        first.arm(JointOrderType.CANCEL, "", 0f);
        List<JointOrder> before = first.drainOutbox();
        assertEquals(2, before.size());
        for (JointOrder order : before) {
            assertTrue(authority.authorize(order, roster, JointTestShips.field(), 0f).accepted());
        }

        // Another coop dialog took the slot; the map comes back as a new object.
        JointTacticalMapModel reopened = new JointTacticalMapModel(JointSeat.PARTNER, JointCommandMode.OWN_SHIPS, shared);
        reopened.setViewport(1000f, 1000f);
        reopened.offerSnapshot(snapshot());
        reopened.selectAll();
        reopened.arm(JointOrderType.CANCEL, "", 2f);
        JointOrder after = reopened.drainOutbox().get(0);
        JointVerdict verdict = authority.authorize(after, roster, JointTestShips.field(), 2f);
        assertTrue(verdict.accepted(), "refused as " + verdict.reason());
    }
}
