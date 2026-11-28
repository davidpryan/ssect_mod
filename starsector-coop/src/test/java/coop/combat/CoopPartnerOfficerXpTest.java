package coop.combat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopPartnerOfficerXpTest {

    @Test
    void sharesFollowVanillasFormula() {
        // 4 officers on the side, the longest deployment 100 s, battle XP 8,000.
        Map<String, Long> shares = CoopPartnerOfficerXp.shares(List.of(
                new CoopPartnerOfficerXp.Officer("m1", 100f),
                new CoopPartnerOfficerXp.Officer("m2", 50f)), 100f, 4, 8_000L);
        assertEquals(2_000L, shares.get("m1"));
        assertEquals(1_000L, shares.get("m2"));
    }

    @Test
    void timeIsClampedAndDegenerateInputsAreSafe() {
        Map<String, Long> shares = CoopPartnerOfficerXp.shares(List.of(
                new CoopPartnerOfficerXp.Officer("long", 500f),
                new CoopPartnerOfficerXp.Officer("never", 0f),
                new CoopPartnerOfficerXp.Officer("", 50f)), 0f, 0, 900L);
        assertEquals(900L, shares.get("long"));
        assertFalse(shares.containsKey("never"));
        assertEquals(1, shares.size());
        assertTrue(CoopPartnerOfficerXp.shares(null, 1f, 1, 10L).isEmpty());
        assertTrue(CoopPartnerOfficerXp.shares(List.of(new CoopPartnerOfficerXp.Officer("a", 1f)), 1f, 1, 0L).isEmpty());
    }

    @Test
    void battleXpExcludesWhatTheBonusPoolPaid() {
        assertEquals(1_000L, CoopPartnerOfficerXp.battleXp(5_000L, 7_000L, 3_000L, 2_000L));
        assertEquals(2_000L, CoopPartnerOfficerXp.battleXp(5_000L, 7_000L, 0L, 0L));
        assertEquals(0L, CoopPartnerOfficerXp.battleXp(5_000L, 4_000L, 0L, 0L));
    }

    @Test
    void reasonsRoundTrip() {
        assertEquals("abc123", CoopPartnerOfficerXp.memberIdOf("oxp:abc123"));
        assertNull(CoopPartnerOfficerXp.memberIdOf("oxp:"));
        assertNull(CoopPartnerOfficerXp.memberIdOf("treasury:in:1"));
        assertFalse(CoopPartnerOfficerXp.isReason("xp:in:5"));
    }
}
