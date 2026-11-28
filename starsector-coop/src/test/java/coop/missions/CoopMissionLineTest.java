package coop.missions;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track, shared missions: one line of the owner's intel text. */
class CoopMissionLineTest {

    @Test
    void fillTakesEachHighlightInOrderLikeVanillasAddPara() {
        assertEquals("Deliver 1,200 food to Jangala", CoopMissionLine.fill("Deliver %s to %s", "1,200 food", "Jangala"));
        assertEquals("100% sure, 5", CoopMissionLine.fill("100%% sure, %s", "5"));
        assertEquals("a  b", CoopMissionLine.fill("a %s b", (String) null));
        assertEquals("only one and ", CoopMissionLine.fill("only %s and %s", "one"));
    }

    @Test
    void aStrayPercentNeverThrowsTheWayStringFormatWould() {
        assertEquals("50% off x", CoopMissionLine.fill("50% off %s", "x"));
        assertEquals("ends with %", CoopMissionLine.fill("ends with %", "unused"));
        assertEquals("%d stays", CoopMissionLine.fill("%d stays", "x"));
        assertEquals("plain %s", CoopMissionLine.fill("plain %s"), "no arguments: the text as written");
        assertEquals("", CoopMissionLine.fill(null, "x"));
    }

    @Test
    void linesRoundTripWithDelimitersInTextAndHighlights() {
        List<CoopMissionLine> lines = List.of(
                new CoopMissionLine(CoopMissionLine.Kind.TITLE, "Title | with pipe", List.of()),
                new CoopMissionLine(CoopMissionLine.Kind.BULLET, "two\nlines \\ slash", List.of("two", "a|b")),
                new CoopMissionLine(CoopMissionLine.Kind.GRID, "Reward: 30,000", List.of("30,000")));
        assertEquals(lines, CoopMissionLine.decodeAll(CoopMissionLine.encodeAll(lines)));
        assertEquals("", CoopMissionLine.encodeAll(List.of()));
        assertTrue(CoopMissionLine.decodeAll("").isEmpty());
    }

    @Test
    void anUnknownKindReadsAsAParagraphAndCapsHold() {
        assertEquals(CoopMissionLine.Kind.PARA, CoopMissionLine.decode("FANCY|text").kind());
        assertEquals("text", CoopMissionLine.decode("FANCY|text").text());
        assertEquals("", CoopMissionLine.decode("PARA").text());
        CoopMissionLine longLine = CoopMissionLine.para("y".repeat(CoopMissionLine.MAX_TEXT * 2));
        assertEquals(CoopMissionLine.MAX_TEXT, longLine.text().length());
        assertTrue(longLine.text().endsWith("…"));
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            many.add("h" + i);
        }
        many.add(null);
        many.add("");
        assertEquals(CoopMissionLine.MAX_HIGHLIGHTS,
                new CoopMissionLine(CoopMissionLine.Kind.PARA, "t", many).highlights().size());
        assertEquals(CoopMissionLine.Kind.PARA, new CoopMissionLine(null, null, null).kind());
    }
}
