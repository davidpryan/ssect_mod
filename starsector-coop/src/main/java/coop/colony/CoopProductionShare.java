package coop.colony;

import coop.campaign.CoopDelimited;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Archon track ({@code coop.sharedProduction}): one custom production order book for the shared
 * faction, produced once.
 *
 * <h2>The gap this closes</h2>
 *
 * <p>Vanilla runs custom production in {@code CoreScript.doCustomProduction} at every month end, on
 * every engine. Without this, each player's orders were produced by their own game and delivered to
 * their own copy of the gathering point's storage, but storage is host-canonical (Phase 32), so the
 * guest's deliveries were replaced by the host's copy the next time anyone opened it: paid for, then
 * lost.
 *
 * <h2>Model</h2>
 *
 * <p>One section, {@code orders}, {@link CoopFactionShare.Merge#LATEST}: the gathering point and the
 * order lines (type, spec id, quantity) in the engine's order. Either player edits it on the custom
 * production screen and the other's game takes it. At month end only the host's game produces:
 * {@link CoopProductionHold} empties the guest's gathering point for the one vanilla call, which
 * makes {@code doCustomProduction} return before it produces or charges anything (its first line).
 * The host's game produces the shared book into the shared storage and charges it once; with the
 * shared treasury that charge reaches both wallets, without it the host pays.
 *
 * <p>Build progress is not shipped: a line's remaining build time is kept by the engine itself
 * ({@code FactionProduction} moves a removed line to its {@code interrupted} list for 30 days and
 * {@code addItem} takes it back), and only the host's progress decides what gets produced.
 */
public final class CoopProductionShare implements CoopFactionShare.Source {

    /** Wire id. */
    public static final String ID = "prod";
    public static final String ORDERS = "orders";

    /** One order line. {@code type} is the {@code FactionProductionAPI.ProductionItemType} name. */
    public record Order(String type, String specId, int quantity) {
        public Order {
            type = CoopDelimited.normalize(type);
            specId = CoopDelimited.normalize(specId);
        }
    }

    /** The order book. */
    public record Book(String gatheringPointId, List<Order> orders) {
        public Book {
            gatheringPointId = CoopDelimited.normalize(gatheringPointId);
            orders = List.copyOf(orders == null ? List.of() : orders);
        }
    }

    /** Everything this reads and writes on the engine. */
    public interface Engine {
        /** Null when there is no player faction to read. */
        Book book();

        /** Replaces the order book. False when the engine could not take it. */
        boolean setBook(Book book);
    }

    private final Engine engine;
    private final BooleanSupplier enabled;

    public CoopProductionShare(Engine engine, BooleanSupplier enabled) {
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
        Book book = engine.book();
        if (book == null) {
            return null;
        }
        Map<String, String> out = new LinkedHashMap<>();
        out.put(ORDERS, encode(book));
        return out;
    }

    @Override
    public String apply(String key, String body) {
        if (!ORDERS.equals(key)) {
            return null;
        }
        Book wanted = decode(body);
        Book current = engine.book();
        if (current == null) {
            return null;
        }
        if (!encode(current).equals(encode(wanted)) && !engine.setBook(wanted)) {
            return null;
        }
        Book after = engine.book();
        return after == null ? null : encode(after);
    }

    public static String encode(Book book) {
        List<String> lines = new ArrayList<>();
        lines.add(CoopFactionShare.line("gp", book.gatheringPointId()));
        for (Order order : book.orders()) {
            if (order.specId().isEmpty() || order.quantity() <= 0) {
                continue;
            }
            lines.add(CoopFactionShare.line("o", order.type(), order.specId(), Integer.toString(order.quantity())));
        }
        return String.join("\n", lines);
    }

    /** The inverse of {@link #encode}; malformed lines are skipped. */
    public static Book decode(String body) {
        String gatheringPoint = "";
        List<Order> orders = new ArrayList<>();
        for (String line : CoopFactionShare.lines(body)) {
            List<String> fields = CoopDelimited.split(line);
            if (fields.size() == 2 && "gp".equals(fields.get(0))) {
                gatheringPoint = fields.get(1);
            } else if (fields.size() == 4 && "o".equals(fields.get(0))) {
                try {
                    int quantity = Integer.parseInt(fields.get(3));
                    if (quantity > 0 && !fields.get(2).isEmpty()) {
                        orders.add(new Order(fields.get(1), fields.get(2), quantity));
                    }
                } catch (NumberFormatException ignored) {
                    // malformed line: skipped
                }
            }
        }
        return new Book(gatheringPoint, orders);
    }
}
