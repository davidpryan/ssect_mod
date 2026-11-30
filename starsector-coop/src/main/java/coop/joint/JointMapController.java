package coop.joint;

import coop.ui.CoopDialogController;
import coop.ui.CoopLinkScreens;
import coop.util.CoopLog;

import java.util.function.LongSupplier;

/**
 * The campaign pump's handle on the partner's tactical map: three calls (join, tick, and the
 * controller for the agent bridge) so the pump's diff stays small. {@link JointMapOffer} decides,
 * {@link JointMapDialog} draws, and a {@link CoopDialogController} of kind {@code "jointmap"} owns the
 * exclusive dialog slot, as every other coop dialog does.
 *
 * <p>It ranks below every other coop dialog: the pump passes {@code otherDialogWanted} as "any other
 * coop dialog is requested", and the map closes for it and comes back when the slot is free.
 */
public final class JointMapController {

    public static final String KIND = "jointmap";

    private final CoopDialogController dialogs;
    private final JointMapOffer offer = new JointMapOffer();
    private final LongSupplier clock;
    private String pilotName = "";
    private JointMapDialog current;
    /** Issue #116: false while the link to the fighting machine is down; the map stays shut. */
    private boolean linkLive = true;
    private final CoopLinkScreens.Screen linkScreen = this::onLinkChanged;

    public JointMapController(LongSupplier clock) {
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.dialogs = new CoopDialogController(KIND, this.clock);
    }

    /** Owner side of {@code ALLY_BATTLE_JOIN}: this player's fleet is in the other player's battle. */
    public void onPartnerBattleJoined(String pilot) {
        try {
            boolean on = JointHooks.settings().enabled();
            pilotName = pilot == null ? "" : pilot;
            offer.onPartnerBattleJoined(on, clock.getAsLong());
            if (on) {
                CoopLog.info(JointMapController.class, "Coop joint map will be offered for this battle");
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JointMapController.class, "Coop joint map could not register the battle", ex);
        }
    }

    /**
     * One campaign frame, after the other coop dialog controllers.
     *
     * @param battleRunning     the other player's battle is running ({@code isRemoteBattleActive})
     * @param otherDialogWanted any other coop dialog is requested
     */
    public void tick(boolean battleRunning, boolean otherDialogWanted) {
        try {
            // Issue #116: a dead link closes the map like a higher coop dialog does, so it comes back
            // on a resume (a pump close is not the player's close).
            JointMapOffer.Action action = offer.tick(battleRunning, otherDialogWanted || !linkLive, dialogs.isRequested(),
                    clock.getAsLong());
            switch (action) {
                case REQUEST -> {
                    current = new JointMapDialog(pilotName, JointHooks.settings().mode(), this::closedByPlayer, clock);
                    dialogs.request(current);
                }
                case CLOSE -> {
                    dialogs.close();
                    current = null;
                }
                default -> {
                    // nothing to change
                }
            }
            dialogs.tick();
            if (current != null) {
                current.tickWatch();
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JointMapController.class, "Coop joint map tick failed", ex);
        }
    }

    /** Issue #116: what the pump registers with {@link CoopLinkScreens}. */
    public CoopLinkScreens.Screen linkScreen() {
        return linkScreen;
    }

    /** Link edge: a drop closes the map and its views and keeps them shut until the link is back. */
    String onLinkChanged(CoopLinkScreens.Change change) {
        if (change.to() == CoopLinkScreens.State.LIVE) {
            linkLive = true;
            return "";
        }
        linkLive = false;
        if (!dialogs.isRequested()) {
            return "";
        }
        dialogs.close();
        current = null;
        CoopLog.info(JointMapController.class, "Coop joint map closed: the link to the fighting machine is "
                + change.to());
        return "closed the battle map";
    }

    /** Takes the map down, e.g. when the session ends. */
    public void close() {
        dialogs.close();
        current = null;
    }

    public boolean isRequested() {
        return dialogs.isRequested();
    }

    /** For the agent bridge's {@code screen} verb. */
    public CoopDialogController dialogs() {
        return dialogs;
    }

    private void closedByPlayer() {
        offer.onClosedByPlayer();
        dialogs.close();
        current = null;
        CoopLog.info(JointMapController.class, "Coop joint map closed by the player for this battle");
    }
}
