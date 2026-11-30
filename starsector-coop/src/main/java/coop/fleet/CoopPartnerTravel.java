package coop.fleet;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Which of a player's travel abilities are visibly running on their fleet, as the fleet tick carries
 * it to the partner (fork issue #8). Pure and engine-free; {@link CoopTravelVisuals} reads the
 * sender's abilities and draws the result on the receiver's mirror.
 *
 * <p>These abilities stay local ({@code CoopAbilityArbiter.LOCAL_ABILITIES}); only their sensor effect
 * reaches the partner, through {@link CoopSensorSync}. What was missing is the picture: the engine
 * flare of a burn, the dimmed trails of Go Dark, the floating label as one switches on. Vanilla draws
 * all of it from the ability itself on the activating fleet, so the partner's mirror needs to know
 * which ones are on.
 *
 * <p><b>Wire form.</b> One optional field after the tick's ally bit: {@link #WIRE_PREFIX} followed by
 * the running ids, sorted and comma-joined. It is sent only when something is running, so every tick
 * of a fleet with nothing on is byte-identical to before, and the prefix keeps the tick decoder strict
 * (a stray trailing field is still a malformed tick).
 */
public final class CoopPartnerTravel {

    public static final String SUSTAINED_BURN = "sustained_burn";
    public static final String EMERGENCY_BURN = "emergency_burn";
    public static final String GO_DARK = "go_dark";
    public static final String SENSOR_BURST = "sensor_burst";
    /**
     * Follow Partner (fork #72): nothing to draw, but the partner's HUD line says "following you".
     * Literal rather than {@code CoopFollowPartnerAbility.ABILITY_ID} so this class stays engine-free.
     */
    public static final String FOLLOW = "coop_follow";

    /** The ids that ride the tick, in the order they are read. */
    public static final List<String> IDS = List.of(SUSTAINED_BURN, EMERGENCY_BURN, GO_DARK, SENSOR_BURST, FOLLOW);

    /** Marks the tick's travel field. */
    public static final char WIRE_PREFIX = 'T';

    /** Longest field accepted: every id once, with commas, and room to spare. */
    static final int MAX_FIELD_CHARS = 128;

    private CoopPartnerTravel() {
    }

    /**
     * Whether an ability shows on its fleet right now. Vanilla draws a burn or Go Dark from its level,
     * so a level above zero is "on", including the fade after switching off. Sustained Burn is the
     * exception: while it ramps up the fleet is braking and vanilla draws nothing
     * ({@code SustainedBurnAbility.applyEffect} returns before the view shifts), so it counts only at
     * full level, or while fading out after being switched off.
     */
    public static boolean shows(String id, boolean active, float level) {
        if (id == null || !(level > 0f)) {
            return false;
        }
        if (SUSTAINED_BURN.equals(id)) {
            return !active || level >= 0.999f;
        }
        return true;
    }

    /** The wire field for these ids, or "" when none of them is a travel id. */
    public static String encode(Collection<String> ids) {
        Set<String> known = filter(ids);
        if (known.isEmpty()) {
            return "";
        }
        return WIRE_PREFIX + String.join(",", known);
    }

    /** Whether a tick's trailing field is a travel field (and not a malformed member state). */
    public static boolean isField(String field) {
        return field != null && !field.isEmpty() && field.length() <= MAX_FIELD_CHARS
                && field.charAt(0) == WIRE_PREFIX;
    }

    /** The ids a travel field names; unknown ids (a newer build's) are dropped. Never null. */
    public static Set<String> decode(String field) {
        if (!isField(field)) {
            return Set.of();
        }
        String body = field.substring(1);
        if (body.isEmpty()) {
            return Set.of();
        }
        return Collections.unmodifiableSet(filter(List.of(body.split(","))));
    }

    /** The ids in {@code now} that were not in {@code before}: the ones that just switched on. */
    public static Set<String> switchedOn(Set<String> before, Set<String> now) {
        if (now == null || now.isEmpty()) {
            return Set.of();
        }
        Set<String> out = new LinkedHashSet<>();
        for (String id : IDS) {
            if (now.contains(id) && (before == null || !before.contains(id))) {
                out.add(id);
            }
        }
        return out;
    }

    /**
     * The HUD's words for a running set, most telling first: "following you", then the burn, then
     * "running dark", comma-joined; "" when nothing worth saying runs. Sensor Burst is a blink, not a
     * mode, so it gets the floating label and no words here.
     */
    public static String describe(Set<String> running) {
        if (running == null || running.isEmpty()) {
            return "";
        }
        List<String> parts = new java.util.ArrayList<>(3);
        if (running.contains(FOLLOW)) {
            parts.add("following you");
        }
        if (running.contains(EMERGENCY_BURN)) {
            parts.add("emergency burn");
        } else if (running.contains(SUSTAINED_BURN)) {
            parts.add("sustained burn");
        }
        if (running.contains(GO_DARK)) {
            parts.add("running dark");
        }
        return String.join(", ", parts);
    }

    /**
     * The floating label over the partner's fleet as an ability switches on: vanilla's
     * ({@code Misc.ucFirst(name.toLowerCase())}), except Follow Partner, whose own name would read as
     * an order over their fleet; it says "Following you" instead.
     */
    public static String label(String id, String specName) {
        if (FOLLOW.equals(id)) {
            return "Following you";
        }
        if (specName == null || specName.isBlank()) {
            return "";
        }
        String lower = specName.trim().toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static Set<String> filter(Collection<String> ids) {
        Set<String> out = new TreeSet<>();
        if (ids == null) {
            return out;
        }
        for (String id : ids) {
            String trimmed = id == null ? "" : id.trim();
            if (IDS.contains(trimmed)) {
                out.add(trimmed);
            }
        }
        return out;
    }
}
