package coop.convo;

import coop.convo.CoopConvoView.Para;

import java.util.ArrayList;
import java.util.List;

/**
 * Archon track, Listen in: decides how the listener's text panel follows the speaker's, so the copy
 * grows the way the real dialog does instead of flashing a full rebuild on every line.
 *
 * <p>It remembers which of the speaker's paragraphs it has put on screen (by panel index, within one
 * {@code textEpoch}) and, for each new view, answers with a {@link Plan}: paragraphs to append, at
 * most one "replace the last paragraph" (vanilla's {@code appendToLastParagraph} and
 * {@code replaceLastParagraph}), or a clear and rebuild when the speaker's panel was cleared or
 * changed above its last line. A line the copy adds itself ({@link #noteLocalLine}) sits at the end
 * until the next rebuild; a "replace the last paragraph" after one becomes a rebuild, since the
 * panel's last paragraph is no longer the speaker's.
 *
 * <p>Pure.
 */
final class CoopConvoMirrorText {

    /** What to do to the panel. {@code clear} first, then {@code replaceLast} (if set), then {@code append}. */
    record Plan(boolean clear, boolean elided, Para replaceLast, List<Para> append) {
        boolean nothing() {
            return !clear && replaceLast == null && append.isEmpty();
        }
    }

    private int epoch = Integer.MIN_VALUE;
    private int base;
    private final List<Para> shown = new ArrayList<>();
    private boolean localTail;

    /** The plan that brings the panel from what is shown to {@code view}, and records it as shown. */
    Plan follow(CoopConvoView view) {
        if (view == null || !view.full()) {
            return new Plan(false, false, null, List.of());
        }
        if (view.textEpoch() != epoch) {
            return rebuild(view);
        }
        int shownEnd = base + shown.size();
        int viewEnd = view.paraCount();
        if (view.textBase() > shownEnd || viewEnd < shownEnd) {
            return rebuild(view);
        }
        int from = Math.max(base, view.textBase());
        int firstDiff = -1;
        for (int i = from; i < shownEnd; i++) {
            if (!shown.get(i - base).equals(view.paraAt(i))) {
                firstDiff = i;
                break;
            }
        }
        Para replace = null;
        if (firstDiff >= 0) {
            if (firstDiff != shownEnd - 1 || localTail) {
                return rebuild(view);
            }
            replace = view.paraAt(firstDiff);
            shown.set(firstDiff - base, replace);
        }
        List<Para> append = new ArrayList<>();
        for (int i = shownEnd; i < viewEnd; i++) {
            Para para = view.paraAt(i);
            append.add(para);
            shown.add(para);
        }
        if (!append.isEmpty()) {
            localTail = false;
        }
        return new Plan(false, false, replace, append);
    }

    /** The copy added a line of its own at the end of the panel. */
    void noteLocalLine() {
        localTail = true;
    }

    /** The panel was cleared by someone else (a re-init); the next view rebuilds. */
    void forget() {
        epoch = Integer.MIN_VALUE;
        base = 0;
        shown.clear();
        localTail = false;
    }

    int shownCount() {
        return shown.size();
    }

    private Plan rebuild(CoopConvoView view) {
        epoch = view.textEpoch();
        base = view.textBase();
        shown.clear();
        shown.addAll(view.paras());
        localTail = false;
        return new Plan(true, view.textBase() > 0, null, List.copyOf(view.paras()));
    }
}
