package coop.ui;

import coop.net.CoopConnectionRole;

/**
 * The partner facts only the pump holds, handed to {@link CoopPartnerWatch} in one read so the watch
 * never reaches into the net service itself.
 *
 * @param role          this client's role
 * @param live          the session reads {@code session active}
 * @param partnerName   the partner's display name, or ""
 * @param interaction   the name of what the partner has a dialog open with (from the interaction
 *                      gate), or ""
 * @param pauseHolder   who holds the shared pause, as the HUD words it for this role, or ""
 * @param interactionId the gate's claim id behind {@code interaction} (an entity key, or a
 *                      {@code coop:shop:}, {@code coop:comm:} or colony-management id), or ""
 */
public record CoopPartnerSignals(CoopConnectionRole role,
                                 boolean live,
                                 String partnerName,
                                 String interaction,
                                 String pauseHolder,
                                 String interactionId) {

    public CoopPartnerSignals {
        role = role == null ? CoopConnectionRole.NONE : role;
        partnerName = partnerName == null ? "" : partnerName;
        interaction = interaction == null ? "" : interaction;
        pauseHolder = pauseHolder == null ? "" : pauseHolder;
        interactionId = interactionId == null ? "" : interactionId;
    }

    /** Signals without the claim id: every interaction reads as a plain dialog. */
    public CoopPartnerSignals(CoopConnectionRole role, boolean live, String partnerName, String interaction,
                              String pauseHolder) {
        this(role, live, partnerName, interaction, pauseHolder, "");
    }

    /** No session: the helpers show nothing. */
    public static CoopPartnerSignals none() {
        return new CoopPartnerSignals(CoopConnectionRole.NONE, false, "", "", "");
    }
}
