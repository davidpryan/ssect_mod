package coop.campaign;

import coop.campaign.CoopGift.Gift;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopGiftTest {

    static class Fleet implements CoopGift.Engine {
        final List<String> ships = new ArrayList<>();
        final List<CoopGift.Stack> cargo = new ArrayList<>();
        final List<String> lines = new ArrayList<>();
        boolean refuse;

        @Override public boolean addShip(String encodedDetail) {
            if (refuse) {
                return false;
            }
            ships.add(encodedDetail);
            return true;
        }

        @Override public boolean addCargo(List<CoopGift.Stack> stacks) {
            if (refuse) {
                return false;
            }
            cargo.addAll(stacks);
            return true;
        }

        @Override public void notifyPlayer(String text) { lines.add(text); }
    }

    static final class Wire implements CoopGift.Link {
        final List<String> sent = new ArrayList<>();
        boolean connected = true;
        boolean throwOnSend;
        int seq;

        @Override public boolean canSend() { return connected; }
        @Override public String mintLedgerId() { return "gift-s1-host-" + (++seq); }
        @Override public void send(String body) {
            if (throwOnSend) {
                throw new IllegalStateException("socket gone");
            }
            sent.add(body);
        }
    }

    @Test
    void aShipArrivesOnceAndLeavesTheGiver() {
        Wire wire = new Wire();
        CoopGift giver = new CoopGift(new Fleet(), wire);
        Fleet partnerFleet = new Fleet();
        CoopGift partner = new CoopGift(partnerFleet, new Wire());
        boolean[] removed = {false};
        assertTrue(giver.giveShip("detail|with\\pipes|and\nnewline", () -> removed[0] = true));
        assertTrue(removed[0]);
        assertTrue(partner.receive(wire.sent.get(0)));
        assertFalse(partner.receive(wire.sent.get(0)), "a replay gives nothing twice");
        assertEquals(List.of("detail|with\\pipes|and\nnewline"), partnerFleet.ships);
    }

    @Test
    void cargoRoundTripsEveryField() {
        Wire wire = new Wire();
        CoopGift giver = new CoopGift(new Fleet(), wire);
        Fleet partnerFleet = new Fleet();
        CoopGift partner = new CoopGift(partnerFleet, new Wire());
        List<CoopGift.Stack> stacks = List.of(
                new CoopGift.Stack("RESOURCES", "supplies", "", 120f),
                new CoopGift.Stack("WEAPONS", "heavymauler", "", 2f),
                new CoopGift.Stack("SPECIAL", "ship_bp", "onslaught|x", 1f));
        assertTrue(giver.giveCargo(stacks, () -> { }));
        assertTrue(partner.receive(wire.sent.get(0)));
        assertEquals(stacks, partnerFleet.cargo);
    }

    @Test
    void nothingLeavesWithoutAPartner() {
        Wire wire = new Wire();
        wire.connected = false;
        CoopGift giver = new CoopGift(new Fleet(), wire);
        boolean[] removed = {false};
        assertFalse(giver.giveShip("x", () -> removed[0] = true));
        assertFalse(removed[0]);
        assertTrue(wire.sent.isEmpty());
    }

    @Test
    void aFailedSendKeepsTheGift() {
        Wire wire = new Wire();
        wire.throwOnSend = true;
        CoopGift giver = new CoopGift(new Fleet(), wire);
        boolean[] removed = {false};
        assertFalse(giver.giveCargo(List.of(new CoopGift.Stack("RESOURCES", "fuel", "", 5f)),
                () -> removed[0] = true));
        assertFalse(removed[0]);
    }

    @Test
    void aGiftTheReceiverCouldNotBuildCanBeRedelivered() {
        Wire wire = new Wire();
        CoopGift giver = new CoopGift(new Fleet(), wire);
        Fleet partnerFleet = new Fleet();
        CoopGift partner = new CoopGift(partnerFleet, new Wire());
        giver.giveShip("x", () -> { });
        partnerFleet.refuse = true;
        assertFalse(partner.receive(wire.sent.get(0)));
        partnerFleet.refuse = false;
        assertTrue(partner.receive(wire.sent.get(0)));
    }

    @Test
    void malformedBodiesAddNothing() {
        Fleet partnerFleet = new Fleet();
        CoopGift partner = new CoopGift(partnerFleet, new Wire());
        assertFalse(partner.receive("junk"));
        assertFalse(partner.receive("Z|id|x"));
        assertFalse(partner.receive("C|id|RESOURCES|fuel||-3"));
        assertTrue(partnerFleet.ships.isEmpty());
        assertTrue(partnerFleet.cargo.isEmpty());
    }
    // ---- Archon review: nothing lost between giver and receiver ---------------------------------

    @Test
    void aGiftThatCannotBeAddedYetIsRetriedEachFrame() {
        // The transport acknowledges a gift on arrival, before it is added, so a refused add used
        // to be the end of it: the giver had already removed the ship.
        Wire wire = new Wire();
        CoopGift giver = new CoopGift(new Fleet(), wire);
        Fleet partnerFleet = new Fleet();
        CoopGift partner = new CoopGift(partnerFleet, new Wire());
        giver.giveShip("ship-a", () -> { });
        partnerFleet.refuse = true; // no fleet this frame (a respawn window)
        assertFalse(partner.receive(wire.sent.get(0)));
        assertEquals(1, partner.pendingCount());
        partner.tick();
        partnerFleet.refuse = false;
        partner.tick();
        assertEquals(List.of("ship-a"), partnerFleet.ships);
        assertEquals(0, partner.pendingCount());
        assertFalse(partner.receive(wire.sent.get(0)), "added once; a replay gives nothing");
    }

    @Test
    void aGiftThatStillCannotBeAddedGoesBackToTheGiver() {
        Wire giverWire = new Wire();
        Fleet giverFleet = new Fleet();
        CoopGift giver = new CoopGift(giverFleet, giverWire);
        Fleet partnerFleet = new Fleet();
        Wire partnerWire = new Wire();
        CoopGift partner = new CoopGift(partnerFleet, partnerWire);
        giver.giveShip("ship-a", () -> { });
        partnerFleet.refuse = true;
        partner.receive(giverWire.sent.get(0));
        for (int i = 0; i < CoopGift.RETRY_FRAMES; i++) {
            partner.tick();
        }
        assertEquals(1, partnerWire.sent.size(), "sent back");
        assertEquals(0, partner.pendingCount());
        assertTrue(giver.receive(partnerWire.sent.get(0)));
        assertEquals(List.of("ship-a"), giverFleet.ships);
        partnerFleet.refuse = false;
        assertFalse(partner.receive(giverWire.sent.get(0)), "the original cannot land after it went back");
        assertTrue(partnerFleet.ships.isEmpty());
    }

    @Test
    void aReturnedGiftIsNeverBouncedAgain() {
        Fleet giverFleet = new Fleet();
        Wire giverWire = new Wire();
        CoopGift giver = new CoopGift(giverFleet, giverWire);
        giverFleet.refuse = true;
        assertFalse(giver.receive(CoopGift.encode(CoopGift.SHIP, CoopGift.RETURN_PREFIX + "gift-1", "ship-a")));
        for (int i = 0; i < CoopGift.RETRY_FRAMES; i++) {
            giver.tick();
        }
        assertTrue(giverWire.sent.isEmpty());
        assertEquals(0, giver.pendingCount());
        assertTrue(giverFleet.lines.stream().anyMatch(l -> l.contains("lost")));
    }

    @Test
    void anUndeliveredGiftComesBackIntoTheGiversFleet() {
        Wire wire = new Wire();
        Fleet giverFleet = new Fleet();
        CoopGift giver = new CoopGift(giverFleet, wire);
        giver.giveCargo(List.of(new CoopGift.Stack("RESOURCES", "fuel", "", 50f)), () -> { });
        giver.onDiscarded(wire.sent.get(0), "session-end");
        assertEquals(List.of(new CoopGift.Stack("RESOURCES", "fuel", "", 50f)), giverFleet.cargo);
        giver.onDiscarded(wire.sent.get(0), "session-end");
        assertEquals(1, giverFleet.cargo.size(), "taken back once");
        // Had the partner also sent it back, the copy is the same ledger and pays nothing.
        Gift sentBack = CoopGift.decode(wire.sent.get(0));
        assertFalse(giver.receive(CoopGift.encode(CoopGift.CARGO, CoopGift.RETURN_PREFIX + sentBack.ledgerId(),
                CoopGift.encodeStacks(sentBack.stacks()))));
        assertEquals(1, giverFleet.cargo.size());
    }

    @Test
    void aDiscardOfSomeoneElsesGiftChangesNothing() {
        Fleet giverFleet = new Fleet();
        CoopGift giver = new CoopGift(giverFleet, new Wire());
        giver.onDiscarded(CoopGift.encode(CoopGift.SHIP, "gift-other", "ship-z"), "session-end");
        giver.onDiscarded("junk", "session-end");
        assertTrue(giverFleet.ships.isEmpty());
    }

    @Test
    void anAddThatThrowsIsNotRetriedIntoADuplicate() {
        Wire wire = new Wire();
        CoopGift giver = new CoopGift(new Fleet(), wire);
        int[] calls = {0};
        CoopGift partner = new CoopGift(new Fleet() {
            @Override public boolean addShip(String encodedDetail) {
                calls[0]++;
                throw new IllegalStateException("half built");
            }
        }, new Wire());
        giver.giveShip("ship-a", () -> { });
        partner.receive(wire.sent.get(0));
        partner.tick();
        assertEquals(1, calls[0]);
        assertEquals(0, partner.pendingCount());
    }
}
