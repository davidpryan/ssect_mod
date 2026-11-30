package coop.interaction;

import java.util.List;
import java.util.Objects;

/**
 * Archon track, two players at one station ({@code coop.shareStations}): one player at a time hires
 * from the station's comm directory, so the same administrator or officer is never hired twice
 * (issue #86).
 *
 * <h2>The gap this closes</h2>
 *
 * <p>Vanilla hires through {@code OfficerManagerEvent} on the hiring player's own game: the
 * {@code ome_hireYes} choice adds the person to that game's roster or fleet and charges the hiring
 * bonus there and then. With both players docked at one station, each game's comm directory listed
 * the same person (the guest's pool is the host's, rebuilt), so both could press Hire on the same
 * frame and each game carried the hire out: two hiring bonuses, two copies of an officer, and the
 * host's pool still offering someone the guest had already taken.
 *
 * <h2>Model</h2>
 *
 * <p>While a player talks to someone for hire in a shared station's comm directory, their claim moves
 * from the station to its hire desk ({@link CoopSharedStation#commIdFor}), a never-shared claim the
 * host arbitrates in receive order like the shop counter's. The hire options ({@link #HIRE_OPTION_IDS})
 * stay greyed until this player <em>holds</em> the desk: on the host that is the same frame, on the
 * guest it is when the host's accept arrives. The host never accepts two holders of one desk, so two
 * Hire presses on the same frame cannot both be live: the loser's options are still greyed and it is
 * told why. The same rule for both players; no host approval.
 *
 * <p>The person must also be gone from the other game's pool before that player can take the desk:
 * the guest sends its hire ({@code MARKET_TXN}) before the desk release on the same ordered stream,
 * and the guest asks for the market as it is now when the host steps away from the desk, holding the
 * options until that snapshot lands. A person who stops being for hire while this player waits
 * (the partner hired them) gets one line saying so.
 *
 * <p>Pure: the pump feeds it one {@link #onFrame} per frame and applies the answer.
 */
public final class CoopCommDirectoryHire {

    /** Vanilla's hire choices ({@code data/campaign/rules.csv}, {@code ome_*} rows). */
    public static final List<String> HIRE_OPTION_IDS = List.of("ome_askHire", "ome_hireYes");

    /** {@code OfficerManagerEvent}'s memory flag on a person who is for hire. */
    public static final String HIREABLE_FLAG = "$ome_hireable";

    /** Where this player's hire stands this frame. */
    public enum State {
        /** Not talking to anyone for hire at a shared station: nothing held, vanilla as it is. */
        NONE,
        /** This player holds the hire desk and the pool is current: Hire works. */
        ALLOWED,
        /** The desk claim is on its way to the host, or the market's stock is being refreshed. */
        WAITING,
        /** The partner holds this station's hire desk. */
        PARTNER_AT_DESK,
        /** The person this player was talking to is no longer for hire. */
        GONE
    }

    /** One frame's answer: hold the hire options greyed or not, and a line to post (or null). */
    public record Frame(State state, boolean holdHireOptions, String line) {
    }

    private String personId;
    private boolean wasHireable;
    private boolean sawPartnerAtDesk;
    private boolean gonePosted;
    private State last = State.NONE;

    /**
     * One frame.
     *
     * @param gate          this game's interaction gate (the host's own, or the guest's mirror)
     * @param stationKey    the shared station this player is docked at, or null
     * @param localPlayerId this player's id
     * @param partnerName   the partner's display name, for the lines
     * @param personId      the person this player is talking to (the dialog's active person), or null
     * @param personName    that person's name, for the lines
     * @param hireable      whether that person is for hire at this market right now
     * @param syncPending   whether the market's stock is still being refreshed from the host
     */
    public Frame onFrame(CoopInteractionGate gate, String stationKey, String localPlayerId, String partnerName,
                         String personId, String personName, boolean hireable, boolean syncPending) {
        Objects.requireNonNull(gate, "gate");
        if (stationKey == null || stationKey.isEmpty() || localPlayerId == null || localPlayerId.isEmpty()
                || personId == null || personId.isEmpty()) {
            reset();
            return new Frame(State.NONE, false, null);
        }
        if (!personId.equals(this.personId)) {
            reset();
            this.personId = personId;
        }
        String who = partnerName == null || partnerName.isEmpty() ? "The other player" : partnerName;
        String name = personName == null || personName.isEmpty() ? "This person" : personName;
        State state;
        String line = null;
        if (!hireable) {
            if (!wasHireable) {
                // Someone who was never for hire in this conversation: not a hire, nothing to hold.
                last = State.NONE;
                return new Frame(State.NONE, false, null);
            }
            state = State.GONE;
            if (!gonePosted) {
                gonePosted = true;
                line = sawPartnerAtDesk ? goneLine(who, name) : name + " is no longer for hire.";
            }
        } else {
            wasHireable = true;
            if (gate.partnerAtComm(stationKey, localPlayerId)) {
                state = State.PARTNER_AT_DESK;
                sawPartnerAtDesk = true;
                if (last != State.PARTNER_AT_DESK) {
                    line = partnerAtDeskLine(who);
                }
            } else if (!gate.holds(CoopSharedStation.commIdFor(stationKey), localPlayerId) || syncPending) {
                state = State.WAITING;
            } else {
                state = State.ALLOWED;
                if (sawPartnerAtDesk && last != State.ALLOWED) {
                    line = partnerLeftDeskLine(who);
                }
            }
        }
        last = state;
        return new Frame(state, state != State.ALLOWED, line);
    }

    /** Forget the conversation (it ended, or the session did). */
    public void reset() {
        personId = null;
        wasHireable = false;
        sawPartnerAtDesk = false;
        gonePosted = false;
        last = State.NONE;
    }

    static String partnerAtDeskLine(String who) {
        return who + " is using the comm directory here. Hiring opens for you when they step away.";
    }

    static String partnerLeftDeskLine(String who) {
        return who + " has left the comm directory. Hiring is open to you now.";
    }

    static String goneLine(String who, String name) {
        return name + " is no longer for hire: " + who + " hired them first.";
    }
}
