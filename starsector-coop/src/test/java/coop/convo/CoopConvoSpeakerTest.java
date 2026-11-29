package coop.convo;

import coop.convo.CoopConvoView.State;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static coop.convo.ConvoFakes.opts;
import static coop.convo.ConvoFakes.paras;
import static coop.convo.ConvoFakes.priest;
import static coop.convo.ConvoFakes.snap;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopConvoSpeakerTest {

    private final CoopConvoSpeaker speaker = new CoopConvoSpeaker("h");
    private final ConvoFakes.SpeakerOut out = new ConvoFakes.SpeakerOut();
    private final Object bar = new Object();

    private void listen(long now) {
        speaker.onListen(new CoopConvoView.Listen(speaker.dialogId(), true), "Bea", now, out);
    }

    @Test
    void aNewConversationSendsAHeaderOnly() {
        speaker.poll(snap(bar, "Jangala", paras("You enter the bar."), opts("Leave")), 0, out);
        CoopConvoView sent = out.last();
        assertEquals("h-1", sent.dialogId());
        assertFalse(sent.full());
        assertEquals("Jangala", sent.title());
        assertTrue(sent.paras().isEmpty());
        assertEquals(State.OPEN, sent.state());
    }

    @Test
    void headersAreSentOnChangeAndEveryFewSecondsNotEveryPoll() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Leave")), 0, out);
        speaker.poll(snap(bar, "Jangala", paras("a", "b"), opts("Leave")), 100, out);
        assertEquals(1, out.views.size(), "new text alone changes nothing a header carries");
        speaker.poll(snap(bar, "Jangala", "", priest(), paras("a", "b"), opts("Leave")), 200, out);
        assertEquals(2, out.views.size(), "who is talking is in the header");
        speaker.poll(snap(bar, "Jangala", "", priest(), paras("a", "b"), opts("Leave")),
                200 + CoopConvoSpeaker.HEADER_REFRESH_MILLIS, out);
        assertEquals(3, out.views.size(), "periodic refresh");
    }

    @Test
    void aClosedDialogSendsEndedAndANewOneGetsANewId() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Leave")), 0, out);
        speaker.poll(null, 100, out);
        assertEquals(State.ENDED, out.last().state());
        assertEquals("h-1", out.last().dialogId());
        assertNull(speaker.dialogId());

        speaker.poll(snap(new Object(), "Ancyra", paras("b"), opts("Leave")), 200, out);
        assertEquals("h-2", out.last().dialogId());
    }

    @Test
    void aDifferentDialogInTheSameFrameEndsTheOldOneFirst() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Leave")), 0, out);
        speaker.poll(snap(new Object(), "Pirate fleet", paras("b"), opts("Leave")), 100, out);
        int n = out.views.size();
        assertEquals(State.ENDED, out.views.get(n - 2).state());
        assertEquals("h-1", out.views.get(n - 2).dialogId());
        assertEquals("h-2", out.views.get(n - 1).dialogId());
    }

    @Test
    void listeningSwitchesToFullViewsAndSaysSo() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Ask", "Leave")), 0, out);
        listen(10);
        assertTrue(speaker.listened());
        assertEquals(List.of("Bea is listening in."), out.notices);
        CoopConvoView sent = out.last();
        assertTrue(sent.full());
        assertEquals(paras("a"), sent.paras());
        assertEquals(opts("Ask", "Leave"), sent.options());

        int before = out.views.size();
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Ask", "Leave")), 110, out);
        assertEquals(before, out.views.size(), "nothing changed, nothing sent");
        speaker.poll(snap(bar, "Jangala", paras("a", "b"), opts("Ask", "Leave")), 210, out);
        assertEquals(before + 1, out.views.size());
        assertEquals(paras("a", "b"), out.last().paras());
        speaker.poll(snap(bar, "Jangala", paras("a", "b"), opts("Ask", "Leave")),
                210 + CoopConvoSpeaker.FULL_REFRESH_MILLIS, out);
        assertEquals(before + 2, out.views.size(), "periodic full refresh");
    }

    @Test
    void stoppingGoesBackToHeaders() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Leave")), 0, out);
        listen(10);
        speaker.onListen(new CoopConvoView.Listen(speaker.dialogId(), false), "Bea", 20, out);
        assertFalse(speaker.listened());
        assertEquals("Bea stopped listening.", out.notices.get(out.notices.size() - 1));
        speaker.poll(snap(bar, "Jangala", paras("a", "b"), opts("Leave")), 100, out);
        assertFalse(out.last().full(), "the first send after a full one is a header again");
    }

    @Test
    void aListenerThatGoesQuietExpires() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Leave")), 0, out);
        listen(0);
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Leave")), CoopConvoSpeaker.LISTEN_EXPIRY_MILLIS, out);
        assertTrue(speaker.listened());
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Leave")), CoopConvoSpeaker.LISTEN_EXPIRY_MILLIS + 1, out);
        assertFalse(speaker.listened());
    }

    @Test
    void aPickIsReadFromItsEcho() {
        speaker.poll(snap(bar, "Jangala", paras("A man waves."), opts("Ask about work", "Leave")), 0, out);
        listen(10);
        speaker.poll(snap(bar, "Jangala", paras("A man waves.", "Ask about work", "\"Work? Plenty.\""),
                opts("Take the job", "Leave")), 100, out);
        CoopConvoView sent = out.last();
        assertEquals(1, sent.pickSeq());
        assertEquals(0, sent.pickIndex(), "its place in the options the listener had");
        assertEquals(1, sent.pickPara());
        assertEquals("Ask about work", sent.pickText());
        assertEquals(opts("Take the job", "Leave"), sent.options());
    }

    @Test
    void textThatMerelyGrowsIsNotAPick() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Ask", "Leave")), 0, out);
        listen(10);
        speaker.poll(snap(bar, "Jangala", paras("a", "b"), opts("Ask", "Leave")), 100, out);
        assertEquals(0, out.last().pickSeq());
    }

    @Test
    void aClearedPanelStartsANewEpochAndAnEchoAtItsTopCounts() {
        speaker.poll(snap(bar, "Jangala", paras("a", "b"), opts("Ask", "Leave")), 0, out);
        listen(10);
        int epoch = out.last().textEpoch();
        speaker.poll(snap(bar, "Jangala", paras("Ask", "c"), opts("Leave")), 100, out);
        CoopConvoView sent = out.last();
        assertNotEquals(epoch, sent.textEpoch());
        assertEquals(1, sent.pickSeq());
        assertEquals(0, sent.pickPara());
    }

    @Test
    void aRewrittenLastParagraphKeepsTheEpoch() {
        speaker.poll(snap(bar, "Jangala", paras("a", "Loading"), opts("Leave")), 0, out);
        listen(10);
        int epoch = out.last().textEpoch();
        speaker.poll(snap(bar, "Jangala", paras("a", "Loading...done"), opts("Leave")), 100, out);
        assertEquals(epoch, out.last().textEpoch());
        speaker.poll(snap(bar, "Jangala", paras("z", "Loading...done"), opts("Leave")), 200, out);
        assertNotEquals(epoch, out.last().textEpoch(), "a change above the last line is a rebuild");
    }

    @Test
    void aLongPanelSendsOnlyItsTail() {
        List<CoopConvoView.Para> many = new ArrayList<>();
        for (int i = 0; i < CoopConvoView.MAX_PARAS + 15; i++) {
            many.add(ConvoFakes.p("line " + i));
        }
        speaker.poll(snap(bar, "Jangala", many, opts("Leave")), 0, out);
        listen(10);
        CoopConvoView sent = out.last();
        assertEquals(CoopConvoView.MAX_PARAS, sent.paras().size());
        assertEquals(15, sent.textBase());
        assertEquals("line " + (CoopConvoView.MAX_PARAS + 14), sent.paraAt(CoopConvoView.MAX_PARAS + 14).text());
        assertEquals(sent, CoopConvoView.decode(sent.encode()));
    }

    @Test
    void aCoreScreenOverTheDialogIsAScreenState() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Trade")), 0, out);
        speaker.poll(snap(bar, "Jangala", "trading", null, paras("a"), opts("Trade")), 100, out);
        assertEquals(State.SCREEN, out.last().state());
        assertEquals("trading", out.last().screen());
    }

    @Test
    void aListenForAConversationThatIsOverEndsTheListenersCopy() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Leave")), 0, out);
        speaker.onListen(new CoopConvoView.Listen("h-old", true), "Bea", 10, out);
        int n = out.views.size();
        assertEquals("h-old", out.views.get(n - 2).dialogId());
        assertEquals(State.ENDED, out.views.get(n - 2).state());
        assertEquals("h-1", out.views.get(n - 1).dialogId(), "and says what is on now");
        assertFalse(speaker.listened());
    }

    @Test
    void aSuggestionFlashesTheOptionAndSaysSo() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Ask", "Leave")), 0, out);
        listen(10);
        speaker.onSuggest(new CoopConvoView.Suggest("h-1", 1, "Leave"), "Bea", 100, out);
        assertEquals(List.of("1:Leave"), out.flashes);
        assertEquals("Bea suggests: Leave", out.notices.get(out.notices.size() - 1));
        assertEquals("Leave", speaker.lastSuggestion());
    }

    @Test
    void aSuggestionFindsItsOptionByTextWhenTheListMoved() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("New option", "Ask", "Leave")), 0, out);
        speaker.onSuggest(new CoopConvoView.Suggest("h-1", 1, "Leave"), "Bea", 100, out);
        assertEquals(List.of("2:Leave"), out.flashes);
    }

    @Test
    void suggestionsAreRateLimitedAndCheckedAgainstTheDialog() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Ask", "Leave")), 0, out);
        speaker.onSuggest(new CoopConvoView.Suggest("h-1", 0, "Ask"), "Bea", 1_000, out);
        speaker.onSuggest(new CoopConvoView.Suggest("h-1", 1, "Leave"), "Bea", 1_100, out);
        assertEquals(1, out.flashes.size(), "too soon after the last one");
        speaker.onSuggest(new CoopConvoView.Suggest("h-9", 1, "Leave"), "Bea", 2_000, out);
        speaker.onSuggest(new CoopConvoView.Suggest("h-1", 0, "Fly away"), "Bea", 3_000, out);
        assertEquals(1, out.flashes.size(), "another dialog, or no such option");
        speaker.poll(snap(bar, "Jangala", "trading", null, paras("a"), opts("Ask", "Leave")), 3_100, out);
        speaker.onSuggest(new CoopConvoView.Suggest("h-1", 0, "Ask"), "Bea", 4_000, out);
        assertEquals(1, out.flashes.size(), "nothing to point at behind a trade screen");
    }

    @Test
    void stopSendsTheEndAndResetForgetsQuietly() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Leave")), 0, out);
        speaker.stop(out);
        assertEquals(State.ENDED, out.last().state());
        assertNull(speaker.current(true));

        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Leave")), 100, out);
        int n = out.views.size();
        speaker.reset();
        assertEquals(n, out.views.size());
        assertNull(speaker.dialogId());
    }

    @Test
    void forceResendSendsAgainAtTheNextPoll() {
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Leave")), 0, out);
        int n = out.views.size();
        speaker.forceResend();
        speaker.poll(snap(bar, "Jangala", paras("a"), opts("Leave")), 10, out);
        assertEquals(n + 1, out.views.size());
    }
}
