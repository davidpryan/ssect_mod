package coop.convo;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.CoreUITabId;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.InteractionDialogPlugin;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.campaign.listeners.ListenerManagerAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.ui.ButtonAPI;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.UIComponentAPI;
import com.fs.starfarer.api.ui.UIPanelAPI;
import coop.config.CoopArchonMode;
import coop.config.CoopOptionsRegistry;
import coop.convo.CoopConvoView.Opt;
import coop.convo.CoopConvoView.Para;
import coop.convo.CoopConvoView.Person;
import coop.ui.CoopDialogController;
import coop.util.CoopLog;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * Archon track, Listen in: the game side of {@link CoopConvo}.
 *
 * <p><b>Reading a dialog.</b> The API has no getter for what a dialog shows, but RC9's
 * {@code UIPanelAPI.getChildrenCopy2()} lists a panel's components, and the dialog's text and option
 * panels are both panels: every paragraph is a {@link LabelAPI} in the text panel (inside its
 * scroller, in the order added), and every option is a {@link ButtonAPI} child of the option panel.
 * So the text is read with {@code getText()}/{@code getColor()} and the options with
 * {@code getText()}/{@code isEnabled()}, through the public interfaces only. Everything else on screen
 * (images, the fleet strength panels) is not read. Who is talking is the target's active person, or a
 * fleet's commander.
 *
 * <p><b>The copy</b> is a {@link CoopConvoMirrorDialog} with no interaction target, so it claims
 * nothing on the interaction gate. It is shown through a {@link CoopDialogController}, which waits for
 * the dialog slot like the mod's other dialogs.
 */
public final class CoopConvoLive implements CoopConvo.Engine {

    /** Deepest UI nesting the reader walks; vanilla's text panel puts paragraphs two levels down. */
    static final int MAX_DEPTH = 8;
    /** Most components one read visits, so a huge custom panel cannot stall a frame. */
    static final int MAX_NODES = 2_000;

    private static final Color FEED_COLOR = new Color(130, 200, 255);

    private final LongSupplier clock;
    private final CoopDialogController mirrorController;
    private CoopConvoMirrorDialog mirror;
    private CoopConvoKey key;

    public CoopConvoLive(LongSupplier clock) {
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.mirrorController = new CoopDialogController("listen-in", this.clock);
    }

    /** Per campaign frame: shows the copy while it is wanted, and lets it go once it closed itself. */
    public void tick() {
        try {
            if (mirror != null && mirror.isDone()) {
                mirrorController.close();
                mirror = null;
            }
            mirrorController.tick();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopConvoLive.class, "Coop listen-in copy tick failed", ex);
        }
    }

    /** Installs the key for a live session and removes it after. */
    public void syncKey(boolean active) {
        try {
            SectorAPI sector = Global.getSector();
            ListenerManagerAPI listeners = sector == null ? null : sector.getListenerManager();
            if (listeners == null) {
                return;
            }
            boolean installed = listeners.hasListenerOfClass(CoopConvoKey.class);
            if (active && !installed) {
                key = CoopConvoKey.resolve();
                listeners.addListener(key, true);
                CoopLog.info(CoopConvoLive.class, "Coop listen-in key is " + key.name() + " (code " + key.code() + ")");
            } else if (!active && installed) {
                listeners.removeListenerOfClass(CoopConvoKey.class);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopConvoLive.class, "Coop could not install the listen-in key", ex);
        }
    }

    // ---- CoopConvo.Engine ------------------------------------------------------------------------

    @Override
    public boolean policyOn() {
        try {
            return CoopArchonMode.on(CoopOptionsRegistry.LISTEN_IN);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    @Override
    public String keyName() {
        return key == null ? CoopConvoKey.DEFAULT_NAME : key.name();
    }

    @Override
    public CoopConvoSpeaker.Snapshot readDialog(boolean withText) {
        SectorAPI sector = Global.getSector();
        CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
        InteractionDialogAPI dialog = ui == null ? null : ui.getCurrentInteractionDialog();
        if (dialog == null || isOwnDialog(dialog.getPlugin())) {
            return null;
        }
        SectorEntityToken target = dialog.getInteractionTarget();
        CoreUITabId tab = ui.getCurrentCoreTab();
        List<Para> paras = withText ? readParas(dialog.getTextPanel()) : List.of();
        List<Opt> options = withText ? readOptions(dialog.getOptionPanel()) : List.of();
        return new CoopConvoSpeaker.Snapshot(dialog, titleOf(target), tab == null ? "" : screenName(tab),
                target == null || target.getId() == null ? "" : target.getId(), personOf(target), paras, options);
    }

    @Override
    public boolean localFree() {
        return isLocalFree();
    }

    @Override
    public boolean flashOption(int index, String text) {
        try {
            CampaignUIAPI ui = Global.getSector().getCampaignUI();
            InteractionDialogAPI dialog = ui == null ? null : ui.getCurrentInteractionDialog();
            if (dialog == null) {
                return false;
            }
            List<ButtonAPI> buttons = optionButtons(dialog.getOptionPanel());
            ButtonAPI button = pick(buttons, index, text);
            if (button == null) {
                return false;
            }
            button.flash();
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopConvoLive.class, "Coop could not flash a suggested option", ex);
            return false;
        }
    }

    @Override
    public void notice(String line) {
        coop.ui.CoopHudNotice.show(line);
    }

    @Override
    public void feed(String line) {
        coop.ui.CoopFeed.post(line, FEED_COLOR);
    }

    @Override
    public void openMirror(CoopConvo convo) {
        if (mirror != null && !mirror.isDone()) {
            return;
        }
        mirror = new CoopConvoMirrorDialog(convo, clock);
        mirrorController.request(mirror);
    }

    @Override
    public void closeMirror(String why) {
        CoopConvoMirrorDialog open = mirror;
        if (open == null) {
            return;
        }
        if (!open.wasShown()) {
            // Still waiting for the dialog slot: nothing to read, just stop asking.
            mirrorController.close();
            mirror = null;
            return;
        }
        open.finish(why == null ? "" : why);
    }

    /** Whether the copy is on screen. */
    public boolean mirrorShown() {
        return mirror != null && mirror.wasShown() && !mirror.isDone();
    }

    // ---- reading ---------------------------------------------------------------------------------

    /** On the campaign map with no dialog, menu or core screen of this player's own. */
    static boolean isLocalFree() {
        try {
            SectorAPI sector = Global.getSector();
            CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
            return ui != null && ui.getCurrentInteractionDialog() == null && !ui.isShowingDialog()
                    && !ui.isShowingMenu() && ui.getCurrentCoreTab() == null;
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /** The mod's own dialogs (lobby, exchange, the copy itself, ...) are never streamed. */
    static boolean isOwnDialog(InteractionDialogPlugin plugin) {
        return plugin != null && plugin.getClass().getName().startsWith("coop.");
    }

    static String titleOf(SectorEntityToken target) {
        if (target == null) {
            return "";
        }
        try {
            if (target instanceof CampaignFleetAPI fleet) {
                String name = fleet.getFullName();
                if (name != null && !name.isBlank()) {
                    return name;
                }
            }
            String name = target.getName();
            return name == null ? "" : name;
        } catch (RuntimeException | LinkageError ex) {
            return "";
        }
    }

    static Person personOf(SectorEntityToken target) {
        if (target == null) {
            return null;
        }
        try {
            PersonAPI person = target.getActivePerson();
            if (person == null && target instanceof CampaignFleetAPI fleet) {
                person = fleet.getCommander();
            }
            if (person == null || person.getNameString() == null || person.getNameString().isBlank()) {
                return null;
            }
            String faction = person.getFaction() == null ? "" : person.getFaction().getId();
            return new Person(person.getNameString(), person.getRankId(), person.getPostId(), faction,
                    person.getPortraitSprite(), person.getRank(), person.getPost());
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    /** "trading", "refitting", ... for the core screen open over the dialog. */
    static String screenName(CoreUITabId tab) {
        return switch (tab.name()) {
            case "CARGO" -> "trading";
            case "REFIT" -> "refitting";
            case "FLEET" -> "looking at the fleet";
            case "CHARACTER" -> "looking at the character screen";
            case "INTEL" -> "reading intel";
            case "MAP" -> "looking at the map";
            case "OUTPOSTS" -> "managing colonies";
            default -> "in the " + tab.name().toLowerCase(java.util.Locale.ROOT) + " screen";
        };
    }

    static List<Para> readParas(TextPanelAPI panel) {
        List<Para> out = new ArrayList<>();
        if (panel instanceof UIPanelAPI root) {
            int[] budget = {MAX_NODES};
            walkLabels(root, out, 0, budget);
        }
        return out;
    }

    private static void walkLabels(UIPanelAPI panel, List<Para> out, int depth, int[] budget) {
        List<UIComponentAPI> children = panel.getChildrenCopy2();
        if (children == null) {
            return;
        }
        for (UIComponentAPI child : children) {
            if (--budget[0] < 0) {
                return;
            }
            if (child instanceof LabelAPI label) {
                String text = label.getText();
                if (text != null && !text.isBlank()) {
                    out.add(new Para(text, rgb(label.getColor())));
                }
            } else if (child instanceof ButtonAPI) {
                // A button inside the text panel (a tooltip's) is not conversation text.
            } else if (child instanceof UIPanelAPI inner && depth < MAX_DEPTH) {
                walkLabels(inner, out, depth + 1, budget);
            }
        }
    }

    static List<Opt> readOptions(OptionPanelAPI panel) {
        List<Opt> out = new ArrayList<>();
        List<ButtonAPI> buttons = optionButtons(panel);
        for (int i = 0; i < buttons.size(); i++) {
            ButtonAPI button = buttons.get(i);
            out.add(new Opt(stripNumber(button.getText(), i + 1), button.isEnabled()));
        }
        return out;
    }

    /** The option panel's buttons in on-screen order. */
    static List<ButtonAPI> optionButtons(OptionPanelAPI panel) {
        List<ButtonAPI> out = new ArrayList<>();
        if (panel instanceof UIPanelAPI root) {
            int[] budget = {MAX_NODES};
            walkButtons(root, out, 0, budget);
        }
        return out;
    }

    private static void walkButtons(UIPanelAPI panel, List<ButtonAPI> out, int depth, int[] budget) {
        List<UIComponentAPI> children = panel.getChildrenCopy2();
        if (children == null) {
            return;
        }
        for (UIComponentAPI child : children) {
            if (--budget[0] < 0) {
                return;
            }
            if (child instanceof ButtonAPI button) {
                String text = button.getText();
                if (text != null && !text.isBlank()) {
                    out.add(button);
                }
            } else if (child instanceof UIPanelAPI inner && depth < MAX_DEPTH) {
                walkButtons(inner, out, depth + 1, budget);
            }
        }
    }

    /** The button at {@code index} if it reads as {@code text}, else the first that does. */
    static ButtonAPI pick(List<ButtonAPI> buttons, int index, String text) {
        String folded = CoopConvoView.fold(text);
        if (index >= 0 && index < buttons.size()
                && CoopConvoView.fold(buttons.get(index).getText()).equals(folded)) {
            return buttons.get(index);
        }
        for (ButtonAPI button : buttons) {
            if (CoopConvoView.fold(button.getText()).equals(folded)) {
                return button;
            }
        }
        return null;
    }

    /** "3. Leave" read off the third button is "Leave"; any other text is kept as it is. */
    static String stripNumber(String text, int number) {
        if (text == null) {
            return "";
        }
        String prefix = number + ". ";
        return text.startsWith(prefix) ? text.substring(prefix.length()) : text;
    }

    static int rgb(Color color) {
        return color == null ? -1 : color.getRGB() & 0xFFFFFF;
    }
}
