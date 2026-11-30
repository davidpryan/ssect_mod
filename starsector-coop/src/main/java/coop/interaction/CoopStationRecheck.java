package coop.interaction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Archon track, two players at one station ({@code coop.shareStations}): the host's recheck of a
 * shared dock while it is held (issue #80).
 *
 * <p>A station is shareable when the player is welcome there (the pump's
 * {@code isShareableStation}: a real market, not hidden, its faction not hostile to the player). That
 * used to be asked only when a player docked. A raid or an attack on the station from one player's
 * dialog then turned the faction hostile with the other player still docked, still able to trade
 * during the fight. The host now asks again every frame for every station a player is at (its dock,
 * shop counter, or any other per-station claim {@link CoopSharedStation#stationOf} names).
 *
 * <p>When a station stops being shareable, every player at it except the one who started the fight
 * is undocked: the dialog closes and they get one line saying why. The player who started it keeps
 * their dialog (they may already be on the station's defence fleet, a claim of its own, when the
 * fight begins). Who started it is the author of the last player-reputation change for the station's
 * faction, which the pump reads off the host's reputation path; it counts only while that player is
 * still in a dialog. When nobody can be named (the market changed hands, was hidden, or the faction
 * turned hostile through an event), only a station two players still share is split: the player who
 * docked first stays, the second is undocked. One player alone at a station that turned hostile keeps
 * their dialog, as vanilla does.
 *
 * <p>Pure: the pump feeds it the gate and two lookups once a frame and carries out the answer.
 */
public final class CoopStationRecheck {

    /** Prefix of the {@code INTERACTION_REJECT} reason that undocks the guest from a station. */
    public static final String UNDOCK_REASON_PREFIX = "station_unshareable:";
    /** Reason tail: the partner started a fight there. */
    public static final String CAUSE_FIGHT = "fight";
    /** Reason tail: the station is closed to a pair for no reason a player caused. */
    public static final String CAUSE_CLOSED = "closed";

    /** One player to undock from one station. {@code actorPlayerId} is null when nobody is named. */
    public record Undock(String playerId, String stationKey, String stationName, String actorPlayerId) {
        /** The reject reason the host sends a guest it undocks. */
        public String reason() {
            return UNDOCK_REASON_PREFIX + (actorPlayerId == null ? CAUSE_CLOSED : CAUSE_FIGHT);
        }
    }

    private CoopStationRecheck() {
    }

    /**
     * Host, one frame.
     *
     * @param gate      the host's interaction gate
     * @param shareable whether a station, by key, is still shareable now
     * @param actorOf   who made a station's faction hostile, by station key: the author of the last
     *                  player-reputation change for that faction, or null when unknown
     * @return the players to undock, in claim order; empty when every held station is still shareable
     */
    public static List<Undock> plan(CoopInteractionGate gate, Predicate<String> shareable,
                                    Function<String, String> actorOf) {
        List<CoopInteractionClaim> claims = gate.snapshot();
        Map<String, Map<String, CoopInteractionClaim>> byStation = new LinkedHashMap<>();
        for (CoopInteractionClaim claim : claims) {
            String station = CoopSharedStation.stationOf(claim);
            if (station == null) {
                continue;
            }
            Map<String, CoopInteractionClaim> players = byStation.computeIfAbsent(station, k -> new LinkedHashMap<>());
            CoopInteractionClaim earlier = players.get(claim.playerId());
            if (earlier == null || claim.hostSeq() < earlier.hostSeq()) {
                players.put(claim.playerId(), claim);
            }
        }
        List<Undock> undocks = new ArrayList<>();
        for (Map.Entry<String, Map<String, CoopInteractionClaim>> entry : byStation.entrySet()) {
            String station = entry.getKey();
            Map<String, CoopInteractionClaim> players = entry.getValue();
            if (shareable.test(station)) {
                continue;
            }
            String actor = actorOf.apply(station);
            if (actor != null && !holdsAnything(claims, actor)) {
                // Not in any dialog: whatever changed that standing, it was no fight started here.
                actor = null;
            }
            String stays = actor;
            if (stays == null) {
                if (players.size() < 2) {
                    continue;
                }
                stays = firstArrival(players);
            }
            for (CoopInteractionClaim claim : players.values()) {
                if (!claim.playerId().equals(stays)) {
                    undocks.add(new Undock(claim.playerId(), station, claim.entityName(), actor));
                }
            }
        }
        return undocks;
    }

    /** Whether an {@code INTERACTION_REJECT} reason is the host undocking this player from a station. */
    public static boolean isUndockReason(String reason) {
        return reason != null && reason.startsWith(UNDOCK_REASON_PREFIX);
    }

    /** The line the undocked player sees, for the reason the host gave. */
    public static String undockLine(String reason, String partnerName, String stationName) {
        String who = partnerName == null || partnerName.isEmpty() ? "The other player" : partnerName;
        String where = stationName == null || stationName.isEmpty() ? "the station" : stationName;
        if (reason != null && reason.equals(UNDOCK_REASON_PREFIX + CAUSE_FIGHT)) {
            return who + " started a fight at " + where + "; you were undocked.";
        }
        return where + " is no longer open to both of you; you were undocked.";
    }

    private static boolean holdsAnything(List<CoopInteractionClaim> claims, String playerId) {
        for (CoopInteractionClaim claim : claims) {
            if (claim.playerId().equals(playerId)) {
                return true;
            }
        }
        return false;
    }

    private static String firstArrival(Map<String, CoopInteractionClaim> players) {
        CoopInteractionClaim first = null;
        for (CoopInteractionClaim claim : players.values()) {
            if (first == null || claim.hostSeq() < first.hostSeq()) {
                first = claim;
            }
        }
        return first == null ? null : first.playerId();
    }
}
