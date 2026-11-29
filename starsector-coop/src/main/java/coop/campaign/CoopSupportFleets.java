package coop.campaign;

import coop.util.CoopLog;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Support fleets for both players (Archon track, {@code coop.guestSupportFleets}; issue #50).
 *
 * <p><b>The problem.</b> 0.98.5a lets a player with a military base or high command call a resupply
 * fleet or a task force from a colony. On the guest's game the request made a route that never became
 * a fleet: the guest does not run the route managers, and its game removes NPC fleets the host did not
 * send ({@code CoopNpcFleetSuppressor}). The guest paid and got nothing.
 *
 * <p><b>Once, on the host.</b> The guest's dialog runs as usual (the guest picks the fleet and pays on
 * its own game), then {@link GuestEngine#takeNewRequests()} finds the vanilla intel it made, ends it
 * with its route, and the guest sends a {@link CoopSupportFleetRecord#REQUEST}. The host's game makes
 * the same route and intel ({@link HostEngine#launch}) once per request id, remembered across a save
 * ({@link HostEngine#handledBefore}), and charges nothing. The fleet travels like any support fleet,
 * spawned near the guest by the forked route manager's guest presence.
 *
 * <p><b>Following the guest.</b> The host's intel for a guest's fleet
 * ({@code CoopPartnerSupportFleetIntel}) follows whoever gave the last follow order: the guest's mirror
 * on the host for the guest, the host's own fleet for the host. It keeps up with the guest when they
 * jump by the same rule vanilla uses for the player ({@link #shouldCatchUp}).
 *
 * <p><b>The guest's copy.</b> The host sends its whole set of support fleets
 * ({@link CoopSupportFleetEntry}) when it changes. The guest keeps one stand-in intel per entry
 * ({@code CoopRemoteSupportFleetIntel}), whose fleet is the guest's mirror, and copies the support
 * fleet memory onto that mirror. So the game's own conversations work there: resupply gives the
 * guest's own cargo and marks the mirror as going home, which {@link GuestEngine#takeReturnsSeen()}
 * reports as a {@link Order#RETURN}; follow, hold and extend reach the stand-in, which queues the order
 * ({@link #queueOrder}).
 *
 * <p>Pure apart from {@link CoopLog}: the game is behind {@link HostEngine} and {@link GuestEngine},
 * the network behind {@link Wire}.
 */
public final class CoopSupportFleets {

    /** How often the host compares its set with the one it last sent, and the guest refreshes. */
    public static final long POLL_MILLIS = 1000L;
    /** Requests and orders the host remembers in this session, so a replayed one gets the same answer. */
    static final int HANDLED_MEMORY = 256;

    /** An order either player can give a support fleet, as the game's own conversation offers it. */
    public enum Order {
        FOLLOW, STAY, EXTEND, RETURN;

        public String wire() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Order parse(String text) {
            if (text == null) {
                return null;
            }
            for (Order order : values()) {
                if (order.wire().equalsIgnoreCase(text.trim())) {
                    return order;
                }
            }
            return null;
        }
    }

    /** A guest's request, read from the vanilla intel its dialog made. */
    public record Request(String id, String type, String size, String destEntityId, String destSystemId,
                          String sourceMarketId, boolean instant) {
        public Request {
            id = CoopDelimited.normalize(id);
            type = CoopDelimited.normalize(type);
            size = CoopDelimited.normalize(size);
            destEntityId = CoopDelimited.normalize(destEntityId);
            destSystemId = CoopDelimited.normalize(destSystemId);
            sourceMarketId = CoopDelimited.normalize(sourceMarketId);
        }

        CoopSupportFleetRecord toRecord() {
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put(CoopSupportFleetRecord.F_TYPE, type);
            fields.put(CoopSupportFleetRecord.F_SIZE, size);
            fields.put(CoopSupportFleetRecord.F_DEST_ENTITY, destEntityId);
            fields.put(CoopSupportFleetRecord.F_DEST_SYSTEM, destSystemId);
            fields.put(CoopSupportFleetRecord.F_SOURCE, sourceMarketId);
            fields.put(CoopSupportFleetRecord.F_INSTANT, Boolean.toString(instant));
            return new CoopSupportFleetRecord(CoopSupportFleetRecord.REQUEST, id, fields);
        }

        static Request fromRecord(CoopSupportFleetRecord record) {
            return new Request(record.id(), record.get(CoopSupportFleetRecord.F_TYPE),
                    record.get(CoopSupportFleetRecord.F_SIZE), record.get(CoopSupportFleetRecord.F_DEST_ENTITY),
                    record.get(CoopSupportFleetRecord.F_DEST_SYSTEM), record.get(CoopSupportFleetRecord.F_SOURCE),
                    record.getBool(CoopSupportFleetRecord.F_INSTANT));
        }
    }

    /** What the host's game made of a request or an order. {@code text} is shown to the guest. */
    public record Outcome(boolean ok, String text) {
        public Outcome {
            text = text == null ? "" : text;
        }

        public static Outcome done(String text) {
            return new Outcome(true, text);
        }

        public static Outcome failed(String text) {
            return new Outcome(false, text);
        }
    }

    /** The host's game. Every call catches its own engine failures and never throws. */
    public interface HostEngine {
        /** Makes the route and intel for a guest's request, as the guest's dialog did on its game. */
        Outcome launch(Request request);

        /** Gives one fleet of the set an order on the guest's behalf. */
        Outcome order(String entryId, Order order);

        /** Every support fleet on this game, the guest's and the host's. */
        List<CoopSupportFleetEntry> entries();

        /** Whether a request id was carried out before, in this session or a saved one. */
        boolean handledBefore(String requestId);

        void markHandled(String requestId);
    }

    /** The guest's game. Every call catches its own engine failures and never throws. */
    public interface GuestEngine {
        /** The guest's own new vanilla requests, each ended on this game as it is taken. */
        List<Request> takeNewRequests();

        /** Entry ids whose mirror the guest's conversation sent home since the last call. */
        List<String> takeReturnsSeen();

        /** Reconciles the stand-ins and the mirrors' memory with the host's set. */
        void apply(List<CoopSupportFleetEntry> entries);

        /** Re-finds mirrors and re-copies their memory (a mirror can be rebuilt at any time). */
        void refresh();

        /** One feed line about an answer. */
        void notice(String text, boolean ok);
    }

    public interface Wire {
        void send(String encodedRecord);
    }

    // ---- Guest outbox: filled by the stand-in intel when the guest's conversation gives an order ----

    private record QueuedOrder(String entryId, Order order) {
    }

    private static final Deque<QueuedOrder> OUTBOX = new ArrayDeque<>();

    /** Queues a guest's order to one fleet; the next tick sends it. */
    public static void queueOrder(String entryId, Order order) {
        if (entryId == null || entryId.isEmpty() || order == null) {
            return;
        }
        synchronized (OUTBOX) {
            OUTBOX.addLast(new QueuedOrder(entryId, order));
        }
        CoopLog.info(CoopSupportFleets.class, "Coop guest queued support fleet order " + order.wire()
                + " for " + entryId);
    }

    static List<QueuedOrder> drainOutbox() {
        synchronized (OUTBOX) {
            List<QueuedOrder> out = new ArrayList<>(OUTBOX);
            OUTBOX.clear();
            return out;
        }
    }

    /** Orders still waiting to be sent (tests, diagnostics). */
    public static int pendingOrders() {
        synchronized (OUTBOX) {
            return OUTBOX.size();
        }
    }

    public static void clearOutbox() {
        synchronized (OUTBOX) {
            OUTBOX.clear();
        }
    }

    // ---- Instance --------------------------------------------------------------------------------

    private final HostEngine host;
    private final GuestEngine guest;
    private final Wire wire;
    private final Map<String, CoopSupportFleetRecord> answered = new LinkedHashMap<>();
    /** Guest: the phase of each entry in the last set, so a return is not sent for a fleet already going. */
    private final Map<String, CoopSupportFleetEntry.Phase> lastPhases = new HashMap<>();
    /** Guest: entries a return order went out for, until the host's set shows it going home. */
    private final Set<String> returnsSent = new HashSet<>();
    private String lastSentBody;
    private String lastAppliedBody;
    private long lastPollMillis = Long.MIN_VALUE;
    private int sentRequests;
    private int sentOrders;
    private int launched;

    public CoopSupportFleets(HostEngine host, GuestEngine guest, Wire wire) {
        this.host = Objects.requireNonNull(host, "host");
        this.guest = Objects.requireNonNull(guest, "guest");
        this.wire = Objects.requireNonNull(wire, "wire");
    }

    /**
     * One tick while the session is live. With the rule off nothing is read, sent or changed: the
     * guest's request stays the vanilla one, which spawns nothing, as before.
     */
    public void tick(boolean ruleOn, boolean isHost, long nowMillis) {
        if (!ruleOn) {
            return;
        }
        if (!isHost) {
            for (Request request : guest.takeNewRequests()) {
                wire.send(request.toRecord().encode());
                sentRequests++;
                CoopLog.info(CoopSupportFleets.class, "Coop guest sent support fleet request id=" + request.id()
                        + " type=" + request.type() + " size=" + request.size() + " from=" + request.sourceMarketId()
                        + " to=" + request.destSystemId() + " instant=" + request.instant());
            }
            for (QueuedOrder order : drainOutbox()) {
                sendOrder(order.entryId(), order.order());
            }
            for (String id : guest.takeReturnsSeen()) {
                if (lastPhases.get(id) == CoopSupportFleetEntry.Phase.RETURNING || !returnsSent.add(id)) {
                    continue;
                }
                sendOrder(id, Order.RETURN);
            }
            if (due(nowMillis)) {
                guest.refresh();
            }
            return;
        }
        if (!due(nowMillis)) {
            return;
        }
        String body = CoopSupportFleetEntry.encodeAll(host.entries());
        if (body.equals(lastSentBody)) {
            return;
        }
        lastSentBody = body;
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put(CoopSupportFleetRecord.F_ENTRIES, body);
        wire.send(new CoopSupportFleetRecord(CoopSupportFleetRecord.STATE, Integer.toHexString(body.hashCode()),
                fields).encode());
    }

    private boolean due(long nowMillis) {
        if (lastPollMillis != Long.MIN_VALUE && nowMillis - lastPollMillis < POLL_MILLIS) {
            return false;
        }
        lastPollMillis = nowMillis;
        return true;
    }

    private void sendOrder(String entryId, Order order) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put(CoopSupportFleetRecord.F_ORDER, order.wire());
        wire.send(new CoopSupportFleetRecord(CoopSupportFleetRecord.ORDER, entryId, fields).encode());
        sentOrders++;
        CoopLog.info(CoopSupportFleets.class, "Coop guest sent support fleet order " + order.wire() + " for "
                + entryId);
    }

    /** One record from the partner. With the rule off, the host answers a request with a refusal. */
    public void receive(String encoded, boolean ruleOn, boolean isHost) {
        CoopSupportFleetRecord record = CoopSupportFleetRecord.decode(encoded);
        if (record == null) {
            CoopLog.warn(CoopSupportFleets.class, "Coop dropped an unreadable support fleet record");
            return;
        }
        if (isHost) {
            if (CoopSupportFleetRecord.REQUEST.equals(record.kind())) {
                wire.send(handleRequest(record, ruleOn).encode());
            } else if (CoopSupportFleetRecord.ORDER.equals(record.kind())) {
                CoopSupportFleetRecord answer = handleOrder(record, ruleOn);
                if (answer != null) {
                    wire.send(answer.encode());
                }
            }
            return;
        }
        if (CoopSupportFleetRecord.RESULT.equals(record.kind())) {
            boolean ok = record.getBool(CoopSupportFleetRecord.F_OK);
            String text = record.get(CoopSupportFleetRecord.F_TEXT);
            if (!text.isEmpty()) {
                guest.notice(text, ok);
            }
            CoopLog.info(CoopSupportFleets.class, "Coop host answered support fleet record id=" + record.id()
                    + " ok=" + ok + ": " + text);
        } else if (CoopSupportFleetRecord.STATE.equals(record.kind())) {
            String body = record.get(CoopSupportFleetRecord.F_ENTRIES);
            if (body.equals(lastAppliedBody) || !ruleOn) {
                return;
            }
            lastAppliedBody = body;
            List<CoopSupportFleetEntry> entries = CoopSupportFleetEntry.decodeAll(body);
            lastPhases.clear();
            for (CoopSupportFleetEntry entry : entries) {
                lastPhases.put(entry.id(), entry.phase());
                if (entry.phase() == CoopSupportFleetEntry.Phase.RETURNING) {
                    returnsSent.remove(entry.id());
                }
            }
            returnsSent.retainAll(lastPhases.keySet());
            guest.apply(entries);
        }
    }

    /** Host: the answer to one request, carrying it out only the first time its id is seen. */
    CoopSupportFleetRecord handleRequest(CoopSupportFleetRecord record, boolean ruleOn) {
        CoopSupportFleetRecord previous = answered.get(record.id());
        if (previous != null) {
            CoopLog.info(CoopSupportFleets.class, "Coop support fleet request " + record.id() + " already answered");
            return previous;
        }
        Outcome outcome;
        if (!ruleOn) {
            outcome = Outcome.failed("Support fleets for the guest are off on the host's game"
                    + " (coop.guestSupportFleets), so the request did nothing.");
        } else if (host.handledBefore(record.id())) {
            outcome = Outcome.done("");
        } else {
            outcome = host.launch(Request.fromRecord(record));
            if (outcome.ok()) {
                host.markHandled(record.id());
                launched++;
            }
        }
        CoopSupportFleetRecord answer = result(record.id(), outcome);
        remember(record.id(), answer);
        CoopLog.info(CoopSupportFleets.class, "Coop handled the guest's support fleet request id=" + record.id()
                + " ok=" + outcome.ok() + ": " + outcome.text());
        return answer;
    }

    /** Host: carries an order out. Orders are not remembered: following twice is still following. */
    CoopSupportFleetRecord handleOrder(CoopSupportFleetRecord record, boolean ruleOn) {
        Order order = Order.parse(record.get(CoopSupportFleetRecord.F_ORDER));
        if (order == null) {
            return result(record.id(), Outcome.failed("This co-op build does not know that support fleet order."));
        }
        Outcome outcome = ruleOn ? host.order(record.id(), order)
                : Outcome.failed("Support fleets for the guest are off on the host's game.");
        CoopLog.info(CoopSupportFleets.class, "Coop carried out the guest's support fleet order " + order.wire()
                + " for " + record.id() + " ok=" + outcome.ok() + ": " + outcome.text());
        // A done order needs no line: the fleet's own conversation already said what it would do.
        return outcome.ok() && outcome.text().isEmpty() ? null : result(record.id(), outcome);
    }

    private static CoopSupportFleetRecord result(String id, Outcome outcome) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put(CoopSupportFleetRecord.F_OK, Boolean.toString(outcome.ok()));
        fields.put(CoopSupportFleetRecord.F_TEXT, outcome.text());
        return new CoopSupportFleetRecord(CoopSupportFleetRecord.RESULT, id, fields);
    }

    private void remember(String id, CoopSupportFleetRecord answer) {
        answered.put(id, answer);
        while (answered.size() > HANDLED_MEMORY) {
            answered.remove(answered.keySet().iterator().next());
        }
    }

    /** A session start or resume: the host sends its set again, the guest applies it again. */
    public void rearm() {
        lastSentBody = null;
        lastAppliedBody = null;
        lastPollMillis = Long.MIN_VALUE;
    }

    /** Session end. The answers outlive it, because a replay can come after a resume. */
    public void clear() {
        rearm();
    }

    /** A new game or a loaded save. */
    public void resetForNewGame() {
        rearm();
        answered.clear();
        lastPhases.clear();
        returnsSent.clear();
        clearOutbox();
    }

    public int sentRequests() {
        return sentRequests;
    }

    public int sentOrders() {
        return sentOrders;
    }

    public int launched() {
        return launched;
    }

    // ---- Rules shared by the live classes ------------------------------------------------------

    /** Days out of the followed player's sight after which vanilla moves a following fleet up. */
    public static final float CATCH_UP_AFTER_DAYS = 2f;

    /**
     * Whether a fleet following a player should be moved up to them: vanilla
     * {@code SupportFleetIntel.advance}'s rule for the player's own fleet, applied to whoever it
     * follows. Two days out of their sight, not in a battle, in another location or past sensor range;
     * never while they are in an abyssal or hidden system, never while both are in star systems, and
     * never from farther than 10,000 units (6,000 from hyperspace).
     */
    public static boolean shouldCatchUp(float daysOutOfSight, boolean inBattle, boolean sameLocation,
                                        float distance, float sensorRange, boolean followedInHiddenSystem,
                                        boolean fleetInHyperspace, boolean followedInHyperspace) {
        if (!(daysOutOfSight > CATCH_UP_AFTER_DAYS) || inBattle) {
            return false;
        }
        boolean away = !sameLocation || distance > sensorRange;
        if (!away) {
            return false;
        }
        if (followedInHiddenSystem || (!fleetInHyperspace && !followedInHyperspace)) {
            return false;
        }
        float limit = fleetInHyperspace ? 6000f : 10000f;
        return !(distance > limit);
    }

    /** The phase vanilla's {@code is*} questions give, in the order its intel title asks them. */
    public static CoopSupportFleetEntry.Phase phaseOf(boolean returning, boolean following, boolean staying,
                                                      boolean organizing, boolean traveling, boolean waiting) {
        if (returning) {
            return CoopSupportFleetEntry.Phase.RETURNING;
        }
        if (following) {
            return CoopSupportFleetEntry.Phase.FOLLOWING;
        }
        if (staying) {
            return CoopSupportFleetEntry.Phase.STAYING;
        }
        if (organizing) {
            return CoopSupportFleetEntry.Phase.ORGANIZING;
        }
        if (traveling) {
            return CoopSupportFleetEntry.Phase.TRAVELING;
        }
        if (waiting) {
            return CoopSupportFleetEntry.Phase.WAITING;
        }
        return CoopSupportFleetEntry.Phase.IDLE;
    }

    /**
     * The guest's intel lines for one fleet, the first being its status: where it is, who asked for
     * it and who it follows, and how long it can stay. {@code days} are rounded up, as vanilla shows
     * them.
     */
    public static List<String> describe(CoopSupportFleetEntry entry) {
        List<String> out = new ArrayList<>();
        if (entry == null) {
            return out;
        }
        String from = entry.sourceName().isEmpty() ? "its colony" : entry.sourceName();
        String to = entry.destName().isEmpty() ? "its destination" : entry.destName();
        switch (entry.phase()) {
            case ORGANIZING -> out.add("Being organized at " + from + ".");
            case TRAVELING -> out.add("Travelling to " + to + ", arriving in " + days(entry.etaDays()) + ".");
            case WAITING -> out.add("Waiting at " + to + " for " + days(entry.waitDays())
                    + ". Talk to it to give it orders.");
            case FOLLOWING -> out.add(entry.followsGuest() ? "Following you." : "Following your partner.");
            case STAYING -> out.add("Holding position.");
            case RETURNING -> out.add("Returning to " + from + ".");
            default -> out.add("Awaiting orders.");
        }
        out.add(entry.guestOwned() ? "You requested it from " + from + "." : "Your partner requested it from "
                + from + ".");
        if (entry.phase().inControl() && entry.opDays() > 0f) {
            out.add("Operational for " + days(entry.opDays()) + " more.");
        }
        return out;
    }

    static String days(float days) {
        int whole = (int) Math.ceil(Math.max(0f, days));
        return whole == 1 ? "1 day" : whole + " days";
    }

    /** The request id a guest gives its own vanilla request: {@code g} plus the route's seed. */
    public static String guestRequestId(Long routeSeed) {
        return "g" + (routeSeed == null ? "0" : Long.toString(routeSeed));
    }

    /** The entry id the host gives a support fleet it asked for itself. */
    public static String hostEntryId(Long routeSeed) {
        return "h" + (routeSeed == null ? "0" : Long.toString(routeSeed));
    }
}
