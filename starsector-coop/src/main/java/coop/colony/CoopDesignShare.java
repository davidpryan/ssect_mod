package coop.colony;

import coop.campaign.CoopDelimited;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

/**
 * Archon track ({@code coop.sharedDesigns}): the refit screen's saved ship designs, the same on both
 * games.
 *
 * <p>The engine keeps them per base hull in {@code SavedVariantData}: four slots, each a stock
 * variant id, a design the player saved (a {@code HullVariantSpec} with an {@code svd_} id) or
 * nothing (read from RC9's bytecode; see {@code docs/starsector-runtime-limitations.md}). One section
 * per base hull, {@link CoopFactionShare.Merge#LATEST}: the slots as the player who changed them
 * last left them. A saved design keeps its id on both games, so a fleet member refitted from it reads
 * the same variant id on either side.
 *
 * <p>The recently-removed list beside each hull's slots stays each player's own: it is a convenience
 * of one player's screen, not a design.
 */
public final class CoopDesignShare implements CoopFactionShare.Source {

    /** Wire id. */
    public static final String ID = "design";
    /** Slots per hull ({@code SavedVariantData.MAX_VISIBLE} on RC9). */
    public static final int SLOTS = 4;

    /** What one slot holds. */
    public enum SlotKind {
        STOCK("stock"),
        CUSTOM("custom"),
        EMPTY("empty");

        public final String code;

        SlotKind(String code) {
            this.code = code;
        }

        static SlotKind of(String code) {
            for (SlotKind kind : values()) {
                if (kind.code.equals(code)) {
                    return kind;
                }
            }
            return null;
        }
    }

    /**
     * One slot.
     *
     * @param variantId the stock variant id, or the saved design's own id
     * @param detail    a saved design's loadout, an encoded {@code CoopShipDetail}; empty otherwise
     */
    public record Slot(SlotKind kind, String variantId, String detail) {
        public static final Slot EMPTY = new Slot(SlotKind.EMPTY, "", "");

        public Slot {
            kind = Objects.requireNonNull(kind, "kind");
            variantId = CoopDelimited.normalize(variantId);
            detail = CoopDelimited.normalize(detail);
        }

        public static Slot stock(String variantId) {
            return new Slot(SlotKind.STOCK, variantId, "");
        }

        public static Slot custom(String variantId, String detail) {
            return new Slot(SlotKind.CUSTOM, variantId, detail);
        }
    }

    /** Everything this reads and writes on the engine. */
    public interface Engine {
        /** Every base hull the engine holds slots for, each with exactly {@link #SLOTS} slots. */
        Map<String, List<Slot>> designs();

        /**
         * The slots the engine gives a hull nobody has touched (its stock goal variants), or null
         * when unknown. A hull still holding them is not sent, which keeps the first poll to the
         * hulls a player actually changed instead of every hull the game ever looked up.
         */
        List<Slot> defaults(String baseHullId);

        /** Writes one hull's slots. False when the engine could not take them. */
        boolean setDesigns(String baseHullId, List<Slot> slots);
    }

    private final Engine engine;
    private final BooleanSupplier enabled;
    /** Hulls sent or taken this session: still sent after going back to the stock slots. */
    private final Set<String> reported = new LinkedHashSet<>();

    public CoopDesignShare(Engine engine, BooleanSupplier enabled) {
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
        return CoopFactionShare.Merge.LATEST;
    }

    @Override
    public Map<String, String> read() {
        Map<String, List<Slot>> designs = engine.designs();
        if (designs == null) {
            return null;
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, List<Slot>> hull : new TreeMap<>(designs).entrySet()) {
            if (hull.getKey() == null || hull.getKey().isEmpty()) {
                continue;
            }
            String body = encode(hull.getValue());
            if (!reported.contains(hull.getKey())) {
                List<Slot> stock = engine.defaults(hull.getKey());
                if (stock != null && body.equals(encode(stock))) {
                    continue;
                }
                reported.add(hull.getKey());
            }
            out.put(hull.getKey(), body);
        }
        return out;
    }

    @Override
    public void reset() {
        reported.clear();
    }

    @Override
    public String apply(String key, String body) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        reported.add(key);
        List<Slot> wanted = decode(body);
        Map<String, List<Slot>> before = engine.designs();
        List<Slot> current = before == null ? null : before.get(key);
        if (current == null || !encode(current).equals(encode(wanted))) {
            if (!engine.setDesigns(key, wanted)) {
                return null;
            }
        }
        Map<String, List<Slot>> after = engine.designs();
        List<Slot> now = after == null ? null : after.get(key);
        return now == null ? null : encode(now);
    }

    /** A hull's slots as one body, padded or cut to {@link #SLOTS}. */
    public static String encode(List<Slot> slots) {
        List<String> lines = new ArrayList<>(SLOTS);
        for (int i = 0; i < SLOTS; i++) {
            Slot slot = slots != null && i < slots.size() && slots.get(i) != null ? slots.get(i) : Slot.EMPTY;
            lines.add(switch (slot.kind()) {
                case STOCK -> CoopFactionShare.line(Integer.toString(i), slot.kind().code, slot.variantId());
                case CUSTOM -> CoopFactionShare.line(Integer.toString(i), slot.kind().code, slot.variantId(),
                        slot.detail());
                case EMPTY -> CoopFactionShare.line(Integer.toString(i), slot.kind().code);
            });
        }
        return String.join("\n", lines);
    }

    /** The inverse of {@link #encode}; a malformed or missing slot reads as empty. */
    public static List<Slot> decode(String body) {
        List<Slot> slots = new ArrayList<>(SLOTS);
        for (int i = 0; i < SLOTS; i++) {
            slots.add(Slot.EMPTY);
        }
        for (String line : CoopFactionShare.lines(body)) {
            List<String> fields = CoopDelimited.split(line);
            if (fields.size() < 2) {
                continue;
            }
            int index;
            try {
                index = Integer.parseInt(fields.get(0));
            } catch (NumberFormatException ex) {
                continue;
            }
            SlotKind kind = SlotKind.of(fields.get(1));
            if (index < 0 || index >= SLOTS || kind == null) {
                continue;
            }
            Slot slot = switch (kind) {
                case STOCK -> fields.size() >= 3 && !fields.get(2).isEmpty() ? Slot.stock(fields.get(2)) : Slot.EMPTY;
                case CUSTOM -> fields.size() >= 4 && !fields.get(2).isEmpty() && !fields.get(3).isEmpty()
                        ? Slot.custom(fields.get(2), fields.get(3)) : Slot.EMPTY;
                case EMPTY -> Slot.EMPTY;
            };
            slots.set(index, slot);
        }
        return slots;
    }
}
