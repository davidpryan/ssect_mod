package coop.campaign;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CoopFreeRespecTest {

    @Test
    void theFirstObservationOnlyPrimes() {
        CoopFreeRespec respec = new CoopFreeRespec();
        assertEquals(0, respec.observe(3, 10f, 0));
    }

    @Test
    void aRespecGetsItsStoryPointBack() {
        CoopFreeRespec respec = new CoopFreeRespec();
        respec.observe(3, 10f, 0);
        assertEquals(1, respec.observe(2, 0f, 10));
        // the refund lands next tick: the baseline already counts it, so nothing is paid twice
        assertEquals(0, respec.observe(3, 0f, 10));
    }

    @Test
    void spendingAStoryPointElsewhereIsNotARespec() {
        CoopFreeRespec respec = new CoopFreeRespec();
        respec.observe(3, 10f, 0);
        assertEquals(0, respec.observe(2, 10f, 0));
    }

    @Test
    void levellingUpIsNotARespec() {
        CoopFreeRespec respec = new CoopFreeRespec();
        respec.observe(3, 10f, 0);
        assertEquals(0, respec.observe(4, 10f, 1));
    }

    @Test
    void reassigningSkillsAfterARespecPaysNothing() {
        CoopFreeRespec respec = new CoopFreeRespec();
        respec.observe(3, 10f, 0);
        respec.observe(2, 0f, 10);
        assertEquals(0, respec.observe(3, 6f, 4));
    }

    @Test
    void resetForgetsTheBaseline() {
        CoopFreeRespec respec = new CoopFreeRespec();
        respec.observe(3, 10f, 0);
        respec.reset();
        assertEquals(0, respec.observe(2, 0f, 10));
    }
}
