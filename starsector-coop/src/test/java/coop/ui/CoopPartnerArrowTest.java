package coop.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Placement of {@link CoopPartnerArrow}: pure maths, no GL. */
class CoopPartnerArrowTest {

    private static final float W = 1920f;
    private static final float H = 1080f;
    private static final float LEFT = CoopPartnerArrow.INSET_SIDE;
    private static final float RIGHT = W - CoopPartnerArrow.INSET_SIDE;
    private static final float BOTTOM = CoopPartnerArrow.INSET_BOTTOM;
    private static final float TOP = H - CoopPartnerArrow.INSET_TOP;

    private static CoopPartnerStatus same(float distance) {
        return new CoopPartnerStatus("Alice", true, "corvus", "Corvus", false, true, distance, 0f,
                CoopPartnerStatus.Activity.NONE, "", "", 4, 40);
    }

    private static CoopPartnerStatus elsewhere(float bearing) {
        return new CoopPartnerStatus("Alice", true, "askonia", "Askonia", false, false, 12f, bearing,
                CoopPartnerStatus.Activity.NONE, "", "", 4, 40);
    }

    @Test
    void worldToUiMapsTheVisibleRectangleOntoTheScreen() {
        assertArrayEquals(new float[]{0f, 0f},
                CoopPartnerArrow.worldToUi(1000f, 2000f, 1000f, 2000f, 4000f, 2250f, W, H), 1e-3f);
        assertArrayEquals(new float[]{W, H},
                CoopPartnerArrow.worldToUi(5000f, 4250f, 1000f, 2000f, 4000f, 2250f, W, H), 1e-3f);
        assertArrayEquals(new float[]{W / 2f, H / 2f},
                CoopPartnerArrow.worldToUi(3000f, 3125f, 1000f, 2000f, 4000f, 2250f, W, H), 1e-3f);
        assertNull(CoopPartnerArrow.worldToUi(0f, 0f, 0f, 0f, 0f, 100f, W, H));
    }

    @Test
    void edgePointsLandOnTheInsetRectangle() {
        CoopPartnerArrow.Placement east = CoopPartnerArrow.edgePoint(0f, W, H);
        assertEquals(RIGHT, east.x(), 1e-3);
        assertEquals((BOTTOM + TOP) / 2f, east.y(), 1e-3);

        CoopPartnerArrow.Placement north = CoopPartnerArrow.edgePoint(90f, W, H);
        assertEquals(TOP, north.y(), 1e-3);
        assertEquals(W / 2f, north.x(), 1e-3);

        CoopPartnerArrow.Placement west = CoopPartnerArrow.edgePoint(180f, W, H);
        assertEquals(LEFT, west.x(), 1e-3);

        CoopPartnerArrow.Placement south = CoopPartnerArrow.edgePoint(270f, W, H);
        assertEquals(BOTTOM, south.y(), 1e-3);

        for (int angle = 0; angle < 360; angle += 7) {
            CoopPartnerArrow.Placement p = CoopPartnerArrow.edgePoint(angle, W, H);
            boolean onVertical = Math.abs(p.x() - LEFT) < 0.01f || Math.abs(p.x() - RIGHT) < 0.01f;
            boolean onHorizontal = Math.abs(p.y() - BOTTOM) < 0.01f || Math.abs(p.y() - TOP) < 0.01f;
            assertTrue(onVertical || onHorizontal, "angle " + angle + " lands on the inset edge");
            assertTrue(p.x() >= LEFT - 0.01f && p.x() <= RIGHT + 0.01f);
            assertTrue(p.y() >= BOTTOM - 0.01f && p.y() <= TOP + 0.01f);
            assertTrue(p.edge());
        }
    }

    @Test
    void aPartnerInAnotherSystemGetsAnEdgeArrowAlongTheirBearing() {
        CoopPartnerArrow.Placement p = CoopPartnerArrow.place(elsewhere(45f), null, W, H);
        assertNotNull(p);
        assertTrue(p.edge());
        assertEquals(45f, p.angleDegrees(), 1e-3);
    }

    @Test
    void aVisibleNearbyPartnerGetsNothing() {
        assertNull(CoopPartnerArrow.place(same(2_000f), new float[]{W / 2f + 200f, H / 2f}, W, H));
        assertNull(CoopPartnerArrow.place(same(100f), new float[]{W / 2f, H / 2f}, W, H), "beside you");
    }

    @Test
    void anOnScreenPartnerBeyondSightingRangeGetsADiamond() {
        CoopPartnerArrow.Placement p = CoopPartnerArrow.place(same(6_000f), new float[]{300f, 400f}, W, H);
        assertNotNull(p);
        assertFalse(p.edge());
        assertEquals(300f, p.x(), 1e-3);
        assertEquals(400f, p.y(), 1e-3);
    }

    @Test
    void hyperspaceHasTheShorterSightingRange() {
        CoopPartnerStatus hyper = new CoopPartnerStatus("Alice", true, "hyperspace", "hyperspace", true, true,
                2_500f, 0f, CoopPartnerStatus.Activity.NONE, "", "", 4, 40);
        assertNotNull(CoopPartnerArrow.place(hyper, new float[]{W / 2f + 300f, H / 2f}, W, H));
        assertNull(CoopPartnerArrow.place(same(2_500f), new float[]{W / 2f + 300f, H / 2f}, W, H));
    }

    @Test
    void anOffScreenPartnerGetsAnEdgeArrowPointingAtThem() {
        CoopPartnerArrow.Placement p = CoopPartnerArrow.place(same(6_000f), new float[]{W + 800f, H / 2f + 20f}, W, H);
        assertNotNull(p);
        assertTrue(p.edge());
        assertEquals(RIGHT, p.x(), 1e-3);
        assertTrue(p.angleDegrees() < 5f || p.angleDegrees() > 355f);

        CoopPartnerArrow.Placement below = CoopPartnerArrow.place(same(6_000f), new float[]{W / 2f, -500f}, W, H);
        assertNotNull(below);
        assertEquals(BOTTOM, below.y(), 1e-3);
    }

    @Test
    void noReadingNoArrow() {
        assertNull(CoopPartnerArrow.place(null, null, W, H));
        assertNull(CoopPartnerArrow.place(CoopPartnerStatus.unlocated("Alice", CoopPartnerStatus.Activity.NONE,
                "", ""), null, W, H));
        assertNull(CoopPartnerArrow.place(same(6_000f), null, W, H), "same location but no screen point");
    }

    @Test
    void labelsStayOnScreen() {
        float lineHeight = 18f;
        for (int angle = 0; angle < 360; angle += 15) {
            CoopPartnerArrow.Placement p = CoopPartnerArrow.edgePoint(angle, W, H);
            float[] at = CoopPartnerArrow.labelAnchor(p, 220f, lineHeight, W, H);
            assertTrue(at[0] >= 0f && at[0] + 220f <= W, "x on screen at " + angle);
            assertTrue(at[1] - lineHeight >= 0f && at[1] <= H, "y on screen at " + angle);
        }
        CoopPartnerArrow.Placement corner = new CoopPartnerArrow.Placement(2f, 2f, 225f, false);
        float[] at = CoopPartnerArrow.labelAnchor(corner, 220f, lineHeight, W, H);
        assertTrue(at[0] >= 0f && at[1] - lineHeight >= 0f);
    }
}
