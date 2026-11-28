package coop.ui;

/**
 * The test runner's line on screen: which step the semi-automated run is on, and, when it needs the
 * person, what to do in this window. Set only by the agent bridge's {@code notice} verb (the bridge
 * exists only under {@code -Dcoop.debug.bridge}), drawn by {@link CoopLinkHud} on the campaign map and
 * by {@code CoopTestHarnessCombatPlugin} as a battle message.
 *
 * <p>Added after the first Mac runs: the runner worked, but nothing in either game window showed it,
 * so the person could not tell whether the bridge was doing anything or what it was waiting for.
 *
 * <p>Its own slot rather than {@link CoopHudNotice}'s: that one lasts five seconds and is replaced by
 * any marker or ally notice, and a "your turn" line has to stay until the runner moves on.
 *
 * <p>Pure and static: the caller passes the time in, which is what makes expiry and cleaning
 * testable.
 */
public final class CoopTestRunNotice {

    /** How long a line stays when the runner names no time; the runner replaces it well before. */
    public static final long DEFAULT_TTL_MILLIS = 10L * 60L * 1000L;
    /** The longest a line may ask to stay. */
    public static final long MAX_TTL_MILLIS = 30L * 60L * 1000L;
    /** Longer lines are cut: the HUD is one row, and the full text is in the runner's Terminal. */
    public static final int MAX_CHARS = 160;
    /** The "your turn" colour, on the HUD row, in the message feed and in battle, so all three read as one thing. */
    public static final java.awt.Color TURN_COLOR = new java.awt.Color(255, 225, 110);

    private static volatile String text = "";
    private static volatile boolean yourTurn;
    private static volatile long expiresAtMillis;
    private static volatile long version;

    private CoopTestRunNotice() {
    }

    /**
     * Shows {@code line} until {@code nowMillis + ttlMillis}. Blank clears the slot. Every call bumps
     * {@link #version()}, so a battle message is posted once per new line, not once per frame.
     */
    public static synchronized void show(String line, boolean turn, long ttlMillis, long nowMillis) {
        String cleaned = clean(line);
        version++;
        if (cleaned.isEmpty()) {
            text = "";
            yourTurn = false;
            expiresAtMillis = 0L;
            return;
        }
        long ttl = ttlMillis <= 0L ? DEFAULT_TTL_MILLIS : Math.min(ttlMillis, MAX_TTL_MILLIS);
        text = cleaned;
        yourTurn = turn;
        expiresAtMillis = nowMillis + ttl;
    }

    /** What to draw at {@code nowMillis}, or {@code ""} when the slot is empty or expired. */
    public static String current(long nowMillis) {
        String current = text;
        if (current.isEmpty() || nowMillis >= expiresAtMillis) {
            return "";
        }
        return current;
    }

    /** Whether the current line asks the person to do something (drawn brighter). */
    public static boolean yourTurn() {
        return yourTurn;
    }

    /** Bumped by every {@link #show}; lets a per-frame caller act once per new line. */
    public static long version() {
        return version;
    }

    /** Empties the slot. */
    public static synchronized void clear() {
        show("", false, 0L, 0L);
    }

    /**
     * Printable ASCII only (the HUD's bitmap font has no other glyphs, and a control character from a
     * runner bug should not reach the screen), runs of whitespace collapsed, cut to {@link #MAX_CHARS}.
     */
    static String clean(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(Math.min(raw.length(), MAX_CHARS + 1));
        boolean space = false;
        for (int i = 0; i < raw.length() && out.length() < MAX_CHARS; i++) {
            char c = raw.charAt(i);
            if (Character.isWhitespace(c)) {
                space = out.length() > 0;
                continue;
            }
            if (space) {
                out.append(' ');
                space = false;
            }
            out.append(c >= 32 && c < 127 ? c : '?');
        }
        if (out.length() > MAX_CHARS) {
            out.setLength(MAX_CHARS);
        }
        return out.toString();
    }
}
