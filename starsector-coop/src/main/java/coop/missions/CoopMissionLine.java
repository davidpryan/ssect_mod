package coop.missions;

import coop.campaign.CoopDelimited;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Archon track, shared missions: one line of an intel entry's text as the owner's game rendered it,
 * captured by {@link CoopTextTooltip} and drawn again on the partner's intel screen by
 * {@link CoopSharedMissionIntel}.
 *
 * <p>The text is final (vanilla's {@code %s} placeholders already filled in); {@link #highlights()}
 * are the substrings vanilla drew in the highlight colour, so the partner's copy marks the same
 * words. Primitive strings only: a line travels inside {@code MISSION_SET} and is kept in the
 * partner's save inside the mirror entry.
 */
public record CoopMissionLine(Kind kind, String text, List<String> highlights) {

    /** How vanilla added the line; the partner's copy uses the matching tooltip call. */
    public enum Kind {
        TITLE,
        HEADING,
        PARA,
        /** A paragraph vanilla wrote in bulleted-list mode; the text carries no bullet prefix. */
        BULLET,
        /** A label/value pair from a grid, already joined as "label: value". */
        GRID;

        static Kind parse(String raw) {
            try {
                return Kind.valueOf(raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return PARA;
            }
        }
    }

    /** Longest line kept; vanilla's longest mission paragraphs are a few hundred characters. */
    public static final int MAX_TEXT = 600;
    /** Highlights kept per line. */
    public static final int MAX_HIGHLIGHTS = 8;

    public CoopMissionLine {
        kind = kind == null ? Kind.PARA : kind;
        text = clip(CoopDelimited.normalize(text), MAX_TEXT);
        List<String> kept = new ArrayList<>();
        if (highlights != null) {
            for (String h : highlights) {
                if (h != null && !h.isEmpty() && kept.size() < MAX_HIGHLIGHTS) {
                    kept.add(clip(h, MAX_TEXT));
                }
            }
        }
        highlights = List.copyOf(kept);
    }

    public static CoopMissionLine para(String text, String... highlights) {
        return new CoopMissionLine(Kind.PARA, text, highlights == null ? List.of() : List.of(highlights));
    }

    static String clip(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }

    /** One line: kind, text, then each highlight, {@code |} separated. */
    String encode() {
        StringBuilder out = new StringBuilder(text.length() + 16);
        out.append(kind.name()).append('|').append(CoopDelimited.field(text));
        for (String h : highlights) {
            out.append('|').append(CoopDelimited.field(h));
        }
        return out.toString();
    }

    static CoopMissionLine decode(String line) {
        List<String> f = CoopDelimited.split(Objects.requireNonNull(line, "line"));
        Kind kind = Kind.parse(f.get(0));
        String text = f.size() > 1 ? f.get(1) : "";
        return new CoopMissionLine(kind, text, f.size() > 2 ? f.subList(2, f.size()) : List.of());
    }

    /** A list of lines as one string: lines newline-joined, each line's fields escaped. */
    public static String encodeAll(Collection<CoopMissionLine> lines) {
        if (lines == null || lines.isEmpty()) {
            return "";
        }
        List<String> out = new ArrayList<>(lines.size());
        for (CoopMissionLine line : lines) {
            if (line != null) {
                out.add(line.encode());
            }
        }
        return String.join("\n", out);
    }

    public static List<CoopMissionLine> decodeAll(String blob) {
        List<CoopMissionLine> lines = new ArrayList<>();
        if (blob == null || blob.isEmpty()) {
            return lines;
        }
        for (String line : blob.split("\n", -1)) {
            if (!line.isEmpty()) {
                lines.add(decode(line));
            }
        }
        return lines;
    }

    /**
     * Vanilla's {@code addPara(format, pad, color, highlights...)}: each {@code %s} takes the next
     * highlight in order and {@code %%} is a literal percent. Anything else stays as written, so a
     * format with a stray {@code %} cannot throw the way {@code String.format} would.
     */
    public static String fill(String format, String... args) {
        if (format == null) {
            return "";
        }
        if (args == null || args.length == 0) {
            return format;
        }
        StringBuilder out = new StringBuilder(format.length() + 16);
        int next = 0;
        for (int i = 0; i < format.length(); i++) {
            char c = format.charAt(i);
            if (c == '%' && i + 1 < format.length()) {
                char n = format.charAt(i + 1);
                if (n == 's') {
                    out.append(next < args.length && args[next] != null ? args[next] : "");
                    next++;
                    i++;
                    continue;
                }
                if (n == '%') {
                    out.append('%');
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }
}
