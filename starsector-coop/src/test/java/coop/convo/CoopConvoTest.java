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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Two players, each both speaker and listener, through a fake wire. */
class CoopConvoTest {

    private final ConvoFakes.Pair pair = new ConvoFakes.Pair();
    private final Object bar = new Object();

    /** Ash (side a) opens a bar conversation; Bea (side b) hears of it. */
    private void ashTalks() {
        pair.gameA.dialog = snap(bar, "Jangala", "", priest(),
                paras("The priest looks up."), opts("Ask about the faith", "Leave"));
        pair.step(500);
    }

    @Test
    void thePartnerHearsOfTheConversationOnceAndCanListen() {
        ashTalks();
        pair.step(500);
        assertEquals(List.of("Ash is talking to Ludd's Priest at Jangala. Press L to listen in."), pair.gameB.feeds);
        assertTrue(pair.b.keyWanted());
        assertFalse(pair.a.keyWanted(), "Bea has nothing going on");
        assertNull(pair.b.mirrorView());
    }

    @Test
    void listeningStreamsTheTextAndOptionsAndTellsTheSpeaker() {
        ashTalks();
        assertNull(pair.b.pressListen(pair.now));
        assertEquals(1, pair.gameB.opens);
        pair.deliver();
        assertEquals(List.of("Bea is listening in."), pair.gameA.notices);
        assertTrue(pair.a.partnerListening());
        pair.step(100);
        CoopConvoView copy = pair.b.mirrorView();
        assertNotNull(copy);
        assertEquals(paras("The priest looks up."), copy.paras());
        assertEquals(List.of("Ask about the faith", "Leave"), CoopConvo.optionTexts(copy));
        assertEquals("Ludd's Priest", copy.person().name());
    }

    @Test
    void thePartnersPickReachesTheCopy() {
        ashTalks();
        pair.b.pressListen(pair.now);
        pair.steps(3, 100);
        pair.gameA.dialog = snap(bar, "Jangala", "", priest(),
                paras("The priest looks up.", "Ask about the faith", "\"Ludd provides.\""), opts("Leave"));
        pair.steps(2, 100);
        CoopConvoView copy = pair.b.mirrorView();
        assertEquals(1, copy.pickSeq());
        assertEquals(0, copy.pickIndex());
        assertEquals("Ask about the faith", copy.pickText());
        assertEquals(List.of("Leave"), CoopConvo.optionTexts(copy));
        assertEquals(3, copy.paraCount());
    }

    @Test
    void aSuggestionFlashesOnTheSpeakersScreen() {
        ashTalks();
        pair.b.pressListen(pair.now);
        pair.steps(3, 100);
        assertTrue(pair.b.suggest(1, pair.now));
        pair.deliver();
        assertEquals(List.of("1:Leave"), pair.gameA.flashes);
        assertEquals("Bea suggests: Leave", pair.gameA.notices.get(pair.gameA.notices.size() - 1));
        assertEquals("Leave", pair.a.lastSuggestionReceived());
        assertEquals("You suggested: Leave. Only Ash can choose.",
                pair.gameB.notices.get(pair.gameB.notices.size() - 1));
    }

    @Test
    void theEndOfTheConversationClosesTheCopy() {
        ashTalks();
        pair.b.pressListen(pair.now);
        pair.steps(3, 100);
        pair.gameA.dialog = null;
        pair.steps(2, 100);
        assertFalse(pair.b.listening());
        assertEquals(List.of("Ash's conversation has ended."), pair.gameB.closes);
        assertEquals("Ash's conversation has ended.", pair.b.lastEnd());
        assertFalse(pair.b.keyWanted());
    }

    @Test
    void stoppingTellsTheSpeakerWhichGoesBackToHeaders() {
        ashTalks();
        pair.b.pressListen(pair.now);
        pair.steps(3, 100);
        pair.b.stopListening();
        pair.deliver();
        assertFalse(pair.a.partnerListening());
        long fullBefore = fullViewsSentByA();
        pair.gameA.dialog = snap(bar, "Jangala", "", priest(), paras("The priest looks up.", "More."),
                opts("Leave"));
        pair.steps(10, 100);
        assertEquals(fullBefore, fullViewsSentByA());
    }

    @Test
    void aLostViewIsHealedByTheNextOne() {
        ashTalks();
        pair.b.pressListen(pair.now);
        pair.steps(2, 100);
        pair.dropping = true;
        pair.gameA.dialog = snap(bar, "Jangala", "", priest(), paras("The priest looks up.", "He waits."),
                opts("Leave"));
        pair.step(100);
        pair.dropping = false;
        assertEquals(1, pair.b.mirrorView().paraCount(), "the update was lost");
        pair.steps(31, 100);
        assertEquals(2, pair.b.mirrorView().paraCount(), "the periodic full view carries it");
    }

    @Test
    void theKeyGoesBothWays() {
        ashTalks();
        pair.b.pressListen(pair.now);
        assertTrue(pair.b.keyWanted(), "pressing again stops");
        assertNull(pair.b.pressListen(pair.now));
        assertFalse(pair.b.listening());
    }

    @Test
    void aDroppedLinkClosesTheCopyWithAReasonAndAResumeStartsOver() {
        ashTalks();
        pair.b.pressListen(pair.now);
        pair.steps(3, 100);
        pair.linkA.live = false;
        pair.linkB.live = false;
        pair.step(100);
        assertEquals(List.of("Lost the link to Ash."), pair.gameB.closes);
        assertEquals(0, pair.linkB.outbox.size(), "nothing is sent on a dead link");
        pair.linkA.live = true;
        pair.linkB.live = true;
        pair.steps(2, 100);
        assertTrue(pair.b.keyWanted(), "the header is sent again once the link is back");
        assertFalse(pair.b.listening());
    }

    @Test
    void withTheRuleOffNothingIsSentOrShown() {
        pair.gameA.policy = false;
        pair.gameB.policy = false;
        ashTalks();
        pair.steps(20, 100);
        assertEquals(0, pair.linkA.sentLog.size());
        assertEquals(0, pair.linkB.sentLog.size());
        assertTrue(pair.gameB.feeds.isEmpty());
        assertFalse(pair.b.keyWanted());
        assertEquals("Listen in is off (Coop Options, Archon mode).", pair.b.pressListen(pair.now));
    }

    @Test
    void switchingTheRuleOffEndsTheCopy() {
        ashTalks();
        pair.b.pressListen(pair.now);
        pair.steps(3, 100);
        pair.gameA.policy = false;
        pair.gameB.policy = false;
        pair.step(100);
        assertEquals(List.of("Listen in was switched off."), pair.gameB.closes);
        pair.b.onMessage(CoopMessages.Type.CONVO_VIEW, CoopConvoView.header("a-1", 99,
                CoopConvoView.State.OPEN, "x", "", "", null).encode(), pair.now);
        assertNull(pair.b.partnerView(), "inbound is ignored while the rule is off");
    }

    @Test
    void withNoPartnerTheKeySaysSo() {
        pair.linkB.live = false;
        assertEquals("Listen in needs a connected co-op partner.", pair.b.pressListen(pair.now));
    }

    @Test
    void thePartnersBattleClosesTheCopy() {
        ashTalks();
        pair.b.pressListen(pair.now);
        pair.steps(3, 100);
        pair.b.tick(pair.now + 100, true);
        assertEquals(List.of("Ash went into battle."), pair.gameB.closes);
    }

    @Test
    void resetForgetsBothSidesWithoutSending() {
        ashTalks();
        pair.b.pressListen(pair.now);
        pair.steps(3, 100);
        pair.linkB.outbox.clear();
        pair.b.reset();
        assertFalse(pair.b.listening());
        assertNull(pair.b.partnerView());
        assertEquals(List.of(""), pair.gameB.closes);
        assertTrue(pair.linkB.outbox.isEmpty());
    }

    @Test
    void bothCanTalkAtOnceAndEachListensToTheOther() {
        ashTalks();
        pair.gameB.dialog = snap(new Object(), "Pirate fleet", paras("Comms open."), opts("Cut the comms"));
        pair.step(500);
        assertNotNull(pair.a.partnerView());
        assertNotNull(pair.b.partnerView());
        assertEquals("a-1", pair.b.partnerView().dialogId());
        assertEquals("b-1", pair.a.partnerView().dialogId());
        assertNotNull(pair.a.ownView());
        // Busy with its own dialog: the key does not open the copy.
        pair.gameB.free = false;
        assertEquals("Close your own screen first.", pair.b.pressListen(pair.now));
    }

    private long fullViewsSentByA() {
        return pair.linkA.sentLog.stream()
                .filter(s -> s.type() == CoopMessages.Type.CONVO_VIEW)
                .map(s -> CoopConvoView.decode(s.body()))
                .filter(CoopConvoView::full)
                .count();
    }
}
