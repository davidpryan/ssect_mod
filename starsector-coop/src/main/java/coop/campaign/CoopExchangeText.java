package coop.campaign;

import coop.net.CoopConnectionRole;
import coop.ui.CoopHudState;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Archon track: the sentences Partner Exchange shows the player, kept engine-free so every one of
 * them is unit-tested.
 *
 * <p>Three things the first live session asked for: the greyed-out ability said nothing about why,
 * so the tooltip now says whether a partner is connected and, when not, what the session is doing;
 * the dialog spoke of "your partner" with a name on the session page, so it uses the name; and a
 * cargo line read "Sent 3 stacks", so both sides now read the items and counts.
 */
public final class CoopExchangeText {

    /** How many items a cargo line names before it ends "and N more". */
    static final int NAMED_ITEMS = 4;

    private CoopExchangeText() {
    }

    /** One cargo stack as the player reads it: its display name and how many. */
    public record Item(String name, float quantity) {
    }

    /**
     * Whether the ability can be used right now, the tooltip line that says so, and the word in that
     * line to colour (green for ready, red for not).
     */
    public record Availability(boolean ready, String line, String highlight) {
    }

    /** The partner's display name, or "your partner" when the session has none yet. */
    public static String partner(String name) {
        return name == null || name.trim().isEmpty() ? "your partner" : name.trim();
    }

    /**
     * The tooltip's status line.
     *
     * @param canSend      the gift link's answer: a live session with a connected partner
     * @param role         this side's role; {@link CoopConnectionRole#NONE} or null outside co-op
     * @param sessionState the HUD's status wording ({@code CoopHudState.STATUS_*}), or null
     * @param partnerName  the partner's display name, or null/blank
     */
    public static Availability availability(boolean canSend, CoopConnectionRole role, String sessionState,
                                            String partnerName) {
        String who = partner(partnerName);
        if (canSend) {
            return new Availability(true, "Ready: " + who + " is connected.", "Ready");
        }
        String state = sessionState == null ? "" : sessionState.trim();
        String why;
        if (role == null || role == CoopConnectionRole.NONE || state.isEmpty()
                || CoopHudState.STATUS_NO_SESSION.equals(state)) {
            why = "there is no co-op session. Host or join one to use it.";
        } else if (CoopHudState.STATUS_IN_LOBBY.equals(state)) {
            why = "the session has not started. It works once the host presses Start session.";
        } else if (CoopHudState.STATUS_RECONNECTING.equals(state)
                || CoopHudState.STATUS_GUEST_DISCONNECTED_HOLDING.equals(state)) {
            why = who + " dropped and the game is waiting for them to come back.";
        } else if (CoopHudState.STATUS_WAITING_FOR_GUEST.equals(state)
                || CoopHudState.STATUS_CONNECTING.equals(state)
                || CoopHudState.STATUS_HANDSHAKING.equals(state)) {
            why = "no partner is connected yet (" + state + ").";
        } else if (state.startsWith(CoopHudState.STATUS_REJECTED)
                || state.startsWith(CoopHudState.STATUS_REJECTED_PREFIX)) {
            why = "the connection was refused (" + state + ").";
        } else {
            why = who + " is not connected (" + state + ").";
        }
        return new Availability(false, "Unavailable: " + why, "Unavailable");
    }

    /** The dialog's first line. */
    public static String intro(String partnerName) {
        return "Hand ships or cargo to " + partner(partnerName) + ". They arrive in their fleet in a"
                + " moment. Officers stay with you, and an AI core goes back into your cargo.";
    }

    /** "Dana's" or "your partner's". */
    public static String possessive(String partnerName) {
        String who = partner(partnerName);
        return who.endsWith("s") && !"your partner".equals(who) ? who + "'" : who + "'s";
    }

    /** The intro line when the look-only views are on too. */
    public static String introWithViews(String partnerName) {
        return intro(partnerName) + " You can also look at " + possessive(partnerName)
                + " ships and cargo; looking never moves anything.";
    }

    /** The option that opens the partner's fleet beside this player's. */
    public static String viewShipsOption(String partnerName) {
        return "View " + possessive(partnerName) + " ships";
    }

    /** The option that opens the partner's cargo screen. */
    public static String viewCargoOption(String partnerName) {
        return "View " + possessive(partnerName) + " cargo";
    }

    /** No mirror of the partner's fleet on this map yet. */
    public static String partnerShipsMissing(String partnerName) {
        String who = partner(partnerName);
        return "Your game does not have " + possessive(partnerName) + " fleet yet; it appears a few"
                + " seconds after " + (who.equals("your partner") ? "they connect" : who + " connects")
                + ". Try again in a moment.";
    }

    /** Above the two fleets. */
    public static String partnerShipsShown(String partnerName, int ships) {
        return "Your fleet beside " + possessive(partnerName) + " (" + ships + (ships == 1 ? " ship" : " ships")
                + "). Hover over a ship for its weapons, hullmods and officer. This is a look-only view.";
    }

    /** The partner's cargo list has not arrived yet. */
    public static String partnerCargoMissing(String partnerName) {
        return possessive(partnerName).substring(0, 1).toUpperCase(Locale.ROOT)
                + possessive(partnerName).substring(1) + " cargo list has not arrived yet; it comes a few"
                + " seconds after a session starts. Try again in a moment.";
    }

    /** The cargo screen's title. */
    public static String partnerCargoTitle(String partnerName) {
        return possessive(partnerName).substring(0, 1).toUpperCase(Locale.ROOT)
                + possessive(partnerName).substring(1) + " cargo (look only)";
    }

    /** The note beside the partner's cargo screen. */
    public static String partnerCargoNote(String partnerName, String summary, String age) {
        return "A copy of " + possessive(partnerName) + " cargo hold, updated " + age + ". Nothing here can"
                + " be taken or changed. To move something, " + partner(partnerName) + " sends it with"
                + " Partner Exchange." + (summary == null || summary.isEmpty() ? "" : "\n\n" + summary);
    }

    /**
     * Issue #116: what closing the exchange for a link drop did, for the one link-change line
     * ({@code CoopLinkScreens}): "Lost the link to Sam: closed Partner Exchange (nothing more was sent)."
     */
    public static String closedForLink() {
        return "closed Partner Exchange (nothing more was sent)";
    }

    /** After a pick in the look-only cargo screen. */
    public static String partnerCargoNothingTaken(String partnerName) {
        return "Nothing was taken: that was a copy of " + possessive(partnerName) + " cargo.";
    }

    /** After a ship pick: which ships left, and which could not be packed up and stayed. */
    public static String shipsGiven(List<String> given, List<String> kept, String partnerName) {
        String who = partner(partnerName);
        StringBuilder out = new StringBuilder();
        if (given != null && !given.isEmpty()) {
            out.append("Gave ").append(joinShips(given)).append(" to ").append(who).append('.');
        }
        if (kept != null && !kept.isEmpty()) {
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append("Nothing was sent for ").append(joinShips(kept)).append("; you kept ")
                    .append(kept.size() == 1 ? "it" : "them").append('.');
        }
        return out.length() == 0 ? "Nothing was sent." : out.toString();
    }

    /** "Give ships" while the partner is in a battle: ship gifts wait for it to end. */
    public static String shipsWaitForBattle(String partnerName) {
        return sentence(partner(partnerName)) + " is in a battle, so ships stay with you until it ends."
                + " Cargo can still go now.";
    }

    /** The ships left off the pick list because an integrated AI core cannot leave them. */
    public static String integratedCoresStay(List<String> names) {
        if (names == null || names.isEmpty()) {
            return "";
        }
        String ships = joinShips(names);
        return Character.toUpperCase(ships.charAt(0)) + ships.substring(1)
                + (names.size() == 1 ? " stays" : " stay") + " with you: an integrated AI core cannot leave"
                + " its ship.";
    }

    /** After a cargo pick. */
    public static String cargoSent(List<Item> items, String partnerName) {
        if (items == null || items.isEmpty()) {
            return "Nothing was sent.";
        }
        return "Sent " + describe(items) + " to " + partner(partnerName) + ".";
    }

    /** The receiver's feed line for a ship gift. */
    public static String shipReceived(String shipName, String hullName, String partnerName) {
        String ship = shipName == null || shipName.trim().isEmpty() ? "a ship" : "the " + shipName.trim();
        String hull = hullName == null || hullName.trim().isEmpty() ? "" : " (" + hullName.trim() + ")";
        return sentence(partner(partnerName)) + " gave you " + ship + hull + ".";
    }

    /** The receiver's feed line for a cargo gift. */
    public static String cargoReceived(List<Item> items, String partnerName) {
        String from = sentence(partner(partnerName));
        if (items == null || items.isEmpty()) {
            return from + " sent you cargo.";
        }
        return from + " sent you " + describe(items) + ".";
    }

    /**
     * "10 Supplies, 2 Heavy Machinery and 1 Light Mortar", naming at most {@link #NAMED_ITEMS}
     * items and then "and N more". Stacks of one item are merged, so two stacks of supplies read as
     * one count.
     */
    public static String describe(List<Item> items) {
        List<Item> merged = new ArrayList<>();
        for (Item item : items) {
            if (item == null) {
                continue;
            }
            String name = item.name() == null || item.name().trim().isEmpty() ? "item" : item.name().trim();
            int at = indexOf(merged, name);
            if (at < 0) {
                merged.add(new Item(name, item.quantity()));
            } else {
                merged.set(at, new Item(name, merged.get(at).quantity() + item.quantity()));
            }
        }
        if (merged.isEmpty()) {
            return "nothing";
        }
        List<String> parts = new ArrayList<>();
        int named = Math.min(NAMED_ITEMS, merged.size());
        for (int i = 0; i < named; i++) {
            parts.add(count(merged.get(i).quantity()) + " " + merged.get(i).name());
        }
        int rest = merged.size() - named;
        if (rest > 0) {
            parts.add(rest + " more");
        }
        return join(parts);
    }

    /** A whole count as a whole number; a fractional one (fuel can be) to one decimal place. */
    static String count(float quantity) {
        if (Math.abs(quantity - Math.round(quantity)) < 0.05f) {
            return String.format(Locale.ROOT, "%,d", Math.round(quantity));
        }
        return String.format(Locale.ROOT, "%,.1f", quantity);
    }

    /** "your partner" as the start of a sentence; a name is left as typed. */
    private static String sentence(String who) {
        return who.startsWith("your ") ? "Y" + who.substring(1) : who;
    }

    private static int indexOf(List<Item> items, String name) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).name().equals(name)) {
                return i;
            }
        }
        return -1;
    }

    private static String joinShips(List<String> names) {
        List<String> parts = new ArrayList<>();
        for (String name : names) {
            parts.add("the " + (name == null || name.trim().isEmpty() ? "ship" : name.trim()));
        }
        return join(parts);
    }

    /** "a", "a and b", "a, b and c". */
    static String join(List<String> parts) {
        if (parts.isEmpty()) {
            return "";
        }
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
    }
}
