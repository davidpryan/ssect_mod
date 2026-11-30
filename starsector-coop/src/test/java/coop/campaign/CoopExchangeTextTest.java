package coop.campaign;

import coop.net.CoopConnectionRole;
import coop.ui.CoopHudState;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track: the words Partner Exchange shows, on both machines. */
class CoopExchangeTextTest {

    private static CoopExchangeText.Item item(String name, float quantity) {
        return new CoopExchangeText.Item(name, quantity);
    }

    @Test
    void readyNamesThePartner() {
        CoopExchangeText.Availability a = CoopExchangeText.availability(true, CoopConnectionRole.GUEST,
                CoopHudState.STATUS_SESSION_ACTIVE, "Keito");
        assertTrue(a.ready());
        assertEquals("Ready: Keito is connected.", a.line());
        assertEquals("Ready", a.highlight());
        assertTrue(a.line().contains(a.highlight()), "the highlight must be a substring to be coloured");
    }

    @Test
    void readyWithoutANameSaysYourPartner() {
        assertEquals("Ready: your partner is connected.",
                CoopExchangeText.availability(true, CoopConnectionRole.HOST, null, "  ").line());
    }

    @Test
    void noSessionSaysHostOrJoin() {
        CoopExchangeText.Availability a = CoopExchangeText.availability(false, CoopConnectionRole.NONE,
                CoopHudState.STATUS_NO_SESSION, "");
        assertFalse(a.ready());
        assertEquals("Unavailable: there is no co-op session. Host or join one to use it.", a.line());
        assertTrue(a.line().contains(a.highlight()));
        assertEquals(a.line(), CoopExchangeText.availability(false, null, null, null).line(),
                "no role and no state read the same as no session");
    }

    @Test
    void lobbySaysWaitForStart() {
        assertEquals("Unavailable: the session has not started. It works once the host presses Start session.",
                CoopExchangeText.availability(false, CoopConnectionRole.GUEST, CoopHudState.STATUS_IN_LOBBY,
                        "Ayo").line());
    }

    @Test
    void aDropNamesWhoIsBeingWaitedFor() {
        assertEquals("Unavailable: Ayo dropped and the game is waiting for them to come back.",
                CoopExchangeText.availability(false, CoopConnectionRole.GUEST, CoopHudState.STATUS_RECONNECTING,
                        "Ayo").line());
        assertEquals("Unavailable: Keito dropped and the game is waiting for them to come back.",
                CoopExchangeText.availability(false, CoopConnectionRole.HOST,
                        CoopHudState.STATUS_GUEST_DISCONNECTED_HOLDING, "Keito").line());
    }

    @Test
    void waitingAndRefusedCarryTheHudWording() {
        assertEquals("Unavailable: no partner is connected yet (waiting for guest).",
                CoopExchangeText.availability(false, CoopConnectionRole.HOST,
                        CoopHudState.STATUS_WAITING_FOR_GUEST, "").line());
        assertEquals("Unavailable: the connection was refused (rejected: wrong password).",
                CoopExchangeText.availability(false, CoopConnectionRole.GUEST,
                        CoopHudState.rejectedStatus("wrong password"), "").line());
    }

    @Test
    void anActiveStateWithNoLinkStillSaysNotConnected() {
        assertEquals("Unavailable: Keito is not connected (session active).",
                CoopExchangeText.availability(false, CoopConnectionRole.HOST, CoopHudState.STATUS_SESSION_ACTIVE,
                        "Keito").line());
    }

    @Test
    void shipsGivenListsEveryShipAndWhatStayed() {
        assertEquals("Gave the ISS Kite to Keito.",
                CoopExchangeText.shipsGiven(List.of("ISS Kite"), List.of(), "Keito"));
        assertEquals("Gave the ISS Kite, the HSS Wolf and the ISS Lasher to your partner.",
                CoopExchangeText.shipsGiven(List.of("ISS Kite", "HSS Wolf", "ISS Lasher"), List.of(), ""));
        assertEquals("Gave the ISS Kite to Keito. Nothing was sent for the HSS Wolf; you kept it.",
                CoopExchangeText.shipsGiven(List.of("ISS Kite"), List.of("HSS Wolf"), "Keito"));
        assertEquals("Nothing was sent for the HSS Wolf and the ISS Lasher; you kept them.",
                CoopExchangeText.shipsGiven(List.of(), List.of("HSS Wolf", "ISS Lasher"), "Keito"));
        assertEquals("Nothing was sent.", CoopExchangeText.shipsGiven(List.of(), List.of(), "Keito"));
    }

    @Test
    void cargoLinesNameItemsAndCounts() {
        List<CoopExchangeText.Item> items = List.of(item("Supplies", 10f), item("Heavy Machinery", 2f));
        assertEquals("Sent 10 Supplies and 2 Heavy Machinery to Keito.", CoopExchangeText.cargoSent(items, "Keito"));
        assertEquals("Keito sent you 10 Supplies and 2 Heavy Machinery.",
                CoopExchangeText.cargoReceived(items, "Keito"));
        assertEquals("Your partner sent you 10 Supplies and 2 Heavy Machinery.",
                CoopExchangeText.cargoReceived(items, ""));
        assertEquals("Nothing was sent.", CoopExchangeText.cargoSent(List.of(), "Keito"));
        assertEquals("Your partner sent you cargo.", CoopExchangeText.cargoReceived(List.of(), null));
    }

    @Test
    void longCargoListsStopAfterFourNames() {
        List<CoopExchangeText.Item> items = List.of(item("Supplies", 10f), item("Fuel", 200f),
                item("Crew", 5f), item("Metals", 1200f), item("Volatiles", 3f), item("Organics", 4f));
        assertEquals("10 Supplies, 200 Fuel, 5 Crew, 1,200 Metals and 2 more", CoopExchangeText.describe(items));
    }

    @Test
    void stacksOfOneItemAreCountedTogether() {
        assertEquals("15 Supplies and 1 Light Mortar", CoopExchangeText.describe(List.of(
                item("Supplies", 10f), item("Light Mortar", 1f), item("Supplies", 5f))));
    }

    @Test
    void countsAreWholeUnlessTheyAreNot() {
        assertEquals("3", CoopExchangeText.count(3f));
        assertEquals("3", CoopExchangeText.count(2.99f));
        assertEquals("2.5", CoopExchangeText.count(2.5f));
        assertEquals("12,000", CoopExchangeText.count(12000f));
    }

    @Test
    void aBlankItemNameStillReads() {
        assertEquals("2 item", CoopExchangeText.describe(List.of(item(" ", 2f))));
    }

    @Test
    void shipReceivedNamesShipHullAndPartner() {
        assertEquals("Keito gave you the ISS Kite (Kite-class).",
                CoopExchangeText.shipReceived("ISS Kite", "Kite-class", "Keito"));
        assertEquals("Your partner gave you a ship.", CoopExchangeText.shipReceived("", null, ""));
    }

    @Test
    void introNamesThePartnerAndWhatStays() {
        String intro = CoopExchangeText.intro("Keito");
        assertTrue(intro.startsWith("Hand ships or cargo to Keito."), intro);
        assertTrue(intro.contains("Officers stay with you"), intro);
    }

    @Test
    void shipGiftsWaitForThePartnersBattle() {
        assertEquals("Keito is in a battle, so ships stay with you until it ends. Cargo can still go now.",
                CoopExchangeText.shipsWaitForBattle("Keito"));
        assertTrue(CoopExchangeText.shipsWaitForBattle("").startsWith("Your partner is in a battle"));
    }

    @Test
    void integratedCoreShipsAreNamedOnce() {
        assertEquals("The Lumen stays with you: an integrated AI core cannot leave its ship.",
                CoopExchangeText.integratedCoresStay(List.of("Lumen")));
        assertEquals("The Lumen and the Glimmer stay with you: an integrated AI core cannot leave its ship.",
                CoopExchangeText.integratedCoresStay(List.of("Lumen", "Glimmer")));
        assertEquals("", CoopExchangeText.integratedCoresStay(List.of()));
    }

    // ---- Archon track coop.partnerInventory: the look-only views ---------------------------------

    @Test
    void possessiveReadsNaturally() {
        assertEquals("Keito's", CoopExchangeText.possessive("Keito"));
        assertEquals("James'", CoopExchangeText.possessive("James"));
        assertEquals("your partner's", CoopExchangeText.possessive(" "));
    }

    @Test
    void theViewOptionsNameThePartner() {
        assertEquals("View Keito's ships", CoopExchangeText.viewShipsOption("Keito"));
        assertEquals("View your partner's cargo", CoopExchangeText.viewCargoOption(null));
        assertTrue(CoopExchangeText.introWithViews("Keito").startsWith(CoopExchangeText.intro("Keito")));
        assertTrue(CoopExchangeText.introWithViews("Keito").contains("looking never moves anything"));
    }

    @Test
    void theCargoScreenSaysItIsACopy() {
        assertEquals("Keito's cargo (look only)", CoopExchangeText.partnerCargoTitle("Keito"));
        assertEquals("Your partner's cargo (look only)", CoopExchangeText.partnerCargoTitle(""));
        String note = CoopExchangeText.partnerCargoNote("Keito", "Fuel 1.", "just now");
        assertTrue(note.startsWith("A copy of Keito's cargo hold, updated just now."), note);
        assertTrue(note.contains("Nothing here can be taken or changed"), note);
        assertTrue(note.endsWith("\n\nFuel 1."), note);
        assertFalse(CoopExchangeText.partnerCargoNote("Keito", "", "just now").contains("\n"));
        assertTrue(CoopExchangeText.partnerCargoNothingTaken("Keito").startsWith("Nothing was taken"));
    }

    @Test
    void theMissingViewsSayWhyAndWhatToDo() {
        assertTrue(CoopExchangeText.partnerShipsMissing("Keito").contains("after Keito connects"));
        assertTrue(CoopExchangeText.partnerShipsMissing("").contains("after they connect"));
        assertTrue(CoopExchangeText.partnerCargoMissing("Keito").startsWith("Keito's cargo list has not arrived"));
        assertEquals("Your fleet beside Keito's (1 ship). Hover over a ship for its weapons, hullmods and"
                + " officer. This is a look-only view.", CoopExchangeText.partnerShipsShown("Keito", 1));
        assertTrue(CoopExchangeText.partnerShipsShown("Keito", 12).contains("(12 ships)"));
    }

    /** Issue #116: the words the exchange adds to the one link-change line. */
    @Test
    void closedForALinkDropReadsInsideTheLinkLine() {
        org.junit.jupiter.api.Assertions.assertEquals(
                "Lost the link to Sam: closed Partner Exchange (nothing more was sent).",
                "Lost the link to Sam: " + CoopExchangeText.closedForLink() + ".");
    }
}
