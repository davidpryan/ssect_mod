package coop.campaign;

import java.util.List;
import java.util.Locale;

/**
 * Issue #84: the words for asking the partner for an item, and for the partner's storage and spare
 * officers. Engine-free, so every line is unit-tested. Kept apart from {@link CoopExchangeText} so
 * the send-cargo screen's wording can change without touching these.
 */
public final class CoopRequestText {

    private CoopRequestText() {
    }

    private static String who(String partnerName) {
        return CoopExchangeText.partner(partnerName);
    }

    private static String whoStart(String partnerName) {
        String w = who(partnerName);
        return w.startsWith("your ") ? "Y" + w.substring(1) : w;
    }

    private static String possessiveStart(String partnerName) {
        String p = CoopExchangeText.possessive(partnerName);
        return p.substring(0, 1).toUpperCase(Locale.ROOT) + p.substring(1);
    }

    private static String amount(float quantity, String item) {
        return CoopExchangeText.count(quantity) + " " + (item == null || item.isBlank() ? "item" : item.trim());
    }

    // ---- the asker's cargo screen --------------------------------------------------------------

    /** The partner's cargo screen's title, now that a pick is a request. */
    public static String cargoTitle(String partnerName) {
        return possessiveStart(partnerName) + " cargo: pick what to ask for";
    }

    /** The screen's confirm button. */
    public static final String ASK_BUTTON = "Ask for these";

    /** The note beside the partner's cargo screen. */
    public static String cargoNote(String partnerName, String summary, String age) {
        return "A copy of " + CoopExchangeText.possessive(partnerName) + " cargo hold, updated " + age + "."
                + " Pick what you would like and press " + ASK_BUTTON + ": " + who(partnerName)
                + " gets a request and chooses whether to send it. Nothing moves until they do."
                + (summary == null || summary.isEmpty() ? "" : "\n\n" + summary);
    }

    /** After a pick: what was asked for, and what could not be (too many open requests). */
    public static String asked(List<CoopExchangeText.Item> items, int refused, String partnerName) {
        StringBuilder out = new StringBuilder();
        if (items != null && !items.isEmpty()) {
            out.append("Asked ").append(who(partnerName)).append(" for ").append(CoopExchangeText.describe(items))
                    .append(". ").append(whoStart(partnerName)).append(" chooses whether to send it; the answer"
                            + " shows in your messages.");
        }
        if (refused > 0) {
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(refused == 1 ? "One item was" : refused + " items were").append(" not asked for: you already have ")
                    .append(CoopPartnerRequests.MAX_OPEN).append(" open requests. Take some back under Your requests.");
        }
        return out.length() == 0 ? "Nothing was asked for." : out.toString();
    }

    // ---- feed lines ----------------------------------------------------------------------------

    /** The owner's feed line when a request arrives. */
    public static String feedAsked(String partnerName, String item, float quantity) {
        return whoStart(partnerName) + " asks you for " + amount(quantity, item)
                + ". Open Partner Exchange to send it or say no.";
    }

    /**
     * The asker's feed line for an answer. Null for a full send: the gift's own "sent you" line
     * already says it, and two lines for one delivery read as two deliveries.
     */
    public static String feedAnswered(String partnerName, String item, float asked,
                                      CoopPartnerRequests.Outcome outcome, float sent) {
        if (outcome == CoopPartnerRequests.Outcome.DECLINED) {
            return whoStart(partnerName) + " said no to your request for " + amount(asked, item) + ".";
        }
        if (sent + 0.05f >= asked) {
            return null;
        }
        return whoStart(partnerName) + " sent " + CoopExchangeText.count(sent) + " of the "
                + amount(asked, item) + " you asked for; that was all they had.";
    }

    // ---- the owner's Partner Exchange --------------------------------------------------------------

    /** The option that lists the partner's open requests. */
    public static String requestsOption(String partnerName, int open) {
        return "Requests from " + who(partnerName) + " (" + open + ")";
    }

    /** The option that lists this player's own open requests. */
    public static String yourRequestsOption(int open) {
        return "Your requests (" + open + ")";
    }

    /** The paragraph above the partner's requests. */
    public static String requestsIntro(String partnerName, int open, int shown) {
        String head = whoStart(partnerName) + (open == 1 ? " asks you for one item." : " asks you for " + open + " items.")
                + " Sending one gives it from your cargo, as Send cargo does; saying no tells "
                + who(partnerName) + ".";
        return shown < open ? head + " The oldest " + shown + " are below; answer them to see the rest." : head;
    }

    /** One request's send option. */
    public static String sendOption(String item, float asked, float sendable) {
        if (!(sendable > 0f)) {
            return "Send " + amount(asked, item) + " (you have none)";
        }
        if (sendable + 0.05f < asked) {
            return "Send " + amount(sendable, item) + " (all you have of the " + CoopExchangeText.count(asked) + ")";
        }
        return "Send " + amount(asked, item);
    }

    /** One request's decline option. */
    public static String declineOption(String item, float asked) {
        return "Say no to " + amount(asked, item);
    }

    public static String sent(String partnerName, String item, float quantity) {
        return "Sent " + amount(quantity, item) + " to " + who(partnerName) + ".";
    }

    public static String declined(String partnerName, String item, float quantity) {
        return "Told " + who(partnerName) + " no to " + amount(quantity, item) + ".";
    }

    public static String noneToSend(String item) {
        return "You have no " + (item == null || item.isBlank() ? "such item" : item.trim())
                + " in your cargo to send. You can say no instead.";
    }

    public static String requestGone(String partnerName) {
        return "That request is no longer open: it was answered already, or " + who(partnerName) + " took it back.";
    }

    public static String notSent() {
        return "Nothing was sent; the cargo is still in your hold, and the request is still open.";
    }

    /** The paragraph above this player's own open requests. */
    public static String yourRequestsIntro(String partnerName, List<String> lines) {
        StringBuilder out = new StringBuilder("Waiting for ").append(who(partnerName)).append(" to answer:");
        for (String line : lines) {
            out.append("\n- ").append(line);
        }
        return out.toString();
    }

    public static final String WITHDRAW_ALL = "Take back every request";

    public static String withdrawn(int count) {
        return count == 1 ? "Took back 1 request." : "Took back " + count + " requests.";
    }

    /** One of this player's own requests, for the list. */
    public static String requestLine(String item, float quantity) {
        return amount(quantity, item);
    }

    // ---- storage and officers ------------------------------------------------------------------

    public static String storageHeading() {
        return "Storage";
    }

    /** Above the partner's lockers: storage is shared, and whose game this copy comes from. */
    public static String storageIntro(String partnerName, int lockers) {
        if (lockers <= 0) {
            return possessiveStart(partnerName) + " game shows nothing in storage at any market.";
        }
        return "Storage is shared between you; this is what " + CoopExchangeText.possessive(partnerName)
                + " game shows at " + (lockers == 1 ? "one market" : lockers + " markets") + ". Look only.";
    }

    public static String officersHeading() {
        return "Officers without a ship";
    }

    public static String officersNone(String partnerName) {
        return whoStart(partnerName) + " has no officer waiting for a ship.";
    }
}
