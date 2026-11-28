package coop.campaign;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopGiftTest {

    static final class Fleet implements CoopGift.Engine {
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
}
