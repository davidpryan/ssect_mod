package coop.colony;

import coop.campaign.CoopDelimited;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Fork issue #52: the host's raid damage on every player colony, on the guest's copy too.
 *
 * <h2>The gap this closes</h2>
 *
 * <p>NPC raids, punitive expeditions and crisis attacks on a player colony are host-only simulation,
 * and vanilla resolves them inside {@code MarketCMD.doGenericRaid / doIndustryRaid / doBombardment}:
 * industries disrupted, recent unrest added, on the host's market. No player hostile-act listener
 * fires, so {@link CoopRaidOutcomeSync} (the player's own raids) never sees them, and the guest's copy
 * kept running at full output and stability.
 *
 * <h2>Model: host-authoritative, sent on change</h2>
 *
 * <p>The host reads each player colony's recent-unrest penalty and each industry's remaining
 * disruption, and sends a colony's whole record ({@code C} line, then one {@code D} line per
 * disrupted industry) when it changed: unrest went up or down, an industry was newly disrupted or
 * for longer than the countdown alone explains, or a disruption ended. Every colony goes again on a
 * session start or resume ({@link #rearm}). Countdowns run on both games at the same clock, so a
 * disruption simply ticking down is not a change. The guest converges on the record; a guest never
 * sends one and the host ignores any it is sent. Every source of disruption or unrest on a player
 * colony runs on the host or is already replicated to it (the player's raids, Luddic Path cell
 * incidents, station kills, Nexerelin stabilisation), so the host's value is the right one.
 */
public final class CoopColonyDamage {

    static final String COLONY_TAG = "C";
    static final String DISRUPTION_TAG = "D";
    /** A disruption this many days longer than the last one sent (less the time since) is new. */
    static final float NEW_DISRUPTION_DAYS = 1f;

    /** One colony's damage: recent-unrest penalty and disrupted industry id to remaining days. */
    public record Damage(String marketId, int unrest, Map<String, Float> disrupted) {
        public Damage {
            marketId = CoopDelimited.normalize(marketId);
            unrest = Math.max(0, unrest);
            Map<String, Float> copy = new LinkedHashMap<>();
            if (disrupted != null) {
                for (Map.Entry<String, Float> entry : disrupted.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0f) {
                        copy.put(entry.getKey(), entry.getValue());
                    }
                }
            }
            disrupted = Map.copyOf(copy);
        }

        List<String> encode() {
            List<String> lines = new ArrayList<>();
            lines.add(COLONY_TAG + "|" + CoopDelimited.field(marketId) + "|" + unrest);
            for (Map.Entry<String, Float> entry : new java.util.TreeMap<>(disrupted).entrySet()) {
                lines.add(DISRUPTION_TAG + "|" + CoopDelimited.field(marketId) + "|"
                        + CoopDelimited.field(entry.getKey()) + "|" + entry.getValue());
            }
            return lines;
        }
    }

    /** Everything this reads and writes on the game. */
    public interface Engine {
        /** Every player colony's damage, by market id. Never null. */
        Map<String, Damage> damage();

        /** Converges one colony on the host's record. False when nothing was written. */
        boolean apply(Damage damage);

        /** The campaign clock in days, for the countdown both games run. */
        float nowDays();
    }

    /** The wire. */
    public interface Link {
        boolean canSend();

        boolean isHost();

        void send(String encoded);
    }

    private record Sent(Damage damage, float atDays) {
    }

    private final Engine engine;
    private final Link link;
    private final Map<String, Sent> sent = new HashMap<>();
    private boolean baselineDue = true;

    public CoopColonyDamage(Engine engine, Link link) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.link = Objects.requireNonNull(link, "link");
    }

    /** Host only: sends the colonies whose damage changed. At most one message. */
    public void tick() {
        if (!link.isHost() || !link.canSend()) {
            return;
        }
        boolean baseline = baselineDue;
        baselineDue = false;
        float now = engine.nowDays();
        Map<String, Damage> current = engine.damage();
        List<String> lines = new ArrayList<>();
        for (Damage damage : current.values()) {
            if (damage == null || damage.marketId().isEmpty()) {
                continue;
            }
            Sent last = sent.get(damage.marketId());
            if (baseline || changed(last, damage, now)) {
                lines.addAll(damage.encode());
                sent.put(damage.marketId(), new Sent(damage, now));
            }
        }
        sent.keySet().retainAll(current.keySet());
        if (!lines.isEmpty()) {
            link.send(String.join("\n", lines));
        }
    }

    static boolean changed(Sent last, Damage now, float nowDays) {
        if (last == null) {
            return true;
        }
        if (last.damage().unrest() != now.unrest()) {
            return true;
        }
        float elapsed = Math.max(0f, nowDays - last.atDays());
        Map<String, Float> before = last.damage().disrupted();
        for (Map.Entry<String, Float> entry : now.disrupted().entrySet()) {
            Float was = before.get(entry.getKey());
            float expected = was == null ? 0f : was - elapsed;
            if (entry.getValue() > expected + NEW_DISRUPTION_DAYS) {
                return true;
            }
        }
        for (Map.Entry<String, Float> entry : before.entrySet()) {
            // Ended well before its countdown says: repaired or removed on the host.
            if (!now.disrupted().containsKey(entry.getKey())
                    && entry.getValue() - elapsed > NEW_DISRUPTION_DAYS) {
                return true;
            }
        }
        return false;
    }

    /** Guest: converges on the host's records. Malformed lines are logged and skipped. */
    public void receive(String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            return;
        }
        if (link.isHost()) {
            CoopLog.warn(CoopColonyDamage.class, "Coop ignored colony damage from the guest: the host's game decides it");
            return;
        }
        Map<String, Integer> unrest = new LinkedHashMap<>();
        Map<String, Map<String, Float>> disrupted = new HashMap<>();
        for (String line : encoded.split("\n", -1)) {
            if (line.isEmpty()) {
                continue;
            }
            try {
                List<String> fields = CoopDelimited.split(line);
                switch (fields.get(0)) {
                    case COLONY_TAG -> {
                        if (fields.size() != 3) {
                            throw new IllegalArgumentException("Expected 3 colony fields, got " + fields.size());
                        }
                        unrest.put(requireId(fields.get(1)), Integer.parseInt(fields.get(2).trim()));
                    }
                    case DISRUPTION_TAG -> {
                        if (fields.size() != 4) {
                            throw new IllegalArgumentException("Expected 4 disruption fields, got " + fields.size());
                        }
                        float days = Float.parseFloat(fields.get(3));
                        if (Float.isNaN(days) || Float.isInfinite(days) || days < 0f) {
                            throw new IllegalArgumentException("Bad disruption days " + fields.get(3));
                        }
                        disrupted.computeIfAbsent(requireId(fields.get(1)), k -> new LinkedHashMap<>())
                                .put(requireId(fields.get(2)), days);
                    }
                    default -> throw new IllegalArgumentException("Unknown line tag " + fields.get(0));
                }
            } catch (RuntimeException ex) {
                CoopLog.warn(CoopColonyDamage.class, "Coop colony damage: malformed line '" + line + "'", ex);
            }
        }
        for (Map.Entry<String, Integer> colony : unrest.entrySet()) {
            // A D line without its C line is dropped: without the whole record the guest cannot
            // tell an ended disruption from a line it never got.
            engine.apply(new Damage(colony.getKey(), colony.getValue(), disrupted.get(colony.getKey())));
        }
    }

    /** Session start or resume: every colony again on the next tick. */
    public void rearm() {
        baselineDue = true;
        sent.clear();
    }

    /** Session end. */
    public void clear() {
        rearm();
    }

    private static String requireId(String id) {
        String normalized = CoopDelimited.normalize(id);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Empty id");
        }
        return normalized;
    }
}
