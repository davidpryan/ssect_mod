package coop.ui;

import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Issue #116: the one place a screen that depends on the partner hears that the link to them
 * changed. The pump reads the link once per frame ({@link #update}) and, on each edge, tells every
 * registered {@link Screen}; each one closes itself or changes what it says, and reports in a few
 * words what it did. The words of every screen that did something go out as one line
 * ({@link #notice}), so a drop that closes the battle view and Partner Exchange together gives the
 * player one sentence, not two.
 *
 * <p>Three link states, read by the pump: {@link State#LIVE} (a session is running over a live
 * connection), {@link State#RECONNECTING} (the reconnect grace window is open) and
 * {@link State#NONE} (no session). The edges screens care about are {@link Change#lost()} (live to
 * anything else), {@link Change#restored()} (back to live from the grace window) and
 * {@link Change#ended()} (the session is gone).
 *
 * <p>Screens that already watch the link themselves are not moved here: the listen-in copy
 * ({@code CoopConvo}) closes with its own "Lost the link to ..." line, the lobby and desync dialogs
 * are closed by the reconnect listener, and the marker note box yields to the reconnect dialog.
 *
 * <p>Pure: no engine calls. A screen that throws is logged and forgotten; it never costs the frame.
 */
public final class CoopLinkScreens {

    /** The link to the partner as the pump sees it this frame. */
    public enum State { LIVE, RECONNECTING, NONE }

    /** One edge. {@code partnerName} is the last name the pump knew, "" when it never had one. */
    public record Change(State from, State to, String partnerName) {

        public Change {
            partnerName = partnerName == null ? "" : partnerName.trim();
        }

        /** The partner was reachable and is not now (a drop, with or without a grace window). */
        public boolean lost() {
            return from == State.LIVE && to != State.LIVE;
        }

        /** The grace window ended in a resume. */
        public boolean restored() {
            return from == State.RECONNECTING && to == State.LIVE;
        }

        /** The session is over (from live or from the grace window). */
        public boolean ended() {
            return from != State.NONE && to == State.NONE;
        }

        /** "Sam", or "your partner" when no name is known. */
        public String who() {
            return partnerName.isEmpty() ? "your partner" : partnerName;
        }
    }

    /** A screen that depends on the partner. */
    public interface Screen {
        /**
         * One link edge. Close or explain, and say what was done in a few lower-case words
         * ("closed the battle view"), or return "" (or null) when there was nothing to do.
         */
        String onLinkChanged(Change change);

        /** True once this screen is gone for good; it is forgotten on the next edge. */
        default boolean isGone() {
            return false;
        }
    }

    private static volatile CoopLinkScreens installed;

    private final List<Screen> screens = new ArrayList<>();
    private final Consumer<String> notices;
    private State state = State.NONE;
    private String partnerName = "";

    /** @param notices where the one combined line goes (the pump posts it to the feed and the HUD) */
    public CoopLinkScreens(Consumer<String> notices) {
        this.notices = notices == null ? line -> { } : notices;
    }

    /** The pump's instance, for screens the pump does not own (Partner Exchange, Nexerelin rows). */
    public static CoopLinkScreens current() {
        return installed;
    }

    public static void install(CoopLinkScreens screens) {
        installed = screens;
    }

    /**
     * Whether the partner is reachable right now, by the installed instance. True when none is
     * installed: with no pump there is nothing to say "lost" about, and callers use this to pick a
     * line, never to refuse an action.
     */
    public static boolean partnerLive() {
        CoopLinkScreens screens = installed;
        return screens == null || screens.live();
    }

    /** Registers with the installed instance, if any. Returns false when there is none. */
    public static boolean registerWithCurrent(Screen screen) {
        CoopLinkScreens screens = installed;
        if (screens == null) {
            return false;
        }
        screens.register(screen);
        return true;
    }

    /** Idempotent. */
    public synchronized void register(Screen screen) {
        if (screen != null && !screens.contains(screen)) {
            screens.add(screen);
        }
    }

    public synchronized void unregister(Screen screen) {
        screens.remove(screen);
    }

    public synchronized int registeredCount() {
        return screens.size();
    }

    public synchronized State state() {
        return state;
    }

    public synchronized boolean live() {
        return state == State.LIVE;
    }

    /**
     * Once per frame from the pump. On an edge, tells every registered screen and posts one line
     * for what they did.
     *
     * @return that line, or null when there was no edge or no screen did anything
     */
    public String update(State now, String partnerName) {
        State next = now == null ? State.NONE : now;
        Change change;
        List<Screen> copy;
        synchronized (this) {
            if (partnerName != null && !partnerName.isBlank()) {
                // Kept across the drop: the session record that held the name may already be cleared.
                this.partnerName = partnerName.trim();
            }
            if (next == state) {
                return null;
            }
            change = new Change(state, next, this.partnerName);
            state = next;
            screens.removeIf(CoopLinkScreens::gone);
            copy = new ArrayList<>(screens);
        }
        List<String> did = new ArrayList<>();
        for (Screen screen : copy) {
            String what;
            try {
                what = screen.onLinkChanged(change);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopLinkScreens.class, "Coop screen " + screen.getClass().getSimpleName()
                        + " failed on a link change (" + change.from() + " -> " + change.to() + "); forgetting it", ex);
                unregister(screen);
                continue;
            }
            if (what != null && !what.isBlank()) {
                did.add(what.trim());
            }
        }
        synchronized (this) {
            screens.removeIf(CoopLinkScreens::gone);
        }
        CoopLog.info(CoopLinkScreens.class, "Coop partner link " + change.from() + " -> " + change.to()
                + (did.isEmpty() ? "" : "; " + String.join("; ", did)));
        String line = notice(change, did);
        if (line != null) {
            try {
                notices.accept(line);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopLinkScreens.class, "Coop could not post the link-change line", ex);
            }
        }
        return line;
    }

    private static boolean gone(Screen screen) {
        try {
            return screen.isGone();
        } catch (RuntimeException | LinkageError ex) {
            return true;
        }
    }

    /**
     * The one line for an edge, from what the screens did; null when they did nothing.
     * Package-private for tests.
     */
    static String notice(Change change, List<String> did) {
        if (did == null || did.isEmpty()) {
            return null;
        }
        String lead;
        if (change.to() == State.RECONNECTING) {
            lead = "Lost the link to " + change.who() + ": ";
        } else if (change.to() == State.NONE) {
            lead = "The co-op session with " + change.who() + " ended: ";
        } else {
            lead = "Back in touch with " + change.who() + ": ";
        }
        return lead + joinWords(did) + ".";
    }

    /** "a", "a and b", "a, b and c". */
    static String joinWords(List<String> parts) {
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
    }
}
