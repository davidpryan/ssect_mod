package coop.campaign;

import java.util.List;
import java.util.Objects;

/**
 * Where a hidden base sits and what it is called, as the host's engine placed it.
 *
 * <p>The pirate and Luddic Path base constructors pick a spot in the system
 * ({@code BaseThemeGenerator.getLocations} over {@code Misc.random}), name the station
 * ({@code generateName}) and give it a circular orbit with spin ({@code convertOrbitWithSpin}). Run
 * again on the guest, they roll a different spot and a different name in the same system, so the two
 * players saw the same base in two places under two names (another co-op mod lists the same
 * divergence). The guest builds its copy as before and then moves it here.
 *
 * <p>The orbit is carried as its focus entity id (planets and stars are seed-generated, so the guest
 * has the same ids), radius, period and the angle at one game-clock timestamp. The angle moves every
 * frame, so it and the position are left out of {@link #hashText()}: the host's set hash, which
 * decides when the whole set is rebroadcast, sees only what is fixed for the base's life. The guest
 * turns the stamped angle into today's with {@link #angleAfter(float)}, the same formula vanilla's
 * circular orbit advances by. The absolute position is the fallback when the focus does not resolve.
 *
 * <p>Pure, so the codec and the move decision are unit-tested without the engine.
 */
public record CoopBasePlace(String name, String focusId, float radius, float periodDays, float angle,
                            long stamp, float x, float y) {

    /** No placement read (an older record, or a base with no station entity yet). */
    public static final CoopBasePlace NONE = new CoopBasePlace("", "", 0f, 0f, 0f, 0L, 0f, 0f);

    /** How many {@code |} fields an encoded placement adds to a base record. */
    public static final int FIELD_COUNT = 8;

    /** Closer than this to the host's orbit is the same orbit; vanilla's own floats drift by less. */
    static final float RADIUS_TOLERANCE = 1f;
    static final float PERIOD_TOLERANCE = 0.01f;
    /** Two degrees of arc: a station is a few pixels across, and clock skew moves it less than that. */
    static final float ANGLE_TOLERANCE_DEGREES = 2f;

    public CoopBasePlace {
        name = CoopDelimited.normalize(name);
        focusId = CoopDelimited.normalize(focusId);
    }

    /** Whether there is a placement to copy at all. */
    public boolean known() {
        return !name.isEmpty() || !focusId.isEmpty() || radius != 0f || x != 0f || y != 0f;
    }

    /** Whether the base orbits something (else it sits at {@link #x()}, {@link #y()}). */
    public boolean orbits() {
        return !focusId.isEmpty() && periodDays != 0f;
    }

    /**
     * The orbit angle {@code elapsedDays} game days after {@link #stamp()}, in [0, 360). Vanilla's
     * circular orbit advances by {@code 360 * days / period} each frame; a negative period runs it
     * backwards, and so does a negative elapsed time (the guest's clock a little behind the host's).
     */
    public float angleAfter(float elapsedDays) {
        if (periodDays == 0f || !Float.isFinite(elapsedDays)) {
            return normalize(angle);
        }
        double turned = angle + 360.0 * (elapsedDays / (double) periodDays);
        return normalize((float) (turned % 360.0));
    }

    /**
     * Whether a base placed at {@code local} has to move to match this placement, the host's angle
     * already advanced to now as {@code wantedAngle}. Name, focus, radius and period are compared
     * exactly (within float noise); the angle within {@link #ANGLE_TOLERANCE_DEGREES}.
     */
    public boolean differsFrom(CoopBasePlace local, float wantedAngle) {
        Objects.requireNonNull(local, "local");
        if (!known()) {
            return false;
        }
        if (!name.isEmpty() && !name.equals(local.name)) {
            return true;
        }
        if (!orbits()) {
            return Math.abs(x - local.x) > RADIUS_TOLERANCE || Math.abs(y - local.y) > RADIUS_TOLERANCE
                    || local.orbits();
        }
        return !focusId.equals(local.focusId)
                || Math.abs(radius - local.radius) > RADIUS_TOLERANCE
                || Math.abs(periodDays - local.periodDays) > PERIOD_TOLERANCE
                || arcBetween(wantedAngle, local.angle) > ANGLE_TOLERANCE_DEGREES;
    }

    /** The parts fixed for a base's whole life, for the host's set hash; empty when not known. */
    public String hashText() {
        if (!known()) {
            return "";
        }
        return CoopDelimited.field(name) + "|" + CoopDelimited.field(focusId) + "|"
                + Float.toString(radius) + "|" + Float.toString(periodDays);
    }

    /** The eight fields, each already escaped, joined by {@code |}. */
    public String encode() {
        return CoopDelimited.field(name)
                + "|" + CoopDelimited.field(focusId)
                + "|" + Float.toString(radius)
                + "|" + Float.toString(periodDays)
                + "|" + Float.toString(angle)
                + "|" + Long.toString(stamp)
                + "|" + Float.toString(x)
                + "|" + Float.toString(y);
    }

    /** Reads {@link #FIELD_COUNT} already-split fields starting at {@code from}. */
    static CoopBasePlace decode(List<String> fields, int from) {
        if (fields.size() < from + FIELD_COUNT) {
            throw new IllegalArgumentException("Expected " + FIELD_COUNT + " base place fields from " + from
                    + ", got " + (fields.size() - from));
        }
        try {
            return new CoopBasePlace(fields.get(from), fields.get(from + 1),
                    Float.parseFloat(fields.get(from + 2)), Float.parseFloat(fields.get(from + 3)),
                    Float.parseFloat(fields.get(from + 4)), Long.parseLong(fields.get(from + 5)),
                    Float.parseFloat(fields.get(from + 6)), Float.parseFloat(fields.get(from + 7)));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Malformed base place number", ex);
        }
    }

    /** Shortest arc between two angles, in degrees, in [0, 180]. */
    static float arcBetween(float a, float b) {
        float d = Math.abs(normalize(a) - normalize(b));
        return d > 180f ? 360f - d : d;
    }

    static float normalize(float degrees) {
        if (!Float.isFinite(degrees)) {
            return 0f;
        }
        float d = degrees % 360f;
        if (d < 0f) {
            d += 360f;
        }
        return d >= 360f ? 0f : d;
    }
}
