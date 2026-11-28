package coop.interaction;

import coop.net.CoopMessages;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopInteractionGateTest {

    @Test
    void firstClaimWinsByHostReceiveSequence() {
        CoopInteractionGate gate = new CoopInteractionGate();

        CoopInteractionGate.ClaimResult first = gate.arbitrate("market-1", "host", "Jangala");
        CoopInteractionGate.ClaimResult second = gate.arbitrate("market-1", "guest", "Jangala");

        assertTrue(first.accepted());
        assertEquals("host", first.claim().playerId());
        assertEquals(1L, first.hostSeq());

        assertFalse(second.accepted());
        assertEquals("host", second.rejectedByPlayerId());
        assertEquals("already_claimed_by:host", second.rejectReason());
        // The accepted holder keeps the earlier sequence; the loser arbitrated later.
        assertTrue(first.hostSeq() < second.hostSeq());
        assertEquals("host", gate.holderOf("market-1"));
    }

    @Test
    void samePlayerReclaimKeepsOriginalClaim() {
        CoopInteractionGate gate = new CoopInteractionGate();

        CoopInteractionGate.ClaimResult first = gate.arbitrate("fleet-7", "guest", "Pirate Armada");
        CoopInteractionGate.ClaimResult reclaim = gate.arbitrate("fleet-7", "guest", "Pirate Armada");

        assertTrue(reclaim.accepted());
        assertEquals(first.hostSeq(), reclaim.hostSeq());
        assertEquals("guest", gate.holderOf("fleet-7"));
    }

    @Test
    void releaseByHolderAllowsNewClaim() {
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate("market-1", "host", "Jangala");

        assertTrue(gate.release("market-1", "host"));
        assertNull(gate.holderOf("market-1"));

        CoopInteractionGate.ClaimResult afterRelease = gate.arbitrate("market-1", "guest", "Jangala");
        assertTrue(afterRelease.accepted());
        assertEquals("guest", gate.holderOf("market-1"));
    }

    @Test
    void releaseByNonHolderIsRejectedAndKeepsClaim() {
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate("market-1", "host", "Jangala");

        assertFalse(gate.release("market-1", "guest"));
        assertEquals("host", gate.holderOf("market-1"));
    }

    @Test
    void blockingClaimReflectsRemoteHolderOnly() {
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate("market-1", "host", "Jangala");

        // The other player is locked out; the holder is free.
        assertTrue(gate.isBlockedFor("guest"));
        assertEquals("Jangala", gate.blockingClaimFor("guest").entityName());
        assertFalse(gate.isBlockedFor("host"));
        assertNull(gate.blockingClaimFor("host"));
    }

    @Test
    void blockingClaimPicksEarliestHostSequence() {
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate("market-1", "host", "Jangala");
        gate.arbitrate("market-2", "host", "Culann");

        CoopInteractionClaim blocking = gate.blockingClaimFor("guest");
        assertEquals("market-1", blocking.entityId());
        assertEquals(1L, blocking.hostSeq());
    }

    @Test
    void applyAcceptedRecordsHostDecisionOnClient() {
        CoopInteractionGate guestGate = new CoopInteractionGate();
        // Guest never arbitrates; it mirrors the host's accept message.
        guestGate.applyAccepted(new CoopInteractionClaim("market-1", "host", "Jangala", 4L));

        assertTrue(guestGate.isBlockedFor("guest"));
        assertEquals("host", guestGate.holderOf("market-1"));

        guestGate.release("market-1", "host");
        assertFalse(guestGate.isBlockedFor("guest"));
    }

    /**
     * The session-edge reset asks the gate itself whether there is anything to clear. Its own
     * bookkeeping cannot answer: a claim the drain accepted this frame is here and in none of the
     * pump's side flags, which is how one used to survive a session edge and lock a player out.
     */
    @Test
    void isEmptySeesAClaimNothingElseHasObservedYet() {
        CoopInteractionGate gate = new CoopInteractionGate();
        assertTrue(gate.isEmpty());

        gate.applyAccepted(new CoopInteractionClaim("market-1", "guest", "Jangala", 1L));
        assertFalse(gate.isEmpty());

        gate.clear();
        assertTrue(gate.isEmpty());
    }

    @Test
    void interactionMessagesRoundTrip() {
        CoopMessages.Message claim = CoopMessages.interactionClaim(
                "s1", 1L, 100L, "market-1", "Jangala", "guest");
        CoopMessages.Message decodedClaim = CoopMessages.decode(CoopMessages.encode(claim));
        assertEquals(CoopMessages.Type.INTERACTION_CLAIM, decodedClaim.type());
        assertEquals("market-1", CoopMessages.requiredPayloadString(decodedClaim, "entityId"));
        assertEquals("Jangala", CoopMessages.requiredPayloadString(decodedClaim, "entityName"));
        assertEquals("guest", CoopMessages.requiredPayloadString(decodedClaim, "playerId"));

        CoopMessages.Message accept = CoopMessages.interactionAccept(
                "s1", 2L, 200L, "market-1", "host", "Jangala", 5L);
        CoopMessages.Message decodedAccept = CoopMessages.decode(CoopMessages.encode(accept));
        assertEquals(CoopMessages.Type.INTERACTION_ACCEPT, decodedAccept.type());
        assertEquals("host", CoopMessages.requiredPayloadString(decodedAccept, "playerId"));
        assertEquals(5L, CoopMessages.requiredPayloadLong(decodedAccept, "hostSeq"));

        CoopMessages.Message reject = CoopMessages.interactionReject(
                "s1", 3L, 300L, "market-1", "already_claimed_by:host");
        CoopMessages.Message decodedReject = CoopMessages.decode(CoopMessages.encode(reject));
        assertEquals(CoopMessages.Type.INTERACTION_REJECT, decodedReject.type());
        assertEquals("already_claimed_by:host",
                CoopMessages.requiredPayloadString(decodedReject, "reason"));

        CoopMessages.Message release = CoopMessages.interactionRelease(
                "s1", 4L, 400L, "market-1", "host");
        CoopMessages.Message decodedRelease = CoopMessages.decode(CoopMessages.encode(release));
        assertEquals(CoopMessages.Type.INTERACTION_RELEASE, decodedRelease.type());
        assertEquals("market-1", CoopMessages.requiredPayloadString(decodedRelease, "entityId"));
        assertEquals("host", CoopMessages.requiredPayloadString(decodedRelease, "playerId"));
    }

    // ---- two players at one station ------------------------------------------------------------

    @Test
    void twoSharedDocksOnOneStationAreBothAccepted() {
        CoopInteractionGate gate = new CoopInteractionGate();

        CoopInteractionGate.ClaimResult host = gate.arbitrate("jangala", "host", "Jangala", true);
        CoopInteractionGate.ClaimResult guest = gate.arbitrate("jangala", "guest", "Jangala", true);

        assertTrue(host.accepted());
        assertTrue(guest.accepted());
        assertTrue(guest.claim().shared());
        assertTrue(gate.holds("jangala", "host"));
        assertTrue(gate.holds("jangala", "guest"));
        assertEquals("host", gate.holderOf("jangala"), "the first holder by host sequence");
        assertEquals("jangala", gate.sharedStationOf("guest"));
        assertEquals("jangala", gate.partnerSharedStation("host"));
        assertEquals("jangala", gate.partnerSharedStation("guest"));
    }

    @Test
    void aSharedDockNeverSharesWithAnExclusiveClaim() {
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate("jangala", "host", "Jangala", false);

        CoopInteractionGate.ClaimResult shared = gate.arbitrate("jangala", "guest", "Jangala", true);
        assertFalse(shared.accepted());
        assertEquals("host", shared.rejectedByPlayerId());

        gate.release("jangala", "host");
        gate.arbitrate("jangala", "host", "Jangala", true);
        CoopInteractionGate.ClaimResult exclusive = gate.arbitrate("jangala", "guest", "Jangala", false);
        assertFalse(exclusive.accepted(), "an exclusive claim needs the entity to itself");
        assertNull(gate.partnerSharedStation("host"), "the rejected guest is docked nowhere");
    }

    @Test
    void releasingOneSharedDockKeepsTheOther() {
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate("jangala", "host", "Jangala", true);
        gate.arbitrate("jangala", "guest", "Jangala", true);

        assertTrue(gate.release("jangala", "host"));
        assertFalse(gate.holds("jangala", "host"));
        assertEquals("guest", gate.holderOf("jangala"));
        assertTrue(gate.isBlockedFor("host"));
        assertTrue(gate.release("jangala", "guest"));
        assertTrue(gate.isEmpty());
    }

    @Test
    void theShopCounterServesOnePlayerAtATime() {
        CoopInteractionGate gate = new CoopInteractionGate();
        String shop = CoopSharedStation.shopIdFor("jangala");
        gate.arbitrate("jangala", "guest", "Jangala", true);

        assertTrue(gate.arbitrate(shop, "host", "Jangala").accepted());
        CoopInteractionGate.ClaimResult second = gate.arbitrate(shop, "guest", "Jangala", true);
        assertFalse(second.accepted(), "a shop is never shared, even when asked");

        assertTrue(gate.partnerAtShop("jangala", "guest"));
        assertFalse(gate.partnerAtShop("jangala", "host"), "your own shop claim is not the partner's");
        assertFalse(gate.partnerAtShop("askonia", "guest"));
        assertFalse(gate.partnerAtShop(null, "guest"));
        // The host at the counter is still docked at the station, for the guest's Join and HUD.
        assertEquals("jangala", gate.sharedStationOf("host"));
        assertEquals("jangala", gate.partnerSharedStation("guest"));

        gate.release(shop, "host");
        assertFalse(gate.partnerAtShop("jangala", "guest"));
        assertTrue(gate.arbitrate(shop, "guest", "Jangala").accepted());
    }

    @Test
    void anExclusiveClaimElsewhereIsNoStation() {
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate("pirate-fleet", "host", "Pirate Armada");
        gate.arbitrate("coop:colony-management", "guest", "colony management");

        assertNull(gate.sharedStationOf("host"));
        assertNull(gate.partnerSharedStation("guest"));
        assertNull(gate.partnerSharedStation("host"));
    }

    @Test
    void theGuestMirrorKeepsBothSharedHoldersAndAnExclusiveAcceptReplacesStaleOnes() {
        CoopInteractionGate mirror = new CoopInteractionGate();
        mirror.applyAccepted(new CoopInteractionClaim("jangala", "host", "Jangala", 1L, true));
        mirror.applyAccepted(new CoopInteractionClaim("jangala", "guest", "Jangala", 2L, true));
        assertTrue(mirror.holds("jangala", "host"));
        assertTrue(mirror.holds("jangala", "guest"));

        // The host only grants an exclusive claim on an entity nobody holds, so any other holder
        // this client still has is one whose release it has not seen.
        mirror.applyAccepted(new CoopInteractionClaim("jangala", "host", "Jangala", 5L));
        assertTrue(mirror.holds("jangala", "host"));
        assertFalse(mirror.holds("jangala", "guest"));
    }
}
