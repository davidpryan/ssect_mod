package coop.convo;

import coop.net.CoopMessages;
import org.junit.jupiter.api.Test;

import java.util.List;

import static coop.convo.ConvoFakes.opts;
import static coop.convo.ConvoFakes.paras;
import static coop.convo.ConvoFakes.priest;
import static coop.convo.ConvoFakes.snap;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The listener's copy, driven by a real two-sided {@link CoopConvo} pair and proxy panels. */
class CoopConvoMirrorDialogTest {

    private final ConvoFakes.Pair pair = new ConvoFakes.Pair();
    private final ConvoUi.Dialog ui = new ConvoUi.Dialog();
    private final Object bar = new Object();
    private CoopConvoMirrorDialog mirror;

    /** Ash (a) talks, Bea (b) listens with the copy open. */
    private void listening() {
        pair.gameA.dialog = snap(bar, "Jangala", "", priest(),
                paras("The priest looks up."), opts("Ask about the faith", "Leave"));
        pair.step(500);
        pair.b.pressListen(pair.now);
        mirror = new CoopConvoMirrorDialog(pair.b, () -> pair.now);
        mirror.init(ui.api);
    }

    private void frames(int count) {
        for (int i = 0; i < count; i++) {
            pair.step(100);
            mirror.advance(0.1f);
        }
    }

    @Test
    void itWaitsForTheFirstViewWithOnlyStopListening() {
        listening();
        assertTrue(mirror.wasShown());
        assertEquals(List.of("Listening in on Ash. Waiting for the conversation..."), ui.text.lines);
        assertEquals(List.of("Stop listening"), ui.options.texts());
        assertTrue(ui.escape.containsKey("Stop listening"));
    }

    @Test
    void itCopiesTheTextAndOptions() {
        listening();
        frames(3);
        assertEquals(List.of(
                "Listening in: Ash is talking to Ludd's Priest at Jangala. Only Ash can choose; click an option"
                        + " to suggest it.",
                "The priest looks up."), ui.text.lines);
        assertEquals(List.of("Ask about the faith", "Leave", "Stop listening"), ui.options.texts());
        assertEquals("Suggest this to Ash. Only Ash can choose.", ui.options.named("Leave").tooltip());
        assertEquals(List.of("Ask about the faith", "Leave", "Stop listening"), mirror.bridgeOptions());
    }

    @Test
    void newTextIsAppendedNotRebuilt() {
        listening();
        frames(3);
        int clears = ui.text.clears;
        pair.gameA.dialog = snap(bar, "Jangala", "", priest(),
                paras("The priest looks up.", "He sets down a cup."), opts("Ask about the faith", "Leave"));
        frames(2);
        assertEquals(clears, ui.text.clears);
        assertEquals("He sets down a cup.", ui.text.lines.get(ui.text.lines.size() - 1));
    }

    @Test
    void clickingAnOptionSuggestsItAndKeepsTheOptions() {
        listening();
        frames(3);
        pair.linkB.outbox.clear();
        mirror.optionSelected("Leave", ui.options.named("Leave").data());
        assertEquals(1, pair.linkB.outbox.stream().filter(s -> s.type() == CoopMessages.Type.CONVO_SUGGEST).count());
        assertEquals(List.of("Ask about the faith", "Leave", "Stop listening"), ui.options.texts());
        pair.deliver();
        assertEquals(List.of("1:Leave"), pair.gameA.flashes);
    }

    @Test
    void theBridgePressesLikeAClick() {
        listening();
        frames(3);
        pair.linkB.outbox.clear();
        assertTrue(mirror.bridgePress("Ask"));
        assertEquals(1, pair.linkB.outbox.size());
        assertFalse(mirror.bridgePress("Fly away"));
    }

    @Test
    void thePartnersPickFlashesThenTheCopyMovesOn() {
        listening();
        frames(3);
        pair.gameA.dialog = snap(bar, "Jangala", "", priest(),
                paras("The priest looks up.", "Ask about the faith", "\"Ludd provides.\""), opts("Leave"));
        frames(1);
        assertEquals(List.of("Ask about the faith"), ui.options.flashes);
        assertEquals(List.of("Ask about the faith", "Leave", "Stop listening"), ui.options.texts(),
                "the old options stay up while the pick flashes");
        pair.now += CoopConvoMirrorDialog.PICK_HOLD_MILLIS;
        mirror.advance(0.1f);
        assertEquals(List.of("Leave", "Stop listening"), ui.options.texts());
        assertEquals(List.of("Ask about the faith", "\"Ludd provides.\""),
                ui.text.lines.subList(ui.text.lines.size() - 2, ui.text.lines.size()));
    }

    @Test
    void aPickTheDialogDidNotEchoGetsItsOwnLine() {
        listening();
        frames(3);
        CoopConvoView shown = pair.b.mirrorView();
        CoopConvoView noEcho = new CoopConvoView(shown.dialogId(), shown.rev() + 1, shown.state(), true,
                shown.title(), shown.screen(), shown.targetId(), shown.person(), shown.textEpoch() + 1, 0,
                paras("A new page."), opts("Leave"), shown.pickSeq() + 1, 1, -1, "Leave");
        pair.b.onMessage(CoopMessages.Type.CONVO_VIEW, noEcho.encode(), pair.now);
        mirror.advance(0.1f);
        assertEquals("Ash chose: Leave", ui.text.lines.get(ui.text.lines.size() - 1));
        pair.now += CoopConvoMirrorDialog.PICK_HOLD_MILLIS;
        mirror.advance(0.1f);
        assertTrue(ui.text.lines.contains("Ash chose: Leave"), "kept above the new page after the rebuild");
        assertEquals("A new page.", ui.text.lines.get(ui.text.lines.size() - 1));
    }

    @Test
    void behindATradeScreenTheOptionsAreGreyed() {
        listening();
        frames(3);
        pair.gameA.dialog = snap(bar, "Jangala", "trading", priest(),
                paras("The priest looks up."), opts("Ask about the faith", "Leave"));
        frames(2);
        assertEquals(List.of("(off) Ask about the faith", "(off) Leave", "Stop listening"), ui.options.texts());
        assertEquals("Ash is trading.", ui.options.named("Leave").tooltip());
    }

    @Test
    void theEndShowsWhyThenCloseThenGoesByItself() {
        listening();
        frames(3);
        mirror.finish("Ash's conversation has ended.");
        assertEquals("Ash's conversation has ended.", ui.text.lines.get(ui.text.lines.size() - 1));
        assertEquals(List.of("Close"), ui.options.texts());
        assertTrue(ui.escape.containsKey("Close"));
        pair.now += CoopConvoMirrorDialog.FINISH_HOLD_MILLIS - 1;
        mirror.advance(0.1f);
        assertFalse(mirror.isDone());
        pair.now += 1;
        mirror.advance(0.1f);
        assertTrue(mirror.isDone());
        assertEquals(1, ui.dismissals);
        mirror.close();
        assertEquals(1, ui.dismissals, "close is idempotent");
    }

    @Test
    void closeOptionDismissesAtOnce() {
        listening();
        frames(3);
        mirror.finish("Ash went into battle.");
        mirror.optionSelected("Close", ui.options.named("Close").data());
        assertTrue(mirror.isDone());
        assertEquals(1, ui.dismissals);
    }

    @Test
    void stopListeningTellsThePartnerAndCloses() {
        listening();
        frames(3);
        pair.linkB.outbox.clear();
        mirror.optionSelected("Stop listening", ui.options.named("Stop listening").data());
        assertTrue(mirror.isDone());
        assertEquals(1, ui.dismissals);
        assertFalse(pair.b.listening());
        assertEquals(CoopConvoView.encodeListen("a-1", false), pair.linkB.outbox.get(0).body());
    }

    @Test
    void aBlankFinishClosesAtOnce() {
        listening();
        mirror.finish("");
        assertTrue(mirror.isDone());
        assertEquals(1, ui.dismissals);
    }

    @Test
    void aCopyClosedBeforeItShowedGoesStraightAway() {
        listening();
        CoopConvoMirrorDialog late = new CoopConvoMirrorDialog(pair.b, () -> pair.now);
        late.close();
        ConvoUi.Dialog other = new ConvoUi.Dialog();
        late.init(other.api);
        assertEquals(1, other.dismissals);
        assertTrue(other.text.lines.isEmpty());
    }

    @Test
    void optionsKeyChangesWithStateTextOrEnabled() {
        CoopConvoView a = CoopConvoView.header("x", 1, CoopConvoView.State.OPEN, "", "", "", null);
        CoopConvoView b = CoopConvoView.header("x", 1, CoopConvoView.State.SCREEN, "", "", "", null);
        assertFalse(CoopConvoMirrorDialog.optionsKeyOf(a).equals(CoopConvoMirrorDialog.optionsKeyOf(b)));
        assertEquals(null, CoopConvoMirrorDialog.color(-1));
        assertEquals(0x123456, CoopConvoMirrorDialog.color(0x123456).getRGB() & 0xFFFFFF);
    }
}
