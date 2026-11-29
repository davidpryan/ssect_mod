package coop.convo;

import coop.convo.CoopConvoView.State;
import org.junit.jupiter.api.Test;

import java.util.List;

import static coop.convo.ConvoFakes.off;
import static coop.convo.ConvoFakes.opts;
import static coop.convo.ConvoFakes.paras;
import static coop.convo.ConvoFakes.priest;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopConvoListenerTest {

    private final CoopConvoListener listener = new CoopConvoListener();
    private final ConvoFakes.ListenerOut out = new ConvoFakes.ListenerOut();

    private static CoopConvoView header(String id, int rev) {
        return CoopConvoView.header(id, rev, State.OPEN, "Jangala", "", "jangala", priest());
    }

    private static CoopConvoView full(String id, int rev, State state, List<CoopConvoView.Opt> options) {
        return new CoopConvoView(id, rev, state, true, "Jangala", "", "jangala", priest(), 0, 0,
                paras("The priest nods."), options, 0, -1, -1, "");
    }

    @Test
    void aPartnerConversationPostsOneFeedLinePerConversation() {
        listener.onView(header("b-1", 1), "Bea", out);
        listener.tick(0, true, false, "Bea", out);
        listener.tick(100, true, false, "Bea", out);
        assertEquals(List.of("Bea is talking to Ludd's Priest at Jangala. Press L to listen in."), out.feeds);
        listener.onView(header("b-2", 1), "Bea", out);
        listener.tick(200, true, false, "Bea", out);
        assertEquals(2, out.feeds.size());
    }

    @Test
    void theFeedLineWaitsUntilThisPlayerIsFree() {
        out.free = false;
        listener.onView(header("b-1", 1), "Bea", out);
        listener.tick(0, true, false, "Bea", out);
        assertTrue(out.feeds.isEmpty());
        out.free = true;
        listener.setKeyName("F9");
        listener.tick(100, true, false, "Bea", out);
        assertEquals(List.of("Bea is talking to Ludd's Priest at Jangala. Press F9 to listen in."), out.feeds);
    }

    @Test
    void theKeySaysWhyWhenItCannotListen() {
        assertEquals("Bea is not in a conversation.", listener.pressListen(0, "Bea", out));
        listener.onView(header("b-1", 1), "Bea", out);
        out.free = false;
        assertEquals("Close your own screen first.", listener.pressListen(0, "Bea", out));
        assertEquals(0, out.opens);
        assertTrue(out.listens.isEmpty());
    }

    @Test
    void theKeyStartsListeningAndOpensTheCopy() {
        listener.onView(header("b-1", 1), "Bea", out);
        assertTrue(listener.available());
        assertNull(listener.pressListen(0, "Bea", out));
        assertTrue(listener.listening());
        assertEquals("b-1", listener.listeningTo());
        assertEquals(1, out.opens);
        assertEquals(List.of(new CoopConvoView.Listen("b-1", true)), out.listens);
        assertNull(listener.mirrorView(), "the first full view is on its way");

        CoopConvoView full = full("b-1", 2, State.OPEN, opts("Ask", "Leave"));
        listener.onView(full, "Bea", out);
        assertSame(full, listener.mirrorView());
    }

    @Test
    void theKeyAgainStopsListening() {
        listener.onView(header("b-1", 1), "Bea", out);
        listener.pressListen(0, "Bea", out);
        assertNull(listener.pressListen(100, "Bea", out));
        assertFalse(listener.listening());
        assertEquals(new CoopConvoView.Listen("b-1", false), out.listens.get(out.listens.size() - 1));
        assertEquals(List.of(""), out.closes);
        assertEquals("stopped", listener.lastEnd());
    }

    @Test
    void anOlderViewNeverReplacesANewerOne() {
        listener.onView(header("b-1", 1), "Bea", out);
        listener.pressListen(0, "Bea", out);
        CoopConvoView newer = full("b-1", 5, State.OPEN, opts("Leave"));
        listener.onView(newer, "Bea", out);
        listener.onView(full("b-1", 4, State.OPEN, opts("Ask")), "Bea", out);
        assertSame(newer, listener.mirrorView());
    }

    @Test
    void theEndOfTheConversationClosesTheCopyWithAReason() {
        listener.onView(header("b-1", 1), "Bea", out);
        listener.pressListen(0, "Bea", out);
        listener.onView(CoopConvoView.ended("b-1", 9), "Bea", out);
        assertFalse(listener.listening());
        assertEquals(List.of("Bea's conversation has ended."), out.closes);
        assertEquals("Bea's conversation has ended.", out.notices.get(out.notices.size() - 1));
        assertEquals(1, out.listens.size(), "the partner already knows it ended");
        assertFalse(listener.available());
    }

    @Test
    void aNewConversationReplacingTheOneListenedToEndsTheCopy() {
        listener.onView(header("b-1", 1), "Bea", out);
        listener.pressListen(0, "Bea", out);
        listener.onView(header("b-2", 1), "Bea", out);
        listener.tick(100, true, false, "Bea", out);
        assertFalse(listener.listening());
        assertEquals(List.of("Bea's conversation has ended."), out.closes);
    }

    @Test
    void thePartnersBattleClosesTheCopy() {
        listener.onView(header("b-1", 1), "Bea", out);
        listener.pressListen(0, "Bea", out);
        listener.tick(100, true, true, "Bea", out);
        assertFalse(listener.listening());
        assertEquals(List.of("Bea went into battle."), out.closes);
        assertEquals(new CoopConvoView.Listen("b-1", false), out.listens.get(out.listens.size() - 1));
    }

    @Test
    void listeningIsRepeatedEveryFewSeconds() {
        listener.onView(header("b-1", 1), "Bea", out);
        listener.pressListen(0, "Bea", out);
        listener.tick(CoopConvoListener.LISTEN_REFRESH_MILLIS - 1, true, false, "Bea", out);
        assertEquals(1, out.listens.size());
        listener.tick(CoopConvoListener.LISTEN_REFRESH_MILLIS, true, false, "Bea", out);
        assertEquals(2, out.listens.size());
    }

    @Test
    void aSuggestionGoesOutForAnEnabledOptionOnly() {
        listener.onView(header("b-1", 1), "Bea", out);
        listener.pressListen(0, "Bea", out);
        listener.onView(full("b-1", 2, State.OPEN, List.of(ConvoFakes.o("Ask"), off("Bribe"))), "Bea", out);
        assertTrue(listener.suggest(0, 1_000, "Bea", out));
        assertEquals(List.of(new CoopConvoView.Suggest("b-1", 0, "Ask")), out.suggests);
        assertEquals("You suggested: Ask. Only Bea can choose.", out.notices.get(out.notices.size() - 1));
        assertFalse(listener.suggest(0, 1_100, "Bea", out), "too soon");
        assertFalse(listener.suggest(1, 2_000, "Bea", out), "disabled");
        assertFalse(listener.suggest(5, 3_000, "Bea", out), "no such option");
        assertTrue(listener.suggest(0, 1_000 + CoopConvoListener.SUGGEST_GAP_MILLIS, "Bea", out));
        assertEquals(2, out.suggests.size());
    }

    @Test
    void nothingCanBeSuggestedBehindATradeScreen() {
        listener.onView(header("b-1", 1), "Bea", out);
        listener.pressListen(0, "Bea", out);
        listener.onView(full("b-1", 2, State.SCREEN, opts("Ask")), "Bea", out);
        assertFalse(listener.suggest(0, 1_000, "Bea", out));
    }

    @Test
    void dropClosesTheCopyWithItsReasonAndForgetsThePartner() {
        listener.onView(header("b-1", 1), "Bea", out);
        listener.pressListen(0, "Bea", out);
        listener.drop("Lost the link to Bea.", out);
        assertEquals(List.of("Lost the link to Bea."), out.closes);
        assertNull(listener.partnerView());
        assertFalse(listener.available());
    }

    @Test
    void theRuleGoingOffClosesTheCopyQuietly() {
        listener.onView(header("b-1", 1), "Bea", out);
        listener.pressListen(0, "Bea", out);
        listener.tick(100, false, false, "Bea", out);
        assertFalse(listener.listening());
        assertEquals(List.of(""), out.closes);
        assertNull(listener.partnerView());
    }

    @Test
    void doingNamesThePersonTheMenuOrThePlace() {
        assertEquals("talking to Ludd's Priest at Jangala", CoopConvoListener.doing(header("b-1", 1)));
        assertEquals("in a menu at Jangala", CoopConvoListener.doing(
                CoopConvoView.header("b-1", 1, State.SCREEN, "Jangala", "trading", "", null)));
        assertEquals("in a conversation", CoopConvoListener.doing(
                CoopConvoView.header("b-1", 1, State.OPEN, "", "", "", null)));
    }
}
