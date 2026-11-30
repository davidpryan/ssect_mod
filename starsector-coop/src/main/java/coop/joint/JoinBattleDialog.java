package coop.joint;

import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.InteractionDialogPlugin;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.combat.EngagementResultAPI;
import coop.ui.CoopDismissableDialog;
import coop.util.CoopLog;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * "Join this battle" on the screen of the player who is not fighting: the ships of the other
 * player's battle they may fly, a way to decline, and once they fly one, what to do next. The pick
 * goes to the fighting machine, which hands the ship to Cooperative Combat player 2 there; the
 * player then flies it from their own game with "Watch and fly" (the battle stream, a live picture of
 * the fighter's screen with their own keys and mouse, {@link JointStreamWindow}), or on the fighter's
 * screen over Parsec or Steam Remote Play, or at the same keyboard.
 *
 * <p>Three pages: the list ({@link Page#PICK}), waiting for the answer ({@link Page#ASKING}), and
 * flying ({@link Page#FLYING}). The list redraws as the battle changes, at most every
 * {@link #REDRAW_SECONDS}. Driven by {@link JoinBattleController}; the controller takes it down
 * when the battle ends.
 *
 * <p>While flying, {@link #TEXT_VIEW} opens the battle view ({@link JointBattleViewWindow}): the
 * battle drawn on this screen from the fighting machine's stream, flown with this player's own
 * keyboard and mouse, instead of over Parsec.
 */
public final class JoinBattleDialog implements InteractionDialogPlugin, CoopDismissableDialog {

    enum Page { PICK, ASKING, FLYING }

    static final String TEXT_MORE = "More ships";
    static final String TEXT_DECLINE = "Not this battle";
    static final String TEXT_CLOSE = "Close";
    static final String TEXT_ANOTHER = "Pick another ship";
    static final String TEXT_RELEASE = "Stop flying (the AI takes the ship back)";
    static final String TEXT_BACK_TO_LIST = "Back to the list";
    static final String TEXT_VIEW = "Fly it from here (battle view)";
    /** The battle view's line while the player flies nothing (the ship was lost or let go). */
    static final String VIEW_NO_SHIP = "You fly no ship now. Esc goes back to the list to pick one.";

    /** The battle view's line once the ship this player flew is lost. */
    static String viewLostLine(String shipName) {
        return viewLostLine(shipName, false);
    }

    /** Issue #6: the same line for a ship that retreated off the map. */
    static String viewLostLine(String shipName, boolean retreated) {
        return shipName + (retreated ? " retreated" : " was lost") + ". Esc goes back to the list to pick another ship.";
    }

    /** The list page's note once the ship this player flew is gone. */
    static String lostNote(String shipName, boolean retreated) {
        return shipName + (retreated ? " retreated" : " was lost") + ". Pick another ship to keep fighting.";
    }
    static final String TEXT_STREAM = "Watch and fly";
    static final float REDRAW_SECONDS = 1.5f;
    private static final float POLL_SECONDS = 0.25f;
    /** How long the ASKING page waits before it gives up on an answer. */
    static final long GIVE_UP_MILLIS = JoinBattleWire.ANSWER_TIMEOUT_MILLIS + 5_000L;

    private static final Object OPTION_MORE = new Object();
    private static final Object OPTION_DECLINE = new Object();
    private static final Object OPTION_CLOSE = new Object();
    private static final Object OPTION_ANOTHER = new Object();
    private static final Object OPTION_RELEASE = new Object();
    private static final Object OPTION_BACK_TO_LIST = new Object();
    private static final Object OPTION_BACK_TO_SHIP = new Object();
    private static final Object OPTION_VIEW = new Object();
    private static final Object OPTION_STREAM = new Object();

    private final JoinBattleController model;
    private final LongSupplier clock;
    private final Map<Object, JoinBattleChoices.Choice> shown = new HashMap<>();
    private final JointBattleViewWindow view = new JointBattleViewWindow("join battle dialog");
    /** What is on screen, by text, for the agent bridge's press verb (archon-coop/test-bot). */
    private final coop.ui.CoopBridgeOptions bridgeOptions = new coop.ui.CoopBridgeOptions();

    private InteractionDialogAPI dialog;
    private Page page = Page.PICK;
    private int listPage;
    private long askedSeq = -1L;
    private long askedAt;
    private String askedName = "";
    private String note = "";
    private String drawnDigest = "";
    private String drawnFlying = "";
    private float pollIn;
    private float redrawIn;
    private boolean introShown;
    private boolean closed;
    private boolean warned;
    /** The battle stream window, made on the first "Watch and fly"; null before that or if it failed. */
    private JointStreamWindow stream;
    private boolean streamFailed;

    JoinBattleDialog(JoinBattleController model, LongSupplier clock) {
        this.model = model;
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    @Override
    public String bridgeTitle() {
        return "Join battle (" + page.name().toLowerCase(java.util.Locale.ROOT) + ")"
                + (view.isOpen() ? " (battle view open)" : stream != null && stream.isShowing() ? " (stream)" : "");
    }

    @Override
    public List<String> bridgeOptions() {
        return bridgeOptions.texts();
    }

    @Override
    public boolean bridgePress(String text) {
        coop.ui.CoopBridgeOptions.Entry entry = bridgeOptions.find(text);
        if (entry == null || closed) {
            return false;
        }
        optionSelected(entry.text(), entry.data());
        return true;
    }

    /** {@code options.addOption}, recorded for the bridge. */
    private void addOption(OptionPanelAPI options, String text, Object data) {
        options.addOption(text, data);
        bridgeOptions.add(text, data);
    }

    @Override
    public void init(InteractionDialogAPI dialog) {
        this.dialog = dialog;
        try {
            dialog.hideVisualPanel();
        } catch (Throwable ignored) {
            // cosmetic
        }
        page = model.flying().isEmpty() ? Page.PICK : Page.FLYING;
        String lost = model.takeLostShipName();
        if (!lost.isEmpty()) {
            note = lostNote(lost, model.lostShipRetreated());
        }
        render();
    }

    @Override
    public void optionSelected(String optionText, Object optionData) {
        JoinBattleChoices.Choice choice = shown.get(optionData);
        if (choice != null) {
            if (!choice.enabled()) {
                return;
            }
            askedSeq = model.pick(choice);
            askedAt = clock.getAsLong();
            askedName = choice.name();
            page = Page.ASKING;
            render();
            return;
        }
        if (optionData == OPTION_MORE) {
            listPage++;
            if (listPage >= JoinBattleChoices.pages(model.choices())) {
                listPage = 0;
            }
        } else if (optionData == OPTION_DECLINE || optionData == OPTION_CLOSE) {
            closeByPlayer();
            return;
        } else if (optionData == OPTION_ANOTHER || optionData == OPTION_BACK_TO_LIST) {
            page = Page.PICK;
            note = "";
        } else if (optionData == OPTION_BACK_TO_SHIP) {
            page = Page.FLYING;
            note = "";
        } else if (optionData == OPTION_VIEW) {
            openView();
            return;
        } else if (optionData == OPTION_STREAM) {
            openStream();
            return;
        } else if (optionData == OPTION_RELEASE) {
            askedName = model.flying();
            askedSeq = model.release();
            askedAt = clock.getAsLong();
            page = Page.ASKING;
        }
        render();
    }

    @Override
    public void optionMousedOver(String optionText, Object optionData) {
    }

    @Override
    public void advance(float amount) {
        if (closed || dialog == null) {
            return;
        }
        pollIn -= amount;
        redrawIn -= amount;
        if (pollIn > 0f) {
            return;
        }
        pollIn = POLL_SECONDS;
        try {
            switch (page) {
                case ASKING -> pollAnswer();
                case FLYING -> {
                    String flying = model.flying();
                    if (flying.isEmpty()) {
                        String lost = model.takeLostShipName();
                        boolean retreated = model.lostShipRetreated();
                        note = lost.isEmpty() ? "You are not flying a ship now." : lostNote(lost, retreated);
                        page = Page.PICK;
                        JointBattleViewPanel open = view.isOpen() ? view.panel() : null;
                        if (open != null) {
                            open.setNoShipHint(lost.isEmpty() ? VIEW_NO_SHIP : viewLostLine(lost, retreated));
                        }
                        render();
                    } else if (!flying.equals(drawnFlying)) {
                        render();
                    }
                }
                case PICK -> {
                    if (redrawIn <= 0f && !JoinBattleChoices.digest(model.choices()).equals(drawnDigest)) {
                        render();
                    }
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            warnOnce("could not update", ex);
        }
    }

    private void pollAnswer() {
        JoinBattleWire.Result result = model.result();
        if (result != null && result.seq() == askedSeq) {
            switch (result.state()) {
                case OK -> {
                    page = Page.FLYING;
                    note = "";
                    render();
                    return;
                }
                case RELEASED -> {
                    page = Page.PICK;
                    note = result.text().isEmpty() ? "" : result.text() + ".";
                    render();
                    return;
                }
                case REFUSED -> {
                    page = Page.PICK;
                    note = "You cannot fly " + (askedName.isEmpty() ? "that ship" : askedName) + ": " + result.text() + ".";
                    render();
                    return;
                }
                default -> {
                    // WORKING: still deploying or handing over
                }
            }
        }
        if (clock.getAsLong() - askedAt > GIVE_UP_MILLIS) {
            page = Page.PICK;
            note = "No answer from " + model.fighterName() + "'s game about " + (askedName.isEmpty() ? "that ship" : askedName)
                    + ". Try again, or pick another ship.";
            render();
        }
    }

    private void render() {
        if (dialog == null || closed) {
            return;
        }
        redrawIn = REDRAW_SECONDS;
        shown.clear();
        try {
            TextPanelAPI text = dialog.getTextPanel();
            OptionPanelAPI options = dialog.getOptionPanel();
            text.clear();
            options.clearOptions();
            bridgeOptions.clear();
            switch (page) {
                case PICK -> renderPick(text, options);
                case ASKING -> renderAsking(text, options);
                case FLYING -> renderFlying(text, options);
            }
        } catch (Throwable ex) {
            warnOnce("could not draw itself", ex);
        }
    }

    private void renderPick(TextPanelAPI text, OptionPanelAPI options) {
        String fighter = model.fighterName();
        String flying = model.flying();
        List<JoinBattleChoices.Choice> all = model.choices();
        drawnDigest = JoinBattleChoices.digest(all);
        if (!introShown || flying.isEmpty()) {
            text.addParagraph(fighter + " is in a battle. Join them: pick a ship to fly."
                    + (model.ownFleetPresent() ? " Your fleet is there too, and your ships are at the top of the list." : ""));
            text.addParagraph(howToFly(fighter));
            if (viewOffered()) {
                text.addParagraph(VIEW_INTRO);
            }
            introShown = true;
        }
        if (!note.isEmpty()) {
            text.addParagraph(note);
        }
        if (all.isEmpty()) {
            text.addParagraph("There is no ship you can take right now. The list updates as the battle goes on.");
        }
        int pages = JoinBattleChoices.pages(all);
        if (listPage >= pages) {
            listPage = 0;
        }
        for (JoinBattleChoices.Choice choice : JoinBattleChoices.page(all, listPage)) {
            Object data = new Object();
            shown.put(data, choice);
            addOption(options, choice.label(), data);
            if (!choice.enabled()) {
                options.setEnabled(data, false);
                bridgeOptions.disable(data);
                options.setTooltip(data, "You cannot fly it: " + choice.disabledWhy() + ".");
            }
        }
        if (pages > 1) {
            addOption(options, TEXT_MORE + " (page " + (listPage + 1) + " of " + pages + ")", OPTION_MORE);
        }
        if (streamOffered()) {
            addOption(options, TEXT_STREAM, OPTION_STREAM);
            options.setTooltip(OPTION_STREAM, "A live picture of " + fighter + "'s screen, to look before you pick;"
                    + " Esc comes back here.");
        }
        if (!flying.isEmpty()) {
            addOption(options, "Back to " + flying, OPTION_BACK_TO_SHIP);
            addOption(options, TEXT_CLOSE, OPTION_CLOSE);
            escapeTo(TEXT_CLOSE, OPTION_CLOSE);
        } else {
            addOption(options, TEXT_DECLINE, OPTION_DECLINE);
            escapeTo(TEXT_DECLINE, OPTION_DECLINE);
        }
    }

    private void renderAsking(TextPanelAPI text, OptionPanelAPI options) {
        JoinBattleWire.Result result = model.result();
        String working = result != null && result.seq() == askedSeq && !result.text().isEmpty() ? result.text()
                : "Asking for " + (askedName.isEmpty() ? "the ship" : askedName);
        text.addParagraph(working + " on " + model.fighterName() + "'s game...");
        addOption(options, TEXT_BACK_TO_LIST, OPTION_BACK_TO_LIST);
        escapeTo(TEXT_BACK_TO_LIST, OPTION_BACK_TO_LIST);
    }

    private void renderFlying(TextPanelAPI text, OptionPanelAPI options) {
        String fighter = model.fighterName();
        String flying = model.flying();
        drawnFlying = flying;
        text.addParagraph("You fly " + (flying.isEmpty() ? "a ship" : flying) + " in " + fighter + "'s battle.");
        text.addParagraph(howToFly(fighter));
        boolean viewOffered = viewOffered();
        if (viewOffered) {
            text.addParagraph(VIEW_FLYING);
        }
        text.addParagraph("If the ship is lost, this list comes back so you can pick another.");
        if (!note.isEmpty()) {
            text.addParagraph(note);
        }
        if (viewOffered) {
            addOption(options, TEXT_VIEW, OPTION_VIEW);
        }
        if (streamOffered()) {
            addOption(options, TEXT_STREAM, OPTION_STREAM);
            options.setTooltip(OPTION_STREAM, "A live picture of " + fighter + "'s screen. Fly your ship in it with"
                    + " your own keyboard and mouse; Esc comes back here.");
        }
        addOption(options, TEXT_ANOTHER, OPTION_ANOTHER);
        addOption(options, TEXT_RELEASE, OPTION_RELEASE);
        addOption(options, TEXT_CLOSE, OPTION_CLOSE);
        escapeTo(TEXT_CLOSE, OPTION_CLOSE);
    }

    static final String VIEW_INTRO = "Once you fly a ship, " + TEXT_VIEW + " (beta) is another way to fly"
            + " it from here: the battle drawn on your own screen with your own camera, flown with your keyboard"
            + " and mouse.";
    static final String VIEW_FLYING = TEXT_VIEW + " (beta) draws the battle on your own screen with your own camera:"
            + " W, A, S, D fly, the mouse aims, the left button fires, the right button raises the shield, F is the"
            + " ship system. Esc comes back here.";

    /**
     * Opens the battle view over this dialog; the fighting machine streams the battle while it is
     * open. Closing it (Esc) comes back to whichever page is current.
     */
    private void openView() {
        if (closed || dialog == null || view.isOpen()) {
            return;
        }
        note = "";
        if (!view.open(dialog, null, VIEW_NO_SHIP, () -> {
            if (!closed) {
                render();
            }
        })) {
            note = "The battle view could not open (the log says why). You can still fly on " + model.fighterName()
                    + "'s screen.";
            render();
        }
    }

    boolean isViewOpen() {
        return view.isOpen();
    }

    /**
     * The fighting machine streams the view from its joint command plugin, which runs only while
     * joint command is on (Archon mode, or the host's {@code coop.joint.mode}); the same host policy
     * reaches this machine.
     */
    private static boolean viewOffered() {
        try {
            return JointHooks.settings().enabled();
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /** The paragraph on where and how the ship is flown; package-private for tests. */
    String howToFly(String fighter) {
        return howToFly(fighter, model.keys(), streamOffered());
    }

    static String howToFly(String fighter, String keys) {
        return howToFly(fighter, keys, false);
    }

    static String howToFly(String fighter, String keys, boolean stream) {
        String where = stream
                ? "You fly it from here with " + TEXT_STREAM + " (beta): a live picture of " + fighter + "'s screen,"
                + " with your own keyboard and mouse. Or fly it on " + fighter + "'s screen, through Parsec or Steam"
                + " Remote Play, or at their keyboard,"
                : "You fly it on " + fighter + "'s screen, through Parsec or Steam Remote Play, or at their keyboard,";
        return where + " as Cooperative Combat's player 2." + (keys == null || keys.isBlank() ? "" : " " + keys + ".")
                + " Both campaigns stay paused until the battle ends.";
    }

    /**
     * Whether "Watch and fly" is offered: it rides joint command (on in Archon mode), whose battle
     * plugins answer it on the fighting machine. Package-private for tests.
     */
    boolean streamOffered() {
        if (streamFailed) {
            return false;
        }
        try {
            return JointHooks.settings().enabled();
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    private void openStream() {
        if (dialog == null || closed) {
            return;
        }
        try {
            if (stream == null) {
                stream = new JointStreamWindow(clock, model::fighterName, this::streamNote, this::streamClosed);
            }
            if (!stream.open(dialog)) {
                note = "The battle stream could not open; see starsector.log.";
                render();
            }
        } catch (RuntimeException | LinkageError ex) {
            streamFailed = true;
            stream = null;
            CoopLog.warn(JoinBattleDialog.class, "Coop join dialog could not start the battle stream", ex);
            note = "The battle stream is unavailable here; see starsector.log.";
            render();
        }
    }

    /** Said on the stream's status line while the player flies nothing. */
    private String streamNote() {
        try {
            return model.flying().isEmpty() ? "You fly no ship now: Esc, then pick one." : "";
        } catch (RuntimeException ex) {
            return "";
        }
    }

    private void streamClosed() {
        if (!closed) {
            render();
        }
    }

    /** The battle stream window, for tests and the agent bridge; null until first opened. */
    JointStreamWindow stream() {
        return stream;
    }

    private void escapeTo(String text, Object data) {
        try {
            dialog.setOptionOnEscape(text, data);
        } catch (Throwable ex) {
            warnOnce("could not bind Esc", ex);
        }
    }

    @Override
    public void backFromEngagement(EngagementResultAPI battleResult) {
    }

    @Override
    public Object getContext() {
        return null;
    }

    @Override
    public Map<String, MemoryAPI> getMemoryMap() {
        return null;
    }

    /** Takes the dialog down; called by the pump. Idempotent and never throws. */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        view.close();
        if (stream != null) {
            stream.close();
        }
        InteractionDialogAPI open = dialog;
        dialog = null;
        if (open == null) {
            return;
        }
        try {
            open.dismiss();
        } catch (Throwable ex) {
            CoopLog.warn(JoinBattleDialog.class, "Coop join dialog could not be dismissed", ex);
        }
    }

    private void closeByPlayer() {
        if (closed) {
            return;
        }
        try {
            model.closedByPlayer();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JoinBattleDialog.class, "Coop join close callback failed", ex);
        }
        close();
    }

    private void warnOnce(String what, Throwable ex) {
        if (warned) {
            return;
        }
        warned = true;
        CoopLog.warn(JoinBattleDialog.class, "Coop join dialog " + what, ex);
    }

    Page page() {
        return page;
    }

    /** Issue #116: on the flying page, or the battle view or the stream is up. */
    boolean flyingOrViewing() {
        return page == Page.FLYING || view.isOpen() || stream != null && stream.isShowing();
    }
}
