package coop.campaign;

import java.util.List;
import java.util.Objects;

/**
 * Archon track: "Teleport to Partner". One press moves your own fleet next to your partner's,
 * in the same system, in another system or across hyperspace. Free: no fuel, supplies or CR.
 *
 * <p><b>The host decides.</b> Each player still owns their own fleet, so the jump itself always runs
 * on the jumping player's machine. Whether it may happen, and where it lands, is the host's call:
 * <ul>
 *   <li>The host's own press is decided on the host: its fleet jumps beside the guest's mirror.</li>
 *   <li>A guest's press sends {@code TELEPORT_REQUEST}. The host checks that neither player is in
 *   a battle, a dialog or a menu and that its own fleet is not mid-jump, picks the landing spot
 *   beside its <em>real</em> fleet (fresher than the guest's mirror of it), and answers with
 *   {@code TELEPORT_RESULT}. The guest jumps there, or shows the reason it may not.</li>
 * </ul>
 * Both sides then see the move through the ordinary fleet stream; the mirror treats a location
 * change, or any jump over 2,000 units, as a hard cut.
 *
 * <p><b>Join partner at station.</b> While the partner is docked at a station two players may share
 * ({@code coop.shareStations}, {@link coop.interaction.CoopSharedStation}), the same press does not
 * refuse with "your partner is in a dialog": it lands beside that station and docks there too, so
 * both players stand in the same dialog. The clock is paused while anyone is in a menu, so this move
 * is instant ({@link Engine#joinAt}) instead of going through vanilla's jump, which waits for time to
 * run. The host still decides: its answer names the station ({@code JOIN}).
 *
 * <p><b>Landing spot.</b> {@link #landingNear}: one fleet-width gap beyond both fleets' radii,
 * behind a moving partner, or away from the nearest planet, star or station when they are still,
 * turned in 30 degree steps until the spot is clear of every one of them.
 *
 * <p><b>Staleness.</b> Nothing inbound is read during a battle, so a request can sit in the host's
 * queue. The guest gives up after {@link #REPLY_TIMEOUT_MILLIS} and ignores any answer whose id is
 * not the one it is waiting for, so a late "yes" never moves the fleet. Neither message is reliable
 * or survives a reconnect; the timeout tells the player.
 *
 * <p>Pure apart from {@link Engine} and {@link Link}.
 */
public final class CoopTeleport {

    /** How long a guest waits for the host's answer before telling the player nothing happened. */
    static final long REPLY_TIMEOUT_MILLIS = 6_000L;
    /** Space left between the two fleets' edges on landing. */
    static final float GAP = 100f;
    /** Partner speed above which "behind them" means something. Same as Follow Partner's start. */
    static final float MOVING_SPEED = 12f;
    /** Within this much of the landing distance, a press is refused as already beside the partner. */
    static final float BESIDE_MARGIN = 100f;
    /** Bearing step when the first landing spot is blocked. */
    static final double STEP_RADIANS = Math.toRadians(30);
    /** A nearby obstacle within this many landing distances sets the bearing for a still partner. */
    static final float OBSTACLE_INFLUENCE = 4f;
    /** Used for a missing or nonsense fleet radius. */
    static final float DEFAULT_RADIUS = 50f;
    static final float MAX_RADIUS = 1_000f;
    /** Landing below a still partner with nothing near them: straight down the screen. */
    static final double DEFAULT_BEARING = -Math.PI / 2;
    /** First field of both wire bodies. */
    static final String VERSION = "1";
    static final String GRANTED = "OK";
    /** A granted request that also docks at the partner's station. */
    static final String JOIN = "JOIN";

    /** Why a teleport did not happen, in the words the player sees. Names travel on the wire. */
    public enum Refusal {
        NO_SESSION("Teleport to Partner needs a connected co-op partner."),
        PARTNER_MISSING("Coop could not find your partner's fleet."),
        PARTNER_IN_BATTLE("Your partner is in a battle. Try again when it ends."),
        PARTNER_BUSY("Your partner is in a dialog or menu. Try again in a moment."),
        PARTNER_JUMPING("Your partner is in the middle of a jump. Try again in a moment."),
        BUSY("Close the dialog or menu you have open first."),
        JUMPING("Your fleet is already jumping."),
        BESIDE("You are already beside your partner."),
        UNKNOWN_PLACE("Your partner is somewhere this game does not have."),
        WAITING("Still waiting for your partner's game to answer."),
        NO_ANSWER("Your partner's game did not answer, so nothing happened."),
        FAILED("The teleport did not work, so nothing happened.");

        public final String text;

        Refusal(String text) {
            this.text = text;
        }

        /** A name from the wire; an unknown one (a newer partner build) reads as {@link #FAILED}. */
        static Refusal parse(String name) {
            for (Refusal r : values()) {
                if (r.name().equals(name)) {
                    return r;
                }
            }
            return FAILED;
        }
    }

    /** What one press did. */
    public enum Outcome { JUMPED, ASKED, REFUSED }

    /** One fleet as the teleport sees it. {@code locationKey} is {@code CoopLocations.keyOf}. */
    public record Fleet(String locationKey, float x, float y, float vx, float vy, float radius,
                        boolean jumping) {
    }

    /** Something not to land inside: its centre and how far from it a fleet's edge must stay. */
    public record Obstacle(float x, float y, float keepOut) {
    }

    /** Where a fleet lands. */
    public record Landing(String locationKey, float x, float y) {
        public Landing {
            Objects.requireNonNull(locationKey, "locationKey");
        }
    }

    /**
     * A station a player is docked at, where Join partner at station lands and docks. {@code key} is
     * the station's entity key ({@code CoopEntityIds.keyOf}), the same id the interaction gate claims.
     */
    public record Station(String key, String locationKey, float x, float y, float radius) {
        public Station {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(locationKey, "locationKey");
        }
    }

    /** A guest's request as decoded on the host. */
    record Request(String id, float radius) {
    }

    /**
     * The host's answer: exactly one of {@code landing} and {@code refusal} is set. {@code station}
     * is set with a landing that also docks there (Join partner at station).
     */
    record Result(String id, Landing landing, Refusal refusal, String station) {
        Result(String id, Landing landing, Refusal refusal) {
            this(id, landing, refusal, null);
        }
    }

    /** This engine's fleets and screens. */
    public interface Engine {
        /** This player's own real fleet; null when there is none. */
        Fleet self();

        /** Host: the guest's mirror fleet. Guest: null (the host has the real one). */
        Fleet partner();

        /** A dialog or interaction is open on this machine. */
        boolean selfBusy();

        /** The partner's machine is in a battle. */
        boolean partnerInBattle();

        /** Host: the guest has a dialog or menu open. Guest: false (the host checks its own). */
        boolean partnerBusy();

        /** Planets, stars and stations in that location. */
        List<Obstacle> obstacles(String locationKey);

        /** Moves this player's own fleet; false when this game cannot resolve the location. */
        boolean jump(Landing landing);

        /** A line for the player. */
        void notifyPlayer(String text);

        /** Gives back the ability's cooldown after a refusal that arrived after the press. */
        void refundCooldown();

        /**
         * Host: the station the guest is docked at, when two players may share it; null when the
         * guest is not docked or the station may not be shared. Guest: null (the host decides).
         */
        default Station partnerStation() {
            return null;
        }

        /** Host: the station this player is docked at, when it may be shared; else null. Guest: null. */
        default Station selfStation() {
            return null;
        }

        /**
         * Puts this player's own fleet at {@code landing} at once, also while the clock is stopped,
         * and docks it at the station a moment later. False when this game cannot resolve the
         * location or the station.
         */
        default boolean joinAt(Landing landing, String stationKey) {
            return false;
        }
    }

    /** The outbound half. */
    public interface Link {
        boolean canSend();

        boolean isHost();

        long nowMillis();

        String mintId();

        void sendRequest(String body);

        /** Answers the peer that asked; {@code to} may be null (broadcast). */
        void sendResult(String to, String body);
    }

    private static CoopTeleport active;

    private final Engine engine;
    private final Link link;
    private String pendingId;
    private long pendingDeadline;

    public CoopTeleport(Engine engine, Link link) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.link = Objects.requireNonNull(link, "link");
    }

    public static void install(CoopTeleport teleport) {
        active = teleport;
    }

    /** The live instance, for the ability; null before the first co-op load. */
    public static CoopTeleport active() {
        return active;
    }

    /** Whether the button is live: a partner is connected and no answer is outstanding. */
    public boolean canPress() {
        try {
            return pendingId == null && link.canSend();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /** True while a guest waits for the host's answer. */
    public boolean waiting() {
        return pendingId != null;
    }

    /**
     * The ability was pressed. A refusal is shown here and returned, so the ability can give its
     * cooldown back; a guest's press returns {@link Outcome#ASKED} and the answer comes later.
     */
    public Outcome press() {
        Refusal refusal = localRefusal();
        if (refusal != null) {
            engine.notifyPlayer(refusal.text);
            return Outcome.REFUSED;
        }
        Fleet self = engine.self();
        if (!link.isHost()) {
            String id = link.mintId();
            pendingId = id;
            pendingDeadline = link.nowMillis() + REPLY_TIMEOUT_MILLIS;
            link.sendRequest(encodeRequest(id, self.radius()));
            return Outcome.ASKED;
        }
        Station partnerStation = engine.partnerStation();
        if (partnerStation != null) {
            return joinFromHost(self, partnerStation);
        }
        refusal = engine.partnerBusy() ? Refusal.PARTNER_BUSY : null;
        Fleet partner = refusal == null ? engine.partner() : null;
        if (refusal == null && partner == null) {
            refusal = Refusal.PARTNER_MISSING;
        }
        if (refusal == null && beside(self, partner)) {
            refusal = Refusal.BESIDE;
        }
        if (refusal != null) {
            engine.notifyPlayer(refusal.text);
            return Outcome.REFUSED;
        }
        Landing landing = landingNear(partner, self.radius(), engine.obstacles(partner.locationKey()));
        if (!engine.jump(landing)) {
            engine.notifyPlayer(Refusal.UNKNOWN_PLACE.text);
            return Outcome.REFUSED;
        }
        engine.notifyPlayer("Jumping to your partner.");
        return Outcome.JUMPED;
    }

    /** Host: the guest is docked at a shareable station, so this press joins them there. */
    private Outcome joinFromHost(Fleet self, Station station) {
        Landing landing = landingAtStation(station, self, engine.partner(), engine.obstacles(station.locationKey()));
        if (!engine.joinAt(landing, station.key())) {
            engine.notifyPlayer(Refusal.UNKNOWN_PLACE.text);
            return Outcome.REFUSED;
        }
        engine.notifyPlayer(JOINING_TEXT);
        return Outcome.JUMPED;
    }

    static final String JOINING_TEXT = "Joining your partner at the station.";
    static final String PARTNER_JOINING_TEXT = "Your partner is joining you at the station.";

    /** What stops a press on this machine before anyone is asked. */
    private Refusal localRefusal() {
        if (!link.canSend()) {
            return Refusal.NO_SESSION;
        }
        if (pendingId != null) {
            return Refusal.WAITING;
        }
        Fleet self = engine.self();
        if (self == null || self.locationKey() == null) {
            return Refusal.FAILED;
        }
        if (self.jumping()) {
            return Refusal.JUMPING;
        }
        if (engine.selfBusy()) {
            return Refusal.BUSY;
        }
        if (engine.partnerInBattle()) {
            return Refusal.PARTNER_IN_BATTLE;
        }
        return null;
    }

    /** Host: a guest asked to jump here. Always answers, yes or no. */
    public void onRequest(String body, String from) {
        if (!link.isHost()) {
            return;
        }
        Request request = decodeRequest(body);
        Station station = engine.selfStation();
        Refusal refusal = hostRefusal(station != null);
        if (refusal == null && station != null) {
            Fleet guest = engine.partner();
            Fleet joiner = guest != null ? guest
                    : new Fleet(null, Float.NaN, Float.NaN, 0f, 0f, request.radius(), false);
            Landing landing = landingAtStation(station, joiner, engine.self(),
                    engine.obstacles(station.locationKey()));
            link.sendResult(from, encodeJoin(request.id(), station.key(), landing));
            engine.notifyPlayer(PARTNER_JOINING_TEXT);
            return;
        }
        Landing landing = null;
        if (refusal == null) {
            Fleet host = engine.self();
            Fleet guest = engine.partner();
            if (guest != null && beside(guest, host)) {
                refusal = Refusal.BESIDE;
            } else {
                landing = landingNear(host, request.radius(), engine.obstacles(host.locationKey()));
            }
        }
        link.sendResult(from, encodeResult(request.id(), landing, refusal));
        if (landing != null) {
            engine.notifyPlayer("Your partner is jumping to you.");
        }
    }

    /**
     * The host's checks on a guest's request, worded for the guest. {@code docked}: the host is
     * docked at a shareable station, so its own open dialog is where the guest is going, not a reason
     * to refuse.
     */
    private Refusal hostRefusal(boolean docked) {
        Fleet host = engine.self();
        if (host == null || host.locationKey() == null) {
            return Refusal.PARTNER_MISSING;
        }
        if (host.jumping()) {
            return Refusal.PARTNER_JUMPING;
        }
        if (!docked && engine.selfBusy()) {
            return Refusal.PARTNER_BUSY;
        }
        // The guest itself is in a battle or has a screen open: a request from before it, at best.
        if (engine.partnerInBattle()) {
            return Refusal.FAILED;
        }
        if (engine.partnerBusy()) {
            return Refusal.BUSY;
        }
        return null;
    }

    /** Guest: the host's answer. Only the one being waited for is acted on. */
    public void onResult(String body) {
        if (link.isHost()) {
            return;
        }
        Result result = decodeResult(body);
        if (pendingId == null || !pendingId.equals(result.id())) {
            return;
        }
        pendingId = null;
        Refusal refusal = result.refusal();
        if (refusal == null) {
            Fleet self = engine.self();
            if (self == null) {
                refusal = Refusal.FAILED;
            } else if (self.jumping()) {
                refusal = Refusal.JUMPING;
            } else if (engine.selfBusy()) {
                refusal = Refusal.BUSY;
            } else if (result.station() != null ? !engine.joinAt(result.landing(), result.station())
                    : !engine.jump(result.landing())) {
                refusal = Refusal.UNKNOWN_PLACE;
            }
        }
        if (refusal != null) {
            engine.notifyPlayer(refusal.text);
            engine.refundCooldown();
            return;
        }
        engine.notifyPlayer(result.station() != null ? JOINING_TEXT : "Jumping to your partner.");
    }

    /** Per campaign frame: gives up on an answer that is not coming. */
    public void tick() {
        if (pendingId != null && link.nowMillis() >= pendingDeadline) {
            pendingId = null;
            engine.notifyPlayer(Refusal.NO_ANSWER.text);
            engine.refundCooldown();
        }
    }

    // ---- geometry ------------------------------------------------------------------------------

    /** Whether {@code self} is already where a teleport to {@code target} would put it. */
    static boolean beside(Fleet self, Fleet target) {
        if (self == null || target == null || self.locationKey() == null
                || !self.locationKey().equals(target.locationKey())) {
            return false;
        }
        float reach = landingDistance(target.radius(), self.radius()) + BESIDE_MARGIN;
        float dx = self.x() - target.x();
        float dy = self.y() - target.y();
        return dx * dx + dy * dy <= reach * reach;
    }

    /**
     * Where a fleet joining a docked partner lands: beside the station, on the side away from the
     * planet it orbits, and clear of the partner's own fleet. A fleet already that close to the
     * station stays where it is. The station itself (any obstacle at its centre) is left out of the
     * obstacles: the landing distance already keeps the fleet outside it, and as the nearest
     * obstacle it would decide the bearing with no direction to give.
     */
    static Landing landingAtStation(Station station, Fleet joiner, Fleet partner, List<Obstacle> obstacles) {
        float selfRadius = joiner == null ? DEFAULT_RADIUS : joiner.radius();
        Fleet target = new Fleet(station.locationKey(), station.x(), station.y(), 0f, 0f, station.radius(), false);
        if (joiner != null && beside(joiner, target)) {
            return new Landing(joiner.locationKey(), joiner.x(), joiner.y());
        }
        List<Obstacle> around = new java.util.ArrayList<>();
        if (obstacles != null) {
            for (Obstacle o : obstacles) {
                if (Math.abs(o.x() - station.x()) > 1f || Math.abs(o.y() - station.y()) > 1f) {
                    around.add(o);
                }
            }
        }
        if (partner != null && station.locationKey().equals(partner.locationKey())) {
            around.add(new Obstacle(partner.x(), partner.y(), radius(partner.radius()) + GAP / 2f));
        }
        return landingNear(target, selfRadius, around);
    }

    static float landingDistance(float targetRadius, float selfRadius) {
        return radius(targetRadius) + radius(selfRadius) + GAP;
    }

    /** The landing spot beside {@code target} for a fleet of {@code selfRadius}. */
    static Landing landingNear(Fleet target, float selfRadius, List<Obstacle> obstacles) {
        List<Obstacle> around = obstacles == null ? List.of() : obstacles;
        float self = radius(selfRadius);
        float distance = landingDistance(target.radius(), selfRadius);
        double preferred = preferredBearing(target, distance, around);
        // 0, +30, -30, +60, -60 ... +180: the first clear spot nearest the preferred bearing.
        for (int i = 0; i <= 12; i++) {
            int steps = (i + 1) / 2;
            double bearing = preferred + (i % 2 == 1 ? 1 : -1) * steps * STEP_RADIANS;
            float x = target.x() + distance * (float) Math.cos(bearing);
            float y = target.y() + distance * (float) Math.sin(bearing);
            if (clear(x, y, self, around)) {
                return new Landing(target.locationKey(), x, y);
            }
        }
        // Boxed in (a partner deep in a star's corona): beside them anyway, on the preferred side.
        return new Landing(target.locationKey(), target.x() + distance * (float) Math.cos(preferred),
                target.y() + distance * (float) Math.sin(preferred));
    }

    /**
     * Behind a moving partner, so they do not fly into the new arrival. A still partner: away from
     * the nearest obstacle when one is close (a station or planet they are parked at), else below.
     */
    static double preferredBearing(Fleet target, float distance, List<Obstacle> obstacles) {
        float vx = finite(target.vx());
        float vy = finite(target.vy());
        if (vx * vx + vy * vy > MOVING_SPEED * MOVING_SPEED) {
            return Math.atan2(-vy, -vx);
        }
        Obstacle nearest = null;
        float nearestGap = Float.MAX_VALUE;
        for (Obstacle o : obstacles) {
            float gap = (float) Math.hypot(target.x() - o.x(), target.y() - o.y()) - o.keepOut();
            if (gap < nearestGap) {
                nearestGap = gap;
                nearest = o;
            }
        }
        if (nearest != null && nearestGap < distance * OBSTACLE_INFLUENCE) {
            float dx = target.x() - nearest.x();
            float dy = target.y() - nearest.y();
            if (dx * dx + dy * dy > 1e-6f) {
                return Math.atan2(dy, dx);
            }
        }
        return DEFAULT_BEARING;
    }

    static boolean clear(float x, float y, float selfRadius, List<Obstacle> obstacles) {
        for (Obstacle o : obstacles) {
            float reach = o.keepOut() + selfRadius;
            float dx = x - o.x();
            float dy = y - o.y();
            if (dx * dx + dy * dy < reach * reach) {
                return false;
            }
        }
        return true;
    }

    static float radius(float r) {
        if (!Float.isFinite(r) || r <= 0f) {
            return DEFAULT_RADIUS;
        }
        return Math.min(r, MAX_RADIUS);
    }

    private static float finite(float v) {
        return Float.isFinite(v) ? v : 0f;
    }

    // ---- codec ---------------------------------------------------------------------------------

    /** {@code 1|id|radius}. */
    static String encodeRequest(String id, float radius) {
        return VERSION + "|" + CoopDelimited.field(id) + "|" + radius(radius);
    }

    static Request decodeRequest(String body) {
        List<String> f = CoopDelimited.split(Objects.requireNonNull(body, "body"));
        if (f.size() < 3 || !VERSION.equals(f.get(0)) || f.get(1).isEmpty()) {
            throw new IllegalArgumentException("malformed teleport request");
        }
        return new Request(f.get(1), radius(parseFloat(f.get(2))));
    }

    /** {@code 1|id|OK|location|x|y}, or {@code 1|id|REFUSAL}. */
    static String encodeResult(String id, Landing landing, Refusal refusal) {
        String head = VERSION + "|" + CoopDelimited.field(id) + "|";
        if (landing == null) {
            return head + (refusal == null ? Refusal.FAILED : refusal).name();
        }
        return head + GRANTED + "|" + CoopDelimited.field(landing.locationKey()) + "|" + landing.x()
                + "|" + landing.y();
    }

    /** {@code 1|id|JOIN|station|location|x|y}: land there and dock at the station. */
    static String encodeJoin(String id, String station, Landing landing) {
        return VERSION + "|" + CoopDelimited.field(id) + "|" + JOIN + "|" + CoopDelimited.field(station) + "|"
                + CoopDelimited.field(landing.locationKey()) + "|" + landing.x() + "|" + landing.y();
    }

    static Result decodeResult(String body) {
        List<String> f = CoopDelimited.split(Objects.requireNonNull(body, "body"));
        if (f.size() < 3 || !VERSION.equals(f.get(0)) || f.get(1).isEmpty()) {
            throw new IllegalArgumentException("malformed teleport result");
        }
        if (JOIN.equals(f.get(2))) {
            if (f.size() < 7 || f.get(3).isEmpty() || f.get(4).isEmpty()) {
                throw new IllegalArgumentException("malformed teleport join");
            }
            float x = parseFloat(f.get(5));
            float y = parseFloat(f.get(6));
            if (!Float.isFinite(x) || !Float.isFinite(y)) {
                throw new IllegalArgumentException("non-finite teleport landing");
            }
            return new Result(f.get(1), new Landing(f.get(4), x, y), null, f.get(3));
        }
        if (!GRANTED.equals(f.get(2))) {
            return new Result(f.get(1), null, Refusal.parse(f.get(2)));
        }
        if (f.size() < 6 || f.get(3).isEmpty()) {
            throw new IllegalArgumentException("malformed teleport landing");
        }
        float x = parseFloat(f.get(4));
        float y = parseFloat(f.get(5));
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            throw new IllegalArgumentException("non-finite teleport landing");
        }
        return new Result(f.get(1), new Landing(f.get(3), x, y), null);
    }

    private static float parseFloat(String text) {
        try {
            return Float.parseFloat(text);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("bad number " + text, ex);
        }
    }
}
