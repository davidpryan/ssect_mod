package coop.colony;

import coop.campaign.CoopDelimited;
import coop.handshake.CoopChecksum;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Archon track ({@code coop.sharedCrisisMeter}): the host's colony crisis meter as plain data, for the
 * guest's read-only copy ({@link CoopCrisisMeterIntel}).
 *
 * <p><b>Why a copy and not a second meter.</b> Vanilla's colony crisis meter
 * ({@code HostileActivityEventIntel}) is a simulation: its progress rolls crises, spawns raids and
 * expeditions. Since the faction became shared, the guest has colonies too, so vanilla would hand the
 * guest a meter of its own; the Phase 13 suppressor ends it ({@code CoopNpcFleetSuppressor}), because
 * two meters would mean two sets of crises. That left the guest, who co-owns the colonies, with no view
 * of what is coming. This record is that view: what the host's meter shows, read on the host and drawn
 * on the guest, with nothing on the guest able to act on it. The attacks a crisis launches already
 * reach the guest as expedition warnings and replicated fleets.
 *
 * <p><b>Wire shape.</b> It rides {@code EXPEDITION_WARNING} as an optional {@code crisis} field next to
 * the warning set, so it shares that message's reliable resend, session-edge rebroadcast and guest
 * reconcile. The blob is newline-separated lines whose first field names the line: {@code M} (the
 * meter: progress, maximum, change per month), {@code S} (a stage: id, the progress it fires at,
 * whether it was reached, the threat it rolled), {@code F} (a factor: description, points, one-time)
 * and {@code D} (a system: name, danger, main threats). Fields go through {@link CoopDelimited}. The
 * empty string means "no meter" (the host has no colonies yet, or the rule is off) and clears the
 * guest's copy.
 *
 * <p>Pure: no game types, so the codec and the text the page shows are unit-tested.
 */
public record CoopCrisisMeter(int progress, int maxProgress, int monthly, List<Stage> stages,
                              List<Factor> factors, List<SystemDanger> systems) {

    /** Most stages, factors and systems a blob carries; vanilla shows four systems. */
    public static final int MAX_STAGES = 12;
    public static final int MAX_FACTORS = 16;
    public static final int MAX_SYSTEMS = 4;
    /** Longest text field kept, so one odd description cannot grow the message without bound. */
    public static final int MAX_TEXT = 160;

    private static final char RECORD_SEPARATOR = '\n';
    private static final String FIELD_SEPARATOR = "|";

    /** One stage on the meter, at the progress it fires at. */
    public record Stage(String id, int at, boolean reached, String threat) {
        public Stage {
            id = clip(id);
            threat = clip(threat);
            at = Math.max(0, at);
        }
    }

    /** One line of the meter's factor table: what pushes it up or down, and by how much. */
    public record Factor(String desc, int points, boolean oneTime) {
        public Factor {
            desc = clip(desc);
        }
    }

    /** One of the hardest-hit systems: its name, the danger level and the main threats there. */
    public record SystemDanger(String system, String danger, String threats) {
        public SystemDanger {
            system = clip(system);
            danger = clip(danger);
            threats = clip(threats);
        }
    }

    public CoopCrisisMeter {
        maxProgress = Math.max(0, maxProgress);
        progress = Math.max(0, progress);
        stages = capped(stages, MAX_STAGES);
        factors = capped(factors, MAX_FACTORS);
        systems = capped(systems, MAX_SYSTEMS);
    }

    // ---- Codec -------------------------------------------------------------------------------------

    public String encode() {
        List<String> lines = new ArrayList<>();
        lines.add(line("M", String.valueOf(progress), String.valueOf(maxProgress), String.valueOf(monthly)));
        for (Stage stage : stages) {
            lines.add(line("S", stage.id(), String.valueOf(stage.at()), stage.reached() ? "1" : "0",
                    stage.threat()));
        }
        for (Factor factor : factors) {
            lines.add(line("F", factor.desc(), String.valueOf(factor.points()), factor.oneTime() ? "1" : "0"));
        }
        for (SystemDanger system : systems) {
            lines.add(line("D", system.system(), system.danger(), system.threats()));
        }
        return String.join(String.valueOf(RECORD_SEPARATOR), lines);
    }

    /** {@code null} for the empty blob ("no meter"). Throws on a blob that is not a meter. */
    public static CoopCrisisMeter decode(String encoded) {
        Objects.requireNonNull(encoded, "encoded");
        if (encoded.isEmpty()) {
            return null;
        }
        int progress = -1;
        int max = 0;
        int monthly = 0;
        List<Stage> stages = new ArrayList<>();
        List<Factor> factors = new ArrayList<>();
        List<SystemDanger> systems = new ArrayList<>();
        for (String raw : encoded.split(String.valueOf(RECORD_SEPARATOR), -1)) {
            List<String> fields = CoopDelimited.split(raw);
            if (fields.isEmpty()) {
                continue;
            }
            switch (fields.get(0)) {
                case "M" -> {
                    need(fields, 4);
                    progress = parseInt(fields.get(1));
                    max = parseInt(fields.get(2));
                    monthly = parseInt(fields.get(3));
                }
                case "S" -> {
                    need(fields, 5);
                    stages.add(new Stage(fields.get(1), parseInt(fields.get(2)), "1".equals(fields.get(3)),
                            fields.get(4)));
                }
                case "F" -> {
                    need(fields, 4);
                    factors.add(new Factor(fields.get(1), parseInt(fields.get(2)), "1".equals(fields.get(3))));
                }
                case "D" -> {
                    need(fields, 4);
                    systems.add(new SystemDanger(fields.get(1), fields.get(2), fields.get(3)));
                }
                // A line kind a newer host added: skipped, so the rest of the meter still shows.
                default -> { }
            }
        }
        if (progress < 0) {
            throw new IllegalArgumentException("A crisis meter blob without its M line");
        }
        return new CoopCrisisMeter(progress, max, monthly, stages, factors, systems);
    }

    /** The blob's hash; the host resends only when it changes. "" for no meter. */
    public static String hashOf(String encoded) {
        return encoded == null || encoded.isEmpty() ? "" : CoopChecksum.sha256Text(encoded);
    }

    // ---- What the guest's page says ------------------------------------------------------------------

    /** How the meter moves this month: "Rising by 25 a month.", "Falling by 5 a month." or still. */
    public String monthlyLine() {
        if (monthly > 0) {
            return "Rising by " + monthly + " a month.";
        }
        if (monthly < 0) {
            return "Falling by " + (-monthly) + " a month.";
        }
        return "Not moving this month.";
    }

    /** The stages still ahead of the current progress, nearest first, as lines the page prints. */
    public List<String> upcomingLines() {
        List<Stage> ahead = new ArrayList<>();
        for (Stage stage : stages) {
            if (stage.at() > progress && !stageLabel(stage.id()).isEmpty()) {
                ahead.add(stage);
            }
        }
        ahead.sort((a, b) -> Integer.compare(a.at(), b.at()));
        List<String> lines = new ArrayList<>();
        for (Stage stage : ahead) {
            String line = "At " + stage.at() + ": " + stageLabel(stage.id());
            if (!stage.threat().isEmpty()) {
                line += " (" + stage.threat() + ")";
            }
            lines.add(line + ".");
        }
        return lines;
    }

    /** The factor lines, monthly first then one-time, each as "+10 Pirate activity". */
    public List<String> factorLines(boolean oneTime) {
        List<String> lines = new ArrayList<>();
        for (Factor factor : factors) {
            if (factor.oneTime() == oneTime && !factor.desc().isEmpty()) {
                lines.add(signed(factor.points()) + "  " + factor.desc());
            }
        }
        return lines;
    }

    /** The hardest-hit systems, each as "Corvus: high danger. Pirates, Luddic Path". */
    public List<String> systemLines() {
        List<String> lines = new ArrayList<>();
        for (SystemDanger system : systems) {
            if (system.system().isEmpty()) {
                continue;
            }
            StringBuilder line = new StringBuilder(system.system());
            if (!system.danger().isEmpty()) {
                line.append(": ").append(system.danger().toLowerCase(Locale.ROOT)).append(" danger");
            }
            if (!system.threats().isEmpty()) {
                line.append(system.danger().isEmpty() ? ": " : ". ").append(system.threats());
            }
            lines.add(line.toString());
        }
        return lines;
    }

    /**
     * What a vanilla stage means, in the words the page uses. Vanilla's meter has three: {@code START}
     * at 0 (not shown), {@code MINOR_EVENT} and {@code HA_EVENT}. Another id (a mod's stage) is shown
     * by its own name.
     */
    public static String stageLabel(String id) {
        String raw = id == null ? "" : id.trim();
        return switch (raw) {
            case "", "START" -> "";
            case "MINOR_EVENT" -> "a minor crisis event";
            case "HA_EVENT" -> "a major crisis";
            default -> raw.toLowerCase(Locale.ROOT).replace('_', ' ');
        };
    }

    static String signed(int points) {
        return points > 0 ? "+" + points : String.valueOf(points);
    }

    // ---- Helpers ---------------------------------------------------------------------------------

    private static String line(String kind, String... fields) {
        StringBuilder line = new StringBuilder(kind);
        for (String field : fields) {
            line.append(FIELD_SEPARATOR).append(CoopDelimited.field(field));
        }
        return line.toString();
    }

    private static void need(List<String> fields, int count) {
        if (fields.size() < count) {
            throw new IllegalArgumentException("Crisis meter line " + fields.get(0) + " has " + fields.size()
                    + " fields, expected " + count);
        }
    }

    private static int parseInt(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Malformed crisis meter number: " + raw, ex);
        }
    }

    static String clip(String value) {
        String text = CoopDelimited.normalize(value).trim();
        return text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT);
    }

    private static <T> List<T> capped(List<T> values, int max) {
        List<T> out = new ArrayList<>();
        if (values != null) {
            for (T value : values) {
                if (value != null && out.size() < max) {
                    out.add(value);
                }
            }
        }
        return List.copyOf(out);
    }
}
