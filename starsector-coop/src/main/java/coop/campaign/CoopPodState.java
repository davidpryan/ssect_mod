package coop.campaign;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * #16: the whole lasting state of one cargo pod, the payload of {@code WORLD_DELTA(POD_STATE)}.
 *
 * <p>Vanilla keeps a pod that a player only partly emptied ({@code CargoPods.openCargo} expires it
 * only when its cargo is empty), so a partial take, cargo added, or a paid orbit stabilization
 * changed only the acting player's copy, and the partner could take the same items again.
 *
 * <p>{@code contents} uses the {@link CoopWorldEntitySpawn} {@code KIND:id -> quantity} keys.
 * {@code extraDays} is the stabilization's lifetime ({@code CargoPodsEntityPlugin.getExtraDays()},
 * whole days), which only changes when the pods are stabilized or destabilized, so it is safe in a
 * payload the ledger compares verbatim. The encoding is sorted and so stable for equal states.
 */
public record CoopPodState(Map<String, Integer> contents, boolean stabilized, int extraDays) {

    public CoopPodState {
        Map<String, Integer> copy = new LinkedHashMap<>();
        if (contents != null) {
            for (Map.Entry<String, Integer> entry : contents.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank()
                        && entry.getValue() != null && entry.getValue() > 0) {
                    copy.put(entry.getKey().trim(), entry.getValue());
                }
            }
        }
        contents = Map.copyOf(copy);
        extraDays = Math.max(0, extraDays);
    }

    /** Ship entries only ({@code SHIP:variant -> count}), which the apply rebuilds only on change. */
    public Map<String, Integer> ships() {
        Map<String, Integer> out = new LinkedHashMap<>();
        String prefix = CoopWorldEntitySpawn.ItemKind.SHIP.name() + ":";
        for (Map.Entry<String, Integer> entry : contents.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                out.put(entry.getKey(), entry.getValue());
            }
        }
        return out;
    }

    public String encode() {
        StringBuilder out = new StringBuilder(64);
        out.append(stabilized ? 1 : 0).append('|').append(extraDays).append('|').append(contents.size());
        List<String> keys = new ArrayList<>(contents.keySet());
        keys.sort(String::compareTo);
        for (String key : keys) {
            out.append('\n').append(CoopDelimited.field(key)).append('|').append(contents.get(key));
        }
        return out.toString();
    }

    public static CoopPodState decode(String encoded) {
        Objects.requireNonNull(encoded, "encoded");
        String[] lines = encoded.split("\n", -1);
        List<String> header = CoopDelimited.split(lines[0]);
        if (header.size() < 3) {
            throw new IllegalArgumentException("Pod state header needs 3 fields, got " + header.size());
        }
        int count = Integer.parseInt(header.get(2).trim());
        if (count < 0 || lines.length - 1 < count) {
            throw new IllegalArgumentException("Declared " + count + " pod stacks but only "
                    + (lines.length - 1) + " lines present");
        }
        Map<String, Integer> contents = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            List<String> fields = CoopDelimited.split(lines[i + 1]);
            if (fields.size() < 2) {
                throw new IllegalArgumentException("Pod stack record needs 2 fields");
            }
            contents.put(fields.get(0), Integer.parseInt(fields.get(1).trim()));
        }
        return new CoopPodState(contents, "1".equals(header.get(0).trim()),
                Integer.parseInt(header.get(1).trim()));
    }
}
