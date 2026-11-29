package coop.convo;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.InteractionDialogPlugin;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.campaign.VisualPanelAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.FullName;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.EngagementResultAPI;
import com.fs.starfarer.api.ui.ButtonAPI;
import coop.convo.CoopConvoView.Opt;
import coop.convo.CoopConvoView.Para;
import coop.convo.CoopConvoView.Person;
import coop.ui.CoopBridgeOptions;
import coop.ui.CoopDismissableDialog;
import coop.ui.CoopHudNotice;
import coop.util.CoopLog;

import java.awt.Color;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Archon track, Listen in: the listener's read-only copy of the partner's conversation.
 *
 * <p>An ordinary interaction dialog with no target, so it claims nothing on the interaction gate and
 * pauses this player's map the way any dialog does. Every frame it reads the latest full view the
 * partner sent ({@link CoopConvo#mirrorView()}) and brings its own panels up to it: the text grows the
 * way the partner's does ({@link CoopConvoMirrorText}), the options are the partner's options, and the
 * portrait is the person the partner is talking to.
 *
 * <p><b>Only the partner chooses.</b> Clicking one of the copied options (or pressing its number) does
 * not pick it: it points the partner at it ({@link CoopConvo#suggest}), and the partner's button
 * flashes. When the partner picks, the copy flashes that option here and holds the old screen for
 * {@link #PICK_HOLD_MILLIS} so the moment is visible, then moves on. A dialog that echoes the pick into
 * its text (the rules-driven ones do) needs nothing more; for one that does not, the copy adds its own
 * "chose" line.
 *
 * <p>"Stop listening" (or ESC) leaves. When the conversation ends by itself the copy says why, offers
 * "Close" and goes away after {@link #FINISH_HOLD_MILLIS}.
 */
public final class CoopConvoMirrorDialog implements InteractionDialogPlugin, CoopDismissableDialog {

    /** How long the old options stay up, the picked one flashing, before the copy moves on. */
    static final long PICK_HOLD_MILLIS = 700L;
    /** How long the copy stays up after the conversation ended, unless closed first. */
    static final long FINISH_HOLD_MILLIS = 2_500L;

    static final String TEXT_STOP = "Stop listening";
    static final String TEXT_CLOSE = "Close";

    /** The copy's own lines, so they never read as the partner's text. */
    static final Color LOCAL_COLOR = new Color(130, 200, 255);

    /** The option data of copied option {@code index}. */
    record Choice(int index) {
    }

    private static final Object OPTION_STOP = new Object();
    private static final Object OPTION_CLOSE = new Object();

    private final CoopConvo convo;
    private final LongSupplier clock;
    private final CoopConvoMirrorText text = new CoopConvoMirrorText();
    private final CoopBridgeOptions bridge = new CoopBridgeOptions();

    private InteractionDialogAPI dialog;
    private boolean shown;
    private boolean done;
    private boolean finished;
    private long finishAt = Long.MIN_VALUE;

    private CoopConvoView applied;
    private String optionsKey;
    private String visualKey;
    private int pickSeqSeen = Integer.MIN_VALUE;
    private long holdUntil = Long.MIN_VALUE;
    /** "Name chose: X." for a pick the dialog did not echo, until the next view is drawn. */
    private String chosenLine;
    private boolean warned;

    public CoopConvoMirrorDialog(CoopConvo convo, LongSupplier clock) {
        this.convo = convo;
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    // ---- InteractionDialogPlugin -----------------------------------------------------------------

    @Override
    public void init(InteractionDialogAPI dialog) {
        this.dialog = dialog;
        shown = true;
        if (done) {
            // Closed while it waited for the slot: go straight away again.
            dismissDialog(dialog);
            return;
        }
        try {
            TextPanelAPI panel = dialog.getTextPanel();
            panel.addParagraph("Listening in on " + name() + ". Waiting for the conversation...", LOCAL_COLOR);
            text.noteLocalLine();
        } catch (RuntimeException | LinkageError ex) {
            warn("could not write its first line", ex);
        }
        renderStopOnly();
        refresh(clock.getAsLong());
    }

    @Override
    public void optionSelected(String optionText, Object optionData) {
        if (optionData == OPTION_STOP) {
            stop();
            return;
        }
        if (optionData == OPTION_CLOSE) {
            dismissNow();
            return;
        }
        if (optionData instanceof Choice choice) {
            convo.suggest(choice.index(), clock.getAsLong());
        }
        // Whatever the engine did to the panel on the click, the copy shows the partner's options.
        optionsKey = null;
        if (finished) {
            renderClose();
        } else if (applied != null) {
            renderOptions(applied);
        } else {
            renderStopOnly();
        }
    }

    @Override
    public void optionMousedOver(String optionText, Object optionData) {
    }

    @Override
    public void advance(float amount) {
        if (done || dialog == null) {
            return;
        }
        long now = clock.getAsLong();
        if (finished) {
            if (now >= finishAt) {
                dismissNow();
            }
            return;
        }
        refresh(now);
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

    // ---- lifecycle -------------------------------------------------------------------------------

    /** True once the engine has put the copy on screen. */
    public boolean wasShown() {
        return shown;
    }

    /** True once the copy has gone (or was closed before it could show). */
    public boolean isDone() {
        return done;
    }

    /**
     * The conversation is over for this player: {@code why} is the last line to show ("Name's
     * conversation has ended."), after which the copy offers "Close" and goes by itself. A blank
     * {@code why} (the player stopped listening, the session ended) closes it at once.
     */
    public void finish(String why) {
        if (done || finished) {
            return;
        }
        if (why == null || why.isBlank() || dialog == null) {
            dismissNow();
            return;
        }
        finished = true;
        finishAt = clock.getAsLong() + FINISH_HOLD_MILLIS;
        addLocalLine(why);
        renderClose();
    }

    /** Takes the copy down; idempotent, never throws, tells nobody. */
    @Override
    public void close() {
        dismissNow();
    }

    @Override
    public String bridgeTitle() {
        CoopConvoView view = applied;
        String about = view == null ? "" : " (" + CoopConvoListener.doing(view) + ")";
        return "Listening to " + name() + about + (finished ? ", ended" : "");
    }

    @Override
    public List<String> bridgeOptions() {
        return bridge.texts();
    }

    @Override
    public boolean bridgePress(String wanted) {
        CoopBridgeOptions.Entry entry = bridge.find(wanted);
        if (entry == null || dialog == null || done) {
            return false;
        }
        optionSelected(entry.text(), entry.data());
        return true;
    }

    // ---- following the partner -------------------------------------------------------------------

    /** Brings the copy up to the partner's latest view, unless a pick is being shown. */
    void refresh(long now) {
        CoopConvoView view = convo.mirrorView();
        if (view == null || view == applied || dialog == null) {
            return;
        }
        if (holdUntil != Long.MIN_VALUE && now < holdUntil) {
            return;
        }
        holdUntil = Long.MIN_VALUE;
        if (applied != null && view.pickSeq() > pickSeqSeen && pickSeqSeen != Integer.MIN_VALUE) {
            pickSeqSeen = view.pickSeq();
            if (showPick(view)) {
                holdUntil = now + PICK_HOLD_MILLIS;
                return;
            }
        }
        apply(view);
    }

    /** Flashes the partner's pick among the options on screen; true when one flashed. */
    private boolean showPick(CoopConvoView view) {
        if (view.pickPara() < 0 && !view.pickText().isBlank()) {
            chosenLine = name() + " chose: " + view.pickText();
            addLocalLine(chosenLine);
        }
        try {
            List<ButtonAPI> buttons = CoopConvoLive.optionButtons(dialog.getOptionPanel());
            ButtonAPI button = CoopConvoLive.pick(buttons, view.pickIndex(), view.pickText());
            if (button == null) {
                return false;
            }
            button.flash();
            return true;
        } catch (RuntimeException | LinkageError ex) {
            warn("could not flash the partner's pick", ex);
            return false;
        }
    }

    private void apply(CoopConvoView view) {
        CoopConvoView before = applied;
        applied = view;
        pickSeqSeen = view.pickSeq();
        applyText(view);
        applyVisual(view);
        String key = optionsKeyOf(view);
        if (!key.equals(optionsKey)) {
            renderOptions(view);
        }
        if (view.state() == CoopConvoView.State.SCREEN
                && (before == null || before.state() != CoopConvoView.State.SCREEN)) {
            String screen = view.screen().isBlank() ? "in a menu" : view.screen();
            CoopHudNotice.show(name() + " is " + screen + ". The conversation goes on when they are back.");
        }
    }

    private void applyText(CoopConvoView view) {
        CoopConvoMirrorText.Plan plan = text.follow(view);
        if (plan.nothing()) {
            chosenLine = null;
            return;
        }
        try {
            TextPanelAPI panel = dialog.getTextPanel();
            if (plan.clear()) {
                panel.clear();
                panel.addParagraph(headerLine(view), LOCAL_COLOR);
                if (plan.elided()) {
                    panel.addParagraph("(Earlier lines are not shown.)", LOCAL_COLOR);
                }
                if (chosenLine != null) {
                    panel.addParagraph(chosenLine, LOCAL_COLOR);
                }
            }
            if (plan.replaceLast() != null) {
                Para para = plan.replaceLast();
                Color color = color(para.rgb());
                if (color == null) {
                    panel.replaceLastParagraph(para.text());
                } else {
                    panel.replaceLastParagraph(para.text(), color);
                }
            }
            for (Para para : plan.append()) {
                Color color = color(para.rgb());
                if (color == null) {
                    panel.addParagraph(para.text());
                } else {
                    panel.addParagraph(para.text(), color);
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            warn("could not copy the text", ex);
            // Whatever is on the panel now, the next view starts it over.
            text.forget();
        }
        chosenLine = null;
    }

    private void applyVisual(CoopConvoView view) {
        Person person = view.person();
        String key = person != null ? "p:" + person.key() : "t:" + view.targetId();
        if (key.equals(visualKey)) {
            return;
        }
        visualKey = key;
        try {
            VisualPanelAPI visual = dialog.getVisualPanel();
            if (visual == null) {
                return;
            }
            if (person != null) {
                PersonAPI face = standIn(person);
                if (face != null) {
                    visual.showPersonInfo(face, false, false);
                }
                return;
            }
            SectorEntityToken target = entity(view.targetId());
            if (target instanceof PlanetAPI) {
                visual.showPlanetInfo(target);
            } else if (target != null && target.getCustomInteractionDialogImageVisual() != null) {
                visual.showImageVisual(target.getCustomInteractionDialogImageVisual());
            }
        } catch (RuntimeException | LinkageError ex) {
            warn("could not show who the partner is talking to", ex);
        }
    }

    /**
     * A throwaway person that looks like the partner's: same name, portrait, faction, rank and post.
     * The real one may not exist on this side (a bar visitor is made on the speaker's machine only), so
     * the copy never looks it up. No relationship bar: this person's opinion of this player would mean
     * nothing.
     */
    static PersonAPI standIn(Person person) {
        PersonAPI made = Global.getFactory().createPerson();
        String name = person.name().trim();
        int space = name.lastIndexOf(' ');
        String first = space > 0 ? name.substring(0, space) : name;
        String last = space > 0 ? name.substring(space + 1) : "";
        made.setName(new FullName(first, last, FullName.Gender.ANY));
        if (!person.portrait().isBlank()) {
            made.setPortraitSprite(person.portrait());
        }
        SectorAPI sector = Global.getSector();
        if (!person.factionId().isBlank() && sector != null && sector.getFaction(person.factionId()) != null) {
            made.setFaction(person.factionId());
        }
        try {
            if (!person.rankId().isBlank()) {
                made.setRankId(person.rankId());
            }
            if (!person.postId().isBlank()) {
                made.setPostId(person.postId());
            }
        } catch (RuntimeException ex) {
            // An id this install does not know: the portrait and name are what matter.
        }
        return made;
    }

    private static SectorEntityToken entity(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        SectorAPI sector = Global.getSector();
        return sector == null ? null : sector.getEntityById(id);
    }

    // ---- options ---------------------------------------------------------------------------------

    /** The partner's options, then "Stop listening". */
    private void renderOptions(CoopConvoView view) {
        optionsKey = optionsKeyOf(view);
        try {
            OptionPanelAPI options = dialog.getOptionPanel();
            options.clearOptions();
            bridge.clear();
            boolean open = view.state() == CoopConvoView.State.OPEN;
            String who = name();
            List<Opt> list = view.options();
            for (int i = 0; i < list.size(); i++) {
                Opt opt = list.get(i);
                Choice data = new Choice(i);
                options.addOption(opt.text(), data);
                bridge.add(opt.text(), data);
                if (!opt.enabled() || !open) {
                    options.setEnabled(data, false);
                    bridge.disable(data);
                }
                options.setTooltip(data, !open
                        ? who + " is " + (view.screen().isBlank() ? "in a menu" : view.screen()) + "."
                        : opt.enabled()
                        ? "Suggest this to " + who + ". Only " + who + " can choose."
                        : who + " cannot pick this one.");
            }
            options.addOption(TEXT_STOP, OPTION_STOP);
            bridge.add(TEXT_STOP, OPTION_STOP);
            dialog.setOptionOnEscape(TEXT_STOP, OPTION_STOP);
        } catch (RuntimeException | LinkageError ex) {
            warn("could not copy the options", ex);
        }
    }

    private void renderStopOnly() {
        try {
            dialog.getOptionPanel().clearOptions();
            bridge.clear();
            dialog.getOptionPanel().addOption(TEXT_STOP, OPTION_STOP);
            bridge.add(TEXT_STOP, OPTION_STOP);
            dialog.setOptionOnEscape(TEXT_STOP, OPTION_STOP);
        } catch (RuntimeException | LinkageError ex) {
            warn("could not build its options", ex);
        }
    }

    private void renderClose() {
        try {
            dialog.getOptionPanel().clearOptions();
            bridge.clear();
            dialog.getOptionPanel().addOption(TEXT_CLOSE, OPTION_CLOSE);
            bridge.add(TEXT_CLOSE, OPTION_CLOSE);
            dialog.setOptionOnEscape(TEXT_CLOSE, OPTION_CLOSE);
        } catch (RuntimeException | LinkageError ex) {
            warn("could not build its Close option", ex);
        }
    }

    static String optionsKeyOf(CoopConvoView view) {
        StringBuilder key = new StringBuilder(view.state().name());
        for (Opt opt : view.options()) {
            key.append('\n').append(opt.enabled() ? '+' : '-').append(opt.text());
        }
        return key.toString();
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private void stop() {
        convo.stopListening();
        // Not listening any more (the partner's conversation ended this frame): close it anyway.
        dismissNow();
    }

    private void dismissNow() {
        if (done) {
            return;
        }
        done = true;
        InteractionDialogAPI open = dialog;
        dialog = null;
        dismissDialog(open);
    }

    private static void dismissDialog(InteractionDialogAPI open) {
        if (open == null) {
            return;
        }
        try {
            open.dismiss();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopConvoMirrorDialog.class, "Coop listen-in copy could not be dismissed", ex);
        }
    }

    private void addLocalLine(String line) {
        if (dialog == null) {
            return;
        }
        try {
            dialog.getTextPanel().addParagraph(line, LOCAL_COLOR);
            text.noteLocalLine();
        } catch (RuntimeException | LinkageError ex) {
            warn("could not add a line", ex);
        }
    }

    private String headerLine(CoopConvoView view) {
        String who = name();
        return "Listening in: " + who + " is " + CoopConvoListener.doing(view) + ". Only " + who
                + " can choose; click an option to suggest it.";
    }

    private String name() {
        return convo == null ? "Your partner" : convo.partnerName();
    }

    static Color color(int rgb) {
        return rgb < 0 ? null : new Color(rgb);
    }

    private void warn(String what, Throwable ex) {
        if (warned) {
            return;
        }
        warned = true;
        CoopLog.warn(CoopConvoMirrorDialog.class, "Coop listen-in copy " + what, ex);
    }
}
