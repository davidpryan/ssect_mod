package coop.missions;

import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Archon track, shared missions: the recorder an owner's intel entry draws into. Each call here is
 * one vanilla intel classes make in {@code createIntelInfo} or {@code createSmallDescription}.
 */
class CoopTextTooltipTest {

    @Test
    void aHighlightedParagraphIsRecordedFilledInWithItsHighlights() {
        CoopTextTooltip tooltip = new CoopTextTooltip();
        tooltip.addPara("Deliver %s to %s within %s days.", 10f, Color.YELLOW, "1,200 food", "Jangala", "30");
        tooltip.addPara("%s reward", 0f, new Color[]{Color.GREEN}, "30,000");
        tooltip.addPara("%s and %s", 0f, Color.WHITE, Color.YELLOW, "one", "two");
        List<CoopMissionLine> lines = tooltip.lines();
        assertEquals(3, lines.size());
        assertEquals("Deliver 1,200 food to Jangala within 30 days.", lines.get(0).text());
        assertEquals(List.of("1,200 food", "Jangala", "30"), lines.get(0).highlights());
        assertEquals("30,000 reward", lines.get(1).text());
        assertEquals("one and two", lines.get(2).text());
    }

    @Test
    void aPlainParagraphKeepsItsPercentSignsAsWritten() {
        // Vanilla's plain addPara(String, float) does not format; "%s" there is literal text.
        CoopTextTooltip tooltip = new CoopTextTooltip();
        tooltip.addPara("Rated 50% or better", 0f);
        tooltip.addPara("Color form", Color.RED, 0f);
        assertEquals("Rated 50% or better", tooltip.lines().get(0).text());
        assertEquals(CoopMissionLine.Kind.PARA, tooltip.lines().get(1).kind());
    }

    @Test
    void bulletedListModeRecordsBulletsWithoutThePrefixUntilItIsTurnedOff() {
        CoopTextTooltip tooltip = new CoopTextTooltip();
        tooltip.addPara("Cheap commodity", 0f);
        tooltip.setBulletedListMode("    - ");
        tooltip.addPara("%s days left", 0f, Color.WHITE, "12");
        tooltip.setBulletedListMode(null);
        tooltip.addPara("After", 0f);
        List<CoopMissionLine> lines = tooltip.lines();
        assertEquals(CoopMissionLine.Kind.PARA, lines.get(0).kind());
        assertEquals(CoopMissionLine.Kind.BULLET, lines.get(1).kind());
        assertEquals("12 days left", lines.get(1).text());
        assertEquals(CoopMissionLine.Kind.PARA, lines.get(2).kind());
        assertEquals("", tooltip.getBulletedListPrefix());
    }

    @Test
    void titlesHeadingsGridsAndLabelledValuesAreRecordedAsTheirKind() {
        CoopTextTooltip tooltip = new CoopTextTooltip();
        tooltip.addTitle("Title");
        tooltip.addSectionHeading("Heading", Alignment.MID, 10f);
        tooltip.beginGrid(300f, 1);
        tooltip.addToGrid(0, 0, "Reward", "30,000");
        tooltip.addToGrid(0, 1, "", "");
        tooltip.addGrid(0f);
        tooltip.addLabelledValue("Days", "12", Color.WHITE, Color.YELLOW, 100f, 0f);
        List<CoopMissionLine> lines = tooltip.lines();
        assertEquals(4, lines.size(), "an empty grid cell records nothing");
        assertEquals(CoopMissionLine.Kind.TITLE, lines.get(0).kind());
        assertEquals(CoopMissionLine.Kind.HEADING, lines.get(1).kind());
        assertEquals(new CoopMissionLine(CoopMissionLine.Kind.GRID, "Reward: 30,000", List.of("30,000")), lines.get(2));
        assertEquals("Days: 12", lines.get(3).text());
    }

    @Test
    void aLabelsLaterEditsChangeTheLineItMade() {
        CoopTextTooltip tooltip = new CoopTextTooltip();
        LabelAPI label = tooltip.addPara("placeholder", 0f);
        label.setText("Defeat the Askonian patrol");
        label.setHighlight("Askonian");
        LabelAPI other = tooltip.addPara("Second line", 0f);
        other.setHighlight(0, 6);
        assertEquals(new CoopMissionLine(CoopMissionLine.Kind.PARA, "Defeat the Askonian patrol", List.of("Askonian")),
                tooltip.lines().get(0));
        assertEquals(List.of("Second"), tooltip.lines().get(1).highlights());
        assertDoesNotThrow(() -> other.setHighlight(4, 400), "an out-of-range highlight is ignored");
    }

    @Test
    void markupBracesAreStrippedAndBlankLinesSkipped() {
        CoopTextTooltip tooltip = new CoopTextTooltip();
        tooltip.addParaWithMarkup("Go to {{Jangala}} now", 0f);
        tooltip.addPara("   ", 0f);
        tooltip.addPara(null, 0f);
        assertEquals(1, tooltip.lines().size());
        assertEquals("Go to Jangala now", tooltip.lines().get(0).text());
    }

    @Test
    void subTooltipsWriteIntoTheSameRecordAndChainedCallsDoNotFail() {
        CoopTextTooltip tooltip = new CoopTextTooltip();
        tooltip.setBulletedListMode("- ");
        TooltipMakerAPI sub = tooltip.beginSubTooltip(200f);
        sub.addPara("inside", 0f);
        tooltip.endSubTooltip();
        assertEquals(CoopMissionLine.Kind.BULLET, tooltip.lines().get(0).kind(), "the sub inherits list mode");
        assertDoesNotThrow(() -> tooltip.addSpacer(0f).getPosition().inTL(0f, 0f));
        assertDoesNotThrow(() -> tooltip.addPara("x", 0f).getPosition().setXAlignOffset(3f));
        assertDoesNotThrow(() -> tooltip.addButton("Abandon", null, 100f, 20f, 0f).setEnabled(false));
        assertDoesNotThrow(() -> tooltip.addImage("graphics/x.png", 100f, 0f));
    }

    @Test
    void theRecordStopsAtTheLineCap() {
        CoopTextTooltip tooltip = new CoopTextTooltip();
        for (int i = 0; i < CoopSharedMission.MAX_LINES + 20; i++) {
            tooltip.addPara("line " + i, 0f);
        }
        assertEquals(CoopSharedMission.MAX_LINES, tooltip.lines().size());
        assertDoesNotThrow(() -> tooltip.addPara("past the cap", 0f).setText("still fine"));
        List<CoopMissionLine> copy = tooltip.lines();
        assertTrue(copy != tooltip.lines(), "lines() hands out a copy");
    }
}
