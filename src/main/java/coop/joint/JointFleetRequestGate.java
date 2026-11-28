package coop.joint;

/**
 * Decides what the receiving client does with a {@link JointFleetRequest}. Pure.
 *
 * <p>Stop and hold always apply. Nothing moves a fleet that is in a dialog, a battle or a jump:
 * those requests wait ({@code DEFERRED}) and are decided again when the fleet is free. Otherwise
 * the receiver's consent decides.
 */
public final class JointFleetRequestGate {

    /**
     * @param busy         an interaction dialog or battle owns the fleet, or a jump is under way
     * @param sameLocation the requester's fleet is in the receiver's current location
     */
    public record Situation(boolean busy, boolean sameLocation) {
    }

    public record Decision(JointFleetRequest.Outcome outcome, String reason) {
    }

    private JointFleetRequestGate() {
    }

    public static Decision decide(JointFleetRequest request, JointSteeringConsent consent, Situation situation) {
        if (request == null || request.type() == null) {
            return new Decision(JointFleetRequest.Outcome.REFUSED, "unreadable request");
        }
        JointSteeringConsent c = consent == null ? JointSteeringConsent.ASK : consent;
        Situation s = situation == null ? new Situation(false, true) : situation;
        if (request.type().alwaysSafe()) {
            return new Decision(JointFleetRequest.Outcome.APPLIED, "");
        }
        if (c == JointSteeringConsent.NEVER) {
            return new Decision(JointFleetRequest.Outcome.REFUSED, "your partner does not take steering requests");
        }
        if (request.type() == JointFleetRequest.Type.MOVE_TO && !s.sameLocation()
                && !request.locationId().isEmpty()) {
            // A bare point in another system has no route; the requester should send GO_TO_ENTITY.
            return new Decision(JointFleetRequest.Outcome.REFUSED, "that point is in another system");
        }
        if (s.busy()) {
            return new Decision(JointFleetRequest.Outcome.DEFERRED, "busy");
        }
        return c == JointSteeringConsent.ALWAYS
                ? new Decision(JointFleetRequest.Outcome.APPLIED, "")
                : new Decision(JointFleetRequest.Outcome.ASKING, "");
    }
}
