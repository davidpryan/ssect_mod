package coop.joint;

import org.junit.jupiter.api.Test;

import static coop.joint.JointMapOffer.Action.CLOSE;
import static coop.joint.JointMapOffer.Action.NONE;
import static coop.joint.JointMapOffer.Action.REQUEST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointMapOfferTest {

    @Test
    void nothingWithoutAJoinOrWithJointCommandOff() {
        JointMapOffer offer = new JointMapOffer();
        assertEquals(NONE, offer.tick(true, false, false, 0L));
        offer.onPartnerBattleJoined(false, 0L);
        assertEquals(NONE, offer.tick(true, false, false, 10L));
        assertEquals(0, offer.battles());
    }

    @Test
    void offeredOnceTheBattleRunsAndClosedWhenItEnds() {
        JointMapOffer offer = new JointMapOffer();
        offer.onPartnerBattleJoined(true, 0L);
        assertEquals(NONE, offer.tick(false, false, false, 100L), "waits for BATTLE_BEGIN");
        assertEquals(REQUEST, offer.tick(true, false, false, 200L));
        assertTrue(offer.wanted());
        assertEquals(NONE, offer.tick(true, false, true, 300L), "already showing");
        assertEquals(CLOSE, offer.tick(false, false, true, 400L));
        assertFalse(offer.wanted());
        assertEquals(NONE, offer.tick(false, false, false, 500L));
    }

    @Test
    void joinWithoutABattleIsDroppedAfterTheWait() {
        JointMapOffer offer = new JointMapOffer();
        offer.onPartnerBattleJoined(true, 0L);
        assertEquals(NONE, offer.tick(false, false, false, JointMapOffer.WAIT_FOR_BATTLE_MILLIS - 1));
        assertEquals(NONE, offer.tick(false, false, false, JointMapOffer.WAIT_FOR_BATTLE_MILLIS));
        assertEquals(NONE, offer.tick(true, false, false, JointMapOffer.WAIT_FOR_BATTLE_MILLIS + 10),
                "a late battle with no join of its own is not offered");
    }

    @Test
    void yieldsToOtherDialogsAndComesBack() {
        JointMapOffer offer = new JointMapOffer();
        offer.onPartnerBattleJoined(true, 0L);
        assertEquals(REQUEST, offer.tick(true, false, false, 10L));
        assertEquals(CLOSE, offer.tick(true, true, true, 20L), "a reconnect dialog wins the slot");
        assertEquals(NONE, offer.tick(true, true, false, 30L));
        assertEquals(REQUEST, offer.tick(true, false, false, 40L));
    }

    @Test
    void closedByThePlayerStaysClosedUntilTheNextBattle() {
        JointMapOffer offer = new JointMapOffer();
        offer.onPartnerBattleJoined(true, 0L);
        assertEquals(REQUEST, offer.tick(true, false, false, 10L));
        offer.onClosedByPlayer();
        assertEquals(NONE, offer.tick(true, false, false, 20L));
        assertEquals(NONE, offer.tick(true, true, false, 30L));
        assertEquals(NONE, offer.tick(false, false, false, 40L));
        offer.onPartnerBattleJoined(true, 50L);
        assertEquals(REQUEST, offer.tick(true, false, false, 60L));
        assertEquals(2, offer.battles());
    }

    @Test
    void declinedStillClosesAStaleRequest() {
        JointMapOffer offer = new JointMapOffer();
        offer.onPartnerBattleJoined(true, 0L);
        offer.tick(true, false, false, 10L);
        offer.onClosedByPlayer();
        assertEquals(CLOSE, offer.tick(true, false, true, 20L));
    }
}
