package coop.campaign;

import java.util.List;
import java.util.Locale;

/**
 * #85: why the shared wallet moved, short enough to ride on the treasury's {@code CREDITS_GRANT}.
 *
 * <h2>Wire shape</h2>
 *
 * <p>A treasury change's reason is {@code treasury:<in|out>:<balance>}. A sender that knows why
 * appends one more field, the cause token: {@code treasury:out:51200:buy/Onslaught at Jangala}. The
 * token is {@code <code>[*][/<detail>]}:
 * <ul>
 *   <li>{@code code}: one of {@link Code}'s wire names, lower-case letters only;</li>
 *   <li>{@code *}: the change was earned by the <em>receiver</em> (the host banking a bounty the
 *       guest's kill paid, for example), so the list names the receiver and not the sender;</li>
 *   <li>{@code detail}: free text for the list line (a ship, a market, a bounty target). It is last,
 *       so it may hold any character but a control character.</li>
 * </ul>
 *
 * <p><b>Optional and backward-compatible.</b> An older receiver reads the direction from the start
 * of the body and the balance only for a drift log line, which simply does not parse with the extra
 * field and is skipped (it already tolerated senders without the balance). A newer receiver of an
 * older sender finds no token and lists the change as {@link Code#UNKNOWN}. The whole reason stays
 * within the codec's {@link #MAX_REASON_CHARS} cap: the detail is cut to fit, never the balance.
 *
 * <p>Pure: no game types, so every rule here is unit-tested.
 */
public final class CoopWalletReason {

    private CoopWalletReason() {
    }

    /**
     * {@code CoopMessages.MAX_CREDITS_REASON_CHARS} by value (pinned by a test), so this class
     * compiles without the codec. The codec truncates past it, which would cut the detail anyway.
     */
    public static final int MAX_REASON_CHARS = 64;

    /** What kind of event moved the wallet. The wire name is stable; the label is for players. */
    public enum Code {
        BUY("buy", "Bought"),
        SELL("sell", "Sold"),
        TRADE("trade", "Trade"),
        BOUNTY("bounty", "Bounty"),
        MISSION("mission", "Mission payout"),
        BATTLE("battle", "Battle payout"),
        COLONY("colony", "Colony income"),
        SALARY("salary", "Salaries and upkeep"),
        MONTH("month", "Month-end settlement"),
        TALK("talk", "Conversation"),
        OTHER("other", "Other"),
        /** No cause on the wire: an older partner, or a change nobody could explain. */
        UNKNOWN("", "Wallet change");

        private final String wire;
        private final String label;

        Code(String wire, String label) {
            this.wire = wire;
            this.label = label;
        }

        public String wire() {
            return wire;
        }

        public String label() {
            return label;
        }

        /** True for the month-end lines the list sums into one per day (#85). */
        public boolean summedPerDay() {
            return this == COLONY || this == SALARY || this == MONTH;
        }

        static Code fromWire(String token) {
            for (Code code : values()) {
                if (code != UNKNOWN && code.wire.equals(token)) {
                    return code;
                }
            }
            return null;
        }
    }

    /**
     * One cause.
     *
     * @param code       what happened
     * @param detail     free text for the line ({@code ""} for none), already cleaned
     * @param forPartner true when the sender's partner earned it, though it landed in the sender's
     *                   wallet (see the class comment's {@code *})
     */
    public record Cause(Code code, String detail, boolean forPartner) {
        public Cause {
            code = code == null ? Code.UNKNOWN : code;
            detail = clean(detail);
        }

        public static Cause of(Code code, String detail) {
            return new Cause(code, detail, false);
        }

        public static Cause of(Code code) {
            return new Cause(code, "", false);
        }

        /** The player-facing text: "Bought Onslaught at Jangala", "Colony income", ... */
        public String describe() {
            return CoopWalletReason.describe(this);
        }
    }

    /** No cause known. */
    public static final Cause UNKNOWN = new Cause(Code.UNKNOWN, "", false);

    /** A labelled share of one wallet change. */
    public record Part(long amount, Cause cause) {
        public Part {
            cause = cause == null ? UNKNOWN : cause;
        }
    }

    // ---- encode / decode --------------------------------------------------------------------------

    /**
     * Appends the cause token to a treasury reason, cutting the detail so the whole stays within
     * {@link #MAX_REASON_CHARS}. A null or unknown cause leaves the reason exactly as older builds
     * sent it.
     */
    public static String withCause(String base, Cause cause) {
        String reason = base == null ? "" : base;
        if (cause == null || cause.code() == Code.UNKNOWN) {
            return reason;
        }
        String head = reason + ":" + cause.code().wire() + (cause.forPartner() ? "*" : "");
        if (head.length() > MAX_REASON_CHARS) {
            return reason; // no room even for the code: send the change without it
        }
        String detail = cause.detail();
        int room = MAX_REASON_CHARS - head.length() - 1;
        if (detail.isEmpty() || room <= 0) {
            return head;
        }
        if (detail.length() > room) {
            detail = detail.substring(0, room).trim();
        }
        return detail.isEmpty() ? head : head + "/" + detail;
    }

    /**
     * Reads the cause token (the part after the balance) back. Anything unreadable is
     * {@link #UNKNOWN}, never an exception: a cause is a label, not money.
     */
    public static Cause decodeToken(String token) {
        if (token == null) {
            return UNKNOWN;
        }
        String text = token.trim();
        if (text.isEmpty()) {
            return UNKNOWN;
        }
        String head = text;
        String detail = "";
        int slash = text.indexOf('/');
        if (slash >= 0) {
            head = text.substring(0, slash);
            detail = text.substring(slash + 1);
        }
        boolean forPartner = head.endsWith("*");
        if (forPartner) {
            head = head.substring(0, head.length() - 1);
        }
        Code code = Code.fromWire(head.trim().toLowerCase(Locale.ROOT));
        if (code == null) {
            // A code from a newer build: keep the detail, so the line still says something.
            return new Cause(Code.OTHER, detail, forPartner);
        }
        return new Cause(code, detail, forPartner);
    }

    /**
     * The cause carried by a treasury change body ({@code in:<balance>[:<token>]}, the reason with
     * its {@code treasury:} prefix removed).
     */
    public static Cause decodeBody(String body) {
        if (body == null) {
            return UNKNOWN;
        }
        int first = body.indexOf(':');
        if (first < 0) {
            return UNKNOWN;
        }
        int second = body.indexOf(':', first + 1);
        return second < 0 ? UNKNOWN : decodeToken(body.substring(second + 1));
    }

    /**
     * The balance field of a treasury change body, or {@code null} when there is none to read. Stops
     * at the cause token, so the drift check reads the number and nothing after it.
     */
    public static Long balanceOf(String body) {
        if (body == null) {
            return null;
        }
        int first = body.indexOf(':');
        if (first < 0) {
            return null;
        }
        int second = body.indexOf(':', first + 1);
        String value = second < 0 ? body.substring(first + 1) : body.substring(first + 1, second);
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    // ---- display ----------------------------------------------------------------------------------

    /** The line text for one cause. */
    public static String describe(Cause cause) {
        if (cause == null) {
            return Code.UNKNOWN.label();
        }
        String detail = cause.detail();
        switch (cause.code()) {
            case BUY:
            case SELL:
                return cause.code().label() + (detail.isEmpty() ? " at a market" : " " + detail);
            case TRADE:
                return detail.isEmpty() ? "Trade at a market" : "Trade at " + detail;
            case BOUNTY:
                return detail.isEmpty() ? "Bounty" : "Bounty on " + detail;
            case TALK:
                return detail.isEmpty() ? "Conversation" : "Conversation at " + detail;
            default:
                return detail.isEmpty() ? cause.code().label() : cause.code().label() + " (" + detail + ")";
        }
    }

    /**
     * The detail of one market transaction: what changed hands and where. Ships first (that is what
     * a large change usually is), then cargo; several of a kind are counted rather than listed.
     */
    public static String tradeDetail(List<String> ships, List<String> cargo, String market) {
        String what;
        if (ships != null && ships.size() == 1) {
            what = clean(ships.get(0));
        } else if (ships != null && ships.size() > 1) {
            what = ships.size() + " ships";
        } else if (cargo != null && cargo.size() == 1) {
            what = clean(cargo.get(0));
        } else if (cargo != null && cargo.size() > 1) {
            what = "goods";
        } else {
            what = "";
        }
        String where = clean(market);
        if (what.isEmpty()) {
            return where.isEmpty() ? "" : "at " + where;
        }
        return where.isEmpty() ? what : what + " at " + where;
    }

    /** Signed credits as the list shows them: {@code +12,500} or {@code -40,000}. */
    public static String signedCredits(long signed) {
        return (signed >= 0 ? "+" : "-") + String.format(Locale.ROOT, "%,d", Math.abs(signed));
    }

    /** Printable, single-spaced, trimmed; null is "". */
    static String clean(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        boolean space = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                space = out.length() > 0;
                continue;
            }
            if (space) {
                out.append(' ');
                space = false;
            }
            out.append(c);
        }
        return out.toString();
    }
}
