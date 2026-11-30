package coop.campaign;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #143: Partner Exchange's Send cargo screen shows both fleets' free room and warns before over-sending. */
class CoopSendCargoRoomTest {

    private static final CoopSendCargoRoom.Room MINE = new CoopSendCargoRoom.Room(820f, 1200f, 450f, 600f, 260f, 400f);
    private static final CoopSendCargoRoom.Room DANA = new CoopSendCargoRoom.Room(900f, 1000f, 100f, 300f, 90f, 100f);

    @AfterEach
    void forget() {
        CoopSendCargoRoom.clear();
    }

    private static CoopSendCargoRoom.Load cargo(float space) {
        return new CoopSendCargoRoom.Load(space, 0f, 0f);
    }

    @Test
    void nothingPickedShowsFreeCargoSpaceForBoth() {
        List<CoopSendCargoRoom.Line> lines = CoopSendCargoRoom.panel(MINE, DANA, "just now", true,
                CoopSendCargoRoom.Load.NONE, "Dana");
        assertEquals(2, lines.size());
        assertEquals("Your fleet: cargo space 380 free of 1,200.", lines.get(0).text());
        assertEquals("Dana's fleet (as of just now): cargo space 100 free of 1,000.", lines.get(1).text());
        assertFalse(lines.get(1).warn());
    }

    @Test
    void pickedCargoShowsTheRoomAfterOnBothSides() {
        List<CoopSendCargoRoom.Line> lines = CoopSendCargoRoom.panel(MINE, DANA, "4 seconds ago", true,
                cargo(60f), "Dana");
        assertEquals("Your fleet: cargo space 380 free of 1,200 (440 free after sending).", lines.get(0).text());
        assertEquals("Dana's fleet (as of 4 seconds ago): cargo space 100 free of 1,000 (40 free after this gift).",
                lines.get(1).text());
        assertEquals(2, lines.size(), "it fits: no warning");
    }

    @Test
    void tooMuchCargoWarns() {
        List<CoopSendCargoRoom.Line> lines = CoopSendCargoRoom.panel(MINE, DANA, "just now", true, cargo(120f), "Dana");
        assertEquals(3, lines.size());
        assertTrue(lines.get(1).text().endsWith("(20 over after this gift)."), lines.get(1).text());
        assertTrue(lines.get(2).warn());
        assertEquals("Too much for Dana: 20 cargo space over what their fleet can hold. It still arrives if you"
                + " send it, but their fleet goes over capacity until they make room.", lines.get(2).text());
    }

    @Test
    void fuelAndBerthsShowOnlyWhenPicked() {
        CoopSendCargoRoom.Load load = new CoopSendCargoRoom.Load(0f, 250f, 15f);
        List<CoopSendCargoRoom.Line> lines = CoopSendCargoRoom.panel(MINE, DANA, "just now", true, load, "Dana");
        assertEquals("Your fleet: cargo space 380 free of 1,200; fuel room 150 free of 600 (400 free after sending);"
                + " berths 140 free of 400 (155 free after sending).", lines.get(0).text());
        assertEquals("Dana's fleet (as of just now): cargo space 100 free of 1,000; fuel room 200 free of 300"
                + " (50 over after this gift); berths 10 free of 100 (5 over after this gift).", lines.get(1).text());
        assertEquals("Too much for Dana: 50 fuel and 5 berths over what their fleet can hold. It still arrives if"
                + " you send it, but their fleet goes over capacity until they make room.", lines.get(2).text());
    }

    @Test
    void aLimitThePickDoesNotAddToNeverWarns() {
        CoopSendCargoRoom.Room overFull = new CoopSendCargoRoom.Room(1100f, 1000f, 0f, 300f, 0f, 100f);
        assertEquals("", CoopSendCargoRoom.overflow(overFull, new CoopSendCargoRoom.Load(0f, 10f, 0f), "Dana"),
                "their cargo hold was already over; fuel alone does not make it worse");
        assertEquals("", CoopSendCargoRoom.overflow(DANA, CoopSendCargoRoom.Load.NONE, "Dana"));
        assertEquals("", CoopSendCargoRoom.overflow(null, cargo(5000f), "Dana"), "unknown room: no warning");
        assertEquals("", CoopSendCargoRoom.overflow(DANA, cargo(100f), "Dana"), "exactly full fits");
    }

    @Test
    void unknownPartnerSaysWhy() {
        List<CoopSendCargoRoom.Line> waiting = CoopSendCargoRoom.panel(MINE, null, "", true, cargo(10f), "");
        assertEquals("Your partner's free space is not known: their cargo picture has not arrived yet. Whatever"
                + " you send still arrives; it can put their fleet over capacity.", waiting.get(1).text());
        List<CoopSendCargoRoom.Line> off = CoopSendCargoRoom.panel(MINE, null, "", false, cargo(10f), "Dana");
        assertTrue(off.get(1).text().startsWith("Dana's free space is not known: the host has \"See your partner's"
                + " cargo and ships\" off in Coop Options."), off.get(1).text());
    }

    @Test
    void partnerRoomComesFromTheirCargoPicture() {
        CoopPartnerInventory.Hold hold = new CoopPartnerInventory.Hold(0L, 900, 1000, 300, 90, 100,
                List.of(new CoopGift.Stack("RESOURCES", "fuel", "", 100f),
                        new CoopGift.Stack("RESOURCES", "supplies", "", 50f)), 0);
        assertEquals(DANA, CoopSendCargoRoom.partnerRoom(hold));
        assertNull(CoopSendCargoRoom.partnerRoom(null));
    }

    @Test
    void giftsSentAfterThePictureCountAgainstIt() {
        CoopPartnerInventory.Hold hold = new CoopPartnerInventory.Hold(0L, 900, 1000, 300, 90, 100, List.of(), 0);
        CoopSendCargoRoom.noteSent(cargo(30f), 1_000L);   // before the picture: already in it
        CoopSendCargoRoom.noteSent(cargo(40f), 6_000L);   // after: not yet
        CoopSendCargoRoom.Room now = CoopSendCargoRoom.partnerRoomNow(hold, 5_000L, 7_000L);
        assertEquals(60f, now.freeCargo(), 0.001f);
        CoopSendCargoRoom.Room later = CoopSendCargoRoom.partnerRoomNow(hold, 5_000L,
                6_000L + CoopSendCargoRoom.SENT_MEMORY_MILLIS + 1L);
        assertEquals(100f, later.freeCargo(), 0.001f, "a gift is forgotten after a minute");
    }

    @Test
    void touchedSortsWireStacksIntoTheirLimits() {
        CoopSendCargoRoom.Load load = CoopSendCargoRoom.touched(List.of(
                new CoopGift.Stack("RESOURCES", "fuel", "", 20f),
                new CoopGift.Stack("RESOURCES", "crew", "", 5f),
                new CoopGift.Stack("RESOURCES", "marines", "", 3f),
                new CoopGift.Stack("RESOURCES", "supplies", "", 10f),
                new CoopGift.Stack("WEAPONS", "lightmortar", "", 2f)));
        assertEquals(new CoopSendCargoRoom.Load(12f, 20f, 8f), load);
    }

    @Test
    void receiverIsToldWhenAGiftPutsThemOverCapacity() {
        CoopSendCargoRoom.Room after = new CoopSendCargoRoom.Room(1020f, 1000f, 350f, 300f, 90f, 100f);
        assertEquals("Your fleet is now over capacity (cargo 1,020 of 1,000 and fuel 350 of 300). Nothing was lost;"
                + " store, sell or drop some to make room.",
                CoopSendCargoRoom.receivedOverCapacity(after, new CoopSendCargoRoom.Load(5f, 10f, 1f)));
        assertEquals("", CoopSendCargoRoom.receivedOverCapacity(after, new CoopSendCargoRoom.Load(0f, 0f, 1f)),
                "berths still fit, and the gift added to nothing else");
        assertEquals("", CoopSendCargoRoom.receivedOverCapacity(DANA, cargo(5f)));
    }

    @Test
    void confirmAsksToSendAnyway() {
        assertEquals("Too much. Send it anyway?", CoopSendCargoRoom.confirmOversized("Too much."));
    }
}
