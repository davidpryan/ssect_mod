package coop.campaign;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Partner Exchange's Send cargo screen (#143): how much room each fleet has, before and after the
 * cargo picked so far, and a warning before sending more than the partner can hold.
 *
 * <p>Each fleet has three separate limits, as vanilla's own {@code $cargoRoom}, {@code $fuelRoom} and
 * {@code $crewRoom} memory keys do: cargo space, fuel, and berths for crew and marines. Fuel and
 * personnel never take cargo space. This player's figures come from its own hold; the partner's
 * from their last {@code CARGO_VIEW} picture ({@link CoopPartnerInventory}), which is at most a few
 * seconds old. Gifts sent after that picture arrived are not in it yet, so {@link #noteSent} keeps
 * them for a minute and {@link #partnerRoomNow} takes them off the partner's room.
 *
 * <p><b>An oversized gift.</b> The receiver adds every stack whatever room it has (see
 * {@code CoopCampaignReplicator.GiftEngine.addCargo}): the game's cargo object has no cap, so nothing
 * is lost and the receiver's fleet goes over capacity, the same state vanilla allows after looting or
 * buying too much (the logistics strip turns red and the game's over-capacity penalties apply until
 * they make room). The receiver gets {@link #receivedOverCapacity}; the giver gets the warning here,
 * and must choose Send anyway.
 *
 * <p>Engine-free: the dialog reads the game and hands the numbers in.
 */
public final class CoopSendCargoRoom {

    /** How long a sent gift is counted against the partner's last picture. */
    public static final long SENT_MEMORY_MILLIS = 60_000L;

    private static final List<Sent> RECENT = new ArrayList<>();

    private CoopSendCargoRoom() {
    }

    /** One fleet's three capacities: what is in use and what it can carry. */
    public record Room(float cargoUsed, float cargoMax, float fuel, float fuelMax, float personnel,
                       float personnelMax) {

        public float freeCargo() {
            return cargoMax - cargoUsed;
        }

        public float freeFuel() {
            return fuelMax - fuel;
        }

        public float freePersonnel() {
            return personnelMax - personnel;
        }

        /** This room once {@code load} has left it. */
        public Room minus(Load load) {
            return new Room(cargoUsed - load.cargo(), cargoMax, fuel - load.fuel(), fuelMax,
                    personnel - load.personnel(), personnelMax);
        }

        /** This room once {@code load} has arrived in it. */
        public Room plus(Load load) {
            return new Room(cargoUsed + load.cargo(), cargoMax, fuel + load.fuel(), fuelMax,
                    personnel + load.personnel(), personnelMax);
        }
    }

    /** What some cargo takes: cargo space, fuel units and personnel (crew plus marines). */
    public record Load(float cargo, float fuel, float personnel) {
        public static final Load NONE = new Load(0f, 0f, 0f);

        public Load {
            cargo = Math.max(0f, cargo);
            fuel = Math.max(0f, fuel);
            personnel = Math.max(0f, personnel);
        }

        public boolean isEmpty() {
            return cargo <= 0f && fuel <= 0f && personnel <= 0f;
        }

        public Load plus(Load other) {
            return other == null ? this
                    : new Load(cargo + other.cargo, fuel + other.fuel, personnel + other.personnel);
        }
    }

    /** One paragraph of the picker's side panel; {@code warn} lines are drawn in the warning colour. */
    public record Line(String text, boolean warn) {
    }

    private record Sent(Load load, long atMillis) {
    }

    // ---- figures ----------------------------------------------------------------------------------

    /** The partner's room from their cargo picture; null for no picture. */
    public static Room partnerRoom(CoopPartnerInventory.Hold hold) {
        if (hold == null) {
            return null;
        }
        return new Room(hold.cargoUsed(), hold.cargoMax(), hold.commodity("fuel"), hold.fuelMax(),
                hold.personnelUsed(), hold.personnelMax());
    }

    /** Whether a commodity id is counted as fuel rather than cargo space. */
    public static boolean isFuel(String commodityId) {
        return "fuel".equals(commodityId);
    }

    /** Whether a commodity id is counted as personnel (berths) rather than cargo space. */
    public static boolean isPersonnel(String commodityId) {
        return "crew".equals(commodityId) || "marines".equals(commodityId);
    }

    /**
     * Which limits some wire stacks touch, with their unit counts: fuel, personnel, and every other
     * unit in {@code cargo}. A count of units, not cargo space (the receiver only needs to know which
     * limit a gift went into).
     */
    public static Load touched(List<CoopGift.Stack> stacks) {
        float cargo = 0f;
        float fuel = 0f;
        float personnel = 0f;
        if (stacks != null) {
            for (CoopGift.Stack stack : stacks) {
                if (stack == null) {
                    continue;
                }
                boolean commodity = CoopPartnerInventory.RESOURCES.equals(stack.type());
                if (commodity && isFuel(stack.id())) {
                    fuel += stack.quantity();
                } else if (commodity && isPersonnel(stack.id())) {
                    personnel += stack.quantity();
                } else {
                    cargo += stack.quantity();
                }
            }
        }
        return new Load(cargo, fuel, personnel);
    }

    // ---- gifts sent since the partner's picture ----------------------------------------------------

    /** Remembers a cargo gift that went out, so the partner's older picture is not trusted for it. */
    public static synchronized void noteSent(Load load, long nowMillis) {
        if (load == null || load.isEmpty()) {
            return;
        }
        prune(nowMillis);
        RECENT.add(new Sent(load, nowMillis));
    }

    /** What was sent after {@code sinceMillis} (this engine's clock), within {@link #SENT_MEMORY_MILLIS}. */
    public static synchronized Load sentSince(long sinceMillis, long nowMillis) {
        prune(nowMillis);
        Load total = Load.NONE;
        for (Sent sent : RECENT) {
            if (sent.atMillis() > sinceMillis) {
                total = total.plus(sent.load());
            }
        }
        return total;
    }

    /** The partner's picture less the gifts sent since it arrived; null for no picture. */
    public static Room partnerRoomNow(CoopPartnerInventory.Hold hold, long receivedAtMillis, long nowMillis) {
        Room room = partnerRoom(hold);
        return room == null ? null : room.plus(sentSince(receivedAtMillis, nowMillis));
    }

    /** Forgets every remembered gift (a game load, a test). */
    public static synchronized void clear() {
        RECENT.clear();
    }

    private static void prune(long nowMillis) {
        for (Iterator<Sent> it = RECENT.iterator(); it.hasNext(); ) {
            long at = it.next().atMillis();
            if (nowMillis - at > SENT_MEMORY_MILLIS || at > nowMillis) {
                it.remove();
            }
        }
    }

    // ---- words ------------------------------------------------------------------------------------

    /**
     * The picker's side panel, redrawn each time the player picks or drops an item.
     *
     * @param mine          this fleet's room now, before the pick leaves it
     * @param partner       the partner's room now (see {@link #partnerRoomNow}), or null when unknown
     * @param partnerAge    how old the partner's picture is ({@link CoopPartnerInventory#age}), or ""
     * @param partnerViewOn whether {@code coop.partnerInventory} is in force (why the partner may be unknown)
     * @param picked        what has been picked so far
     */
    public static List<Line> panel(Room mine, Room partner, String partnerAge, boolean partnerViewOn,
                                   Load picked, String partnerName) {
        Load load = picked == null ? Load.NONE : picked;
        List<Line> out = new ArrayList<>();
        if (mine != null) {
            out.add(new Line("Your fleet: " + figures(mine, mine.minus(load), load, "after sending") + ".", false));
        }
        if (partner == null) {
            out.add(new Line(sentence(CoopExchangeText.possessive(partnerName)) + " free space is not known: "
                    + (partnerViewOn ? "their cargo picture has not arrived yet."
                    : "the host has \"See your partner's cargo and ships\" off in Coop Options.")
                    + " Whatever you send still arrives; it can put their fleet over capacity.", false));
            return out;
        }
        String age = partnerAge == null || partnerAge.trim().isEmpty() ? "" : " (as of " + partnerAge.trim() + ")";
        out.add(new Line(sentence(CoopExchangeText.possessive(partnerName)) + " fleet" + age + ": "
                + figures(partner, partner.plus(load), load, "after this gift") + ".", false));
        String over = overflow(partner, load, partnerName);
        if (!over.isEmpty()) {
            out.add(new Line(over, true));
        }
        return out;
    }

    /**
     * The warning when {@code picked} does not fit the partner's room, or "" when it fits or the room
     * is unknown. Only a limit the pick adds to can be overrun by it.
     */
    public static String overflow(Room partner, Load picked, String partnerName) {
        if (partner == null || picked == null || picked.isEmpty()) {
            return "";
        }
        Room after = partner.plus(picked);
        List<String> parts = new ArrayList<>();
        if (picked.cargo() > 0f && after.freeCargo() < -0.5f) {
            parts.add(number(-after.freeCargo()) + " cargo space");
        }
        if (picked.fuel() > 0f && after.freeFuel() < -0.5f) {
            parts.add(number(-after.freeFuel()) + " fuel");
        }
        if (picked.personnel() > 0f && after.freePersonnel() < -0.5f) {
            parts.add(number(-after.freePersonnel()) + (after.freePersonnel() < -1.5f ? " berths" : " berth"));
        }
        if (parts.isEmpty()) {
            return "";
        }
        String who = CoopExchangeText.partner(partnerName);
        return "Too much for " + who + ": " + join(parts) + " over what their fleet can hold. It still"
                + " arrives if you send it, but their fleet goes over capacity until they make room.";
    }

    /** The dialog line that asks the player to confirm an oversized gift. */
    public static String confirmOversized(String overflowLine) {
        return overflowLine + " Send it anyway?";
    }

    /**
     * The receiver's line after a gift put their fleet over a limit it added to, or "" when every
     * touched limit still fits.
     *
     * @param after the receiver's room with the gift in it
     * @param added which limits the gift went into ({@link #touched})
     */
    public static String receivedOverCapacity(Room after, Load added) {
        if (after == null || added == null || added.isEmpty()) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        if (added.cargo() > 0f && after.freeCargo() < -0.5f) {
            parts.add("cargo " + number(after.cargoUsed()) + " of " + number(after.cargoMax()));
        }
        if (added.fuel() > 0f && after.freeFuel() < -0.5f) {
            parts.add("fuel " + number(after.fuel()) + " of " + number(after.fuelMax()));
        }
        if (added.personnel() > 0f && after.freePersonnel() < -0.5f) {
            parts.add("crew and marines " + number(after.personnel()) + " of " + number(after.personnelMax()));
        }
        if (parts.isEmpty()) {
            return "";
        }
        return "Your fleet is now over capacity (" + join(parts) + "). Nothing was lost; store, sell or"
                + " drop some to make room.";
    }

    /** "cargo space 380 free of 1,200 (480 after sending)", with fuel and berths when the pick has them. */
    private static String figures(Room now, Room after, Load load, String afterWord) {
        StringBuilder out = new StringBuilder();
        out.append("cargo space ").append(free(now.freeCargo())).append(" of ").append(number(now.cargoMax()));
        if (load.cargo() > 0f) {
            out.append(" (").append(free(after.freeCargo())).append(' ').append(afterWord).append(')');
        }
        if (load.fuel() > 0f) {
            out.append("; fuel room ").append(free(now.freeFuel())).append(" of ").append(number(now.fuelMax()))
                    .append(" (").append(free(after.freeFuel())).append(' ').append(afterWord).append(')');
        }
        if (load.personnel() > 0f) {
            out.append("; berths ").append(free(now.freePersonnel())).append(" of ")
                    .append(number(now.personnelMax())).append(" (").append(free(after.freePersonnel()))
                    .append(' ').append(afterWord).append(')');
        }
        return out.toString();
    }

    /** "380 free", or "20 over" for a negative room. */
    private static String free(float room) {
        long rounded = Math.round(room);
        return rounded < 0 ? number(-rounded) + " over" : number(rounded) + " free";
    }

    private static String number(double value) {
        return CoopPartnerInventory.number(value);
    }

    private static String join(List<String> parts) {
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
    }

    private static String sentence(String text) {
        return text == null || text.isEmpty() ? "" : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
