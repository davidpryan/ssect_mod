package coop.colony;

import coop.campaign.CoopDelimited;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;

/**
 * Archon track ({@code coop.sharedBlueprints}): one set of known blueprints for the shared faction.
 *
 * <p>Two sections:
 * <ul>
 *   <li>{@code known}, {@link CoopFactionShare.Merge#MERGE}: every ship, weapon, fighter, industry and
 *   hull mod the player faction knows, plus the hull mods the player character has learned from a
 *   modspec. A union: learning on either side teaches both, and nothing is ever forgotten by a sync
 *   (vanilla re-adds a faction file's blueprints on every load anyway, and no vanilla screen forgets
 *   one).</li>
 *   <li>{@code priority}, {@link CoopFactionShare.Merge#LATEST}: the Doctrine and Blueprints screen's
 *   priority marks and its four auto-enable switches, as the player who changed them last left them.</li>
 * </ul>
 *
 * <p>Vanilla's {@code Faction.addKnownShip} marks a newly learned ship as a priority when
 * auto-enable is on (read from RC9's {@code Faction} bytecode). Both games hold the same switches, so
 * both mark it, and the priority section stays equal without a second message.
 */
public final class CoopBlueprintShare implements CoopFactionShare.Source {

    /** Wire id. */
    public static final String ID = "bp";
    public static final String KNOWN = "known";
    public static final String PRIORITY = "priority";

    /** One kind of blueprint. The code is the first field of each body line. */
    public enum Kind {
        SHIP("s", true),
        WEAPON("w", true),
        FIGHTER("f", true),
        HULLMOD("m", true),
        INDUSTRY("i", false),
        /** Learned by the player character from a modspec ({@code CharacterDataAPI.getHullMods}). */
        CHARACTER_HULLMOD("c", false);

        public final String code;
        /** Whether the kind has priority marks and an auto-enable switch. */
        public final boolean prioritised;

        Kind(String code, boolean prioritised) {
            this.code = code;
            this.prioritised = prioritised;
        }

        static Kind of(String code) {
            for (Kind kind : values()) {
                if (kind.code.equals(code)) {
                    return kind;
                }
            }
            return null;
        }
    }

    /**
     * Everything this reads and writes on the engine. Implementations must not throw for an unknown id.
     * {@link #known} and {@link #priority} return null while there is no player faction to read (no
     * campaign loaded), so an empty set always means an empty set.
     */
    public interface Engine {
        Set<String> known(Kind kind);

        /** Teaches one blueprint. False when the engine refused it (an id this install does not have). */
        boolean learn(Kind kind, String id);

        Set<String> priority(Kind kind);

        void setPriority(Kind kind, String id, boolean on);

        boolean autoEnable(Kind kind);

        void setAutoEnable(Kind kind, boolean on);
    }

    private final Engine engine;
    private final BooleanSupplier enabled;

    public CoopBlueprintShare(Engine engine, BooleanSupplier enabled) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.enabled = Objects.requireNonNull(enabled, "enabled");
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean enabled() {
        return enabled.getAsBoolean();
    }

    @Override
    public CoopFactionShare.Merge merge(String key) {
        return KNOWN.equals(key) ? CoopFactionShare.Merge.MERGE : CoopFactionShare.Merge.LATEST;
    }

    @Override
    public Map<String, String> read() {
        String known = knownBody();
        String priority = priorityBody();
        if (known == null || priority == null) {
            return null;
        }
        Map<String, String> out = new LinkedHashMap<>();
        out.put(KNOWN, known);
        out.put(PRIORITY, priority);
        return out;
    }

    @Override
    public String apply(String key, String body) {
        if (KNOWN.equals(key)) {
            return applyKnown(body);
        }
        if (PRIORITY.equals(key)) {
            return applyPriority(body);
        }
        return null;
    }

    /** Null while the engine cannot be read. */
    String knownBody() {
        List<String> lines = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            Set<String> known = engine.known(kind);
            if (known == null) {
                return null;
            }
            for (String id : sorted(known)) {
                lines.add(CoopFactionShare.line(kind.code, id));
            }
        }
        return String.join("\n", lines);
    }

    /** Null while the engine cannot be read. */
    String priorityBody() {
        List<String> lines = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            if (!kind.prioritised) {
                continue;
            }
            Set<String> priority = engine.priority(kind);
            if (priority == null) {
                return null;
            }
            lines.add(CoopFactionShare.line("auto", kind.code, engine.autoEnable(kind) ? "1" : "0"));
            for (String id : sorted(priority)) {
                lines.add(CoopFactionShare.line(kind.code, id));
            }
        }
        return String.join("\n", lines);
    }

    private String applyKnown(String body) {
        if (knownBody() == null) {
            return null;
        }
        for (String line : CoopFactionShare.lines(body)) {
            List<String> fields = CoopDelimited.split(line);
            if (fields.size() != 2) {
                continue;
            }
            Kind kind = Kind.of(fields.get(0));
            String id = fields.get(1);
            Set<String> known = engine.known(kind == null ? Kind.SHIP : kind);
            if (kind == null || id.isEmpty() || known == null || known.contains(id)) {
                continue;
            }
            // An id this install does not have (a mod only the partner runs) is skipped, not retried:
            // it can never apply here, and the union with it missing is the best both can hold.
            engine.learn(kind, id);
        }
        return knownBody();
    }

    private String applyPriority(String body) {
        if (priorityBody() == null) {
            return null;
        }
        Map<Kind, Set<String>> wanted = new LinkedHashMap<>();
        Map<Kind, Boolean> auto = new LinkedHashMap<>();
        for (Kind kind : Kind.values()) {
            if (kind.prioritised) {
                wanted.put(kind, new TreeSet<>());
            }
        }
        for (String line : CoopFactionShare.lines(body)) {
            List<String> fields = CoopDelimited.split(line);
            if (fields.size() == 3 && "auto".equals(fields.get(0))) {
                Kind kind = Kind.of(fields.get(1));
                if (kind != null && kind.prioritised) {
                    auto.put(kind, "1".equals(fields.get(2)));
                }
            } else if (fields.size() == 2) {
                Kind kind = Kind.of(fields.get(0));
                if (kind != null && kind.prioritised && !fields.get(1).isEmpty()) {
                    wanted.get(kind).add(fields.get(1));
                }
            }
        }
        for (Map.Entry<Kind, Set<String>> entry : wanted.entrySet()) {
            Kind kind = entry.getKey();
            Boolean on = auto.get(kind);
            if (on != null && on != engine.autoEnable(kind)) {
                engine.setAutoEnable(kind, on);
            }
            Set<String> held = engine.priority(kind);
            if (held == null) {
                return null;
            }
            Set<String> current = new TreeSet<>(held);
            for (String id : current) {
                if (!entry.getValue().contains(id)) {
                    engine.setPriority(kind, id, false);
                }
            }
            for (String id : entry.getValue()) {
                if (!current.contains(id)) {
                    engine.setPriority(kind, id, true);
                }
            }
        }
        return priorityBody();
    }

    private static List<String> sorted(Set<String> ids) {
        List<String> out = new ArrayList<>();
        if (ids == null) {
            return out;
        }
        for (String id : new TreeSet<>(ids)) {
            if (id != null && !id.isEmpty()) {
                out.add(id);
            }
        }
        return out;
    }
}
