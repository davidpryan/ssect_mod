package coop.campaign;

import coop.net.CoopMessages;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track, shared host bounties: the {@code BOUNTY_SET} record and its codec. */
class CoopHostBountyTest {

    static CoopHostBounty bounty(String id, String fleetId, CoopHostBounty.Stage stage) {
        return new CoopHostBounty(id, fleetId, "Jaen Vorhees", "graphics/portraits/portrait_pirate03.png",
                "hegemony", "PIRATE", 120_000, 4, 37, "planet_x|y", "Kazeron's moon", "Askonia star system",
                "Eagle-class cruiser", stage, stage == CoopHostBounty.Stage.COMPLETED ? 120_000 : 0,
                stage == CoopHostBounty.Stage.COMPLETED ? "guest-1" : "");
    }

    @Test
    void aRecordRoundTripsWithDelimitersInsideItsFields() {
        CoopHostBounty record = bounty("person|7", "fleet\n9", CoopHostBounty.Stage.ACTIVE);
        assertEquals(record, CoopHostBounty.decode(record.encode()));
        List<CoopHostBounty> set = List.of(record, bounty("p2", "f2", CoopHostBounty.Stage.COMPLETED));
        assertEquals(set.size(), CoopHostBounty.decodeSet(CoopHostBounty.encodeSet(set)).size());
        assertTrue(CoopHostBounty.decodeSet(CoopHostBounty.encodeSet(set)).containsAll(set));
    }

    @Test
    void theEmptySetIsAValue() {
        assertEquals("", CoopHostBounty.encodeSet(List.of()));
        assertTrue(CoopHostBounty.decodeSet("").isEmpty());
    }

    @Test
    void aNewerBuildsExtraFieldsAreIgnoredAndItsUnknownStageReadsAsOver() {
        CoopHostBounty record = bounty("p1", "f1", CoopHostBounty.Stage.ACTIVE);
        assertEquals(record, CoopHostBounty.decode(record.encode() + "|something-new"));
        assertEquals(CoopHostBounty.Stage.ENDED, CoopHostBounty.parseStage("ESCAPED"),
                "a stage this build does not know must never show as a live bounty");
        assertThrows(IllegalArgumentException.class, () -> CoopHostBounty.decode("p1|f1|name"));
        assertThrows(IllegalArgumentException.class, () -> CoopHostBounty.decode(
                record.encode().replace("|120000|", "|lots|")));
    }

    @Test
    void aBountyNeedsAnId() {
        assertThrows(RuntimeException.class, () -> bounty("", "f1", CoopHostBounty.Stage.ACTIVE));
    }

    @Test
    void daysRoundUpAndNegativesClampToZero() {
        assertEquals(1, CoopHostBounty.bucketDays(0.2f));
        assertEquals(3, CoopHostBounty.bucketDays(2.01f));
        assertEquals(0, CoopHostBounty.bucketDays(-4f));
        assertEquals(0, CoopHostBounty.bucketDays(Float.NaN));
        CoopHostBounty negative = new CoopHostBounty("p", "", "", "", "", "", -5, -1, -2, "", "", "", "",
                null, -3, "");
        assertEquals(0, negative.credits());
        assertEquals(0, negative.daysLeft());
        assertEquals(CoopHostBounty.Stage.ACTIVE, negative.stage());
    }

    @Test
    void theSetHashIgnoresOrderButNotADayTickingDown() {
        CoopHostBounty a = bounty("a", "fa", CoopHostBounty.Stage.ACTIVE);
        CoopHostBounty b = bounty("b", "fb", CoopHostBounty.Stage.ACTIVE);
        assertEquals(CoopHostBounty.setHash(List.of(a, b)), CoopHostBounty.setHash(List.of(b, a)));
        CoopHostBounty later = new CoopHostBounty("a", "fa", a.personName(), a.portrait(), a.factionId(),
                a.bountyType(), a.credits(), a.level(), a.daysLeft() - 1, a.hideoutEntityId(), a.hideoutName(),
                a.systemName(), a.flagshipHull(), a.stage(), a.payment(), a.collectedBy());
        assertNotEquals(CoopHostBounty.setHash(List.of(a, b)), CoopHostBounty.setHash(List.of(later, b)));
    }

    @Test
    void theMessageCarriesTheSetUnderItsKey() {
        String encoded = CoopHostBounty.encodeSet(List.of(bounty("p1", "f1", CoopHostBounty.Stage.ACTIVE)));
        CoopMessages.Message message = CoopMessages.bountySet("session-a", 4L, 100L, encoded);
        assertEquals(CoopMessages.Type.BOUNTY_SET, message.type());
        assertEquals(encoded, CoopMessages.requiredPayloadString(message, "bounties"));
        assertEquals("BOUNTY_SET", CoopMessages.Type.BOUNTY_SET.name(), "pinned: the wire names the type");
    }
}
