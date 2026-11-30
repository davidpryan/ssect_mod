package coop.compat.nex;

import coop.util.CoopLog;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Both players can do every Nexerelin action, and each one happens once (Archon track,
 * {@code coop.nexerelinCompat}; william, 2026-11-29: "I am fine with either person deciding what to
 * do").
 *
 * <p><b>Why the host does it.</b> The guest does not run Nexerelin's diplomacy, alliance, colony and
 * fleet-event managers ({@link CoopNexGuestScripts}); the host does, and its results reach the guest
 * as market owners, relations, credits and fleets. So when the guest picks an action that needs one
 * of those managers, the guest's game does not carry it out: a co-op rules row ({@code CoopNexAction}
 * in {@code data/campaign/rules.csv}) wins over Nexerelin's on the guest only and queues a
 * {@link CoopNexActionRecord#REQUEST} instead. The host's game carries it out with Nexerelin's own
 * code ({@link HostEngine#execute}), and the result comes back the usual way, plus the host's
 * {@link CoopNexActionRecord#STATE} for the two things nothing else copies: alliances and which
 * colonies the player governs ({@link CoopNexState}). No host approval: the partner is trusted.
 *
 * <p><b>Some run on both games instead</b> ({@link #RUN_ON_BOTH}). A stabilization package, a
 * donated administrator, taking temporary control of an autonomous colony, and the five agent
 * actions that act on a market change the market itself (stability, administrator, who may build
 * there, industries, stock, Pather cell), which nothing else copies. The guest's game runs them as
 * usual (its own cargo, its own agent, its own administrator list), and the request asks the host's
 * game to apply only the market part, so the host's copy of that market matches and no reputation or
 * credit change is applied twice. Agent results are noticed by {@link CoopNexAgentWatcher}.
 *
 * <p><b>Once.</b> The host remembers the requests it handled by id and answers a replayed one with
 * the same answer. Credits a request costs are taken on the host; with the shared treasury that
 * change reaches the guest's wallet like any other, and without it the host gives them back and the
 * answer tells the guest to pay them.
 *
 * <p>Pure apart from {@link CoopLog}: the game is behind {@link HostEngine} and {@link GuestEngine},
 * the network behind {@link Wire}.
 */
public final class CoopNexActions {

    // ---- Action names (the rules rows pass these) ----------------------------------------------
    public static final String ALLIANCE_JOIN = "alliance.join";
    public static final String ALLIANCE_INVITE = "alliance.invite";
    public static final String ALLIANCE_FORM = "alliance.form";
    public static final String ALLIANCE_MERGE = "alliance.merge";
    public static final String ALLIANCE_MERGE_REVERSE = "alliance.mergeReverse";
    public static final String ALLIANCE_LEAVE = "alliance.leave";
    public static final String COLONY_BUY = "colony.buy";
    public static final String COLONY_CEDE = "colony.cede";
    public static final String COLONY_TRANSFER = "colony.transfer";
    public static final String COLONY_TRANSFER_AND_GOVERN = "colony.transferAndGovern";
    public static final String AUTONOMY_GRANT = "autonomy.grant";
    public static final String AUTONOMY_REVOKE = "autonomy.revoke";
    public static final String AUTONOMY_SUSPEND = "autonomy.suspend";
    public static final String ADMIN_DONATE = "admin.donate";
    public static final String STABILIZE = "stabilize";
    public static final String FLEET_REQUEST = "fleet.request";
    public static final String COMMISSION_ACCEPT = "commission.accept";
    public static final String COMMISSION_RESIGN = "commission.resign";
    public static final String AGENT_DESTABILIZE = "agent.destabilize";
    public static final String AGENT_SABOTAGE = "agent.sabotage";
    public static final String AGENT_DESTROY_COMMODITIES = "agent.destroyCommodities";
    public static final String AGENT_REBELLION = "agent.rebellion";
    public static final String AGENT_INFILTRATE = "agent.infiltrate";
    /** Nexerelin player task groups ({@link CoopNexTaskGroups}): run only on the host's game. */
    public static final String TASKGROUP_CREATE = "taskgroup.create";
    public static final String TASKGROUP_ORDER = "taskgroup.order";
    public static final String TASKGROUP_DISBAND = "taskgroup.disband";

    /** Every action a guest may send. A request for anything else is refused. */
    public static final List<String> ACTIONS = List.of(
            ALLIANCE_JOIN, ALLIANCE_INVITE, ALLIANCE_FORM, ALLIANCE_MERGE, ALLIANCE_MERGE_REVERSE,
            ALLIANCE_LEAVE, COLONY_BUY, COLONY_CEDE, COLONY_TRANSFER, COLONY_TRANSFER_AND_GOVERN,
            AUTONOMY_GRANT, AUTONOMY_REVOKE, AUTONOMY_SUSPEND, ADMIN_DONATE, STABILIZE, FLEET_REQUEST,
            COMMISSION_ACCEPT, COMMISSION_RESIGN, AGENT_DESTABILIZE, AGENT_SABOTAGE,
            AGENT_DESTROY_COMMODITIES, AGENT_REBELLION, AGENT_INFILTRATE, TASKGROUP_CREATE, TASKGROUP_ORDER,
            TASKGROUP_DISBAND);

    /**
     * The actions the guest's own game also carries out (see the class comment); the host applies
     * only their market part. Everything else the guest's game does not run at all.
     */
    public static final Set<String> RUN_ON_BOTH = Set.of(STABILIZE, AUTONOMY_SUSPEND, ADMIN_DONATE,
            AGENT_DESTABILIZE, AGENT_SABOTAGE, AGENT_DESTROY_COMMODITIES, AGENT_REBELLION, AGENT_INFILTRATE);

    // ---- Field names ---------------------------------------------------------------------------
    public static final String F_MARKET = "market";
    public static final String F_FACTION = "faction";
    public static final String F_ADMIN = "admin";
    public static final String F_ADMIN_NAME = "adminName";
    public static final String F_OK = "ok";
    public static final String F_TEXT = "text";
    public static final String F_CHARGED = "charged";
    public static final String F_BODY = "body";
    public static final String F_ENTITY = "entity";
    public static final String F_TYPE = "type";
    public static final String F_SOURCE = "source";
    public static final String F_TARGET = "target";
    public static final String F_FP = "fp";
    public static final String F_MARINES = "marines";
    public static final String F_COST = "cost";
    public static final String F_AMOUNT = "amount";
    public static final String F_DAYS = "days";
    public static final String F_INDUSTRY = "industry";
    public static final String F_COMMODITY = "commodity";
    public static final String F_MOD_ID = "modId";
    public static final String F_REASON = "reason";
    public static final String F_MULT = "mult";

    /** How often the host compares its Nexerelin state with what it last sent. */
    public static final long STATE_POLL_MILLIS = 2000L;
    /** Requests the host remembers, so a replayed one is answered and not run again. */
    static final int HANDLED_MEMORY = 256;

    /** The host's game. */
    public interface HostEngine {
        /** Carries the request out with Nexerelin's own code. Never throws. */
        Outcome execute(CoopNexActionRecord request);

        /** Whether the shared treasury copies this game's wallet changes to the partner. */
        boolean treasuryShared();

        int credits();

        void addCredits(int amount);

        /** The host's alliances and governed colonies ({@link CoopNexState}), or {@code null}. */
        String stateBody();

        /** The host's player task groups ({@link CoopNexTaskGroups#encodeGroups}), or {@code null}. */
        default String taskGroupsBody() {
            return null;
        }
    }

    /** The guest's game. */
    public interface GuestEngine {
        /** One feed line about an answer. */
        void notice(String text, boolean ok);

        /** Takes credits the host charged for the guest's request when wallets are not shared. */
        void pay(int credits);

        /** Applies the host's {@link CoopNexState} body. */
        void applyState(String body);

        /** Shows the host's task groups ({@link CoopNexTaskGroups#decodeGroups}). */
        default void applyTaskGroups(String body) {
        }

        /** One answer, after its feed line and cost: what it means beyond those ({@link CoopNexTaskGroups#onAnswer}). */
        default void answered(CoopNexActionRecord answer) {
        }
    }

    public interface Wire {
        void send(String encodedRecord);
    }

    /**
     * What the host's game made of one request. {@code text} is shown to the guest; {@code extra}
     * fields ride the answer (a disbanded task group's ships).
     */
    public record Outcome(boolean ok, String text, Map<String, String> extra) {
        public Outcome {
            text = text == null ? "" : text;
            extra = extra == null ? Map.of() : Map.copyOf(extra);
        }

        public Outcome(boolean ok, String text) {
            this(ok, text, Map.of());
        }

        public static Outcome done(String text) {
            return new Outcome(true, text);
        }

        public static Outcome failed(String text) {
            return new Outcome(false, text);
        }
    }

    // ---- Guest outbox: filled by the rules command and the agent watcher ---------------------

    private static final Deque<CoopNexActionRecord> OUTBOX = new ArrayDeque<>();

    /** Queues a guest request; the replicator sends it on its next tick. Returns its id. */
    public static String queue(String action, Map<String, String> fields) {
        String id = "g-" + UUID.randomUUID();
        CoopNexActionRecord request = CoopNexActionRecord.request(id, action, fields);
        synchronized (OUTBOX) {
            OUTBOX.addLast(request);
        }
        CoopLog.info(CoopNexActions.class, "Coop guest queued Nexerelin action " + action + " id=" + id
                + " " + request.fields());
        return id;
    }

    static List<CoopNexActionRecord> drainOutbox() {
        synchronized (OUTBOX) {
            List<CoopNexActionRecord> out = new ArrayList<>(OUTBOX);
            OUTBOX.clear();
            return out;
        }
    }

    /** Requests still waiting to be sent (tests, diagnostics). */
    public static int pending() {
        synchronized (OUTBOX) {
            return OUTBOX.size();
        }
    }

    /** Drops anything queued (session end, tests). */
    public static void clearOutbox() {
        synchronized (OUTBOX) {
            OUTBOX.clear();
        }
    }

    // ---- Instance: one per replicator ----------------------------------------------------------

    /**
     * The live engines: the host's executor ({@link CoopNexHostLive}) and the guest's game
     * ({@link CoopNexLive}), with its agents watched.
     *
     * @param treasuryShared whether the shared treasury copies wallet changes (read per request)
     * @param toWire         this game's market id to the host's (hidden bases differ on the guest)
     * @param toLocal        the host's market id to this game's
     */
    public static CoopNexActions live(BooleanSupplier treasuryShared, UnaryOperator<String> toWire,
                                      UnaryOperator<String> toLocal, Wire wire) {
        CoopNexDialogRequests.setWireIds(toWire);
        CoopNexLive guest = new CoopNexLive(toWire, toLocal);
        CoopNexActions actions = new CoopNexActions(
                new CoopNexHostLive(treasuryShared, () -> CoopNexLive.hostStateBody(toWire)), guest, wire);
        actions.agents = guest::scanAgents;
        return actions;
    }

    private final HostEngine host;
    private final GuestEngine guest;
    private final Wire wire;
    private final CoopNexAgentWatcher watcher = new CoopNexAgentWatcher();
    private Supplier<List<CoopNexAgentWatcher.Seen>> agents;
    private final Map<String, CoopNexActionRecord> handled = new LinkedHashMap<>();
    /** Guest: answers already acted on, so a resent answer charges and gives nothing twice. */
    private final Set<String> answered = new java.util.LinkedHashSet<>();
    private String lastSentState;
    private String lastSentGroups;
    private String lastAppliedGroups;
    private long lastStatePollMillis = Long.MIN_VALUE;
    private String lastAppliedState;

    public CoopNexActions(HostEngine host, GuestEngine guest, Wire wire) {
        this.host = Objects.requireNonNull(host, "host");
        this.guest = Objects.requireNonNull(guest, "guest");
        this.wire = Objects.requireNonNull(wire, "wire");
    }

    /** The guest's agent actions to watch (live: {@link CoopNexLive#scanAgents}; tests: a fake). */
    void watchAgents(Supplier<List<CoopNexAgentWatcher.Seen>> source) {
        this.agents = source;
    }

    /**
     * One replicator tick while the session is live. The guest queues what its agents finished and
     * sends its queue; the host sends its state when it changed.
     */
    public void tick(boolean isHost, long nowMillis) {
        if (!isHost) {
            if (agents != null && watcher.due(nowMillis)) {
                for (CoopNexAgentWatcher.Finished done : watcher.observe(agents.get())) {
                    queue(done.action(), done.fields());
                }
            }
            for (CoopNexActionRecord request : drainOutbox()) {
                wire.send(request.encode());
            }
            return;
        }
        if (lastStatePollMillis != Long.MIN_VALUE && nowMillis - lastStatePollMillis < STATE_POLL_MILLIS) {
            return;
        }
        lastStatePollMillis = nowMillis;
        String body = host.stateBody();
        if (body != null && !body.equals(lastSentState)) {
            lastSentState = body;
            wire.send(new CoopNexActionRecord(CoopNexActionRecord.STATE, Integer.toHexString(body.hashCode()), "",
                    Map.of(F_BODY, body)).encode());
        }
        String groups = host.taskGroupsBody();
        if (groups != null && !groups.equals(lastSentGroups)) {
            lastSentGroups = groups;
            wire.send(new CoopNexActionRecord(CoopNexActionRecord.GROUPS, Integer.toHexString(groups.hashCode()),
                    "", Map.of(F_BODY, groups)).encode());
        }
    }

    /** One record from the partner. */
    public void receive(String encoded, boolean isHost) {
        CoopNexActionRecord record = CoopNexActionRecord.decode(encoded);
        if (record == null) {
            CoopLog.warn(CoopNexActions.class, "Coop dropped an unreadable Nexerelin action record");
            return;
        }
        if (isHost && CoopNexActionRecord.REQUEST.equals(record.kind())) {
            wire.send(handle(record).encode());
        } else if (!isHost && CoopNexActionRecord.DONE.equals(record.kind())) {
            if (!answered.add(record.id())) {
                CoopLog.info(CoopNexActions.class, "Coop Nexerelin answer " + record.id() + " seen before; ignored");
                return;
            }
            while (answered.size() > HANDLED_MEMORY) {
                answered.remove(answered.iterator().next());
            }
            boolean ok = record.getBool(F_OK);
            int charged = Math.max(0, record.getInt(F_CHARGED, 0));
            if (charged > 0) {
                guest.pay(charged);
            }
            guest.notice(record.get(F_TEXT), ok);
            CoopLog.info(CoopNexActions.class, "Coop host answered Nexerelin action " + record.action()
                    + " id=" + record.id() + " ok=" + ok + " charged=" + charged + ": " + record.get(F_TEXT));
            guest.answered(record);
        } else if (!isHost && CoopNexActionRecord.GROUPS.equals(record.kind())) {
            String body = record.get(F_BODY);
            if (!body.equals(lastAppliedGroups)) {
                lastAppliedGroups = body;
                guest.applyTaskGroups(body);
            }
        } else if (!isHost && CoopNexActionRecord.STATE.equals(record.kind())) {
            String body = record.get(F_BODY);
            if (!body.equals(lastAppliedState)) {
                lastAppliedState = body;
                guest.applyState(body);
            }
        }
    }

    /** Host: the answer to one request, running it only the first time its id is seen. */
    CoopNexActionRecord handle(CoopNexActionRecord request) {
        CoopNexActionRecord previous = handled.get(request.id());
        if (previous != null) {
            CoopLog.info(CoopNexActions.class, "Coop Nexerelin action " + request.id() + " already handled; same answer");
            return previous;
        }
        Outcome outcome;
        int charged = 0;
        if (!ACTIONS.contains(request.action())) {
            outcome = Outcome.failed("this co-op build does not know the action " + request.action());
        } else {
            int before = host.credits();
            outcome = host.execute(request);
            int taken = before - host.credits();
            if (taken > 0 && !host.treasuryShared()) {
                host.addCredits(taken);
                charged = taken;
            }
        }
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put(F_OK, Boolean.toString(outcome.ok()));
        fields.put(F_TEXT, outcome.text());
        fields.put(F_CHARGED, Integer.toString(charged));
        for (Map.Entry<String, String> extra : outcome.extra().entrySet()) {
            fields.putIfAbsent(extra.getKey(), extra.getValue());
        }
        CoopNexActionRecord answer = new CoopNexActionRecord(CoopNexActionRecord.DONE, request.id(),
                request.action(), fields);
        remember(request.id(), answer);
        CoopLog.info(CoopNexActions.class, "Coop ran the guest's Nexerelin action " + request.action() + " id="
                + request.id() + " ok=" + outcome.ok() + " charged=" + charged + ": " + outcome.text());
        return answer;
    }

    private void remember(String id, CoopNexActionRecord answer) {
        handled.put(id, answer);
        while (handled.size() > HANDLED_MEMORY) {
            String oldest = handled.keySet().iterator().next();
            handled.remove(oldest);
        }
    }

    /** Host, on a session start or resume: send the state again whether or not it changed. */
    public void rearm() {
        lastSentState = null;
        lastStatePollMillis = Long.MIN_VALUE;
        lastAppliedState = null;
        lastSentGroups = null;
        lastAppliedGroups = null;
    }

    /**
     * Session end. The handled-request memory outlives it (a replay can come after a resume), and
     * so do the guest's queue and the agents being watched (an agent can finish while the host is
     * away; the request goes once the session is back).
     */
    public void clear() {
        rearm();
    }

    /** A new game or a loaded save: nothing from the last campaign carries over. */
    public void resetForNewGame() {
        rearm();
        handled.clear();
        answered.clear();
        watcher.reset();
        clearOutbox();
        CoopNexTaskGroups.clearPending();
    }
}
