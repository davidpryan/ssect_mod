package coop.joint;

import coop.combat.CoopBattleStatus;
import coop.ui.CoopDialogController;
import coop.ui.CoopLinkScreens;
import coop.util.CoopLog;

import java.util.List;
import java.util.function.LongSupplier;

/**
 * The campaign pump's handle on "join this battle" for the player who is not fighting: one tick
 * call and the controller for the agent bridge. {@link JoinBattleOffer} decides when, this class
 * reads the newest status of the other player's battle and sends the picks, and
 * {@link JoinBattleDialog} draws. A {@link CoopDialogController} of kind {@value #KIND} owns the
 * dialog slot, ranked below every other coop dialog and above the tactical map.
 *
 * <p>Nothing here touches the clock: both campaigns are already held by the shared combat pause
 * while either player fights ({@code CoopSharedPauseCoordinator}'s {@code eitherInCombat}), and an
 * open dialog pauses this machine's campaign by itself.
 */
public final class JoinBattleController {

    public static final String KIND = "joinbattle";

    private final CoopDialogController dialogs;
    private final JoinBattleOffer offer = new JoinBattleOffer();
    private final LongSupplier clock;

    private String battleId = "";
    private CoopBattleStatus status;
    private String body;
    private JoinBattleWire.View view = JoinBattleWire.decodeView("");
    private long seq;
    private String flownId = "";
    private String flownName = "";
    private String lostShipName = "";
    /** Issue #6: the ship in {@link #lostShipName} retreated off the map rather than being lost. */
    private boolean lostShipRetreated;
    /** The release request still on its way, -1 when none: until it lands the old ship is not tracked. */
    private long releaseSeq = -1L;
    private String loggedUnavailable = "";
    /** Issue #47: the reasons this player has been told in the feed already, so repeat battles stay quiet. */
    private final java.util.Set<String> noticed = new java.util.HashSet<>();
    private java.util.function.Consumer<String> notifier = text -> coop.ui.CoopFeed.post(text, null);
    private JoinBattleDialog current;
    /** Issue #116: false while the link to the fighting machine is down; the prompt stays shut. */
    private boolean linkLive = true;
    private final CoopLinkScreens.Screen linkScreen = this::onLinkChanged;

    public JoinBattleController(LongSupplier clock) {
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.dialogs = new CoopDialogController(KIND, this.clock);
    }

    /**
     * One campaign frame, after the other coop dialog controllers and before the tactical map.
     *
     * @param remoteBattleId    the other player's running battle, "" when none
     * @param remoteStatus      its newest snapshot, or null
     * @param remoteBody        that snapshot's body as it arrived, join lines included
     * @param otherDialogWanted any higher coop dialog is requested
     */
    public void tick(String remoteBattleId, CoopBattleStatus remoteStatus, String remoteBody, boolean otherDialogWanted) {
        try {
            String id = remoteBattleId == null ? "" : remoteBattleId;
            if (!id.equals(battleId)) {
                battleId = id;
                flownId = "";
                flownName = "";
                lostShipName = "";
                releaseSeq = -1L;
                body = null;
                view = JoinBattleWire.decodeView("");
            }
            if (remoteBody != body) {
                body = remoteBody;
                view = JoinBattleWire.decodeView(remoteBody);
            }
            status = remoteStatus;
            boolean shipLost = trackFlownShip();
            // Issue #116: with the link down the prompt closes and stays shut, the way it yields to a
            // higher coop dialog, and comes back by itself on a resume (a pump close is not "Not this
            // battle", so the offer is still wanted).
            JoinBattleOffer.Action action = offer.tick(id, view.info(), enabled(), otherDialogWanted || !linkLive,
                    dialogs.isRequested(), shipLost, clock.getAsLong());
            if (offer.unavailable() && !id.isEmpty() && !loggedUnavailable.equals(id)) {
                loggedUnavailable = id;
                JoinBattleWire.Info info = view.info();
                CoopLog.info(JoinBattleController.class, "Coop join: no join prompt for battle " + id + ": "
                        + (!enabled() ? "turned off (" + JoinBattleOffer.KEY_ENABLED + ")"
                        : info == null ? "the fighting machine sent no join line"
                        : JoinBattleWire.ccRefusal(info.state(), fighterName())));
            }
            maybeNotifyUnavailable(id);
            switch (action) {
                case REQUEST -> {
                    current = new JoinBattleDialog(this, clock);
                    dialogs.request(current);
                    CoopLog.info(JoinBattleController.class, "Coop join: offering battle " + id + " ("
                            + choices().size() + " ship(s) to pick from)");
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
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JoinBattleController.class, "Coop join tick failed", ex);
        }
    }

    /**
     * Issue #47: the waiting player hears once, in the feed, why they cannot take a ship in the
     * partner's battle. Only for a reason the fighting machine reported (not a missing line), never
     * when this player turned the prompt off, and once per reason for the life of the game.
     */
    private void maybeNotifyUnavailable(String id) {
        JoinBattleWire.Info info = view.info();
        if (id.isEmpty() || !offer.unavailable() || info == null || !enabled()) {
            return;
        }
        String text = unavailableNotice(info.state(), fighterName());
        if (text.isEmpty() || !noticed.add(text)) {
            return;
        }
        try {
            notifier.accept(text);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JoinBattleController.class, "Coop join: could not post the no-join notice", ex);
        }
    }

    /** "Coop: you can't fly a ship in Sam's battle: Sam's Cooperative Combat has no player 2 keys set." */
    static String unavailableNotice(JoinBattleWire.CcState state, String fighterName) {
        String why = JoinBattleWire.ccRefusal(state, fighterName);
        if (why.isEmpty()) {
            return "";
        }
        String fighter = fighterName == null || fighterName.isBlank() ? "your partner" : fighterName.trim();
        String whose = fighter.equals("Your partner") || fighter.equals("your partner") ? "your partner's" : fighter + "'s";
        return "Coop: you can't fly a ship in " + whose + " battle: " + why + ".";
    }

    /** For tests: where the no-join notice goes instead of the campaign feed. */
    void setNotifier(java.util.function.Consumer<String> notifier) {
        this.notifier = notifier == null ? text -> { } : notifier;
    }

    /** True when the ship this player flew is gone and they fly nothing now (consumed once). */
    private boolean trackFlownShip() {
        if (releaseSeq > 0L) {
            JoinBattleWire.Result r = view.result();
            if (r == null || r.seq() < releaseSeq || r.state() == JoinBattleWire.ResultState.WORKING) {
                return false;
            }
            releaseSeq = -1L;
            flownId = "";
            flownName = "";
        }
        String now = JoinBattleChoices.flyingId(view);
        if (!now.isEmpty()) {
            flownId = now;
            flownName = JoinBattleChoices.flying(status, view);
            return false;
        }
        if (flownId.isEmpty() || status == null || alive(status, flownId)) {
            return false;
        }
        lostShipName = flownName;
        lostShipRetreated = retreated(status, flownId);
        flownId = "";
        flownName = "";
        CoopLog.info(JoinBattleController.class, "Coop join: the ship this player flew (" + lostShipName
                + ") " + (lostShipRetreated ? "retreated" : "is lost") + "; offering the list again");
        return true;
    }

    private static boolean alive(CoopBattleStatus status, String shipId) {
        for (CoopBattleStatus.ShipRecord ship : status.ships()) {
            if (ship.shipId().equals(shipId)) {
                return ship.state() == CoopBattleStatus.ShipState.ALIVE;
            }
        }
        return false;
    }

    private static boolean retreated(CoopBattleStatus status, String shipId) {
        for (CoopBattleStatus.ShipRecord ship : status.ships()) {
            if (ship.shipId().equals(shipId)) {
                return ship.state() == CoopBattleStatus.ShipState.RETREATED;
            }
        }
        return false;
    }

    private static boolean enabled() {
        try {
            return JointCommandSettings.parseBool(JointHooks.rawSettings().get(JoinBattleOffer.KEY_ENABLED), true);
        } catch (RuntimeException ex) {
            return true;
        }
    }

    /** Issue #116: what the pump registers with {@link CoopLinkScreens}. */
    public CoopLinkScreens.Screen linkScreen() {
        return linkScreen;
    }

    /**
     * Link edge: a drop closes the prompt (the battle view and the stream with it, which lets go of
     * the ship: it sits idle, never AI-flown) and keeps it shut until the link is back.
     */
    String onLinkChanged(CoopLinkScreens.Change change) {
        if (change.to() == CoopLinkScreens.State.LIVE) {
            linkLive = true;
            return "";
        }
        linkLive = false;
        if (!dialogs.isRequested()) {
            return "";
        }
        JoinBattleDialog open = current;
        boolean flying = open != null && open.flyingOrViewing();
        dialogs.close();
        current = null;
        CoopLog.info(JoinBattleController.class, "Coop join: prompt closed for battle " + battleId
                + ", the link to the fighting machine is " + change.to());
        return flying ? "closed the battle view (your ship holds still until you are back)"
                : "closed the join-battle list";
    }

    /** Takes the prompt down, e.g. when the session ends. */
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

    // ---- what the dialog reads and does --------------------------------------------------------------

    String fighterName() {
        String name = JointHooks.partnerName();
        return name == null || name.isBlank() ? "Your partner" : name.trim();
    }

    List<JoinBattleChoices.Choice> choices() {
        return JoinBattleChoices.build(status, view);
    }

    String flying() {
        return JoinBattleChoices.flying(status, view);
    }

    String keys() {
        JoinBattleWire.Info info = view.info();
        return info == null ? "" : info.keys();
    }

    boolean ownFleetPresent() {
        return JoinBattleChoices.ownFleetPresent(view);
    }

    JoinBattleWire.Result result() {
        return view.result();
    }

    /** The name of the ship that was lost, once; "" when none. */
    String takeLostShipName() {
        String name = lostShipName;
        lostShipName = "";
        return name;
    }

    /** Issue #6: whether the ship {@link #takeLostShipName} last named retreated rather than was lost. */
    boolean lostShipRetreated() {
        return lostShipRetreated;
    }

    /** Asks the fighting machine for this ship; returns the request number to wait for. */
    long pick(JoinBattleChoices.Choice choice) {
        return send(choice.kind(), choice.id(), choice.name());
    }

    /** Asks the fighting machine to give the ship this player flies back to the AI. */
    long release() {
        // Letting go is not losing the ship: no "pick another" prompt if the AI later loses it.
        releaseSeq = send(JoinBattleWire.Kind.RELEASE, "", flying());
        return releaseSeq;
    }

    private long send(JoinBattleWire.Kind kind, String id, String name) {
        long next = ++seq;
        JointHooks.send(JointWire.JOINT_ORDER,
                JoinBattleWire.encodeRequest(new JoinBattleWire.Request(battleId, next, kind, id)));
        CoopLog.info(JoinBattleController.class, "Coop join: asked for " + kind + " " + name + " (request " + next
                + ", battle " + battleId + ")");
        return next;
    }

    void closedByPlayer() {
        offer.onClosedByPlayer();
        dialogs.close();
        current = null;
        CoopLog.info(JoinBattleController.class, "Coop join: prompt put away for battle " + battleId);
    }

    /** For tests. */
    JoinBattleOffer offer() {
        return offer;
    }

    String battleId() {
        return battleId;
    }
}
