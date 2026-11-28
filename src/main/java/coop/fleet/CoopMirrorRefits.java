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

    /** Whether the sender should look at its fleet now. */
    public boolean dueForCheck(long now) {
        if (now - lastCheckAt < CHECK_MILLIS) {
            return false;
        }
        lastCheckAt = now;
        return true;
    }

    /** The body to send now, or null when nothing changed and no resend is due. */
    public String bodyToSend(Map<String, String> detailsByMemberId, long now) {
        String body = encode(detailsByMemberId);
        if (body.equals(lastSentBody) && now - lastSentAt < RESEND_MILLIS) {
            return null;
        }
        lastSentBody = body;
        lastSentAt = now;
        return body;
    }

    /** Forget what was sent, so the next check sends (a new session, or the toggle came back on). */
    public void reset() {
        lastSentBody = null;
        lastSentAt = Long.MIN_VALUE / 2;
        lastCheckAt = Long.MIN_VALUE / 2;
    }

    public static String encode(Map<String, String> detailsByMemberId) {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> e : detailsByMemberId.entrySet()) {
            if (e.getKey() == null || e.getKey().isEmpty() || e.getValue() == null) {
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
            out.put(f.get(0), f.get(1));
        }
        return out;
    }
}
