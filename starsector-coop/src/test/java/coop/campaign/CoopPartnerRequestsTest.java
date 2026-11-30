package coop.campaign;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #84: asking the partner for an item. The request and answer lines on the cargo picture, the
 * owner choosing to send or say no, and the promise that one request moves its items at most once.
 */
class CoopPartnerRequestsTest {

    private static final String SESSION = "session-a";

    @AfterEach
    void forgetTheLiveInstance() {
        CoopPartnerInventory.install(null);
    }

    private static CoopGift.Stack supplies(float quantity) {
        return new CoopGift.Stack("RESOURCES", "supplies", "", quantity);
    }

    private static final class Hold implements CoopPartnerInventory.Engine {
        final List<CoopGift.Stack> stacks = new ArrayList<>();

        Hold with(CoopGift.Stack stack) {
            stacks.add(stack);
            return this;
        }

        @Override
        public boolean ruleOn() {
            return true;
        }

        @Override
        public CoopPartnerInventory.Hold localHold() {
            return new CoopPartnerInventory.Hold(0L, 0, 1_000, 500, 0, 100,
                    CoopPartnerInventory.prepare(stacks, new int[1]), 0);
        }
    }

    // ---- the lines ----------------------------------------------------------------------------------

    @Test
    void noRequestsMeansNoLines() {
        assertEquals("", new CoopPartnerRequests().lines());
    }

    @Test
    void aRequestTravelsAsOneLineAndIsReadAsAnIncomingRequest() {
        CoopPartnerRequests asker = new CoopPartnerRequests();
        String id = asker.ask(new CoopGift.Stack("SPECIAL", "industry_bp", "orbital|works", 1f), 1_000L);
        assertNotNull(id);
        String lines = asker.lines();
        assertTrue(lines.startsWith("\nR|" + id + "|SPECIAL|industry_bp|"), lines);

        CoopPartnerRequests owner = new CoopPartnerRequests();
        owner.receive("INV2|0|0|0|0|0|0|0" + lines);
        assertEquals(1, owner.incoming().size());
        CoopPartnerRequests.Request got = owner.incoming(id);
        assertEquals("orbital|works", got.stack().data(), "item data with a | survives");
        assertEquals(1f, got.stack().quantity());
    }

    @Test
    void anAskedQuantityIsRoundedToWholeUnits() {
        CoopPartnerRequests asker = new CoopPartnerRequests();
        asker.ask(supplies(49.6f), 0L);
        assertEquals(50f, asker.outgoing().get(0).stack().quantity());
    }

    @Test
    void idsFromARestartedGameDoNotRepeat() {
        String first = new CoopPartnerRequests().ask(supplies(1f), 1_000L);
        String second = new CoopPartnerRequests().ask(supplies(1f), 2_000L);
        assertFalse(first.equals(second), first + " vs " + second);
    }

    @Test
    void aMalformedRequestLineCostsOnlyItself() {
        CoopPartnerRequests owner = new CoopPartnerRequests();
        owner.receive("INV2|0|0|0|0|0|0|0\nR|bad|RESOURCES|supplies\nR|ok|RESOURCES|fuel||10.0\nA|x|MAYBE|1.0");
        assertEquals(1, owner.incoming().size());
        assertNotNull(owner.incoming("ok"));
    }

    @Test
    void theHoldDecoderSkipsRequestLines() {
        CoopPartnerRequests asker = new CoopPartnerRequests();
        asker.ask(supplies(50f), 0L);
        CoopPartnerInventory.Hold hold = new CoopPartnerInventory.Hold(1L, 2, 3, 4, 5, 6,
                List.of(supplies(10f)), 0);
        CoopPartnerInventory.Hold back = CoopPartnerInventory.Hold.decode(hold.encode() + asker.lines());
        assertEquals(hold, back);
    }

    @Test
    void openRequestsAreCapped() {
        CoopPartnerRequests asker = new CoopPartnerRequests();
        for (int i = 0; i < CoopPartnerRequests.MAX_OPEN; i++) {
            assertNotNull(asker.ask(supplies(1f), 0L));
        }
        assertNull(asker.ask(supplies(1f), 0L), "one too many");
        assertEquals(CoopPartnerRequests.MAX_OPEN, asker.withdrawAll());
        assertTrue(asker.outgoing().isEmpty());
    }

    // ---- the flow ---------------------------------------------------------------------------------

    @Test
    void theOwnerIsToldOnceAndTheAskerHearsTheDecline() {
        CoopPartnerRequests asker = new CoopPartnerRequests();
        CoopPartnerRequests owner = new CoopPartnerRequests();
        String id = asker.ask(supplies(50f), 0L);

        owner.receive("INV2|0|0|0|0|0|0|0" + asker.lines());
        owner.receive("INV2|0|0|0|0|0|0|0" + asker.lines());
        List<CoopPartnerRequests.Notice> told = owner.drainNotices();
        assertEquals(1, told.size(), "a resent picture does not announce the request again");
        assertEquals(CoopPartnerRequests.Notice.Kind.ASKED, told.get(0).kind());

        assertTrue(owner.answer(id, CoopPartnerRequests.Outcome.DECLINED, 0f));
        assertFalse(owner.answer(id, CoopPartnerRequests.Outcome.SENT, 50f), "answered once only");
        assertTrue(owner.incoming().isEmpty());

        asker.receive("INV2|0|0|0|0|0|0|0" + owner.lines());
        List<CoopPartnerRequests.Notice> heard = asker.drainNotices();
        assertEquals(1, heard.size());
        assertEquals(CoopPartnerRequests.Outcome.DECLINED, heard.get(0).answer().outcome());
        assertTrue(asker.outgoing().isEmpty(), "an answered request is closed");

        // The asker no longer lists it: the owner forgets its answer.
        owner.receive("INV2|0|0|0|0|0|0|0" + asker.lines());
        assertEquals("", owner.lines());
    }

    /** A stale picture (sent before the asker read the answer) must not reopen the request. */
    @Test
    void aStalePictureNeverReopensAnAnsweredRequest() {
        CoopPartnerRequests asker = new CoopPartnerRequests();
        CoopPartnerRequests owner = new CoopPartnerRequests();
        String id = asker.ask(supplies(50f), 0L);
        String stale = "INV2|0|0|0|0|0|0|0" + asker.lines();
        owner.receive(stale);
        assertTrue(owner.answer(id, CoopPartnerRequests.Outcome.SENT, 50f));

        owner.receive(stale);
        owner.receive(stale);
        assertTrue(owner.incoming().isEmpty(), "still answered");
        assertTrue(owner.lines().contains("A|" + id + "|SENT|50.0"), "the answer keeps going out");
    }

    @Test
    void aWithdrawnRequestLeavesTheOwnersList() {
        CoopPartnerRequests asker = new CoopPartnerRequests();
        CoopPartnerRequests owner = new CoopPartnerRequests();
        String id = asker.ask(supplies(50f), 0L);
        owner.receive("INV2|0|0|0|0|0|0|0" + asker.lines());
        assertNotNull(owner.incoming(id));
        assertTrue(asker.withdraw(id));
        owner.receive("INV2|0|0|0|0|0|0|0" + asker.lines());
        assertNull(owner.incoming(id));
        assertFalse(owner.answer(id, CoopPartnerRequests.Outcome.SENT, 50f), "nothing to send for it");
    }

    @Test
    void anAnswerToAnUnknownRequestIsIgnored() {
        CoopPartnerRequests asker = new CoopPartnerRequests();
        asker.receive("INV2|0|0|0|0|0|0|0\nA|nobody|SENT|5.0");
        assertTrue(asker.drainNotices().isEmpty());
    }

    @Test
    void sendableIsWhatWasAskedCutToTheHold() {
        CoopPartnerRequests.Request request = new CoopPartnerRequests.Request("r", supplies(50f));
        assertEquals(50f, CoopPartnerRequests.sendable(request, 320f));
        assertEquals(30f, CoopPartnerRequests.sendable(request, 30.7f), "whole units only");
        assertEquals(0.5f, CoopPartnerRequests.sendable(
                new CoopPartnerRequests.Request("f", new CoopGift.Stack("RESOURCES", "fuel", "", 0.5f)), 0.5f));
        assertEquals(0f, CoopPartnerRequests.sendable(request, 0f));
        assertEquals(0f, CoopPartnerRequests.sendable(null, 10f));
    }

    // ---- both sides, through the cargo pictures ------------------------------------------------------

    /**
     * The issue's check, in miniature: the guest asks the host for 50 supplies, the host sends them
     * once, and both pictures settle. A lost copy of the host's picture only delays the answer.
     */
    @Test
    void theGuestAsksTheHostSendsOnceAndALostCopyOnlyDelays() {
        Hold hostHold = new Hold().with(supplies(320f));
        Hold guestHold = new Hold().with(new CoopGift.Stack("RESOURCES", "fuel", "", 90f));
        CoopPartnerInventory host = new CoopPartnerInventory(hostHold);
        CoopPartnerInventory guest = new CoopPartnerInventory(guestHold);
        long now = 0L;
        pass(host, guest, now, false);

        String id = guest.requests().ask(supplies(50f), now);
        now += CoopPartnerInventory.POLL_MILLIS;
        pass(host, guest, now, false);
        CoopPartnerRequests.Request request = host.requests().incoming(id);
        assertNotNull(request, "the host sees the request within one poll");
        assertEquals(CoopPartnerRequests.Notice.Kind.ASKED, host.requests().drainNotices().get(0).kind());

        // The host clicks Send: the gift path runs once, then the request is answered.
        int[] gifts = {0};
        float quantity = CoopPartnerRequests.sendable(request, 320f);
        if (host.requests().incoming(id) != null) {
            gifts[0]++;
            hostHold.stacks.set(0, supplies(320f - quantity));
            assertTrue(host.requests().answer(id, CoopPartnerRequests.Outcome.SENT, quantity));
        }
        // A second click on a stale option finds nothing open.
        if (host.requests().incoming(id) != null) {
            gifts[0]++;
        }
        assertEquals(1, gifts[0]);

        // The host's next picture is lost; the guest still lists the request; the host does not reopen it.
        now += CoopPartnerInventory.POLL_MILLIS;
        pass(host, guest, now, true);
        assertNull(host.requests().incoming(id));
        assertEquals(1, guest.requests().outgoing().size());

        // The half-minute resend carries the answer across.
        for (int i = 0; i < 7; i++) {
            now += CoopPartnerInventory.POLL_MILLIS;
            pass(host, guest, now, false);
        }
        assertTrue(guest.requests().outgoing().isEmpty(), "the guest read the answer");
        List<CoopPartnerRequests.Notice> heard = guest.requests().drainNotices();
        assertEquals(1, heard.size());
        assertEquals(50f, heard.get(0).answer().quantity());
        assertEquals(270f, guest.received().hold().commodity("supplies"), "the guest's view shows the new count");
        assertEquals("", host.requests().lines(), "the host forgot the answer once the guest dropped the request");
    }

    @Test
    void anAnsweredRequestChangesThePictureSoItGoesOutOnTheNextPoll() {
        Hold hold = new Hold().with(supplies(10f));
        CoopPartnerInventory owner = new CoopPartnerInventory(hold);
        assertNotNull(owner.tick(0L, SESSION));
        owner.requests().receive("INV2|0|0|0|0|0|0|0\nR|r1|RESOURCES|supplies||5.0");
        assertNull(owner.tick(CoopPartnerInventory.POLL_MILLIS, SESSION), "nothing of ours changed yet");
        owner.requests().answer("r1", CoopPartnerRequests.Outcome.DECLINED, 0f);
        String body = owner.tick(2 * CoopPartnerInventory.POLL_MILLIS, SESSION);
        assertNotNull(body);
        assertTrue(body.contains("\nA|r1|DECLINED|0.0"), body);
    }

    @Test
    void aNewSessionDropsEveryRequest() {
        CoopPartnerInventory inventory = new CoopPartnerInventory(new Hold());
        inventory.tick(0L, SESSION);
        inventory.requests().ask(supplies(1f), 0L);
        inventory.requests().receive("INV2|0|0|0|0|0|0|0\nR|r1|RESOURCES|fuel||5.0");
        inventory.tick(10L, "session-b");
        assertTrue(inventory.requests().outgoing().isEmpty());
        assertTrue(inventory.requests().incoming().isEmpty());
    }

    @Test
    void theLiveInstancesRequestsAreReachable() {
        assertNull(CoopPartnerInventory.activeRequests());
        CoopPartnerInventory inventory = new CoopPartnerInventory(new Hold());
        CoopPartnerInventory.install(inventory);
        assertEquals(inventory.requests(), CoopPartnerInventory.activeRequests());
    }

    private static void pass(CoopPartnerInventory host, CoopPartnerInventory guest, long now, boolean dropHostCopy) {
        String fromHost = host.tick(now, SESSION);
        String fromGuest = guest.tick(now, SESSION);
        if (fromHost != null && !dropHostCopy) {
            guest.receive(fromHost, now, SESSION);
        }
        if (fromGuest != null) {
            host.receive(fromGuest, now, SESSION);
        }
    }
}
