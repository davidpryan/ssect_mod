package coop.debug;

import coop.fleet.CoopMotionTimeline;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopTraceReadTest {

    @SuppressWarnings("unused")
    private static final class Sample {
        private double hidden = 2.5;
        private long count = 7L;
        private int both = 1;
        private String text = "not a number";

        public float rate() {
            return 0.5f;
        }

        public int both() {
            return 9;
        }

        public double broken() {
            throw new IllegalStateException("boom");
        }
    }

    @Test
    void aMethodOfTheNameIsReadBeforeAFieldOfIt() {
        Sample s = new Sample();
        assertEquals(0.5d, CoopTraceRead.number(s, "rate"), 1e-9);
        assertEquals(9d, CoopTraceRead.number(s, "both"), 1e-9, "the getter wins over the field");
        assertEquals(2.5d, CoopTraceRead.number(s, "hidden"), 1e-9, "a private field is read without a getter");
        assertEquals(7d, CoopTraceRead.number(s, "count"), 1e-9);
    }

    @Test
    void anythingElseIsNaN() {
        Sample s = new Sample();
        assertTrue(Double.isNaN(CoopTraceRead.number(s, "missing")));
        assertTrue(Double.isNaN(CoopTraceRead.number(s, "text")));
        assertTrue(Double.isNaN(CoopTraceRead.number(s, "broken")));
        assertTrue(Double.isNaN(CoopTraceRead.number(null, "rate")));
        assertTrue(Double.isNaN(CoopTraceRead.number(s, null)));
    }

    @Test
    void theMotionTimelineValuesTheTraceNeedsAreReadable() {
        CoopMotionTimeline timeline = new CoopMotionTimeline();
        timeline.noteSample(12.0);
        timeline.advance(0.016);
        assertEquals(12.0, CoopTraceRead.number(timeline, "latestSampleTime"), 1e-9);
        assertTrue(Double.isFinite(CoopTraceRead.number(timeline, "driftEma")));
        assertEquals(timeline.cursor(), CoopTraceRead.number(timeline, "cursor"), 1e-12);
    }
}
