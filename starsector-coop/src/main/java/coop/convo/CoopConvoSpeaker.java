package coop.convo;

import coop.convo.CoopConvoView.Opt;
import coop.convo.CoopConvoView.Para;
import coop.convo.CoopConvoView.Person;
import coop.convo.CoopConvoView.State;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Archon track, Listen in, the talking side: turns what this player's open dialog shows into
 * {@code CONVO_VIEW} bodies for the partner.
 *
 * <p>Fed one {@link Snapshot} a poll by the live reader ({@link CoopConvoLive}), or null while no
 * conversation is open. Each new dialog object gets a new id ({@code <prefix>-<n>}); its views count
 * up in {@code rev}. While the partner is not listening only a header goes out (new dialog, title,
 * screen or state changed, and every {@link #HEADER_REFRESH_MILLIS}); while it is, the full view goes
 * out on every change and every {@link #FULL_REFRESH_MILLIS}. Both are whole state, so a lost or
 * coalesced view costs nothing but a moment.
 *
 * <p><b>Picks.</b> The engine gives no event for "the player chose an option", but vanilla dialogs
 * repeat the chosen option's text as a new paragraph ({@code InteractionDialogAPI.addOptionSelectedText},
 * which {@code RuleBasedInteractionDialogPluginImpl.optionSelected} calls first). So the first new
 * paragraph that reads like one of the options on screen at the previous poll is the pick. A dialog
 * that does not repeat picks still mirrors its text and options; it just shows no "chose" moment.
 *
 * <p>Pure: everything it does to the world goes through {@link Out}.
 */
final class CoopConvoSpeaker {

    /** What the live reader saw on one poll. {@code identity} is the dialog object itself. */
    record Snapshot(Object identity, String title, String screen, String targetId, Person person,
                    List<Para> paras, List<Opt> options) {
        Snapshot {
            Objects.requireNonNull(identity, "identity");
            title = title == null ? "" : title;
            screen = screen == null ? "" : screen;
            targetId = targetId == null ? "" : targetId;
            paras = paras == null ? List.of() : List.copyOf(paras);
            options = options == null ? List.of() : List.copyOf(options);
        }
    }

    /** Everything the speaker does outside itself. */
    interface Out {
        void sendView(String body);

        /** A short line over everything on this player's screen, dialogs included (the HUD notice). */
        void notice(String line);

        /** Makes option {@code index} (reading {@code text}) flash in the open dialog; false when not found. */
        boolean flashOption(int index, String text);
    }

    /** A header is sent again this often while the conversation lasts, for a view lost on a reconnect. */
    static final long HEADER_REFRESH_MILLIS = 5_000L;
    /** The full view is sent again this often while the partner listens. */
    static final long FULL_REFRESH_MILLIS = 3_000L;
    /** Suggestions closer together than this are ignored, so a held key cannot flood the speaker. */
    static final long SUGGEST_GAP_MILLIS = 400L;
    /** How many new paragraphs after a poll are checked for the echo of a pick. */
    static final int ECHO_WINDOW = 3;
    /**
     * A listener that has not said "still listening" for this long is taken to have gone (its "I
     * stopped" was lost with a dropped link), so this side goes back to headers.
     */
    static final long LISTEN_EXPIRY_MILLIS = 3 * CoopConvoListener.LISTEN_REFRESH_MILLIS;

    private final String idPrefix;
    private int counter;

    private Object identity;
    private String dialogId;
    private int rev;
    private State state = State.OPEN;
    private String title = "";
    private String screen = "";
    private String targetId = "";
    private Person person;
    private int epoch;
    private List<Para> paras = List.of();
    private List<Opt> options = List.of();
    private int pickSeq;
    private int pickIndex = -1;
    private int pickPara = -1;
    private String pickText = "";

    private boolean listened;
    private long listenHeardAt = Long.MIN_VALUE;
    private int sentRev = -1;
    private boolean sentFull;
    private String sentHeaderKey = "";
    private long sentAt = Long.MIN_VALUE;
    private boolean resendNow;
    private long lastSuggestAt = Long.MIN_VALUE;
    private String lastSuggestion = "";

    /** @param idPrefix starts every dialog id this side mints ("h", "g"), so the two sides never collide */
    CoopConvoSpeaker(String idPrefix) {
        this.idPrefix = idPrefix == null || idPrefix.isEmpty() ? "s" : idPrefix;
    }

    /** One poll of the local dialog; {@code snap} is null when no conversation is open. */
    void poll(Snapshot snap, long now, Out out) {
        if (listened && listenHeardAt != Long.MIN_VALUE && now - listenHeardAt > LISTEN_EXPIRY_MILLIS) {
            listened = false;
        }
        if (snap == null) {
            if (dialogId != null) {
                end(out);
            }
            return;
        }
        if (dialogId == null || snap.identity() != identity) {
            if (dialogId != null) {
                end(out);
            }
            begin(snap);
            send(now, out);
            return;
        }
        boolean changed = false;
        State newState = snap.screen().isEmpty() ? State.OPEN : State.SCREEN;
        if (newState != state || !snap.title().equals(title) || !snap.screen().equals(screen)
                || !snap.targetId().equals(targetId) || !Objects.equals(snap.person(), person)) {
            changed = true;
        }

        List<Para> np = snap.paras();
        int common = commonPrefix(paras, np);
        boolean extendsText = common == paras.size();
        boolean lastRewritten = !extendsText && common == paras.size() - 1 && np.size() >= paras.size();
        int firstNew;
        if (extendsText || lastRewritten) {
            firstNew = paras.size();
        } else {
            epoch++;
            firstNew = 0;
        }
        if (!np.equals(paras)) {
            changed = true;
        }
        int echo = findEcho(np, firstNew, options);
        if (echo >= 0) {
            int index = optionIndexFor(options, np.get(echo).text());
            pickSeq++;
            pickIndex = index;
            pickPara = echo;
            pickText = options.get(index).text();
            changed = true;
        }
        if (!snap.options().equals(options)) {
            changed = true;
        }

        state = newState;
        title = snap.title();
        screen = snap.screen();
        targetId = snap.targetId();
        person = snap.person();
        paras = np;
        options = snap.options();
        if (changed) {
            rev++;
        }
        send(now, out);
    }

    /** The session ended, the rule went off, or the link dropped: the partner's copy ends. */
    void stop(Out out) {
        if (dialogId != null && out != null) {
            end(out);
        }
        reset();
    }

    /** Forgets everything without sending (session teardown). */
    void reset() {
        identity = null;
        dialogId = null;
        listened = false;
        paras = List.of();
        options = List.of();
        person = null;
        sentRev = -1;
        sentFull = false;
        sentHeaderKey = "";
        sentAt = Long.MIN_VALUE;
        resendNow = false;
    }

    /** A reconnect or session resume: send the current state at the next poll. */
    void forceResend() {
        resendNow = true;
    }

    /** {@code CONVO_LISTEN} from the partner. */
    void onListen(CoopConvoView.Listen listen, String partnerName, long now, Out out) {
        if (listen == null) {
            return;
        }
        if (dialogId == null || !dialogId.equals(listen.dialogId())) {
            if (listen.on()) {
                // The partner is listening to a conversation that is already over here (a view crossed
                // the end on the wire): end its copy, and say what is on now, if anything.
                out.sendView(CoopConvoView.ended(listen.dialogId(), Integer.MAX_VALUE).encode());
                if (dialogId != null) {
                    resendNow = true;
                    send(now, out);
                }
            }
            return;
        }
        if (listen.on()) {
            listenHeardAt = now;
            if (!listened) {
                listened = true;
                out.notice(name(partnerName) + " is listening in.");
            }
            resendNow = true;
            send(now, out);
        } else if (listened) {
            listened = false;
            out.notice(name(partnerName) + " stopped listening.");
        }
    }

    /** {@code CONVO_SUGGEST} from the partner: flash that option here and say so. */
    void onSuggest(CoopConvoView.Suggest suggest, String partnerName, long now, Out out) {
        if (suggest == null || dialogId == null || !dialogId.equals(suggest.dialogId()) || state != State.OPEN) {
            return;
        }
        if (lastSuggestAt != Long.MIN_VALUE && now - lastSuggestAt < SUGGEST_GAP_MILLIS) {
            return;
        }
        int index = suggest.index();
        if (index < 0 || index >= options.size()
                || !CoopConvoView.fold(options.get(index).text()).equals(CoopConvoView.fold(suggest.text()))) {
            // The options moved under the suggestion (the partner's copy was a moment old): go by text.
            index = optionIndexFor(options, suggest.text());
        }
        if (index < 0) {
            return;
        }
        lastSuggestAt = now;
        String text = options.get(index).text();
        lastSuggestion = text;
        out.flashOption(index, text);
        out.notice(name(partnerName) + " suggests: " + text);
    }

    /** The view as it stands, full or header; null with no conversation open. For the agent bridge. */
    CoopConvoView current(boolean full) {
        if (dialogId == null) {
            return null;
        }
        return full ? fullView() : headerView();
    }

    boolean listened() {
        return listened;
    }

    String dialogId() {
        return dialogId;
    }

    String lastSuggestion() {
        return lastSuggestion;
    }

    // ---- internals -------------------------------------------------------------------------------

    private void begin(Snapshot snap) {
        identity = snap.identity();
        dialogId = idPrefix + "-" + (++counter);
        rev = 1;
        state = snap.screen().isEmpty() ? State.OPEN : State.SCREEN;
        title = snap.title();
        screen = snap.screen();
        targetId = snap.targetId();
        person = snap.person();
        epoch = 0;
        paras = snap.paras();
        options = snap.options();
        pickSeq = 0;
        pickIndex = -1;
        pickPara = -1;
        pickText = "";
        listened = false;
        sentRev = -1;
        sentFull = false;
        sentHeaderKey = "";
        sentAt = Long.MIN_VALUE;
        lastSuggestion = "";
    }

    /** Sends the end of the current conversation and forgets it; the id counter carries on. */
    private void end(Out out) {
        out.sendView(CoopConvoView.ended(dialogId, rev + 1).encode());
        reset();
    }

    private void send(long now, Out out) {
        boolean periodic = sentAt == Long.MIN_VALUE
                || now - sentAt >= (listened ? FULL_REFRESH_MILLIS : HEADER_REFRESH_MILLIS);
        if (listened) {
            if (resendNow || periodic || !sentFull || sentRev != rev) {
                out.sendView(fullView().encode());
                mark(now, true);
            }
            return;
        }
        String headerKey = state + "|" + title + "|" + screen + "|" + targetId + "|"
                + (person == null ? "" : person.key());
        if (resendNow || periodic || sentFull || !headerKey.equals(sentHeaderKey)) {
            out.sendView(headerView().encode());
            sentHeaderKey = headerKey;
            mark(now, false);
        }
    }

    private void mark(long now, boolean full) {
        sentAt = now;
        sentFull = full;
        sentRev = rev;
        resendNow = false;
    }

    private CoopConvoView headerView() {
        return CoopConvoView.header(dialogId, rev, state, title, screen, targetId, person);
    }

    /** The tail of the panel that fits {@link CoopConvoView#MAX_PARAS} and {@link CoopConvoView#MAX_TEXT_CHARS}. */
    private CoopConvoView fullView() {
        int from = paras.size();
        int chars = 0;
        while (from > 0 && paras.size() - from < CoopConvoView.MAX_PARAS) {
            int len = paras.get(from - 1).text().length();
            if (chars + len > CoopConvoView.MAX_TEXT_CHARS && from < paras.size()) {
                break;
            }
            chars += len;
            from--;
        }
        List<Para> tail = new ArrayList<>(paras.subList(from, paras.size()));
        List<Opt> opts = options.size() <= CoopConvoView.MAX_OPTIONS ? options
                : options.subList(0, CoopConvoView.MAX_OPTIONS);
        return new CoopConvoView(dialogId, rev, state, true, title, screen, targetId, person, epoch, from,
                tail, opts, pickSeq, pickIndex, pickPara, pickText);
    }

    /** Index of the first new paragraph that repeats one of {@code before}'s options, or -1. */
    static int findEcho(List<Para> now, int firstNew, List<Opt> before) {
        if (before.isEmpty()) {
            return -1;
        }
        int end = Math.min(now.size(), firstNew + ECHO_WINDOW);
        for (int i = Math.max(0, firstNew); i < end; i++) {
            if (optionIndexFor(before, now.get(i).text()) >= 0) {
                return i;
            }
        }
        return -1;
    }

    /** The option whose text {@code text} reads as, or -1. */
    static int optionIndexFor(List<Opt> options, String text) {
        String folded = CoopConvoView.fold(text);
        if (folded.isEmpty()) {
            return -1;
        }
        for (int i = 0; i < options.size(); i++) {
            if (CoopConvoView.fold(options.get(i).text()).equals(folded)) {
                return i;
            }
        }
        return -1;
    }

    static int commonPrefix(List<Para> a, List<Para> b) {
        int n = Math.min(a.size(), b.size());
        int i = 0;
        while (i < n && a.get(i).equals(b.get(i))) {
            i++;
        }
        return i;
    }

    private static String name(String partnerName) {
        return partnerName == null || partnerName.isBlank() ? "Your partner" : partnerName;
    }
}
