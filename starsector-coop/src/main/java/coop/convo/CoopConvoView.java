package coop.convo;

import coop.campaign.CoopDelimited;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Archon track, Listen in: one player's open conversation as the partner's read-only copy shows it.
 * The {@code CONVO_VIEW} body.
 *
 * <p>Whole state, every time: a later view replaces an earlier one, so the transport may coalesce
 * them and a lost one is healed by the next. A <b>header</b> ({@code full == false}) carries only
 * what the partner needs for the "Press L to listen in" notice: which conversation, its title and
 * whether it is still going. A <b>full</b> view adds the text, the options and the last pick, and is
 * sent only while the partner is listening.
 *
 * <p>Text is a list of paragraphs in on-screen order. {@code textEpoch} changes whenever the text
 * panel stopped being an extension of what it was (it was cleared, or a paragraph above the last
 * changed); within one epoch, paragraph {@code i} of {@link #paras} is paragraph
 * {@code textBase + i} of the panel, so a long conversation sends only its tail.
 *
 * <p>The pick is the option the speaker chose last, counted in {@code pickSeq}: {@code pickIndex}
 * is its place in the <em>previous</em> option list (the one the listener has on screen), and
 * {@code pickPara} is the panel paragraph that echoes it, or -1 when the dialog does not echo picks.
 *
 * <p>Engine-free and pure.
 */
public record CoopConvoView(String dialogId,
                            int rev,
                            State state,
                            boolean full,
                            String title,
                            String screen,
                            String targetId,
                            Person person,
                            int textEpoch,
                            int textBase,
                            List<Para> paras,
                            List<Opt> options,
                            int pickSeq,
                            int pickIndex,
                            int pickPara,
                            String pickText) {

    /** First field of the header line; a body that does not start with it is from another build. */
    static final String VERSION = "CV1";

    /** Most paragraphs a full view carries (the tail of the panel). */
    public static final int MAX_PARAS = 80;
    /** Most characters of paragraph text a full view carries, summed. */
    public static final int MAX_TEXT_CHARS = 24_000;
    /** One paragraph longer than this is cut. */
    public static final int MAX_PARA_CHARS = 2_000;
    /** Most options a full view carries. */
    public static final int MAX_OPTIONS = 40;
    /** One option, title or name longer than this is cut. */
    public static final int MAX_LINE_CHARS = 300;

    /** Where the conversation is. */
    public enum State {
        /** The dialog is on screen. */
        OPEN,
        /** A core screen (trade, refit, fleet, ...) is open over the dialog. */
        SCREEN,
        /** The dialog has closed; the listener's copy ends. */
        ENDED;

        static State parse(String name) {
            for (State s : values()) {
                if (s.name().equals(name)) {
                    return s;
                }
            }
            return ENDED;
        }
    }

    /** One paragraph: its text and its base colour as {@code 0xRRGGBB}, or -1 for the panel default. */
    public record Para(String text, int rgb) {
        public Para {
            text = clip(text, MAX_PARA_CHARS);
        }
    }

    /** One option as the speaker sees it. */
    public record Opt(String text, boolean enabled) {
        public Opt {
            text = clip(text, MAX_LINE_CHARS);
        }
    }

    /**
     * Who the speaker is talking to. Ids are engine ids both installs share ({@code rankId},
     * {@code postId}, {@code factionId}, the portrait's sprite path); {@code rank} and {@code post}
     * are the speaker's display words, for a listener whose game lacks the id.
     */
    public record Person(String name, String rankId, String postId, String factionId, String portrait,
                         String rank, String post) {
        public Person {
            name = clip(name, MAX_LINE_CHARS);
            rankId = clip(rankId, MAX_LINE_CHARS);
            postId = clip(postId, MAX_LINE_CHARS);
            factionId = clip(factionId, MAX_LINE_CHARS);
            portrait = clip(portrait, MAX_LINE_CHARS);
            rank = clip(rank, MAX_LINE_CHARS);
            post = clip(post, MAX_LINE_CHARS);
        }

        /** Same person on screen: the listener re-draws the portrait only when this changes. */
        String key() {
            return name + '|' + portrait + '|' + factionId;
        }
    }

    public CoopConvoView {
        dialogId = dialogId == null ? "" : dialogId;
        state = state == null ? State.ENDED : state;
        title = clip(title, MAX_LINE_CHARS);
        screen = clip(screen, MAX_LINE_CHARS);
        targetId = clip(targetId, MAX_LINE_CHARS);
        paras = paras == null ? List.of() : List.copyOf(paras);
        options = options == null ? List.of() : List.copyOf(options);
        pickText = clip(pickText, MAX_LINE_CHARS);
        textBase = Math.max(0, textBase);
    }

    /** A header for {@code dialogId}: title and state only. */
    public static CoopConvoView header(String dialogId, int rev, State state, String title, String screen,
                                       String targetId, Person person) {
        return new CoopConvoView(dialogId, rev, state, false, title, screen, targetId, person, 0, 0,
                List.of(), List.of(), 0, -1, -1, "");
    }

    /** "The conversation {@code dialogId} is over." */
    public static CoopConvoView ended(String dialogId, int rev) {
        return header(dialogId, rev, State.ENDED, "", "", "", null);
    }

    /** This view without its text and options. */
    public CoopConvoView asHeader() {
        return full ? header(dialogId, rev, state, title, screen, targetId, person) : this;
    }

    /** Whether the conversation is still going. */
    public boolean live() {
        return state != State.ENDED && !dialogId.isEmpty();
    }

    /** The paragraph at panel index {@code index} within this view's epoch, or null when not carried. */
    public Para paraAt(int index) {
        int i = index - textBase;
        return i < 0 || i >= paras.size() ? null : paras.get(i);
    }

    /** How many paragraphs the panel holds: {@code textBase} plus the ones carried. */
    public int paraCount() {
        return textBase + paras.size();
    }

    // ---- wire ------------------------------------------------------------------------------------

    /** The {@code CONVO_VIEW} body. */
    public String encode() {
        StringBuilder out = new StringBuilder(256);
        out.append(VERSION).append('|').append(CoopDelimited.field(dialogId))
                .append('|').append(rev)
                .append('|').append(state.name())
                .append('|').append(full ? '1' : '0')
                .append('|').append(CoopDelimited.field(title))
                .append('|').append(CoopDelimited.field(screen))
                .append('|').append(CoopDelimited.field(targetId))
                .append('|').append(textEpoch)
                .append('|').append(textBase)
                .append('|').append(pickSeq)
                .append('|').append(pickIndex)
                .append('|').append(pickPara)
                .append('|').append(CoopDelimited.field(pickText));
        if (person != null) {
            out.append("\nW|").append(CoopDelimited.field(person.name()))
                    .append('|').append(CoopDelimited.field(person.rankId()))
                    .append('|').append(CoopDelimited.field(person.postId()))
                    .append('|').append(CoopDelimited.field(person.factionId()))
                    .append('|').append(CoopDelimited.field(person.portrait()))
                    .append('|').append(CoopDelimited.field(person.rank()))
                    .append('|').append(CoopDelimited.field(person.post()));
        }
        if (full) {
            for (Para para : paras) {
                out.append("\nP|").append(para.rgb() < 0 ? "-" : Integer.toHexString(para.rgb() & 0xFFFFFF))
                        .append('|').append(CoopDelimited.field(para.text()));
            }
            for (Opt opt : options) {
                out.append("\nO|").append(opt.enabled() ? '1' : '0')
                        .append('|').append(CoopDelimited.field(opt.text()));
            }
        }
        return out.toString();
    }

    /**
     * Reads a {@code CONVO_VIEW} body; null for one this build cannot read (another version, a
     * damaged line), which the caller drops.
     */
    public static CoopConvoView decode(String body) {
        if (body == null || body.isEmpty()) {
            return null;
        }
        try {
            String[] lines = body.split("\n", -1);
            List<String> head = CoopDelimited.split(lines[0]);
            if (head.size() < 14 || !VERSION.equals(head.get(0))) {
                return null;
            }
            Person person = null;
            List<Para> paras = new ArrayList<>();
            List<Opt> options = new ArrayList<>();
            for (int i = 1; i < lines.length; i++) {
                List<String> f = CoopDelimited.split(lines[i]);
                if (f.isEmpty()) {
                    continue;
                }
                switch (f.get(0)) {
                    case "W" -> {
                        if (f.size() >= 8) {
                            person = new Person(f.get(1), f.get(2), f.get(3), f.get(4), f.get(5), f.get(6), f.get(7));
                        }
                    }
                    case "P" -> {
                        if (f.size() >= 3 && paras.size() < MAX_PARAS) {
                            String rgb = f.get(1);
                            paras.add(new Para(f.get(2), "-".equals(rgb) ? -1 : Integer.parseInt(rgb, 16) & 0xFFFFFF));
                        }
                    }
                    case "O" -> {
                        if (f.size() >= 3 && options.size() < MAX_OPTIONS) {
                            options.add(new Opt(f.get(2), "1".equals(f.get(1))));
                        }
                    }
                    default -> {
                        // A line kind from a newer build: skipped, the rest still reads.
                    }
                }
            }
            return new CoopConvoView(head.get(1), Integer.parseInt(head.get(2)), State.parse(head.get(3)),
                    "1".equals(head.get(4)), head.get(5), head.get(6), head.get(7), person,
                    Integer.parseInt(head.get(8)), Integer.parseInt(head.get(9)),
                    paras, options, Integer.parseInt(head.get(10)), Integer.parseInt(head.get(11)),
                    Integer.parseInt(head.get(12)), head.get(13));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** {@code CONVO_LISTEN} body: "I am listening to {@code dialogId}" or "I stopped". */
    public static String encodeListen(String dialogId, boolean on) {
        return "CL1|" + CoopDelimited.field(dialogId) + '|' + (on ? '1' : '0');
    }

    /** A decoded {@code CONVO_LISTEN}. */
    public record Listen(String dialogId, boolean on) {
    }

    /** Null for a body this build cannot read. */
    public static Listen decodeListen(String body) {
        try {
            List<String> f = CoopDelimited.split(body);
            if (f.size() < 3 || !"CL1".equals(f.get(0))) {
                return null;
            }
            return new Listen(f.get(1), "1".equals(f.get(2)));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** {@code CONVO_SUGGEST} body: the listener points at option {@code index}, reading {@code text}. */
    public static String encodeSuggest(String dialogId, int index, String text) {
        return "CS1|" + CoopDelimited.field(dialogId) + '|' + index + '|' + CoopDelimited.field(clip(text, MAX_LINE_CHARS));
    }

    /** A decoded {@code CONVO_SUGGEST}. */
    public record Suggest(String dialogId, int index, String text) {
    }

    /** Null for a body this build cannot read. */
    public static Suggest decodeSuggest(String body) {
        try {
            List<String> f = CoopDelimited.split(body);
            if (f.size() < 4 || !"CS1".equals(f.get(0))) {
                return null;
            }
            return new Suggest(f.get(1), Integer.parseInt(f.get(2)), f.get(3));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    // ---- text helpers ----------------------------------------------------------------------------

    /** {@code text} cut to {@code max} characters, never null. */
    static String clip(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, Math.max(0, max - 2)) + "..";
    }

    /**
     * The words an option button and its echoed paragraph share: trimmed, case folded, and with a
     * leading shortcut number ("1. ") dropped. Used to tell which option a new paragraph repeats.
     */
    static String fold(String text) {
        if (text == null) {
            return "";
        }
        String t = text.trim();
        int dot = t.indexOf(". ");
        if (dot > 0 && dot <= 2 && allDigits(t, 0, dot)) {
            t = t.substring(dot + 2).trim();
        }
        return t.toLowerCase(Locale.ROOT);
    }

    private static boolean allDigits(String text, int from, int to) {
        for (int i = from; i < to; i++) {
            if (!Character.isDigit(text.charAt(i))) {
                return false;
            }
        }
        return to > from;
    }
}
