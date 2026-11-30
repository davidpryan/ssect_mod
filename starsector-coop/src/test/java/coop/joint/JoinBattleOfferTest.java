package coop.joint;

import org.junit.jupiter.api.Test;

import static coop.joint.JoinBattleOffer.Action.CLOSE;
import static coop.joint.JoinBattleOffer.Action.NONE;
import static coop.joint.JoinBattleOffer.Action.REQUEST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JoinBattleOfferTest {

    private static final JoinBattleWire.Info READY = new JoinBattleWire.Info(JoinBattleWire.CcState.READY, "", 0f, 0f);
    private static final JoinBattleWire.Info OFF = new JoinBattleWire.Info(JoinBattleWire.CcState.OFF, "", 0f, 0f);

    @Test
    void offeredForEveryBattleOnceTheFightingMachineCanHandAShipOver() {
        JoinBattleOffer offer = new JoinBattleOffer();
        assertEquals(NONE, offer.tick("", null, true, false, false, false, 0L));
        assertEquals(NONE, offer.tick("b1", null, true, false, false, false, 100L), "waits for the first status");
        assertEquals(REQUEST, offer.tick("b1", READY, true, false, false, false, 200L));
        assertTrue(offer.wanted());
        assertEquals(NONE, offer.tick("b1", READY, true, false, true, false, 300L), "already showing");
        assertEquals(CLOSE, offer.tick("", null, true, false, true, false, 400L), "the battle ended");
        assertFalse(offer.wanted());
        assertEquals(REQUEST, offer.tick("b2", READY, true, false, false, false, 500L), "the next battle");
        assertEquals(2, offer.battles());
    }

    @Test
    void noPromptWhenTheFightingMachineCannotHandOneOver() {
        JoinBattleOffer offer = new JoinBattleOffer();
        assertEquals(NONE, offer.tick("b1", OFF, true, false, false, false, 0L));
        assertTrue(offer.unavailable());
        assertEquals(NONE, offer.tick("b1", READY, true, false, false, false, 100L), "decided for this battle");

        JoinBattleOffer silent = new JoinBattleOffer();
        assertEquals(NONE, silent.tick("b1", null, true, false, false, false, 0L));
        assertEquals(NONE, silent.tick("b1", null, true, false, false, false, JoinBattleOffer.WAIT_FOR_INFO_MILLIS));
        assertTrue(silent.unavailable(), "no join line within the wait: an older fighting machine");
    }

    @Test
    void aJoinLineLaterThanTheWaitStillBringsThePromptUp() {
        // Issue #47: the wait used to decide the battle for good.
        JoinBattleOffer offer = new JoinBattleOffer();
        assertEquals(NONE, offer.tick("b1", null, true, false, false, false, 0L));
        assertEquals(NONE, offer.tick("b1", null, true, false, false, false, JoinBattleOffer.WAIT_FOR_INFO_MILLIS));
        assertTrue(offer.unavailable());
        assertEquals(REQUEST, offer.tick("b1", READY, true, false, false, false, JoinBattleOffer.WAIT_FOR_INFO_MILLIS + 5_000L));
        assertTrue(offer.wanted());

        JoinBattleOffer late = new JoinBattleOffer();
        late.tick("b1", null, true, false, false, false, 0L);
        late.tick("b1", null, true, false, false, false, JoinBattleOffer.WAIT_FOR_INFO_MILLIS);
        assertEquals(NONE, late.tick("b1", OFF, true, false, false, false, JoinBattleOffer.WAIT_FOR_INFO_MILLIS + 1L));
        assertEquals(NONE, late.tick("b1", READY, true, false, false, false, JoinBattleOffer.WAIT_FOR_INFO_MILLIS + 2L),
                "a late line that says no decides the battle like an early one");
    }

    @Test
    void turnedOffMeansNoPrompt() {
        JoinBattleOffer offer = new JoinBattleOffer();
        assertEquals(NONE, offer.tick("b1", READY, false, false, false, false, 0L));
        assertEquals(0, offer.battles());
    }

    @Test
    void yieldsToHigherDialogsAndComesBack() {
        JoinBattleOffer offer = new JoinBattleOffer();
        assertEquals(REQUEST, offer.tick("b1", READY, true, false, false, false, 0L));
        assertEquals(CLOSE, offer.tick("b1", READY, true, true, true, false, 100L));
        assertEquals(NONE, offer.tick("b1", READY, true, true, false, false, 200L));
        assertEquals(REQUEST, offer.tick("b1", READY, true, false, false, false, 300L));
    }

    @Test
    void declinedUntilTheNextBattleUnlessTheirShipIsLost() {
        JoinBattleOffer offer = new JoinBattleOffer();
        assertEquals(REQUEST, offer.tick("b1", READY, true, false, false, false, 0L));
        offer.onClosedByPlayer();
        assertEquals(CLOSE, offer.tick("b1", READY, true, false, true, false, 100L));
        assertEquals(NONE, offer.tick("b1", READY, true, false, false, false, 200L));
        assertEquals(REQUEST, offer.tick("b1", READY, true, false, false, true, 300L), "their ship was lost");
        offer.onClosedByPlayer();
        assertEquals(NONE, offer.tick("b1", READY, true, false, false, false, 400L));
        assertEquals(REQUEST, offer.tick("b2", READY, true, false, false, false, 500L), "a new battle asks again");
    }
}
