package coop.ui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which partner moves {@link CoopPartnerLog} records, and which of them reach the feed. */
class CoopPartnerLogTest {

    private static final CoopPartnerStatus.Activity NONE = CoopPartnerStatus.Activity.NONE;
    private static final CoopPartnerStatus.Activity BATTLE = CoopPartnerStatus.Activity.IN_BATTLE;

    private static CoopPartnerStatus in(String id, String name, boolean hyperspace) {
        return new CoopPartnerStatus("Alice", true, id, name, hyperspace, false, 5f, 0f, NONE, "", "", 4, 40);
    }

    private static CoopPartnerStatus doing(CoopPartnerStatus base, CoopPartnerStatus.Activity activity, String detail) {
        return new CoopPartnerStatus(base.name(), base.located(), base.locationId(), base.locationName(),
                base.inHyperspace(), base.sameLocation(), base.distance(), base.bearingDegrees(), activity,
                detail, "", base.ships(), base.fleetPoints());
    }

    @Test
    void arrivingInYourSystemIsAnnounced() {
        List<CoopPartnerLog.Event> events = CoopPartnerLog.diff(in("hyperspace", "hyperspace", true),
                in("corvus", "Corvus", false), NONE, "corvus", true);
        assertEquals(1, events.size());
        assertEquals(CoopPartnerLog.Kind.ARRIVED_HERE, events.get(0).kind());
        assertEquals("Coop: Alice arrived in Corvus.", events.get(0).feedLine());
        assertEquals("Arrived in Corvus, where you are", events.get(0).line());
    }

    @Test
    void leavingYourSystemIsAnnounced() {
        List<CoopPartnerLog.Event> events = CoopPartnerLog.diff(in("corvus", "Corvus", false),
                in("hyperspace", "hyperspace", true), NONE, "corvus", true);
        assertEquals(1, events.size());
        assertEquals(CoopPartnerLog.Kind.LEFT_HERE, events.get(0).kind());
        assertEquals("Coop: Alice left Corvus.", events.get(0).feedLine());
        assertEquals("Left Corvus for hyperspace", events.get(0).line());
    }

    @Test
    void jumpsElsewhereAreLoggedButNotAnnounced() {
        List<CoopPartnerLog.Event> events = CoopPartnerLog.diff(in("hyperspace", "hyperspace", true),
                in("askonia", "Askonia", false), NONE, "corvus", true);
        assertEquals(1, events.size());
        assertEquals(CoopPartnerLog.Kind.MOVED, events.get(0).kind());
        assertEquals("", events.get(0).feedLine());
        assertEquals("Jumped to Askonia", events.get(0).line());

        List<CoopPartnerLog.Event> out = CoopPartnerLog.diff(in("askonia", "Askonia", false),
                in("hyperspace", "hyperspace", true), NONE, "corvus", true);
        assertEquals("Entered hyperspace", out.get(0).line());
    }

    /** Both in hyperspace is not "your system": a partner 30 ly away there is not news. */
    @Test
    void hyperspaceArrivalsAreNotAnnounced() {
        List<CoopPartnerLog.Event> events = CoopPartnerLog.diff(in("corvus", "Corvus", false),
                in("hyperspace", "hyperspace", true), NONE, "hyperspace", false);
        assertEquals(1, events.size());
        assertEquals(CoopPartnerLog.Kind.MOVED, events.get(0).kind());
        assertEquals("", events.get(0).feedLine());
    }

    @Test
    void noChangeNoEvents() {
        assertTrue(CoopPartnerLog.diff(in("corvus", "Corvus", false), in("corvus", "Corvus", false), NONE,
                "corvus", true).isEmpty());
        assertTrue(CoopPartnerLog.diff(null, in("corvus", "Corvus", false), NONE, "corvus", true).isEmpty());
        assertTrue(CoopPartnerLog.diff(in("corvus", "Corvus", false), null, NONE, "corvus", true).isEmpty());
    }

    /** A partner who drops out of sight mid-jump and reappears is one jump, judged from the last sighting. */
    @Test
    void anUnlocatedReadingIsNotAJump() {
        CoopPartnerStatus gone = CoopPartnerStatus.unlocated("Alice", NONE, "", "");
        assertTrue(CoopPartnerLog.diff(in("corvus", "Corvus", false), gone, NONE, "corvus", true).isEmpty());
    }

    @Test
    void battlesStartAndEndInTheLogOnly() {
        CoopPartnerStatus here = in("corvus", "Corvus", false);
        List<CoopPartnerLog.Event> start = CoopPartnerLog.diff(here, doing(here, BATTLE, "Pirate Raiders"),
                NONE, "corvus", true);
        assertEquals(1, start.size());
        assertEquals(CoopPartnerLog.Kind.BATTLE_STARTED, start.get(0).kind());
        assertEquals("Started a battle with Pirate Raiders", start.get(0).line());
        assertEquals("", start.get(0).feedLine());

        List<CoopPartnerLog.Event> end = CoopPartnerLog.diff(here, here, BATTLE, "corvus", true);
        assertEquals(1, end.size());
        assertEquals(CoopPartnerLog.Kind.BATTLE_ENDED, end.get(0).kind());
    }

    @Test
    void aBattleEndSaysWhoItWasAgainstAndHowItWent() {
        CoopPartnerStatus here = in("corvus", "Corvus", false);
        List<CoopPartnerLog.Event> won = CoopPartnerLog.diff(here, here, BATTLE, "Pirate Raiders",
                "won the battle", "corvus", true);
        assertEquals(1, won.size());
        assertEquals(CoopPartnerLog.Kind.BATTLE_ENDED, won.get(0).kind());
        assertEquals("Won the battle with Pirate Raiders", won.get(0).line());
        assertEquals("", won.get(0).feedLine(), "the bridge's banner already tells the feed");

        assertEquals("Lost the battle with Pirate Raiders",
                CoopPartnerLog.diff(here, here, BATTLE, "Pirate Raiders", "lost the battle", "corvus", true)
                        .get(0).line());
        assertEquals("Disengaged from Pirate Raiders",
                CoopPartnerLog.diff(here, here, BATTLE, "Pirate Raiders", "disengaged", "corvus", true)
                        .get(0).line());
    }

    @Test
    void aBattleEndWithoutAnOutcomeOrEnemyFallsBack() {
        assertEquals("Battle with Pirate Raiders over", CoopPartnerLog.battleEndedLine("Pirate Raiders", ""));
        assertEquals("Battle over", CoopPartnerLog.battleEndedLine("", ""));
        assertEquals("Battle over", CoopPartnerLog.battleEndedLine(null, null));
        assertEquals("Won the battle", CoopPartnerLog.battleEndedLine("", "won the battle"));
        assertEquals("Finished the battle with Pirate Raiders",
                CoopPartnerLog.battleEndedLine(" Pirate Raiders ", "finished the battle"));
        // The five-argument form is the old one: no enemy, no outcome.
        CoopPartnerStatus here = in("corvus", "Corvus", false);
        assertEquals("Battle over", CoopPartnerLog.diff(here, here, BATTLE, "corvus", true).get(0).line());
    }

    @Test
    void theDockItsShopAndItsHireDeskAreOneVisit() {
        CoopPartnerStatus here = in("corvus", "Corvus", false);
        List<CoopPartnerLog.Event> shop = CoopPartnerLog.diff(here,
                doing(here, CoopPartnerStatus.Activity.SHOPPING, "Jangala"), NONE, "corvus", true);
        assertEquals(1, shop.size(), "going straight to the shop is a visit");
        assertEquals("Visited Jangala", shop.get(0).line());
        assertTrue(CoopPartnerLog.diff(here, doing(here, CoopPartnerStatus.Activity.SHOPPING, "Jangala"),
                CoopPartnerStatus.Activity.IN_DIALOG, "corvus", true).isEmpty(), "dock to shop is the same visit");
        assertTrue(CoopPartnerLog.diff(here, doing(here, CoopPartnerStatus.Activity.IN_DIALOG, "Jangala"),
                CoopPartnerStatus.Activity.HIRING, "corvus", true).isEmpty(), "hire desk back to dock too");
    }

    @Test
    void colonyManagementIsNotAVisit() {
        CoopPartnerStatus here = in("corvus", "Corvus", false);
        assertTrue(CoopPartnerLog.diff(here,
                doing(here, CoopPartnerStatus.Activity.MANAGING_COLONIES, "colony management"), NONE,
                "corvus", true).isEmpty());
    }

    @Test
    void openingADialogIsAVisit() {
        CoopPartnerStatus here = in("corvus", "Corvus", false);
        List<CoopPartnerLog.Event> visit = CoopPartnerLog.diff(here,
                doing(here, CoopPartnerStatus.Activity.IN_DIALOG, "Jangala"), NONE, "corvus", true);
        assertEquals(1, visit.size());
        assertEquals("Visited Jangala", visit.get(0).line());
        assertTrue(CoopPartnerLog.diff(here, doing(here, CoopPartnerStatus.Activity.IN_DIALOG, "Jangala"),
                CoopPartnerStatus.Activity.IN_DIALOG, "corvus", true).isEmpty());
    }

    @Test
    void aRepeatedFeedLineIsHeldBackForTheWindow() {
        CoopPartnerLog log = new CoopPartnerLog();
        String arrived = "Coop: Alice arrived in Corvus.";
        String left = "Coop: Alice left Corvus.";
        assertTrue(log.allowFeed(arrived, 1_000L));
        assertTrue(log.allowFeed(left, 2_000L), "a different line is not held back");
        assertFalse(log.allowFeed(arrived, 3_000L), "bouncing back in repeats nothing");
        assertFalse(log.allowFeed(left, 4_000L));
        assertFalse(log.allowFeed(arrived, 1_000L + CoopPartnerLog.FEED_REPEAT_MILLIS - 1));
        assertTrue(log.allowFeed(arrived, 1_000L + CoopPartnerLog.FEED_REPEAT_MILLIS), "the window ends");
        assertTrue(log.allowFeed("Coop: Alice arrived in Askonia.", 5_000L), "another system is news");
    }

    @Test
    void theFeedGateIgnoresEmptyLinesAndEmptiesWithTheLog() {
        CoopPartnerLog log = new CoopPartnerLog();
        assertFalse(log.allowFeed("", 0L));
        assertFalse(log.allowFeed(null, 0L));
        assertTrue(log.allowFeed("Coop: Alice left Corvus.", 10L));
        log.clear();
        assertTrue(log.allowFeed("Coop: Alice left Corvus.", 20L), "a new session starts with no history");
        // A clock that went backwards (a new process, a reset) never holds a line back for long.
        assertTrue(log.allowFeed("Coop: Alice left Corvus.", 5L));
    }

    @Test
    void theSameLineTwiceInARowIsOneEntryWithACount() {
        CoopPartnerLog log = new CoopPartnerLog();
        log.add("c.1", "Jumped to Corvus");
        log.add("c.2", "Visited Jangala");
        log.add("c.3", "Visited Jangala");
        log.add("c.4", "Visited Jangala");
        List<CoopPartnerLog.Entry> entries = log.entries();
        assertEquals(2, entries.size());
        assertEquals("Visited Jangala (x3)", entries.get(0).line());
        assertEquals("c.4", entries.get(0).date(), "the merged entry carries the newest date");
        assertEquals(3, entries.get(0).count());
        assertEquals("Jumped to Corvus", entries.get(1).line());
    }

    @Test
    void aDifferentLineInBetweenStartsANewEntry() {
        CoopPartnerLog log = new CoopPartnerLog();
        log.add("c.1", "Visited Jangala");
        log.add("c.2", "Visited Ancyra");
        log.add("c.3", "Visited Jangala");
        List<CoopPartnerLog.Entry> entries = log.entries();
        assertEquals(3, entries.size(), "the order of events is never rewritten");
        assertEquals("Visited Jangala", entries.get(0).line());
        assertEquals("Visited Ancyra", entries.get(1).line());
        assertEquals("Visited Jangala", entries.get(2).line());
    }

    @Test
    void mergedRepeatsDoNotPushOlderEntriesOut() {
        CoopPartnerLog log = new CoopPartnerLog();
        log.add("c.0", "Won the battle with Pirate Raiders");
        for (int i = 0; i < CoopPartnerLog.CAPACITY * 2; i++) {
            log.add("c." + (i + 1), "Visited Jangala");
        }
        List<CoopPartnerLog.Entry> entries = log.entries();
        assertEquals(2, entries.size());
        assertEquals("Visited Jangala (x" + (CoopPartnerLog.CAPACITY * 2) + ")", entries.get(0).line());
        assertEquals("Won the battle with Pirate Raiders", entries.get(1).line());
    }

    @Test
    void theLogKeepsTheNewestEntriesFirst() {
        CoopPartnerLog log = new CoopPartnerLog();
        for (int i = 0; i < CoopPartnerLog.CAPACITY + 5; i++) {
            log.add("c." + i, "line " + i);
        }
        log.add("x", "");
        List<CoopPartnerLog.Entry> entries = log.entries();
        assertEquals(CoopPartnerLog.CAPACITY, entries.size());
        assertEquals("line " + (CoopPartnerLog.CAPACITY + 4), entries.get(0).line());
        assertEquals("line 5", entries.get(entries.size() - 1).line());
        log.clear();
        assertTrue(log.entries().isEmpty());
    }
}
