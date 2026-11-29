package coop.convo;

/**
 * Archon track, Listen in, the listening side: what this player knows of the partner's open
 * conversation, whether it is listening, and when its read-only copy opens and closes.
 *
 * <p>The partner's {@code CONVO_VIEW} headers say a conversation is going; this side posts one
 * "Press L to listen in" line per conversation, at a moment this player has nothing of its own open.
 * The key ({@link #pressListen}) sends {@code CONVO_LISTEN} and opens the copy; the partner then
 * streams the full view. The copy closes by itself when the conversation ends, when the partner goes
 * into a battle, when the rule is switched off or the session ends. Only the partner chooses: this
 * side can point at an option ({@link #suggest}), which the partner sees flash.
 *
 * <p>Pure: everything it does to the world goes through {@link Out}.
 */
final class CoopConvoListener {

    /** Everything the listener does outside itself. */
    interface Out {
        void sendListen(String body);

        void sendSuggest(String body);

        /** A short line over everything on this player's screen (the HUD notice). */
        void notice(String line);

        /** A line in the campaign message feed. */
        void feed(String line);

        /** Puts the read-only copy on screen (it waits its turn if another dialog is up). */
        void openMirror();

        /** Takes the copy down; {@code why} is its last line, or "" for none. */
        void closeMirror(String why);

        /** Whether this player has nothing of its own open: no dialog, menu or core screen. */
        boolean localFree();
    }

    /** {@code CONVO_LISTEN} is sent again this often while listening, for one lost on a reconnect. */
    static final long LISTEN_REFRESH_MILLIS = 5_000L;
    /** Suggestions closer together than this are not sent. */
    static final long SUGGEST_GAP_MILLIS = 400L;

    private CoopConvoView partner;
    private CoopConvoView full;
    private String listening;
    private String noticed;
    private long listenSentAt = Long.MIN_VALUE;
    private long lastSuggestAt = Long.MIN_VALUE;
    private String keyName = "L";
    private String lastEnd = "";

    /** The key the notice names; the live wiring sets the configured one. */
    void setKeyName(String keyName) {
        this.keyName = keyName == null || keyName.isBlank() ? "L" : keyName;
    }

    /** {@code CONVO_VIEW} from the partner. */
    void onView(CoopConvoView view, String partnerName, Out out) {
        if (view == null || view.dialogId().isEmpty()) {
            return;
        }
        if (!view.live()) {
            if (partner != null && partner.dialogId().equals(view.dialogId())) {
                partner = null;
            }
            if (view.dialogId().equals(listening)) {
                endListening(out, name(partnerName) + "'s conversation has ended.", false);
            }
            return;
        }
        if (partner != null && partner.dialogId().equals(view.dialogId()) && view.rev() < partner.rev()) {
            return;
        }
        partner = view;
        if (view.full() && view.dialogId().equals(listening)) {
            full = view;
        }
    }

    /**
     * Per frame. {@code on} is the rule in force with a live session; {@code partnerInBattle} closes
     * the copy, since a battle needs the screen.
     */
    void tick(long now, boolean on, boolean partnerInBattle, String partnerName, Out out) {
        if (!on) {
            if (listening != null) {
                endListening(out, "", true);
            }
            partner = null;
            full = null;
            return;
        }
        if (listening != null) {
            if (partner == null || !partner.dialogId().equals(listening)) {
                endListening(out, name(partnerName) + "'s conversation has ended.", false);
            } else if (partnerInBattle) {
                endListening(out, name(partnerName) + " went into battle.", true);
            } else if (listenSentAt == Long.MIN_VALUE || now - listenSentAt >= LISTEN_REFRESH_MILLIS) {
                out.sendListen(CoopConvoView.encodeListen(listening, true));
                listenSentAt = now;
            }
            return;
        }
        if (partner != null && !partner.dialogId().equals(noticed) && !partnerInBattle && out.localFree()) {
            noticed = partner.dialogId();
            out.feed(name(partnerName) + " is " + doing(partner) + ". Press " + keyName + " to listen in.");
        }
    }

    /**
     * The rule went off or the link dropped: the copy closes with {@code why} as its last line ("" for
     * none) and the partner's conversation is forgotten. The partner is told only when the link can
     * still carry it.
     */
    void drop(String why, Out out) {
        if (listening != null) {
            endListening(out, why == null ? "" : why, true);
        }
        partner = null;
        full = null;
    }

    /**
     * The Listen in key: starts listening, or stops when already listening. Returns the line to show
     * when nothing happened, or null when it acted.
     */
    String pressListen(long now, String partnerName, Out out) {
        if (listening != null) {
            stop(out);
            return null;
        }
        if (partner == null || !partner.live()) {
            return name(partnerName) + " is not in a conversation.";
        }
        if (!out.localFree()) {
            return "Close your own screen first.";
        }
        listening = partner.dialogId();
        noticed = listening;
        full = partner.full() ? partner : null;
        lastEnd = "";
        out.sendListen(CoopConvoView.encodeListen(listening, true));
        listenSentAt = now;
        out.openMirror();
        return null;
    }

    /** "Stop listening": this player closed the copy. */
    void stop(Out out) {
        if (listening == null) {
            return;
        }
        endListening(out, "", true);
    }

    /**
     * Points at option {@code index} of the copy on screen; true when a suggestion went out. Only an
     * enabled option of an open dialog can be suggested.
     */
    boolean suggest(int index, long now, String partnerName, Out out) {
        if (listening == null || full == null || full.state() != CoopConvoView.State.OPEN
                || index < 0 || index >= full.options().size()) {
            return false;
        }
        CoopConvoView.Opt opt = full.options().get(index);
        if (!opt.enabled()) {
            return false;
        }
        if (lastSuggestAt != Long.MIN_VALUE && now - lastSuggestAt < SUGGEST_GAP_MILLIS) {
            return false;
        }
        lastSuggestAt = now;
        out.sendSuggest(CoopConvoView.encodeSuggest(listening, index, opt.text()));
        out.notice("You suggested: " + opt.text() + ". Only " + name(partnerName) + " can choose.");
        return true;
    }

    /** Session teardown: forget everything, send nothing. */
    void reset() {
        partner = null;
        full = null;
        listening = null;
        noticed = null;
        listenSentAt = Long.MIN_VALUE;
    }

    /** The full view to draw, or null while the first one is on its way. */
    CoopConvoView mirrorView() {
        return listening == null ? null : full;
    }

    /** The partner's conversation as last heard (header or full), or null. */
    CoopConvoView partnerView() {
        return partner;
    }

    boolean listening() {
        return listening != null;
    }

    String listeningTo() {
        return listening;
    }

    /** Whether the key would start listening now. */
    boolean available() {
        return listening == null && partner != null && partner.live();
    }

    /** Why the last copy closed, for the agent bridge; "" while listening or before any. */
    String lastEnd() {
        return lastEnd;
    }

    // ---- internals -------------------------------------------------------------------------------

    private void endListening(Out out, String why, boolean tellPartner) {
        if (tellPartner) {
            out.sendListen(CoopConvoView.encodeListen(listening, false));
        }
        listening = null;
        full = null;
        listenSentAt = Long.MIN_VALUE;
        lastEnd = why.isEmpty() ? "stopped" : why;
        out.closeMirror(why);
        if (!why.isEmpty()) {
            out.notice(why);
        }
    }

    /** "talking to Ludd's Priest", "at Jangala", "trading at Jangala". */
    static String doing(CoopConvoView view) {
        String where = view.title().isBlank() ? "" : view.title();
        if (view.person() != null && !view.person().name().isBlank()) {
            return "talking to " + view.person().name() + (where.isEmpty() ? "" : " at " + where);
        }
        if (view.state() == CoopConvoView.State.SCREEN) {
            return "in a menu" + (where.isEmpty() ? "" : " at " + where);
        }
        return where.isEmpty() ? "in a conversation" : "in a conversation at " + where;
    }

    private static String name(String partnerName) {
        return partnerName == null || partnerName.isBlank() ? "Your partner" : partnerName;
    }
}
