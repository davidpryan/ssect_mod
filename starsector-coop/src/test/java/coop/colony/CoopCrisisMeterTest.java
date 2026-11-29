package coop.colony;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The host's colony crisis meter as data: the codec and the lines the guest's page prints. */
class CoopCrisisMeterTest {

    static CoopCrisisMeter sample() {
        return new CoopCrisisMeter(320, 600, 25,
                List.of(new CoopCrisisMeter.Stage("START", 0, true, ""),
                        new CoopCrisisMeter.Stage("MINOR_EVENT", 300, true, "Pirates"),
                        new CoopCrisisMeter.Stage("HA_EVENT", 600, false, "Luddic Path")),
                List.of(new CoopCrisisMeter.Factor("Pirate activity", 15, false),
                        new CoopCrisisMeter.Factor("Colony defenses", -5, false),
                        new CoopCrisisMeter.Factor("Destroyed a pirate base", -50, true)),
                List.of(new CoopCrisisMeter.SystemDanger("Corvus", "High", "Pirates, Luddic Path")));
    }

    @Test
    void aMeterSurvivesTheWireUnchanged() {
        CoopCrisisMeter meter = sample();
        assertEquals(meter, CoopCrisisMeter.decode(meter.encode()));
    }

    @Test
    void textWithTheDelimitersInItRoundTrips() {
        CoopCrisisMeter meter = new CoopCrisisMeter(1, 600, 0, List.of(),
                List.of(new CoopCrisisMeter.Factor("50% more | pirates\nnext line \\ end", 3, false)),
                List.of(new CoopCrisisMeter.SystemDanger("A|B", "Low", "x\ny")));
        assertEquals(meter, CoopCrisisMeter.decode(meter.encode()));
    }

    @Test
    void theEmptyBlobIsNoMeter() {
        assertNull(CoopCrisisMeter.decode(""));
        assertEquals("", CoopCrisisMeter.hashOf(""));
        assertEquals("", CoopCrisisMeter.hashOf(null));
    }

    @Test
    void aBlobWithoutItsMeterLineIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> CoopCrisisMeter.decode("S|HA_EVENT|600|0|"));
        assertThrows(IllegalArgumentException.class, () -> CoopCrisisMeter.decode("M|abc|600|0"));
    }

    @Test
    void aLineKindFromANewerHostIsSkipped() {
        CoopCrisisMeter meter = sample();
        CoopCrisisMeter read = CoopCrisisMeter.decode(meter.encode() + "\nX|something new|1");
        assertEquals(meter, read);
    }

    @Test
    void theHashMovesWithTheMeterAndOnlyThen() {
        String a = sample().encode();
        assertEquals(CoopCrisisMeter.hashOf(a), CoopCrisisMeter.hashOf(sample().encode()));
        CoopCrisisMeter moved = new CoopCrisisMeter(321, 600, 25, sample().stages(), sample().factors(),
                sample().systems());
        assertNotEquals(CoopCrisisMeter.hashOf(a), CoopCrisisMeter.hashOf(moved.encode()));
    }

    @Test
    void listsAndTextAreCappedSoOneOddMeterCannotGrowTheMessage() {
        List<CoopCrisisMeter.SystemDanger> systems = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            systems.add(new CoopCrisisMeter.SystemDanger("System " + i, "Low", ""));
        }
        CoopCrisisMeter meter = new CoopCrisisMeter(0, 600, 0, List.of(),
                List.of(new CoopCrisisMeter.Factor("x".repeat(500), 1, false)), systems);
        assertEquals(CoopCrisisMeter.MAX_SYSTEMS, meter.systems().size());
        assertEquals(CoopCrisisMeter.MAX_TEXT, meter.factors().get(0).desc().length());
    }

    @Test
    void thePageListsOnlyTheStagesStillAheadNearestFirstWithTheirThreat() {
        assertEquals(List.of("At 600: a major crisis (Luddic Path)."), sample().upcomingLines());

        CoopCrisisMeter early = new CoopCrisisMeter(50, 600, 10, List.of(
                new CoopCrisisMeter.Stage("HA_EVENT", 600, false, ""),
                new CoopCrisisMeter.Stage("START", 0, true, ""),
                new CoopCrisisMeter.Stage("MINOR_EVENT", 300, false, "")), List.of(), List.of());
        assertEquals(List.of("At 300: a minor crisis event.", "At 600: a major crisis."), early.upcomingLines());
    }

    @Test
    void aStageThisModDoesNotKnowIsShownByItsOwnName() {
        assertEquals("nex invasion", CoopCrisisMeter.stageLabel("NEX_INVASION"));
        assertEquals("", CoopCrisisMeter.stageLabel("START"));
        assertEquals("", CoopCrisisMeter.stageLabel(null));
    }

    @Test
    void theMonthlyLineSaysWhichWayTheMeterIsMoving() {
        assertEquals("Rising by 25 a month.", sample().monthlyLine());
        assertEquals("Falling by 5 a month.",
                new CoopCrisisMeter(10, 600, -5, List.of(), List.of(), List.of()).monthlyLine());
        assertEquals("Not moving this month.",
                new CoopCrisisMeter(10, 600, 0, List.of(), List.of(), List.of()).monthlyLine());
    }

    @Test
    void factorsSplitIntoMonthlyAndOneTimeWithTheirSign() {
        assertEquals(List.of("+15  Pirate activity", "-5  Colony defenses"), sample().factorLines(false));
        assertEquals(List.of("-50  Destroyed a pirate base"), sample().factorLines(true));
    }

    @Test
    void systemsReadAsNameDangerAndThreats() {
        assertEquals(List.of("Corvus: high danger. Pirates, Luddic Path"), sample().systemLines());
        CoopCrisisMeter bare = new CoopCrisisMeter(0, 600, 0, List.of(), List.of(),
                List.of(new CoopCrisisMeter.SystemDanger("Askonia", "", "Pirates"),
                        new CoopCrisisMeter.SystemDanger("", "High", "ignored")));
        assertEquals(List.of("Askonia: Pirates"), bare.systemLines());
    }

    @Test
    void negativeNumbersFromAnOddMeterAreClampedNotCarried() {
        CoopCrisisMeter meter = new CoopCrisisMeter(-4, -1, 0, null, null, null);
        assertEquals(0, meter.progress());
        assertEquals(0, meter.maxProgress());
        assertTrue(meter.stages().isEmpty());
        assertEquals(meter, CoopCrisisMeter.decode(meter.encode()));
    }
}
