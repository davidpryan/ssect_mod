package coop.joint;

import coop.campaign.CoopDelimited;

import java.util.List;
import java.util.Locale;

/**
 * A campaign-map request from one player to the other about the receiver's fleet: follow me, come
 * here, go there, hold. Each player's own client always drives that player's fleet, so the request
 * is carried out (or refused) by the receiver's client, under the receiver's
 * {@link JointSteeringConsent}.
 *
 * <pre>
 * JF1|seq|type|locationId|x|y|entityId|note
 * JR1|seq|outcome|reason
 * </pre>
 *
 * @param locationId star system id, or "hyperspace" (as {@code LocationAPI.getId()})
 * @param entityId   for GO_TO_ENTITY and INTERCEPT: the target entity id on the receiver's side
 *                   (for an NPC fleet, the coop fleet id the main mod maps to the local mirror)
 */
public record JointFleetRequest(long seq, Type type, String locationId, float x, float y, String entityId,
                                String note) {

    public enum Type {
        /** Keep station on the requester's fleet until stopped. */
        FOLLOW_ME,
        /** Stop following. Always honoured, whatever the consent. */
        STOP_FOLLOWING,
        /** One trip to where the requester is now. */
        RALLY_TO_ME,
        /** One trip to a point in a location. */
        MOVE_TO,
        /** Lay in a course for an entity, across systems if need be ({@code SectorAPI.layInCourseFor}). */
        GO_TO_ENTITY,
        /** Move to intercept a fleet. */
        INTERCEPT,
        /** Stop where you are. Always honoured, whatever the consent. */
        HOLD;

        /** Requests that only ever make the receiver do less. */
        public boolean alwaysSafe() {
            return this == STOP_FOLLOWING || this == HOLD;
        }
    }

    public enum Outcome {
        APPLIED, ASKING, DEFERRED, REFUSED, DONE, CANCELLED
    }

    public record Reply(long seq, Outcome outcome, String reason) {
        public Reply {
            outcome = outcome == null ? Outcome.REFUSED : outcome;
            reason = reason == null ? "" : reason;
        }
    }

    public static final String TAG = "JF1";
    public static final String REPLY_TAG = "JR1";

    public JointFleetRequest {
        locationId = locationId == null ? "" : locationId;
        entityId = entityId == null ? "" : entityId;
        note = note == null ? "" : note;
        x = Float.isFinite(x) ? x : 0f;
        y = Float.isFinite(y) ? y : 0f;
    }

    public String encode() {
        return TAG + "|" + seq + "|" + type.name() + "|" + CoopDelimited.field(locationId) + "|"
                + JointOrderCodec.number(x) + "|" + JointOrderCodec.number(y) + "|" + CoopDelimited.field(entityId)
                + "|" + CoopDelimited.field(note);
    }

    public static JointFleetRequest decode(String line) {
        if (line == null || !line.startsWith(TAG + "|")) {
            return null;
        }
        try {
            List<String> f = CoopDelimited.split(line);
            if (f.size() < 8) {
                return null;
            }
            return new JointFleetRequest(Long.parseLong(f.get(1)), Type.valueOf(f.get(2).toUpperCase(Locale.ROOT)),
                    f.get(3), Float.parseFloat(f.get(4)), Float.parseFloat(f.get(5)), f.get(6), f.get(7));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    public static String encodeReply(Reply reply) {
        return REPLY_TAG + "|" + reply.seq() + "|" + reply.outcome().name() + "|" + CoopDelimited.field(reply.reason());
    }

    public static Reply decodeReply(String line) {
        if (line == null || !line.startsWith(REPLY_TAG + "|")) {
            return null;
        }
        try {
            List<String> f = CoopDelimited.split(line);
            if (f.size() < 4) {
                return null;
            }
            return new Reply(Long.parseLong(f.get(1)), Outcome.valueOf(f.get(2)), f.get(3));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** What the receiver sees when asked. */
    public String describe(String partnerName) {
        String who = partnerName == null || partnerName.isBlank() ? "Your partner" : partnerName.trim();
        return switch (type) {
            case FOLLOW_ME -> who + " asks you to follow their fleet.";
            case STOP_FOLLOWING -> who + " asks you to stop following.";
            case RALLY_TO_ME -> who + " asks you to come to them.";
            case MOVE_TO -> who + " asks you to move to a marked point.";
            case GO_TO_ENTITY -> who + " asks you to head for " + (note.isEmpty() ? "a destination" : note) + ".";
            case INTERCEPT -> who + " asks you to intercept " + (note.isEmpty() ? "a fleet" : note) + ".";
            case HOLD -> who + " asks you to hold position.";
        };
    }
}
