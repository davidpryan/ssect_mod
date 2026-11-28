package coop.campaign;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class CoopFollowPartnerTest {

    @Test
    void insideTheRingTheFollowerIsLeftAlone() {
        assertNull(CoopFollowPartner.steerTarget(0f, 0f, 200f, 0f));
        assertNull(CoopFollowPartner.steerTarget(0f, 0f, CoopFollowPartner.CLOSE_ENOUGH, 0f));
    }

    @Test
    void outsideTheRingItAimsJustShortOfThePartner() {
        float[] to = CoopFollowPartner.steerTarget(0f, 0f, 1000f, 0f);
        assertNotNull(to);
        assertEquals(1000f - CoopFollowPartner.STAND_OFF, to[0], 0.01f);
        assertEquals(0f, to[1], 0.01f);
    }

    @Test
    void theAimPointIsOnTheLineToThePartner() {
        float[] to = CoopFollowPartner.steerTarget(100f, 100f, 400f, 500f); // 3-4-5, distance 500
        assertNotNull(to);
        float keep = (500f - CoopFollowPartner.STAND_OFF) / 500f;
        assertEquals(100f + 300f * keep, to[0], 0.01f);
        assertEquals(100f + 400f * keep, to[1], 0.01f);
    }

    @Test
    void unusablePositionsSteerNowhere() {
        assertNull(CoopFollowPartner.steerTarget(Float.NaN, 0f, 1000f, 0f));
        assertNull(CoopFollowPartner.steerTarget(0f, 0f, Float.POSITIVE_INFINITY, 0f));
    }
}
