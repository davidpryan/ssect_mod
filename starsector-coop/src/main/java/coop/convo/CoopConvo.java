package coop.convo;

import coop.net.CoopMessages;

import java.util.List;

/**
 * Archon track, <b>Listen in</b> (host rule {@code coop.listenIn}, on under Archon mode): while one
 * player is in a conversation (a bar visit, a contact, a mission talk, a market or planet dialog, a
 * fleet encounter), the other can open a read-only copy of it and watch it live: the text as it
 * comes, who is talking, the options, and which one the partner picks. Only the partner chooses; the
 * listener can point at an option, which flashes on the partner's screen with a line saying so.
 *
 * <p>Both players are both sides at once: {@link CoopConvoSpeaker} streams this player's own dialog,
 * {@link CoopConvoListener} follows the partner's. Three messages, all whole state or harmless to lose:
 * <ul>
 *   <li>{@code CONVO_VIEW} (speaker to listener): a header while nobody listens, the full view while
 *   the partner does. Coalesced, survives the drop edge, re-sent every few seconds.</li>
 *   <li>{@code CONVO_LISTEN} (listener to speaker): "I am listening to this conversation" or "I
 *   stopped". Coalesced, re-sent every few seconds while listening, dropped on a reconnect (the drop
 *   closed the copy); a speaker that stops hearing it goes back to headers.</li>
 *   <li>{@code CONVO_SUGGEST} (listener to speaker): a one-shot ping, dropped on a reconnect.</li>
 * </ul>
 * The clock is paused while either player has a dialog open (the owner's rule), so listening changes
 * nothing in the world; the copy holds the pause a moment longer, until it closes.
 *
 * <p>Pure apart from {@link Link} and {@link Engine}; {@link CoopConvoLive} is the game side.
 */
public final class CoopConvo {

    /** The wire, and the session facts the pump owns. */
    public interface Link {
        /** A live gameplay session with a connected partner. */
        boolean live();

        void send(CoopMessages.Type type, String body);

        String partnerName();
    }

    /** The game. */
    public interface Engine {
        /** Whether the rule is in force (Archon mode and {@code coop.listenIn}). */
        boolean policyOn();

        /** The key the notice names. */
        String keyName();

        /**
         * This player's open conversation, or null when none is open (one of the mod's own dialogs
         * does not count). {@code withText} false reads only the title and who is talking.
         */
        CoopConvoSpeaker.Snapshot readDialog(boolean withText);

        boolean localFree();

        boolean flashOption(int index, String text);

        void notice(String line);

        void feed(String line);

        void openMirror(CoopConvo convo);

        void closeMirror(String why);
    }

    /** How often this player's own dialog is read while the partner listens. */
    static final long POLL_LISTENED_MILLIS = 100L;
    /** And while nobody listens (headers only). */
    static final long POLL_IDLE_MILLIS = 500L;

    private static volatile CoopConvo installed;

    private final Link link;
    private final Engine engine;
    private final CoopConvoSpeaker speaker;
    private final CoopConvoListener listener = new CoopConvoListener();
    private long nextPollAt = Long.MIN_VALUE;
    private boolean wasOn;

    private final CoopConvoSpeaker.Out speakerOut = new CoopConvoSpeaker.Out() {
        @Override
        public void sendView(String body) {
            if (link.live()) {
                link.send(CoopMessages.Type.CONVO_VIEW, body);
            }
        }

        @Override
        public void notice(String line) {
            engine.notice(line);
        }

        @Override
        public boolean flashOption(int index, String text) {
            return engine.flashOption(index, text);
        }
    };

    private final CoopConvoListener.Out listenerOut = new CoopConvoListener.Out() {
        @Override
        public void sendListen(String body) {
            if (link.live()) {
                link.send(CoopMessages.Type.CONVO_LISTEN, body);
            }
        }

        @Override
        public void sendSuggest(String body) {
            if (link.live()) {
                link.send(CoopMessages.Type.CONVO_SUGGEST, body);
            }
        }

        @Override
        public void notice(String line) {
            engine.notice(line);
        }

        @Override
        public void feed(String line) {
            engine.feed(line);
        }

        @Override
        public void openMirror() {
            engine.openMirror(CoopConvo.this);
        }

        @Override
        public void closeMirror(String why) {
            engine.closeMirror(why);
        }

        @Override
        public boolean localFree() {
            return engine.localFree();
        }
    };

    /**
     * @param idPrefix starts this side's dialog ids; the live wiring passes the role and a random
     *                 token, so two sides (and two runs) never mint the same id
     */
    public CoopConvo(Link link, Engine engine, String idPrefix) {
        this.link = link;
        this.engine = engine;
        this.speaker = new CoopConvoSpeaker(idPrefix);
    }

    /** The instance the key, the copy and the agent bridge reach; null outside a session's pump. */
    public static CoopConvo current() {
        return installed;
    }

    public static void install(CoopConvo convo) {
        installed = convo;
    }

    /**
     * Per campaign frame. {@code partnerInBattle} is the battle bridge's word that the partner's game
     * is in a battle, which closes the copy: the battle needs the screen.
     */
    public void tick(long now, boolean partnerInBattle) {
        boolean live = link.live();
        boolean on = live && engine.policyOn();
        if (!on) {
            if (wasOn) {
                speaker.stop(speakerOut);
                listener.drop(live ? "Listen in was switched off." : "Lost the link to " + partnerName() + ".",
                        listenerOut);
                wasOn = false;
            }
            return;
        }
        if (!wasOn) {
            speaker.forceResend();
            wasOn = true;
        }
        listener.setKeyName(engine.keyName());
        if (nextPollAt == Long.MIN_VALUE || now >= nextPollAt) {
            boolean listened = speaker.listened();
            speaker.poll(engine.readDialog(listened), now, speakerOut);
            nextPollAt = now + (speaker.listened() ? POLL_LISTENED_MILLIS : POLL_IDLE_MILLIS);
        }
        listener.tick(now, true, partnerInBattle, link.partnerName(), listenerOut);
    }

    /** Inbound {@code CONVO_*}; the pump has already checked the session. */
    public void onMessage(CoopMessages.Type type, String body, long now) {
        if (!engine.policyOn()) {
            return;
        }
        switch (type) {
            case CONVO_VIEW -> listener.onView(CoopConvoView.decode(body), link.partnerName(), listenerOut);
            case CONVO_LISTEN -> {
                speaker.onListen(CoopConvoView.decodeListen(body), link.partnerName(), now, speakerOut);
                // Listening is read every 100 ms from here on, starting now.
                nextPollAt = Long.MIN_VALUE;
            }
            case CONVO_SUGGEST -> speaker.onSuggest(CoopConvoView.decodeSuggest(body), link.partnerName(), now,
                    speakerOut);
            default -> {
            }
        }
    }

    /** A resumed session: everything this side holds is sent again. */
    public void onResume() {
        speaker.forceResend();
        nextPollAt = Long.MIN_VALUE;
    }

    /** Session teardown or a dropped link: forget both sides and take the copy down; nothing is sent. */
    public void reset() {
        speaker.reset();
        listener.reset();
        wasOn = false;
        nextPollAt = Long.MIN_VALUE;
        engine.closeMirror("");
    }

    /** The Listen in key. Returns the line to show when nothing happened, or null. */
    public String pressListen(long now) {
        if (!link.live()) {
            return "Listen in needs a connected co-op partner.";
        }
        if (!engine.policyOn()) {
            return "Listen in is off (Coop Options, Archon mode).";
        }
        return listener.pressListen(now, link.partnerName(), listenerOut);
    }

    /** "Stop listening" in the copy. */
    public void stopListening() {
        listener.stop(listenerOut);
    }

    /** An option of the copy was clicked: point the partner at it. */
    public boolean suggest(int index, long now) {
        return listener.suggest(index, now, link.partnerName(), listenerOut);
    }

    /** Whether the rule is in force on this side (Archon mode and {@code coop.listenIn}). */
    public boolean ruleOn() {
        return engine.policyOn();
    }

    /** Whether the key does anything right now: a partner conversation to join, or one to leave. */
    public boolean keyWanted() {
        return link.live() && engine.policyOn() && (listener.available() || listener.listening());
    }

    /** The view the copy draws, or null while the first one is on its way. */
    public CoopConvoView mirrorView() {
        return listener.mirrorView();
    }

    public boolean listening() {
        return listener.listening();
    }

    public String partnerName() {
        String name = link.partnerName();
        return name == null || name.isBlank() ? "Your partner" : name;
    }

    // ---- agent bridge ------------------------------------------------------------------------------

    /** This player's own conversation as sent: full view, or null with none open. */
    public CoopConvoView ownView() {
        return speaker.current(true);
    }

    /** Whether the partner listens to this player's conversation. */
    public boolean partnerListening() {
        return speaker.listened();
    }

    public String lastSuggestionReceived() {
        return speaker.lastSuggestion();
    }

    /** The partner's conversation as last heard (header or full), or null. */
    public CoopConvoView partnerView() {
        return listener.partnerView();
    }

    public String listeningTo() {
        return listener.listeningTo();
    }

    public String lastEnd() {
        return listener.lastEnd();
    }

    /** The option texts of a view, for the bridge. */
    public static List<String> optionTexts(CoopConvoView view) {
        if (view == null) {
            return List.of();
        }
        return view.options().stream().map(CoopConvoView.Opt::text).toList();
    }
}
