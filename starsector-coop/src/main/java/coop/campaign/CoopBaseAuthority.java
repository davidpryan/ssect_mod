package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEventListener;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CircularOrbitWithSpinAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.listeners.FleetEventListener;
import org.lwjgl.util.vector.Vector2f;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;
import com.fs.starfarer.api.impl.campaign.intel.PersonBountyIntel;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathBaseIntel;
import com.fs.starfarer.api.impl.campaign.intel.bases.PirateActivityIntel;
import com.fs.starfarer.api.impl.campaign.intel.bases.PirateBaseIntel;
import com.fs.starfarer.api.util.Misc;
import coop.fleet.CoopLocations;
import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.net.CoopNetService;
import coop.session.CoopSessionState;
import coop.util.CoopLog;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Phase 13: makes vanilla's dynamic pirate / Luddic-Path bases host-authoritative.
 *
 * <p>Bases are timer-placed campaign content and are <b>not</b> reproducible from the seed (their
 * market ids come from the engine's {@code Sector.genUID()}), so they are excluded from the seed-lock
 * fingerprint ({@code CoopSectorFingerprint.includeMarket} drops {@code isHidden} markets) and
 * replicated instead.
 *
 * <ul>
 *   <li><b>Host</b> ({@link #tickHost()}): scans the intel manager for live
 *       {@code PirateBaseIntel} / {@code LuddicPathBaseIntel} once a second, builds the record set,
 *       and broadcasts the whole set over reliable TCP whenever the order-independent set hash
 *       changes. Full-set rebroadcast (never deltas) is the same self-correcting choice Phase 9 made
 *       for {@code NPC_FLEET_SET}. {@link #reset()} re-arms it at session (re)start.
 *       <p>Phase 24 M2 replaced the original {@code PirateBaseManager.getActive()} /
 *       {@code LuddicPathBaseManager.getActive()} poll with that scan. The manager poll was correct
 *       only while player colonies did not exist: {@code PlayerRelatedPirateBaseManager} creates
 *       pirate bases in response to player colonies, keeps them in a private list, and exposes no
 *       {@code getActive()} (it implements {@code EveryFrameScript} directly), so its bases were
 *       missed entirely. See {@link #scanHostIntel(Class)}.</li>
 *   <li><b>Guest</b> ({@link #applySet(String)} + {@link #tickGuest()}): reconciles the local intel
 *       manager against the host's set, keyed by {@code (kind, systemId)}. Reconcile re-runs on a
 *       low-rate tick as well as on message arrival, because the guest's <em>mirrored</em> bases keep
 *       running their own vanilla {@code advanceImpl} (which rolls its own tier upgrades and mints
 *       fresh {@code PirateActivityIntel}); re-running the same idempotent plan pulls them back.</li>
 *   <li><b>A base the guest destroys</b> (#95): the guest's station fleet is its own (station fleets
 *       are never mirrored), so the guest's battle result names nothing the host knows. Instead the
 *       reconcile notices the mirror vanilla ended as a player kill and sends
 *       {@code WORLD_DELTA(BASE_DESTROYED)} under the host's market id; the host runs vanilla's
 *       kill path on its real base once ({@link #applyPartnerKill}), so the bounty pays there, and
 *       its next set leaves the base out. Until then the guest holds the base back from its
 *       reconcile. The guest's mirrors carry no bounty of their own
 *       ({@link BaseWorld#suppressLocalBounties()}), so the kill pays once.</li>
 * </ul>
 *
 * <p>The reconcile decision is a pure function ({@link #plan}) over records; every engine touch goes
 * through the {@link BaseWorld} seam so the decision table is unit-testable without the engine
 * (the base constructors are massively side-effectful and cannot run in a test).
 */
public final class CoopBaseAuthority {

    /** Host poll cadence; matches the Phase 9 NPC_FLEET_SET cadence. */
    static final long HOST_POLL_INTERVAL_MILLIS = 1000L;
    /**
     * Guest re-reconcile cadence. Deliberately slow: the only thing it catches is the mirrored base's
     * own vanilla drift (self-rolled tier upgrades, regrown activity intel), which moves on a
     * campaign-month timescale.
     */
    static final long GUEST_RECONCILE_INTERVAL_MILLIS = 5000L;

    private final CoopNetService service;
    private final CoopSessionState sessionState;
    private final LongSupplier clockMillis;
    /**
     * The guest's base market-id translation table (Phase 32 addition A). Shared with
     * {@code CoopCampaignReplicator}, which reads it on every market message; this class is the only
     * thing that writes it.
     */
    private final CoopMarketIds marketIds;

    // Host state.
    private long nextHostPollAtMillis;
    private String lastSetHash = "";

    // Guest state.
    private List<CoopBaseRecord> desiredSet = List.of();
    private boolean desiredSetReceived;
    private long nextGuestReconcileAtMillis;
    /** Identity keys whose construction failed; retrying every tick would spam the engine. */
    private final Set<String> constructionFailures = new HashSet<>();
    /**
     * Identity keys moved only approximately to the host's placement (its orbit focus did not
     * resolve here); moving them again every pass would only repeat the same approximation.
     */
    private final Set<String> approximatePlacements = new HashSet<>();
    /**
     * #95: host market ids of bases this guest destroyed and reported, which the reconcile must not
     * rebuild while the host's set still names them. A host set that no longer names one drops it,
     * and so does a session edge ({@link #reset()}, which says what happens to a kill then).
     */
    private final Set<String> killedHostMarketIds = new LinkedHashSet<>();
    /** #95: host market ids this guest already reported, so a dead local base is reported once. */
    private final Set<String> reportedKills = new HashSet<>();
    /** #95, host: market ids whose partner kill already ran here. The live-base check is the real guard. */
    private final Set<String> partnerKillsApplied = new HashSet<>();
    /** The host's base reading, as a seam for the tests; production scans the intel manager. */
    private HostBaseScan hostScan = CoopBaseAuthority::scanHostIntel;
    /**
     * Where this engine's live bases are read from, as a seam. Production is
     * {@link #sectorBaseWorld()} over {@code Global.getSector()}; a test swaps it, because
     * {@code PirateBaseIntel} and {@code LuddicPathBaseIntel} are massively side-effectful classes
     * that cannot be constructed outside a running engine, and the pairing in
     * {@link #applySet(String)} has no other way in.
     */
    private Supplier<BaseWorld> baseWorld = CoopBaseAuthority::sectorBaseWorld;

    public CoopBaseAuthority(CoopNetService service, CoopSessionState sessionState,
                             LongSupplier clockMillis) {
        this(service, sessionState, clockMillis, new CoopMarketIds());
    }

    public CoopBaseAuthority(CoopNetService service, CoopSessionState sessionState,
                             LongSupplier clockMillis, CoopMarketIds marketIds) {
        this.service = Objects.requireNonNull(service, "service");
        this.sessionState = Objects.requireNonNull(sessionState, "sessionState");
        this.clockMillis = Objects.requireNonNull(clockMillis, "clockMillis");
        this.marketIds = Objects.requireNonNull(marketIds, "marketIds");
    }

    // ---- Host ---------------------------------------------------------------------------------

    /** Called every frame on the host while the session is streaming. */
    public void tickHost() {
        long now = clockMillis.getAsLong();
        if (now < nextHostPollAtMillis) {
            return;
        }
        try {
            sendSetIfChanged(now);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopBaseAuthority.class, "Failed to send BASE_SET", ex);
        } finally {
            nextHostPollAtMillis = now + HOST_POLL_INTERVAL_MILLIS;
        }
    }

    private void sendSetIfChanged(long now) {
        List<CoopBaseRecord> records = captureHostBases(hostScan);
        if (records == null) {
            // Neither intel scan was readable this poll (no sector yet, or both threw). Staying silent
            // is the safe answer: broadcasting the resulting "empty set" would tell the guest to end
            // every base it mirrors.
            return;
        }
        String hash = CoopBaseRecord.setHash(records);
        if (hash.equals(lastSetHash)) {
            return;
        }
        service.send(CoopMessages.baseSet(sessionState.sessionId(), service.nextSeq(), now,
                CoopBaseRecord.encodeSet(records)));
        lastSetHash = hash;
        CoopLog.info(CoopBaseAuthority.class, "Coop sent BASE_SET bases=" + records.size());
    }

    /**
     * #95, host: the guest destroyed its mirror of the base whose market this host calls
     * {@code hostMarketId}. Runs vanilla's own kill path on the real base once
     * ({@link BaseWorld#destroyForPartner}): the station goes, the market leaves the economy, the
     * intel reads destroyed, and a bounty on it pays into this game's wallet. The next host poll is
     * pulled forward so the guest gets a set without the base at once.
     *
     * <p>Applied at most once per market id, and only to a base that is still live here: a duplicate
     * or late report, or one for a base the host already destroyed itself, does nothing and pays
     * nothing. Never throws.
     */
    public PartnerKill applyPartnerKill(String hostMarketId) {
        if (hostMarketId == null || hostMarketId.isBlank() || partnerKillsApplied.contains(hostMarketId)) {
            return PartnerKill.NOT_LIVE;
        }
        try {
            BaseWorld world = baseWorld.get();
            PartnerKill kill = world == null ? PartnerKill.NOT_LIVE : world.destroyForPartner(hostMarketId);
            if (kill == null || !kill.destroyed()) {
                CoopLog.info(CoopBaseAuthority.class, "Coop partner base kill market=" + hostMarketId
                        + " ignored: no live base with that market here");
                return PartnerKill.NOT_LIVE;
            }
            partnerKillsApplied.add(hostMarketId);
            nextHostPollAtMillis = 0L;
            CoopLog.info(CoopBaseAuthority.class, "Coop ran the partner's base kill market=" + hostMarketId
                    + " name=" + kill.baseName() + " bounty=" + kill.payment());
            return kill;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopBaseAuthority.class, "Failed to run the partner's base kill market=" + hostMarketId, ex);
            return PartnerKill.NOT_LIVE;
        }
    }

    /**
     * What {@link #applyPartnerKill} did. {@code payment} is the bounty vanilla paid into this game's
     * wallet (0 for none); {@code baseName} is for the feed and the logs.
     */
    public record PartnerKill(boolean destroyed, int payment, String baseName) {
        public static final PartnerKill NOT_LIVE = new PartnerKill(false, 0, "");

        public PartnerKill {
            payment = Math.max(0, payment);
            baseName = baseName == null ? "" : baseName;
        }
    }

    /** Test seam; see {@link #hostScan}. */
    void setHostScanForTest(HostBaseScan scan) {
        this.hostScan = Objects.requireNonNull(scan, "scan");
    }

    /**
     * Pure composition half of the host capture, over the {@link HostBaseScan} seam. Defensive per
     * type so one broken scan cannot blank the other half of the set, and the null-vs-empty
     * distinction is decided here: {@code null} only when <em>neither</em> type could be read.
     */
    static List<CoopBaseRecord> captureHostBases(HostBaseScan scan) {
        Objects.requireNonNull(scan, "scan");
        List<CoopBaseRecord> records = new ArrayList<>();
        boolean anyRead = scanInto(scan, PirateBaseIntel.class, records);
        anyRead |= scanInto(scan, LuddicPathBaseIntel.class, records);
        return anyRead ? records : null;
    }

    private static boolean scanInto(HostBaseScan scan, Class<?> type, List<CoopBaseRecord> out) {
        try {
            List<CoopBaseRecord> found = scan.scan(type);
            if (found == null) {
                return false;
            }
            out.addAll(found);
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopBaseAuthority.class,
                    "Failed to scan host base intel of type " + type.getSimpleName(), ex);
            return false;
        }
    }

    /**
     * Seam over the host's live base intel so {@link #captureHostBases(HostBaseScan)} stays testable
     * without engine intel objects (their constructors are massively side-effectful and cannot run in
     * a test — the same reason {@link BaseWorld} exists).
     */
    public interface HostBaseScan {
        /**
         * Records for every live base intel of this type, or {@code null} when the scan could not be
         * performed at all (no sector, no intel manager). An empty list means "no bases of this kind".
         */
        List<CoopBaseRecord> scan(Class<?> type);
    }

    /**
     * The engine-backed {@link HostBaseScan}: scan the intel manager, not the base managers.
     *
     * <p>Phase 24 M2 switched this. Polling {@code PirateBaseManager.getActive()} /
     * {@code LuddicPathBaseManager.getActive()} only ever saw the bases <em>those two managers</em>
     * own. Once player colonies exist, {@code PlayerRelatedPirateBaseManager} starts creating pirate
     * bases too ({@code PlayerRelatedPirateBaseManager.java:183}), keeps them in its own list, and has
     * no {@code getActive()} at all — so every base it spawned was invisible to the host poll and the
     * guest never mirrored it. Every base intel registers itself with the intel manager on
     * construction ({@code PirateBaseIntel.java:261}), so the intel scan is the one reading that sees
     * all three sources. It is also exactly the scan the guest already uses for cleanup
     * ({@link SectorBaseWorld#localBases()}), so both roles now read the world the same way.
     */
    private static List<CoopBaseRecord> scanHostIntel(Class<?> type) {
        SectorAPI sector = Global.getSector();
        IntelManagerAPI intel = sector == null ? null : sector.getIntelManager();
        if (intel == null) {
            return null;
        }
        List<CoopBaseRecord> records = new ArrayList<>();
        for (Object base : liveIntel(intel, type)) {
            CoopBaseRecord record = toRecord(base);
            if (record != null) {
                records.add(record);
            }
        }
        return records;
    }

    /**
     * Live (neither ending nor ended) intel of one type. Shared by the host capture and the guest's
     * reconcile so a base that vanilla has already retired is invisible to both.
     */
    static List<Object> liveIntel(IntelManagerAPI intel, Class<?> type) {
        List<Object> result = new ArrayList<>();
        if (intel == null) {
            return result;
        }
        List<IntelInfoPlugin> items = intel.getIntel(type);
        if (items == null) {
            return result;
        }
        addLiveIntel(result, items);
        return result;
    }

    /**
     * Live intel of one type from the added list <em>and</em> the comm queue.
     *
     * <p>{@code IntelManagerAPI.getIntel(Class)} reads only the added list; the queue is a separate
     * repository reachable through {@code getCommQueue}. That distinction is not academic here:
     * {@code PirateActivityIntel}'s constructor queues itself instead of adding whenever its target
     * system holds no player market, which is the common case for a base the guest mirrors — while
     * still calling {@code Global.getSector().addScript(this)}, so the queued intel keeps running and
     * keeps stamping {@code PIRATE_ACTIVITY} onto the guest's markets. Sweeping only the added list
     * left it there forever. {@code removeIntel} unqueues as well as removes, so ending it from here
     * is complete.
     */
    static List<Object> liveIntelIncludingQueued(IntelManagerAPI intel, Class<?> type) {
        List<Object> result = liveIntel(intel, type);
        if (intel == null) {
            return result;
        }
        List<IntelInfoPlugin> queued;
        try {
            queued = intel.getCommQueue(type);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopBaseAuthority.class, "Failed to read the intel comm queue", ex);
            return result;
        }
        addLiveIntel(result, queued);
        return result;
    }

    private static void addLiveIntel(List<Object> out, List<IntelInfoPlugin> items) {
        if (items == null) {
            return;
        }
        for (IntelInfoPlugin item : items) {
            if (item instanceof BaseIntelPlugin plugin && (plugin.isEnding() || plugin.isEnded())) {
                continue;
            }
            if (item != null && !out.contains(item)) {
                out.add(item);
            }
        }
    }

    /**
     * Session (re)start: forget the last-sent hash so the next host tick rebroadcasts the full set.
     *
     * <p>The guest's stored desired set deliberately <em>survives</em> reset. The host rebroadcasts
     * the full set on its own session edge, so a stale set is short-lived and self-correcting — but a
     * wiped set is unrecoverable until the host's set-hash happens to change (it never resends an
     * unchanged set mid-session). The session-start frame can order dispatch before the lazy edge in
     * the pump, which made the old wipe-on-reset lose a just-arrived set (caught live 2026-08-19).
     *
     * <p>The market-id table deliberately survives too, for the same shape of reason (red-team
     * P2-10/P0-2). It used to be cleared here, and this reset runs on an edge the replicator does not
     * share: {@code shouldStreamFleet()} is {@code isConnected()} alone, while the replicator holds
     * its session across a reconnect grace. So every session edge and every resume wiped a table the
     * replicator went on translating against, and until the next 5 s reconcile refilled it a hidden
     * base's {@code MARKET_TXN} went out under an id the host's economy could not resolve — cargo
     * deposited in that window was recorded by neither engine. {@code CoopCampaignReplicator.dispose()}
     * is now the only clearer. A stale entry for a base that is gone is harmless: {@code findMarket}
     * returns null for it and logs.
     *
     * <p>#95: the guest's record of the bases it destroyed is cleared here too. A reconnect inside
     * the grace does not reach this edge, so the reliable kill report it sent is replayed and the
     * base stays down; a new session does. A dead local copy still in this game's intel list (and
     * still paired) is then reported again on the next pass: the host runs it if it never did, and
     * ignores it if it did. Otherwise a kill the host never ran loses to the host's live base, which
     * is canonical, and the guest builds it again.
     */
    public void reset() {
        lastSetHash = "";
        nextGuestReconcileAtMillis = 0L;
        constructionFailures.clear();
        approximatePlacements.clear();
        killedHostMarketIds.clear();
        reportedKills.clear();
    }

    // ---- Guest --------------------------------------------------------------------------------

    /**
     * Stores an inbound {@code BASE_SET} payload; safe to call with a byte-identical repeat.
     *
     * <p>Deliberately does <em>not</em> reconcile here. Inbound dispatch runs early in the pump's
     * {@code advance()}, before {@code syncNpcReplication()} — so on the session-start frame an
     * immediate reconcile builds mirrors that the suppressor's once-per-session base-intel cleanup
     * (which runs later that same frame) then destroys. Caught live 2026-08-19: the guest ended the
     * frame with zero bases. Storing here and reconciling from {@link #tickGuest()} — which the pump
     * calls after {@code syncNpcReplication()} — guarantees cleanup-before-build ordering.
     *
     * <p>It <em>does</em> pair market ids here, which is a different thing (red-team P0-2). Pairing
     * is a pure read of the intel manager into {@link CoopMarketIds}: it constructs nothing, so the
     * ordering hazard above does not apply to it, and every base that already exists locally — which
     * after a reload or a resume is all of them — is mapped one message after the {@code BASE_SET}
     * instead of up to {@link #GUEST_RECONCILE_INTERVAL_MILLIS} later. Bases this set adds are paired
     * by the reconcile that builds them, as before.
     */
    public void applySet(String encodedSet) {
        desiredSet = CoopBaseRecord.decodeSet(encodedSet == null ? "" : encodedSet);
        desiredSetReceived = true;
        // #95: a kill the host's set no longer names is settled; forget it.
        killedHostMarketIds.retainAll(marketIdsOf(desiredSet));
        // A new authoritative set is a fresh chance for a base whose construction failed before.
        constructionFailures.clear();
        approximatePlacements.clear();
        // Reconcile on the very next tick rather than waiting out the low-rate interval.
        nextGuestReconcileAtMillis = 0L;
        pairExistingBasesNow();
    }

    /**
     * Maps every host record in the stored set against the base of the same identity that already
     * exists on this engine. Total: a failure here costs the fast pairing, never the stored set, and
     * the next reconcile does the same work anyway.
     */
    private void pairExistingBasesNow() {
        try {
            BaseWorld world = baseWorld.get();
            if (world == null) {
                return;
            }
            int learned = learnMarketIds(desiredSet, world.localBases());
            if (learned > 0) {
                CoopLog.info(CoopBaseAuthority.class,
                        "Coop paired base market ids on BASE_SET arrival learned=" + learned);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopBaseAuthority.class,
                    "Failed to pair base market ids on BASE_SET arrival", ex);
        }
    }

    /**
     * Called every frame on the guest while the session is streaming; re-runs the (idempotent)
     * reconcile at a low rate so the mirrored bases' own vanilla drift gets pulled back.
     */
    public void tickGuest() {
        if (!desiredSetReceived) {
            return;
        }
        long now = clockMillis.getAsLong();
        if (now < nextGuestReconcileAtMillis) {
            return;
        }
        nextGuestReconcileAtMillis = now + GUEST_RECONCILE_INTERVAL_MILLIS;
        reconcileNow();
    }

    private void reconcileNow() {
        try {
            BaseWorld world = baseWorld.get();
            if (world == null) {
                return;
            }
            // #95: before the plan, so a base this guest just destroyed is not rebuilt from a host
            // set that still names it.
            reportGuestKills(world);
            List<CoopBaseRecord> wanted = withoutKilled(desiredSet, killedHostMarketIds);
            Summary summary = apply(world, wanted, constructionFailures);
            if (!summary.isNoOp()) {
                CoopLog.info(CoopBaseAuthority.class, "Coop guest reconciled bases " + summary);
            }
            int cleared = world.suppressLocalBounties();
            if (cleared > 0) {
                CoopLog.info(CoopBaseAuthority.class, "Coop cleared " + cleared
                        + " bounty(ies) a mirrored base rolled locally; the host's base carries the bounty");
            }
            int moved = placeAll(world, wanted, constructionFailures, approximatePlacements);
            if (moved > 0) {
                CoopLog.info(CoopBaseAuthority.class, "Coop moved " + moved
                        + " mirrored base(s) to the host's name and orbit");
            }
            // Deliberately outside the isNoOp() guard, and deliberately re-reading localBases()
            // rather than trusting the plan. A reload is exactly the case where the reconcile has
            // nothing to do -- the mirrored bases are already in the save -- and is also exactly the
            // case where this in-memory table is empty and must be refilled. The host clears its
            // lastSetHash on every session edge (reset()), so a BASE_SET always arrives after a
            // reconnect to drive this.
            learnMarketIds(wanted, world.localBases());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopBaseAuthority.class, "Failed to reconcile host base set", ex);
        }
    }

    /**
     * #95, guest: sends a {@code WORLD_DELTA(BASE_DESTROYED)} for every mirrored base the local
     * player destroyed since the last pass, under the host's market id, and remembers it so the
     * reconcile does not rebuild it. A destroyed base whose market was never paired with a host base
     * is not reported: there is no host id to name, and guessing one by system could name a base
     * the host built there later.
     */
    private void reportGuestKills(BaseWorld world) {
        List<CoopBaseRecord> destroyed;
        try {
            destroyed = world.locallyDestroyedBases();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopBaseAuthority.class, "Failed to read the bases the guest destroyed", ex);
            return;
        }
        String sessionId = sessionState.sessionId();
        if (sessionId == null) {
            return;
        }
        for (Map.Entry<String, CoopBaseRecord> kill : guestKills(destroyed, marketIds, reportedKills).entrySet()) {
            String hostMarketId = kill.getKey();
            service.send(CoopMessages.worldDelta(sessionId, service.nextSeq(), clockMillis.getAsLong(),
                    hostMarketId, CoopWorldDelta.Kind.BASE_DESTROYED.name(), false,
                    kill.getValue().identityKey(), sessionState.localPlayerId()));
            reportedKills.add(hostMarketId);
            killedHostMarketIds.add(hostMarketId);
            CoopLog.info(CoopBaseAuthority.class, "Coop guest destroyed the mirrored " + kill.getValue().kind()
                    + " base in " + kill.getValue().systemId() + "; reported to the host as market="
                    + hostMarketId);
        }
    }

    /**
     * Pure half of {@link #reportGuestKills}: {@code hostMarketId -> local record} for each locally
     * destroyed base whose market is paired with a host base and was not reported before.
     */
    static Map<String, CoopBaseRecord> guestKills(Collection<CoopBaseRecord> destroyedLocal, CoopMarketIds ids,
                                                  Set<String> alreadyReported) {
        Map<String, CoopBaseRecord> kills = new LinkedHashMap<>();
        if (destroyedLocal == null || ids == null) {
            return kills;
        }
        for (CoopBaseRecord record : destroyedLocal) {
            if (record == null || record.marketId().isEmpty() || !ids.isMappedLocal(record.marketId())) {
                continue;
            }
            String hostMarketId = ids.toWire(record.marketId());
            if (alreadyReported == null || !alreadyReported.contains(hostMarketId)) {
                kills.putIfAbsent(hostMarketId, record);
            }
        }
        return kills;
    }

    /** The host's set without the bases this guest destroyed (matched by host market id). */
    static List<CoopBaseRecord> withoutKilled(Collection<CoopBaseRecord> desired, Set<String> killedHostMarketIds) {
        List<CoopBaseRecord> kept = new ArrayList<>();
        if (desired == null) {
            return kept;
        }
        for (CoopBaseRecord record : desired) {
            if (record != null && (killedHostMarketIds == null || record.marketId().isEmpty()
                    || !killedHostMarketIds.contains(record.marketId()))) {
                kept.add(record);
            }
        }
        return kept;
    }

    private static Set<String> marketIdsOf(Collection<CoopBaseRecord> records) {
        Set<String> ids = new HashSet<>();
        for (CoopBaseRecord record : records) {
            if (record != null && !record.marketId().isEmpty()) {
                ids.add(record.marketId());
            }
        }
        return ids;
    }

    /** #95: host market ids the guest destroyed and still holds back from the reconcile; for tests and the bridge. */
    public Set<String> guestKilledBaseMarketIds() {
        return Set.copyOf(killedHostMarketIds);
    }

    public int desiredBaseCount() {
        return desiredSet.size();
    }

    /** The shared base market-id table this authority fills; for the replicator and the bridge. */
    public CoopMarketIds marketIds() {
        return marketIds;
    }

    /** The live engine's base world, or null when there is no sector or no intel manager yet. */
    private static BaseWorld sectorBaseWorld() {
        SectorAPI sector = Global.getSector();
        return sector == null || sector.getIntelManager() == null ? null : new SectorBaseWorld(sector);
    }

    /** Test seam; see {@link #baseWorld}. */
    void setBaseWorldForTest(Supplier<BaseWorld> supplier) {
        this.baseWorld = Objects.requireNonNull(supplier, "supplier");
    }

    /**
     * Fills {@link CoopMarketIds} from one reconcile pass: pair each host record with the local base
     * of the same {@code (kind, systemId)} and teach the table the two market ids.
     *
     * @return how many mappings this pass newly learned (0 on a settled guest, and 0 on the host,
     *         whose desired and local records are the same engine's and so pair id-to-itself)
     */
    int learnMarketIds(Collection<CoopBaseRecord> desired, Collection<CoopBaseRecord> local) {
        int learned = 0;
        for (Map.Entry<String, String> pair : pairMarketIds(desired, local).entrySet()) {
            if (marketIds.learn(pair.getKey(), pair.getValue())) {
                learned++;
            }
        }
        return learned;
    }

    /**
     * Pure half of {@link #learnMarketIds}: {@code hostMarketId -> localMarketId} for every identity
     * present on both sides with a market id on both sides.
     *
     * <p>A record with an empty market id contributes nothing -- that is a base captured before its
     * market existed, or a local base still mid-construction -- and an identity present on only one
     * side contributes nothing either, because there is no pair to make.
     */
    static Map<String, String> pairMarketIds(Collection<CoopBaseRecord> desired,
                                             Collection<CoopBaseRecord> local) {
        Map<String, CoopBaseRecord> have = byIdentity(local);
        Map<String, String> pairs = new LinkedHashMap<>();
        for (Map.Entry<String, CoopBaseRecord> entry : byIdentity(desired).entrySet()) {
            CoopBaseRecord wanted = entry.getValue();
            CoopBaseRecord mine = have.get(entry.getKey());
            if (mine == null || wanted.marketId().isEmpty() || mine.marketId().isEmpty()) {
                continue;
            }
            pairs.put(wanted.marketId(), mine.marketId());
        }
        return pairs;
    }

    // ---- Pure decision functions (unit-tested) ------------------------------------------------

    /** Only the guest reconstructs bases; the host runs vanilla base simulation unchanged. */
    public static boolean reconcilesForRole(CoopConnectionRole role) {
        return role == CoopConnectionRole.GUEST;
    }

    /** What the guest must do to one base identity to match the host. */
    public enum ActionType {
        /** Present locally, absent from the host set: end it. */
        REMOVE,
        /**
         * Present on both but the faction differs. Faction is fixed at construction (it is baked into
         * the market, the station entity and the commander), so there is no in-place update.
         */
        RECREATE,
        /** Present on both, only the tier / {@code isLarge} attribute differs: update in place. */
        UPDATE_ATTR,
        /** Absent locally: construct it. */
        ADD
    }

    /** One reconcile step. {@link #record()} always carries the <em>desired</em> (host) values. */
    public record Action(ActionType type, CoopBaseRecord record) {
        public Action {
            type = Objects.requireNonNull(type, "type");
            record = Objects.requireNonNull(record, "record");
        }
    }

    /**
     * The reconcile decision table, keyed by {@code (kind, systemId)}. Ordering is deterministic and
     * removal-first so a RECREATE never briefly holds two bases in one system.
     *
     * <p>Duplicate identities in either input are collapsed last-wins; vanilla cannot produce them,
     * but a malformed payload must not make the plan quadratic or non-deterministic.
     *
     * <p><b>{@link CoopBaseRecord#marketId()} is not compared</b> (Phase 32 addition A), and cannot
     * be: the desired record carries the host's market id and the local one carries the guest's, and
     * for a correctly mirrored base those two <em>always</em> differ. Reading that as an attribute
     * change would issue an UPDATE_ATTR on every single reconcile pass, forever, for every base.
     * The pairing it does drive is {@link #pairMarketIds}, which runs after the plan, not inside it.
     */
    public static List<Action> plan(Collection<CoopBaseRecord> desired, Collection<CoopBaseRecord> local) {
        Map<String, CoopBaseRecord> want = byIdentity(desired);
        Map<String, CoopBaseRecord> have = byIdentity(local);

        List<Action> removes = new ArrayList<>();
        List<Action> recreates = new ArrayList<>();
        List<Action> updates = new ArrayList<>();
        List<Action> adds = new ArrayList<>();

        for (Map.Entry<String, CoopBaseRecord> entry : have.entrySet()) {
            CoopBaseRecord wanted = want.get(entry.getKey());
            if (wanted == null) {
                removes.add(new Action(ActionType.REMOVE, entry.getValue()));
            }
        }
        for (Map.Entry<String, CoopBaseRecord> entry : want.entrySet()) {
            CoopBaseRecord wanted = entry.getValue();
            CoopBaseRecord mine = have.get(entry.getKey());
            if (mine == null) {
                adds.add(new Action(ActionType.ADD, wanted));
            } else if (!mine.factionId().equals(wanted.factionId())) {
                recreates.add(new Action(ActionType.RECREATE, wanted));
            } else if (!attrEquals(mine.attr(), wanted.attr())) {
                updates.add(new Action(ActionType.UPDATE_ATTR, wanted));
            }
        }

        List<Action> plan = new ArrayList<>(
                removes.size() + recreates.size() + updates.size() + adds.size());
        plan.addAll(removes);
        plan.addAll(recreates);
        plan.addAll(updates);
        plan.addAll(adds);
        return plan;
    }

    private static boolean attrEquals(String a, String b) {
        return a.equalsIgnoreCase(b);
    }

    private static Map<String, CoopBaseRecord> byIdentity(Collection<CoopBaseRecord> records) {
        // LinkedHashMap: the plan's within-bucket order follows input order, so it is reproducible.
        Map<String, CoopBaseRecord> byKey = new LinkedHashMap<>();
        if (records != null) {
            for (CoopBaseRecord record : records) {
                if (record != null) {
                    byKey.put(record.identityKey(), record);
                }
            }
        }
        return byKey;
    }

    /** What one reconcile pass did; {@code failed} counts identities we gave up constructing. */
    public record Summary(int added, int removed, int updated, int recreated, int failed) {
        public boolean isNoOp() {
            return added == 0 && removed == 0 && updated == 0 && recreated == 0 && failed == 0;
        }

        @Override
        public String toString() {
            return "added=" + added + " removed=" + removed + " updated=" + updated
                    + " recreated=" + recreated + " failed=" + failed;
        }
    }

    /**
     * Executes {@link #plan} against a {@link BaseWorld}. Idempotent: applying the same desired set
     * twice produces an empty plan the second time, because {@code world.localBases()} then reports
     * exactly what was created.
     *
     * @param failedKeys identity keys to skip constructing (mutated: failures are added). A base whose
     *                   constructor bails out — vanilla ends the intel and returns when the system has
     *                   no valid station location — would otherwise be retried on every single pass.
     */
    public static Summary apply(BaseWorld world, Collection<CoopBaseRecord> desired, Set<String> failedKeys) {
        Objects.requireNonNull(world, "world");
        int added = 0;
        int removed = 0;
        int updated = 0;
        int recreated = 0;
        int failed = 0;

        for (Action action : plan(desired, world.localBases())) {
            switch (action.type()) {
                case REMOVE -> {
                    world.remove(action.record());
                    removed++;
                }
                case RECREATE -> {
                    world.remove(action.record());
                    if (construct(world, action.record(), failedKeys)) {
                        recreated++;
                    } else {
                        failed++;
                    }
                }
                case UPDATE_ATTR -> {
                    if (world.updateAttr(action.record())) {
                        updated++;
                    } else {
                        // Documented fallback: no in-place setter worked, so rebuild the base.
                        world.remove(action.record());
                        if (construct(world, action.record(), failedKeys)) {
                            recreated++;
                        } else {
                            failed++;
                        }
                    }
                }
                case ADD -> {
                    if (failedKeys != null && failedKeys.contains(action.record().identityKey())) {
                        continue;
                    }
                    if (construct(world, action.record(), failedKeys)) {
                        added++;
                    } else {
                        failed++;
                    }
                }
            }
        }

        // Every PirateActivityIntel on a guest is derived from a base we mirror (the guest's own base
        // managers are suppressed), and the mirrored base re-mints one whenever it re-picks a target
        // against its own local system list. End them unconditionally, every pass.
        world.endDerivedActivityIntel();
        return new Summary(added, removed, updated, recreated, failed);
    }

    /**
     * Moves every mirrored base to the host's name and orbit ({@link CoopBaseRecord#place()}), after
     * {@link #apply} has made sure each one exists. Bases whose construction failed and bases already
     * moved approximately are skipped. Idempotent: a base already where the host has it is left
     * alone ({@link CoopBasePlace#differsFrom}).
     *
     * @return how many bases moved this pass
     */
    public static int placeAll(BaseWorld world, Collection<CoopBaseRecord> desired, Set<String> failedKeys,
                               Set<String> approximateKeys) {
        Objects.requireNonNull(world, "world");
        int moved = 0;
        if (desired == null) {
            return 0;
        }
        for (CoopBaseRecord record : desired) {
            if (record == null || !record.place().known()) {
                continue;
            }
            String key = record.identityKey();
            if ((failedKeys != null && failedKeys.contains(key))
                    || (approximateKeys != null && approximateKeys.contains(key))) {
                continue;
            }
            PlaceResult result;
            try {
                result = world.place(record);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopBaseAuthority.class, "Failed to move mirrored base in " + record.systemId(), ex);
                result = PlaceResult.UNCHANGED;
            }
            if (result == PlaceResult.MOVED || result == PlaceResult.APPROXIMATE) {
                moved++;
            }
            if (result == PlaceResult.APPROXIMATE && approximateKeys != null) {
                approximateKeys.add(key);
            }
        }
        return moved;
    }

    /** What {@link BaseWorld#place} did. */
    public enum PlaceResult {
        /** Already where the host has it, no local copy, or nothing to read. */
        UNCHANGED,
        /** Moved onto the host's exact orbit and name. */
        MOVED,
        /** The host's orbit focus is not in this game; placed at the host's position instead. */
        APPROXIMATE
    }

    private static boolean construct(BaseWorld world, CoopBaseRecord record, Set<String> failedKeys) {
        if (world.create(record)) {
            return true;
        }
        if (failedKeys != null) {
            failedKeys.add(record.identityKey());
        }
        return false;
    }

    // ---- Seams --------------------------------------------------------------------------------

    /**
     * Seam over the guest's engine state so {@link #apply} stays a pure, testable decision function.
     * The engine-typed implementation is {@code SectorBaseWorld}; tests drive a fake.
     */
    public interface BaseWorld {
        /** The bases the guest currently mirrors, as records. */
        List<CoopBaseRecord> localBases();

        /** Construct the base and run its post-construction fixups. False = construction failed. */
        boolean create(CoopBaseRecord record);

        /** End + remove the base and despawn its station entity. Missing base = no-op. */
        void remove(CoopBaseRecord record);

        /** Update tier / {@code isLarge} in place. False = caller falls back to destroy + recreate. */
        boolean updateAttr(CoopBaseRecord record);

        /** End every {@code PirateActivityIntel} the mirrored bases spawned. */
        void endDerivedActivityIntel();

        /**
         * Move the local copy of this base to {@code desired.place()}: its name, orbit focus, radius,
         * period and angle (advanced to now). A world that cannot move bases leaves them.
         */
        default PlaceResult place(CoopBaseRecord desired) {
            return PlaceResult.UNCHANGED;
        }

        /**
         * #95, guest: the bases the local player destroyed in a battle on this game (vanilla's kill
         * result is set and the intel is ending), as records carrying this engine's market id.
         */
        default List<CoopBaseRecord> locallyDestroyedBases() {
            return List.of();
        }

        /**
         * #95, guest: clears any bounty a mirrored base rolled for itself. The bounty is the host
         * base's, paid once on the host when either player destroys it; a mirror that kept its own
         * would pay the guest a second time. Returns how many it cleared.
         */
        default int suppressLocalBounties() {
            return 0;
        }

        /**
         * #95, host: runs vanilla's kill path on the live base whose market id is
         * {@code hostMarketId}, as though the player had destroyed its station. A base that is
         * missing or already ending is {@link PartnerKill#NOT_LIVE}.
         */
        default PartnerKill destroyForPartner(String hostMarketId) {
            return PartnerKill.NOT_LIVE;
        }
    }

    /**
     * Engine-typed {@link BaseWorld}. Instantiated only on the guest, only while a session is live.
     *
     * <p>The constructors roll their own orbit, name and commander from {@code Misc.random} and mint
     * their own {@code genUID} market, so the guest's copy of a base is first built somewhere else in
     * the same system under a different name. {@link #place} then moves it to the host's name and
     * orbit. <b>Accepted divergence:</b> the base commander (a person rolled in the constructor) is
     * still the guest's own.
     */
    private static final class SectorBaseWorld implements BaseWorld {
        private final SectorAPI sector;
        private final IntelManagerAPI intel;

        private SectorBaseWorld(SectorAPI sector) {
            this.sector = sector;
            this.intel = sector.getIntelManager();
        }

        @Override
        public List<CoopBaseRecord> localBases() {
            List<CoopBaseRecord> records = new ArrayList<>();
            for (Object base : liveBaseIntel()) {
                CoopBaseRecord record = toRecord(base);
                if (record != null) {
                    records.add(record);
                }
            }
            return records;
        }

        @Override
        public boolean create(CoopBaseRecord record) {
            StarSystemAPI system = resolveSystem(record.systemId());
            if (system == null) {
                CoopLog.warn(CoopBaseAuthority.class,
                        "Cannot mirror host base: unknown system id " + record.systemId());
                return false;
            }
            try {
                BaseIntelPlugin created;
                if (record.kind() == CoopBaseRecord.Kind.PIRATE) {
                    PirateBaseIntel.PirateBaseTier tier = parseTier(record.attr());
                    if (tier == null) {
                        CoopLog.warn(CoopBaseAuthority.class,
                                "Cannot mirror host pirate base: unknown tier " + record.attr());
                        return false;
                    }
                    created = new PirateBaseIntel(system, record.factionId(), tier);
                } else {
                    LuddicPathBaseIntel path = new LuddicPathBaseIntel(system, record.factionId());
                    created = path;
                    // isLarge is rolled inside the constructor and has no setter; force it to the
                    // host's value so patrol count/quality match. Known residual divergence: the
                    // station module was already picked from the locally-rolled value and vanilla
                    // never re-picks it (LuddicPathBaseIntel calls updateStationIfNeeded only from
                    // the constructor, and a second call re-adds the same industry id), so a flipped
                    // base keeps the other size's station art/defences. Cosmetic + minor defence
                    // strength; not worth re-entering a protected side-effectful method for.
                    if (!setLarge(path, record.isLarge())) {
                        CoopLog.warn(CoopBaseAuthority.class,
                                "Mirrored Pather base in " + record.systemId()
                                        + " kept its locally-rolled isLarge (field write failed)");
                    }
                }
                // The PirateBaseIntel constructor ends with updateTarget() -> new PirateActivityIntel
                // against a target IT picked locally. It is ended by the endDerivedActivityIntel()
                // sweep at the end of this same reconcile pass, so no separate call is needed here.
                //
                // Vanilla bails out of the constructor (endImmediately + return) when the system has
                // no valid station location or name. Report that as a failure so we stop retrying.
                if (created.isEnding() || created.isEnded()) {
                    CoopLog.warn(CoopBaseAuthority.class, "Host base in " + record.systemId()
                            + " could not be placed locally; vanilla ended it during construction");
                    return false;
                }
                return true;
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopBaseAuthority.class,
                        "Failed to construct mirrored base in " + record.systemId(), ex);
                return false;
            }
        }

        @Override
        public void remove(CoopBaseRecord record) {
            for (Object base : liveBaseIntel()) {
                CoopBaseRecord local = toRecord(base);
                if (local != null && local.sameIdentity(record)) {
                    endActivityIntelFrom(base);
                    endAndRemove(base);
                }
            }
        }

        @Override
        public boolean updateAttr(CoopBaseRecord record) {
            for (Object base : liveBaseIntel()) {
                CoopBaseRecord local = toRecord(base);
                if (local == null || !local.sameIdentity(record)) {
                    continue;
                }
                if (base instanceof PirateBaseIntel pirate) {
                    PirateBaseIntel.PirateBaseTier tier = parseTier(record.attr());
                    return tier != null && setTier(pirate, tier);
                }
                if (base instanceof LuddicPathBaseIntel path) {
                    return setLarge(path, record.isLarge());
                }
            }
            return false;
        }

        @Override
        public PlaceResult place(CoopBaseRecord desired) {
            CoopBasePlace want = desired.place();
            if (!want.known()) {
                return PlaceResult.UNCHANGED;
            }
            for (Object base : liveBaseIntel()) {
                CoopBaseRecord local = toRecord(base);
                if (local == null || !local.sameIdentity(desired)) {
                    continue;
                }
                SectorEntityToken entity = baseEntity(base);
                if (entity == null) {
                    return PlaceResult.UNCHANGED;
                }
                float angleNow = want.angleAfter(elapsedDaysSince(sector, want.stamp()));
                if (!want.differsFrom(local.place(), angleNow)) {
                    return PlaceResult.UNCHANGED;
                }
                PlaceResult result = moveTo(entity, marketOf(base), want, angleNow);
                CoopLog.info(CoopBaseAuthority.class, "Coop moved the mirrored " + desired.kind() + " base in "
                        + desired.systemId() + " to the host's " + (result == PlaceResult.APPROXIMATE
                        ? "position (its orbit focus " + want.focusId() + " is not in this game)" : "orbit")
                        + (want.name().isEmpty() ? "" : ", named " + want.name()));
                return result;
            }
            return PlaceResult.UNCHANGED;
        }

        @Override
        public List<CoopBaseRecord> locallyDestroyedBases() {
            List<CoopBaseRecord> records = new ArrayList<>();
            addDestroyed(records, PirateBaseIntel.class);
            addDestroyed(records, LuddicPathBaseIntel.class);
            return records;
        }

        private void addDestroyed(List<CoopBaseRecord> out, Class<?> type) {
            List<IntelInfoPlugin> items = intel.getIntel(type);
            if (items == null) {
                return;
            }
            for (IntelInfoPlugin item : items) {
                if (item instanceof BaseIntelPlugin plugin && plugin.isEnding() && destroyedByPlayer(item)) {
                    CoopBaseRecord record = toRecord(item, true);
                    if (record != null) {
                        out.add(record);
                    }
                }
            }
        }

        @Override
        public int suppressLocalBounties() {
            int cleared = 0;
            for (Object base : liveBaseIntel()) {
                if (clearBounty(base)) {
                    SectorEntityToken entity = baseEntity(base);
                    if (entity != null) {
                        Misc.makeUnimportant(entity, "baseBounty");
                    }
                    cleared++;
                }
            }
            return cleared;
        }

        /**
         * Vanilla's own kill, driven by hand: {@code reportFleetDespawnedToListener} is what the
         * station fleet's death calls on the base ({@code PirateBaseIntel.java:707},
         * {@code LuddicPathBaseIntel.java:462}). Given the station and a {@link CoopPartnerKillBattle}
         * with the host's player on the winning side, it fades the station, ends the intel (which
         * drops the market from the economy in {@code notifyEnding}), pays a bounty into this
         * wallet with its reputation, sends the "destroyed" update, counts the kill on the base
         * manager and, for a Pather base, disrupts its cells. The station fleet, which never fought
         * here, is then taken out of the location so nothing is left to engage.
         */
        @Override
        public PartnerKill destroyForPartner(String hostMarketId) {
            for (Object base : liveBaseIntel()) {
                MarketAPI market = marketOf(base);
                if (market == null || !hostMarketId.equals(market.getId())) {
                    continue;
                }
                SectorEntityToken entity = baseEntity(base);
                String name = entity == null || entity.getName() == null ? "" : entity.getName();
                CampaignFleetAPI station = Misc.getStationFleet(market);
                CampaignFleetAPI player = sector.getPlayerFleet();
                // Fork #110: what the kill is worth on the colony crisis meter, read while the base
                // still stands (vanilla's pirate test reads the live base).
                coop.colony.CoopCrisisBaseCredit.Credit crisisCredit = coop.colony.CoopCrisisBaseCredit.assess(base);
                if (station != null && player != null && base instanceof FleetEventListener listener) {
                    listener.reportFleetDespawnedToListener(station,
                            CampaignEventListener.FleetDespawnReason.DESTROYED_BY_BATTLE,
                            new CoopPartnerKillBattle(player, station));
                }
                BaseIntelPlugin plugin = (BaseIntelPlugin) base;
                if (!plugin.isEnding()) {
                    // The listener did not take it: the base never attached to this station fleet.
                    // End it the same way, without the bounty, rather than leave it standing.
                    CoopLog.warn(CoopBaseAuthority.class, "Coop base market=" + hostMarketId
                            + " did not end through its own kill path; ending it directly (no bounty)");
                    if (entity != null) {
                        Misc.fadeAndExpire(entity);
                    }
                    plugin.endAfterDelay();
                }
                removeFleet(station);
                // Vanilla adds this only in HostileActivityEventIntel.reportBattleOccurred, which a
                // partner's kill never reaches.
                coop.colony.CoopCrisisBaseCredit.apply(crisisCredit, name);
                return new PartnerKill(true, paymentOf(base), name);
            }
            return PartnerKill.NOT_LIVE;
        }

        private static void removeFleet(CampaignFleetAPI fleet) {
            if (fleet == null) {
                return;
            }
            try {
                LocationAPI location = fleet.getContainingLocation();
                if (location != null) {
                    location.removeEntity(fleet);
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopBaseAuthority.class, "Failed to remove a destroyed base's station fleet", ex);
            }
        }

        private static MarketAPI marketOf(Object base) {
            if (base instanceof PirateBaseIntel pirate) {
                return pirate.getMarket();
            }
            if (base instanceof LuddicPathBaseIntel path) {
                return path.getMarket();
            }
            return null;
        }

        @Override
        public void endDerivedActivityIntel() {
            for (Object activity : collectIncludingQueued(PirateActivityIntel.class)) {
                endAndRemove(activity);
            }
        }

        /** Ends the activity intel a specific base spawned; ordering matters, see {@link #remove}. */
        private void endActivityIntelFrom(Object base) {
            for (Object activity : collectIncludingQueued(PirateActivityIntel.class)) {
                try {
                    if (((PirateActivityIntel) activity).getSource() == base) {
                        endAndRemove(activity);
                    }
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopBaseAuthority.class, "Failed to read activity intel source", ex);
                }
            }
        }

        /**
         * {@code endImmediately()} drops the hidden market from the economy and clears listeners and
         * radio chatter; {@code removeIntel} is explicit because the guest's base managers are
         * suppressed and nothing drains ended intel. The station entity needs its own removal —
         * vanilla only despawns it when a bounty fleet destroys the base, so plain ending leaves a
         * floating station with a de-registered market (the same gap the session-start cleanup in
         * {@code CoopNpcFleetSuppressor} closes).
         */
        private void endAndRemove(Object item) {
            try {
                SectorEntityToken entity = baseEntity(item);
                if (item instanceof BaseIntelPlugin plugin) {
                    plugin.endImmediately();
                }
                if (item instanceof IntelInfoPlugin plugin) {
                    intel.removeIntel(plugin);
                }
                despawn(entity);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopBaseAuthority.class, "Failed to end mirrored base intel", ex);
            }
        }

        private static void despawn(SectorEntityToken entity) {
            if (entity == null) {
                return;
            }
            LocationAPI location = entity.getContainingLocation();
            if (location != null) {
                location.removeEntity(entity);
            }
        }

        private static SectorEntityToken baseEntity(Object item) {
            if (item instanceof PirateBaseIntel pirate) {
                return pirate.getEntity();
            }
            if (item instanceof LuddicPathBaseIntel path) {
                return path.getEntity();
            }
            return null;
        }

        private List<Object> liveBaseIntel() {
            List<Object> bases = new ArrayList<>(collect(PirateBaseIntel.class));
            bases.addAll(collect(LuddicPathBaseIntel.class));
            return bases;
        }

        private List<Object> collect(Class<?> type) {
            return liveIntel(intel, type);
        }

        /** {@link #collect} plus the comm queue — see {@link #liveIntelIncludingQueued}. */
        private List<Object> collectIncludingQueued(Class<?> type) {
            return liveIntelIncludingQueued(intel, type);
        }

        /**
         * Resolves a star system by id against the local deterministic skeleton. Id first (that is
         * what the host sent); name is a defensive second pass because {@code getStarSystem(String)}
         * matches on name, not id.
         */
        private StarSystemAPI resolveSystem(String systemId) {
            if (systemId.isEmpty()) {
                return null;
            }
            List<StarSystemAPI> systems = sector.getStarSystems();
            if (systems == null) {
                return null;
            }
            for (StarSystemAPI system : systems) {
                if (system != null && systemId.equals(CoopLocations.keyOf(system))) {
                    return system;
                }
            }
            for (StarSystemAPI system : systems) {
                if (system != null && systemId.equals(system.getName())) {
                    return system;
                }
            }
            return null;
        }
    }

    // ---- Engine record mapping ----------------------------------------------------------------

    /** Maps a live {@code PirateBaseIntel} / {@code LuddicPathBaseIntel} to its wire record. */
    static CoopBaseRecord toRecord(Object intel) {
        return toRecord(intel, false);
    }

    /**
     * {@link #toRecord(Object)}, or with {@code anyState} also for a base that is ending or ended
     * (#95: the record of a base the local player just destroyed).
     */
    static CoopBaseRecord toRecord(Object intel, boolean anyState) {
        try {
            if (intel instanceof PirateBaseIntel pirate) {
                if (!anyState && (pirate.isEnding() || pirate.isEnded())) {
                    return null;
                }
                StarSystemAPI system = pirate.getSystem();
                PirateBaseIntel.PirateBaseTier tier = pirate.getTier();
                if (system == null || tier == null) {
                    return null;
                }
                return CoopBaseRecord.pirate(CoopLocations.keyOf(system), factionId(pirate.getMarket()),
                        tier.name(), marketId(pirate.getMarket())).withPlace(placeOf(pirate.getEntity()));
            }
            if (intel instanceof LuddicPathBaseIntel path) {
                if (!anyState && (path.isEnding() || path.isEnded())) {
                    return null;
                }
                StarSystemAPI system = path.getSystem();
                if (system == null) {
                    return null;
                }
                return CoopBaseRecord.pather(CoopLocations.keyOf(system), factionId(path.getMarket()),
                        path.isLarge(), marketId(path.getMarket())).withPlace(placeOf(path.getEntity()));
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopBaseAuthority.class, "Failed to read base intel", ex);
        }
        return null;
    }

    /**
     * Where this engine put a base's station and what it called it, stamped with the campaign clock;
     * {@link CoopBasePlace#NONE} with no entity or on any engine error (a placement is a nicety, never
     * a reason to drop the base from the set).
     */
    static CoopBasePlace placeOf(SectorEntityToken entity) {
        if (entity == null) {
            return CoopBasePlace.NONE;
        }
        try {
            SectorEntityToken focus = entity.getOrbitFocus();
            Vector2f at = entity.getLocation();
            SectorAPI sector = Global.getSector();
            long stamp = sector == null || sector.getClock() == null ? 0L : sector.getClock().getTimestamp();
            String name = entity.getName() == null ? "" : entity.getName();
            if (focus == null || focus.getId() == null) {
                return new CoopBasePlace(name, "", 0f, 0f, 0f, stamp,
                        at == null ? 0f : at.x, at == null ? 0f : at.y);
            }
            return new CoopBasePlace(name, focus.getId(), entity.getCircularOrbitRadius(),
                    entity.getCircularOrbitPeriod(), entity.getCircularOrbitAngle(), stamp,
                    at == null ? 0f : at.x, at == null ? 0f : at.y);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopBaseAuthority.class, "Failed to read a base's placement", ex);
            return CoopBasePlace.NONE;
        }
    }

    /**
     * Moves one mirrored base's station (and market name) onto the host's placement, {@code angleNow}
     * being the host's angle advanced to now. Package-private for the proxy-entity tests.
     */
    static PlaceResult moveTo(SectorEntityToken entity, MarketAPI market, CoopBasePlace want, float angleNow) {
        if (!want.name().isEmpty()) {
            entity.setName(want.name());
            if (market != null) {
                market.setName(want.name());
            }
        }
        if (!want.orbits()) {
            entity.setFixedLocation(want.x(), want.y());
            return PlaceResult.MOVED;
        }
        LocationAPI location = entity.getContainingLocation();
        SectorEntityToken focus = location == null ? null : location.getEntityById(want.focusId());
        float spin = spinOf(entity);
        if (focus != null) {
            orbit(entity, focus, angleNow, want.radius(), want.periodDays(), spin);
            return PlaceResult.MOVED;
        }
        // The focus is not a seed-generated entity here (a terrain field, say). Put the base where
        // the host had it at the stamp, orbiting the system's centre at that distance.
        SectorEntityToken center = location instanceof StarSystemAPI system ? system.getCenter() : null;
        if (center == null) {
            entity.setFixedLocation(want.x(), want.y());
            return PlaceResult.APPROXIMATE;
        }
        Vector2f c = center.getLocation();
        float dx = want.x() - c.x;
        float dy = want.y() - c.y;
        float radius = (float) Math.sqrt(dx * dx + dy * dy);
        float angle = (float) Math.toDegrees(Math.atan2(dy, dx));
        orbit(entity, center, CoopBasePlace.normalize(angle + angleNow - want.angle()), radius,
                want.periodDays(), spin);
        return PlaceResult.APPROXIMATE;
    }

    /** Vanilla's {@code BaseThemeGenerator.convertOrbitWithSpin}, keeping this station's spin. */
    static void orbit(SectorEntityToken entity, SectorEntityToken focus, float angle, float radius,
                      float period, float spin) {
        entity.setCircularOrbitWithSpin(focus, angle, radius, period, spin, spin);
        if (entity.getOrbit() instanceof CircularOrbitWithSpinAPI withSpin) {
            withSpin.setSpinVel(spin);
        }
    }

    /** The station's current spin; vanilla's base stations spin at -5 degrees a day. */
    static float spinOf(SectorEntityToken entity) {
        if (entity.getOrbit() instanceof CircularOrbitWithSpinAPI withSpin) {
            return withSpin.getSpinVel();
        }
        return -5f;
    }

    /** Game days since {@code stamp} on this engine's clock; 0 when unreadable. */
    static float elapsedDaysSince(SectorAPI sector, long stamp) {
        try {
            if (sector == null || sector.getClock() == null || stamp == 0L) {
                return 0f;
            }
            return sector.getClock().getElapsedDaysSince(stamp);
        } catch (RuntimeException | LinkageError ex) {
            return 0f;
        }
    }

    private static String factionId(MarketAPI market) {
        return market == null || market.getFactionId() == null ? "" : market.getFactionId();
    }

    /**
     * The emitting engine's id for this base's market, or {@code ""} when the base has none yet.
     *
     * <p>Phase 32 addition A. On the host this is the id every {@code MARKET_*} message will name;
     * on the guest it is what the local copy answers to, and pairing the two by
     * {@code (kind, systemId)} is what fills {@link CoopMarketIds}. The base constructors mint it
     * with {@code createMarket(Misc.genUID(), ...)} and register it with the economy
     * ({@code PirateBaseIntel.java:173} and {@code :255}, {@code LuddicPathBaseIntel.java:122}), so
     * it both differs per engine and is resolvable through {@code economy.getMarket} on each.
     */
    private static String marketId(MarketAPI market) {
        return market == null || market.getId() == null ? "" : market.getId();
    }

    private static PirateBaseIntel.PirateBaseTier parseTier(String attr) {
        try {
            return PirateBaseIntel.PirateBaseTier.valueOf(attr.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException ex) {
            return null;
        }
    }

    // ---- MethodHandles field access -----------------------------------------------------------
    //
    // Starfarer's script classloader hard-blocks java.lang.reflect ("File access and reflection are
    // not allowed to scripts"). java.lang.invoke is NOT on that denylist, so the two private base
    // strength fields are read/written with MethodHandles - the proven CoopBarSync pattern. Both are
    // set-only here and every failure degrades to "the mirrored base keeps its locally-rolled
    // strength", never to a crash.

    private static MethodHandle tierSetter;
    private static MethodHandle largeSetter;
    private static boolean handlesResolved;

    /**
     * {@code PirateBaseIntel.tier} is {@code protected} with a getter but no setter. Writing it is
     * enough: the intel's own {@code advanceImpl} ends with {@code updateStationIfNeeded()}, which
     * compares {@code matchedStationToTier} against {@code tier} and rebuilds the station module the
     * next frame.
     */
    static boolean setTier(PirateBaseIntel intel, PirateBaseIntel.PirateBaseTier tier) {
        try {
            resolveHandles();
            if (tierSetter == null) {
                return false;
            }
            tierSetter.invoke(intel, tier);
            return true;
        } catch (Throwable t) {
            CoopLog.warn(CoopBaseAuthority.class, "Failed to set pirate base tier", t);
            return false;
        }
    }

    /**
     * {@code LuddicPathBaseIntel.large} is {@code protected}, rolled inside the constructor
     * ({@code random.nextFloat() > 0.5f}) and never a parameter, so the host's value can only be
     * forced in. Writing it fixes patrol count/quality (every read of {@code large} in the fleet
     * sizing path). It does <em>not</em> retro-fit the station module — see {@code create}.
     */
    static boolean setLarge(LuddicPathBaseIntel intel, boolean large) {
        try {
            resolveHandles();
            if (largeSetter == null) {
                return false;
            }
            largeSetter.invoke(intel, large);
            return true;
        } catch (Throwable t) {
            CoopLog.warn(CoopBaseAuthority.class, "Failed to set Luddic-Path base isLarge", t);
            return false;
        }
    }

    // #95: the kill result and the bounty. Both are protected fields with no getter on either base
    // class (0.98a source: PirateBaseIntel.result / bountyData, LuddicPathBaseIntel.result /
    // bountyData). Each handle resolves on its own, and a missing one degrades: no kill result means
    // the guest's kill is not reported (the old behaviour), no bounty handle means the guest's mirror
    // keeps a bounty it rolled itself, and no payment read means the host's feed says 0.

    private static MethodHandle pirateResultGetter;
    private static MethodHandle pathResultGetter;
    private static MethodHandle pirateBountyGetter;
    private static MethodHandle pirateBountySetter;
    private static MethodHandle pathBountyGetter;
    private static MethodHandle pathBountySetter;
    private static boolean killHandlesResolved;

    private static synchronized void resolveKillHandles() {
        if (killHandlesResolved) {
            return;
        }
        killHandlesResolved = true;
        MethodHandles.Lookup pirate = null;
        MethodHandles.Lookup path = null;
        try {
            pirate = MethodHandles.privateLookupIn(PirateBaseIntel.class, MethodHandles.lookup());
            path = MethodHandles.privateLookupIn(LuddicPathBaseIntel.class, MethodHandles.lookup());
        } catch (Throwable t) {
            CoopLog.warn(CoopBaseAuthority.class, "Base kill and bounty fields are not reachable", t);
        }
        Class<?> result = PersonBountyIntel.BountyResult.class;
        Class<?> bounty = PirateBaseIntel.BaseBountyData.class;
        pirateResultGetter = getter(pirate, PirateBaseIntel.class, "result", result);
        pathResultGetter = getter(path, LuddicPathBaseIntel.class, "result", result);
        pirateBountyGetter = getter(pirate, PirateBaseIntel.class, "bountyData", bounty);
        pathBountyGetter = getter(path, LuddicPathBaseIntel.class, "bountyData", bounty);
        pirateBountySetter = setter(pirate, PirateBaseIntel.class, "bountyData", bounty);
        pathBountySetter = setter(path, LuddicPathBaseIntel.class, "bountyData", bounty);
    }

    private static MethodHandle getter(MethodHandles.Lookup lookup, Class<?> owner, String name, Class<?> type) {
        if (lookup == null) {
            return null;
        }
        try {
            return lookup.findGetter(owner, name, type);
        } catch (Throwable t) {
            CoopLog.warn(CoopBaseAuthority.class, "No " + owner.getSimpleName() + "." + name + " to read", t);
            return null;
        }
    }

    private static MethodHandle setter(MethodHandles.Lookup lookup, Class<?> owner, String name, Class<?> type) {
        if (lookup == null) {
            return null;
        }
        try {
            return lookup.findSetter(owner, name, type);
        } catch (Throwable t) {
            CoopLog.warn(CoopBaseAuthority.class, "No " + owner.getSimpleName() + "." + name + " to write", t);
            return null;
        }
    }

    /** Vanilla's kill result on a base, or null (none yet, or unreadable). */
    static PersonBountyIntel.BountyResult killResult(Object base) {
        resolveKillHandles();
        MethodHandle getter = base instanceof PirateBaseIntel ? pirateResultGetter
                : base instanceof LuddicPathBaseIntel ? pathResultGetter : null;
        if (getter == null) {
            return null;
        }
        try {
            return (PersonBountyIntel.BountyResult) getter.invoke(base);
        } catch (Throwable t) {
            CoopLog.warn(CoopBaseAuthority.class, "Failed to read a base's kill result", t);
            return null;
        }
    }

    /** True when vanilla ended this base because the local player's side destroyed its station. */
    static boolean destroyedByPlayer(Object base) {
        PersonBountyIntel.BountyResult result = killResult(base);
        return result != null && isPlayerKill(result.type);
    }

    /** The result types {@code reportFleetDespawnedToListener} sets when the player was in the battle. */
    static boolean isPlayerKill(PersonBountyIntel.BountyResultType type) {
        return type == PersonBountyIntel.BountyResultType.END_PLAYER_BOUNTY
                || type == PersonBountyIntel.BountyResultType.END_PLAYER_NO_REWARD
                || type == PersonBountyIntel.BountyResultType.END_PLAYER_NO_BOUNTY;
    }

    /** The bounty vanilla paid for this base's kill, 0 when none or unreadable. */
    static int paymentOf(Object base) {
        PersonBountyIntel.BountyResult result = killResult(base);
        return result == null ? 0 : Math.max(0, result.payment);
    }

    /** Clears a base's own bounty; true when there was one and it is gone. */
    static boolean clearBounty(Object base) {
        resolveKillHandles();
        MethodHandle getter = base instanceof PirateBaseIntel ? pirateBountyGetter
                : base instanceof LuddicPathBaseIntel ? pathBountyGetter : null;
        MethodHandle setter = base instanceof PirateBaseIntel ? pirateBountySetter
                : base instanceof LuddicPathBaseIntel ? pathBountySetter : null;
        if (getter == null || setter == null) {
            return false;
        }
        try {
            if (getter.invoke(base) == null) {
                return false;
            }
            setter.invoke(base, (PirateBaseIntel.BaseBountyData) null);
            return true;
        } catch (Throwable t) {
            CoopLog.warn(CoopBaseAuthority.class, "Failed to clear a mirrored base's own bounty", t);
            return false;
        }
    }

    private static synchronized void resolveHandles() throws Throwable {
        if (handlesResolved) {
            return;
        }
        handlesResolved = true;
        MethodHandles.Lookup pirate =
                MethodHandles.privateLookupIn(PirateBaseIntel.class, MethodHandles.lookup());
        tierSetter = pirate.findSetter(PirateBaseIntel.class, "tier", PirateBaseIntel.PirateBaseTier.class);
        MethodHandles.Lookup path =
                MethodHandles.privateLookupIn(LuddicPathBaseIntel.class, MethodHandles.lookup());
        largeSetter = path.findSetter(LuddicPathBaseIntel.class, "large", boolean.class);
    }
}
