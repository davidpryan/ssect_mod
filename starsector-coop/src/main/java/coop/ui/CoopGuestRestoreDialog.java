package coop.ui;

import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.InteractionDialogPlugin;
import com.fs.starfarer.api.combat.EngagementResultAPI;
import coop.util.CoopLog;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Issue #114: the returning guest's question after a crash. "The host's copy of your fleet is newer
 * than the save you loaded: restore it, or keep the save's fleet?"
 *
 * <p>An interaction dialog driven by {@link CoopDialogController}, like the marker note box, ranked
 * {@link CoopDialogArbiter#RESTORE}. Only a pressed option answers: {@link #close()} on its own (a
 * higher-ranked dialog took the slot) reports nothing, and the pump asks again once the slot is free,
 * so the question cannot be lost by being pushed off the screen. ESC is "keep", the choice that
 * changes nothing.
 */
public final class CoopGuestRestoreDialog implements InteractionDialogPlugin, CoopDismissableDialog {

    private static final Object OPTION_RESTORE = new Object();
    private static final Object OPTION_KEEP = new Object();

    public static final String TEXT_RESTORE = "Restore my fleet as the host last saw it";
    public static final String TEXT_KEEP = "Keep my save's fleet";

    private final String headline;
    private final List<String> changes;
    private final String notCovered;
    /** True for restore, false for keep. */
    private final Consumer<Boolean> onAnswer;
    private final CoopBridgeOptions bridge = new CoopBridgeOptions();

    private InteractionDialogAPI dialog;
    private boolean answered;

    public CoopGuestRestoreDialog(String headline, List<String> changes, String notCovered,
                                  Consumer<Boolean> onAnswer) {
        this.headline = headline == null ? "" : headline;
        this.changes = changes == null ? List.of() : List.copyOf(changes);
        this.notCovered = notCovered == null ? "" : notCovered;
        this.onAnswer = onAnswer == null ? restore -> { } : onAnswer;
    }

    @Override
    public String bridgeTitle() {
        return "Restore fleet after a crash";
    }

    @Override
    public List<String> bridgeOptions() {
        return bridge.texts();
    }

    @Override
    public boolean bridgePress(String text) {
        CoopBridgeOptions.Entry entry = bridge.find(text);
        if (entry == null) {
            return false;
        }
        optionSelected(entry.text(), entry.data());
        return true;
    }

    @Override
    public void init(InteractionDialogAPI dialog) {
        this.dialog = dialog;
        try {
            dialog.getTextPanel().addParagraph(headline);
            for (String line : changes) {
                dialog.getTextPanel().addParagraph("  - " + line);
            }
            if (!notCovered.isEmpty()) {
                dialog.getTextPanel().addParagraph(notCovered);
            }
        } catch (Throwable ex) {
            CoopLog.warn(CoopGuestRestoreDialog.class, "Coop restore dialog could not write its text", ex);
        }
        try {
            dialog.hideVisualPanel();
        } catch (Throwable ignored) {
            // Cosmetic.
        }
        try {
            dialog.getOptionPanel().clearOptions();
            bridge.clear();
            dialog.getOptionPanel().addOption(TEXT_RESTORE, OPTION_RESTORE);
            bridge.add(TEXT_RESTORE, OPTION_RESTORE);
            dialog.getOptionPanel().addOption(TEXT_KEEP, OPTION_KEEP);
            bridge.add(TEXT_KEEP, OPTION_KEEP);
            dialog.setOptionOnEscape(TEXT_KEEP, OPTION_KEEP);
        } catch (Throwable ex) {
            CoopLog.warn(CoopGuestRestoreDialog.class, "Coop restore dialog could not build its options", ex);
        }
    }

    @Override
    public void optionSelected(String optionText, Object optionData) {
        if (optionData != OPTION_RESTORE && optionData != OPTION_KEEP) {
            return;
        }
        if (!answered) {
            answered = true;
            try {
                onAnswer.accept(optionData == OPTION_RESTORE);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopGuestRestoreDialog.class, "Coop restore answer failed", ex);
            }
        }
        close();
    }

    @Override
    public void optionMousedOver(String optionText, Object optionData) {
    }

    @Override
    public void advance(float amount) {
    }

    @Override
    public void backFromEngagement(EngagementResultAPI battleResult) {
    }

    @Override
    public Object getContext() {
        return null;
    }

    @Override
    public Map<String, com.fs.starfarer.api.campaign.rules.MemoryAPI> getMemoryMap() {
        return null;
    }

    @Override
    public void close() {
        InteractionDialogAPI open = dialog;
        dialog = null;
        if (open == null) {
            return;
        }
        try {
            open.dismiss();
        } catch (Throwable ex) {
            CoopLog.warn(CoopGuestRestoreDialog.class, "Coop restore dialog could not be dismissed", ex);
        }
    }
}
