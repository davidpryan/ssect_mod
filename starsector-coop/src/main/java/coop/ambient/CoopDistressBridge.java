package coop.ambient;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignClockAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongPredicate;
import java.util.regex.Pattern;

/**
 * The host's record of the random distress calls its {@code NearbyEventsEvent} fork rolled around the
 * guest's mirror (#93). Vanilla's roll reads only {@code getPlayerFleet()}, and the guest's own roll is
 * suppressed (its route manager is gone, so a call it rolled had no fleet behind it), so the host rolls a
 * second time around the guest, with the same native body and the same per-system timers, and records
 * the call here instead of adding a {@code DistressCallIntel} to its own intel. The mod sends the record
 * on {@code EXPEDITION_WARNING}'s {@code distressCalls} field and the guest shows each call once.
 *
 * <p>Bundled only in coop-forks.jar so the engine's parent classloader can read it. The record is a
 * plain string in the host sector's memory, so it is save-safe and belongs to one campaign: a call is
 * {@code systemId@timestamp}, the campaign timestamp at which the host rolled it, and calls are joined by
 * {@code ,}. A call drops out after {@link #CALL_DAYS} days, vanilla's {@code DistressCallIntel}
 * duration.
 */
public final class CoopDistressBridge {
    /** Host sector memory key holding the encoded record. */
    public static final String RECORD_KEY = "$coopGuestDistressCalls";
    /** Vanilla's {@code DistressCallIntel} duration. */
    public static final float CALL_DAYS = 60f;
    /** Bound on the record; vanilla's 90-day per-system repeat timeout keeps it far below this. */
    public static final int MAX_CALLS = 32;
    public static final int MAX_SYSTEM_ID_LENGTH = 128;
    private static final Pattern SAFE_ID = Pattern.compile("[^,@\\p{Cntrl}]+");

    private CoopDistressBridge() {
    }

    /** One recorded call: the system it comes from and the host's campaign timestamp when rolled. */
    public record Call(String systemId, long timestamp) {
        /** Stable id of the call, as the guest remembers it. */
        public String id() {
            return systemId + "@" + timestamp;
        }
    }

    /**
     * Host fork hook: one call the host rolled around the guest. Never throws into the native roll;
     * a call it cannot record is simply not delivered.
     */
    public static void recordGuestCall(String systemId) {
        try {
            SectorAPI sector = Global.getSector();
            MemoryAPI memory = sector == null ? null : sector.getMemoryWithoutUpdate();
            CampaignClockAPI clock = sector == null ? null : sector.getClock();
            if (memory == null || clock == null) return;
            Object current = memory.get(RECORD_KEY);
            String encoded = append(current instanceof String s ? s : "", systemId, clock.getTimestamp(),
                    ts -> clock.getElapsedDaysSince(ts) > CALL_DAYS);
            memory.set(RECORD_KEY, encoded);
            Global.getLogger(CoopDistressBridge.class).info("[COOP-FORK] distress call rolled for the guest: "
                    + systemId);
        } catch (RuntimeException | LinkageError ex) {
            try {
                Global.getLogger(CoopDistressBridge.class).warn("[COOP-FORK] could not record a guest distress call", ex);
            } catch (RuntimeException | LinkageError ignored) {
                // No logger either: the call is lost, the roll is not.
            }
        }
    }

    /**
     * Host: the live record, with expired calls pruned (and written back when any were), or null when
     * there is no sector to read. Mod-side capture for the wire.
     */
    public static String captureHost() {
        SectorAPI sector = Global.getSector();
        MemoryAPI memory = sector == null ? null : sector.getMemoryWithoutUpdate();
        CampaignClockAPI clock = sector == null ? null : sector.getClock();
        if (memory == null || clock == null) return null;
        Object current = memory.get(RECORD_KEY);
        String before = current instanceof String s ? s : "";
        String after = prune(before, ts -> clock.getElapsedDaysSince(ts) > CALL_DAYS);
        if (!after.equals(before)) {
            if (after.isEmpty()) memory.unset(RECORD_KEY);
            else memory.set(RECORD_KEY, after);
        }
        return after;
    }

    /** Adds a call to an encoded record, after pruning expired calls and capping its size. */
    public static String append(String encoded, String systemId, long timestamp, LongPredicate expired) {
        List<Call> calls = new ArrayList<>(decode(prune(encoded, expired)));
        Call call = new Call(systemId, timestamp);
        if (isSafeSystemId(systemId) && !calls.contains(call)) {
            calls.add(call);
        }
        while (calls.size() > MAX_CALLS) calls.remove(0);
        return encode(calls);
    }

    /** Drops expired and malformed calls. */
    public static String prune(String encoded, LongPredicate expired) {
        List<Call> kept = new ArrayList<>();
        for (Call call : decode(encoded)) {
            if (expired == null || !expired.test(call.timestamp())) kept.add(call);
        }
        return encode(kept);
    }

    /** Lenient: malformed entries are skipped, duplicates collapse, order is kept. */
    public static List<Call> decode(String encoded) {
        Map<String, Call> calls = new LinkedHashMap<>();
        if (encoded == null || encoded.isEmpty()) return List.of();
        for (String entry : encoded.split(",", -1)) {
            int at = entry.lastIndexOf('@');
            if (at <= 0 || at == entry.length() - 1) continue;
            String systemId = entry.substring(0, at);
            if (!isSafeSystemId(systemId)) continue;
            long timestamp;
            try {
                timestamp = Long.parseLong(entry.substring(at + 1));
            } catch (NumberFormatException ex) {
                continue;
            }
            Call call = new Call(systemId, timestamp);
            calls.putIfAbsent(call.id(), call);
        }
        return List.copyOf(calls.values());
    }

    public static String encode(List<Call> calls) {
        StringBuilder out = new StringBuilder();
        for (Call call : calls) {
            if (call == null || !isSafeSystemId(call.systemId())) continue;
            if (out.length() > 0) out.append(',');
            out.append(call.id());
        }
        return out.toString();
    }

    static boolean isSafeSystemId(String id) {
        return id != null && !id.isEmpty() && id.length() <= MAX_SYSTEM_ID_LENGTH && SAFE_ID.matcher(id).matches();
    }
}
