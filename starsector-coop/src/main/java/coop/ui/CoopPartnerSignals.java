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
 */
public record CoopPartnerSignals(CoopConnectionRole role,
                                 boolean live,
                                 String partnerName,
                                 String interaction,
                                 String pauseHolder) {

    public CoopPartnerSignals {
        role = role == null ? CoopConnectionRole.NONE : role;
        partnerName = partnerName == null ? "" : partnerName;
        interaction = interaction == null ? "" : interaction;
        pauseHolder = pauseHolder == null ? "" : pauseHolder;
    }

    /** No session: the helpers show nothing. */
    public static CoopPartnerSignals none() {
        return new CoopPartnerSignals(CoopConnectionRole.NONE, false, "", "", "");
    }
}
