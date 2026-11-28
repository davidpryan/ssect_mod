package coop.joint;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class JointTacticalMapPanelTest {

    @Test
    void scissorAtOneHundredPercentIsThePanelItself() {
        assertArrayEquals(new int[]{40, 30, 1520, 920}, JointTacticalMapPanel.scissorBox(40f, 30f, 1520f, 920f, 1f));
    }

    /** UI units are pixels divided by the scale; glScissor wants pixels. */
    @Test
    void scissorFollowsTheUiScale() {
        assertArrayEquals(new int[]{80, 60, 3040, 1840}, JointTacticalMapPanel.scissorBox(40f, 30f, 1520f, 920f, 2f));
        assertArrayEquals(new int[]{60, 45, 2280, 1380}, JointTacticalMapPanel.scissorBox(40f, 30f, 1520f, 920f, 1.5f));
    }

    @Test
    void aBadScaleFallsBackToOne() {
        assertArrayEquals(new int[]{10, 10, 100, 100}, JointTacticalMapPanel.scissorBox(10f, 10f, 100f, 100f, 0f));
        assertArrayEquals(new int[]{10, 10, 100, 100}, JointTacticalMapPanel.scissorBox(10f, 10f, 100f, 100f, Float.NaN));
    }

    @Test
    void fractionalEdgesNeverClipTheLastPixel() {
        // 10.5..110.75 at scale 1 covers pixels 10 through 110.
        assertArrayEquals(new int[]{10, 10, 101, 101}, JointTacticalMapPanel.scissorBox(10.5f, 10.5f, 100.25f, 100.25f, 1f));
    }
}
