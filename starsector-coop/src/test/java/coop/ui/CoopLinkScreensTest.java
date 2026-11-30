package coop.ui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Issue #116: the one link-change hook, with fake screens and no game. */
class CoopLinkScreensTest {

    private final List<String> notices = new ArrayList<>();

    @AfterEach
    void uninstall() {
        CoopLinkScreens.install(null);
    }

    /** A fake partner screen: open until a drop, then closed; says what it did once. */
    private static final class FakeScreen implements CoopLinkScreens.Screen {
        final String what;
        final List<CoopLinkScreens.Change> seen = new ArrayList<>();
        boolean open = true;
        boolean gone;

        FakeScreen(String what) {
            this.what = what;
        }

        @Override
        public String onLinkChanged(CoopLinkScreens.Change change) {
            seen.add(change);
            if (change.lost() && open) {
                open = false;
                return what;
            }
            return "";
        }

        @Override
        public boolean isGone() {
            return gone;
        }
    }

    @Test
    void aDropInsideTheGraceWindowClosesEveryScreenWithOneLine() {
        CoopLinkScreens hub = new CoopLinkScreens(notices::add);
        FakeScreen view = new FakeScreen("closed the battle view");
        FakeScreen exchange = new FakeScreen("closed Partner Exchange");
        hub.register(view);
        hub.register(exchange);
        hub.register(view); // idempotent

        assertNull(hub.update(CoopLinkScreens.State.LIVE, "Sam"));
        assertTrue(hub.live());
        String line = hub.update(CoopLinkScreens.State.RECONNECTING, "");

        assertEquals("Lost the link to Sam: closed the battle view and closed Partner Exchange.", line);
        assertEquals(List.of(line), notices);
        assertFalse(view.open);
        assertFalse(exchange.open);
        assertTrue(view.seen.get(1).lost());
        assertFalse(view.seen.get(1).ended());
    }

    @Test
    void noEdgeNoCallAndNothingDoneNoLine() {
        CoopLinkScreens hub = new CoopLinkScreens(notices::add);
        FakeScreen screen = new FakeScreen("x");
        screen.open = false;
        hub.register(screen);
        hub.update(CoopLinkScreens.State.LIVE, "Sam");
        hub.update(CoopLinkScreens.State.LIVE, "Sam");
        assertEquals(1, screen.seen.size(), "only the edge is reported");
        assertNull(hub.update(CoopLinkScreens.State.NONE, "Sam"), "nothing was open, so nothing to say");
        assertTrue(notices.isEmpty());
    }

    @Test
    void resumeAndSessionEndAreTheirOwnEdges() {
        CoopLinkScreens hub = new CoopLinkScreens(notices::add);
        FakeScreen screen = new FakeScreen("closed it");
        hub.register(screen);
        hub.update(CoopLinkScreens.State.LIVE, "Sam");
        hub.update(CoopLinkScreens.State.RECONNECTING, "Sam");
        hub.update(CoopLinkScreens.State.LIVE, "Sam");
        assertTrue(screen.seen.get(2).restored());
        hub.update(CoopLinkScreens.State.NONE, null);
        CoopLinkScreens.Change end = screen.seen.get(3);
        assertTrue(end.ended());
        assertTrue(end.lost(), "live to no session is a drop with no grace window");
        assertEquals("Sam", end.partnerName(), "the name outlives the session record");
    }

    @Test
    void aSessionEndWithNoGraceGetsItsOwnWording() {
        CoopLinkScreens hub = new CoopLinkScreens(notices::add);
        hub.register(new FakeScreen("closed the battle map"));
        hub.update(CoopLinkScreens.State.LIVE, "");
        assertEquals("The co-op session with your partner ended: closed the battle map.",
                hub.update(CoopLinkScreens.State.NONE, ""));
    }

    @Test
    void aThrowingScreenIsForgottenAndTheOthersStillHear() {
        CoopLinkScreens hub = new CoopLinkScreens(notices::add);
        hub.register(change -> {
            throw new IllegalStateException("boom");
        });
        FakeScreen good = new FakeScreen("closed it");
        hub.register(good);
        hub.update(CoopLinkScreens.State.LIVE, "Sam");
        assertEquals(1, hub.registeredCount());
        hub.update(CoopLinkScreens.State.RECONNECTING, "Sam");
        assertFalse(good.open);
        assertEquals(1, hub.registeredCount());
    }

    @Test
    void goneScreensAreDroppedOnTheNextEdge() {
        CoopLinkScreens hub = new CoopLinkScreens(notices::add);
        FakeScreen screen = new FakeScreen("closed it");
        hub.register(screen);
        screen.gone = true;
        hub.update(CoopLinkScreens.State.LIVE, "Sam");
        assertEquals(0, hub.registeredCount());
        assertTrue(screen.seen.isEmpty());
    }

    @Test
    void theStaticReadsAreSafeWithNothingInstalled() {
        CoopLinkScreens.install(null);
        assertTrue(CoopLinkScreens.partnerLive(), "no pump, nothing to call lost");
        assertFalse(CoopLinkScreens.registerWithCurrent(new FakeScreen("x")));

        CoopLinkScreens hub = new CoopLinkScreens(null);
        CoopLinkScreens.install(hub);
        assertFalse(CoopLinkScreens.partnerLive(), "installed but no session yet");
        assertTrue(CoopLinkScreens.registerWithCurrent(new FakeScreen("x")));
        hub.update(CoopLinkScreens.State.LIVE, "Sam");
        assertTrue(CoopLinkScreens.partnerLive());
    }

    @Test
    void joinsThreeThingsTheWayASentenceDoes() {
        assertEquals("a, b and c", CoopLinkScreens.joinWords(List.of("a", "b", "c")));
        assertEquals("Back in touch with Sam: x.", CoopLinkScreens.notice(
                new CoopLinkScreens.Change(CoopLinkScreens.State.RECONNECTING, CoopLinkScreens.State.LIVE, "Sam"),
                List.of("x")));
    }
}
