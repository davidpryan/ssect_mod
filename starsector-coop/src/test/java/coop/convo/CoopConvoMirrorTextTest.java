package coop.convo;

import coop.convo.CoopConvoView.Para;
import coop.convo.CoopConvoView.State;
import org.junit.jupiter.api.Test;

import java.util.List;

import static coop.convo.ConvoFakes.p;
import static coop.convo.ConvoFakes.paras;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopConvoMirrorTextTest {

    private final CoopConvoMirrorText text = new CoopConvoMirrorText();

    private static CoopConvoView view(int epoch, int base, List<Para> paras) {
        return new CoopConvoView("b-1", 1, State.OPEN, true, "", "", "", null, epoch, base, paras, List.of(),
                0, -1, -1, "");
    }

    @Test
    void theFirstViewBuildsThePanel() {
        CoopConvoMirrorText.Plan plan = text.follow(view(0, 0, paras("a", "b")));
        assertTrue(plan.clear());
        assertFalse(plan.elided());
        assertEquals(paras("a", "b"), plan.append());
    }

    @Test
    void newLinesAreAppended() {
        text.follow(view(0, 0, paras("a")));
        CoopConvoMirrorText.Plan plan = text.follow(view(0, 0, paras("a", "b", "c")));
        assertFalse(plan.clear());
        assertNull(plan.replaceLast());
        assertEquals(paras("b", "c"), plan.append());
        assertEquals(3, text.shownCount());
    }

    @Test
    void theSameViewAgainDoesNothing() {
        text.follow(view(0, 0, paras("a")));
        assertTrue(text.follow(view(0, 0, paras("a"))).nothing());
    }

    @Test
    void aRewrittenLastLineIsReplacedInPlace() {
        text.follow(view(0, 0, paras("a", "Loading")));
        CoopConvoMirrorText.Plan plan = text.follow(view(0, 0, paras("a", "Loading...done", "c")));
        assertFalse(plan.clear());
        assertEquals(p("Loading...done"), plan.replaceLast());
        assertEquals(paras("c"), plan.append());
    }

    @Test
    void aChangeAboveTheLastLineRebuilds() {
        text.follow(view(0, 0, paras("a", "b")));
        CoopConvoMirrorText.Plan plan = text.follow(view(0, 0, paras("z", "b")));
        assertTrue(plan.clear());
        assertEquals(paras("z", "b"), plan.append());
    }

    @Test
    void aNewEpochRebuilds() {
        text.follow(view(0, 0, paras("a", "b")));
        CoopConvoMirrorText.Plan plan = text.follow(view(1, 0, paras("a", "b", "c")));
        assertTrue(plan.clear());
        assertEquals(paras("a", "b", "c"), plan.append());
    }

    @Test
    void aShorterPanelRebuilds() {
        text.follow(view(0, 0, paras("a", "b")));
        assertTrue(text.follow(view(0, 0, paras("a"))).clear());
    }

    @Test
    void aTailOnlyViewIsFollowedWithinItsEpoch() {
        text.follow(view(0, 0, paras("a", "b")));
        CoopConvoMirrorText.Plan plan = text.follow(view(0, 1, paras("b", "c")));
        assertFalse(plan.clear());
        assertEquals(paras("c"), plan.append());
    }

    @Test
    void aGapAfterWhatIsShownRebuildsAndSaysEarlierLinesAreMissing() {
        text.follow(view(0, 0, paras("a")));
        CoopConvoMirrorText.Plan plan = text.follow(view(0, 3, paras("d", "e")));
        assertTrue(plan.clear());
        assertTrue(plan.elided());
        assertEquals(paras("d", "e"), plan.append());
    }

    @Test
    void aReplaceAfterALocalLineRebuildsInstead() {
        text.follow(view(0, 0, paras("a", "Loading")));
        text.noteLocalLine();
        assertTrue(text.follow(view(0, 0, paras("a", "Loading...done"))).clear());
    }

    @Test
    void appendingAfterALocalLineIsFine() {
        text.follow(view(0, 0, paras("a")));
        text.noteLocalLine();
        CoopConvoMirrorText.Plan plan = text.follow(view(0, 0, paras("a", "b")));
        assertFalse(plan.clear());
        assertEquals(paras("b"), plan.append());
    }

    @Test
    void forgetRebuildsAtTheNextView() {
        text.follow(view(0, 0, paras("a")));
        text.forget();
        assertTrue(text.follow(view(0, 0, paras("a"))).clear());
    }

    @Test
    void aHeaderIsIgnored() {
        assertTrue(text.follow(CoopConvoView.header("b-1", 1, State.OPEN, "", "", "", null)).nothing());
        assertTrue(text.follow(null).nothing());
    }
}
