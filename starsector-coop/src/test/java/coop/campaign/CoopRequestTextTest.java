package coop.campaign;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Issue #84: the words for item requests, storage and spare officers. */
class CoopRequestTextTest {

    @Test
    void theCargoScreenSaysAPickIsARequest() {
        assertEquals("Keito's cargo: pick what to ask for", CoopRequestText.cargoTitle("Keito"));
        assertEquals("Your partner's cargo: pick what to ask for", CoopRequestText.cargoTitle(""));
        String note = CoopRequestText.cargoNote("Keito", "Fuel 1.", "just now");
        assertTrue(note.contains("Nothing moves until they do"), note);
        assertTrue(note.endsWith("\n\nFuel 1."), note);
    }

    @Test
    void askedSaysWhatWentAndWhatDidNot() {
        assertEquals("Asked Keito for 50 Supplies. Keito chooses whether to send it; the answer shows in"
                        + " your messages.",
                CoopRequestText.asked(List.of(new CoopExchangeText.Item("Supplies", 50f)), 0, "Keito"));
        assertTrue(CoopRequestText.asked(List.of(), 2, "Keito").startsWith("2 items were not asked for"));
        assertEquals("Nothing was asked for.", CoopRequestText.asked(List.of(), 0, "Keito"));
    }

    @Test
    void feedLines() {
        assertEquals("Keito asks you for 50 Supplies. Open Partner Exchange to send it or say no.",
                CoopRequestText.feedAsked("Keito", "Supplies", 50f));
        assertEquals("Your partner said no to your request for 50 Supplies.",
                CoopRequestText.feedAnswered("", "Supplies", 50f, CoopPartnerRequests.Outcome.DECLINED, 0f));
        assertNull(CoopRequestText.feedAnswered("Keito", "Supplies", 50f, CoopPartnerRequests.Outcome.SENT, 50f),
                "a full send is told by the gift's own line");
        assertEquals("Keito sent 30 of the 50 Supplies you asked for; that was all they had.",
                CoopRequestText.feedAnswered("Keito", "Supplies", 50f, CoopPartnerRequests.Outcome.SENT, 30f));
    }

    @Test
    void theOwnersOptions() {
        assertEquals("Requests from Keito (2)", CoopRequestText.requestsOption("Keito", 2));
        assertEquals("Your requests (1)", CoopRequestText.yourRequestsOption(1));
        assertEquals("Send 50 Supplies", CoopRequestText.sendOption("Supplies", 50f, 50f));
        assertEquals("Send 30 Supplies (all you have of the 50)", CoopRequestText.sendOption("Supplies", 50f, 30f));
        assertEquals("Send 50 Supplies (you have none)", CoopRequestText.sendOption("Supplies", 50f, 0f));
        assertEquals("Say no to 50 Supplies", CoopRequestText.declineOption("Supplies", 50f));
        assertTrue(CoopRequestText.requestsIntro("Keito", 8, 6).endsWith("The oldest 6 are below; answer them"
                + " to see the rest."));
        assertTrue(CoopRequestText.requestsIntro("Keito", 1, 1).startsWith("Keito asks you for one item."));
    }

    @Test
    void storageAndOfficerWords() {
        assertEquals("Keito's game shows nothing in storage at any market.", CoopRequestText.storageIntro("Keito", 0));
        assertTrue(CoopRequestText.storageIntro("Keito", 3).contains("at 3 markets"));
        assertEquals("Your partner has no officer waiting for a ship.", CoopRequestText.officersNone(null));
        assertEquals("Took back 1 request.", CoopRequestText.withdrawn(1));
    }
}
