package coop.campaign;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.ImportantPeopleAPI;
import com.fs.starfarer.api.characters.PersonAPI;

import coop.campaign.CoopStoryOutcomes.Change;
import coop.campaign.CoopStoryOutcomes.Family;
import coop.campaign.CoopStoryOutcomes.Scope;
import coop.util.CoopLog;

/**
 * Shares story-quest outcomes between the two games (#81): the memory keys
 * {@link CoopStoryOutcomes} allows, carried by {@link CoopWorldDelta.Kind#STORY_FLAG}.
 *
 * <p><b>Poll, both roles.</b> Vanilla writes these keys from {@code rules.csv} rows and quest
 * scripts with no event, so each game re-reads its sector and character memory every
 * {@link #POLL_INTERVAL_MILLIS} and reports the allowed keys whose value changed since the last read,
 * each as a {@link Change} {@code prev -> next}. The first poll of a session reports everything it
 * holds as a baseline (prev {@link CoopStoryOutcomes#ABSENT}), at most {@link #BASELINE_PER_POLL} per
 * poll, so a partner who joined after a quest ended learns its outcome too.
 *
 * <p><b>The host decides, once.</b> A guest's change is applied on the host only when the host still
 * holds the value the guest changed it from (compare-and-set). Otherwise the host's value stands and
 * the host answers with it; the guest applies every host value. So the two games agree on one value
 * per key, a stale guest value from an old save never overwrites the host's, and each outcome is
 * written once on each game: a value already there is a no-op, and {@code CoopWorldDelta.Ledger}
 * absorbs the host's echo.
 *
 * <p><b>Running missions are left alone.</b> A story mission keeps its working state under its own
 * prefix while it runs ({@link Family#refKey()} present). While it runs on a game, that game neither
 * reports the family's keys (they are frozen at their last value) nor writes a partner's value into
 * them: a partner value arriving then is parked and applied when the mission ends here. Writing a
 * finished partner's {@code $pk_completed} into a running copy would complete it a second time and
 * pay its reward twice.
 *
 * <p><b>A link drop loses nothing</b> (#20). The replicator does not poll while the link is down, so
 * a change made then is reported with its real {@code prev} once the link is back, and the host
 * decides it. On the guest, a host value equal to what this game last reported, for a key it has
 * changed since and not reported yet, is not written over that change
 * ({@link Decision#LOCAL_PENDING}); the host's resume baseline used to revert the guest's choice.
 *
 * <p>All memory access goes through {@link Engine}, so the decisions are unit-tested without a sector.
 */
public final class CoopStoryOutcomeSync {

    /** How often each game re-reads its memory. */
    public static final long POLL_INTERVAL_MILLIS = 2000L;

    /** Most baseline keys sent in one poll, so a session start is not one burst of hundreds. */
    public static final int BASELINE_PER_POLL = 40;

    /** What the sync reads and writes. */
    public interface Engine {
        /** Every key in that memory (a copy, or a view the sync does not keep). */
        Collection<String> keys(Scope scope);

        /** The value, or null when unset. */
        Object get(Scope scope, String key);

        /** Days left before the key expires; 0 or less for none. */
        float expire(Scope scope, String key);

        /** Sets the key, expiring after {@code expireDays} when that is above 0. */
        void set(Scope scope, String key, Object value, float expireDays);

        void unset(Scope scope, String key);

        /**
         * Whether the memory a key lives in exists here: always for sector and character memory;
         * for a market or person key (#43), whether this game has that market or person. A change
         * for a holder this game lacks is refused, so it is neither recorded as written nor
         * answered with "absent".
         */
        default boolean holds(Scope scope, String key) {
            return true;
        }
    }

    /** What became of a received change. */
    public enum Decision {
        /** Written into this game's memory. */
        APPLIED,
        /** This game already held the value. */
        ALREADY,
        /** The mission it belongs to is running here; it is applied when that ends. */
        PARKED,
        /** Host only: the guest changed a value the host no longer holds; the host answers. */
        CONFLICT,
        /**
         * Guest only: this game changed the key from the very value the host sent and has not
         * reported that change yet; the next poll reports it and the host decides (#20).
         */
        LOCAL_PENDING,
        /** Not a shared outcome, or malformed. */
        REFUSED
    }

    /** A change to send; {@code force} sends it past the world ledger (baselines and answers). */
    public record Send(Change change, boolean force) {
    }

    private record Parked(Change change, boolean host) {
    }

    private final Engine engine;
    /** Last value read or written per entity id, in wire form. */
    private final Map<String, String> snapshot = new HashMap<>();
    private final Map<String, Parked> parked = new LinkedHashMap<>();
    private final Deque<String> baselineQueue = new ArrayDeque<>();
    private boolean seeded;
    private boolean pollSeeded;
    private long lastPollMillis;

    public CoopStoryOutcomeSync(Engine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    /**
     * Session start or teardown: the next poll sends a fresh baseline. Parked values are dropped (they
     * came from the old session's peer, which sends its own baseline again).
     */
    public void reset() {
        rearm();
        parked.clear();
    }

    /**
     * A resume after a link drop (#62): the next poll sends a fresh baseline, as {@link #reset} does,
     * but the partner's parked values are kept. The peer is the same session's, its own sync is not
     * reset and sends no baseline, so a value dropped here would never arrive again.
     */
    public void rearm() {
        seeded = false;
        pollSeeded = false;
        lastPollMillis = 0L;
        snapshot.clear();
        baselineQueue.clear();
    }

    /**
     * One poll, throttled to {@link #POLL_INTERVAL_MILLIS}.
     *
     * @param host whether this game is the host (decides how parked values are applied)
     * @return the changes to send, in order
     */
    public List<Send> poll(long nowMillis, boolean host) {
        if (pollSeeded && nowMillis - lastPollMillis < POLL_INTERVAL_MILLIS) {
            return List.of();
        }
        pollSeeded = true;
        lastPollMillis = nowMillis;
        List<Send> sends = new ArrayList<>();
        retryParked(sends);
        Map<String, Change> view = readView();
        if (!seeded) {
            seeded = true;
            for (Map.Entry<String, Change> entry : view.entrySet()) {
                snapshot.put(entry.getKey(), entry.getValue().next());
                baselineQueue.add(entry.getKey());
            }
        } else {
            for (Map.Entry<String, Change> entry : view.entrySet()) {
                String id = entry.getKey();
                Change now = entry.getValue();
                String before = snapshot.getOrDefault(id, CoopStoryOutcomes.ABSENT);
                if (!before.equals(now.next())) {
                    snapshot.put(id, now.next());
                    sends.add(new Send(new Change(now.scope(), now.key(), before, now.next(),
                            now.expireDays()), false));
                }
            }
            for (Iterator<Map.Entry<String, String>> it = snapshot.entrySet().iterator();
                 it.hasNext(); ) {
                Map.Entry<String, String> entry = it.next();
                if (view.containsKey(entry.getKey())) {
                    continue;
                }
                CoopStoryOutcomes.Ref ref = CoopStoryOutcomes.parseEntityId(entry.getKey());
                it.remove();
                if (ref != null && !CoopStoryOutcomes.ABSENT.equals(entry.getValue())) {
                    sends.add(new Send(new Change(ref.scope(), ref.key(), entry.getValue(),
                            CoopStoryOutcomes.ABSENT, 0f), false));
                }
            }
        }
        drainBaseline(view, sends);
        return sends;
    }

    /** Whether a baseline is still being sent. */
    public boolean baselinePending() {
        return !seeded || !baselineQueue.isEmpty();
    }

    /** Values waiting for a mission to end on this game, for logs and tests. */
    public int parkedCount() {
        return parked.size();
    }

    /**
     * Applies a change the partner sent.
     *
     * <p>On the guest ({@code host} false) every allowed host value is applied: the host decides.
     * On the host, a guest change is applied only when the host still holds {@code prev}; when it
     * holds something else the result is {@link Decision#CONFLICT} and the caller sends
     * {@link #answer(Change)}.
     */
    public Decision receive(Change change, boolean host) {
        if (change == null || !CoopStoryOutcomes.allowed(change.scope(), change.key())
                || !engine.holds(change.scope(), change.key())) {
            return Decision.REFUSED;
        }
        String current = readValue(change.scope(), change.key());
        if (change.next().equals(current)) {
            snapshot.put(change.entityId(), current);
            parked.remove(change.entityId());
            return Decision.ALREADY;
        }
        Family family = CoopStoryOutcomes.familyOf(change.scope(), change.key());
        if (family != null && running(family)) {
            parked.put(change.entityId(), new Parked(change, host));
            CoopLog.info(CoopStoryOutcomeSync.class, "Coop STORY_FLAG parked " + change
                    + ": the " + family.id() + " mission is running on this game");
            return Decision.PARKED;
        }
        if (!host && seeded) {
            // #20: a host value that is the one this game last reported, for a key changed here
            // since and not reported yet (the host's resume baseline crossing it), is stale: the
            // next poll reports the change and the host decides it like any other.
            String reported = snapshot.getOrDefault(change.entityId(), CoopStoryOutcomes.ABSENT);
            if (!reported.equals(current) && change.next().equals(reported)) {
                CoopLog.info(CoopStoryOutcomeSync.class, "Coop STORY_FLAG " + change
                        + " left for the host to decide: this game changed it to " + current
                        + " and reports that next");
                return Decision.LOCAL_PENDING;
            }
        }
        if (host && !change.prev().equals(current)) {
            return Decision.CONFLICT;
        }
        write(change);
        return Decision.APPLIED;
    }

    /** The host's reply to a {@link Decision#CONFLICT}: the value the host holds. */
    public Change answer(Change refused) {
        Objects.requireNonNull(refused, "refused");
        String current = readValue(refused.scope(), refused.key());
        snapshot.put(refused.entityId(), current);
        return new Change(refused.scope(), refused.key(), refused.next(), current,
                expireOf(refused.scope(), refused.key(), current));
    }

    // ---- Internals ---------------------------------------------------------------------------

    private void retryParked(List<Send> sends) {
        if (parked.isEmpty()) {
            return;
        }
        List<Parked> ready = new ArrayList<>();
        for (Iterator<Parked> it = parked.values().iterator(); it.hasNext(); ) {
            Parked p = it.next();
            Family family = CoopStoryOutcomes.familyOf(p.change().scope(), p.change().key());
            if (family == null || !running(family)) {
                it.remove();
                ready.add(p);
            }
        }
        for (Parked p : ready) {
            Decision decision = receive(p.change(), p.host());
            if (decision == Decision.CONFLICT) {
                sends.add(new Send(answer(p.change()), true));
            }
            CoopLog.info(CoopStoryOutcomeSync.class, "Coop STORY_FLAG unparked " + p.change()
                    + ": " + decision);
        }
    }

    private void drainBaseline(Map<String, Change> view, List<Send> sends) {
        int sent = 0;
        while (sent < BASELINE_PER_POLL && !baselineQueue.isEmpty()) {
            String id = baselineQueue.poll();
            Change now = view.get(id);
            if (now == null) {
                continue;
            }
            sends.add(new Send(now, true));
            sent++;
        }
    }

    /**
     * Every shared key this game holds now, as a change from ABSENT. A running family's keys are
     * frozen at their snapshot value, so neither its working state nor a "disappearance" is sent.
     */
    private Map<String, Change> readView() {
        Map<String, Change> view = new LinkedHashMap<>();
        Map<Family, Boolean> runningCache = new HashMap<>();
        for (Scope scope : Scope.values()) {
            Collection<String> keys = engine.keys(scope);
            if (keys == null) {
                continue;
            }
            for (String key : new ArrayList<>(keys)) {
                if (!CoopStoryOutcomes.allowed(scope, key)) {
                    continue;
                }
                Family family = CoopStoryOutcomes.familyOf(scope, key);
                if (family != null && runningCache.computeIfAbsent(family, this::running)) {
                    continue;
                }
                String encoded = CoopStoryOutcomes.encodeValue(engine.get(scope, key));
                if (encoded == null || CoopStoryOutcomes.ABSENT.equals(encoded)) {
                    continue;
                }
                view.put(CoopStoryOutcomes.entityId(scope, key), new Change(scope, key,
                        CoopStoryOutcomes.ABSENT, encoded, engine.expire(scope, key)));
            }
        }
        for (Map.Entry<String, String> entry : snapshot.entrySet()) {
            if (view.containsKey(entry.getKey())) {
                continue;
            }
            CoopStoryOutcomes.Ref ref = CoopStoryOutcomes.parseEntityId(entry.getKey());
            if (ref == null) {
                continue;
            }
            Family family = CoopStoryOutcomes.familyOf(ref.scope(), ref.key());
            if (family != null && runningCache.computeIfAbsent(family, this::running)
                    && !CoopStoryOutcomes.ABSENT.equals(entry.getValue())) {
                view.put(entry.getKey(), new Change(ref.scope(), ref.key(),
                        CoopStoryOutcomes.ABSENT, entry.getValue(), 0f));
            }
        }
        return view;
    }

    private boolean running(Family family) {
        return engine.get(Scope.GLOBAL, family.refKey()) != null;
    }

    /** The key's wire value here; an unshareable value reads as ABSENT. */
    private String readValue(Scope scope, String key) {
        String encoded = CoopStoryOutcomes.encodeValue(engine.get(scope, key));
        return encoded == null ? CoopStoryOutcomes.ABSENT : encoded;
    }

    private float expireOf(Scope scope, String key, String encoded) {
        return CoopStoryOutcomes.ABSENT.equals(encoded) ? 0f : engine.expire(scope, key);
    }

    private void write(Change change) {
        if (CoopStoryOutcomes.ABSENT.equals(change.next())) {
            engine.unset(change.scope(), change.key());
        } else {
            engine.set(change.scope(), change.key(), CoopStoryOutcomes.decodeValue(change.next()),
                    change.expireDays());
        }
        // Recorded as read, so this game's next poll does not report the partner's value back.
        snapshot.put(change.entityId(), change.next());
        CoopLog.info(CoopStoryOutcomeSync.class, "Coop applied STORY_FLAG " + change);
    }

    // ---- Live engine -------------------------------------------------------------------------

    /** The engine seam on {@code Global}: sector memory and character memory. */
    public static Engine liveEngine() {
        return new Engine() {
            @Override
            public Collection<String> keys(Scope scope) {
                if (scope.held()) {
                    return heldKeys(scope);
                }
                MemoryAPI memory = memory(scope);
                return memory == null ? List.of() : memory.getKeys();
            }

            @Override
            public Object get(Scope scope, String key) {
                MemoryAPI memory = memory(scope, key);
                return memory == null ? null : memory.get(local(scope, key));
            }

            @Override
            public float expire(Scope scope, String key) {
                MemoryAPI memory = memory(scope, key);
                return memory == null ? 0f : memory.getExpire(local(scope, key));
            }

            @Override
            public void set(Scope scope, String key, Object value, float expireDays) {
                MemoryAPI memory = memory(scope, key);
                if (memory == null) {
                    return;
                }
                if (expireDays > 0f) {
                    memory.set(local(scope, key), value, expireDays);
                } else {
                    memory.set(local(scope, key), value);
                }
            }

            @Override
            public void unset(Scope scope, String key) {
                MemoryAPI memory = memory(scope, key);
                if (memory != null) {
                    memory.unset(local(scope, key));
                }
            }

            @Override
            public boolean holds(Scope scope, String key) {
                return !scope.held() || memory(scope, key) != null;
            }
        };
    }

    /** The key inside its memory: the part after the holder id for a market or person key. */
    private static String local(Scope scope, String key) {
        return scope.held() ? CoopStoryOutcomes.memoryKey(key) : key;
    }

    /** The memory a key lives in: sector, character, or the named market's or person's (#43). */
    static MemoryAPI memory(Scope scope, String key) {
        if (!scope.held()) {
            return memory(scope);
        }
        String holder = CoopStoryOutcomes.holderId(key);
        SectorAPI sector = Global.getSector();
        if (holder == null || sector == null) {
            return null;
        }
        if (scope == Scope.MARKET) {
            MarketAPI market = sector.getEconomy() == null ? null : sector.getEconomy().getMarket(holder);
            return market == null ? null : market.getMemoryWithoutUpdate();
        }
        ImportantPeopleAPI people = sector.getImportantPeople();
        PersonAPI person = people == null ? null : people.getPerson(holder);
        return person == null ? null : person.getMemoryWithoutUpdate();
    }

    /**
     * Every story-family key on the economy's markets or on important people, as
     * {@code <holder id>:<$key>}. Filtered here, so a poll does not build a list of every key of
     * every market.
     */
    static List<String> heldKeys(Scope scope) {
        List<String> out = new ArrayList<>();
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            return out;
        }
        if (scope == Scope.MARKET) {
            if (sector.getEconomy() == null) {
                return out;
            }
            for (MarketAPI market : sector.getEconomy().getMarketsCopy()) {
                if (market != null && market.getId() != null) {
                    addHeld(out, market.getId(), market.getMemoryWithoutUpdate());
                }
            }
        } else if (sector.getImportantPeople() != null) {
            for (ImportantPeopleAPI.PersonDataAPI data : sector.getImportantPeople().getPeopleCopy()) {
                PersonAPI person = data == null ? null : data.getPerson();
                if (person != null && person.getId() != null) {
                    addHeld(out, person.getId(), person.getMemoryWithoutUpdate());
                }
            }
        }
        return out;
    }

    private static void addHeld(List<String> out, String holder, MemoryAPI memory) {
        if (memory == null || holder.contains("$")) {
            return;
        }
        for (String key : memory.getKeys()) {
            if (key != null && CoopStoryOutcomes.familyOf(Scope.GLOBAL, key) != null) {
                out.add(CoopStoryOutcomes.heldKey(holder, key));
            }
        }
    }

    /** Sector memory or character memory, or null outside a campaign (or for a held scope). */
    static MemoryAPI memory(Scope scope) {
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            return null;
        }
        return switch (scope) {
            case GLOBAL -> sector.getMemoryWithoutUpdate();
            case PLAYER -> sector.getPlayerMemoryWithoutUpdate();
            case MARKET, PERSON -> null;
        };
    }
}
