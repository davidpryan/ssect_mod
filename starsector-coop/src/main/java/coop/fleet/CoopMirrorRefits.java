package coop.fleet;

import coop.campaign.CoopDelimited;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Archon track: the partner's real loadouts on their mirror ships, so the fleet that fights beside
 * you in a joint battle flies the weapons, wings and hullmods its owner fitted, not the stock variant
 * the fleet stream names (see the runtime-limitations entry "Mirrors of inflated fleets").
 *
 * <p>Each player sends {@code FLEET_REFIT}: every ship of their own fleet as one
 * {@code CoopShipDetail} line keyed by fleet member id. It goes out when the set changes and again
 * every {@link #RESEND_MILLIS}, only while that player's Fight Alongside toggle is on (the only time
 * their mirror can fight). The receiver keeps the latest set and applies it to mirror members as
 * they are built and when a new set lands.
 *
 * <p>The body also names the sender's flagship, on a first line {@value #FLAGSHIP_LINE}{@code |<member
 * id>}: the fleet stream does not say which ship is the flagship, and the fighting machine needs it
 * to tag the ship Cooperative Combat's "auto-pilot my flagship" hands over. A receiver from before
 * this line reads it as a refit for a member called {@value #FLAGSHIP_LINE}, which no ship has, so it
 * is ignored there.
 *
 * <p>Pure: the codec and the send decision. The engine halves live in the pump and the mirror.
 */
public final class CoopMirrorRefits {

    /** A full resend even with no change, so a lost or pre-join copy heals. */
    public static final long RESEND_MILLIS = 60_000L;
    /** How often the sender looks at its own fleet. */
    public static final long CHECK_MILLIS = 5_000L;

    private String lastSentBody;
    private long lastSentAt = Long.MIN_VALUE / 2;
    private long lastCheckAt = Long.MIN_VALUE / 2;
    private String sessionId;

    /** Whether the sender should look at its fleet now. */
    public boolean dueForCheck(long now) {
        if (now - lastCheckAt < CHECK_MILLIS) {
            return false;
        }
        lastCheckAt = now;
        return true;
    }

    /** Marker key of the line naming the sender's flagship; never a fleet member id. */
    public static final String FLAGSHIP_LINE = "@flagship";

    /** The body to send now, or null when nothing changed and no resend is due. */
    public String bodyToSend(Map<String, String> detailsByMemberId, long now) {
        return bodyToSend(detailsByMemberId, null, now);
    }

    /** {@link #bodyToSend(Map, long)} that also names the sender's flagship (null for none). */
    public String bodyToSend(Map<String, String> detailsByMemberId, String flagshipMemberId, long now) {
        String body = encode(detailsByMemberId, flagshipMemberId);
        if (body.equals(lastSentBody) && now - lastSentAt < RESEND_MILLIS) {
            return null;
        }
        lastSentBody = body;
        lastSentAt = now;
        return body;
    }

    /**
     * Tells the broadcast which session is live. A different id than last time forgets what was
     * sent, so the next check sends the whole set: the partner of a new session holds none of it.
     * (A resume keeps its id; the pump calls {@link #reset} on that edge.)
     *
     * @return true when the id changed and the broadcast was reset
     */
    public boolean noteSession(String sessionId) {
        if (java.util.Objects.equals(this.sessionId, sessionId)) {
            return false;
        }
        this.sessionId = sessionId;
        reset();
        return true;
    }

    /** Forget what was sent, so the next check sends (a new session, a resume, or the toggle came back on). */
    public void reset() {
        lastSentBody = null;
        lastSentAt = Long.MIN_VALUE / 2;
        lastCheckAt = Long.MIN_VALUE / 2;
    }

    public static String encode(Map<String, String> detailsByMemberId) {
        return encode(detailsByMemberId, null);
    }

    /** Every loadout, after a first line naming the flagship when there is one. */
    public static String encode(Map<String, String> detailsByMemberId, String flagshipMemberId) {
        StringBuilder out = new StringBuilder();
        if (flagshipMemberId != null && !flagshipMemberId.isEmpty() && !FLAGSHIP_LINE.equals(flagshipMemberId)) {
            out.append(CoopDelimited.field(FLAGSHIP_LINE)).append('|').append(CoopDelimited.field(flagshipMemberId));
        }
        for (Map.Entry<String, String> e : detailsByMemberId.entrySet()) {
            if (e.getKey() == null || e.getKey().isEmpty() || e.getValue() == null || FLAGSHIP_LINE.equals(e.getKey())) {
                continue;
            }
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(CoopDelimited.field(e.getKey())).append('|').append(CoopDelimited.field(e.getValue()));
        }
        return out.toString();
    }

    public static Map<String, String> decode(String body) {
        Objects.requireNonNull(body, "body");
        if (body.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (String line : body.split("\n", -1)) {
            List<String> f = CoopDelimited.split(line);
            if (f.size() != 2 || f.get(0).isEmpty()) {
                throw new IllegalArgumentException("malformed refit line");
            }
            if (FLAGSHIP_LINE.equals(f.get(0))) {
                continue;
            }
            out.put(f.get(0), f.get(1));
        }
        return out;
    }

    /** The sender's flagship member id from a body, or null when it names none. */
    public static String flagshipOf(String body) {
        if (body == null || body.isEmpty()) {
            return null;
        }
        for (String line : body.split("\n", -1)) {
            List<String> f = CoopDelimited.split(line);
            if (f.size() == 2 && FLAGSHIP_LINE.equals(f.get(0))) {
                return f.get(1).isEmpty() ? null : f.get(1);
            }
        }
        return null;
    }
}
