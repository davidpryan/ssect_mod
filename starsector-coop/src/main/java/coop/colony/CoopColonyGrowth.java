package coop.colony;

import coop.campaign.CoopDelimited;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Fork issue #14: a player colony's growth, the same on both games.
 *
 * <h2>The gap this closes</h2>
 *
 * <p>Colony growth runs on each game ({@code CoreImmigrationPluginImpl}), and it is deterministic only
 * while both games hold the same growth modifiers. Vanilla's {@code AddPopGrowth} rule command (the
 * "lost miners / marooned pirates / Luddic heretics rescued" colony reports) adds a
 * {@code TempImmigrationModifier} to the colony on the game of the player who docked, and nowhere
 * else. And nothing corrected a size difference outside Nexerelin: {@code WORLD_DELTA(MARKET_SIZE)} is
 * polled only under {@code coop.nexerelinCompat}, and {@code COLONY_MGMT} carries no size. So the two
 * copies of one colony grew apart, and the next reconnect was refused by the fingerprint, which
 * hashes player-colony sizes.
 *
 * <h2>Model</h2>
 *
 * <ul>
 *   <li><b>Bonuses, both ways.</b> Each game reports every temporary growth bonus on a player colony it
 *   has not reported or received before ({@code B} line). The other game adds the same bonus once, with
 *   the sender's start time so it runs out on the same day. A bonus is known by its {@link Bonus#key()},
 *   which leaves the start time out: the receiver's copy then reads back as the same bonus and is never
 *   sent back.</li>
 *   <li><b>Size and growth, host to guest.</b> The host sends each player colony's size and population
 *   weight when either changes ({@code S} line), and every colony again on a session start or resume
 *   ({@link #rearm}). The guest sets both, so its copy grows exactly when the host's does, whatever
 *   its own growth did in between. A guest never sends one and ignores any it is sent.</li>
 * </ul>
 *
 * <p>Rides {@code COLONY_MGMT} under the {@code growth} field, so it is reliable and routed before the
 * colony decoder. Pure apart from {@link CoopLog}: the game is behind {@link Engine}.
 */
public final class CoopColonyGrowth {

    /** Wire tag of a growth bonus line. */
    static final String BONUS_TAG = "B";
    /** Wire tag of a size line. */
    static final String SIZE_TAG = "S";
    private static final int BONUS_FIELDS = 6;
    private static final int SIZE_FIELDS = 4;
    /**
     * Smallest population-weight change the host reports. One economy tick moves a growing colony's
     * weight by far more than this, so every real step is sent, while float noise is not.
     */
    static final float WEIGHT_EPSILON = 0.01f;
    /** Most bonus keys remembered; old ones fall out first. */
    static final int KNOWN_CAPACITY = 512;

    /** One temporary growth bonus on one colony. */
    public record Bonus(String marketId, float pointsPerMonth, float durDays, long startTime, String desc) {
        public Bonus {
            marketId = CoopDelimited.normalize(marketId);
            desc = CoopDelimited.normalize(desc);
        }

        /** What makes two bonuses the same one: everything but the start time. */
        public String key() {
            return marketId + "|" + number(pointsPerMonth) + "|" + number(durDays) + "|" + desc;
        }

        String encode() {
            return CoopDelimited.field(BONUS_TAG)
                    + "|" + CoopDelimited.field(marketId)
                    + "|" + number(pointsPerMonth)
                    + "|" + number(durDays)
                    + "|" + startTime
                    + "|" + CoopDelimited.field(desc);
        }
    }

    /** One colony's size and population weight, as the host has them. */
    public record Size(String marketId, int size, float weight) {
        public Size {
            marketId = CoopDelimited.normalize(marketId);
        }

        String encode() {
            return CoopDelimited.field(SIZE_TAG)
                    + "|" + CoopDelimited.field(marketId)
                    + "|" + size
                    + "|" + number(weight);
        }
    }

    /** Everything this reads and writes on the game. */
    public interface Engine {
        /** Every temporary growth bonus on a player colony. Never null. */
        List<Bonus> bonuses();

        /** Adds one bonus to its colony. False when the colony is not here or it could not be added. */
        boolean addBonus(Bonus bonus);

        /** Every player colony's size and weight, by market id. Never null. */
        Map<String, Size> sizes();

        /** Sets a colony's size and weight. False when nothing was written. */
        boolean applySize(Size size);
    }

    /** The wire. */
    public interface Link {
        boolean canSend();

        boolean isHost();

        void send(String encoded);
    }

    private final Engine engine;
    private final Link link;
    /** Bonus keys sent or received, in arrival order. */
    private final Set<String> known = new LinkedHashSet<>();
    /** Host: the size and weight last sent for each colony. */
    private final Map<String, Size> sent = new HashMap<>();
    /** Host: send every colony on the next tick, changed or not. */
    private boolean baselineDue = true;

    public CoopColonyGrowth(Engine engine, Link link) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.link = Objects.requireNonNull(link, "link");
    }

    /** One poll: new bonuses from either game, and the host's changed sizes. Sends at most one message. */
    public void tick() {
        if (!link.canSend()) {
            return;
        }
        List<String> lines = new ArrayList<>();
        for (Bonus bonus : engine.bonuses()) {
            if (bonus == null || bonus.marketId().isEmpty()) {
                continue;
            }
            if (remember(bonus.key())) {
                lines.add(bonus.encode());
            }
        }
        if (link.isHost()) {
            boolean baseline = baselineDue;
            baselineDue = false;
            Map<String, Size> now = engine.sizes();
            for (Size size : now.values()) {
                if (size == null || size.marketId().isEmpty()) {
                    continue;
                }
                Size last = sent.get(size.marketId());
                if (baseline || changed(last, size)) {
                    lines.add(size.encode());
                    sent.put(size.marketId(), size);
                }
            }
            sent.keySet().retainAll(now.keySet());
        }
        if (!lines.isEmpty()) {
            link.send(String.join("\n", lines));
        }
    }

    /** Applies a peer's report. Malformed lines are logged and skipped. */
    public void receive(String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            return;
        }
        Set<String> localKeys = null;
        for (String line : encoded.split("\n", -1)) {
            if (line.isEmpty()) {
                continue;
            }
            try {
                List<String> fields = CoopDelimited.split(line);
                switch (fields.get(0)) {
                    case BONUS_TAG -> {
                        Bonus bonus = decodeBonus(fields);
                        if (localKeys == null) {
                            localKeys = new LinkedHashSet<>();
                            for (Bonus local : engine.bonuses()) {
                                if (local != null) {
                                    localKeys.add(local.key());
                                }
                            }
                        }
                        // Remembered first, so a copy that lands is never reported back to its sender.
                        remember(bonus.key());
                        if (!localKeys.contains(bonus.key()) && engine.addBonus(bonus)) {
                            localKeys.add(bonus.key());
                            CoopLog.info(CoopColonyGrowth.class, "Coop colony growth bonus from partner: "
                                    + bonus.marketId() + " +" + number(bonus.pointsPerMonth()) + "/month for "
                                    + number(bonus.durDays()) + " days (" + bonus.desc() + ")");
                        }
                    }
                    case SIZE_TAG -> {
                        Size size = decodeSize(fields);
                        if (link.isHost()) {
                            CoopLog.warn(CoopColonyGrowth.class, "Coop ignored a colony size from the guest for "
                                    + size.marketId() + ": the host's game decides colony size");
                        } else {
                            engine.applySize(size);
                        }
                    }
                    default -> CoopLog.warn(CoopColonyGrowth.class,
                            "Coop colony growth: unknown line tag " + fields.get(0));
                }
            } catch (RuntimeException ex) {
                CoopLog.warn(CoopColonyGrowth.class, "Coop colony growth: malformed line '" + line + "'", ex);
            }
        }
    }

    /** Session start or resume: the host sends every colony again; bonuses already known stay known. */
    public void rearm() {
        baselineDue = true;
        sent.clear();
    }

    /** Session end. */
    public void clear() {
        known.clear();
        sent.clear();
        baselineDue = true;
    }

    /** Bonus keys known (tests, diagnostics). */
    public int knownCount() {
        return known.size();
    }

    private boolean remember(String key) {
        if (known.contains(key)) {
            return false;
        }
        known.add(key);
        while (known.size() > KNOWN_CAPACITY) {
            known.remove(known.iterator().next());
        }
        return true;
    }

    private static boolean changed(Size last, Size now) {
        return last == null || last.size() != now.size()
                || Math.abs(last.weight() - now.weight()) >= WEIGHT_EPSILON;
    }

    static Bonus decodeBonus(List<String> fields) {
        if (fields.size() != BONUS_FIELDS) {
            throw new IllegalArgumentException("Expected " + BONUS_FIELDS + " bonus fields, got " + fields.size());
        }
        return new Bonus(requireId(fields.get(1)), Float.parseFloat(fields.get(2)),
                Float.parseFloat(fields.get(3)), Long.parseLong(fields.get(4).trim()), fields.get(5));
    }

    static Size decodeSize(List<String> fields) {
        if (fields.size() != SIZE_FIELDS) {
            throw new IllegalArgumentException("Expected " + SIZE_FIELDS + " size fields, got " + fields.size());
        }
        int size = Integer.parseInt(fields.get(2).trim());
        if (size < 1 || size > 20) {
            throw new IllegalArgumentException("Colony size out of range: " + size);
        }
        float weight = Float.parseFloat(fields.get(3));
        if (Float.isNaN(weight) || Float.isInfinite(weight)) {
            throw new IllegalArgumentException("Colony weight is not a number: " + fields.get(3));
        }
        return new Size(requireId(fields.get(1)), size, weight);
    }

    private static String requireId(String id) {
        String normalized = CoopDelimited.normalize(id);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Empty market id");
        }
        return normalized;
    }

    /** Locale-free, round-trippable float text. */
    static String number(float value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e9f) {
            return Long.toString((long) value);
        }
        return Float.toString(value).toLowerCase(Locale.ROOT);
    }
}
