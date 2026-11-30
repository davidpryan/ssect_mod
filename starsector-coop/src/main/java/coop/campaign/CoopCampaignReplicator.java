package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.impl.campaign.terrain.DebrisFieldTerrainPlugin;
import com.fs.starfarer.api.campaign.CampaignTerrainAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.CommDirectoryAPI;
import com.fs.starfarer.api.campaign.CommDirectoryEntryAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.PlayerMarketTransaction;
import com.fs.starfarer.api.campaign.CampaignClockAPI;
import com.fs.starfarer.api.campaign.CampaignEventListener;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CustomCampaignEntityAPI;
import com.fs.starfarer.api.campaign.FleetDataAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.SpecialItemData;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.SubmarketPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.campaign.econ.SubmarketAPI;
import com.fs.starfarer.api.campaign.listeners.ColonyDecivListener;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.AbilityPlugin;
import com.fs.starfarer.api.characters.FullName;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetMemberStatusAPI;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.impl.campaign.CargoPodsEntityPlugin;
import com.fs.starfarer.api.impl.campaign.GateEntityPlugin;
import com.fs.starfarer.api.impl.campaign.events.OfficerManagerEvent;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.ids.Entities;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.ids.Submarkets;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.bar.PortsideBarData;
import com.fs.starfarer.api.impl.campaign.rulecmd.missions.GateCMD;
import com.fs.starfarer.api.impl.campaign.intel.bar.PortsideBarEvent;
import com.fs.starfarer.api.impl.campaign.intel.bar.events.BarEventManager;
import com.fs.starfarer.api.impl.campaign.intel.deciv.DecivTracker;
import com.fs.starfarer.api.impl.campaign.missions.hub.HubMission;
import com.fs.starfarer.api.impl.campaign.missions.hub.HubMissionBarEventWrapper;
import com.fs.starfarer.api.impl.campaign.submarkets.BaseSubmarketPlugin;
import com.fs.starfarer.api.loading.VariantSource;
import com.fs.starfarer.api.loading.WeaponGroupSpec;
import com.fs.starfarer.api.loading.WeaponGroupType;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import coop.colony.CoopAdminShare;
import coop.colony.CoopBlueprintShare;
import coop.colony.CoopColonyDamage;
import coop.colony.CoopColonyDamageLive;
import coop.colony.CoopColonyGrowth;
import coop.colony.CoopColonyGrowthLive;
import coop.colony.CoopColonyIncome;
import coop.colony.CoopConstructionRefunds;
import coop.colony.CoopDesignShare;
import coop.colony.CoopFactionShare;
import coop.colony.CoopPatherCells;
import coop.colony.CoopProductionHold;
import coop.colony.CoopProductionShare;
import coop.compat.nex.CoopLiveMarketEngine;
import coop.compat.nex.CoopMarketOwnershipSync;
import coop.compat.nex.CoopNexCompat;
import coop.colony.CoopColonyManagement;
import coop.colony.CoopColonySync;
import coop.colony.CoopExpeditionWarning;
import coop.colony.CoopExpeditionWarningSync;
import coop.colony.CoopCrisisMeter;
import coop.colony.CoopCrisisMeterSync;
import coop.colony.CoopRaidOutcomeSync;
import coop.debug.CoopOwnFleetProbe;
import coop.fleet.CoopGuestMirrorHandle;
import coop.fleet.CoopLocations;
import coop.fleet.CoopEntityIds;
import coop.rewards.CoopRewardSplitter;
import coop.ui.CoopFeed;
import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.net.CoopNetService;
import coop.session.CoopSessionState;
import coop.util.CoopDebug;
import coop.util.CoopGuard;
import coop.util.CoopLog;
import org.lwjgl.util.vector.Vector2f;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * Phase 12 hub: replicates host-authoritative campaign state across the coop session.
 *
 * <p>Covers shared reputation ({@link CoopRepDelta}), faction-to-faction relations
 * ({@link CoopFactionRelations}), the shared mission/bar pool + first-come claims
 * ({@link CoopMissionBoardSync}), host-authoritative market contents + transactions
 * ({@link CoopMarketSync}), salvage/exploration/construction world deltas ({@link CoopWorldDelta}),
 * and world-affecting ability arbitration ({@link CoopAbilityArbiter}).
 *
 * <p><b>Authority model.</b> The host owns every shared model. It captures vanilla events through
 * {@link CoopCampaignEventListener} and broadcasts the resulting values to the guest, which applies
 * them by <em>setting</em> state rather than re-simulating. Guest-driven outcomes the host cannot
 * observe (a salvaged entity, a market transaction, an activated world ability) funnel up as a
 * single explicit report; the host integrates and re-broadcasts. The {@link ReplayGuard} ensures
 * applying a host-originated event never causes the applier to rebroadcast it.
 *
 * <p>The pure decision/model classes are unit tested; this orchestrator wires them to the live
 * engine (best-effort, defensive) and to the net service, and is exercised in the two-instance
 * smoke test.
 */
public final class CoopCampaignReplicator
        implements CoopCampaignEventListener.Sink, CoopRaidOutcomeSync.Sink, CoopColonySync.Sink,
        CoopColonyIncome.Sink {

    /**
     * Phase 32: the submarkets the host owns and replicates, in snapshot order.
     *
     * <p>Everything the market path reads or writes must name one of these — see
     * {@link #submarketCargo(MarketAPI, String)} for why the list is an allowlist rather than a
     * denylist, and why {@code local_resources} is not on it.
     */
    static final List<String> SHARED_SUBMARKETS = List.of(
            Submarkets.SUBMARKET_OPEN,
            Submarkets.SUBMARKET_BLACK,
            Submarkets.GENERIC_MILITARY,
            Submarkets.SUBMARKET_STORAGE);

    /**
     * Re-entrancy guard: while {@link #isReplaying()} the applier is mid-apply of a host-originated
     * event, so any vanilla event it triggers must not be captured and rebroadcast.
     */
    public static final class ReplayGuard {
        private int depth;

        public void begin() {
            depth++;
        }

        public void end() {
            if (depth > 0) {
                depth--;
            }
        }

        public boolean isReplaying() {
            return depth > 0;
        }
    }

    private final CoopNetService service;
    private final CoopSessionState session;
    private final LongSupplier clock;
    private final ReplayGuard replayGuard = new ReplayGuard();

    private final Map<String, Float> repTable = new HashMap<>();
    /**
     * Host, issue #80: whether the guest (true) or the host (false) made the last player-reputation
     * change for each faction, so a station that turns hostile can name who started the fight.
     */
    private final Map<String, Boolean> lastFactionRepByGuest = new HashMap<>();
    private final CoopFactionRelations factionRelations = new CoopFactionRelations();
    /** Archon track ({@code coop.guestFactionActions}): relation moves the guest's own game made. */
    private final CoopGuestRelationWatcher guestRelations = new CoopGuestRelationWatcher();
    private final CoopMissionBoardSync missionBoard = new CoopMissionBoardSync();
    private final CoopMarketSync marketSync = new CoopMarketSync();
    private final CoopWorldDelta.Ledger worldLedger = new CoopWorldDelta.Ledger();
    /** #94: station fleets destroyed on one game, taken down on the other. */
    private final CoopStationKills stationKills = new CoopStationKills();

    /**
     * Guest-side hire detection baseline: marketId -> (personId -> the kind it was listed as) as of
     * the last applied MARKET_SNAPSHOT. There is no vanilla hire event, so a person present here and
     * absent from the market's live hireable set at close was hired by the local player.
     */
    private final Map<String, Map<String, CoopMarketSync.ItemKind>> appliedHireables = new HashMap<>();

    // Salvage watcher: salvageable entity ids present at the local player's location last pass. A
    // tracked id that vanishes means the local player salvaged/disassembled it -> WORLD_DELTA(CONSUME).
    private final Set<String> trackedSalvageables = new HashSet<>();
    private String watchedLocationId;
    /**
     * How often the watcher walks the player's location. It used to run every frame over every entity
     * there (358 in an asteroid belt), reading {@code getMemoryWithoutUpdate()} — which lazily allocates
     * a save-persisted Memory for entities that lack one — and allocating a fresh id set each time
     * (perf audit #5). The output is an event report, so seeing a salvage up to 250 ms late is not
     * observable: nothing in the session reads a CONSUME delta on a deadline.
     */
    static final long SALVAGE_SCAN_INTERVAL_MILLIS = 250L;
    private long lastSalvageScanMillis;
    /** Scratch, reused across passes: ids present at the watched location on the current pass. */
    private final Set<String> salvageScanScratch = new HashSet<>();
    /** Scratch, reused across passes: tracked ids that vanished on the current pass. */
    private final List<String> salvageConsumedScratch = new ArrayList<>();
    /**
     * Scratch, reused across passes: entities that appeared at the watched location on the current
     * pass and are player constructions worth replicating (see {@link #isReplicableConstruction}).
     */
    private final List<SectorEntityToken> constructionScratch = new ArrayList<>();
    /**
     * #17: the {@code $salvageSeed} last seen per debris field at the local player's location.
     * Vanilla rerolls it on every salvage of the field and on nothing else, so a change is this
     * player's salvage and never the field's own decay.
     */
    private final Map<String, String> debrisSeeds = new HashMap<>();
    /**
     * #16: the last {@link CoopPodState} encoding seen or applied per cargo pod (consume key), so the
     * salvage scan reports a pod whose contents or stabilization changed on this game.
     */
    private final Map<String, String> podStates = new HashMap<>();

    // Orbit-angle sync: host re-broadcasts orbiting-body angles ~1Hz so the guest can snap out the
    // small clock-drift offset that makes shared systems' planets/jumps appear at different angles.
    static final long ORBIT_SYNC_INTERVAL_MILLIS = 1000L;
    private long lastOrbitSyncMillis;
    /** Rate limit for the guest's diagnostics-only orbit apply line (#87). */
    private final CoopOrbitLogGate orbitLogGate = new CoopOrbitLogGate();
    private int lastOrbitBodyCount = -1;

    // S4-F (2026-09-14): the two player locations are not enough. A jump point whose orbit was
    // generated non-deterministically (the fringe jump-point) sits at a different ANGLE in the two
    // engines from generation onwards, and only the systems a player is standing in ever get reset.
    // So the guest jumps into a system the host is not in, arrives at its own stale copy of the
    // in-system jump-point, and one second later the first snapshot for that system teleports the
    // jump-point to the host's angle -- possibly the far side of a 14.8k-su orbit -- stranding the
    // guest in a system it can no longer back out of. The sweep is the background fix: one extra
    // jump-point-only snapshot per tick, walking every star system in turn.
    private int orbitSweepCursor;
    private int orbitSweepSystemsSent;
    private int orbitSweepJumpPointsSent;
    private final CoopEncounterOrbitSweep encounterOrbitSweep;

    // Player faction standings: host re-broadcasts the full set on a slow cadence and the guest
    // force-matches it. Event-driven REP_DELTA covers host-side changes immediately; this snapshot is
    // the safety net that converges drift the host can't see (e.g. the guest's own transponder-off
    // penalties, applied independently in the guest's simulation).
    static final long PLAYER_REP_SYNC_INTERVAL_MILLIS = 30000L;
    private long lastPlayerRepSyncMillis;

    // Phase 13 skeleton mutations: campaign-objective ownership and story-gate activation are polled
    // on a slow cadence and broadcast as WORLD_DELTAs, joined in Phase 12c by planet survey levels
    // and ruins exploration. All are rare (war-sim swings are days apart; gates activate once a
    // campaign; a survey is a manual player act), so the poll is cheap: two tag lookups and one
    // planet list per location, every few seconds.
    static final long SKELETON_POLL_INTERVAL_MILLIS = 5000L;
    private final CoopSkeletonMutationWatcher skeletonWatcher = new CoopSkeletonMutationWatcher();
    /** NPC fleet conversation flags: host capture, guest mirror writes, guest outcomes. */
    private final coop.fleet.CoopFleetTalk fleetTalk = new coop.fleet.CoopFleetTalk();
    /**
     * Archon track ({@code coop.nexerelinCompat}): market owners, sizes and new NPC colonies, polled
     * on the skeleton cadence and carried on {@code WORLD_DELTA(MARKET_*)}. Off with the policy.
     */
    private final CoopMarketOwnershipSync npcMarketSync = new CoopMarketOwnershipSync(
            new CoopLiveMarketEngine(), new CoopMarketOwnershipSync.Wire() {
                @Override
                public boolean emit(CoopWorldDelta.Kind kind, String marketId, String payload) {
                    return emitWorldDelta(kind, marketId, payload);
                }

                @Override
                public void emitBaseline(CoopWorldDelta.Kind kind, String marketId, String payload) {
                    emitWorldDeltaBaseline(kind, marketId, payload);
                }
            });
    private long lastSkeletonPollMillis;
    private DecivCapture decivCapture;

    // Phase 32: the two 1 Hz reconcilers that carry shared-submarket access. Storage unlock is polled
    // on both roles while a dialog is open (the fee is paid inside it and there is no event to hook);
    // the commission is host-only. Both keep their engine contact behind a seam so the decisions are
    // unit-testable, and both are emitted on the same WORLD_DELTA channel as the skeleton mutations.
    /**
     * Phase 32 addition A: the hidden-base {@code hostMarketId <-> localMarketId} table. Empty (and
     * therefore the identity function in both directions) on the host and for every market whose id
     * already agrees across the two engines, which is every market except a mirrored pirate or
     * Luddic-Path base. {@code CoopBaseAuthority} is the only writer, and {@link #dispose()} is the
     * only clearer (red-team P2-10).
     */
    private final CoopMarketIds marketIds = new CoopMarketIds();

    /**
     * Guest, Phase 32 (P1-4): the market this dock has already asked the host about.
     *
     * <p>Vanilla reports a market open more than once per dock — the dock dialog's
     * {@code showInteractionDialog}, then the core Crew/Cargo screen's own
     * {@code reportPlayerOpenedMarketAndCargoUpdated}. The second one fires from <em>inside</em> the
     * trade screen, which is the one place {@link CoopMarketSyncGate} structurally cannot reach (it
     * disables dock-dialog option ids, and the player is already past them). Answering it means a
     * full strip-and-replace of the black market and the storage locker while the player is looking
     * at them. So one {@code MARKET_OPEN} per dock: cleared on market close, on a different market,
     * and on session teardown. Host-initiated re-snapshots are unaffected.
     */
    private String marketOpenRequestedFor;

    /**
     * Host, Phase 32 (P1-3): {@code senderId#seq} of every {@code MARKET_TXN} line already applied.
     *
     * <p>{@code MARKET_TXN} is on the pump's {@code survivesTheDropEdge} list and a peer's
     * {@code detach} requeues a partially written frame, so a line parked before a reconnect can be
     * delivered twice. Every apply is additive against a locker — a duplicated deposit is a phantom
     * hull no withdrawal can remove, a duplicated withdrawal takes a second ship — so the "the host
     * never rebroadcasts" transport argument needs an actual check behind it. Bounded to
     * {@link #MARKET_TXN_LEDGER_MAX} in insertion order: this only has to span a reconnect edge, not
     * a campaign.
     */
    private final Set<String> appliedMarketTxns = new LinkedHashSet<>();

    /** How many {@code (senderId, seq)} pairs the duplicate-transaction ledger remembers. */
    private static final int MARKET_TXN_LEDGER_MAX = 512;

    private final CoopStorageUnlockSync storageUnlockSync =
            new CoopStorageUnlockSync(CoopStorageUnlockSync.liveEngine());
    private final CoopCommissionSync commissionSync =
            new CoopCommissionSync(CoopCommissionSync.liveEngine());
    /** #81: story-quest outcomes (allowed memory keys), both ways, host-authoritative. */
    private final CoopStoryOutcomeSync storyOutcomes =
            new CoopStoryOutcomeSync(CoopStoryOutcomeSync.liveEngine());
    /** Guest backstop: a commission the guest's own engine started (a Nexerelin faction start). */
    private final CoopGuestCommissionGuard guestCommissionGuard =
            new CoopGuestCommissionGuard(CoopGuestCommissionGuard.liveEngine());

    /**
     * Guest {@code MARKET_TXN}s for a hidden base this engine has not been paired with yet, held
     * until it is (red-team P0-2).
     *
     * <p>A mirrored base's market id is a local {@code Misc.genUID()} draw the host's economy cannot
     * resolve, so a transaction sent during the unmapped window was <em>refused</em> by the host
     * ({@code applyItemDeltaToEngine} logs and returns false) while the guest's own engine had
     * already moved the goods. The first snapshot after the mapping landed then full-replaced the
     * guest's locker with the host's, which never saw the deposit — the cargo was gone from both
     * engines. Holding is the only safe answer: a transaction is a delta, so it cannot be re-derived
     * later from state the way a snapshot can.
     */
    private final List<HeldMarketTxn> heldMarketTxns = new ArrayList<>();
    /**
     * Bound on the above. The window is one {@code BASE_SET} wide, so a handful is the realistic
     * worst case; the cap only exists so a mapping that never lands cannot grow this without limit.
     */
    static final int MAX_HELD_MARKET_TXNS = 256;
    /**
     * Storage unlocks captured at a hidden base this engine has not been paired with yet, retried on
     * every poll until it is (red-team P1-3). Sending one under the local id put a permanent phantom
     * {@code coop.storageUnlocked:<guest genUID>} key into the host's save — a market the host does
     * not have and never will, re-broadcast in its baseline every session forever — and left the
     * host's own locker at that base shut, so the shared fee bought one side's access.
     */
    private final Set<String> pendingUnlockReports = new LinkedHashSet<>();

    /** One held {@code MARKET_TXN}, in the local ids its caller passed. */
    private record HeldMarketTxn(String marketId, String submarketId, CoopMarketSync.ItemKind kind,
                                 String itemId, int qty, String detail) {
        @Override
        public String toString() {
            return kind + ":" + itemId + " qty=" + qty + " market=" + marketId
                    + " submarket=" + submarketId;
        }
    }

    // Phase 24 milestone 1: player raids/bombardments against colonies. Bidirectional -- whoever
    // performs the act captures the vanilla outcome and reports it; the host canonicalizes and
    // rebroadcasts, and the ledger absorbs the echo on the originator.
    private final CoopRaidOutcomeSync.Ledger raidLedger = new CoopRaidOutcomeSync.Ledger();
    private CoopRaidOutcomeSync.HostileActCapture raidCapture;

    // Phase 24 milestone 2: colony lifecycle. Same bidirectional shape as the raid channel -- the
    // colonizing player captures the finished colony, the host canonicalizes and rebroadcasts, the
    // ledger absorbs the echo. Founding is captured a frame late, so the capture needs a tick.
    private final CoopColonySync.Ledger colonyLedger = new CoopColonySync.Ledger();
    private CoopColonySync.ColonizationCapture colonyCapture;

    // Phase 24 milestone 3: colony management. Bidirectional like the two channels above -- whoever
    // edited the colony ships the resulting absolute state, the host canonicalizes and rebroadcasts,
    // the ledger absorbs the echo. The Phase 10 interaction gate is a global first-come lockout on
    // dialogs, so the two players are never in colony screens at once and there is no conflict to
    // resolve.
    //
    // Two capture routes into one send helper: the content poll is the primary one (it is the only
    // route that sees a colony managed remotely from the command UI, which docks nowhere and fires no
    // market callback), and the open/close diff is the low-latency assist for the docked case vanilla
    // does report. See CoopColonyManagement.
    private final CoopColonyManagement.Ledger colonyMgmtLedger = new CoopColonyManagement.Ledger();
    private final CoopColonyManagement.Diff colonyMgmtDiff = new CoopColonyManagement.Diff();
    private final CoopColonyManagement.Poll colonyMgmtPoll = new CoopColonyManagement.Poll();
    /**
     * The engine write for one inbound {@code COLONY_MGMT}, as a seam. Production is
     * {@code CoopColonyManagement::applyToEngine}; a test swaps in an apply that fails, because the
     * failure path (suppress the market's poll instead of re-reporting the stale state) is not
     * reachable through a proxy market that behaves.
     */
    private Predicate<CoopColonyManagement.State> colonyMgmtApply =
            CoopColonyManagement::applyToEngine;
    /**
     * Colony-management poll cadence. Two seconds is the same figure the bar pool uses and is well
     * inside human reaction time for "I toggled free port and my partner's colony followed"; the tick
     * itself is a walk of the player's colonies reading a few fields each.
     */
    static final long COLONY_MGMT_POLL_INTERVAL_MILLIS = 2000L;
    private long lastColonyMgmtPollMillis;
    /**
     * Fork issue #14: colony growth (temporary growth bonuses either way, size and population weight
     * host to guest) on the colony-management cadence. See CoopColonyGrowth.
     */
    /**
     * Fork issue #52: the host's recent unrest and industry disruption on player colonies (NPC raids
     * and expeditions are host-only), on the guest's copy. See CoopColonyDamage.
     */
    private final CoopColonyDamage colonyDamage = new CoopColonyDamage(new CoopColonyDamageLive(),
            new CoopColonyDamage.Link() {
                @Override
                public boolean canSend() {
                    return isActive();
                }

                @Override
                public boolean isHost() {
                    return CoopCampaignReplicator.this.isHost();
                }

                @Override
                public void send(String encoded) {
                    CoopCampaignReplicator.this.send(CoopMessages.colonyDamage(session.sessionId(),
                            service.nextSeq(), now(), encoded));
                }
            });
    private final CoopColonyGrowth colonyGrowth = new CoopColonyGrowth(new CoopColonyGrowthLive(),
            new CoopColonyGrowth.Link() {
                @Override
                public boolean canSend() {
                    return isActive();
                }

                @Override
                public boolean isHost() {
                    return CoopCampaignReplicator.this.isHost();
                }

                @Override
                public void send(String encoded) {
                    CoopCampaignReplicator.this.send(CoopMessages.colonyGrowth(session.sessionId(),
                            service.nextSeq(), now(), encoded));
                }
            });

    // Archon track: the shared faction's own state outside the colony screen -- blueprints, saved
    // ship designs, custom production and administrators -- one Archon rule each. Each report rides
    // COLONY_MGMT under its own "share" field (CoopMessages.factionShare), so it is reliable with no
    // new message type. See CoopFactionShare; the engine side is CoopFactionShareLive.
    private final CoopFactionShareLive.Production productionEngine = new CoopFactionShareLive.Production();
    private final CoopFactionShareLive.Designs designEngine = new CoopFactionShareLive.Designs();
    /** Guest only: empties the gathering point for the one month-end call, so the host produces once. */
    private final CoopProductionHold productionHold = new CoopProductionHold(productionEngine,
            () -> isGuest() && factionRuleOn(coop.config.CoopOptionsRegistry.SHARED_PRODUCTION));
    private final CoopAdminShare adminShare = new CoopAdminShare(new CoopFactionShareLive.Admins(),
            () -> factionRuleOn(coop.config.CoopOptionsRegistry.SHARED_ADMINS));
    private final CoopFactionShare factionShare = new CoopFactionShare(new FactionShareLink(), List.of(
            new CoopBlueprintShare(new CoopFactionShareLive.Blueprints(),
                    () -> factionRuleOn(coop.config.CoopOptionsRegistry.SHARED_BLUEPRINTS)),
            new CoopDesignShare(designEngine,
                    () -> factionRuleOn(coop.config.CoopOptionsRegistry.SHARED_DESIGNS)),
            new CoopProductionShare(productionEngine,
                    () -> factionRuleOn(coop.config.CoopOptionsRegistry.SHARED_PRODUCTION)),
            adminShare));
    private long lastFactionSharePollMillis;
    private boolean productionHoldRegistered;

    // Archon track (coop.nexerelinCompat): both players can do every Nexerelin action, and each one
    // happens once. The guest's choice rides COLONY_MGMT under its own "nex" field
    // (CoopMessages.nexAction) to the host, whose game carries it out; see CoopNexActions.
    private final coop.compat.nex.CoopNexActions nexActions = coop.compat.nex.CoopNexActions.live(
            CoopCampaignReplicator::treasuryShared, id -> marketIds.toWire(id), id -> marketIds.toLocal(id),
            this::sendNexAction);
    // Archon track (coop.guestSupportFleets): both players can call support fleets. The guest's
    // request and orders ride COLONY_MGMT under their own "sfleet" field (CoopMessages.supportFleet) to
    // the host, whose game runs every support fleet; the host's set comes back the same way.
    private final CoopSupportFleets supportFleets = new CoopSupportFleets(new CoopSupportFleetHostLive(),
            new CoopSupportFleetGuestLive(), this::sendSupportFleet);
    /** Splits an engine-aborted construction's refund, which both engines pay. */
    private final CoopConstructionRefunds constructionRefunds =
            new CoopConstructionRefunds(new CoopFactionShareLive.Refunds());

    {
        productionEngine.setHold(productionHold);
    }

    // Phase 24 milestone 3: colony income. No money crosses the wire -- both engines pay their own
    // player the full local colony net at month end, and each deducts its own half. COLONY_INCOME
    // carries the host's figure for drift logging only. See CoopColonyIncome.
    private CoopColonyIncome.MonthEndCapture colonyIncomeCapture;
    /** Month-end banners, queued because a month can end on a frame with no campaign UI yet. */
    private final Deque<String> pendingIncomeBanners = new ArrayDeque<>();
    static final int MAX_PENDING_INCOME_BANNERS = 8;
    /** Guest side of the income drift line: the two halves arrive in either order. */
    private Float pendingHostColonyNet;
    private long pendingHostColonyCount;
    private CoopColonyIncome.MonthTotals pendingLocalColonyTotals;

    // Phase 24 milestone 3: NPC threats against player colonies. Host-only simulation, so the host
    // scans its intel manager on a low-rate tick and broadcasts the whole set on hash change; the
    // guest reconciles its coop-owned warning intel against it. Same shape as Phase 13's BASE_SET.
    private long nextWarningPollAtMillis;
    private String lastWarningSetHash = "";
    private List<CoopExpeditionWarning> desiredWarnings = List.of();
    private boolean desiredWarningsReceived;
    private long nextWarningReconcileAtMillis;
    // Archon track, coop.sharedCrisisMeter: the host's colony crisis meter rides the same message
    // (CoopCrisisMeter). Host: the last read, refreshed on its own slower tick. Guest: the last blob
    // received, which the read-only page follows. "" is no meter.
    private String crisisBlob = "";
    private long nextCrisisReadAtMillis;
    private java.util.function.Supplier<String> crisisSource = CoopCrisisMeterSync::captureHostBlob;
    private String desiredCrisis = "";
    // The host's NPC wars (CoopHostilities) and Luddic Path cells (CoopPatherCells) ride the same
    // message, for the guest's game, which runs neither manager. Host: the last good read of each
    // (a read that fails keeps it). Guest: the last set received, and whether the session's first
    // set has been shown (that one adds wars without a message: they did not just start).
    private List<CoopHostilities.Hostility> hostHostilities = List.of();
    private List<CoopPatherCells.Cell> hostCells = List.of();
    private java.util.function.Supplier<List<CoopHostilities.Hostility>> hostilitiesSource =
            CoopHostilities::captureHost;
    private java.util.function.Supplier<List<CoopPatherCells.Cell>> cellsSource =
            new CoopPatherCells.HostCapture();
    private List<CoopHostilities.Hostility> desiredHostilities = List.of();
    private List<CoopPatherCells.Cell> desiredCells = List.of();
    // The host's NPC fleets that have something to say (coop.fleet.CoopFleetTalk), on the same
    // message. Host: the last good read. Guest: the last set received.
    private Map<String, String> hostFleetTalk = Map.of();
    private java.util.function.Supplier<Map<String, String>> fleetTalkSource =
            () -> coop.fleet.CoopFleetTalk.captureHost(Global.getSector());
    private Map<String, String> desiredFleetTalk = Map.of();
    // The random distress calls the host rolled around the guest (#93, coop.ambient.CoopDistressBridge),
    // on the same message. Host: the last good read of the record. Guest: the last record received.
    private String hostDistressCalls = "";
    private java.util.function.Supplier<String> distressCallsSource =
            coop.ambient.CoopDistressBridge::captureHost;
    private String desiredDistressCalls = "";
    private java.util.function.Function<SectorAPI, CoopGuestDistressCalls.World> distressCallsWorld =
            CoopGuestDistressCalls.SectorWorld::new;
    private boolean hostilitiesShownThisSession;
    private java.util.function.Function<IntelManagerAPI, CoopHostilities.World> hostilitiesWorld =
            CoopHostilities.SectorWorld::new;
    private java.util.function.Supplier<CoopPatherCells.World> cellsWorld = this::sectorCellsWorld;

    // Archon track, shared host bounties (Phase 34 design): the host reads its vanilla person bounties
    // on a slow tick and sends the whole set on change; the guest reconciles its own entries against
    // it. Same shape as the expedition warnings above.
    private final CoopBountyAuthority bountyAuthority = new CoopBountyAuthority();
    // Archon track, shared missions (coop.sharedMissions): each side's own missions, both ways.
    private final coop.missions.CoopSharedMissions sharedMissions = new coop.missions.CoopSharedMissions();
    private final coop.missions.CoopSharedMissions.Link missionLink = new MissionLink();
    private long nextBountyPollAtMillis;
    private String lastBountySetHash = "";
    private List<CoopHostBounty> desiredBounties = List.of();
    private boolean desiredBountiesReceived;
    private long nextBountyReconcileAtMillis;
    private long nextBountyStyleAtMillis;

    // Phase 12c bar pool: the host polls the global portside bar pool and pushes the ordered list on
    // change. Two seconds is well inside a dock-to-bar-click, and the pool only ever changes on
    // BarEventManager's 0.4-0.6 day generation tick or when someone accepts an offer.
    static final long BAR_POOL_POLL_INTERVAL_MILLIS = 2000L;
    /** The bar pool is sector-global, so its snapshot has no owning market. */
    static final String BAR_POOL_MARKET_ID = "";
    private final CoopBarPoolCapture barPoolCapture = new CoopBarPoolCapture();
    private final CoopBarPoolInjector barPoolInjector = new CoopBarPoolInjector();
    /** Phase 12 first-come trigger: watches the local pool for the player accepting an offer. */
    private final CoopBarAcceptanceWatcher barAcceptanceWatcher = new CoopBarAcceptanceWatcher();
    private long lastBarPoolPollMillis;

    private CoopCampaignEventListener listener;
    private boolean factionRelationsSeeded;

    public CoopCampaignReplicator(CoopNetService service, CoopSessionState session) {
        this(service, session, System::currentTimeMillis);
    }

    public CoopCampaignReplicator(CoopNetService service, CoopSessionState session, LongSupplier clock) {
        this.service = Objects.requireNonNull(service, "service");
        this.session = Objects.requireNonNull(session, "session");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.encounterOrbitSweep = new CoopEncounterOrbitSweep(service, session);
        // Learning a mapping is the moment everything that was waiting on this base can proceed.
        marketIds.setListener(this::onMarketIdMapped);
        // Phase 32 addition B: the transport tells the credit transfer about every queued message it
        // throws away, so an undelivered grant is refunded rather than deleted. A lambda rather than
        // the transfer itself, because replaceCreditTransferEngineForTest swaps the instance and the
        // registration has to follow the swap.
        service.setOutboundDiscardListener((message, cause) -> {
            if (grantSettlement != null && message != null
                    && message.type() == CoopMessages.Type.CREDITS_GRANT) {
                // #120: a session ending for good settles every grant by its kind and writes one
                // line for all of them; see CoopGrantSettlement.
                settleDiscardedGrant(message, cause);
                return;
            }
            creditTransfer.onOutboundDiscarded(message, cause);
            // Archon track: a discarded treasury delta is re-sent, never refunded. The gift
            // transfer above already skips it, because the id is not in its sent set.
            noteTreasuryDiscard(message, cause);
            // Archon track: an undelivered ship or cargo gift goes back into the giver's fleet.
            if (message != null && message.type() == CoopMessages.Type.COOP_GIFT) {
                try {
                    gift.onDiscarded(CoopMessages.parseBody(message), cause);
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopCampaignReplicator.class, "Coop could not take back a discarded gift", ex);
                }
            }
        });
    }

    /**
     * A hidden base has just been paired with the host's copy of it. Two things were waiting.
     *
     * <p>A {@code STORAGE_UNLOCK} for the base can arrive before the pairing — the world delta and
     * the {@code BASE_SET} are independent messages — and {@code applyRemote} then flags it under an
     * id this engine has no market for; this is the one moment that flag can be moved. And a
     * {@code MARKET_TXN} the local player made in the same window was held rather than sent under an
     * id the host cannot resolve; this is the moment it can go.
     */
    private void onMarketIdMapped(String hostMarketId, String localMarketId,
                                  String previousLocalMarketId) {
        storageUnlockSync.onMarketIdMapped(hostMarketId, localMarketId, previousLocalMarketId);
        flushHeldMarketTxns(localMarketId, previousLocalMarketId);
    }

    /**
     * The hidden-base market-id table (Phase 32 addition A). Written by {@code CoopBaseAuthority},
     * read here and by the Phase 30 bridge dump.
     */
    public CoopMarketIds marketIds() {
        return marketIds;
    }

    // ---- Listener lifecycle -------------------------------------------------------------------

    /** Registers the campaign event listener on the sector (idempotent). */
    public void registerOn(SectorAPI sector) {
        if (sector == null || listener != null) {
            return;
        }
        listener = new CoopCampaignEventListener(this);
        sector.addTransientListener(listener);
        // Session start: re-arm the bar-pool rebroadcast so a (re)joining guest gets a warm pool on
        // the first poll rather than waiting for the host's next offer to spawn or expire.
        barPoolCapture.reset();
        barPoolInjector.reset();
        barAcceptanceWatcher.reset();
        lastBarPoolPollMillis = 0L;
        // CargoScreenListener is dispatched through the listener manager, not the campaign-event
        // list, so it needs its own transient registration (Phase 12d: cargo pod replication).
        try {
            sector.getListenerManager().addListener(listener, true);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class,
                    "Could not register coop cargo-screen listener; pod replication will not fire", ex);
        }
        // Deciv capture is its own listener interface (ColonyDecivListener), dispatched through the
        // listener manager rather than the campaign-event list.
        try {
            decivCapture = new DecivCapture();
            sector.getListenerManager().addListener(decivCapture, true);
        } catch (RuntimeException | LinkageError ex) {
            decivCapture = null;
            CoopLog.warn(CoopCampaignReplicator.class,
                    "Could not register coop deciv listener; DECIV world-deltas will not fire", ex);
        }
        // Phase 24 M1: raids/bombardments arrive on their own vanilla listener interface, also via
        // the listener manager rather than the campaign-event list.
        try {
            raidCapture = new CoopRaidOutcomeSync.HostileActCapture(this);
            sector.getListenerManager().addListener(raidCapture, true);
        } catch (RuntimeException | LinkageError ex) {
            raidCapture = null;
            CoopLog.warn(CoopCampaignReplicator.class,
                    "Could not register coop hostile-act listener; RAID_RESULT will not fire", ex);
        }
        // Phase 24 M2: colonization/abandonment is a third listener-manager interface.
        try {
            colonyCapture = new CoopColonySync.ColonizationCapture(this);
            sector.getListenerManager().addListener(colonyCapture, true);
        } catch (RuntimeException | LinkageError ex) {
            colonyCapture = null;
            CoopLog.warn(CoopCampaignReplicator.class,
                    "Could not register coop colonization listener; COLONY_FOUNDED will not fire", ex);
        }
        // Phase 24 M3: the month-end callback exists only on EconomyTickListener -- the
        // CampaignEventListener path this class already rides reports economy *ticks* and nothing
        // else -- so the income split needs its own listener-manager registration.
        try {
            colonyIncomeCapture = new CoopColonyIncome.MonthEndCapture(this);
            sector.getListenerManager().addListener(colonyIncomeCapture, true);
        } catch (RuntimeException | LinkageError ex) {
            colonyIncomeCapture = null;
            CoopLog.warn(CoopCampaignReplicator.class,
                    "Could not register coop economy month-end listener; colony income will not split", ex);
        }
        // Archon track: the shared faction state starts over with every session (the host's copy
        // wins on reconnect), and the guest's month-end production hold needs the same listener
        // manager. The hold does nothing on the host, or with coop.sharedProduction off.
        factionShare.start();
        nexActions.rearm();
        supportFleets.rearm();
        designEngine.clearCache();
        lastFactionSharePollMillis = 0L;
        constructionRefunds.reset();
        try {
            sector.getListenerManager().addListener(productionHold, true);
            productionHoldRegistered = true;
        } catch (RuntimeException | LinkageError ex) {
            productionHoldRegistered = false;
            CoopLog.warn(CoopCampaignReplicator.class,
                    "Could not register the coop production hold; with shared production on, the guest's"
                            + " game would produce the orders too", ex);
        }
        // Phase 24 M3: a (re)start re-arms the host's warning rebroadcast so a fresh connection gets
        // the full set, and drops any management baseline left over from the last session. The
        // management poll re-arms too: a hash from the last session says nothing about what the peer
        // on the other end of this connection holds, and the host's first tick after the edge
        // re-sends every colony to heal whatever diverged while the channel was down.
        colonyMgmtDiff.reset();
        colonyMgmtPoll.armBaseline();
        colonyGrowth.rearm();
        colonyDamage.rearm();
        lastColonyMgmtPollMillis = 0L;
        resetExpeditionWarningStreams();
        resetBountyStreams();
        sharedMissions.sessionStart();
        // S4-F: a session start is a new sector as far as the sweep is concerned (a fresh save, or a
        // rejoin into a campaign whose systems this replicator has never covered), so the cursor
        // restarts at the first system and the cycle counters restart with it.
        resetOrbitSweep();
        CoopLog.info(CoopCampaignReplicator.class, "Coop campaign event listener registered");
    }

    /** Removes the listener and clears replicated state on session end. */
    public void dispose(SectorAPI sector) {
        if (sector != null && listener != null) {
            try {
                sector.removeListener(listener);
            } catch (RuntimeException ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Failed to remove coop campaign listener", ex);
            }
            try {
                sector.getListenerManager().removeListener(listener);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class,
                        "Failed to remove coop cargo-screen listener", ex);
            }
        }
        if (sector != null && decivCapture != null) {
            try {
                sector.getListenerManager().removeListener(decivCapture);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Failed to remove coop deciv listener", ex);
            }
        }
        if (sector != null && raidCapture != null) {
            try {
                sector.getListenerManager().removeListener(raidCapture);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Failed to remove coop hostile-act listener", ex);
            }
        }
        if (sector != null && colonyCapture != null) {
            try {
                sector.getListenerManager().removeListener(colonyCapture);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class,
                        "Failed to remove coop colonization listener", ex);
            }
        }
        if (sector != null && colonyIncomeCapture != null) {
            try {
                sector.getListenerManager().removeListener(colonyIncomeCapture);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class,
                        "Failed to remove coop economy month-end listener", ex);
            }
        }
        if (colonyIncomeCapture != null) {
            colonyIncomeCapture.reset();
        }
        colonyIncomeCapture = null;
        productionHold.release();
        if (sector != null && productionHoldRegistered) {
            try {
                sector.getListenerManager().removeListener(productionHold);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Failed to remove the coop production hold", ex);
            }
        }
        productionHoldRegistered = false;
        factionShare.reset();
        nexActions.clear();
        supportFleets.clear();
        designEngine.clearCache();
        lastFactionSharePollMillis = 0L;
        constructionRefunds.reset();
        colonyMgmtDiff.reset();
        colonyMgmtPoll.reset();
        colonyGrowth.clear();
        colonyDamage.clear();
        lastColonyMgmtPollMillis = 0L;
        colonyMgmtLedger.clear();
        pendingIncomeBanners.clear();
        pendingHostColonyNet = null;
        pendingHostColonyCount = 0L;
        pendingLocalColonyTotals = null;
        // The mirrored warnings are coop-owned intel with no meaning outside a session, and leaving
        // them in the save would show the player a frozen countdown for a threat they cannot see.
        // The entries' own staleness timer is the backstop for a teardown that never runs.
        clearMirroredExpeditionWarnings(sector);
        resetExpeditionWarningStreams();
        desiredWarnings = List.of();
        desiredWarningsReceived = false;
        desiredCrisis = "";
        crisisBlob = "";
        desiredHostilities = List.of();
        desiredCells = List.of();
        hostHostilities = List.of();
        hostCells = List.of();
        hostFleetTalk = Map.of();
        desiredFleetTalk = Map.of();
        hostDistressCalls = "";
        desiredDistressCalls = "";
        hostilitiesShownThisSession = false;
        // The shared bounties are coop-owned intel too, and a solo load must not show them.
        clearMirroredBounties(sector);
        resetBountyStreams();
        desiredBounties = List.of();
        desiredBountiesReceived = false;
        bountyAuthority.reset();
        // The partner's missions are coop-owned intel too.
        sharedMissions.dispose(sector, session.localPlayerId());
        if (raidCapture != null) {
            raidCapture.reset();
        }
        raidCapture = null;
        raidLedger.clear();
        if (colonyCapture != null) {
            colonyCapture.reset();
        }
        colonyCapture = null;
        colonyLedger.clear();
        decivCapture = null;
        listener = null;
        factionRelationsSeeded = false;
        lastPlayerRepSyncMillis = 0L;
        lastStateDigestMillis = 0L;
        relationSetOwed = true;
        stateTracker.reset();
        lastSkeletonPollMillis = 0L;
        resetOrbitSweep();
        storageUnlockSync.reset();
        reportUnflushedBaseTraffic();
        // The table names this campaign's live base markets; CoopBaseAuthority refills it from the
        // host's post-reconnect BASE_SET. This is the ONLY place it is cleared (red-team P2-10):
        // CoopBaseAuthority.reset() runs on a narrower edge and used to wipe it mid-session.
        marketIds.clear();
        // Before the reset, and for the same reason clearMirroredExpeditionWarnings runs above: the
        // mirrored commission is a write into the campaign's saved character memory, so leaving it
        // would hand the guest permanent military-submarket access to a faction it never signed with.
        // No-op unless this engine is the one that mirrored it.
        commissionSync.clearMirrored();
        commissionSync.reset();
        guestCommissionGuard.reset();
        storyOutcomes.reset();
        lastBarPoolPollMillis = 0L;
        barPoolCapture.reset();
        barPoolInjector.reset();
        barAcceptanceWatcher.reset();
        skeletonWatcher.clear();
        fleetTalk.reset();
        npcMarketSync.clear();
        repTable.clear();
        lastFactionRepByGuest.clear();
        factionRelations.clear();
        guestRelations.reset();
        missionBoard.clear();
        marketSync.clear();
        appliedHireables.clear();
        // Phase 32: the per-dock MARKET_OPEN latch and the duplicate-transaction ledger are both
        // session-scoped. Keeping the latch across a teardown would silence the first open of the
        // next session; keeping the ledger would only pin memory (seqs restart with the service).
        marketOpenRequestedFor = null;
        appliedMarketTxns.clear();
        // Same rule as tickMarketSyncGate: put the trade options back before forgetting the gate,
        // or a teardown mid-dock leaves them greyed out with nothing left to re-enable them. A
        // partner who was at this station's shop is gone with the session too.
        if (partnerAtShop) {
            setPartnerAtShop(false);
        }
        if (marketSyncGate.pendingMarketId() != null) {
            releaseMarketSyncGate("session teardown");
            marketSyncGate.clear();
        }
        worldLedger.clear();
        stationKills.reset();
        // Salvage-watcher baseline too: leaving it populated meant that on reconnect in the same
        // system, every entity consumed last session looked "newly missing" and was re-reported as a
        // fresh WORLD_DELTA(CONSUME). Clearing forces a silent re-seed on the next tick.
        trackedSalvageables.clear();
        salvageScanScratch.clear();
        salvageConsumedScratch.clear();
        constructionScratch.clear();
        debrisSeeds.clear();
        podStates.clear();
        watchedLocationId = null;
        lastSalvageScanMillis = 0L;
        // Grant ids are minted per session and saved nowhere, so a new session cannot collide with
        // one of these and keeping them would only pin memory.
        creditTransfer.clear();
    }

    public boolean isRegistered() {
        return listener != null;
    }

    // ---- Inbound routing ----------------------------------------------------------------------

    /** Routes a campaign-replication message. Returns true if it was a Phase 12 message type. */
    public boolean handle(CoopMessages.Message message) {
        Objects.requireNonNull(message, "message");
        switch (message.type()) {
            case REP_DELTA -> applyRepDelta(message);
            case GUEST_REP_DELTA -> handleGuestRepDelta(message);
            case PLAYER_REP_SNAPSHOT -> applyPlayerRepSnapshot(message);
            case FACTION_REL_DELTA -> applyFactionRelDelta(message);
            case MISSION_POOL_SNAPSHOT -> applyMissionPool(message);
            case MISSION_CLAIM_REQUEST -> hostHandleMissionClaim(message);
            case MISSION_CLAIM_ACCEPT -> guestApplyMissionAccept(message);
            case MISSION_CLAIM_REJECT -> guestApplyMissionReject(message);
            case MARKET_OPEN -> handleMarketOpen(message);
            case MARKET_SNAPSHOT -> applyMarketSnapshot(message);
            case MARKET_TXN -> {
                if (isGuest()) {
                    guestApplyMarketImpact(message);
                } else {
                    hostApplyMarketTxn(message);
                }
            }
            case WORLD_DELTA -> handleWorldDelta(message);
            case RAID_RESULT -> handleRaidResult(message);
            case COLONY_FOUNDED, COLONY_ABANDONED -> handleColonyLifecycle(message);
            case COLONY_MGMT -> handleColonyMgmt(message);
            case COLONY_INCOME -> handleColonyIncome(message);
            case EXPEDITION_WARNING -> handleExpeditionWarning(message);
            case BOUNTY_SET -> handleBountySet(message);
            case MISSION_SET -> handleMissionSet(message);
            case ABILITY_ACTIVATE -> hostHandleAbilityActivate(message);
            case ORBIT_SNAPSHOT -> applyOrbitSnapshot(message);
            case CREDITS_GRANT -> handleCreditsGrant(message);
            case STATE_DIGEST -> guestCompareStateDigest(message);
            case STATE_REPAIR -> hostRepairState(message);
            case FACTION_REL_SET -> applyFactionRelSet(message);
            default -> {
                return false;
            }
        }
        return true;
    }

    // ---- Reputation (host capture -> guest apply) ---------------------------------------------

    @Override
    public void onPlayerReputationChange(String factionId, float delta) {
        if (replayGuard.isReplaying() || !isActive() || factionId == null) {
            return;
        }
        try {
            if (isHost()) {
                float resulting = playerRelationshipTo(factionId);
                repTable.put(CoopRepDelta.relationshipKey(CoopRepDelta.TargetType.FACTION, factionId), resulting);
                lastFactionRepByGuest.put(factionId, false);
                send(CoopMessages.repDelta(session.sessionId(), service.nextSeq(), now(),
                        CoopRepDelta.TargetType.FACTION.name(), factionId, delta, resulting));
                CoopLog.info(CoopCampaignReplicator.class, "Coop REP_DELTA faction=" + factionId
                        + " delta=" + delta + " resulting=" + resulting);
            } else if (isGuest()) {
                // The guest forwards its own earned/lost faction rep to the host, which folds the DELTA
                // (not the resulting value: per-client baselines differ) into the canonical standing and
                // rebroadcasts the authoritative result. The replayGuard check above means changes the
                // guest applied from a host message are never re-reported.
                send(CoopMessages.guestRepDelta(session.sessionId(), service.nextSeq(), now(),
                        CoopRepDelta.TargetType.FACTION.name(), factionId, delta));
                CoopLog.info(CoopCampaignReplicator.class, "Coop GUEST_REP_DELTA faction=" + factionId
                        + " delta=" + delta);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to capture faction reputation change", ex);
        }
    }

    @Override
    public void onPlayerReputationChange(PersonAPI person, float delta) {
        if (replayGuard.isReplaying() || !isActive() || person == null) {
            return;
        }
        try {
            // The id both games know this person by: a contact the shared-contacts rule matched by
            // name keeps the partner's id (#7).
            String personId = CoopContactPeople.wireId(person);
            if (isHost()) {
                float resulting = person.getRelToPlayer() != null ? person.getRelToPlayer().getRel() : delta;
                repTable.put(CoopRepDelta.relationshipKey(CoopRepDelta.TargetType.PERSON, personId), resulting);
                send(CoopMessages.repDelta(session.sessionId(), service.nextSeq(), now(),
                        CoopRepDelta.TargetType.PERSON.name(), personId, delta, resulting));
                CoopLog.info(CoopCampaignReplicator.class, "Coop REP_DELTA person=" + personId
                        + " delta=" + delta + " resulting=" + resulting);
            } else if (isGuest()) {
                send(CoopMessages.guestRepDelta(session.sessionId(), service.nextSeq(), now(),
                        CoopRepDelta.TargetType.PERSON.name(), personId, delta));
                CoopLog.info(CoopCampaignReplicator.class, "Coop GUEST_REP_DELTA person=" + personId
                        + " delta=" + delta);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to capture person reputation change", ex);
        }
    }

    private void applyRepDelta(CoopMessages.Message message) {
        if (!isGuest()) {
            return;
        }
        CoopMessages.Payload payload = CoopMessages.payload(message);
        CoopRepDelta.TargetType type = CoopRepDelta.TargetType.valueOf(
                payload.requiredString("targetType"));
        String targetId = payload.requiredString("targetId");
        float resulting = payload.requiredFloat("resultingValue");
        if (type == CoopRepDelta.TargetType.FACTION_PAIR) {
            // The host answers a pair move with FACTION_REL_DELTA, never with this; nothing to set.
            return;
        }
        repTable.put(CoopRepDelta.relationshipKey(type, targetId), resulting);
        boolean appliedToEngine = false;
        replayGuard.begin();
        try {
            if (type == CoopRepDelta.TargetType.FACTION) {
                FactionAPI player = playerFaction();
                if (player != null) {
                    player.setRelationship(targetId, resulting);
                    appliedToEngine = true;
                }
            } else {
                PersonAPI person = findPerson(targetId);
                if (person != null && person.getRelToPlayer() != null) {
                    person.getRelToPlayer().setRel(resulting);
                    appliedToEngine = true;
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply REP_DELTA", ex);
        } finally {
            replayGuard.end();
        }
        if (appliedToEngine) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop applied REP_DELTA " + type + ":" + targetId
                    + " -> " + resulting);
        } else {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop REP_DELTA stored but target missing "
                    + type + ":" + targetId + " -> " + resulting);
        }
    }

    /**
     * Host: a guest-earned/lost reputation increment. Folds the DELTA into the canonical target
     * relationship (current + delta, clamped) and rebroadcasts the resulting value so the guest
     * converges without trusting the guest's local baseline.
     */
    private void handleGuestRepDelta(CoopMessages.Message message) {
        if (!isHost() || !isActive()) {
            return;
        }
        CoopMessages.Payload payload = CoopMessages.payload(message);
        CoopRepDelta.TargetType type = CoopRepDelta.TargetType.valueOf(
                payload.requiredString("targetType"));
        String targetId = payload.requiredString("targetId");
        float delta = payload.requiredFloat("delta");
        if (type == CoopRepDelta.TargetType.FACTION_PAIR) {
            handleGuestFactionPairDelta(targetId, delta);
        } else if (type == CoopRepDelta.TargetType.FACTION) {
            handleGuestFactionRepDelta(targetId, delta);
        } else {
            handleGuestPersonRepDelta(targetId, delta);
        }
    }

    /**
     * Host, issue #80: true when the guest made the last player-reputation change for the faction,
     * false when the host did, null when neither has this session.
     */
    public Boolean lastFactionRepChangeByGuest(String factionId) {
        return factionId == null ? null : lastFactionRepByGuest.get(factionId);
    }

    private void handleGuestFactionRepDelta(String factionId, float delta) {
        FactionAPI player = playerFaction();
        if (player == null) {
            return;
        }
        float resulting = clampRelationship(player.getRelationship(factionId) + delta);
        // Suppress the host's own listener in case setRelationship fires it, so we send exactly one
        // authoritative REP_DELTA below rather than risk a duplicate.
        replayGuard.begin();
        try {
            player.setRelationship(factionId, resulting);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply GUEST_REP_DELTA", ex);
        } finally {
            replayGuard.end();
        }
        lastFactionRepByGuest.put(factionId, true);
        repTable.put(CoopRepDelta.relationshipKey(CoopRepDelta.TargetType.FACTION, factionId), resulting);
        send(CoopMessages.repDelta(session.sessionId(), service.nextSeq(), now(),
                CoopRepDelta.TargetType.FACTION.name(), factionId, delta, resulting));
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied GUEST_REP_DELTA faction=" + factionId
                + " delta=" + delta + " -> " + resulting);
    }

    /**
     * Archon track ({@code coop.guestFactionActions}), host: a move the guest's own game made to two
     * NPC factions' relation (a Nexerelin agent or peace, a mod quest's outcome). Folded in like a
     * guest's player reputation: current plus the move, clamped, then the result goes to the guest as
     * an ordinary {@code FACTION_REL_DELTA}. Refused when the policy is off, when either faction is
     * unknown here or is the player's, and when the move is not a real relation change.
     */
    private void handleGuestFactionPairDelta(String targetId, float delta) {
        if (!guestFactionActionsEnabled()) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop ignored the guest's faction relation move "
                    + targetId + " (" + CoopGuestRelationWatcher.KEY + " is off)");
            return;
        }
        String[] pair = CoopGuestRelationWatcher.parsePair(targetId);
        SectorAPI sector = Global.getSector();
        if (pair == null || sector == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop GUEST_REP_DELTA faction pair unreadable: "
                    + targetId);
            return;
        }
        FactionAPI a = sector.getFaction(pair[0]);
        FactionAPI b = sector.getFaction(pair[1]);
        FactionAPI player = sector.getPlayerFaction();
        if (!CoopGuestRelationWatcher.acceptable(pair[0], pair[1], a != null && b != null,
                player == null ? null : player.getId(), delta)) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop refused the guest's faction relation move "
                    + targetId + " delta=" + delta);
            return;
        }
        float resulting = clampRelationship(a.getRelationship(b.getId()) + delta);
        replayGuard.begin();
        try {
            a.setRelationship(b.getId(), resulting);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply the guest's faction relation move", ex);
            return;
        } finally {
            replayGuard.end();
        }
        // Recorded first, so the host's own economy-tick diff does not send the same value again.
        factionRelations.applyResult(a.getId(), b.getId(), resulting);
        send(CoopMessages.factionRelDelta(session.sessionId(), service.nextSeq(), now(),
                a.getId(), b.getId(), resulting));
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied the guest's faction relation move "
                + a.getId() + "/" + b.getId() + " delta=" + delta + " -> " + resulting);
    }

    /**
     * Archon track ({@code coop.guestFactionActions}), guest, every frame: every couple of seconds,
     * sends the moves the guest's own game made to NPC faction relations. Not while Nexerelin runs
     * here without {@code coop.nexerelinCompat}: the guest's own Nexerelin diplomacy is then a second
     * war, and its moves must not reach the host.
     */
    public void tickGuestRelations() {
        if (!isGuest() || replayGuard.isReplaying() || !isActive()) {
            return;
        }
        if (!guestFactionActionsReportable()) {
            if (guestRelations.seeded()) {
                // Re-enabling later must start from a fresh baseline, not report what moved meanwhile.
                guestRelations.reset();
            }
            return;
        }
        long nowMillis = now();
        if (!guestRelations.shouldScan(nowMillis)) {
            return;
        }
        try {
            for (CoopGuestRelationWatcher.Change change : guestRelations.scan(liveRelations(), nowMillis)) {
                sendGuestPairMove(change);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to scan the guest's faction relations", ex);
        }
    }

    private void sendGuestPairMove(CoopGuestRelationWatcher.Change change) {
        send(CoopMessages.guestRepDelta(session.sessionId(), service.nextSeq(), now(),
                CoopRepDelta.TargetType.FACTION_PAIR.name(), change.targetId(), change.delta()));
        CoopLog.info(CoopCampaignReplicator.class, "Coop GUEST_REP_DELTA faction pair="
                + change.targetId() + " delta=" + change.delta());
    }

    private static boolean guestFactionActionsEnabled() {
        try {
            return coop.config.CoopArchonMode.on(coop.config.CoopOptionsPolicy.active(),
                    CoopGuestRelationWatcher.KEY);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static boolean guestFactionActionsReportable() {
        return guestFactionActionsEnabled()
                && (!coop.compat.nex.CoopNexBridge.nexEnabled() || CoopNexCompat.enabled());
    }

    private static CoopGuestRelationWatcher.Relations liveRelations() {
        return new CoopGuestRelationWatcher.Relations() {
            @Override
            public List<String> npcFactionIds() {
                SectorAPI sector = Global.getSector();
                List<String> ids = new ArrayList<>();
                if (sector == null || sector.getAllFactions() == null) {
                    return ids;
                }
                FactionAPI player = sector.getPlayerFaction();
                String playerId = player == null ? null : player.getId();
                for (FactionAPI faction : sector.getAllFactions()) {
                    if (faction != null && faction.getId() != null && !faction.getId().equals(playerId)) {
                        ids.add(faction.getId());
                    }
                }
                return ids;
            }

            @Override
            public float relationship(String factionA, String factionB) {
                SectorAPI sector = Global.getSector();
                FactionAPI a = sector == null ? null : sector.getFaction(factionA);
                return a == null ? Float.NaN : a.getRelationship(factionB);
            }
        };
    }

    private void handleGuestPersonRepDelta(String personId, float delta) {
        PersonAPI person = findPerson(personId);
        if (person == null || person.getRelToPlayer() == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop GUEST_REP_DELTA person target missing id=" + personId);
            return;
        }
        float resulting = clampRelationship(person.getRelToPlayer().getRel() + delta);
        // Suppress the host's own listener in case setRel fires it; the host sends the one canonical
        // REP_DELTA below.
        replayGuard.begin();
        try {
            person.getRelToPlayer().setRel(resulting);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply GUEST_REP_DELTA", ex);
        } finally {
            replayGuard.end();
        }
        repTable.put(CoopRepDelta.relationshipKey(CoopRepDelta.TargetType.PERSON, personId), resulting);
        send(CoopMessages.repDelta(session.sessionId(), service.nextSeq(), now(),
                CoopRepDelta.TargetType.PERSON.name(), personId, delta, resulting));
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied GUEST_REP_DELTA person=" + personId
                + " delta=" + delta + " -> " + resulting);
    }

    /** Host: broadcast the full set of player faction standings on a slow cadence (drift safety net). */
    public void tickPlayerRepSync() {
        if (!isHost() || replayGuard.isReplaying() || !isActive()) {
            return;
        }
        long nowMillis = now();
        if (nowMillis - lastPlayerRepSyncMillis < PLAYER_REP_SYNC_INTERVAL_MILLIS) {
            return;
        }
        lastPlayerRepSyncMillis = nowMillis;
        try {
            SectorAPI sector = Global.getSector();
            FactionAPI player = sector == null ? null : sector.getPlayerFaction();
            if (player == null) {
                return;
            }
            Map<String, Float> standings = new LinkedHashMap<>();
            for (FactionAPI faction : sector.getAllFactions()) {
                if (faction.getId().equals(player.getId())) {
                    continue; // standing to self is constant
                }
                float value = player.getRelationship(faction.getId());
                standings.put(faction.getId(), value);
                repTable.put(CoopRepDelta.relationshipKey(CoopRepDelta.TargetType.FACTION, faction.getId()), value);
            }
            send(CoopMessages.playerRepSnapshot(session.sessionId(), service.nextSeq(), nowMillis,
                    CoopRepDelta.encodeFactionStandings(standings)));
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Player reputation snapshot capture failed", ex);
        }
    }

    /** Guest: force player faction standings to the host's values (overwrites any local drift). */
    private void applyPlayerRepSnapshot(CoopMessages.Message message) {
        if (!isGuest()) {
            return;
        }
        Map<String, Float> standings = CoopRepDelta.decodeFactionStandings(
                CoopMessages.requiredPayloadString(message, "reps"));
        FactionAPI player = playerFaction();
        if (player == null) {
            return;
        }
        int changed = 0;
        replayGuard.begin();
        try {
            for (Map.Entry<String, Float> entry : standings.entrySet()) {
                String factionId = entry.getKey();
                float target = entry.getValue();
                repTable.put(CoopRepDelta.relationshipKey(CoopRepDelta.TargetType.FACTION, factionId), target);
                if (Math.abs(player.getRelationship(factionId) - target) > 0.0001f) {
                    player.setRelationship(factionId, target);
                    changed++;
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply PLAYER_REP_SNAPSHOT", ex);
        } finally {
            replayGuard.end();
        }
        if (changed > 0) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop applied PLAYER_REP_SNAPSHOT corrected="
                    + changed + "/" + standings.size() + " faction standings");
        }
    }

    // ---- The periodic state check (CoopStateDigest) -------------------------------------------

    /** Guest: the per-domain mismatch streaks; reset with the session. */
    private final CoopStateDigest.Tracker stateTracker = new CoopStateDigest.Tracker();
    private long lastStateDigestMillis;

    /**
     * Host: the whole faction relation set is owed to the guest at the start of every session and
     * on every resume (the guest may be a fresh process on an older save). FACTION_REL_DELTA only
     * carries changes, so before this a war one save had and the other did not stayed for good.
     */
    private boolean relationSetOwed = true;

    /**
     * Archon track shared knowledge, which the pump owns: this side's {@code kn} digest, and the
     * state check's repair, which makes this side send its whole {@code KNOWLEDGE_SET} again.
     */
    private java.util.function.Supplier<String> knowledgeDigest = () -> "";
    private Runnable knowledgeResend = () -> { };

    /** Wired by the pump, which owns {@code CoopSharedKnowledge}. */
    public void setSharedKnowledgeCheck(java.util.function.Supplier<String> digest, Runnable resend) {
        this.knowledgeDigest = digest == null ? () -> "" : digest;
        this.knowledgeResend = resend == null ? () -> { } : resend;
    }

    /**
     * Host, every frame: the session's relation set first, then once a minute the digest of every
     * shared part of the game this engine can read now. The first digest waits one interval, so the
     * session's opening burst (seeds, baselines, the relation set itself) has landed before it.
     */
    public void tickStateDigest() {
        if (!isHost() || replayGuard.isReplaying() || !isActive()) {
            return;
        }
        if (relationSetOwed) {
            relationSetOwed = false;
            sendFactionRelationSet("session start");
        }
        long nowMillis = now();
        if (lastStateDigestMillis == 0L) {
            lastStateDigestMillis = nowMillis;
            return;
        }
        if (nowMillis - lastStateDigestMillis < CoopStateDigest.HOST_INTERVAL_MILLIS) {
            return;
        }
        lastStateDigestMillis = nowMillis;
        try {
            long startNanos = System.nanoTime();
            String digest = CoopStateDigest.encode(localStateDigests());
            if (!digest.isEmpty()) {
                send(CoopMessages.stateDigest(session.sessionId(), service.nextSeq(), nowMillis, digest));
            }
            logStateCheckCost("host digest", startNanos);
        } catch (RuntimeException | LinkageError ex) {
            CoopStateDigest.warnFailure("the host digest failed", ex);
        }
    }

    /**
     * Issue #139: what the once-a-minute check cost its frame, so a lag spike a minute apart can be
     * told apart from the record shots. Only with the frame profiler on (record mode turns it on).
     */
    private static void logStateCheckCost(String what, long startNanos) {
        if (coop.util.CoopFrameProfiler.isEnabled()) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop state check timing: " + what + " in "
                    + (System.nanoTime() - startNanos) / 1_000L / 1000.0 + " ms");
        }
    }

    /**
     * This engine's digests. A domain it cannot read settled this frame (a counter with a change in
     * flight, a feature switched off) is left out, and left out means "not compared".
     */
    Map<CoopStateDigest.Domain, String> localStateDigests() {
        Map<CoopStateDigest.Domain, String> out = new java.util.EnumMap<>(CoopStateDigest.Domain.class);
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null) {
                return out;
            }
            Map<String, Float> pairs = currentFactionPairs(sector);
            if (!pairs.isEmpty()) {
                out.put(CoopStateDigest.Domain.RELATIONS, CoopStateDigest.hashRelations(pairs));
            }
            Map<String, Float> standings = currentPlayerStandings(sector);
            if (!standings.isEmpty()) {
                out.put(CoopStateDigest.Domain.STANDINGS, CoopStateDigest.hashRelations(standings));
            }
            if (treasuryRunning) {
                putCounter(out, CoopStateDigest.Domain.TREASURY, sharedTreasury.valueForCheck());
            }
            if (xpRunning) {
                putCounter(out, CoopStateDigest.Domain.XP, sharedXp.valueForCheck());
            }
            if (spRunning) {
                putCounter(out, CoopStateDigest.Domain.STORY_POINTS, sharedStoryPoints.valueForCheck());
            }
            String fingerprint = coop.seed.CoopSeedSync.currentSectorFingerprint();
            if (!fingerprint.isEmpty()) {
                out.put(CoopStateDigest.Domain.MARKETS, fingerprint.length() > 16 ? fingerprint.substring(0, 16)
                        : fingerprint);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopStateDigest.warnFailure("could not read this game's state", ex);
        }
        putSharedStateDigests(out);
        return out;
    }

    /**
     * The Archon track's newer shared state (knowledge, the shared faction, missions), each read on
     * its own so one that cannot be read leaves the others in. All three are log only: see
     * {@link CoopStateDigest.Domain#KNOWLEDGE}.
     */
    private void putSharedStateDigests(Map<CoopStateDigest.Domain, String> out) {
        putDigest(out, CoopStateDigest.Domain.KNOWLEDGE, knowledgeDigest);
        putDigest(out, CoopStateDigest.Domain.FACTION, factionShare::checkDigest);
        putDigest(out, CoopStateDigest.Domain.MISSIONS,
                () -> sharedMissions.checkDigest(isHost(), sharedMissionsEnabled()));
        putDigest(out, CoopStateDigest.Domain.COMMISSION, CoopCampaignReplicator::commissionDigest);
        putDigest(out, CoopStateDigest.Domain.MARKET_CONDITIONS, CoopCampaignReplicator::marketConditionDigest);
    }

    /** Fork issue #45: the commission this game reads, or null when character memory is not there. */
    private static String commissionDigest() {
        MemoryAPI memory = CoopCommissionSync.characterMemory();
        if (memory == null) {
            return null;
        }
        return CoopStateDigest.commissionValue(memory.getString(CoopCommissionSync.MEMORY_KEY));
    }

    /**
     * Fork issue #45: every visible economy market's conditions and disrupted industries. Hidden
     * markets (pirate and Pather bases) are left out: a mirrored base's market id is minted on each
     * engine, so it could never match.
     */
    private static String marketConditionDigest() {
        SectorAPI sector = Global.getSector();
        if (sector == null || sector.getEconomy() == null) {
            return null;
        }
        List<MarketAPI> markets = sector.getEconomy().getMarketsCopy();
        if (markets == null || markets.isEmpty()) {
            return null;
        }
        Map<String, List<String>> conditions = new java.util.TreeMap<>();
        Map<String, List<String>> disrupted = new java.util.TreeMap<>();
        for (MarketAPI market : markets) {
            if (market == null || market.getId() == null || market.isHidden()) {
                continue;
            }
            List<String> ids = new ArrayList<>();
            List<MarketConditionAPI> marketConditions = market.getConditions();
            if (marketConditions != null) {
                for (MarketConditionAPI condition : marketConditions) {
                    if (condition != null && condition.getId() != null) {
                        ids.add(condition.getId());
                    }
                }
            }
            conditions.put(market.getId(), ids);
            List<com.fs.starfarer.api.campaign.econ.Industry> industries = market.getIndustries();
            if (industries != null) {
                List<String> down = new ArrayList<>();
                for (com.fs.starfarer.api.campaign.econ.Industry industry : industries) {
                    if (industry != null && industry.getId() != null && industry.isDisrupted()) {
                        down.add(industry.getId());
                    }
                }
                if (!down.isEmpty()) {
                    disrupted.put(market.getId(), down);
                }
            }
        }
        return CoopStateDigest.hashMarketConditions(conditions, disrupted);
    }

    private static void putDigest(Map<CoopStateDigest.Domain, String> out, CoopStateDigest.Domain domain,
                                  java.util.function.Supplier<String> digest) {
        try {
            String value = digest.get();
            if (value != null && !value.isEmpty()) {
                out.put(domain, value);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopStateDigest.warnFailure("could not read " + domain.label(), ex);
        }
    }

    private static void putCounter(Map<CoopStateDigest.Domain, String> out, CoopStateDigest.Domain domain,
                                   long value) {
        if (value != CoopSharedTreasury.NO_WALLET) {
            out.put(domain, Long.toString(value));
        }
    }

    /** Every faction-to-faction relation, player faction aside, keyed by {@link CoopFactionRelations#pairKey}. */
    private static Map<String, Float> currentFactionPairs(SectorAPI sector) {
        Map<String, Float> pairs = new java.util.TreeMap<>();
        FactionAPI playerFaction = sector.getPlayerFaction();
        String playerFactionId = playerFaction == null ? null : playerFaction.getId();
        List<FactionAPI> factions = sector.getAllFactions();
        for (int i = 0; i < factions.size(); i++) {
            FactionAPI a = factions.get(i);
            if (a == null || a.getId() == null || a.getId().equals(playerFactionId)) {
                continue;
            }
            for (int j = i + 1; j < factions.size(); j++) {
                FactionAPI b = factions.get(j);
                if (b == null || b.getId() == null || b.getId().equals(playerFactionId)) {
                    continue;
                }
                pairs.put(CoopFactionRelations.pairKey(a.getId(), b.getId()), a.getRelationship(b.getId()));
            }
        }
        return pairs;
    }

    /** The player faction's standing with every other faction. */
    private static Map<String, Float> currentPlayerStandings(SectorAPI sector) {
        Map<String, Float> standings = new java.util.TreeMap<>();
        FactionAPI player = sector.getPlayerFaction();
        if (player == null) {
            return standings;
        }
        for (FactionAPI faction : sector.getAllFactions()) {
            if (faction == null || faction.getId() == null || faction.getId().equals(player.getId())) {
                continue;
            }
            standings.put(faction.getId(), player.getRelationship(faction.getId()));
        }
        return standings;
    }

    /** Guest: compare the host's digest with this game, and ask for repairs that are due. */
    private void guestCompareStateDigest(CoopMessages.Message message) {
        if (!isGuest() || !isActive()) {
            return;
        }
        try {
            long startNanos = System.nanoTime();
            Map<CoopStateDigest.Domain, String> host = CoopStateDigest.decode(
                    CoopMessages.requiredPayloadString(message, "digest"));
            Map<CoopStateDigest.Domain, String> local = localStateDigests();
            logStateCheckCost("guest compare", startNanos);
            CoopStateDigest.Outcome outcome = stateTracker.compare(host, local);
            if (!outcome.differing().isEmpty() && outcome.repair().isEmpty()) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop state check: "
                        + CoopStateDigest.encodeDomains(outcome.differing())
                        + " differ from the host this time; asking for a repair if the next check agrees");
            }
            if (outcome.quiet()) {
                return;
            }
            CoopLog.info(CoopCampaignReplicator.class, CoopStateDigest.logLine(outcome));
            if (!outcome.repair().isEmpty() || !outcome.warn().isEmpty() || !outcome.recovered().isEmpty()) {
                send(CoopMessages.stateRepair(session.sessionId(), service.nextSeq(), now(),
                        CoopStateDigest.encodeDomains(outcome.repair()),
                        CoopStateDigest.encodeDomains(outcome.warn()),
                        CoopStateDigest.encodeDomains(outcome.recovered())));
            }
            if (outcome.repair().contains(CoopStateDigest.Domain.XP)) {
                lastXpRaiseMillis = 0L; // shared XP is raised by whoever is ahead, so this side too
            }
            // Knowledge and missions travel both ways, so the guest sends its own state again too.
            if (outcome.repair().contains(CoopStateDigest.Domain.KNOWLEDGE)) {
                knowledgeResend.run();
            }
            if (outcome.repair().contains(CoopStateDigest.Domain.MISSIONS)) {
                sharedMissions.resend();
            }
            if (!outcome.warn().isEmpty()) {
                warnStateCheck(outcome.warn(), false);
            }
            if (!outcome.recovered().isEmpty()) {
                CoopFeed.post(CoopStateDigest.recoveredNotice(outcome.recovered(), false,
                        session.remoteName()), null);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopStateDigest.warnFailure("could not compare the host's digest", ex);
        }
    }

    /** Host: answer a guest's repair request with each domain's whole state. */
    private void hostRepairState(CoopMessages.Message message) {
        if (!isHost() || !isActive()) {
            return;
        }
        try {
            java.util.Set<CoopStateDigest.Domain> domains = CoopStateDigest.decodeDomains(
                    CoopMessages.requiredPayloadString(message, "domains"));
            java.util.Set<CoopStateDigest.Domain> warn = CoopStateDigest.decodeDomains(
                    CoopMessages.optionalPayloadString(message, "warn", ""));
            java.util.Set<CoopStateDigest.Domain> recovered = CoopStateDigest.decodeDomains(
                    CoopMessages.optionalPayloadString(message, "recovered", ""));
            if (!domains.isEmpty()) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop state check: the guest asked for a repair of "
                        + CoopStateDigest.encodeDomains(domains));
            }
            for (CoopStateDigest.Domain domain : domains) {
                switch (domain) {
                    case RELATIONS -> sendFactionRelationSet("state check repair");
                    case STANDINGS -> forceResendPlayerRepSnapshot();
                    case TREASURY -> lastTreasurySyncMillis = 0L;
                    case XP -> lastXpRaiseMillis = 0L;
                    case STORY_POINTS -> lastStoryPointSyncMillis = 0L;
                    case MARKETS -> {
                        colonyGrowth.rearm();
                        colonyDamage.rearm();
                        if (CoopNexCompat.enabled()) {
                            npcMarketSync.rearm(true);
                        }
                    }
                    case KNOWLEDGE -> knowledgeResend.run();
                    case MISSIONS -> sharedMissions.resend();
                    case COMMISSION -> commissionSync.reset(); // the next poll resends the baseline
                    // FACTION and MARKET_CONDITIONS are never repaired (Domain.repairs() is false): a forced baseline would
                    // pick a winner between two edits of one order book or design without a word.
                    default -> {
                    }
                }
            }
            if (!warn.isEmpty()) {
                warnStateCheck(warn, true);
            }
            if (!recovered.isEmpty()) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop state check: back in step with the guest: "
                        + CoopStateDigest.encodeDomains(recovered));
                CoopFeed.post(CoopStateDigest.recoveredNotice(recovered, true, session.remoteName()), null);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopStateDigest.warnFailure("could not repair the guest's state", ex);
        }
    }

    /** One warning per domain per streak, on this side's screen and in its log. */
    private void warnStateCheck(java.util.Set<CoopStateDigest.Domain> domains, boolean forHost) {
        String text = CoopStateDigest.warning(domains, forHost, session.remoteName());
        CoopLog.warn(CoopCampaignReplicator.class, text);
        CoopFeed.post(text, java.awt.Color.ORANGE);
        if (domains.contains(CoopStateDigest.Domain.MARKETS)) {
            // The two logs then hold the two canonical fingerprints, one line per market, to diff.
            CoopLog.warn(CoopCampaignReplicator.class, "Coop state check: this game's market fingerprint"
                    + " lines follow, to compare with the other log:\n"
                    + coop.seed.CoopSeedSync.currentSectorFingerprintCanonical());
        }
    }

    /** Host: pull the next relation set forward (a queue overflow dropped the last one). */
    public void forceResendFactionRelations() {
        if (isHost() && isActive()) {
            sendFactionRelationSet("resend after a dropped copy");
        }
    }

    /** Host: every faction-to-faction relation, as one FACTION_REL_SET. */
    private void sendFactionRelationSet(String why) {
        if (!isHost() || !isActive()) {
            return;
        }
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null) {
                return;
            }
            Map<String, Float> pairs = currentFactionPairs(sector);
            for (Map.Entry<String, Float> entry : pairs.entrySet()) {
                String[] ids = entry.getKey().split("\\|", 2);
                if (ids.length == 2) {
                    factionRelations.applyResult(ids[0], ids[1], entry.getValue());
                }
            }
            send(CoopMessages.factionRelSet(session.sessionId(), service.nextSeq(), now(),
                    CoopStateDigest.encodeRelations(pairs)));
            CoopLog.info(CoopCampaignReplicator.class, "Coop sent FACTION_REL_SET (" + why + "): "
                    + pairs.size() + " faction pairs");
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to send the faction relation set", ex);
        }
    }

    /**
     * Guest: adopt every relation in the host's set that differs here. A move this game made since
     * the last guest scan is reported first, exactly as {@link #applyFactionRelDelta} does, so the
     * host's set never erases a player's own diplomacy.
     */
    private void applyFactionRelSet(CoopMessages.Message message) {
        if (!isGuest()) {
            return;
        }
        Map<String, Float> pairs = CoopStateDigest.decodeRelations(
                CoopMessages.requiredPayloadString(message, "pairs"));
        int changed = 0;
        replayGuard.begin();
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null) {
                return;
            }
            for (Map.Entry<String, Float> entry : pairs.entrySet()) {
                String[] ids = entry.getKey().split("\\|", 2);
                if (ids.length != 2) {
                    continue;
                }
                float resulting = entry.getValue();
                factionRelations.applyResult(ids[0], ids[1], resulting);
                FactionAPI a = sector.getFaction(ids[0]);
                if (a == null || sector.getFaction(ids[1]) == null) {
                    continue;
                }
                float local = a.getRelationship(ids[1]);
                CoopGuestRelationWatcher.Change pending = guestRelations.noteHost(ids[0], ids[1], resulting, local);
                if (pending != null && guestFactionActionsReportable()) {
                    sendGuestPairMove(pending);
                }
                if (Math.abs(local - resulting) > 0.0001f) {
                    a.setRelationship(ids[1], resulting);
                    changed++;
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply FACTION_REL_SET", ex);
        } finally {
            replayGuard.end();
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied FACTION_REL_SET: " + changed + " of "
                + pairs.size() + " faction pairs corrected to the host's values");
    }

    /** Guest's state check counters; tests and the bridge. */
    CoopStateDigest.Tracker stateTrackerForTest() {
        return stateTracker;
    }

    // ---- Faction-to-faction relations ---------------------------------------------------------
    // No vanilla event reports inter-faction standing changes, so the host diffs all faction pairs
    // on each economy tick (bounded by faction count, daily cadence) and broadcasts only changes.

    @Override
    public void onEconomyTick(int iterIndex) {
        // Issue #110: an engine callback; a failure costs this tick's diff, never the game. The next
        // tick diffs against the same baseline, so nothing is lost but a day's delay.
        CoopGuard.run(CoopCampaignReplicator.class, "economy tick relation capture",
                () -> onEconomyTickUnguarded());
    }

    private void onEconomyTickUnguarded() {
        if (!isHost() || replayGuard.isReplaying() || !isActive()) {
            return;
        }
        captureFactionRelationChanges();
    }

    // ---- Phase 14 battle-outcome enrichment ----------------------------------------------------
    // Pure pass-through to whoever is observing battles (CoopBattleBridge). Deliberately no policy
    // here: the coop battle window is opened/closed by the bridge's own seams, and these callbacks
    // only supply a nicer outcome string than "UNKNOWN".

    /** Observer of the vanilla battle-result callbacks; wired to the Phase 14 battle bridge. */
    public interface BattleObserver {
        void onBattleOccurred(boolean playerWon);

        void onPlayerEngagement(String outcome);
    }

    private BattleObserver battleObserver;

    public void setBattleObserver(BattleObserver observer) {
        this.battleObserver = observer;
    }

    /**
     * Phase 21 session-stats tally hooks.
     *
     * <p>Four of the counters on the stats page are events this class already handles and already
     * de-duplicates: a market transaction, a mission claim the host accepted, a consumed salvageable,
     * a founded colony. The counters themselves live in the pump, so the replicator reports rather
     * than tallies, and each call below sits at the point where that event has already passed its
     * ledger. Null sink = no stats, which is what every existing test gets.
     */
    public interface StatsSink {
        /** One market transaction; {@code netCredits} is signed (a purchase is negative). */
        void onTrade(String playerId, String marketId, long netCredits);

        /** One mission claim the host's arbiter accepted. */
        void onMissionClaimed(String playerId);

        /** One consumed salvageable, past the world-delta ledger. */
        void onSalvageConsumed();

        /** One colony founded, past the colony ledger. */
        void onColonyFounded(String playerId);
    }

    private StatsSink statsSink;

    public void setStatsSink(StatsSink sink) {
        this.statsSink = sink;
    }

    /** Runs a stats hook when one is installed, swallowing whatever it throws. */
    private void tally(java.util.function.Consumer<StatsSink> hook) {
        StatsSink sink = statsSink;
        if (sink == null) {
            return;
        }
        try {
            hook.accept(sink);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop session stats hook failed", ex);
        }
    }

    @Override
    public void onBattleOccurred(boolean playerWon) {
        // #85: a bounty or mission paid by this battle lands in the same frame.
        noteWalletCause(CoopWalletReason.Cause.of(CoopWalletReason.Code.BATTLE), 0L);
        if (battleObserver != null) {
            battleObserver.onBattleOccurred(playerWon);
        }
    }

    /**
     * #94: a station fleet despawned on this game. One destroyed in battle (by the local player, or
     * on the host by anyone) is reported as {@code WORLD_DELTA(STATION_DESTROYED)} so the other game
     * takes its own copy down. A despawn this class caused while applying a remote kill runs under
     * the replay guard and is not reported back.
     */
    @Override
    public void onFleetDespawned(CampaignFleetAPI fleet, CampaignEventListener.FleetDespawnReason reason,
                                 Object param) {
        if (!isActive() || replayGuard.isReplaying() || fleet == null) {
            return;
        }
        try {
            CoopStationKills.Kill kill = CoopStationKills.killFrom(
                    CoopStationKills.factsOf(fleet, reason, param), isHost(), campaignTimestamp());
            if (kill == null || !stationKills.admitLocal(kill, now())) {
                return;
            }
            if (kill.target() == CoopStationKills.Target.MARKET) {
                kill = new CoopStationKills.Kill(kill.target(), marketIds.toWire(kill.id()), kill.systemId(),
                        kill.factionId(), kill.hullId(), kill.stamp());
            }
            stationKills.markApplied(kill);
            CoopWorldDelta delta = kill.toDelta(session.localPlayerId());
            if (worldLedger.apply(delta)) {
                reportWorldDelta(delta);
                CoopLog.info(CoopCampaignReplicator.class, "Coop station destroyed here, reported "
                        + delta.entityId() + " in " + kill.systemId() + " hull=" + kill.hullId());
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to report a destroyed station", ex);
        }
    }

    /** #94: the partner destroyed its copy of a station; take this game's copy down once. */
    private void applyStationKillToEngine(CoopWorldDelta delta) {
        CoopStationKills.Kill kill = CoopStationKills.Kill.decode(delta.entityId(), delta.newStateJson());
        if (kill == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop STATION_DESTROYED dropped: unreadable "
                    + delta.entityId() + " payload=" + delta.newStateJson());
            return;
        }
        if (!stationKills.markApplied(kill)) {
            return;
        }
        String localMarketId = kill.target() == CoopStationKills.Target.MARKET ? marketIds.toLocal(kill.id()) : null;
        CoopStationKills.Applied result = CoopStationKills.applyOnEngine(Global.getSector(), kill, localMarketId,
                isHost());
        CoopLog.info(CoopCampaignReplicator.class, "Coop partner's station kill " + delta.entityId()
                + " in " + kill.systemId() + " -> " + result);
    }

    @Override
    public void onPlayerEngagement(boolean playerWon, boolean playerOutBeforeEnd) {
        if (battleObserver == null) {
            return;
        }
        battleObserver.onPlayerEngagement(
                playerOutBeforeEnd ? "DISENGAGED" : (playerWon ? "WIN" : "LOSS"));
    }

    private void captureFactionRelationChanges() {
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null) {
                return;
            }
            FactionAPI playerFaction = sector.getPlayerFaction();
            String playerFactionId = playerFaction == null ? null : playerFaction.getId();
            List<FactionAPI> factions = sector.getAllFactions();
            for (int i = 0; i < factions.size(); i++) {
                FactionAPI a = factions.get(i);
                if (playerFactionId != null && playerFactionId.equals(a.getId())) {
                    continue; // player standings ride REP_DELTA, not FACTION_REL_DELTA
                }
                for (int j = i + 1; j < factions.size(); j++) {
                    FactionAPI b = factions.get(j);
                    if (playerFactionId != null && playerFactionId.equals(b.getId())) {
                        continue;
                    }
                    float current = a.getRelationship(b.getId());
                    boolean known = factionRelations.isKnown(a.getId(), b.getId());
                    if (!known || factionRelations.relationship(a.getId(), b.getId()) != current) {
                        factionRelations.applyResult(a.getId(), b.getId(), current);
                        if (factionRelationsSeeded) {
                            send(CoopMessages.factionRelDelta(session.sessionId(), service.nextSeq(), now(),
                                    a.getId(), b.getId(), current));
                        }
                    }
                }
            }
            // The seeding scan records silently: the session's whole set already went out from
            // tickStateDigest (relationSetOwed), so the guest starts from the host's values.
            factionRelationsSeeded = true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to capture faction relation changes", ex);
        }
    }

    private void applyFactionRelDelta(CoopMessages.Message message) {
        if (!isGuest()) {
            return;
        }
        CoopMessages.Payload payload = CoopMessages.payload(message);
        String factionA = payload.requiredString("factionA");
        String factionB = payload.requiredString("factionB");
        float resulting = payload.requiredFloat("resultingValue");
        factionRelations.applyResult(factionA, factionB, resulting);
        replayGuard.begin();
        try {
            SectorAPI sector = Global.getSector();
            if (sector != null) {
                FactionAPI a = sector.getFaction(factionA);
                if (a != null) {
                    // Archon track: a move the guest's game made since the last scan goes first, so the
                    // host's value does not erase it. Recorded either way, so it is never echoed.
                    CoopGuestRelationWatcher.Change pending = guestRelations.noteHost(factionA, factionB,
                            resulting, a.getRelationship(factionB));
                    if (pending != null && guestFactionActionsReportable()) {
                        sendGuestPairMove(pending);
                    }
                    a.setRelationship(factionB, resulting);
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply FACTION_REL_DELTA", ex);
        } finally {
            replayGuard.end();
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied FACTION_REL_DELTA " + factionA + "/"
                + factionB + " -> " + resulting);
    }

    // ---- Mission/bar pool + claims ------------------------------------------------------------

    @Override
    public void onPlayerOpenedMarket(MarketAPI market, boolean cargoUpdated) {
        if (!isActive() || replayGuard.isReplaying() || market == null) {
            return;
        }
        walletMarketName = market.getName(); // #85: a change while docked here is labelled with it
        // Phase 12c gap 2e: the host re-snapshots when the engine says the submarket plugins just
        // restocked. Without it a market the host reopened after a 30-day ship/weapon reroll kept
        // serving the guest the stock it had captured before the reroll.
        //
        // Safe against accelerated restock: broadcastMarketSnapshot re-enters
        // updateCargoPrePlayerInteraction with a zero-day sinceLastCargoUpdate, and vanilla's own
        // sub-unit guard refuses the fractional add, so the second call adds nothing. Gated on a live
        // connection so a host docking with nobody attached emits nothing.
        if (isHost() && cargoUpdated && service.isConnected()) {
            broadcastMarketSnapshot(market);
        }
        // Phase 24 M3: baseline the colony-management state so the close can diff against it. Both
        // roles do this -- either player manages the shared colonies from their own client.
        try {
            colonyMgmtDiff.onOpened(session.localPlayerId(), market);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class,
                    "Failed to baseline colony management state on market open", ex);
        }
        // Host-authoritative market contents are synced once, at open (never per-frame, so the trade
        // UI is never fought mid-transaction). The host's engine market IS the canonical source: the
        // guest asks the host for a snapshot and applies it to its own market once; thereafter both
        // sides apply the same per-transaction delta, so they stay consistent with no live re-sync.
        if (isGuest()) {
            // Phase 32 (P1-4): one MARKET_OPEN per dock. The second vanilla callback fires from
            // inside the core trade screen, and answering it lands a full strip-and-replace of the
            // black market and the storage locker under the player's hands -- the one case the sync
            // gate cannot cover, because the gate disables dock-dialog options and the player is
            // already past them. Nothing else happens on the repeat either: the hire baseline stays
            // (no second snapshot is coming to re-add a person hired in between, and the close diff
            // still catches it) and the gate keeps its original arming clock.
            if (market.getId() != null && market.getId().equals(marketOpenRequestedFor)) {
                CoopLog.debug(CoopCampaignReplicator.class,
                        "Coop MARKET_OPEN suppressed: this dock already asked for market="
                                + market.getId() + " (vanilla reports one open twice)");
                return;
            }
            marketOpenRequestedFor = market.getId();
            requestGuestMarketSnapshot(market);
        }
        // When the host opens, its engine market is already canonical; the guest (if it later opens
        // the same market) pulls it via MARKET_OPEN. Simultaneous same-market use is prevented by
        // the Phase 10 gate, whose WAN race Phase 18 closes (the per-submarket mutex that this line
        // used to promise was cancelled on 2026-08-20 — see the Phase 18 banner).
    }

    /**
     * Guest: ask the host for this market's stock as it is now, and hold the trade options shut until
     * it lands. Called once per dock from {@link #onPlayerOpenedMarket}, and again by
     * {@link #refreshGuestMarketSnapshot} when the partner steps away from the shop of a station both
     * players are docked at: the host's trades there were never sent to this client.
     */
    private void requestGuestMarketSnapshot(MarketAPI market) {
        // Drop the hire baseline before asking for a fresh one. It is a claim generator: every
        // person still in it at market-close that is no longer hireable is reported to the host
        // as "the guest hired them", and the host deletes them from the canonical pool. A
        // baseline left over from an earlier snapshot (the host docking here, or a previous
        // visit) describes people this client's own OfficerManagerEvent may since have pruned,
        // so if the reply does not land before the screen closes the guest silently wipes the
        // host's pool. No snapshot, no claim.
        // ...but diff it first. The vanilla open callback fires more than once per dock session
        // (CampaignState.showInteractionDialog on the dock dialog, then the core Crew/Cargo
        // screen's own reportPlayerOpenedMarketAndCargoUpdated), and a hire made in between --
        // the comm directory is reachable from the dock dialog -- would otherwise never be
        // diffed at close, while the second snapshot re-added the hired person to the pool.
        if (appliedHireables.containsKey(market.getId())) {
            try {
                reportHiresOnClose(market);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class,
                        "Failed to diff hireable pool on market re-open", ex);
            }
        }
        appliedHireables.remove(market.getId());
        if (holdUntilBasePaired(market.getId())) {
            // An unpaired hidden base: the only id this engine has for it is a local genUID the
            // host's economy resolves nothing by, so the request would be answered with a debug
            // line and no snapshot (red-team P0-2). Say nothing rather than name a market that
            // does not exist over there, and leave the gate disarmed so the shop opens on this
            // engine's own stock instead of greying out for the full timeout. The next dock
            // after CoopBaseAuthority pairs the base asks normally.
            CoopLog.info(CoopCampaignReplicator.class, "Coop MARKET_OPEN skipped: hidden base"
                    + " not paired yet market=" + market.getId());
            return;
        }
        // Phase 32 addition A: a mirrored hidden base is the one market whose local id the
        // host's economy cannot resolve, so the request names the host's id for it. Identity for
        // everything else.
        String wireMarketId = marketIds.toWire(market.getId());
        send(CoopMessages.marketOpen(session.sessionId(), service.nextSeq(), now(),
                wireMarketId, CoopMessages.SUBMARKET_ALL, session.localPlayerId()));
        CoopLog.info(CoopCampaignReplicator.class, "Coop MARKET_OPEN requested market="
                + wireMarketId + localSuffix(market.getId(), wireMarketId));
        // Phase 20 M6: hold the trade screens shut until that reply lands. Only for a market that
        // actually has stock to be wrong about -- a procgen derelict never gets a snapshot back,
        // and there is nothing on its dialog for the gate to disable anyway.
        //
        // Hidden markets were excluded for the same reason, one step further along: a pirate
        // or Luddic-path base market is minted locally with Misc.genUID() (vanilla
        // PirateBaseIntel / LuddicPathBaseIntel), so the guest's mirrored copy carried an id the
        // host's economy could not resolve. The old predicate armed the gate on every dock at a
        // hidden base and held the shop shut for the full timeout with no snapshot ever on its
        // way.
        //
        // Phase 32 addition A: once CoopBaseAuthority has paired this base with the host's, a
        // snapshot *is* on its way, so the gate arms for it like any other market. An unmapped
        // hidden base -- a base the guest has not reconciled yet, or one the host does not have
        // -- keeps the old exclusion, because for that one nothing is coming back.
        if (hasSharedSubmarket(market)
                && (!isHiddenMarket(market) || marketIds.isMappedLocal(market.getId()))) {
            marketSyncGate.onOpenRequested(market.getId(), now());
        }
    }

    /**
     * Guest, two players at one station: the partner has just left this station's shop, so the stock
     * this client was given at dock is out of date. Asks for a fresh snapshot of the market whose
     * dialog is open; a no-op with no market dialog open.
     */
    public void refreshGuestMarketSnapshot() {
        if (!isGuest() || !isActive() || replayGuard.isReplaying()) {
            return;
        }
        try {
            SectorAPI sector = Global.getSector();
            CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
            InteractionDialogAPI dialog = ui == null ? null : ui.getCurrentInteractionDialog();
            SectorEntityToken target = dialog == null ? null : dialog.getInteractionTarget();
            MarketAPI market = target == null ? null : target.getMarket();
            if (market == null) {
                return;
            }
            CoopLog.info(CoopCampaignReplicator.class, "Coop partner left the shop; asking for fresh"
                    + " stock market=" + market.getId());
            // Fork #78: a new request gets a new window. An arming left from this dock (one that
            // timed out with no snapshot) would make onOpenRequested a no-op, and the shop would open
            // before the fresh stock lands. Repeat vanilla opens never get here (marketOpenRequestedFor).
            marketSyncGate.onResolved(market.getId());
            requestGuestMarketSnapshot(market);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to refresh the market after the partner"
                    + " left its shop", ex);
        }
    }

    /**
     * Phase 18: the local player left a market screen. Pure forwarding — the observer (the pump)
     * uses it to confirm a rejected interaction's dialog is gone; Phase 24 will diff the colony
     * state here.
     */
    @Override
    public void onPlayerClosedMarket(MarketAPI market) {
        if (market == null) {
            return;
        }
        walletMarketName = null; // #85
        // Phase 32 (P1-4): the dock is over, so the next open of this market is a real one again.
        // Cleared unconditionally rather than only for a matching id: a close is a close.
        marketOpenRequestedFor = null;
        // Phase 12c gap 2d: there is no vanilla hire event, so the guest claims its hires here by
        // diffing the market's hireable set against the set the last snapshot applied.
        if (isGuest() && isActive() && !replayGuard.isReplaying()) {
            try {
                reportHiresOnClose(market);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Failed to diff hireable pool on market close", ex);
            }
        }
        // Phase 24 M3: the colony-management diff. Runs before the observer call below so a close that
        // both ends an interaction and edited a colony reports the edit first.
        if (isActive() && !replayGuard.isReplaying()) {
            try {
                reportColonyMgmtOnClose(market);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class,
                        "Failed to diff colony management state on market close", ex);
            }
        }
        // Phase 20 M6: the dialog is gone, so there is nothing left to gate. A snapshot that arrives
        // after this just applies to a market nobody is looking at, which is the pre-existing model.
        if (marketSyncGate.onResolved(market.getId())) {
            CoopLog.info(CoopCampaignReplicator.class,
                    "Coop market sync gate dropped: the dialog closed before the snapshot arrived"
                            + " market=" + market.getId());
        }
        if (marketCloseObserver == null) {
            return;
        }
        String entityId = null;
        try {
            SectorEntityToken primary = market.getPrimaryEntity();
            entityId = CoopEntityIds.keyOf(primary);
        } catch (RuntimeException | LinkageError ex) {
            // A procgen/local market may have no primary entity; the market id alone still helps.
        }
        marketCloseObserver.onMarketClosed(entityId, market.getId());
    }

    /** Observer of the vanilla market-close callback; wired to the Phase 18 reject bookkeeping. */
    public interface MarketCloseObserver {
        /**
         * @param entityId the market's primary entity id (the id the interaction gate claims), or
         *                 null when the market has no primary entity.
         * @param marketId the market's own id.
         */
        void onMarketClosed(String entityId, String marketId);
    }

    private MarketCloseObserver marketCloseObserver;

    public void setMarketCloseObserver(MarketCloseObserver observer) {
        this.marketCloseObserver = observer;
    }

    // ---- Phase 20 M6: market open-snapshot gate ------------------------------------------------

    private final CoopMarketSyncGate marketSyncGate = new CoopMarketSyncGate();

    /** Test/bridge seam: the pure gate state behind {@link #tickMarketSyncGate()}. */
    public CoopMarketSyncGate marketSyncGate() {
        return marketSyncGate;
    }

    /**
     * Whether the market's stock is still being fetched from the host: the gate is armed and has not
     * timed out. Fork issue #9: after the timeout the gate stays armed (a late snapshot still
     * resolves), but the shop is already open on local stock, so nothing else may keep waiting on it
     * either; the comm directory's hire options read this, not {@code pendingMarketId() != null}.
     */
    public boolean marketSyncPending() {
        return marketSyncGate.isBlocking(now());
    }

    /**
     * Per-frame (guest): hold the dock dialog's trade options shut while a {@code MARKET_SNAPSHOT} is
     * outstanding, so nothing can be bought against the guest's own un-synced roll and no snapshot can
     * land under an open trade screen. See {@link CoopMarketSyncGate} for why both are real defects at
     * WAN latency and why the gate must always time out.
     *
     * <p>The disable is re-asserted every frame rather than once, because the rule engine repopulates
     * the option panel on its own schedule (any {@code FireBest}/{@code MarketPostOpen} pass rebuilds
     * it) and a one-shot disable would silently come back enabled.
     */
    public void tickMarketSyncGate() {
        if (marketSyncGate.pendingMarketId() == null) {
            return;
        }
        if (!isGuest() || !isActive()) {
            // Re-enable first: clearing zeroes pendingMarketId, and every path that would put the
            // options back (the per-frame re-assert, the snapshot release) is gated on the gate
            // still being armed. A bare clear() therefore leaves whatever the last frame disabled
            // greyed out in a still-open dialog, forever.
            releaseMarketSyncGate("session/role lost");
            marketSyncGate.clear();
            return;
        }
        try {
            long nowMillis = now();
            if (marketSyncGate.pollTimedOut(nowMillis)) {
                CoopLog.warn(CoopCampaignReplicator.class,
                        "Coop market sync gate timed out after " + CoopMarketSyncGate.TIMEOUT_MILLIS
                                + " ms with no MARKET_SNAPSHOT market=" + marketSyncGate.pendingMarketId()
                                + "; opening the trade screens against the local stock"
                                + (service.isConnected() ? "" : " (the link to the host is down)"));
                releaseMarketSyncGate("timeout");
                addDialogLine(CoopMarketSyncGate.timeoutLine(service.isConnected()));
                return;
            }
            if (!marketSyncGate.isBlocking(nowMillis)) {
                return;
            }
            OptionPanelAPI options = currentOptionPanel();
            if (options == null) {
                return;
            }
            boolean gated = setTradeOptionsEnabled(options, false);
            // Only speak when there was something to hold back. A dialog with no trade options (a
            // derelict, a colony info screen) is not being gated, so announcing a sync would be noise.
            if (gated && marketSyncGate.pollAnnounce(nowMillis)) {
                announceMarketSyncing();
            }
        } catch (RuntimeException | LinkageError ex) {
            // A gate that cannot reach the UI must fail open, not wedge the dialog. Failing open
            // means putting the options back, not just forgetting the gate: the disable above may
            // already have landed before the throw (announceMarketSyncing is the likely thrower),
            // and after clear() nothing re-enables them.
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply the coop market sync gate", ex);
            releaseMarketSyncGate("gate failure");
            marketSyncGate.clear();
        }
    }

    // ---- Archon track: two players at one station, one at the shop -----------------------------

    /** Whether the partner was at the shop of the station this player is docked at, last frame. */
    private boolean partnerAtShop;

    /**
     * Per frame (both roles), from the pump's interaction gate: is the partner at the shop counter of
     * the station this player is docked at? While they are, the dock dialog's trade, ship and refit
     * options are held greyed (re-asserted every frame, like the sync gate, because the rule engine
     * rebuilds the option panel on its own schedule). When they step away the options come back,
     * unless the sync gate is still waiting for a snapshot.
     */
    public void setPartnerAtShop(boolean atShop) {
        boolean was = partnerAtShop;
        partnerAtShop = atShop;
        if (!atShop && !was) {
            return;
        }
        try {
            OptionPanelAPI options = currentOptionPanel();
            if (options == null) {
                return;
            }
            if (atShop) {
                setTradeOptionsEnabled(options, false);
            } else if (was && !marketSyncGate.isBlocking(now())) {
                setTradeOptionsEnabled(options, true);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to hold the shop for the partner", ex);
        }
    }

    /**
     * Issue #86, per frame (both roles), from the pump: hold the comm directory's hire options
     * ({@link coop.interaction.CoopCommDirectoryHire#HIRE_OPTION_IDS}) greyed while this player does
     * not hold the station's hire desk, or put them back once it does. Re-asserted every frame while
     * held, like the shop, because the rule engine rebuilds the option panel on its own schedule.
     */
    public void setHireOptionsHeld(boolean held) {
        try {
            OptionPanelAPI options = currentOptionPanel();
            if (options == null) {
                return;
            }
            for (String id : coop.interaction.CoopCommDirectoryHire.HIRE_OPTION_IDS) {
                if (options.hasOption(id)) {
                    options.setEnabled(id, !held);
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to hold the comm directory's hire options", ex);
        }
    }

    /**
     * Issue #86, guest: report the hires made at the market whose dialog is open now, before the
     * pump lets go of the station's hire desk, so the host takes the person out of its pool before
     * either player can take the desk again. The same close-time diff as {@link #onPlayerClosedMarket};
     * a no-op with no market dialog open or no snapshot applied for it.
     */
    public void reportGuestHiresAtOpenMarket() {
        if (!isGuest() || !isActive() || replayGuard.isReplaying()) {
            return;
        }
        try {
            SectorAPI sector = Global.getSector();
            CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
            InteractionDialogAPI dialog = ui == null ? null : ui.getCurrentInteractionDialog();
            SectorEntityToken target = dialog == null ? null : dialog.getInteractionTarget();
            MarketAPI market = target == null ? null : target.getMarket();
            if (market != null && appliedHireables.containsKey(market.getId())) {
                reportHiresOnClose(market);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to report hires on leaving the hire desk", ex);
        }
    }

    /** Re-enable whatever the gate disabled. Total: a missing dialog just means nothing to restore. */
    private void releaseMarketSyncGate(String reason) {
        if (partnerAtShop) {
            // The partner is at this station's shop: the options stay greyed for that reason, and
            // setPartnerAtShop puts them back when the partner steps away.
            return;
        }
        try {
            OptionPanelAPI options = currentOptionPanel();
            if (options != null) {
                setTradeOptionsEnabled(options, true);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class,
                    "Failed to re-enable market trade options (" + reason + ")", ex);
        }
    }

    /** @return true when at least one trade option was present, i.e. the gate is actually holding. */
    private static boolean setTradeOptionsEnabled(OptionPanelAPI options, boolean enabled) {
        boolean any = false;
        for (String id : CoopMarketSyncGate.TRADE_OPTION_IDS) {
            if (options.hasOption(id)) {
                options.setEnabled(id, enabled);
                any = true;
            }
        }
        return any;
    }

    private static OptionPanelAPI currentOptionPanel() {
        SectorAPI sector = Global.getSector();
        CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
        InteractionDialogAPI dialog = ui == null ? null : ui.getCurrentInteractionDialog();
        return dialog == null ? null : dialog.getOptionPanel();
    }

    /** One line in the open dialog's text panel; a null line or no dialog does nothing. */
    private static void addDialogLine(String line) {
        if (line == null) {
            return;
        }
        try {
            SectorAPI sector = Global.getSector();
            CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
            InteractionDialogAPI dialog = ui == null ? null : ui.getCurrentInteractionDialog();
            TextPanelAPI text = dialog == null ? null : dialog.getTextPanel();
            if (text != null) {
                text.addPara(line);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop could not add a line to the dock dialog", ex);
        }
    }

    private void announceMarketSyncing() {
        SectorAPI sector = Global.getSector();
        CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
        InteractionDialogAPI dialog = ui == null ? null : ui.getCurrentInteractionDialog();
        TextPanelAPI text = dialog == null ? null : dialog.getTextPanel();
        if (text != null) {
            text.addPara(CoopMarketSyncGate.SYNCING_TEXT);
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop market sync gate holding trade options"
                + " market=" + marketSyncGate.pendingMarketId());
    }

    /**
     * Does this market have any submarket the snapshot replaces? Total; false on any failure.
     *
     * <p>Presence, not unlock state: the guest arms its sync gate off this, and whether the host
     * will actually ship a storage snapshot is the host's call (see {@link #snapshotTargets}). The
     * degenerate market — storage present, locked, and no shop at all — resolves by the gate's own
     * timeout, the same way a procgen derelict already does.
     */
    private static boolean hasSharedSubmarket(MarketAPI market) {
        try {
            if (market == null) {
                return false;
            }
            for (String specId : SHARED_SUBMARKETS) {
                if (market.hasSubmarket(specId)) {
                    return true;
                }
            }
            return false;
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /**
     * A market with no cross-client identity: hidden-base markets (pirate/Luddic path) are minted on
     * whichever client built the base, so the two never share an id. Total; treated as "not hidden"
     * on any failure, which just restores the old behaviour for that market.
     */
    private static boolean isHiddenMarket(MarketAPI market) {
        try {
            return market != null && market.isHidden();
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /** Host: a player opened a market; capture the canonical stock of every shared submarket. */
    private void handleMarketOpen(CoopMessages.Message message) {
        if (!isHost() || !isActive()) {
            return;
        }
        String marketId = marketIds.toLocal(CoopMessages.requiredPayloadString(message, "marketId"));
        String requestedSubmarketId = CoopMessages.requiredPayloadString(message, "submarketId");
        MarketAPI market = findMarket(marketId);
        if (market == null) {
            // Some guest-only procgen entities have no matching market anywhere on the host.
            // Entity-attached markets (including abandoned stations) were also checked by
            // findMarket; absence from the economy alone does not make a locker guest-local.
            // There is nothing canonical to snapshot for a genuinely missing market, so the
            // guest's own local one stands. Debug level so a routine exploration run does not spam
            // warnings.
            CoopLog.debug(CoopCampaignReplicator.class,
                    "Coop MARKET_OPEN skipped: no host-side market for id=" + marketId
                            + " (uncolonized/procgen entity; the guest keeps its local one)");
            return;
        }
        // Phase 20.5: a snapshot answers the player who opened the market. With one guest this is the
        // same wire bytes as a broadcast; with more, a market opened in one corner of the sector has
        // no business landing in everyone else's economy view.
        broadcastMarketSnapshot(market, message.senderId(), requestedSubmarketId);
    }

    /** Host: snapshot every shared submarket at this market and send them (host-local open). */
    private void broadcastMarketSnapshot(MarketAPI market) {
        broadcastMarketSnapshot(market, null, CoopMessages.SUBMARKET_ALL);
    }

    /**
     * Host: one {@code MARKET_SNAPSHOT} per shared submarket present at this market (Phase 32).
     *
     * <p>Every snapshot of the batch carries the same {@code submarketCount}, which is how the
     * guest's {@link CoopMarketSyncGate} knows the market as a whole is canonical: releasing the
     * trade options after the first would let the player into a screen whose black market or
     * storage locker is still their own engine's roll.
     *
     * @param toSenderId          the peer that asked, or null to broadcast (a host-local market open).
     * @param requestedSubmarketId {@link CoopMessages#SUBMARKET_ALL} for every shared submarket (what
     *                             a dock asks for), or one spec id to re-snapshot only that shop.
     */
    private void broadcastMarketSnapshot(MarketAPI market, String toSenderId, String requestedSubmarketId) {
        List<String> targets = snapshotTargets(market);
        if (!CoopMessages.SUBMARKET_ALL.equals(requestedSubmarketId)) {
            // A targeted request: honour it only if that shop is one this market actually shares.
            // Answering a request for local_resources (or a typo) with the open market's stock is the
            // class of silent substitution the allowlist exists to prevent.
            targets = targets.contains(requestedSubmarketId) ? List.of(requestedSubmarketId) : List.of();
            if (targets.isEmpty()) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop MARKET_OPEN asked for submarket="
                        + requestedSubmarketId + " at market=" + market.getId()
                        + ", which is not a shared submarket here; nothing sent");
                return;
            }
        }
        if (targets.isEmpty()) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop MARKET_OPEN: market=" + market.getId()
                    + " has no shared submarket to snapshot (storage is only shared once unlocked)");
            return;
        }
        int count = targets.size();
        for (String specId : targets) {
            // The host is canonical, so a shop must be *stocked* before it is canonical: a market the
            // host has never docked at has never had its stock generated, and snapshotting it would
            // hand the guest an empty shelf. See ensureSubmarketStocked (storage never rolls).
            ensureSubmarketStocked(market, specId);
            List<CoopMarketSync.StockItem> items = captureSubmarketStock(market, specId);
            if (Submarkets.SUBMARKET_OPEN.equals(specId)) {
                // The hireable pool is a property of the market, not of a submarket cargo, so it
                // rides exactly one snapshot of the batch rather than being replicated four times.
                items.addAll(captureHireablePool(market));
            }
            marketSync.applySnapshot(market.getId(), specId, items);
            String encoded = CoopMarketSync.encodeStock(items);
            if (!snapshotFitsAFrame(market, specId, items.size(), encoded)) {
                continue;
            }
            sendTo(toSenderId, CoopMessages.marketSnapshot(session.sessionId(), service.nextSeq(), now(),
                    market.getId(), specId, count, encoded));
            CoopLog.info(CoopCampaignReplicator.class, "Coop MARKET_SNAPSHOT market=" + market.getId()
                    + " submarket=" + specId + " of " + count
                    + " items=" + items.size() + " " + kindBreakdown(items));
        }
    }

    /**
     * Soft threshold at which an outbound {@code MARKET_SNAPSHOT} is loud about its size. Mirrors
     * {@code CoopNetService.WARN_FRAME_BYTES}; the transport warns once per message <em>type</em>,
     * which for a per-market snapshot is one warning for the whole session.
     */
    static final int SNAPSHOT_WARN_BYTES = 256 * 1024;

    /**
     * Hard cap, mirroring {@code CoopNetService.MAX_FRAME_BYTES}. Mirrored rather than referenced
     * because both transport constants are package-private to {@code coop.net} and this class must
     * not widen them; if that cap is ever changed, change this one with it. Past this the transport
     * drops the frame with a
     * WARN and continues, and nothing above it learns the snapshot never went — the guest's gate
     * then times out, its locker keeps whatever it had, and the two engines diverge silently.
     *
     * <p><b>No chunking (accepted limitation).</b> Splitting a submarket's listings across frames is
     * a protocol change; this build refuses the send instead and tells the host's player, so the
     * divergence is visible rather than silent. A locker that big is unreachable in ordinary play:
     * a fully specified capital hull encodes to a few KB, so the cap is thousands of hulls.
     */
    static final int SNAPSHOT_MAX_BYTES = 1024 * 1024;

    /**
     * Host: is this snapshot small enough to put on the wire? Warns near the transport's soft
     * threshold; refuses, logs at ERROR and posts a feed line past its hard cap (Phase 32, P2-8).
     */
    private boolean snapshotFitsAFrame(MarketAPI market, String specId, int itemCount, String encoded) {
        int bytes = encoded == null ? 0 : encoded.getBytes(StandardCharsets.UTF_8).length;
        if (bytes < SNAPSHOT_WARN_BYTES) {
            return true;
        }
        String marketId = market == null ? "?" : market.getId();
        if (bytes < SNAPSHOT_MAX_BYTES) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop MARKET_SNAPSHOT is large: market="
                    + marketId + " submarket=" + specId + " items=" + itemCount + " bytes=" + bytes
                    + " (soft threshold " + SNAPSHOT_WARN_BYTES + ", hard cap " + SNAPSHOT_MAX_BYTES
                    + "); there is no chunking, so past the cap it will not be sent at all");
            return true;
        }
        CoopLog.error(CoopCampaignReplicator.class, "Coop MARKET_SNAPSHOT refused: market="
                + marketId + " submarket=" + specId + " items=" + itemCount + " encodes to " + bytes
                + " bytes, past the " + SNAPSHOT_MAX_BYTES + " byte frame cap. It is not sent, so"
                + " the partner's copy of this inventory stays their own until it shrinks.");
        // CoopColors rather than Misc: Misc's static initializer reads a dozen values out of
        // Global.getSettings(), so the first touch of that class outside a live game leaves it
        // permanently unusable for the rest of the JVM. Nothing on a snapshot path is worth that.
        CoopFeed.post("Coop: " + specId + " at " + marketDisplayName(market)
                + " is too large to share (" + (bytes / 1024) + " KB)",
                coop.ui.CoopColors.negativeHighlight());
        return false;
    }

    /** The market's display name for a player-facing line, falling back to its id. Total. */
    private static String marketDisplayName(MarketAPI market) {
        try {
            if (market == null) {
                return "an unknown market";
            }
            String name = market.getName();
            return name == null || name.isBlank() ? market.getId() : name;
        } catch (RuntimeException | LinkageError ex) {
            return "an unknown market";
        }
    }

    private String kindBreakdown(List<CoopMarketSync.StockItem> items) {
        Map<CoopMarketSync.ItemKind, Integer> byKind = new LinkedHashMap<>();
        for (CoopMarketSync.StockItem item : items) {
            byKind.merge(item.kind(), 1, Integer::sum);
        }
        return byKind.toString();
    }

    /**
     * Broadcast a captured mission/bar pool (host), along with the {@code BarEventManager} seed the
     * guest needs to shuffle it into the same shown subset ({@code 0} = not carrying one).
     */
    public void broadcastMissionPool(String marketId, List<CoopMissionBoardSync.Entry> entries, long barSeed) {
        if (!isHost() || !isActive()) {
            return;
        }
        missionBoard.applySnapshot(entries);
        send(CoopMessages.missionPoolSnapshot(session.sessionId(), service.nextSeq(), now(),
                marketId, CoopMissionBoardSync.encodePool(entries), barSeed));
    }

    /**
     * Forgets that the bar pool was already broadcast, so {@link #tickBarPool()} sends it again on
     * its next poll even though nothing about the pool changed (net-fix-7).
     *
     * <p>Called when the transport's outbound queue cap discarded a {@code MISSION_POOL_SNAPSHOT}.
     * The cap treats snapshots as safe to drop because a newer one follows, which is exactly what
     * {@link CoopBarPoolCapture#markChanged} guarantees will <em>not</em> happen: the signature is
     * unchanged, so the watcher sends nothing and the guest keeps rendering a bar the host no longer
     * has. The poll timer is cleared too, so the resend is one frame away rather than one poll
     * interval.
     */
    public void forceResendMissionPool() {
        barPoolCapture.reset();
        lastBarPoolPollMillis = 0L;
    }

    /**
     * Pulls the next player-reputation snapshot forward to the next tick (net-fix-7), for the same
     * reason as {@link #forceResendMissionPool()}. This one is on a timer rather than a content hash,
     * so it heals on its own — but {@code PLAYER_REP_SYNC_INTERVAL_MILLIS} of guest-side standings
     * drift is long enough to be visible in a dialog, and clearing a timestamp costs nothing.
     */
    public void forceResendPlayerRepSnapshot() {
        lastPlayerRepSyncMillis = 0L;
    }

    /**
     * Phase 12c host bar-pool watcher: poll the global portside pool, and on any membership, seed,
     * pin or <em>order</em> change push the whole ordered list to the guest.
     *
     * <p>Push, not request/response. The pool is sector-global rather than per-market, so there is
     * nothing to fetch on market open, and a player who clicks the bar option the same frame they
     * dock would beat a round trip anyway. The poll is cheap: a walk of a list that holds a handful of
     * events, reading one field each.
     */
    public void tickBarPool() {
        if (!isHost() || !isActive()) {
            return;
        }
        long nowMillis = now();
        if (nowMillis - lastBarPoolPollMillis < BAR_POOL_POLL_INTERVAL_MILLIS) {
            return;
        }
        lastBarPoolPollMillis = nowMillis;
        List<CoopMissionBoardSync.Entry> entries = barPoolCapture.capture();
        // Null means "could not read the pool", which is not the same as "the pool is empty" — an
        // empty snapshot tells the guest to clear its bar, so it must only ever be a real reading.
        if (entries == null) {
            return;
        }
        // The manager seed rides with the pool: it is what BarCMD shuffles the pool with, so sending
        // one without the other still shows the two players different bars. It is part of the change
        // test for the same reason — vanilla re-rolls it on a timer of its own, and a re-roll over an
        // unchanged pool is still a divergence.
        Long barSeed = CoopBarSync.hostSeed();
        long seedValue = barSeed == null ? 0L : barSeed;
        if (!barPoolCapture.markChanged(entries, seedValue)) {
            return;
        }
        broadcastMissionPool(BAR_POOL_MARKET_ID, entries, seedValue);
        CoopLog.info(CoopCampaignReplicator.class, "Coop MISSION_POOL_SNAPSHOT bar offers="
                + entries.size() + " barSeed=" + (barSeed == null ? "unreadable" : barSeed));
    }

    private void applyMissionPool(CoopMessages.Message message) {
        if (!isGuest()) {
            return;
        }
        CoopMessages.Payload payload = CoopMessages.payload(message);
        List<CoopMissionBoardSync.Entry> entries = CoopMissionBoardSync.decodePool(
                payload.requiredString("pool"));
        missionBoard.applySnapshot(entries);
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied MISSION_POOL_SNAPSHOT entries=" + entries.size());
        long barSeed = payload.requiredLong("barSeed");
        if (barSeed != 0L) {
            CoopBarSync.applySeed(barSeed);
        }
        // Bar offers are the one pool source that has a live engine counterpart to rebuild; contact
        // and bounty entries stay per-player by design and are model-only here. visibleEntriesFor
        // plus the injector's own claimed-entry filter keep a claimed offer out of the rebuilt pool,
        // but only because something now raises those claims: until 2026-09-04 nothing ever sent a
        // MISSION_CLAIM_REQUEST, claimsByMissionId stayed empty for the whole session, and this
        // filter was a no-op that let both players accept the same offer. The arbitration lives in
        // the host's arbitrate(); the trigger that feeds it is tickBarAcceptance().
        String playerId = session.localPlayerId();
        List<CoopMissionBoardSync.Entry> offers = playerId == null || playerId.trim().isEmpty()
                ? missionBoard.pool()
                : missionBoard.visibleEntriesFor(playerId);
        // Drain any pending local acceptance before the rebuild, then re-baseline after it: the
        // rebuild removes and re-adds pool events wholesale, and every one of those removals would
        // otherwise read as the player having accepted it.
        tickBarAcceptance();
        barPoolInjector.apply(offers);
        barAcceptanceWatcher.resync();
    }

    /**
     * Phase 12 first-come trigger: raise a claim for every bar offer the local player just accepted.
     *
     * <p>Cheap enough to run every frame — {@link CoopBarAcceptanceWatcher} compares id sets and only
     * touches the engine for an id that actually vanished. Runs on both roles: the host arbitrates
     * its own acceptance locally, the guest asks.
     */
    public void tickBarAcceptance() {
        if (!isActive()) {
            return;
        }
        List<String> accepted = barAcceptanceWatcher.poll();
        for (String missionId : accepted) {
            if (isHost()) {
                if (hostClaimMissionLocally(missionId)) {
                    CoopLog.info(CoopCampaignReplicator.class,
                            "Coop mission claimed locally id=" + missionId);
                } else {
                    // The guest's request reached arbitrate() first. Rare (the host arbitrates its
                    // own acceptance in-process) but possible across a WAN round trip.
                    rollbackMissionAcceptance(missionId, "host lost the race to " + partnerName());
                }
            } else if (isGuest()) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop mission claim requested id=" + missionId);
                guestRequestMissionClaim(missionId);
            }
        }
    }

    private void hostHandleMissionClaim(CoopMessages.Message message) {
        if (!isHost() || !isActive()) {
            return;
        }
        CoopMessages.Payload payload = CoopMessages.payload(message);
        String missionId = payload.requiredString("missionId");
        String playerId = payload.requiredString("playerId");
        // Read before arbitrating: arbitrate() re-accepts the SAME player's repeat claim (it is
        // idempotent by design, so a resent request still gets an accept back), which means
        // accepted() alone is not a dedup. An unheld mission is.
        boolean freshClaim = missionBoard.claimHolder(missionId) == null;
        CoopMissionBoardSync.ClaimResult result = missionBoard.arbitrate(missionId, playerId);
        if (result.accepted()) {
            sendTo(message.senderId(), CoopMessages.missionClaimAccept(session.sessionId(),
                    service.nextSeq(), now(), missionId, playerId, result.hostSeq()));
            CoopLog.info(CoopCampaignReplicator.class, "Coop mission claim accepted missionId=" + missionId
                    + " playerId=" + playerId + " hostSeq=" + result.hostSeq());
            if (freshClaim && !playerId.equals(session.localPlayerId())) {
                // The offer is taken, so it must leave the host's own bar too. Filtering the guest's
                // snapshot is not enough: the host's engine pool is where the offers actually live,
                // and leaving it there let the host walk into the same bar and accept it a second
                // time. notifyWasInteractedWith is exactly the vanilla consume - it drops the event
                // from the pool and from active, and puts the creator on its accepted timeout.
                consumeLocalBarOffer(missionId);
            }
            if (freshClaim) {
                tally(sink -> sink.onMissionClaimed(playerId));
            }
        } else {
            sendTo(message.senderId(), CoopMessages.missionClaimReject(session.sessionId(),
                    service.nextSeq(), now(), missionId, result.rejectReason()));
            CoopLog.info(CoopCampaignReplicator.class, "Coop mission claim rejected missionId=" + missionId
                    + " requester=" + playerId + " " + result.rejectReason());
        }
    }

    /** Host-local mission acceptance: arbitrate then broadcast the accept to the guest. */
    public boolean hostClaimMissionLocally(String missionId) {
        if (!isHost() || !isActive()) {
            return false;
        }
        boolean freshClaim = missionBoard.claimHolder(missionId) == null;
        CoopMissionBoardSync.ClaimResult result = missionBoard.arbitrate(missionId, session.localPlayerId());
        if (result.accepted()) {
            send(CoopMessages.missionClaimAccept(session.sessionId(), service.nextSeq(), now(),
                    missionId, session.localPlayerId(), result.hostSeq()));
            barAcceptanceWatcher.dropRollbackHandle(missionId);
            // Same unheld-mission dedup as the remote path above: one tally per missionId, ever.
            if (freshClaim) {
                tally(sink -> sink.onMissionClaimed(session.localPlayerId()));
            }
        }
        return result.accepted();
    }

    /** Guest-local mission acceptance: request the claim from the host. */
    public void guestRequestMissionClaim(String missionId) {
        if (!isGuest() || !isActive()) {
            return;
        }
        send(CoopMessages.missionClaimRequest(session.sessionId(), service.nextSeq(), now(),
                missionId, session.localPlayerId()));
    }

    private void guestApplyMissionAccept(CoopMessages.Message message) {
        if (!isGuest()) {
            return;
        }
        CoopMessages.Payload payload = CoopMessages.payload(message);
        CoopMissionClaim claim = new CoopMissionClaim(
                payload.requiredString("missionId"),
                payload.requiredString("playerId"),
                payload.requiredLong("hostSeq"));
        missionBoard.applyAccepted(claim);
        barAcceptanceWatcher.dropRollbackHandle(claim.missionId());
        if (!claim.acceptedByPlayerId().equals(session.localPlayerId())) {
            // The host took it. Filtering the next snapshot is not enough on its own: the offer is
            // sitting in this client's live pool right now, and the guest could walk into the bar and
            // accept it before the host's pool even changes.
            consumeLocalBarOffer(claim.missionId());
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop mission claim accepted id="
                + claim.missionId() + " playerId=" + claim.acceptedByPlayerId());
    }

    private void guestApplyMissionReject(CoopMessages.Message message) {
        if (!isGuest()) {
            return;
        }
        CoopMessages.Payload payload = CoopMessages.payload(message);
        String missionId = payload.requiredString("missionId");
        String reason = payload.requiredString("reason");
        CoopLog.warn(CoopCampaignReplicator.class, "Coop mission claim rejected id=" + missionId
                + " " + reason);
        rollbackMissionAcceptance(missionId, reason);
    }

    /**
     * Undo a locally accepted bar mission the host refused the claim for, and tell the player why.
     *
     * <p><b>Best effort, and the gap is real.</b> A {@code HubMissionBarEventWrapper} keeps the
     * {@code HubMission} it built, and that object is reachable through the event reference
     * {@link CoopBarAcceptanceWatcher} retained when it detected the acceptance - {@code BarCMD}
     * cannot have aborted it in the meantime, because {@code abortMissions} only walks events still
     * in the pool and an accepted one has left it. So the intel entry, the sector script and the
     * mission's own {@code Abortable} changes can all be undone through public API. What cannot:
     * anything {@code BaseHubMission.accept} handed over before the intel was added -
     * {@code cargoOnAccept} stacks are in the player's hold and stay there. Non-mission offers (the
     * historian, commodity and planetary-shield events) have no handle to undo at all; those are
     * already-consummated transactions, so the player keeps the goods and only gets the message.
     *
     * <p>The message is posted either way. A silent rollback failure would leave a player holding a
     * mission their partner also holds, with no idea why the two diverged.
     */
    private void rollbackMissionAcceptance(String missionId, String reason) {
        CoopLog.warn(CoopCampaignReplicator.class, "Coop mission rollback id=" + missionId
                + " reason=" + reason);
        PortsideBarEvent handle = barAcceptanceWatcher.rollbackHandle(missionId);
        barAcceptanceWatcher.dropRollbackHandle(missionId);
        boolean undone = false;
        try {
            if (handle instanceof HubMissionBarEventWrapper wrapper) {
                undone = undoAcceptedMission(wrapper.getMission());
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class,
                    "Coop mission rollback id=" + missionId + " threw while undoing the mission", ex);
        }
        if (!undone) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop mission rollback id=" + missionId
                    + " could not be undone (no live mission handle); the local player keeps whatever"
                    + " the offer already gave them");
        }
        CoopFeed.post(partnerName() + " already took that offer.",
                coop.ui.CoopColors.negativeHighlight());
    }

    /** Removes an accepted mission's intel, script and setup changes. True when it was undone. */
    private boolean undoAcceptedMission(HubMission mission) {
        if (mission == null) {
            return false;
        }
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            return false;
        }
        replayGuard.begin();
        try {
            mission.abort();
            if (mission instanceof IntelInfoPlugin intel && sector.getIntelManager() != null) {
                sector.getIntelManager().removeIntel(intel);
            }
            if (mission instanceof EveryFrameScript script) {
                sector.removeScript(script);
            }
            return true;
        } finally {
            replayGuard.end();
        }
    }

    /**
     * Consume one bar offer out of this client's own portside pool, the way vanilla does when it is
     * accepted. Used when the <em>other</em> player won the claim, so the offer cannot be taken twice.
     */
    private void consumeLocalBarOffer(String missionId) {
        if (missionId == null || missionId.trim().isEmpty()) {
            return;
        }
        String id = missionId.trim();
        try {
            PortsideBarData data = PortsideBarData.getInstance();
            if (data == null || data.getEvents() == null) {
                return;
            }
            for (PortsideBarEvent event : new ArrayList<>(data.getEvents())) {
                if (event == null || !id.equals(event.getBarEventId())) {
                    continue;
                }
                BarEventManager manager = BarEventManager.getInstance();
                if (manager != null) {
                    manager.notifyWasInteractedWith(event);
                } else {
                    data.removeEvent(event);
                }
                // Our own removal, so it must not come back as "the local player accepted it".
                barAcceptanceWatcher.forget(id);
                CoopLog.info(CoopCampaignReplicator.class,
                        "Coop consumed local bar offer id=" + id + " (claimed by the other player)");
                return;
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class,
                    "Coop could not consume local bar offer id=" + id, ex);
        }
    }

    /** The partner's display name for player-facing text, with a neutral fallback. */
    private String partnerName() {
        String name = session.remoteName();
        return name == null || name.trim().isEmpty() ? "Your partner" : name.trim();
    }

    // ---- Market contents + transactions -------------------------------------------------------
    //
    // Two ids run through every message in this section, and they are translated in exactly one
    // place each. Getting either direction wrong loses a ship, so both rules are stated here.
    //
    // 1. MARKET ID (CoopMarketIds, Phase 32 addition A). toWire on the way out (sendMarketTxn, the
    //    MARKET_OPEN send), toLocal on the way in (handleMarketOpen, hostApplyMarketTxn,
    //    applyMarketSnapshot). Identity for every market whose id agrees across the two engines,
    //    which is all of them except a mirrored pirate / Luddic-Path base.
    //
    // 2. FLEET-MEMBER ID (CoopMemberIds, Phase 32). A hull listed in a shared inventory travels
    //    under c_<originPlayerId>_<originMemberId>, never under a raw genUID. Vanilla mints member
    //    ids from a per-sector counter that both engines draw from, so a raw id stamped into the
    //    other engine's object graph is an id that engine will itself mint later -- a scheduled
    //    collision in the one place where a collision means "withdraw ship A, get ship B".
    //      - capture (captureSubmarketStock, reportShipDeltas) stamps wireId(localPlayerId, id)
    //        into both the StockItem.itemId and the CoopShipDetail.memberId, and the stamp is
    //        idempotent so a hull round-tripping guest -> host -> guest keeps one stable name;
    //      - a rebuilt member on the receiving engine is setId()'d to that wire id, which cannot
    //        collide with a genUID (the c_ prefix is not hex);
    //      - the originating engine's real ship keeps its own local id, so every match against a
    //        local roster -- withdrawal by id, the storage reconcile, the duplicate-add guard --
    //        goes through CoopMemberIds.matchesLocal rather than String.equals.

    @Override
    public void onPlayerMarketTransaction(PlayerMarketTransaction transaction) {
        // Issue #110: an engine callback. The vanilla trade has already happened on this game; a
        // failure here costs its report to the partner (and the stats line), never the game.
        CoopGuard.run(CoopCampaignReplicator.class, "market transaction report",
                () -> onPlayerMarketTransactionUnguarded(transaction));
    }

    private void onPlayerMarketTransactionUnguarded(PlayerMarketTransaction transaction) {
        if (replayGuard.isReplaying() || !isActive() || transaction == null
                || transaction.getMarket() == null) {
            return;
        }
        noteWalletTrade(transaction); // #85: either role; the treasury's next tick takes the label
        // The host's engine market is canonical and was already mutated by its own vanilla
        // transaction, so the host needs no coop action here. The guest reports each commodity delta;
        // the host applies it to its canonical market. Since both sides started identical at open and
        // apply the same delta, displayed quantities stay consistent without any live re-sync.
        String submarketId = submarketSpecId(transaction);
        if (!isGuest()) {
            // Phase 21 stats, host only: this is the host's own trade, and it is the only place the
            // credit value of one is available at all (the wire's MARKET_TXN carries per-item
            // deltas, not prices). Dedup guarantee: vanilla fires onPlayerMarketTransaction exactly
            // once per confirmed transaction, and the replay guard above has already excluded the
            // re-drive of a remote one.
            //
            // Storage is not a trade: parking your own cargo in a locker and taking it back out fires
            // this callback too, and tallying it would put a market you never traded at into the
            // "markets traded with" set. Every other submarket (open, black, military, local
            // resources) is a real trade and still counts.
            try {
                reportHostTradeImpact(transaction, submarketId); // fork issue #11
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Failed to report the host's trade impact", ex);
            }
            if (Submarkets.SUBMARKET_STORAGE.equals(submarketId)) {
                return;
            }
            String hostMarketId = transaction.getMarket().getId();
            long credits = (long) transaction.getCreditValue();
            tally(sink -> sink.onTrade(session.localPlayerId(), hostMarketId, credits));
            return;
        }
        String marketId = transaction.getMarket().getId();
        // Guest capture is fenced to the submarkets the host is canonical for (Phase 32's allowlist,
        // see {@link #submarketCargo(MarketAPI, String)}). The spec id is stamped on the wire, so the
        // host applies each line to the shop or locker it actually happened in -- before that stamp
        // existed the host applied everything to its open market, which is why a storage withdrawal
        // used to delete open-market stock and a deposit to invent some.
        if (submarketId == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop market transaction at market="
                    + marketId + " has no submarket; nothing reported, because there is no way to"
                    + " tell which of the host's inventories it belongs to");
            return;
        }
        if (!isSharedSubmarket(submarketId)) {
            // local_resources is a derived view of colony production, not a stocked inventory, and an
            // unknown submarket is one this build has never reasoned about. Info, not warn: this is a
            // routine and correct drop, not an anomaly.
            CoopLog.info(CoopCampaignReplicator.class, "Coop market transaction at market="
                    + marketId + " submarket=" + submarketId + " not reported; only "
                    + SHARED_SUBMARKETS + " are host-synced");
            return;
        }
        try {
            // Bought: item leaves the market (+qty removed from stock). Sold: it returns (-qty).
            // Storage reads the same two directions: taking a ship out of the locker is "bought"
            // (by member id), leaving one there is "sold" (with its full CoopShipDetail).
            reportCargoDeltas(marketId, submarketId, transaction.getBought(), +1);
            reportCargoDeltas(marketId, submarketId, transaction.getSold(), -1);
            reportShipDeltas(marketId, submarketId, transaction.getShipsBought(), +1);
            reportShipDeltas(marketId, submarketId, transaction.getShipsSold(), -1);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to report market transaction", ex);
        }
    }

    /**
     * The spec id of the shop a transaction happened in, or {@code null} when there is none or it
     * cannot be read. Total: a broken or half-built transaction must not throw out of the vanilla
     * callback, and a {@code null} here is handled by every caller as "unknown shop".
     */
    private static String submarketSpecId(PlayerMarketTransaction transaction) {
        try {
            SubmarketAPI submarket = transaction == null ? null : transaction.getSubmarket();
            return submarket == null ? null : submarket.getSpecId();
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    /** Report commodity/weapon/fighter deltas from one side of a transaction (sign +1 bought, -1 sold). */
    private void reportCargoDeltas(String marketId, String submarketId, CargoAPI cargo, int sign) {
        if (cargo == null) {
            return;
        }
        for (CargoStackAPI stack : cargo.getStacksCopy()) {
            StackRef ref = classify(stack);
            if (ref == null) {
                continue;
            }
            int qty = Math.round(stack.getSize()) * sign;
            if (qty != 0) {
                sendMarketTxn(marketId, submarketId, ref.kind(), ref.id(), qty);
            }
        }
    }

    /**
     * Report ship deltas, one line per hull, keyed by the fleet member's id.
     *
     * <p>Member id, not variant id: a listing is a specific hull with its own D-mods and CR (see
     * {@link CoopShipDetail}), and the ids match across clients because the guest reconstructs each
     * listing with {@code setId} from the host's snapshot. So a <b>bought</b> ship is stripped from
     * the host's shelf by id, and a ship <b>sold back</b> carries its full detail blob so the host
     * shelves the battered hull the player actually handed over rather than a pristine reroll.
     *
     * <p>Storage uses the identical two directions and needs the detail for the same reason, only
     * more so: the hull the partner deposits is the only copy there is.
     */
    private void reportShipDeltas(String marketId, String submarketId,
                                  List<PlayerMarketTransaction.ShipSaleInfo> ships, int sign) {
        if (ships == null) {
            return;
        }
        for (PlayerMarketTransaction.ShipSaleInfo info : ships) {
            CoopShipDetail detail = stampWireMemberId(
                    captureShipDetail(info == null ? null : info.getMember()));
            if (detail == null) {
                continue;
            }
            sendMarketTxn(marketId, submarketId, CoopMarketSync.ItemKind.SHIP, detail.memberId(), sign,
                    sign < 0 ? detail.encode() : "");
        }
    }

    /**
     * Re-stamps a freshly captured detail with its origin-namespaced wire id ({@link CoopMemberIds}).
     *
     * <p>The one place a hull's name crosses from "this engine's object graph" to "the wire", and it
     * is deliberately not folded into {@code captureShipDetail}: that method is static and shared
     * with the module recursion, which has no member id and no session to namespace one with.
     * Idempotent, so re-capturing a member this engine rebuilt from a snapshot does not stack a
     * second prefix on it.
     */
    private CoopShipDetail stampWireMemberId(CoopShipDetail detail) {
        if (detail == null) {
            return null;
        }
        String wireId = CoopMemberIds.wireId(session.localPlayerId(), detail.memberId());
        return wireId.equals(detail.memberId()) ? detail : detail.withMemberId(wireId);
    }

    private void sendMarketTxn(String marketId, String submarketId, CoopMarketSync.ItemKind kind,
                               String itemId, int qty) {
        sendMarketTxn(marketId, submarketId, kind, itemId, qty, "");
    }

    /**
     * The one place a {@code MARKET_TXN} is put on the wire, and therefore the one place the local
     * market id is translated to the host's (Phase 32 addition A). Every caller passes the id its own
     * engine knows the market by; identity for everything but a mirrored hidden base.
     */
    private void sendMarketTxn(String marketId, String submarketId, CoopMarketSync.ItemKind kind,
                               String itemId, int qty, String detail) {
        if (holdUntilBasePaired(marketId)) {
            holdMarketTxn(new HeldMarketTxn(marketId, submarketId, kind, itemId, qty, detail));
            return;
        }
        String wireMarketId = marketIds.toWire(marketId);
        send(CoopMessages.marketTxn(session.sessionId(), service.nextSeq(), now(),
                wireMarketId, submarketId, kind.name(), itemId, qty, 0f, session.localPlayerId(), detail));
        CoopLog.info(CoopCampaignReplicator.class, "Coop MARKET_TXN sent market=" + wireMarketId
                + localSuffix(marketId, wireMarketId)
                + " submarket=" + submarketId + " " + kind + ":" + itemId + " qty=" + qty);
    }

    /**
     * Whether traffic naming this local market must wait for {@code CoopBaseAuthority} to pair the
     * base it belongs to (red-team P0-2).
     *
     * <p>The same predicate the market sync gate arms on: a hidden market this guest holds no
     * mapping for. Its id is a local {@code Misc.genUID()} draw and the host's economy resolves
     * nothing by it, so anything sent under it is refused on arrival. False on the host, where the
     * table is empty and every id is already the wire id.
     */
    private boolean holdUntilBasePaired(String localMarketId) {
        if (!isGuest() || localMarketId == null || marketIds.isMappedLocal(localMarketId)) {
            return false;
        }
        return isHiddenMarket(localMarket(localMarketId));
    }

    /** This engine's market with this exact local id, without any translation. */
    private static MarketAPI localMarket(String localMarketId) {
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null || sector.getEconomy() == null || localMarketId == null) {
                return null;
            }
            return sector.getEconomy().getMarket(localMarketId);
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    private void holdMarketTxn(HeldMarketTxn held) {
        if (heldMarketTxns.size() >= MAX_HELD_MARKET_TXNS) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop MARKET_TXN DROPPED: the hold queue for"
                    + " unpaired hidden bases is full (" + MAX_HELD_MARKET_TXNS + "); the partner"
                    + " will not see " + held);
            return;
        }
        heldMarketTxns.add(held);
        CoopLog.info(CoopCampaignReplicator.class, "Coop MARKET_TXN held until the base is paired: "
                + held + " (held=" + heldMarketTxns.size() + ")");
    }

    /**
     * Sends every held transaction for a base that has just been paired. Called from the market-id
     * mapping hook, so the delay is one {@code BASE_SET} rather than the reconcile interval.
     *
     * @param localMarketId         the id the base now answers to here
     * @param previousLocalMarketId the id it answered to before a rebuild, or null; transactions
     *                              parked under it belong to the same base and are re-stamped
     */
    private void flushHeldMarketTxns(String localMarketId, String previousLocalMarketId) {
        if (heldMarketTxns.isEmpty() || localMarketId == null) {
            return;
        }
        List<HeldMarketTxn> ready = new ArrayList<>();
        for (Iterator<HeldMarketTxn> it = heldMarketTxns.iterator(); it.hasNext(); ) {
            HeldMarketTxn held = it.next();
            if (localMarketId.equals(held.marketId())
                    || (previousLocalMarketId != null && previousLocalMarketId.equals(held.marketId()))) {
                it.remove();
                ready.add(held);
            }
        }
        if (ready.isEmpty()) {
            return;
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop flushing held MARKET_TXNs market="
                + localMarketId + " count=" + ready.size());
        for (HeldMarketTxn held : ready) {
            sendMarketTxn(localMarketId, held.submarketId(), held.kind(), held.itemId(),
                    held.qty(), held.detail());
        }
    }

    /** {@code " (local=<id>)"} when a translation happened, empty when the two ids are the same. */
    private static String localSuffix(String localId, String wireId) {
        return localId == null || localId.equals(wireId) ? "" : " (local=" + localId + ")";
    }

    /** The receive-side mirror of {@link #localSuffix}: names the host id behind a local one. */
    private static String hostSuffix(String localId, String wireId) {
        return wireId == null || wireId.equals(localId) ? "" : " (host=" + wireId + ")";
    }

    /**
     * Host: apply one guest transaction line to the canonical submarket it happened in.
     *
     * <p><b>Ordering (Phase 32).</b> {@code MARKET_TXN} and {@code MARKET_OPEN} both ride the one
     * reliable TCP stream, which delivers in send order, and the pump applies what it drains in that
     * same order. So a guest deposit sent before the guest's next {@code MARKET_OPEN} is applied to
     * the host's storage <em>before</em> the snapshot for that open is built, and the guest gets its
     * own deposit back in the snapshot rather than a locker that has forgotten it. The one case that
     * crosses is a host-initiated re-snapshot (the Phase 12c gap 2e reroll) racing a deposit in
     * flight: the guest's view is then stale until its next open, and nothing is lost.
     */
    private void hostApplyMarketTxn(CoopMessages.Message message) {
        if (!isHost() || !isActive()) {
            return;
        }
        // Phase 32 (P1-3): the dedup check the old comment only argued for. MARKET_TXN survives the
        // drop edge and a detaching peer requeues a partially written frame, so the same line can
        // arrive twice across a reconnect -- and every apply here is additive against a locker.
        if (!recordMarketTxnApplied(message)) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop MARKET_TXN ignored as a duplicate"
                    + " delivery sender=" + message.senderId() + " seq=" + message.seq());
            return;
        }
        CoopMessages.Payload payload = CoopMessages.payload(message);
        // Identity on the host (its table is always empty), translated at the boundary all the same
        // so the direction of every market id in this class is stated rather than assumed.
        String marketId = marketIds.toLocal(payload.requiredString("marketId"));
        String submarketId = payload.requiredString("submarketId");
        if (!isSharedSubmarket(submarketId)) {
            // The sending guest already filters against this allowlist, so a line that gets here is a
            // stale build or a tampered peer. Refuse it at the boundary rather than let it fall
            // through to an accessor that would deny it anyway: the one thing that must never happen
            // is a delta finding some other submarket to land on.
            CoopLog.warn(CoopCampaignReplicator.class, "Coop MARKET_TXN refused: submarket="
                    + submarketId + " at market=" + marketId + " is not a shared inventory");
            return;
        }
        CoopMarketSync.ItemKind kind = CoopMarketSync.ItemKind.valueOf(
                payload.requiredString("kind"));
        String itemId = payload.requiredString("itemId");
        int qty = (int) payload.requiredLong("qty");
        String detail = payload.requiredString("detail");
        String actingPlayerId = payload.requiredString("actingPlayerId");
        boolean isHire = CoopPersonDetail.roleOf(kind) != null;
        // Phase 32 (P3-12): the allowlist above says "one of the four shared inventories", which is
        // not the same fence for a hire. The hireable pool lives on the market and rides the
        // open-market snapshot only, so an OFFICER line stamped submarketId=storage would otherwise
        // pass the allowlist and then delete a person from the host's pool, ignoring the submarket
        // it claimed to happen in.
        if (isHire && !Submarkets.SUBMARKET_OPEN.equals(submarketId)) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop MARKET_TXN refused: a " + kind
                    + " hire can only happen at " + Submarkets.SUBMARKET_OPEN + ", not submarket="
                    + submarketId + " at market=" + marketId);
            return;
        }
        // Phase 21 stats. Dedup is the (senderId, seq) ledger at the top of this method (Phase 32
        // P1-3), not the transport argument this comment used to make. Counted here, after every
        // refusal, so a line the host drops does not put a market into the player's trade history.
        //
        // Accepted v1 limitation, stated here so it is not read as a bug: the credit magnitude is
        // qty * unitPrice, and unitPrice has always been sent as 0f (sendMarketTxn) because the
        // sender diffs stack sizes and never sees a price. So a guest trade joins the
        // markets-traded-with set -- which is what the page's "markets traded with" column counts --
        // but contributes nothing to best-single-trade. Filling that in needs a price on the wire,
        // which is a protocol change this phase is not allowed to make.
        long netCredits = (long) (qty * payload.requiredFloat("unitPrice"));
        // Parking cargo in a locker is not a trade with the market; the host's own storage moves are
        // already excluded from the stats in onPlayerMarketTransaction, and the guest's must be too.
        if (!Submarkets.SUBMARKET_STORAGE.equals(submarketId)) {
            tally(sink -> sink.onTrade(actingPlayerId, marketId, netCredits));
        }
        // Keep the in-memory model in step (used by tests / future assertions).
        marketSync.applyTransaction(new CoopMarketSync.Transaction(marketId, submarketId, kind, itemId,
                qty, payload.requiredFloat("unitPrice"), detail));
        // Phase 32 (P0-1): a market this engine cannot resolve -- an unmapped mirrored hidden base
        // is the case that produced this finding. The guest holds a deposit until the base is
        // mapped, but a line that gets here anyway is a real loss, so it is named in full (submarket,
        // kind, item, quantity) rather than dying two frames later inside a cargo accessor. No
        // parking: replaying a stale cargo delta against a locker that has since been snapshotted is
        // its own way to lose a ship.
        MarketAPI targetMarket = findMarket(marketId);
        if (targetMarket == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop MARKET_TXN dropped: no host-side market"
                    + " for id=" + marketId + " submarket=" + submarketId + " " + kind + ":" + itemId
                    + " qty=" + qty + (detail.isEmpty() ? "" : " (carrying a ship detail)")
                    + "; the line is lost");
            return;
        }
        // Phase 32 (P2-6): the guest paid for the locker and the STORAGE_UNLOCK poll has not caught
        // up yet. The host accepting a storage line while snapshotTargets still hides storage is
        // what puts the same hull in both lockers at once, so the acceptance itself is the unlock.
        if (Submarkets.SUBMARKET_STORAGE.equals(submarketId)
                && CoopStorageUnlock.unlock(Global.getSector(), targetMarket)) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop storage unlocked at market=" + marketId
                    + " by a guest transaction arriving before the STORAGE_UNLOCK poll");
        }
        // A hire is an availability removal on a second engine structure (the officer manager's pools),
        // not a cargo delta, so it routes past applyItemDeltaToEngine entirely. No credit deduction:
        // credits are per-player and the guest's own engine already charged the hiring bonus.
        boolean applied = isHire
                ? applyHireToEngine(marketId, itemId)
                : applyItemDeltaToEngine(marketId, submarketId, kind, itemId, qty, detail);
        // Only claim "applied" when the engine mutation ran; the previous unconditional log asserted
        // success over a silent no-op, which is how the propagation bug stayed invisible.
        if (applied) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop applied MARKET_TXN market=" + marketId
                    + " submarket=" + submarketId + " " + kind + ":" + itemId + " qty=" + qty);
        }
        // Fork issue #11: the guest's own engine already moved its price; the canonical market's
        // price moves here, once (the mod's source is the wire line).
        if (kind == CoopMarketSync.ItemKind.COMMODITY && CoopTradeImpact.apply(targetMarket, submarketId,
                itemId, qty, CoopTradeImpact.source(message.senderId(), message.seq(), qty < 0))) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop applied the guest's trade impact market="
                    + marketId + " submarket=" + submarketId + " commodity=" + itemId + " qty=" + qty);
        }
    }

    /**
     * Guest, fork issue #11: the host's own commodity trade, reported as a {@code MARKET_TXN} line
     * for its price effect only. The host's cargo reaches this game through {@code MARKET_SNAPSHOT}
     * at the next open; what the snapshot cannot carry is the commodity's trade mod, which is what
     * this adds, through the same submarket's vanilla rule. Apply-once by the mod's source.
     */
    private void guestApplyMarketImpact(CoopMessages.Message message) {
        if (!isGuest() || !isActive()) {
            return;
        }
        CoopMessages.Payload payload = CoopMessages.payload(message);
        CoopMarketSync.ItemKind kind;
        try {
            kind = CoopMarketSync.ItemKind.valueOf(payload.requiredString("kind"));
        } catch (IllegalArgumentException ex) {
            return;
        }
        if (kind != CoopMarketSync.ItemKind.COMMODITY) {
            return;
        }
        String marketId = marketIds.toLocal(payload.requiredString("marketId"));
        String submarketId = payload.requiredString("submarketId");
        String commodityId = payload.requiredString("itemId");
        int qty = (int) payload.requiredLong("qty");
        MarketAPI market = findMarket(marketId);
        if (market == null) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop host trade impact skipped: no market="
                    + marketId + " on this client");
            return;
        }
        if (CoopTradeImpact.apply(market, submarketId, commodityId, qty,
                CoopTradeImpact.source(message.senderId(), message.seq(), qty < 0))) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop applied the host's trade impact market="
                    + marketId + " submarket=" + submarketId + " commodity=" + commodityId + " qty=" + qty);
        }
    }

    /**
     * Host, fork issue #11: tells the guest the price effect of the host's own commodity trade, one
     * {@code MARKET_TXN} line per stack, at a submarket that takes part in the economy.
     */
    private void reportHostTradeImpact(PlayerMarketTransaction transaction, String submarketId) {
        if (submarketId == null || !CoopTradeImpact.participates(transaction.getSubmarket())) {
            return;
        }
        String marketId = transaction.getMarket().getId();
        reportHostCommodityLines(marketId, submarketId, transaction.getBought(), +1);
        reportHostCommodityLines(marketId, submarketId, transaction.getSold(), -1);
    }

    private void reportHostCommodityLines(String marketId, String submarketId, CargoAPI cargo, int sign) {
        if (cargo == null) {
            return;
        }
        for (CargoStackAPI stack : cargo.getStacksCopy()) {
            if (stack == null || !stack.isCommodityStack() || stack.getCommodityId() == null) {
                continue;
            }
            int qty = Math.round(stack.getSize()) * sign;
            if (qty != 0) {
                send(CoopMessages.marketTxn(session.sessionId(), service.nextSeq(), now(),
                        marketIds.toWire(marketId), submarketId, CoopMarketSync.ItemKind.COMMODITY.name(),
                        stack.getCommodityId(), qty, 0f, session.localPlayerId(), ""));
            }
        }
    }

    /**
     * Records a {@code MARKET_TXN} as applied. Returns false when this exact line has already been
     * applied on this host, i.e. the caller must not apply it again (Phase 32, P1-3).
     *
     * <p>Keyed {@code senderId#seq}: a sender's sequence numbers are unique within a session, and
     * the duplicate this guards against is a re-delivery of the <em>same</em> frame across a
     * reconnect edge, not two lines that happen to look alike. Two identical deposits deliberately
     * made twice by the player carry different seqs and both apply, which is the intended reading.
     *
     * <p>Bounded in insertion order to {@link #MARKET_TXN_LEDGER_MAX}: it only has to outlive one
     * reconnect grace, and an unbounded set would grow for the length of the campaign.
     */
    private boolean recordMarketTxnApplied(CoopMessages.Message message) {
        String key = (message.senderId() == null ? "" : message.senderId()) + "#" + message.seq();
        if (!appliedMarketTxns.add(key)) {
            return false;
        }
        while (appliedMarketTxns.size() > MARKET_TXN_LEDGER_MAX) {
            appliedMarketTxns.remove(appliedMarketTxns.iterator().next());
        }
        return true;
    }

    private void applyMarketSnapshot(CoopMessages.Message message) {
        if (!isGuest()) {
            return;
        }
        CoopMessages.Payload payload = CoopMessages.payload(message);
        // Phase 32 addition A: translated once, here, so everything downstream -- the in-memory
        // stock model, the engine apply and the sync gate, which was armed with the local id -- is
        // keyed the same way. Identity for every market except a mirrored hidden base.
        String wireMarketId = payload.requiredString("marketId");
        String marketId = marketIds.toLocal(wireMarketId);
        String submarketId = payload.requiredString("submarketId");
        int submarketCount = (int) payload.requiredLong("submarketCount");
        if (!isSharedSubmarket(submarketId)) {
            // Same boundary refusal as MARKET_TXN, and for a sharper reason: a snapshot apply is a
            // full replacement, so a snapshot naming a submarket this build does not share must not
            // reach any cargo at all.
            CoopLog.warn(CoopCampaignReplicator.class, "Coop MARKET_SNAPSHOT refused: submarket="
                    + submarketId + " at market=" + marketId + " is not a shared inventory");
            return;
        }
        List<CoopMarketSync.StockItem> items = CoopMarketSync.decodeStock(
                payload.requiredString("stock"));
        marketSync.applySnapshot(marketId, submarketId, items);
        // One-shot apply to the guest's engine copy of that one submarket, so it shows the host's
        // canonical stock and nothing else does.
        boolean applied = applySnapshotToEngine(marketId, submarketId, items);
        if (Submarkets.SUBMARKET_OPEN.equals(submarketId)) {
            // The hireable pool lives on the market, not in a submarket cargo, so it applies even
            // when the guest has no materialized open-market cargo to replace -- and it rides the
            // open-market snapshot only, which is the one the host puts it on.
            applyHireablePool(findMarket(marketId), items);
        }
        // Phase 20 M6: the stock is canonical now, so the trade screens open. Ordering is load-bearing
        // -- the release happens after applySnapshotToEngine, never before, so there is no frame on
        // which the options are live and the cargo is still the guest's own roll. An apply that wrote
        // nothing leaves the gate armed: its own timeout is then the thing that opens the shop, and
        // the log must not claim a success that did not happen.
        //
        // Phase 32: and it only opens once *every* submarket of this open has landed, so the player
        // is never let into a screen whose black market or locker is still their own engine's.
        //
        // Phase 32 (P2-5): the count is the *host's* submarket set. A colony or rebuilt hidden base
        // whose submarket set differs per engine leaves the guest permanently one short, and the
        // shop then opens on the gate's 5 s timeout at that one market, every dock, with nothing in
        // the log pointing at why. A snapshot that arrived and was addressed to the pending market
        // counts; whether the engine wrote is a separate fact, and it is the one that gets named.
        if (!applied) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop MARKET_SNAPSHOT wrote nothing:"
                    + " submarket=" + submarketId + " does not materialize at market=" + marketId
                    + hostSuffix(marketId, wireMarketId)
                    + " on this client (the host has it, this engine does not); counted toward the"
                    + " sync gate so the trade screens are not held for the full timeout");
        }
        if (marketSyncGate.onResolved(marketId, submarketId, submarketCount)) {
            releaseMarketSyncGate(applied ? "snapshot applied" : "snapshot batch complete");
        }
        if (!applied) {
            return;
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied MARKET_SNAPSHOT market=" + marketId
                + hostSuffix(marketId, wireMarketId)
                + " submarket=" + submarketId + " of " + submarketCount + " items=" + items.size());
    }

    /**
     * Guest: bring one submarket's stock into line with the host's canonical set.
     *
     * <p><b>Shops are replaced; the locker is reconciled (Phase 32).</b> For {@code open_market},
     * {@code black_market} and {@code generic_military} this is a full strip-and-rebuild, because
     * weapon/fighter/ship <em>types</em> are rolled independently per engine and merging quantities
     * would leave the guest's own roll unioned with the host's.
     *
     * <p>{@code storage} cannot be treated that way, and the old code that did was an amplifier
     * sitting under every other defect in this codec. The locker is not a shelf that rerolls in 30
     * days: the hull the partner parked exists nowhere else. A wholesale
     * {@code clearMothballedShips} meant that the depositor's own real fleet member was destroyed on
     * the next dock and replaced by a rebuild of a rebuild of its own blob -- so every fidelity gap
     * in {@link CoopShipDetail} applied twice, permanently, to a ship the player never sold; and
     * anything the host's capture happened to omit (one throw in one accessor) was deleted from the
     * guest's engine with no log and no way back.
     *
     * <p>So for storage: a local hull the snapshot still lists <em>and</em> whose own capture encodes
     * to the same blob is left strictly alone (same object, same identity, no rebuild); one the
     * snapshot lists differently is replaced; one the snapshot does not list is removed (the partner
     * withdrew it); one the snapshot lists and this engine does not have is built. Cargo stacks stay
     * set-semantics on both paths, because a stack of supplies is fungible and a stack of supplies
     * is all it is.
     *
     * @return {@code true} only when the write actually ran against a real cargo.
     */
    private boolean applySnapshotToEngine(String marketId, String submarketId,
                                          List<CoopMarketSync.StockItem> items) {
        MarketAPI market = findMarket(marketId);
        CargoAPI cargo = submarketCargo(market, submarketId);
        if (cargo == null) {
            // First dock at a market this client has never opened: BaseSubmarketPlugin builds the
            // submarket cargo lazily in getCargo(), so getCargoNullOk() is still null at snapshot
            // time (the dock dialog reports the open before anything stocks it). Bailing out here
            // wrote nothing at all and left the guest's own, unseeded roll to materialize under the
            // trade screen a moment later -- with the gate already released and "applied" logged.
            //
            // Stock it the way the host does before its own capture. That both materializes the
            // cargo and spends the plugin's restock windows (sinceLastCargoUpdate and sinceSWUpdate
            // are zeroed), so the engine's own updateCargoPrePlayerInteraction cannot roll fresh
            // weapons/fighters/ships on top of the host set once the trade UI opens. Plain
            // getCargo() would create the cargo but leave those windows open, i.e. re-introduce the
            // guest's own roll by a slower route.
            //
            // Storage never reaches here: submarketCargo materializes the locker with getCargo(),
            // because a locker has no roll to spend and a deposit must not be dropped.
            ensureSubmarketStocked(market, submarketId);
            cargo = submarketCargo(market, submarketId);
        }
        if (cargo == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop MARKET_SNAPSHOT not applied to engine:"
                    + " no cargo for market=" + marketId + " submarket=" + submarketId);
            return false;
        }
        boolean isStorage = Submarkets.SUBMARKET_STORAGE.equals(submarketId);
        replayGuard.begin();
        try {
            // A snapshot is a full *replacement*, not a quantity-merge. Weapon/fighter/ship TYPES are
            // rolled independently per instance, so just setting the host's item quantities would
            // leave the guest's own roll behind (the host set unioned with the guest's). So strip the
            // guest's current weapons/fighters/ships and any commodity the host no longer stocks,
            // then add the host's canonical set back. After this the guest holds exactly the host set.
            //
            // Phase 32 (P3-11): the target quantities are summed per commodity id first. A submarket
            // cargo holding two stacks of the same commodity is not a shape vanilla produces (stacks
            // merge per commodity), but if one ever arrives, the second line must add to the first
            // rather than overwrite it -- setCommodityQuantity is set-semantics while everything
            // beside it is add-semantics, so the naive loop silently loses the earlier stack.
            Map<String, Integer> commodityTargets = new LinkedHashMap<>();
            for (CoopMarketSync.StockItem item : items) {
                if (item.kind() == CoopMarketSync.ItemKind.COMMODITY) {
                    commodityTargets.merge(item.itemId(), item.quantity(), Integer::sum);
                }
            }
            Set<String> snapshotCommodities = commodityTargets.keySet();
            for (CargoStackAPI stack : cargo.getStacksCopy()) {
                StackRef ref = classify(stack);
                if (ref == null) {
                    continue;
                }
                int size = Math.round(stack.getSize());
                switch (ref.kind()) {
                    case WEAPON -> cargo.removeWeapons(ref.id(), size);
                    case FIGHTER -> cargo.removeFighters(ref.id(), size);
                    // Specials are rolled per instance like weapons (which nanoforge, which core,
                    // which blueprint), so they are stripped wholesale and re-added from the host set.
                    case SPECIAL -> removeSpecial(cargo, ref.id(), size);
                    case COMMODITY -> {
                        if (!snapshotCommodities.contains(ref.id())) {
                            cargo.removeCommodity(ref.id(), size);
                        }
                    }
                    default -> { /* nothing */ }
                }
            }
            if (isStorage) {
                // A locker is never wiped. See the method javadoc: this removes only what the
                // snapshot no longer lists and rebuilds only what actually changed.
                reconcileStoredHulls(cargo, items, marketId);
            } else {
                clearMothballedShips(cargo);
            }
            for (Map.Entry<String, Integer> target : commodityTargets.entrySet()) {
                try {
                    // Commodities survive the strip (shared list), so set them to the target.
                    setCommodityQuantity(cargo, target.getKey(), target.getValue());
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply snapshot item "
                            + CoopMarketSync.ItemKind.COMMODITY + ":" + target.getKey(), ex);
                }
            }
            for (CoopMarketSync.StockItem item : items) {
                try {
                    switch (item.kind()) {
                        // Summed and applied above, so the loop does not set the same id twice.
                        case COMMODITY -> { /* handled by commodityTargets */ }
                        // Weapons/fighters/specials were stripped to zero, so just add the host's.
                        case WEAPON -> cargo.addWeapons(item.itemId(), item.quantity());
                        case FIGHTER -> cargo.addFighters(item.itemId(), item.quantity());
                        case SPECIAL -> addSpecial(cargo, item.itemId(), item.quantity());
                        // Storage hulls are the reconcile's business, not this loop's.
                        case SHIP -> {
                            if (!isStorage) {
                                addMothballedShipFromDetail(cargo, item.detail(), submarketId);
                            }
                        }
                        // Hireable people are not cargo; applyHireablePool handles them.
                        default -> { /* officers/mercs/admins */ }
                    }
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply snapshot item "
                            + item.kind() + ":" + item.itemId(), ex);
                }
            }
            spendRestockWindow(market, submarketId);
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply market snapshot to engine", ex);
            return false;
        } finally {
            replayGuard.end();
        }
    }

    /**
     * Guest, immediately after a snapshot apply: spend that submarket plugin's own restock windows,
     * so vanilla does not run its update on top of the host's canonical numbers.
     *
     * <p><b>The drift this closes.</b> The host stocks, captures whole-number stack sizes and ships
     * them; the guest replaces its stacks with exactly those numbers. Then the guest opens the trade
     * tab, the core UI calls {@code updateCargoPrePlayerInteraction()} on the way in, and the
     * plugin's {@code sinceLastCargoUpdate} has been counting campaign days since this client last
     * touched this submarket — so {@code addAndRemoveStockpiledResources} runs for that whole
     * interval and nudges every stack that sits above its stockpile limit down by the decay step.
     * The guest showed 100 where the host showed 101, on every decaying commodity, after every dock
     * (proven off paired save files in the 0.1.1 smoke). Zeroing both windows makes that call a
     * no-op: the decay and the add are both proportional to the elapsed days, and vanilla's own
     * sub-one-unit guard refuses the rest.
     *
     * <p><b>Only the guest, and only after an apply.</b> The host is canonical and its plugin
     * already ran — in {@link #ensureSubmarketStocked}, before the capture — so nothing here touches
     * it; a host whose windows were zeroed would simply stop restocking. And the guest's windows are
     * spent only once its stock has actually been replaced by the host's, so a submarket that never
     * got a snapshot still rolls its own the way vanilla would.
     *
     * <p><b>Storage is included, deliberately.</b> {@code StoragePlugin} is a
     * {@code BaseSubmarketPlugin} whose {@code updateCargoPrePlayerInteraction} is empty — a locker
     * has nothing to restock — so zeroing its windows changes nothing either way. It is done anyway
     * rather than special-cased out, because "which of the four shared submarkets rolls stock" is
     * exactly the kind of per-submarket exception that goes stale, and a no-op is cheaper than a
     * branch that has to stay true.
     *
     * <p>Anything whose plugin is not a {@code BaseSubmarketPlugin} (a modded submarket, a null
     * plugin on a market this client has not materialized) is skipped silently: there are no windows
     * to spend and no vanilla update to pre-empt. The public setters are all this needs — no
     * reflection, which the mod classloader blocks anyway.
     */
    private void spendRestockWindow(MarketAPI market, String specId) {
        if (market == null || !market.hasSubmarket(specId)) {
            return;
        }
        SubmarketAPI submarket = market.getSubmarket(specId);
        SubmarketPlugin plugin = submarket == null ? null : submarket.getPlugin();
        if (!(plugin instanceof BaseSubmarketPlugin base)) {
            return;
        }
        try {
            base.setSinceLastCargoUpdate(0f);
            base.setSinceSWUpdate(0f);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to spend the restock window for"
                    + " market=" + market.getId() + " submarket=" + specId
                    + "; the vanilla update may re-roll on top of the host's stock", ex);
        }
    }

    /**
     * Guest: bring the storage locker's hulls into line with the host's listing set without wiping
     * it (Phase 32; the amplifier behind the whole ship-detail red team).
     *
     * <p>Four cases, decided per local member and then per unmatched listing:
     * <ol>
     *   <li><b>Unchanged</b> — the snapshot lists this member ({@link CoopMemberIds#matchesLocal})
     *       and the member's own capture, re-stamped with the listing's wire id so the id itself is
     *       not a difference, encodes to the same blob. The object is left strictly alone. This is
     *       the depositor's own ship on every dock after the deposit, which is the case that used to
     *       be destroyed and rebuilt from its own lossy round trip.</li>
     *   <li><b>Changed</b> — listed, but the blob differs (the partner refitted it, repaired it,
     *       renamed it). Removed and rebuilt from the host's blob, because the host is canonical.</li>
     *   <li><b>Gone</b> — not listed at all: the partner withdrew it. Removed.</li>
     *   <li><b>New</b> — listed and absent here: built and added.</li>
     * </ol>
     *
     * <p>A local member whose own capture fails is treated as "changed" rather than kept: an object
     * this engine cannot describe is one it cannot compare, and the host's blob is the better copy.
     */
    private void reconcileStoredHulls(CargoAPI cargo, List<CoopMarketSync.StockItem> items,
                                      String marketId) {
        List<CoopMarketSync.StockItem> listings = new ArrayList<>();
        for (CoopMarketSync.StockItem item : items) {
            if (item.kind() == CoopMarketSync.ItemKind.SHIP) {
                listings.add(item);
            }
        }
        FleetDataAPI ships = mothballedShips(cargo);
        if (ships == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop storage reconcile skipped: no mothballed"
                    + " roster at market=" + marketId + " and none could be initialised;"
                    + " " + listings.size() + " listed hull(s) not applied");
            return;
        }
        String localPlayerId = session.localPlayerId();
        Set<String> matchedListings = new HashSet<>();
        List<CoopMarketSync.StockItem> toBuild = new ArrayList<>();
        int kept = 0;
        int replaced = 0;
        int removed = 0;
        for (FleetMemberAPI member : ships.getMembersListCopy()) {
            CoopMarketSync.StockItem listing = null;
            for (CoopMarketSync.StockItem candidate : listings) {
                if (matchedListings.contains(candidate.itemId())) {
                    continue;
                }
                if (CoopMemberIds.matchesLocal(candidate.itemId(), memberIdOf(member), localPlayerId)) {
                    listing = candidate;
                    break;
                }
            }
            if (listing == null) {
                ships.removeFleetMember(member);
                removed++;
                continue;
            }
            matchedListings.add(listing.itemId());
            if (storedHullMatchesListing(member, listing, marketId)) {
                kept++;
                continue;
            }
            ships.removeFleetMember(member);
            toBuild.add(listing);
            replaced++;
        }
        for (CoopMarketSync.StockItem listing : listings) {
            if (!matchedListings.contains(listing.itemId())) {
                toBuild.add(listing);
            }
        }
        for (CoopMarketSync.StockItem listing : toBuild) {
            try {
                addMothballedShipFromDetail(cargo, listing.detail(), Submarkets.SUBMARKET_STORAGE);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply stored hull "
                        + listing.itemId() + " at market=" + marketId, ex);
            }
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop storage reconciled market=" + marketId
                + " listed=" + listings.size() + " kept=" + kept + " replaced=" + replaced
                + " removed=" + removed + " added=" + (toBuild.size() - replaced));
    }

    /** A member's id, or the empty string when it cannot be read. Total. */
    private static String memberIdOf(FleetMemberAPI member) {
        try {
            String id = member == null ? null : member.getId();
            return id == null ? "" : id;
        } catch (RuntimeException | LinkageError ex) {
            return "";
        }
    }

    /**
     * Is this local hull already exactly what the listing describes? Compares the member's own
     * capture against the incoming blob with the listing's wire id stamped on, so the origin
     * namespace is not read as a difference. False on any failure — an unreadable local object is
     * replaced by the host's copy rather than kept on a guess.
     *
     * <p><b>Compared as ships, not as strings.</b> This used to be
     * {@code local.withMemberId(id).encode().equals(blob)}, and that made the answer depend on the
     * order each engine happened to hand over the ship's weapon slots: the encoded weapon/wing maps
     * came out in a different order for the same loadout, so an untouched stored hull read as
     * "changed" and was destroyed and rebuilt on every single storage open ("kept=0 replaced=1" in
     * the 0.1.1 smoke), running the whole lossy round trip again each time. {@link
     * CoopShipDetail#sameShip} compares the two details with the order-free collections
     * canonicalized; see its javadoc for what stays ordered and why, including that an s-modded
     * built-in still reads unequal for exactly one cycle, as it did before.
     */
    private boolean storedHullMatchesListing(FleetMemberAPI member, CoopMarketSync.StockItem listing,
                                             String marketId) {
        try {
            String blob = listing.detail();
            if (blob == null || blob.isEmpty()) {
                return false;
            }
            CoopShipDetail local = captureShipDetail(member);
            if (local == null) {
                return false;
            }
            CoopShipDetail localStamped = local.withMemberId(listing.itemId());
            // decode() throws on a malformed blob; the catch below turns that into "replace it",
            // which is the same answer the string compare gave for a blob it could not match.
            CoopShipDetail incoming = CoopShipDetail.decode(blob);
            if (localStamped.sameShip(incoming)) {
                return true;
            }
            // 2026-09-14: the 2026-09-14 smoke logged "kept=0 replaced=1" between opens that
            // logged "kept=1" for the same locker, with no way to tell which field of the stored
            // hull and the incoming listing disagreed. Name it.
            logStoredHullDiff(marketId, listing.itemId(), localStamped, incoming);
            return false;
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    private static void logStoredHullDiff(String marketId, String hullId, CoopShipDetail local,
                                          CoopShipDetail incoming) {
        List<ShipFieldDiff> diffs = diffStoredHull(local, incoming);
        StringBuilder text = new StringBuilder();
        for (ShipFieldDiff diff : diffs) {
            if (text.length() > 0) {
                text.append("; ");
            }
            text.append(diff.field()).append(" '").append(diff.localValue())
                    .append("' vs '").append(diff.incomingValue()).append('\'');
        }
        if (text.length() == 0) {
            // sameShip() said unequal but the field-by-field walk below found nothing: the two
            // disagree on a comparison this helper does not yet cover. Say so instead of printing
            // an empty "differs:" line that looks like a bug in the log line itself.
            text.append("(diffStoredHull found no differing field; sameShip() still says unequal -"
                    + " diffStoredHull is out of sync with CoopShipDetail.sameShip)");
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop storage hull replaced market=" + marketId
                + " hullId=" + hullId + " differs: " + text);
    }

    /** One field of {@link CoopShipDetail} that differs between a stored hull and its listing. */
    record ShipFieldDiff(String field, String localValue, String incomingValue) {
        ShipFieldDiff {
            Objects.requireNonNull(field, "field");
            Objects.requireNonNull(localValue, "localValue");
            Objects.requireNonNull(incomingValue, "incomingValue");
        }
    }

    /**
     * Field-by-field diff behind {@link #storedHullMatchesListing}, split out as a pure function so
     * it is unit-testable without an engine. Covers exactly the fields {@link CoopShipDetail#sameShip}
     * compares - see that method's javadoc for which collections are order-free - so a build that
     * changes what the matcher looks at must update both. {@code memberId} is excluded: the caller
     * always stamps {@code local} with the listing's id before comparing, so it can never differ.
     *
     * <p>Empty when the two are the same ship; one entry per field that disagrees, in record
     * declaration order, never just the first.
     */
    static List<ShipFieldDiff> diffStoredHull(CoopShipDetail local, CoopShipDetail incoming) {
        List<ShipFieldDiff> diffs = new ArrayList<>();
        addIfDiffers(diffs, "shipName", local.shipName(), incoming.shipName());
        addIfDiffers(diffs, "baseVariantId", local.baseVariantId(), incoming.baseVariantId());
        addIfDiffers(diffs, "hullSpecId", local.hullSpecId(), incoming.hullSpecId());
        addIfDiffers(diffs, "baseCR", floatText(local.baseCR()), floatText(incoming.baseCR()));
        addIfDiffers(diffs, "vents", String.valueOf(local.vents()), String.valueOf(incoming.vents()));
        addIfDiffers(diffs, "caps", String.valueOf(local.caps()), String.valueOf(incoming.caps()));
        addIfSetDiffers(diffs, "permaMods", local.permaMods(), incoming.permaMods());
        addIfSetDiffers(diffs, "sMods", local.sMods(), incoming.sMods());
        addIfSetDiffers(diffs, "sModdedBuiltIns", local.sModdedBuiltIns(), incoming.sModdedBuiltIns());
        addIfSetDiffers(diffs, "refitMods", local.refitMods(), incoming.refitMods());
        addIfSetDiffers(diffs, "suppressedMods", local.suppressedMods(), incoming.suppressedMods());
        addIfMapDiffers(diffs, "weapons", local.weapons(), incoming.weapons());
        addIfMapDiffers(diffs, "wings", local.wings(), incoming.wings());
        addIfDiffers(diffs, "weaponGroups", local.weaponGroups().toString(),
                incoming.weaponGroups().toString());
        addIfDiffers(diffs, "hullFraction", floatText(local.hullFraction()),
                floatText(incoming.hullFraction()));
        addIfDiffers(diffs, "displayName", local.displayName(), incoming.displayName());
        addModulesDiffIfAny(diffs, local.modules(), incoming.modules());
        return List.copyOf(diffs);
    }

    private static void addIfDiffers(List<ShipFieldDiff> diffs, String field, String localValue,
                                      String incomingValue) {
        if (!Objects.equals(localValue, incomingValue)) {
            diffs.add(new ShipFieldDiff(field, localValue, incomingValue));
        }
    }

    /** permaMods/sMods/sModdedBuiltIns/refitMods/suppressedMods: sets read off order-free accessors. */
    private static void addIfSetDiffers(List<ShipFieldDiff> diffs, String field,
                                        List<String> local, List<String> incoming) {
        List<String> localSorted = new ArrayList<>(local);
        List<String> incomingSorted = new ArrayList<>(incoming);
        Collections.sort(localSorted);
        Collections.sort(incomingSorted);
        addIfDiffers(diffs, field, localSorted.toString(), incomingSorted.toString());
    }

    /** weapons/wings: {@link Map#equals} is already order-free, so no sort is needed to compare. */
    private static void addIfMapDiffers(List<ShipFieldDiff> diffs, String field,
                                        Map<String, String> local, Map<String, String> incoming) {
        if (!Objects.equals(local, incoming)) {
            diffs.add(new ShipFieldDiff(field, new TreeMap<>(local).toString(),
                    new TreeMap<>(incoming).toString()));
        }
    }

    private static void addModulesDiffIfAny(List<ShipFieldDiff> diffs,
                                             Map<String, CoopShipDetail> local,
                                             Map<String, CoopShipDetail> incoming) {
        if (modulesMatch(local, incoming)) {
            return;
        }
        boolean sameSlots = local.keySet().equals(incoming.keySet());
        String suffix = sameSlots ? " (same slot ids, different content)" : "";
        diffs.add(new ShipFieldDiff("modules", moduleKeysText(local) + suffix,
                moduleKeysText(incoming) + suffix));
    }

    private static boolean modulesMatch(Map<String, CoopShipDetail> local,
                                        Map<String, CoopShipDetail> incoming) {
        if (!local.keySet().equals(incoming.keySet())) {
            return false;
        }
        for (Map.Entry<String, CoopShipDetail> entry : local.entrySet()) {
            if (!entry.getValue().sameShip(incoming.get(entry.getKey()))) {
                return false;
            }
        }
        return true;
    }

    private static String moduleKeysText(Map<String, CoopShipDetail> modules) {
        List<String> keys = new ArrayList<>(modules.keySet());
        Collections.sort(keys);
        return keys.toString();
    }

    /** Same rounding as {@code CoopShipDetail}'s wire format, so a float diff means a real one. */
    private static String floatText(float value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }

    /** Set a commodity stack to a target quantity via add/remove. */
    private void setCommodityQuantity(CargoAPI cargo, String commodityId, int target) {
        int delta = Math.round(target - cargo.getCommodityQuantity(commodityId));
        if (delta > 0) {
            cargo.addCommodity(commodityId, delta);
        } else if (delta < 0) {
            cargo.removeCommodity(commodityId, -delta);
        }
    }

    /**
     * Host/guest: change one canonical submarket's stock by a signed delta for any item kind.
     * Returns {@code true} only when the engine mutation actually ran, so callers do not claim
     * success on a no-op.
     *
     * <p>For the three shops this deliberately uses {@code getCargoNullOk()} and gives up when the
     * submarket cargo has not been materialized (the normal state for a market this client has never
     * docked at). Bare {@code getCargo()} is <em>not</em> the fix there: that accessor only creates
     * an empty cargo, so the delta would land on stock that was never generated.
     * {@link #ensureSubmarketStocked} is what materializes it properly, and it runs on the snapshot
     * path where it belongs. Making a guest purchase durable is a model problem regardless: shop
     * commodity stock is a stockpile the engine refills toward {@code getStockpileLimit} on every
     * interaction, so deltas do not survive. Tracked as Phase 12c gap 2e.
     *
     * <p>Storage is the exception and is materialized on demand (Phase 32): a locker holds exactly
     * what the players put in it, nothing regenerates, and dropping a deposit because this client
     * has never opened storage here would lose a ship for good.
     */
    private boolean applyItemDeltaToEngine(String marketId, String submarketId,
                                           CoopMarketSync.ItemKind kind, String itemId,
                                           int qty, String detail) {
        CargoAPI cargo = submarketCargo(marketId, submarketId);
        if (cargo == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop MARKET_TXN not applied to engine: no"
                    + " materialized " + submarketId + " cargo for market=" + marketId
                    + " " + kind + ":" + itemId
                    + " qty=" + qty + " (this client has not docked there)");
            return false;
        }
        replayGuard.begin();
        try {
            addItemToEngine(cargo, submarketId, kind, itemId, qty, detail);
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply market delta to engine "
                    + kind + ":" + itemId + " submarket=" + submarketId, ex);
            return false;
        } finally {
            replayGuard.end();
        }
    }

    // qty>0 means the buyer removed it from the market (stock decreases); qty<0 means it was sold back.
    // For storage the same two directions read as "took it out of the locker" and "left it there".
    private void addItemToEngine(CargoAPI cargo, String submarketId, CoopMarketSync.ItemKind kind,
                                 String itemId, int qty, String detail) {
        switch (kind) {
            case COMMODITY -> {
                if (qty > 0) {
                    cargo.removeCommodity(itemId, qty);
                } else {
                    cargo.addCommodity(itemId, -qty);
                }
            }
            case WEAPON -> {
                if (qty > 0) {
                    cargo.removeWeapons(itemId, qty);
                } else {
                    cargo.addWeapons(itemId, -qty);
                }
            }
            case FIGHTER -> {
                if (qty > 0) {
                    cargo.removeFighters(itemId, qty);
                } else {
                    cargo.addFighters(itemId, -qty);
                }
            }
            case SPECIAL -> {
                if (qty > 0) {
                    removeSpecial(cargo, itemId, qty);
                } else {
                    addSpecial(cargo, itemId, -qty);
                }
            }
            case SHIP -> {
                if (qty > 0) {
                    removeMothballedShipById(cargo, itemId, submarketId);
                } else {
                    addMothballedShipFromDetail(cargo, detail, submarketId);
                }
            }
            // Hires are an availability removal on the officer manager, not a cargo delta; they route
            // through applyHireToEngine before reaching here.
            default -> { /* officers/mercs/admins */ }
        }
    }

    // ---- SPECIAL stacks (Phase 12c gap 2c) ------------------------------------------------------
    //
    // A special is identified by SpecialItemData's (id, data) pair, which its equals() compares in
    // full, and removeItems matches by equality. Reconstructing an AI core's null data as "" -- or a
    // modspec's hullmod id as null -- yields an item that looks right and cannot be removed.

    private void addSpecial(CargoAPI cargo, String itemId, int quantity) {
        if (quantity <= 0) {
            return;
        }
        cargo.addSpecial(specialData(itemId), quantity);
    }

    private void removeSpecial(CargoAPI cargo, String itemId, int quantity) {
        if (quantity <= 0) {
            return;
        }
        cargo.removeItems(CargoAPI.CargoItemType.SPECIAL, specialData(itemId), quantity);
    }

    private static SpecialItemData specialData(String itemId) {
        return new SpecialItemData(CoopMarketSync.specialId(itemId), CoopMarketSync.specialData(itemId));
    }

    // ---- Mothballed ship listings ---------------------------------------------------------------

    /**
     * Rebuilds one listed hull from its {@link CoopShipDetail}, D-mods, refit, CR and all.
     *
     * <p>The variant is always {@code clone()}d before it is touched: {@code createFleetMember} can
     * hand back a shared stock variant, and mutating that would rewrite the hull for every ship in the
     * sector using it (vanilla does the same dance in {@code ShipRecoverySpecial}). Setting the source
     * to REFIT and clearing the original-variant link is what makes the copy a standalone,
     * independently-modifiable variant rather than a view onto the stock one — and it is also what
     * D-modding does, so a captured D-hull round-trips into the same shape it came from.
     *
     * <p><b>Storage never drops a deposit (Phase 32).</b> When the rebuild throws — a hull mod, hull
     * spec or variant this client cannot resolve — a shop listing is skipped, because the worst case
     * there is one hull missing from a shelf that rerolls in 30 days. A storage locker is the
     * opposite: the ship the partner parked exists nowhere else once their engine handed it over, so
     * a failed rebuild falls back to the base variant off {@link #createBaseMember} with a WARN
     * naming the member id. A pristine hull is a loss of D-mods and CR; a skipped one is a loss of
     * the ship.
     *
     * @param submarketId which inventory this listing is going into, which is what decides the
     *                    failure policy above. Passed down rather than re-derived: by the time the
     *                    cargo is in hand there is no way to ask it which submarket it belongs to.
     */
    private void addMothballedShipFromDetail(CargoAPI cargo, String encodedDetail, String submarketId) {
        boolean isStorage = Submarkets.SUBMARKET_STORAGE.equals(submarketId);
        if (encodedDetail == null || encodedDetail.isEmpty()) {
            // Phase 32 (ship-detail P0-1): a SHIP line with no blob names a hull that exists on the
            // sender and cannot be built here. Silent before; on a locker it is a ship that just
            // failed to arrive, so it is named.
            CoopLog.warn(CoopCampaignReplicator.class, "Coop ship listing carries no detail blob;"
                    + " nothing to rebuild submarket=" + submarketId
                    + (isStorage ? " (a stored hull did not make the trip)" : ""));
            return;
        }
        CoopShipDetail detail;
        try {
            detail = CoopShipDetail.decode(encodedDetail);
        } catch (RuntimeException ex) {
            // Nothing to fall back to: without a decoded detail there is not even a member id or a
            // hull to name, so this is a loss on both paths and the WARN is all that can be done.
            CoopLog.warn(CoopCampaignReplicator.class, "Malformed ship detail blob; listing skipped"
                    + " submarket=" + submarketId, ex);
            return;
        }
        FleetDataAPI ships = mothballedShips(cargo);
        if (ships == null) {
            return;
        }
        // Phase 32 (P1-2/P1-3 backstop): never let one id name two hulls in one roster. A duplicate
        // delivery, or a snapshot that re-lists a hull the reconcile already kept, would otherwise
        // add a second member under the same id -- and a withdrawal removes the *first* match, so
        // the twin stays in the locker forever and is re-published on every snapshot.
        if (rosterHolds(ships, detail.memberId())) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop ship listing member=" + detail.memberId()
                    + " is already in the " + submarketId + " roster; the duplicate add is skipped");
            return;
        }
        try {
            FleetMemberAPI member = createBaseMember(detail);
            if (member == null) {
                return;
            }
            applyShipDetail(member, detail);
            ships.addFleetMember(member);
        } catch (RuntimeException | LinkageError ex) {
            // A variant, hull spec or hull mod this client cannot resolve (a mod mismatch): never
            // crash the whole snapshot apply over one listing.
            if (!isStorage) {
                CoopLog.warn(CoopCampaignReplicator.class, "Could not rebuild mothballed ship member="
                        + detail.memberId() + " variant=" + detail.baseVariantId()
                        + "; shop listing skipped", ex);
                return;
            }
            CoopLog.warn(CoopCampaignReplicator.class, "Could not rebuild stored ship member="
                    + detail.memberId() + " variant=" + detail.baseVariantId()
                    + " at full fidelity; storing its base variant instead so the deposit is not lost",
                    ex);
            addBaseVariantToStorage(ships, detail);
        }
    }

    /**
     * Storage fallback for a hull whose full-fidelity rebuild threw: the plain base member, with the
     * CR and hull damage from the detail if that much of it was readable. Refit, D-mods, weapon
     * groups, modules and name are gone — the player gets a base-loadout hull back instead of their
     * refitted one — but the ship is still there, at the CR and hull it went in with, which is the
     * property a locker has to keep.
     *
     * <p>Hull fraction rides this path as well as the full rebuild: it is one setter on the status
     * the factory already derived, and leaving it out returned a battered ship at full hull, which is
     * a silent gift rather than a documented loss. No stats update is run because there is nothing to
     * run one for — the base member comes out of {@code createFleetMember} with its variant already
     * installed and its statuses already counted, so unlike the full rebuild there is no
     * {@code setVariant} call whose ordering the hull write has to follow.
     *
     * <p>Static and package-private for the same reason {@link #applyShipDetail} is: it uses no
     * instance state, and the failure policy it implements is worth pinning in a unit test against a
     * stubbed factory rather than only through a whole snapshot apply.
     */
    static void addBaseVariantToStorage(FleetDataAPI ships, CoopShipDetail detail) {
        try {
            FleetMemberAPI member = createBaseMember(detail);
            if (member == null) {
                CoopLog.warn(CoopCampaignReplicator.class, "Stored ship member=" + detail.memberId()
                        + " names neither a resolvable variant nor a resolvable hull on this client;"
                        + " the deposit is lost");
                return;
            }
            if (detail.memberId().isEmpty()) {
                // Same guard as applyShipDetail, and for a worse reason on this path: stamping an
                // empty id here makes the very next captureShipDetail drop the member as "no id",
                // which deletes the deposit from the other engine's locker outright.
                CoopLog.warn(CoopCampaignReplicator.class, "Stored ship variant="
                        + detail.baseVariantId() + " arrived with no member id; keeping the locally"
                        + " generated one, so a later per-member delta cannot address this listing");
            } else {
                member.setId(detail.memberId());
            }
            // S5-B guard: same contract as applyShipDetail's — a stored hull, never a live fleet.
            CoopOwnFleetProbe.noteWrite(member, "replicator.storeBaseVariant");
            if (member.getRepairTracker() != null) {
                member.getRepairTracker().setMothballed(true);
                member.getRepairTracker().setCR(detail.baseCR());
            }
            if (member.getStatus() != null) {
                member.getStatus().setHullFraction(detail.hullFraction());
            }
            ships.addFleetMember(member);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Could not store even the base variant of"
                    + " member=" + detail.memberId() + "; the deposit is lost", ex);
        }
    }

    /**
     * The fleet member a rebuilt listing starts from, or null when even the hull cannot be resolved.
     *
     * <p><b>Why the variant id is not enough on its own.</b> A variant id only names a spec while the
     * variant is a stock one. A ship the player refitted before selling it back carries a runtime
     * variant id that exists on that member and nowhere else, so
     * {@code createFleetMember(SHIP, thatId)} throws on the receiving client and the listing used to
     * be dropped outright — i.e. the seller's hull disappeared from the shared shelf at the next
     * snapshot, which is worse than the pristine-rebuild gap this codec was written to close. Vanilla
     * hits the same wall and answers it the same way ({@code impl/campaign/CoreScript.java:639-641}
     * falls back off {@code isStockVariant()}).
     *
     * <p>The empty variant off the hull spec is the backstop rather than {@code getOriginalVariant()}
     * because that one is documented "may or may not be set". Nothing is lost by starting from empty:
     * every field that makes the listing itself — hull spec, perma/s/refit/suppressed mods, weapons,
     * wings, vents, caps, CR — is re-applied on top by the caller regardless of what it starts from.
     */
    static FleetMemberAPI createBaseMember(CoopShipDetail detail) {
        if (Global.getSettings().doesVariantExist(detail.baseVariantId())) {
            return Global.getFactory().createFleetMember(FleetMemberType.SHIP, detail.baseVariantId());
        }
        ShipHullSpecAPI hull = hullSpecOrNull(detail.hullSpecId());
        if (hull == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop ship listing member=" + detail.memberId()
                    + " names neither a known variant (" + detail.baseVariantId()
                    + ") nor a known hull (" + detail.hullSpecId() + "); skipped");
            return null;
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop ship listing member=" + detail.memberId()
                + " rebuilt from an empty " + hull.getHullId() + " variant (custom variant id "
                + detail.baseVariantId() + " is not a spec on this client)");
        return Global.getFactory().createFleetMember(FleetMemberType.SHIP,
                Global.getSettings().createEmptyVariant(detail.baseVariantId(), hull));
    }

    /**
     * The hull spec for {@code hullId}, or null when this client does not have it.
     *
     * <p>{@code SettingsAPI.getHullSpec} <em>throws</em> for an unknown id rather than returning
     * null, so every one of this file's "the hull did not resolve" branches — the one that names the
     * hull in a WARN, the D-hull swap that leaves the spec alone, the module fallback that keeps the
     * base variant's module — was unreachable: the throw escaped past them into the caller's blanket
     * catch, and the diagnostic that says which hull is missing never printed. Catching here is what
     * makes those branches the ones that actually run. An empty id is "no hull named", not a lookup.
     */
    private static ShipHullSpecAPI hullSpecOrNull(String hullId) {
        if (hullId == null || hullId.isEmpty()) {
            return null;
        }
        try {
            return Global.getSettings().getHullSpec(hullId);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.debug(CoopCampaignReplicator.class, "Coop ship listing names hull " + hullId
                    + ", which this client cannot resolve");
            return null;
        }
    }

    /**
     * The stock variant for {@code variantId}, or null when this client cannot resolve it. Same
     * argument as {@link #hullSpecOrNull}: {@code doesVariantExist} is asked first, but the lookup
     * itself is not documented to be total, and a modded spec loader that throws must degrade to the
     * next fallback rather than sink the listing.
     */
    private static ShipVariantAPI stockVariantOrNull(String variantId) {
        if (variantId == null || variantId.isEmpty()) {
            return null;
        }
        try {
            return Global.getSettings().doesVariantExist(variantId)
                    ? Global.getSettings().getVariant(variantId) : null;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.debug(CoopCampaignReplicator.class, "Coop ship listing names variant " + variantId
                    + ", which this client cannot resolve");
            return null;
        }
    }

    /**
     * Writes one decoded {@link CoopShipDetail} onto a freshly created member: the refit onto a
     * private copy of its variant, then the member-level state (id, name, mothballed CR, hull).
     *
     * <p>Split out of {@link #addMothballedShipFromDetail} so the rebuild can be unit-tested against
     * a proxied member without a game factory, and because Phase 32's module support needs the
     * variant half of it to recurse.
     *
     * <p>Order matters twice. The variant is installed before the hull fraction is written, because
     * {@code setVariant(v, false, true)} runs a stats update that re-derives the member's status (and
     * for a modular hull re-counts the per-module statuses); a hull fraction written first would be
     * thrown away. And the member id is written after the variant for the same reason the original
     * code did: nothing in the variant path needs it, and a listing that arrives without one is a
     * defect worth naming rather than a silent rename.
     */
    static void applyShipDetail(FleetMemberAPI member, CoopShipDetail detail) {
        if (member == null || detail == null || member.getVariant() == null) {
            return;
        }
        ShipVariantAPI variant = member.getVariant().clone();
        variant.setSource(VariantSource.REFIT);
        variant.setOriginalVariant(null);
        applyVariantDetail(variant, detail);

        member.setVariant(variant, false, true);
        if (detail.memberId().isEmpty()) {
            // Only modules legitimately have no member id, and a module never reaches this method.
            CoopLog.warn(CoopCampaignReplicator.class, "Coop ship listing variant="
                    + detail.baseVariantId() + " arrived with no member id; keeping the locally"
                    + " generated one, so a later per-member delta cannot address this listing");
        } else {
            member.setId(detail.memberId());
        }
        if (!detail.shipName().isEmpty()) {
            member.setShipName(detail.shipName());
        }
        // S5-B guard: this writes CR, mothball state and hull onto a member that must always belong
        // to a submarket's mothballed roster, never to anyone's live fleet.
        CoopOwnFleetProbe.noteWrite(member, "replicator.applyShipDetail");
        if (member.getRepairTracker() != null) {
            member.getRepairTracker().setMothballed(true);
            member.getRepairTracker().setCR(detail.baseCR());
        }
        if (member.getStatus() != null) {
            // Phase 32: a locker has to hand a damaged ship back damaged. Base CR is the repair
            // tracker's; hull damage is the status's, and nothing else on the wire carries it.
            member.getStatus().setHullFraction(detail.hullFraction());
            applyModuleHullFractions(member, variant, detail);
        }
    }

    /**
     * Writes each module's hull damage back onto the member's indexed statuses.
     *
     * <p>The index-to-slot mapping is not documented on {@code FleetMemberStatusAPI}, but the engine's
     * own callers pin it down and all agree: status 0 is the ship's own hull and status {@code i > 0}
     * is {@code member.getVariant().getModuleSlots().get(i - 1)}
     * ({@code api_src/.../BattleAutoresolverPluginImpl.java:482-486}, which also throws when
     * {@code getNumStatuses() - 1} exceeds the module-slot count;
     * {@code api_src/.../econ/impl/OrbitalStation.java:499-503};
     * {@code api_src/.../FleetEncounterContext.java:1853}). So the mapping is determinable and a
     * stored station's battered modules can come back battered instead of pristine.
     *
     * <p>Runs after {@code setVariant(v, false, true)} because that is what re-counts the statuses
     * for the modules this rebuild just hung on. Only modules directly on the member have an index;
     * a module of a module does not, and stays at full hull (accepted limitation, and vanilla's
     * deepest modular hull is one level). A throw here is caught rather than propagated: losing the
     * per-module damage is a fidelity gap, while letting it escape would send the whole listing into
     * the storage fallback and lose the refit as well.
     */
    private static void applyModuleHullFractions(FleetMemberAPI member, ShipVariantAPI variant,
                                                 CoopShipDetail detail) {
        if (detail.modules().isEmpty()) {
            return;
        }
        try {
            List<String> slots = orEmptyList(variant.getModuleSlots());
            int statuses = member.getStatus().getNumStatuses();
            for (int i = 0; i < slots.size(); i++) {
                CoopShipDetail module = detail.modules().get(slots.get(i));
                if (module == null) {
                    continue;
                }
                if (i + 1 >= statuses) {
                    CoopLog.warn(CoopCampaignReplicator.class, "Coop ship listing member="
                            + detail.memberId() + " module slot=" + slots.get(i) + " has no status"
                            + " index (" + statuses + " status(es) for " + slots.size()
                            + " module slot(s)); its hull damage is lost");
                    continue;
                }
                member.getStatus().setHullFraction(i + 1, module.hullFraction());
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Could not restore module hull damage for"
                    + " listing member=" + detail.memberId(), ex);
        }
    }

    /**
     * The variant half of the rebuild, applied in place to a variant the caller already cloned and
     * marked REFIT. Recurses for module slots, which is why it takes a variant rather than a member:
     * a module is a {@code ShipVariantAPI} hanging off its parent, with no fleet member of its own.
     *
     * <p><b>The apply is total, not additive.</b> Everything the blob owns — hull mods in all four
     * flavours, weapons and fighter bays — is cleared off the base variant first. It has to be:
     * {@link #createBaseMember} hands back the <em>stock</em> variant whenever the captured variant
     * id is a real spec, and a stock variant arrives with its own hull mods and wings already fitted
     * ({@code drover_Strike} carries {@code missleracks} and two wings). That id survives a refit —
     * {@code DModManager.setDHull} swaps the hull spec and sets VariantSource.REFIT but leaves
     * {@code hullVariantId} alone — so the stock branch is reachable for a ship that is anything but
     * pristine, and an additive apply handed the owner back a hull mod they had stripped and a wing
     * they had sold.
     */
    private static void applyVariantDetail(ShipVariantAPI variant, CoopShipDetail detail) {
        if (!detail.hullSpecId().isEmpty() && variant.getHullSpec() != null
                && !detail.hullSpecId().equals(variant.getHullSpec().getHullId())) {
            // The D-hull swap: DModManager.setDHull replaces the hull spec outright, so a listing
            // whose id says "hound" but whose spec says "hound_dhull" only survives if we do too.
            ShipHullSpecAPI swapped = hullSpecOrNull(detail.hullSpecId());
            if (swapped == null) {
                CoopLog.warn(CoopCampaignReplicator.class, "Coop ship listing member="
                        + detail.memberId() + " names hull spec " + detail.hullSpecId()
                        + ", which this client cannot resolve; keeping "
                        + variant.getHullSpec().getHullId());
            } else {
                variant.setHullSpecAPI(swapped);
            }
        }
        clearVariantForRebuild(variant);
        for (String modId : detail.permaMods()) {
            variant.addPermaMod(modId, detail.sMods().contains(modId));
        }
        for (String modId : detail.suppressedMods()) {
            // After the perma-mods, not before: the two lists are disjoint in vanilla
            // (DModManager.removeDMod does removePermaMod + addSuppressedMod), but a third-party mod
            // can produce an overlap, and a mod the owner had suppressed must come back suppressed.
            // Resolving the overlap the other way handed back a live hull mod.
            variant.addSuppressedMod(modId);
        }
        for (String modId : detail.refitMods()) {
            variant.addMod(modId);
        }
        for (String modId : detail.sModdedBuiltIns()) {
            // Built-ins are already installed; s-modding one is an addPermaMod with the s-mod flag
            // (there is no dedicated setter, and the returned set is not documented as live). Best
            // effort: a built-in that fails to read back as s-modded is a small stat difference on
            // a shop hull, not a broken listing.
            //
            // Accepted limitation: addPermaMod also inserts the id into getPermaMods(), so the next
            // capture of this member carries it in permaMods where the deposited one did not. Stable
            // after one cycle, but the mod set on the wire is not byte-identical to the deposit; see
            // the accepted-limitations list on CoopShipDetail.
            try {
                variant.addPermaMod(modId, true);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.debug(CoopCampaignReplicator.class,
                        "Could not mark built-in hull mod as s-modded: " + modId);
            }
        }
        for (Map.Entry<String, String> weapon : detail.weapons().entrySet()) {
            variant.addWeapon(weapon.getKey(), weapon.getValue());
        }
        for (Map.Entry<String, String> wing : detail.wings().entrySet()) {
            variant.setWingId(Integer.parseInt(wing.getKey()), wing.getValue());
        }
        variant.setNumFluxVents(detail.vents());
        variant.setNumFluxCapacitors(detail.caps());
        if (!detail.displayName().isEmpty()) {
            // A player-renamed variant ("Elite", or whatever the owner typed in the refit screen).
            variant.setVariantDisplayName(detail.displayName());
        }
        applyWeaponGroups(variant, detail);
        applyModules(variant, detail);
    }

    /**
     * Empties everything {@link #applyVariantDetail} is about to write, so the blob is the whole
     * answer rather than an overlay on whatever the base variant happened to carry.
     *
     * <p>All three mod clears are needed and none of them subsumes another:
     * {@code clearHullMods()} is documented not to touch built-ins <em>or</em> perma-mods
     * ({@code ShipVariantAPI.java:31-33}), so D-mods survive it, and suppressed mods are a third
     * list again. Built-in hull mods come off the hull spec rather than the variant, so nothing here
     * can strip them — which is what we want, since the blob does not carry them either.
     *
     * <p>Fighter bays are cleared with {@code setWingId(i, null)} across every bay index, which is
     * vanilla's own idiom and is safe on a built-in bay: {@code FleetEncounterContext.java:1841}
     * calls it in a loop with the comment "won't clear out built-in wings". The capture skips a
     * built-in bay for the same reason ({@code captureVariantDetail}), so the two sides agree on
     * which bays the blob owns.
     */
    private static void clearVariantForRebuild(ShipVariantAPI variant) {
        variant.clearHullMods();
        variant.clearPermaMods();
        variant.clearSuppressedMods();
        int bays = orEmptyList(variant.getWings()).size();
        for (int i = 0; i < bays; i++) {
            variant.setWingId(i, null);
        }
        for (String slotId : new ArrayList<>(orEmptyList(variant.getNonBuiltInWeaponSlots()))) {
            variant.clearSlot(slotId);
        }
    }

    /**
     * Restores the owner's firing groups, or leaves vanilla's autogenerated ones when the blob has
     * none (an older listing, or a hull whose owner never touched the groups).
     *
     * <p><b>A group index is part of the loadout.</b> Groups are what the player's 1-5 keys are bound
     * to, so a group that loses every slot is still added — empty — rather than skipped, because
     * skipping it shifts every later group down one and silently rebinds the owner's firing keys.
     * Vanilla drops such a group ({@code api_src/.../CoreAutofitPlugin.java:534}), but vanilla is
     * autofitting, where the player expects a new loadout; here they stored a ship and withdrew the
     * same ship. Each drop is WARNed with the group index so the divergence is visible in the log.
     *
     * <p>A slot survives when it holds a weapon <em>or</em> the hull spec lists it as a built-in one.
     * The built-in half matters because {@code getNonBuiltInWeaponSlots} never captures built-ins
     * ({@code ShipVariantAPI.java:45-49}) while vanilla's own variant data puts them in groups —
     * {@code onslaught_Standard} group 0 is the two built-in TPCs — so filtering on
     * {@code getWeaponId} alone dropped the entire TPC group off an Onslaught rebuilt from an empty
     * hull variant.
     *
     * <p>If every group came out empty the blob told us nothing usable (a wholesale mod mismatch), so
     * we fall back to autogeneration rather than ship a variant of nothing but empty groups.
     */
    private static void applyWeaponGroups(ShipVariantAPI variant, CoopShipDetail detail) {
        List<CoopShipDetail.WeaponGroup> groups = detail.weaponGroups();
        if (groups.isEmpty()) {
            variant.autoGenerateWeaponGroups();
            return;
        }
        List<WeaponGroupSpec> live = variant.getWeaponGroups();
        if (live == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop ship listing member=" + detail.memberId()
                    + " has weapon groups but the variant exposes none; autogenerating instead");
            variant.autoGenerateWeaponGroups();
            return;
        }
        int nonEmpty = 0;
        try {
            live.clear();
            for (int index = 0; index < groups.size(); index++) {
                CoopShipDetail.WeaponGroup group = groups.get(index);
                WeaponGroupSpec spec = new WeaponGroupSpec(group.alternating()
                        ? WeaponGroupType.ALTERNATING : WeaponGroupType.LINKED);
                spec.setAutofireOnByDefault(group.autofire());
                for (String slotId : group.slots()) {
                    if (slotHoldsAWeapon(variant, slotId)) {
                        spec.addSlot(slotId);
                    }
                }
                if (spec.getSlots().isEmpty()) {
                    CoopLog.warn(CoopCampaignReplicator.class, "Coop ship listing member="
                            + detail.memberId() + " weapon group " + index + " of " + groups.size()
                            + ": none of its " + group.slots().size() + " slot(s) hold a weapon on"
                            + " this client; adding it empty so the later groups keep their indices");
                } else {
                    nonEmpty++;
                }
                variant.addWeaponGroup(spec);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Could not apply weapon groups to listing member="
                    + detail.memberId() + "; autogenerating instead", ex);
            variant.autoGenerateWeaponGroups();
            return;
        }
        if (nonEmpty == 0) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop ship listing member=" + detail.memberId()
                    + " carried " + groups.size() + " weapon group(s) but none of their slots hold a"
                    + " weapon on this client; autogenerating instead");
            live.clear();
            variant.autoGenerateWeaponGroups();
        }
    }

    /**
     * Whether {@code slotId} is a slot the rebuilt variant can put in a firing group: one that holds
     * a fitted weapon, or one the hull spec fills itself ({@code ShipHullSpecAPI.java:224}).
     */
    private static boolean slotHoldsAWeapon(ShipVariantAPI variant, String slotId) {
        if (variant.getWeaponId(slotId) != null) {
            return true;
        }
        ShipHullSpecAPI hull = variant.getHullSpec();
        Map<String, String> builtIn = hull == null ? null : hull.getBuiltInWeapons();
        return builtIn != null && builtIn.containsKey(slotId);
    }

    /**
     * Rebuilds each module of a modular hull from its nested detail and hangs it back on the parent.
     *
     * <p>Phase 12c left this as an accepted gap and a shop could live with it; a shared storage
     * locker cannot, because a stored Prometheus Mk.II or a captured station came back with pristine
     * modules. Each module is a full {@link CoopShipDetail} in its own right, so the same
     * {@link #applyVariantDetail} runs on it — including its own modules, should a mod nest them.
     *
     * <p>A module that cannot be rebuilt is logged and left as whatever the base variant put in that
     * slot, which is the pre-Phase-32 behaviour for that one module rather than a lost ship.
     */
    private static void applyModules(ShipVariantAPI variant, CoopShipDetail detail) {
        if (detail.modules().isEmpty()) {
            return;
        }
        for (Map.Entry<String, CoopShipDetail> entry : detail.modules().entrySet()) {
            String slotId = entry.getKey();
            CoopShipDetail module = entry.getValue();
            try {
                ShipVariantAPI moduleVariant = baseModuleVariant(variant, slotId, module);
                if (moduleVariant == null) {
                    CoopLog.warn(CoopCampaignReplicator.class, "Coop ship listing member="
                            + detail.memberId() + " module slot=" + slotId + " names neither a known"
                            + " variant (" + module.baseVariantId() + ") nor a known hull ("
                            + module.hullSpecId() + "); left as the base variant's module");
                    continue;
                }
                moduleVariant.setSource(VariantSource.REFIT);
                moduleVariant.setOriginalVariant(null);
                applyVariantDetail(moduleVariant, module);
                variant.setModuleVariant(slotId, moduleVariant);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Could not rebuild module slot=" + slotId
                        + " of listing member=" + detail.memberId(), ex);
            }
        }
    }

    /**
     * A private, modifiable variant to build one module on, or null when nothing resolves.
     *
     * <p>Preference order is the same argument as {@link #createBaseMember}: the module the base
     * variant already put in that slot when it is the same variant (no lookup needed, and it is
     * already the right hull), then the stock variant by id, then that slot's existing module
     * whatever it is, then an empty variant off the hull spec. Always a {@code clone()} — vanilla's
     * own module refit does the same ({@code CoreAutofitPlugin.java:305-323}), because
     * {@code getModuleVariant} can hand back a shared stock variant and mutating it would rewrite
     * that module for every ship in the sector.
     */
    private static ShipVariantAPI baseModuleVariant(ShipVariantAPI parent, String slotId,
                                                    CoopShipDetail module) {
        ShipVariantAPI existing = parent.getModuleVariant(slotId);
        if (existing != null && module.baseVariantId().equals(existing.getHullVariantId())) {
            return existing.clone();
        }
        ShipVariantAPI stock = stockVariantOrNull(module.baseVariantId());
        if (stock != null) {
            return stock.clone();
        }
        if (existing != null) {
            return existing.clone();
        }
        ShipHullSpecAPI hull = hullSpecOrNull(module.hullSpecId());
        return hull == null ? null
                : Global.getSettings().createEmptyVariant(module.baseVariantId(), hull);
    }

    /** Legacy variant-id path, still used by cargo pods (which key contents by variant id). */
    private void addMothballedShipsByVariant(CargoAPI cargo, String variantId, int count) {
        FleetDataAPI ships = mothballedShips(cargo);
        if (ships == null || variantId == null) {
            return;
        }
        for (int i = 0; i < count; i++) {
            try {
                cargo.addMothballedShip(FleetMemberType.SHIP, variantId, null);
            } catch (RuntimeException | LinkageError ex) {
                // Variant not resolvable on this client (e.g. a custom autofit variant); skip it
                // rather than crash. Stock variants reconstruct cleanly; this is the documented gap.
                CoopLog.warn(CoopCampaignReplicator.class, "Could not add mothballed ship variant="
                        + variantId, ex);
                return;
            }
        }
    }

    /** True when this roster already holds a member the wire id names ({@link CoopMemberIds}). */
    private boolean rosterHolds(FleetDataAPI ships, String wireMemberId) {
        if (ships == null || wireMemberId == null || wireMemberId.isEmpty()) {
            return false;
        }
        String localPlayerId = session.localPlayerId();
        for (FleetMemberAPI member : ships.getMembersListCopy()) {
            if (CoopMemberIds.matchesLocal(wireMemberId, memberIdOf(member), localPlayerId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Removes the listing this wire member id names. There is no {@code getMemberWithId}, so the
     * members list is scanned, and the match is {@link CoopMemberIds#matchesLocal} rather than
     * {@code equals}: the receiving engine's rebuilt member carries the wire id verbatim, but the
     * <em>originating</em> engine still holds the real ship under its own local id.
     *
     * <p>Phase 32 (P2-7): the roster is reached through {@link #mothballedShips(CargoAPI)} and a
     * null one falls through to the WARN below rather than returning silently. A withdrawal arriving
     * at a locker that has never held a ship on this engine is precisely the drift the WARN exists
     * to name, and it was the one case that produced no log at all.
     */
    private void removeMothballedShipById(CargoAPI cargo, String memberId, String submarketId) {
        if (memberId == null) {
            return;
        }
        FleetDataAPI ships = mothballedShips(cargo);
        String localPlayerId = session.localPlayerId();
        if (ships != null) {
            for (FleetMemberAPI member : ships.getMembersListCopy()) {
                if (CoopMemberIds.matchesLocal(memberId, memberIdOf(member), localPlayerId)) {
                    ships.removeFleetMember(member);
                    return;
                }
            }
        }
        // A withdrawal that matches nothing (Phase 32): the two lockers have drifted, which the next
        // MARKET_OPEN corrects by replacing the guest's copy wholesale. Named loudly because on
        // storage it means the partner is holding a ship this engine believes it still has.
        CoopLog.warn(CoopCampaignReplicator.class,
                "Coop ship delta: no mothballed listing with member id=" + memberId
                        + " in submarket=" + submarketId + "; the next snapshot corrects it");
    }

    /**
     * The mothballed-ship roster, materializing it if the cargo has never held one.
     * {@code getMothballedShips()} returns null until {@code initMothballedShips} has run, and a
     * snapshot that lands on a fresh cargo would otherwise silently drop every ship listing.
     */
    private FleetDataAPI mothballedShips(CargoAPI cargo) {
        FleetDataAPI ships = cargo.getMothballedShips();
        if (ships != null) {
            return ships;
        }
        try {
            cargo.initMothballedShips(Factions.NEUTRAL);
            return cargo.getMothballedShips();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Could not init mothballed ship storage", ex);
            return null;
        }
    }

    /**
     * Empties a <em>shop</em>'s ship shelf before the host's roll is added back.
     *
     * <p><b>Never call this on {@code storage}.</b> A shop shelf rerolls in 30 days; a locker holds
     * the only copy of a hull that exists. See {@link #reconcileStoredHulls} for what storage does
     * instead, and {@link #applySnapshotToEngine} for why the difference is load-bearing.
     */
    private void clearMothballedShips(CargoAPI cargo) {
        FleetDataAPI ships = cargo.getMothballedShips();
        if (ships == null) {
            return;
        }
        for (FleetMemberAPI member : ships.getMembersListCopy()) {
            ships.removeFleetMember(member);
        }
    }

    // ---- World deltas (salvage / explore / construct / parley) --------------------------------

    /** Report a guest-driven world mutation up to the host (and let the host integrate it). */
    public void reportWorldDelta(CoopWorldDelta delta) {
        if (!isActive() || delta == null) {
            return;
        }
        send(CoopMessages.worldDelta(session.sessionId(), service.nextSeq(), now(),
                delta.entityId(), delta.kind().name(), delta.consumed(),
                delta.newStateJson(), delta.actingPlayerId()));
    }

    // ---- Phase 24 M1: colony raids + bombardments ----------------------------------------------

    @Override
    public boolean shouldCaptureRaidOutcome() {
        // The replay guard is load-bearing here, not defensive: applying a remote outcome re-drives
        // the same vanilla effects, and without the guard the applier's own listener would capture
        // them as a fresh act and bounce it back.
        return isActive() && !replayGuard.isReplaying();
    }

    @Override
    public String raidActingPlayerId() {
        return session.localPlayerId();
    }

    /**
     * Either player finished a raid or bombardment locally. Vanilla already applied it here, so this
     * only reports it; the ledger entry taken now is what makes the host's rebroadcast a no-op when
     * it comes back.
     */
    @Override
    public void onRaidOutcomeCaptured(CoopRaidOutcomeSync.Outcome outcome) {
        if (outcome == null || !isActive()) {
            return;
        }
        if (!raidLedger.apply(outcome)) {
            return;
        }
        send(CoopMessages.raidResult(session.sessionId(), service.nextSeq(), now(), outcome.encode()));
        CoopLog.info(CoopCampaignReplicator.class, "Coop captured RAID_RESULT " + outcome.kind()
                + " market=" + outcome.marketId() + " id=" + outcome.outcomeId()
                + " industries=" + outcome.industries().size()
                + " deficits=" + outcome.deficits().size() + " deciv=" + outcome.decivilized());
    }

    /**
     * <p><b>Why the deciv call lives here and not in {@link CoopRaidOutcomeSync}.</b> A saturation
     * bombardment that wipes a colony out is resolved entirely inside vanilla's {@code MarketCMD} on
     * whichever client ran the dialog — {@code DecivTracker.decivilize(market, true)} at
     * {@code MarketCMD.java:2638}, then {@code reportSaturationBombardmentFinished} at {@code :2652}.
     * On a <em>guest</em> that produces no {@code DECIV} world-delta at all (the deciv capture is
     * host-gated by design), so {@code RAID_RESULT} is the only report that leaves, and it has to be
     * self-sufficient: without this the host kept a colony the guest had already deleted and the
     * guest's next reconnect failed the world fingerprint. {@link CoopRaidOutcomeSync} stays
     * engine-free apart from the market writes it already owns, so the engine call belongs here.
     *
     * <p><b>Deliberately outside the replay guard.</b> {@code decivilizeMarket} is what makes the
     * host's own {@code ColonyDecivListener} fire, which is what broadcasts the normal host
     * {@code DECIV} delta onward — inert on the guest that already decivilized (its market is gone
     * from the economy), and the only thing that would reach a third client. The guard would swallow
     * that capture. It cannot echo back as a {@code RAID_RESULT} either: decivilizing fires no
     * hostile-act listener, and the raid ledger already holds this outcome.
     */
    private void handleRaidResult(CoopMessages.Message message) {
        CoopRaidOutcomeSync.Outcome outcome = CoopRaidOutcomeSync.decode(
                CoopMessages.requiredPayloadString(message, "outcome"));
        boolean firstApply = raidLedger.apply(outcome);
        if (firstApply) {
            replayGuard.begin();
            try {
                CoopRaidOutcomeSync.applyToEngine(outcome);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply RAID_RESULT", ex);
            } finally {
                replayGuard.end();
            }
            if (outcome.decivilized()) {
                try {
                    decivilizeMarket(outcome.marketId(), true, "RAID_RESULT");
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopCampaignReplicator.class,
                            "Failed to decivilize for RAID_RESULT market=" + outcome.marketId(), ex);
                }
            }
        }
        // The host owns the canonical market: it integrates the guest's report and rebroadcasts so
        // both clients converge. The originator's ledger entry kills the echo.
        if (isHost() && isActive()) {
            send(CoopMessages.raidResult(session.sessionId(), service.nextSeq(), now(),
                    outcome.encode()));
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop RAID_RESULT " + outcome.kind() + " market="
                + outcome.marketId() + " id=" + outcome.outcomeId() + " firstApply=" + firstApply);
    }

    // ---- Phase 24 M2: colony lifecycle ---------------------------------------------------------

    @Override
    public boolean shouldCaptureColonyLifecycle() {
        // Same reasoning as shouldCaptureRaidOutcome: applying a remote COLONY_FOUNDED re-drives the
        // market mutations locally, and without the guard our own listener would report them as a
        // fresh colonization and bounce it back.
        return isActive() && !replayGuard.isReplaying();
    }

    @Override
    public String colonyActingPlayerId() {
        return session.localPlayerId();
    }

    /**
     * Either player founded or abandoned a colony locally. Vanilla already did the work here, so this
     * only reports it; the ledger entry taken now is what makes the host's rebroadcast a no-op when it
     * comes back.
     */
    @Override
    public void onColonyLifecycleCaptured(CoopColonySync.Event event) {
        if (event == null || !isActive()) {
            return;
        }
        if (!colonyLedger.apply(event)) {
            return;
        }
        if (event.kind() == CoopColonySync.Kind.FOUNDED) {
            // Phase 21 stats. Dedup guarantee: the colonyLedger.apply() above is the same gate that
            // stops the host's rebroadcast echoing back into this method, so one founding counts once
            // whichever client did it.
            tally(sink -> sink.onColonyFounded(session.localPlayerId()));
        }
        send(event.kind() == CoopColonySync.Kind.FOUNDED
                ? CoopMessages.colonyFounded(session.sessionId(), service.nextSeq(), now(), event.encode())
                : CoopMessages.colonyAbandoned(session.sessionId(), service.nextSeq(), now(), event.encode()));
        CoopLog.info(CoopCampaignReplicator.class, "Coop captured COLONY_" + event.kind()
                + " planet=" + event.planetId() + " market=" + event.marketId()
                + " id=" + event.eventId() + " name=" + event.name() + " size=" + event.size()
                + " industries=" + event.industries().size());
    }

    /**
     * Per-frame drain of pending colonizations. Founding is snapshotted one frame after vanilla
     * reports it, so the colony is definitely finished before it is read — see
     * {@link CoopColonySync.ColonizationCapture}.
     */
    public void tickColonyLifecycle() {
        if (colonyCapture == null || !isActive()) {
            return;
        }
        try {
            colonyCapture.drainPending();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to drain coop colonizations", ex);
        }
    }

    private void handleColonyLifecycle(CoopMessages.Message message) {
        CoopColonySync.Event event = CoopColonySync.decode(
                CoopMessages.requiredPayloadString(message, "colony"));
        boolean firstApply = colonyLedger.apply(event);
        if (firstApply && event.kind() == CoopColonySync.Kind.FOUNDED) {
            // Phase 21 stats, same ledger and same guarantee as onColonyLifecycleCaptured: this is
            // the peer's founding arriving once, credited to the peer.
            tally(sink -> sink.onColonyFounded(event.actingPlayerId()));
        }
        if (firstApply) {
            replayGuard.begin();
            try {
                CoopColonySync.applyToEngine(event);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply COLONY_" + event.kind(), ex);
            } finally {
                replayGuard.end();
            }
        }
        // The host owns the canonical world: it integrates the guest's report and rebroadcasts so both
        // clients converge. The originator's ledger entry kills the echo.
        if (isHost() && isActive()) {
            send(event.kind() == CoopColonySync.Kind.FOUNDED
                    ? CoopMessages.colonyFounded(session.sessionId(), service.nextSeq(), now(), event.encode())
                    : CoopMessages.colonyAbandoned(session.sessionId(), service.nextSeq(), now(), event.encode()));
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop COLONY_" + event.kind() + " planet="
                + event.planetId() + " id=" + event.eventId() + " firstApply=" + firstApply);
    }

    // ---- Phase 24 M3: colony management --------------------------------------------------------

    /**
     * The local player left a colony screen. Ships the whole post-close management state when it
     * differs from the open-time baseline, and nothing at all when it does not — which is the common
     * case, because a player docks at their own colony to trade far more often than to build.
     */
    private void reportColonyMgmtOnClose(MarketAPI market) {
        sendColonyMgmt(colonyMgmtDiff.onClosed(session.localPlayerId(), market), "close");
    }

    /**
     * Phase 24 M3 change poll: the primary management capture.
     *
     * <p>Runs on every client, not just the host: either player can edit either colony (the two shared
     * a faction), and the channel has always been bidirectional. Divergence is not a risk here because
     * the payload is absolute and the {@link CoopColonyManagement.Poll} only speaks when the local
     * content actually moved off what the peer last confirmed.
     */
    public void tickColonyManagement() {
        if (!isActive()) {
            return;
        }
        long nowMillis = now();
        if (nowMillis - lastColonyMgmtPollMillis < COLONY_MGMT_POLL_INTERVAL_MILLIS) {
            return;
        }
        lastColonyMgmtPollMillis = nowMillis;
        try {
            // Before the capture, not after: a retry that succeeds marks the market synced, so the
            // poll below sees a market that is in step rather than one still suppressed.
            retryPendingColonyMgmtApplies();
            for (CoopColonyManagement.State state
                    : colonyMgmtPoll.poll(session.localPlayerId(), playerColonies(), isHost())) {
                sendColonyMgmt(state, "poll");
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to poll colony management state", ex);
        }
        try {
            colonyGrowth.tick();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to poll colony growth", ex);
        }
        try {
            colonyDamage.tick();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to poll colony damage", ex);
        }
    }

    /**
     * Archon track, every frame: the shared faction state (blueprints, saved designs, custom
     * production, administrators) on the colony-management cadence, plus two per-frame duties that
     * must not wait for it: putting back a held gathering point, and splitting an engine-aborted
     * construction refund. Timed with the colony-management section, its nearest neighbour.
     */
    public void tickFactionShare() {
        productionHold.release();
        if (!isActive()) {
            return;
        }
        constructionRefunds.tick(colonyScreenOpenOrPaused());
        long nowMillis = now();
        if (nowMillis - lastFactionSharePollMillis < CoopFactionShare.POLL_INTERVAL_MILLIS) {
            return;
        }
        lastFactionSharePollMillis = nowMillis;
        try {
            factionShare.tick();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop faction share: poll failed", ex);
        }
    }

    /**
     * True while no engine construction can finish: the game is paused, or the local player has the
     * colony screen open (where removing a queued item is refunded by vanilla to whoever removed it).
     */
    private static boolean colonyScreenOpenOrPaused() {
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null || sector.isPaused()) {
                return true;
            }
            com.fs.starfarer.api.campaign.CampaignUIAPI ui = sector.getCampaignUI();
            return ui != null && ui.getCurrentCoreTab() == com.fs.starfarer.api.campaign.CoreUITabId.OUTPOSTS;
        } catch (RuntimeException | LinkageError ex) {
            return true;
        }
    }

    private static boolean factionRuleOn(String key) {
        try {
            return coop.config.CoopArchonMode.on(coop.config.CoopOptionsPolicy.active(), key);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /** The shared-faction state's wire, on this replicator's session. */
    private final class FactionShareLink implements CoopFactionShare.Link {
        @Override
        public boolean canSend() {
            return isActive();
        }

        @Override
        public boolean isHost() {
            return CoopCampaignReplicator.this.isHost();
        }

        @Override
        public String localPlayerId() {
            return session.localPlayerId();
        }

        @Override
        public void send(String encodedReport) {
            CoopCampaignReplicator.this.send(CoopMessages.factionShare(session.sessionId(), service.nextSeq(),
                    now(), encodedReport));
        }

        @Override
        public long nowMillis() {
            return now();
        }
    }

    /** Bridge and tests: what each shared-faction source holds. */
    public Map<String, CoopFactionShare.Summary> factionShareSummary() {
        return factionShare.summary();
    }

    /** Bridge: every saved design that is not a stock variant, as "hull|slot|variantId". */
    public List<String> savedDesignsForBridge() {
        List<String> out = new ArrayList<>();
        Map<String, List<CoopDesignShare.Slot>> designs = designEngine.designs();
        if (designs == null) {
            return out;
        }
        for (Map.Entry<String, List<CoopDesignShare.Slot>> hull : new java.util.TreeMap<>(designs).entrySet()) {
            for (int i = 0; i < hull.getValue().size(); i++) {
                CoopDesignShare.Slot slot = hull.getValue().get(i);
                if (slot.kind() == CoopDesignShare.SlotKind.CUSTOM) {
                    out.add(hull.getKey() + "|" + i + "|" + slot.variantId());
                }
            }
        }
        return out;
    }

    /** Bridge: saves a copy of a variant as a design, as the refit screen does; "hull|slot|id" or null. */
    public String saveDesignForBridge(com.fs.starfarer.api.combat.ShipVariantAPI variant) throws Throwable {
        return designEngine.saveDesign(variant);
    }

    /** Bridge: removes a saved design, as the refit screen does. */
    public boolean removeDesignForBridge(String variantId) throws Throwable {
        return designEngine.removeDesign(variantId);
    }

    /**
     * Re-drives the inbound reports whose apply failed. The case this pays for is a market caught
     * mid-teardown or mid-registration: a second or two later the same absolute state applies
     * cleanly. When the budget runs out the report is abandoned but the market stays suppressed --
     * the state this engine kept is no less stale for the retries having stopped.
     */
    private void retryPendingColonyMgmtApplies() {
        for (CoopColonyManagement.State pending : colonyMgmtPoll.pendingApplyRetries()) {
            if (applyColonyMgmt(pending)) {
                colonyMgmtPoll.markSynced(pending);
                CoopLog.info(CoopCampaignReplicator.class, "Coop COLONY_MGMT apply retry SUCCEEDED"
                        + " market=" + pending.marketId() + " id=" + pending.reportId());
            } else if (!colonyMgmtPoll.canRetryPendingApply(pending.marketId())) {
                CoopLog.warn(CoopCampaignReplicator.class, "Coop COLONY_MGMT apply GAVE UP after "
                        + CoopColonyManagement.PENDING_APPLY_ATTEMPTS + " attempts market="
                        + pending.marketId() + " id=" + pending.reportId()
                        + "; stale state stays suppressed");
            }
        }
    }

    /**
     * Every player-owned colony on the local engine. Hyperspace is excluded for the same reason the
     * orbit and skeleton scans exclude it: nothing colonizable lives there, and a market that somehow
     * reports it is not a colony either engine can reconcile.
     */
    private List<MarketAPI> playerColonies() {
        SectorAPI sector = Global.getSector();
        if (sector == null || sector.getEconomy() == null) {
            return List.of();
        }
        List<MarketAPI> colonies = new ArrayList<>();
        for (MarketAPI market : sector.getEconomy().getMarketsCopy()) {
            if (market == null || !market.isInEconomy() || !market.isPlayerOwned()
                    || market.isPlanetConditionMarketOnly()) {
                continue;
            }
            LocationAPI location = market.getContainingLocation();
            if (location == null || location.isHyperspace()) {
                continue;
            }
            colonies.add(market);
        }
        return colonies;
    }

    /**
     * One inbound report into the local engine, through the seam. Returns false when the engine kept
     * state the report replaced -- a thrown apply counts, because a report that blew up halfway is
     * exactly the case the caller must not record as synced.
     */
    private boolean applyColonyMgmt(CoopColonyManagement.State state) {
        // The partner's queue replaces ours: a queued item that leaves because of it is not an abort.
        constructionRefunds.forget(state.marketId());
        replayGuard.begin();
        try {
            return colonyMgmtApply.test(state);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply COLONY_MGMT", ex);
            return false;
        } finally {
            replayGuard.end();
        }
    }

    /**
     * The single outbound path for both capture routes, so the ledger entry that kills the host's echo
     * and the known-synced hash that stops the poll re-sending are always taken together.
     */
    private void sendColonyMgmt(CoopColonyManagement.State state, String source) {
        if (state == null || !isActive()) {
            return;
        }
        // The ledger entry taken now is what makes the host's rebroadcast a no-op when it comes back.
        if (!colonyMgmtLedger.apply(state)) {
            return;
        }
        colonyMgmtPoll.markSynced(state);
        send(CoopMessages.colonyMgmt(session.sessionId(), service.nextSeq(), now(), state.encode()));
        CoopLog.info(CoopCampaignReplicator.class, "Coop captured COLONY_MGMT market="
                + state.marketId() + " id=" + state.reportId() + " via=" + source
                + " industries=" + state.industries().size() + " queue=" + state.queue().size()
                + " freePort=" + state.freePort());
    }

    private void handleColonyMgmt(CoopMessages.Message message) {
        // Fork issue #52: the host's raid damage on player colonies; not a colony edit, routed first.
        String damage = CoopMessages.optionalPayloadString(message, CoopMessages.COLONY_DAMAGE_FIELD, null);
        if (damage != null) {
            replayGuard.begin();
            try {
                colonyDamage.receive(damage);
            } finally {
                replayGuard.end();
            }
            return;
        }
        // Fork issue #14: a colony growth report is not a colony edit either; routed first.
        String growth = CoopMessages.optionalPayloadString(message, CoopMessages.COLONY_GROWTH_FIELD, null);
        if (growth != null) {
            replayGuard.begin();
            try {
                colonyGrowth.receive(growth);
            } finally {
                replayGuard.end();
            }
            return;
        }
        // Archon track: a support fleet record rides this type under its own field, like the
        // Nexerelin record below; it is not a colony edit, so it is routed first.
        String supportFleet = CoopMessages.optionalPayloadString(message, CoopMessages.SUPPORT_FLEET_FIELD, null);
        if (supportFleet != null) {
            replayGuard.begin();
            try {
                supportFleets.receive(supportFleet, supportFleetsOn(), isHost());
            } finally {
                replayGuard.end();
            }
            return;
        }
        // Archon track: a Nexerelin action record rides this type under its own field, as the
        // shared-faction report does below; neither is a colony edit, so both are routed first.
        String nex = CoopMessages.optionalPayloadString(message, CoopMessages.NEX_ACTION_FIELD, null);
        if (nex != null) {
            if (CoopNexCompat.enabled()) {
                replayGuard.begin();
                try {
                    nexActions.receive(nex, isHost());
                } finally {
                    replayGuard.end();
                }
            } else {
                CoopLog.warn(CoopCampaignReplicator.class, "Coop dropped a Nexerelin action record: "
                        + CoopNexCompat.KEY + " is off here");
            }
            return;
        }
        // Archon track: a shared-faction report rides this type under its own field and is not a
        // colony edit at all. Routed first, so it never reaches the colony decoder.
        String share = CoopMessages.optionalPayloadString(message, CoopMessages.FACTION_SHARE_FIELD, null);
        if (share != null) {
            replayGuard.begin();
            try {
                factionShare.receive(share);
            } finally {
                replayGuard.end();
            }
            return;
        }
        CoopColonyManagement.State state = CoopColonyManagement.decode(
                CoopMessages.requiredPayloadString(message, "mgmt"));
        boolean firstApply = colonyMgmtLedger.apply(state);
        if (firstApply) {
            if (applyColonyMgmt(state)) {
                // Only now is this state what both engines hold. Marking it synced is what stops both
                // polls re-reporting an engine-driven transition that fired on both engines at once,
                // forever.
                colonyMgmtPoll.markSynced(state);
            } else {
                // The engine kept the state the peer has already moved off. Marking that synced would
                // make the next poll tick report it as a fresh change and roll their edit back, so the
                // market is suppressed until the apply lands or the engine gets there by itself.
                colonyMgmtPoll.markPendingApply(state);
                CoopLog.warn(CoopCampaignReplicator.class, "Coop COLONY_MGMT apply FAILED market="
                        + state.marketId() + " id=" + state.reportId()
                        + "; suppressing stale re-report");
            }
        }
        // A duplicate changes nothing: whatever the first delivery decided -- synced or suppressed --
        // is still the truth, and re-marking it synced here would quietly undo a suppression.
        // The host owns the canonical market: it integrates the guest's report and rebroadcasts so
        // both clients converge. The originator's ledger entry kills the echo.
        if (isHost() && isActive()) {
            send(CoopMessages.colonyMgmt(session.sessionId(), service.nextSeq(), now(), state.encode()));
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop COLONY_MGMT market=" + state.marketId()
                + " id=" + state.reportId() + " firstApply=" + firstApply);
    }

    // ---- Phase 24 M3: colony income ------------------------------------------------------------

    @Override
    public boolean shouldSplitColonyIncome() {
        return isActive() && !replayGuard.isReplaying();
    }

    /** Archon track: with one shared administrator roster, both games charge every salary. */
    @Override
    public boolean countAdminSalaries() {
        return factionRuleOn(coop.config.CoopOptionsRegistry.SHARED_ADMINS);
    }

    /**
     * A month ended locally. Both engines run the same replicated colonies and each has just paid its
     * own player the whole colony net, so each deducts the half it does not keep — no credits cross
     * the wire. See {@link CoopColonyIncome} for why a transfer would pay 150%.
     */
    @Override
    public void onColonyMonthEnd(CoopColonyIncome.MonthTotals totals) {
        if (totals == null || !isActive()) {
            return;
        }
        CoopRewardSplitter.Split split = CoopRewardSplitter.splitCredits(totals.net());
        if (split.total() != 0L) {
            long deducted = CoopColonyIncome.deductFromLocalPlayer(split.remoteShare());
            queueIncomeBanner(CoopColonyIncome.splitBanner(split));
            CoopLog.info(CoopCampaignReplicator.class, "Coop colony income split total="
                    + split.total() + " kept=" + split.localShare() + " deducted=" + deducted
                    + " colonies=" + totals.colonyCount());
        } else if (!totals.isSilent()) {
            // Colonies exist but broke even. Nothing to move and nothing worth a banner for.
            CoopLog.info(CoopCampaignReplicator.class,
                    "Coop colony month ended at break-even across " + totals.colonyCount() + " colonies");
        }
        if (isHost()) {
            send(CoopMessages.colonyIncome(session.sessionId(), service.nextSeq(), now(),
                    totals.net(), totals.colonyCount()));
        } else {
            pendingLocalColonyTotals = totals;
            maybeLogColonyIncomeDrift();
        }
    }

    /**
     * Host&rarr;guest canonical figure, used for one thing: a drift line. Correcting from it would
     * mean transferring credits, which is the design the local-half model replaces.
     */
    private void handleColonyIncome(CoopMessages.Message message) {
        if (!isGuest()) {
            return;
        }
        CoopMessages.Payload payload = CoopMessages.payload(message);
        pendingHostColonyNet = payload.requiredFloat("netCredits");
        pendingHostColonyCount = payload.requiredLong("colonyCount");
        maybeLogColonyIncomeDrift();
    }

    /**
     * The two halves of the comparison arrive in either order — the guest's own economy stepper and
     * the host's message are not sequenced against each other — so the line is logged once both are
     * in hand, and both are then cleared so the next month starts fresh.
     */
    private void maybeLogColonyIncomeDrift() {
        if (pendingHostColonyNet == null || pendingLocalColonyTotals == null) {
            return;
        }
        CoopLog.info(CoopCampaignReplicator.class, CoopColonyIncome.driftLine(
                pendingLocalColonyTotals, pendingHostColonyNet, pendingHostColonyCount));
        pendingHostColonyNet = null;
        pendingHostColonyCount = 0L;
        pendingLocalColonyTotals = null;
    }

    private void queueIncomeBanner(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        while (pendingIncomeBanners.size() >= MAX_PENDING_INCOME_BANNERS) {
            pendingIncomeBanners.poll();
        }
        pendingIncomeBanners.add(text);
    }

    /**
     * Per-frame flush of month-end banners. Queued rather than posted from the month-end callback for
     * the same reason the battle bridge queues its own: a frame can have no {@link CampaignUIAPI} at
     * all (load, teardown), and posting to a half-built UI is not worth the risk.
     */
    public void tickColonyIncome() {
        if (pendingIncomeBanners.isEmpty()) {
            return;
        }
        try {
            SectorAPI sector = Global.getSector();
            CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
            if (ui == null) {
                return;
            }
            String banner;
            while ((banner = pendingIncomeBanners.poll()) != null) {
                try {
                    ui.addMessage(banner);
                } catch (RuntimeException | LinkageError ignored) {
                    // Banner is best-effort; the split itself already happened.
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to post a coop colony income banner", ex);
        }
    }

    // ---- Phase 24 M3: expedition warnings ------------------------------------------------------

    /**
     * Host: scan for threats aimed at player colonies and broadcast the set on change. Guest:
     * re-reconcile its mirrored warning intel on a slow tick, which also refreshes each entry's
     * staleness timer.
     */
    public void tickExpeditionWarnings() {
        if (!isActive() || !service.isConnected()) {
            return;
        }
        try {
            if (isHost()) {
                tickExpeditionWarningHost();
            } else if (isGuest()) {
                tickExpeditionWarningGuest();
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to sync coop expedition warnings", ex);
        }
    }

    private void tickExpeditionWarningHost() {
        long nowMillis = now();
        if (nowMillis < nextWarningPollAtMillis) {
            return;
        }
        nextWarningPollAtMillis = nowMillis + CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS;
        List<CoopExpeditionWarning> warnings = CoopExpeditionWarningSync.captureHostWarnings();
        if (warnings == null) {
            // "No reading this poll", not "no threats". Broadcasting the resulting empty set would
            // tell the guest to drop every warning it is showing.
            return;
        }
        refreshCrisisMeter(nowMillis);
        refreshWorldNews();
        String hash = CoopExpeditionWarning.setHash(warnings) + "|" + CoopCrisisMeter.hashOf(crisisBlob)
                + "|" + CoopHostilities.setHash(hostHostilities)
                + "|" + CoopPatherCells.setHash(hostCells)
                + "|" + coop.fleet.CoopFleetTalk.setHash(hostFleetTalk)
                + "|" + hostDistressCalls;
        if (hash.equals(lastWarningSetHash)) {
            return;
        }
        lastWarningSetHash = hash;
        send(CoopMessages.expeditionWarning(session.sessionId(), service.nextSeq(), nowMillis,
                CoopExpeditionWarning.encodeSet(warnings), crisisBlob,
                CoopHostilities.encodeSet(hostHostilities), CoopPatherCells.encodeSet(hostCells),
                coop.fleet.CoopFleetTalk.encodeSet(hostFleetTalk), hostDistressCalls));
        CoopLog.info(CoopCampaignReplicator.class,
                "Coop sent EXPEDITION_WARNING warnings=" + warnings.size()
                        + " crisisMeter=" + (crisisBlob.isEmpty() ? "none" : "yes")
                        + " wars=" + hostHostilities.size() + " patherCells=" + hostCells.size()
                        + " talkingFleets=" + hostFleetTalk.size()
                        + " guestDistressCalls=" + coop.ambient.CoopDistressBridge.decode(hostDistressCalls).size());
    }

    /** Host: this poll's NPC wars and Pather cells; a read that fails keeps the last one. */
    private void refreshWorldNews() {
        List<CoopHostilities.Hostility> wars = hostilitiesSource.get();
        if (wars != null) {
            hostHostilities = List.copyOf(wars);
        }
        List<CoopPatherCells.Cell> cells = cellsSource.get();
        if (cells != null) {
            hostCells = List.copyOf(cells);
        }
        Map<String, String> talk = fleetTalkSource.get();
        if (talk != null) {
            hostFleetTalk = Map.copyOf(talk);
        }
        try {
            String calls = distressCallsSource.get();
            if (calls != null) {
                hostDistressCalls = calls;
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to read the guest's distress calls", ex);
        }
    }

    /** Test seams: where the host reads the guest's distress calls, and what the guest's reconcile writes to. */
    public void setDistressCallSeams(java.util.function.Supplier<String> source,
                                     java.util.function.Function<SectorAPI, CoopGuestDistressCalls.World> world) {
        this.distressCallsSource = source == null ? coop.ambient.CoopDistressBridge::captureHost : source;
        this.distressCallsWorld = world == null ? CoopGuestDistressCalls.SectorWorld::new : world;
    }

    /** Diagnostic seam: the distress-call record the guest's game follows. */
    public String desiredDistressCalls() {
        return desiredDistressCalls;
    }

    /**
     * #95: where the host runs a guest's {@code WORLD_DELTA(BASE_DESTROYED)}, given the host market
     * id. The pump wires {@code CoopBaseAuthority.applyPartnerKill}; unset, the report is logged and
     * dropped.
     */
    public void setBasePartnerKillHandler(
            java.util.function.Function<String, CoopBaseAuthority.PartnerKill> handler) {
        this.basePartnerKillHandler = handler;
    }

    /** Test seam: where the host reads its talking NPC fleets. */
    public void setFleetTalkSource(java.util.function.Supplier<Map<String, String>> source) {
        this.fleetTalkSource = source == null
                ? () -> coop.fleet.CoopFleetTalk.captureHost(Global.getSector()) : source;
    }

    /** Diagnostic seam: the host fleets the guest's mirrors follow, id to flag codes. */
    public Map<String, String> desiredFleetTalk() {
        return desiredFleetTalk;
    }

    /** Test seams: where the host reads its NPC wars and Pather cells. */
    public void setWorldNewsSources(java.util.function.Supplier<List<CoopHostilities.Hostility>> wars,
                                    java.util.function.Supplier<List<CoopPatherCells.Cell>> cells) {
        this.hostilitiesSource = wars == null ? CoopHostilities::captureHost : wars;
        this.cellsSource = cells == null ? new CoopPatherCells.HostCapture() : cells;
    }

    /** Test seams: what the guest's reconcile writes to. */
    public void setWorldNewsWorlds(java.util.function.Function<IntelManagerAPI, CoopHostilities.World> wars,
                                   java.util.function.Supplier<CoopPatherCells.World> cells) {
        this.hostilitiesWorld = wars == null ? CoopHostilities.SectorWorld::new : wars;
        this.cellsWorld = cells == null ? this::sectorCellsWorld : cells;
    }

    private CoopPatherCells.World sectorCellsWorld() {
        SectorAPI sector = Global.getSector();
        com.fs.starfarer.api.campaign.econ.EconomyAPI economy = sector == null ? null : sector.getEconomy();
        return economy == null ? null : new CoopPatherCells.SectorWorld(economy, this::campaignTimestamp);
    }

    /** Diagnostic seams: the wars and cells the guest's game follows. */
    public List<CoopHostilities.Hostility> desiredHostilities() {
        return desiredHostilities;
    }

    public List<CoopPatherCells.Cell> desiredPatherCells() {
        return desiredCells;
    }

    /**
     * Host: reads the colony crisis meter on its own slow tick. Rule off means no meter (the guest's
     * page goes); a read that fails keeps the last one rather than clearing the guest's page.
     */
    private void refreshCrisisMeter(long nowMillis) {
        if (nowMillis < nextCrisisReadAtMillis) {
            return;
        }
        nextCrisisReadAtMillis = nowMillis + CoopCrisisMeterSync.HOST_POLL_INTERVAL_MILLIS;
        if (!sharedCrisisMeterEnabled()) {
            crisisBlob = "";
            return;
        }
        String read = crisisSource.get();
        if (read != null) {
            crisisBlob = read;
        }
    }

    /** {@code coop.sharedCrisisMeter} under Archon mode. Read on the host; the guest shows what arrives. */
    private static boolean sharedCrisisMeterEnabled() {
        try {
            return coop.config.CoopArchonMode.on(coop.config.CoopOptionsPolicy.active(),
                    coop.config.CoopOptionsRegistry.SHARED_CRISIS_METER);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /** Test seam: where the host reads its crisis meter blob from. */
    public void setCrisisMeterSource(java.util.function.Supplier<String> source) {
        this.crisisSource = source == null ? CoopCrisisMeterSync::captureHostBlob : source;
    }

    /** Test/diagnostic seam: the crisis meter blob the guest's page follows ("" is none). */
    public String desiredCrisisMeter() {
        return desiredCrisis;
    }

    private void tickExpeditionWarningGuest() {
        if (!desiredWarningsReceived) {
            return;
        }
        long nowMillis = now();
        if (nowMillis < nextWarningReconcileAtMillis) {
            return;
        }
        nextWarningReconcileAtMillis =
                nowMillis + CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS;
        IntelManagerAPI intel = intelManager(Global.getSector());
        if (intel == null) {
            return;
        }
        replayGuard.begin();
        try {
            CoopExpeditionWarningSync.Summary summary = CoopExpeditionWarningSync.apply(
                    new CoopExpeditionWarningSync.SectorWarningWorld(intel), desiredWarnings);
            if (!summary.isNoOp()) {
                CoopLog.info(CoopCampaignReplicator.class,
                        "Coop reconciled expedition warnings " + summary);
            }
            CoopCrisisMeterSync.Action crisis = CoopCrisisMeterSync.apply(
                    new CoopCrisisMeterSync.SectorMeterWorld(intel), desiredCrisis);
            if (crisis == CoopCrisisMeterSync.Action.SHOW || crisis == CoopCrisisMeterSync.Action.CLEAR) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop crisis meter page: " + crisis);
            }
            applyWorldNews(intel);
        } finally {
            replayGuard.end();
        }
    }

    /** Guest: the host's NPC wars and Pather cells onto this game. */
    private void applyWorldNews(IntelManagerAPI intel) {
        try {
            int steps = CoopHostilities.apply(hostilitiesWorld.apply(intel), desiredHostilities,
                    hostilitiesShownThisSession);
            hostilitiesShownThisSession = true;
            if (steps > 0) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop reconciled the host's NPC wars: "
                        + steps + " change(s), " + desiredHostilities.size() + " war(s)");
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to show the host's NPC wars", ex);
        }
        try {
            CoopPatherCells.World world = cellsWorld.get();
            if (world != null) {
                int steps = CoopPatherCells.apply(world, desiredCells, campaignTimestamp());
                if (steps > 0) {
                    CoopLog.info(CoopCampaignReplicator.class, "Coop reconciled the host's Pather cells: "
                            + steps + " change(s), " + desiredCells.size() + " market(s)");
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to copy the host's Pather cells", ex);
        }
        try {
            SectorAPI sector = Global.getSector();
            int steps = fleetTalk.reconcileGuest(desiredFleetTalk, coop.fleet.CoopFleetTalk.guestMirrors(sector),
                    coop.fleet.CoopFleetTalk.localDistressEvent(sector),
                    (fleetId, outcome) -> {
                        if (emitWorldDelta(CoopWorldDelta.Kind.FLEET_TALK, fleetId, outcome)) {
                            CoopLog.info(CoopCampaignReplicator.class, "Coop reported FLEET_TALK "
                                    + outcome + " fleet=" + fleetId);
                        }
                    });
            if (steps > 0) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop copied the host's fleet talk flags: "
                        + steps + " change(s), " + desiredFleetTalk.size() + " fleet(s)");
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to copy the host's fleet talk flags", ex);
        }
        try {
            SectorAPI sector = Global.getSector();
            CoopGuestDistressCalls.World world = sector == null ? null : distressCallsWorld.apply(sector);
            if (world != null) {
                int shown = CoopGuestDistressCalls.apply(world, desiredDistressCalls);
                if (shown > 0) {
                    CoopLog.info(CoopCampaignReplicator.class, "Coop showed " + shown
                            + " distress call(s) the host rolled for this fleet");
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to show the host's distress calls", ex);
        }
    }

    /**
     * Stores an inbound set. Deliberately does not reconcile here: inbound dispatch runs early in the
     * pump frame, and the same session-start ordering trap Phase 13 hit with {@code BASE_SET} (a set
     * applied before the session edge, then wiped by the reset that followed) applies equally.
     */
    private void handleExpeditionWarning(CoopMessages.Message message) {
        if (!isGuest()) {
            return;
        }
        desiredWarnings = CoopExpeditionWarning.decodeSet(
                CoopMessages.requiredPayloadString(message, "warnings"));
        desiredCrisis = CoopMessages.optionalPayloadString(message, "crisis", "");
        try {
            desiredHostilities = CoopHostilities.decodeSet(
                    CoopMessages.optionalPayloadString(message, "hostilities", ""));
        } catch (IllegalArgumentException ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Dropped a malformed set of the host's NPC wars", ex);
        }
        try {
            desiredCells = CoopPatherCells.decodeSet(
                    CoopMessages.optionalPayloadString(message, "cells", ""));
        } catch (IllegalArgumentException ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Dropped a malformed set of the host's Pather cells", ex);
        }
        try {
            desiredFleetTalk = coop.fleet.CoopFleetTalk.decodeSet(
                    CoopMessages.optionalPayloadString(message, "fleetTalk", ""));
        } catch (IllegalArgumentException ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Dropped a malformed set of the host's talking fleets", ex);
        }
        desiredDistressCalls = CoopMessages.optionalPayloadString(message, "distressCalls", "");
        desiredWarningsReceived = true;
        // Reconcile on the very next tick rather than waiting out the low-rate interval.
        nextWarningReconcileAtMillis = 0L;
        CoopLog.info(CoopCampaignReplicator.class,
                "Coop received EXPEDITION_WARNING warnings=" + desiredWarnings.size());
    }

    /**
     * Session (re)start or teardown: forget the last-sent hash so the next host tick rebroadcasts the
     * full set, and let the guest reconcile immediately.
     *
     * <p>The guest's stored desired set deliberately survives this, for the reason Phase 13 recorded:
     * the host rebroadcasts on its own session edge, so a stale set is short-lived, but a wiped set is
     * unrecoverable until the host's hash happens to change.
     */
    private void resetExpeditionWarningStreams() {
        nextWarningPollAtMillis = 0L;
        nextWarningReconcileAtMillis = 0L;
        lastWarningSetHash = "";
        nextCrisisReadAtMillis = 0L;
    }

    private void clearMirroredExpeditionWarnings(SectorAPI sector) {
        try {
            IntelManagerAPI intel = intelManager(sector);
            if (intel == null) {
                return;
            }
            int cleared = new CoopExpeditionWarningSync.SectorWarningWorld(intel).clearAll();
            if (cleared > 0) {
                CoopLog.info(CoopCampaignReplicator.class,
                        "Coop cleared " + cleared + " mirrored expedition warnings on session end");
            }
            // The crisis meter page is coop-owned intel with no meaning outside a session too.
            if (new CoopCrisisMeterSync.SectorMeterWorld(intel).clearAll() > 0) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop cleared the crisis meter page on session end");
            }
            // So are the copies of the host's wars. The copied Pather cells stay: they are this
            // game's markets as they last were, and the next session's set corrects them.
            int wars = new CoopHostilities.SectorWorld(intel).clearAll();
            if (wars > 0) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop cleared " + wars
                        + " copied NPC war entries on session end");
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class,
                    "Failed to clear mirrored coop expedition warnings", ex);
        }
    }

    private static IntelManagerAPI intelManager(SectorAPI sector) {
        SectorAPI resolved = sector == null ? Global.getSector() : sector;
        return resolved == null ? null : resolved.getIntelManager();
    }

    // ---- Archon track: shared host bounties ----------------------------------------------------

    /**
     * Whether the host shares its bounties: the host policy {@code coop.guestQuests} (or Archon mode,
     * if it ever covers that option). Read on the host only; the guest applies whatever set arrives.
     */
    private static boolean sharedBountiesEnabled() {
        try {
            return coop.config.CoopArchonMode.on(coop.config.CoopOptionsPolicy.active(),
                    coop.config.CoopOptionsRegistry.GUEST_QUESTS);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    private static boolean treasuryShared() {
        try {
            return coop.config.CoopArchonMode.on(coop.config.CoopOptionsPolicy.active(),
                    coop.config.CoopOptionsRegistry.SHARED_TREASURY);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /**
     * Host: read the person bounties and send the set when it changed. Guest: reconcile the entries
     * on a slow tick, and make each live target in its own location the pirate vanilla would make it.
     */
    public void tickSharedBounties() {
        if (!isActive() || !service.isConnected()) {
            return;
        }
        try {
            if (isHost()) {
                tickBountiesHost();
            } else if (isGuest()) {
                tickBountiesGuest();
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to sync coop shared bounties", ex);
        }
    }

    private void tickBountiesHost() {
        long nowMillis = now();
        if (nowMillis < nextBountyPollAtMillis) {
            return;
        }
        nextBountyPollAtMillis = nowMillis + CoopBountySync.HOST_POLL_INTERVAL_MILLIS;
        List<CoopHostBounty> bounties;
        String hash;
        if (sharedBountiesEnabled()) {
            bounties = bountyAuthority.captureHost(intelManager(Global.getSector()), session.localPlayerId());
            if (bounties == null) {
                // No reading this poll, which must not go out as "no bounties".
                return;
            }
            hash = CoopHostBounty.setHash(bounties);
            if (hash.equals(lastBountySetHash)) {
                return;
            }
        } else {
            if (lastBountySetHash.isEmpty()) {
                // Off, and nothing was ever sent this session: nothing on the wire.
                return;
            }
            // Turned off mid-session: one empty set clears what the guest shows.
            bounties = List.of();
            hash = "";
        }
        lastBountySetHash = hash;
        send(CoopMessages.bountySet(session.sessionId(), service.nextSeq(), nowMillis,
                CoopHostBounty.encodeSet(bounties)));
        CoopLog.info(CoopCampaignReplicator.class, "Coop sent BOUNTY_SET bounties=" + bounties.size());
    }

    private void tickBountiesGuest() {
        if (!desiredBountiesReceived) {
            return;
        }
        long nowMillis = now();
        if (nowMillis >= nextBountyStyleAtMillis) {
            nextBountyStyleAtMillis = nowMillis + CoopBountySync.GUEST_STYLE_INTERVAL_MILLIS;
            styleBountyTargets();
        }
        if (nowMillis < nextBountyReconcileAtMillis) {
            return;
        }
        nextBountyReconcileAtMillis = nowMillis + CoopBountySync.GUEST_RECONCILE_INTERVAL_MILLIS;
        IntelManagerAPI intel = intelManager(Global.getSector());
        if (intel == null) {
            return;
        }
        replayGuard.begin();
        try {
            CoopBountySync.Summary summary = CoopBountySync.apply(
                    new CoopBountySync.SectorBountyWorld(intel, session.localPlayerId()), desiredBounties);
            if (!summary.isNoOp()) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop reconciled shared bounties " + summary);
            }
        } finally {
            replayGuard.end();
        }
    }

    private void styleBountyTargets() {
        try {
            SectorAPI sector = Global.getSector();
            CampaignFleetAPI player = sector == null ? null : sector.getPlayerFleet();
            if (player == null) {
                return;
            }
            int changed = CoopBountySync.styleTargets(player.getContainingLocation(),
                    CoopBountySync.activeTargetIds(desiredBounties));
            if (changed > 0) {
                CoopLog.info(CoopCampaignReplicator.class,
                        "Coop made " + changed + " shared bounty target(s) hostile in the guest's location");
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop could not style shared bounty targets", ex);
        }
    }

    /** Stores an inbound set; the reconcile runs on the next tick, as for expedition warnings. */
    private void handleBountySet(CoopMessages.Message message) {
        if (!isGuest()) {
            return;
        }
        desiredBounties = CoopHostBounty.decodeSet(CoopMessages.requiredPayloadString(message, "bounties"));
        desiredBountiesReceived = true;
        nextBountyReconcileAtMillis = 0L;
        nextBountyStyleAtMillis = 0L;
        CoopLog.info(CoopCampaignReplicator.class, "Coop received BOUNTY_SET bounties=" + desiredBounties.size());
    }

    /**
     * Host, before the guest's {@code BATTLE_RESULT} is reconciled: pay every live bounty whose target
     * the guest killed, through the bounty's own vanilla payout. With shared credits off, the payout is
     * then forwarded to the guest, who made the kill. Never throws.
     */
    public void creditPartnerBounties(coop.combat.CoopBattleResult result) {
        try {
            if (!isHost() || !isActive() || result == null || !sharedBountiesEnabled()) {
                return;
            }
            String partner = result.engagingPlayerId();
            if (partner.isEmpty() || partner.equals(session.localPlayerId())) {
                return;
            }
            SectorAPI sector = Global.getSector();
            if (sector == null) {
                return;
            }
            List<CoopBountyAuthority.Target> targets =
                    CoopBountyAuthority.liveTargets(intelManager(sector), sector.getPlayerFleet());
            if (targets.isEmpty()) {
                return;
            }
            List<CoopBountyAuthority.Credit> credits = CoopBountyAuthority.creditPartnerKills(targets, result);
            boolean shared = treasuryShared();
            for (CoopBountyAuthority.Credit credit : credits) {
                bountyAuthority.noteCollected(credit.bountyId(), partner);
                if (shared && credit.payment() > 0) {
                    // #85: the host's wallet took it, but the list names the guest who made the kill.
                    noteWalletCause(new CoopWalletReason.Cause(CoopWalletReason.Code.BOUNTY,
                            credit.personName(), true), credit.payment());
                }
                if (CoopBountySync.forwardsPayout(credit.payment(), shared)) {
                    creditTransfer.forwardBountyPayout(credit.payment(),
                            CoopBountySync.grantReason(credit.bountyId()), credit.personName());
                }
            }
            if (!credits.isEmpty()) {
                // Show the guest the completed bounty now rather than at the next poll.
                nextBountyPollAtMillis = 0L;
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop shared bounty kill credit failed", ex);
        }
    }

    /** Session edge: the host resends its whole set, and the guest reconciles at once. */
    private void resetBountyStreams() {
        nextBountyPollAtMillis = 0L;
        nextBountyReconcileAtMillis = 0L;
        nextBountyStyleAtMillis = 0L;
        lastBountySetHash = "";
    }

    private void clearMirroredBounties(SectorAPI sector) {
        try {
            IntelManagerAPI intel = intelManager(sector);
            if (intel == null) {
                return;
            }
            int cleared = new CoopBountySync.SectorBountyWorld(intel, session.localPlayerId()).clearAll();
            if (cleared > 0) {
                CoopLog.info(CoopCampaignReplicator.class,
                        "Coop cleared " + cleared + " shared bounties on session end");
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to clear shared bounties", ex);
        }
    }

    /** The host's set as the guest last received it; for the bridge and tests. */
    public List<CoopHostBounty> desiredSharedBounties() {
        return desiredBounties;
    }

    // ---- Archon track: shared missions ---------------------------------------------------------

    /** {@code coop.sharedMissions} under Archon mode. Both sides read it; the guest follows the host. */
    private static boolean sharedMissionsEnabled() {
        try {
            return coop.config.CoopArchonMode.on(coop.config.CoopOptionsPolicy.active(),
                    coop.config.CoopOptionsRegistry.SHARED_MISSIONS);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /**
     * {@code coop.sharedIntel} under Archon mode (issue #140): every other intel entry rides
     * {@code MISSION_SET}'s {@code intel} field. Both sides read it; the guest follows the host.
     */
    private static boolean sharedIntelEnabled() {
        try {
            return coop.config.CoopArchonMode.on(coop.config.CoopOptionsPolicy.active(),
                    coop.config.CoopOptionsRegistry.SHARED_INTEL);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /** Sends this side's missions when they changed, and shows the partner's. Never throws. */
    public void tickSharedMissions() {
        sharedMissions.tick(missionLink, Global.getSector());
    }

    /**
     * Host, before a guest {@code BATTLE_RESULT} is reconciled (after the person bounties' own
     * credit): the host's missions hear about the partner's battle. Never throws.
     */
    public void creditPartnerMissions(coop.combat.CoopBattleResult result) {
        coop.missions.CoopPartnerBattleCredit.Outcome outcome =
                sharedMissions.creditPartnerBattle(missionLink, result, Global::getSector);
        if (outcome != null && outcome.paid() != 0L && treasuryShared()) {
            // #85: the host's missions paid for the guest's battle; the list names the guest.
            noteWalletCause(new CoopWalletReason.Cause(CoopWalletReason.Code.MISSION, "", true), outcome.paid());
        }
    }

    /** Guest: whether the fleet the player is walking into is a host story fight only the host starts. */
    public boolean sharedMissionStoryLocked(Object engagementTarget) {
        if (engagementTarget == null || !isGuest()) {
            return false;
        }
        return sharedMissions.storyLocked(engagementTarget, missionLink);
    }

    /** The feature's state; for the bridge and tests. */
    public coop.missions.CoopSharedMissions sharedMissions() {
        return sharedMissions;
    }

    /** Stores an inbound set from either side; the reconcile runs on the next tick. */
    private void handleMissionSet(CoopMessages.Message message) {
        CoopMessages.Payload payload = CoopMessages.payload(message);
        sharedMissions.handle(payload.requiredString("missions"), payload.optionalString("intel", ""));
    }

    /** What the shared missions need from this session. */
    private final class MissionLink implements coop.missions.CoopSharedMissions.Link {
        @Override
        public boolean active() {
            return CoopCampaignReplicator.this.isActive() && service.isConnected();
        }

        @Override
        public boolean isHost() {
            return CoopCampaignReplicator.this.isHost();
        }

        @Override
        public String localPlayerId() {
            return session.localPlayerId();
        }

        @Override
        public long nowMillis() {
            return now();
        }

        @Override
        public void send(String encodedSet) {
            CoopCampaignReplicator.this.send(CoopMessages.missionSet(session.sessionId(), service.nextSeq(), now(),
                    encodedSet));
        }

        @Override
        public void send(String encodedMissions, String encodedIntel) {
            CoopCampaignReplicator.this.send(CoopMessages.missionSet(session.sessionId(), service.nextSeq(), now(),
                    encodedMissions, encodedIntel));
        }

        @Override
        public boolean intelPolicyOn() {
            return sharedIntelEnabled();
        }

        @Override
        public float elapsedDaysSince(long timestamp) {
            try {
                com.fs.starfarer.api.campaign.SectorAPI sector = Global.getSector();
                return sector == null || sector.getClock() == null ? -1f
                        : sector.getClock().getElapsedDaysSince(timestamp);
            } catch (RuntimeException | LinkageError ex) {
                return -1f;
            }
        }

        @Override
        public boolean coveredElsewhere(IntelInfoPlugin item) {
            return CoopCampaignReplicator.this.isHost()
                    && coop.colony.CoopExpeditionWarningSync.warnsAboutPlayerColony(item);
        }

        @Override
        public void feed(String line) {
            CoopFeed.post(line, null);
        }

        @Override
        public boolean policyOn() {
            return sharedMissionsEnabled();
        }

        @Override
        public boolean bountiesShared() {
            return sharedBountiesEnabled();
        }

        @Override
        public boolean treasuryShared() {
            return CoopCampaignReplicator.treasuryShared();
        }

        @Override
        public void forwardPayout(int amount, String reason) {
            creditTransfer.forwardMissionPayout(amount, reason);
        }

        @Override
        public void guarded(Runnable change) {
            replayGuard.begin();
            try {
                change.run();
            } finally {
                replayGuard.end();
            }
        }
    }

    /** #95: see {@link #setBasePartnerKillHandler}. */
    private java.util.function.Function<String, CoopBaseAuthority.PartnerKill> basePartnerKillHandler;

    private void handleWorldDelta(CoopMessages.Message message) {
        CoopMessages.Payload payload = CoopMessages.payload(message);
        CoopWorldDelta delta = new CoopWorldDelta(
                payload.requiredString("entityId"),
                CoopWorldDelta.Kind.valueOf(payload.requiredString("kind")),
                Boolean.parseBoolean(payload.requiredString("consumed")),
                payload.requiredString("newStateJson"),
                payload.requiredString("actingPlayerId"));
        // Direction check, ahead of the ledger so a refused delta leaves no trace that would make a
        // later legitimate one look like a duplicate. Which kinds are host-only is CoopWorldDelta's
        // to say (DECIV and COMMISSION today), and the host is the only side that can enforce it —
        // a guest must still apply the host's.
        if (isHost() && delta.kind().hostOnly()) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop refused host-only WORLD_DELTA "
                    + delta.kind() + " entity=" + delta.entityId() + " from "
                    + delta.actingPlayerId() + ": that kind never travels guest->host");
            return;
        }
        // Archon track: a guest's market capture is kept only when a player made it; any other one is
        // answered with the host's owner. Same place as the direction check, for the same reason.
        if (isHost() && delta.kind() == CoopWorldDelta.Kind.MARKET_OWNER
                && !(CoopNexCompat.enabled()
                        && npcMarketSync.admitGuestOwner(delta.entityId(), delta.newStateJson()))) {
            return;
        }
        // #81: the host takes a guest's story change only when it still holds the value the guest
        // changed it from. Ahead of the ledger, like the checks above, so a refused or parked change
        // leaves no trace there.
        boolean storyRebroadcast = true;
        if (isHost() && delta.kind() == CoopWorldDelta.Kind.STORY_FLAG) {
            CoopStoryOutcomeSync.Decision decision = admitGuestStoryChange(delta);
            if (decision != CoopStoryOutcomeSync.Decision.APPLIED
                    && decision != CoopStoryOutcomeSync.Decision.ALREADY) {
                return;
            }
            // The guest already holds what it reported; an ALREADY needs no echo.
            storyRebroadcast = decision == CoopStoryOutcomeSync.Decision.APPLIED;
        }
        boolean firstApply = worldLedger.apply(delta);
        if (firstApply && delta.consumed()) {
            // Phase 21 stats. Dedup guarantee: worldLedger.apply() returns true exactly once per
            // (entityId, kind) -- it is the ledger that kills the host's own rebroadcast echo below,
            // so counting behind it cannot double-count a salvage either client reported.
            tally(StatsSink::onSalvageConsumed);
        }
        if (firstApply && delta.kind() == CoopWorldDelta.Kind.BASE_DESTROYED) {
            // Deliberately outside the replay guard: the kill pays a bounty and moves reputation on
            // the host, and those must reach the guest the way the host's own kill does.
            applyPartnerBaseKill(delta);
        } else if (firstApply) {
            replayGuard.begin();
            try {
                applyWorldDeltaToEngine(delta);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply WORLD_DELTA", ex);
            } finally {
                replayGuard.end();
            }
        }
        // Drop the entity from the local salvage baseline so applying this remote consume isn't
        // re-detected by our own watcher next tick as a fresh local salvage. A pod's state change
        // leaves the pod where it is, so it keeps its place in the baseline.
        if (delta.kind() != CoopWorldDelta.Kind.POD_STATE) {
            trackedSalvageables.remove(delta.entityId());
        }
        // Host integrates the guest report into authoritative state and rebroadcasts so both clients
        // converge; idempotency on the ledger means the echo is a no-op on the originator.
        if (isHost() && isActive() && storyRebroadcast) {
            send(CoopMessages.worldDelta(session.sessionId(), service.nextSeq(), now(),
                    delta.entityId(), delta.kind().name(), delta.consumed(),
                    delta.newStateJson(), delta.actingPlayerId()));
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop WORLD_DELTA " + delta.kind() + " entity="
                + delta.entityId() + " consumed=" + delta.consumed() + " firstApply=" + firstApply);
    }

    /**
     * #95, host: the guest destroyed its mirror of a hidden base. The base authority runs vanilla's
     * kill on the host's base once; any bounty lands in this wallet, and with separate wallets it goes
     * on to the guest, who made the kill, exactly as a person bounty does. The guest's echo of the
     * host's rebroadcast lands here too and does nothing.
     */
    private void applyPartnerBaseKill(CoopWorldDelta delta) {
        if (!isHost() || !isActive()) {
            return;
        }
        if (basePartnerKillHandler == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop BASE_DESTROYED market=" + delta.entityId()
                    + " dropped: no base authority is wired");
            return;
        }
        try {
            CoopBaseAuthority.PartnerKill kill = basePartnerKillHandler.apply(delta.entityId());
            if (kill == null || !kill.destroyed()) {
                return;
            }
            if (CoopBountySync.forwardsPayout(kill.payment(), treasuryShared())) {
                creditTransfer.forwardBountyPayout(kill.payment(),
                        CoopBountySync.grantReason("base:" + delta.entityId()),
                        kill.baseName().isEmpty() ? "the base" : kill.baseName());
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop partner base kill failed market="
                    + delta.entityId(), ex);
        }
    }

    private void applyWorldDeltaToEngine(CoopWorldDelta delta) {
        switch (delta.kind()) {
            case ENCOUNTER_STATE -> {
                CoopEncounterWorld.applyEntityState(Global.getSector(), delta.entityId(),
                        CoopEncounterCodec.decodeEntityState(delta.newStateJson()));
                return;
            }
            case SPAWN -> {
                applySpawnToEngine(delta);
                return;
            }
            case DECIV -> {
                applyDecivToEngine(delta);
                return;
            }
            case OBJECTIVE_OWNERSHIP -> {
                applyObjectiveOwnershipToEngine(delta);
                return;
            }
            case GATE_ACTIVATED -> {
                applyGateStateToEngine(delta);
                return;
            }
            case SURVEY -> {
                applySurveyLevelToEngine(delta);
                return;
            }
            case RUINS_EXPLORED -> {
                applyRuinsExploredToEngine(delta);
                return;
            }
            case SITE_STATE -> {
                applySiteStateToEngine(delta);
                return;
            }
            case STATION_DESTROYED -> {
                applyStationKillToEngine(delta);
                return;
            }
            case DEBRIS_STATE -> {
                applyDebrisStateToEngine(delta);
                return;
            }
            case POD_STATE -> {
                applyPodStateToEngine(delta);
                return;
            }
            case FLEET_TALK -> {
                // Guest->host only: the guest's echo of its own report changes nothing here, because
                // its mirror follows the host's flags on the next world-news set.
                if (isHost()) {
                    fleetTalk.applyOnHost(Global.getSector(), delta.entityId(), delta.newStateJson());
                }
                return;
            }
            case STORAGE_UNLOCK -> {
                // Phase 32 addition A: the entity id is a market id, so it needs the same
                // translation the MARKET_* messages get. An unmapped hidden base falls through as
                // itself and is flagged under the host's id; onMarketIdMapped moves that flag the
                // moment CoopBaseAuthority pairs the base.
                storageUnlockSync.applyRemote(marketIds.toLocal(delta.entityId()));
                return;
            }
            case STORY_FLAG -> {
                // The host decided in handleWorldDelta, before the ledger; only the guest writes here.
                if (!isHost()) {
                    CoopStoryOutcomes.Change change = CoopStoryOutcomes.Change.decode(
                            delta.entityId(), delta.newStateJson());
                    if (storyOutcomes.receive(change, false)
                            == CoopStoryOutcomeSync.Decision.REFUSED) {
                        CoopLog.warn(CoopCampaignReplicator.class, "Coop refused STORY_FLAG entity="
                                + delta.entityId() + ": not a shared story outcome");
                    }
                }
                return;
            }
            case COMMISSION -> {
                // Host-only, so this only ever runs on a guest: handleWorldDelta refuses a
                // guest-originated COMMISSION on the host before it reaches the engine at all.
                commissionSync.applyRemote(delta.newStateJson());
                return;
            }
            case MARKET_OWNER, MARKET_SIZE, MARKET_CREATED -> {
                // Applied whatever this engine's own policy reads: on the guest the host decided, and
                // on the host handleWorldDelta has already admitted it.
                npcMarketSync.apply(delta, isHost());
                return;
            }
            default -> {
                // Fall through to the consume path below.
            }
        }
        if (!delta.consumed()) {
            return;
        }
        SectorAPI sector = Global.getSector();
        if (sector == null || sector.getHyperspace() == null) {
            return;
        }
        // Remove the consumed entity wherever it lives so it cannot be re-looted on this client.
        // Resolved by coop id first for replicated entities, whose engine ids differ per client.
        SectorEntityToken entity = findConsumeTarget(sector, delta.entityId());
        if (entity != null && entity.getContainingLocation() != null) {
            entity.getContainingLocation().removeEntity(entity);
        }
    }

    /**
     * The entity a {@code CONSUME} delta is allowed to remove, or null.
     *
     * <p>{@link #findEntityForDelta} resolves an engine id through {@code sector.getEntityById},
     * which answers for <em>anything</em> — a fleet, a planet, a station, a jump point. Engine ids
     * are only stable across clients for entities that came out of worldgen: everything the engine
     * mints at runtime (post-battle wrecks, debris fields, mission tokens) takes its id from that
     * client's own {@code CampaignEngine} counter, so the same id names different objects on the two
     * clients. Removing whatever answers to it deletes an unrelated object out of the authoritative
     * world, and the host's rebroadcast makes that permanent.
     *
     * <p>The guard is the symmetric check: the sender reported an id that <em>its</em>
     * {@link #consumeKeyIfTracked} produced, so a local target that does not produce the same id is
     * not the thing that was salvaged. That structurally excludes fleets (Phase 9 owns those),
     * planets and jump points, and it refuses an engine-id match that lands on a coop-replicated
     * mirror (which keys on its coop id, never its engine id).
     */
    private SectorEntityToken findConsumeTarget(SectorAPI sector, String entityId) {
        SectorEntityToken entity = findEntityForDelta(sector, entityId);
        if (entity == null) {
            return null;
        }
        if (!entityId.equals(consumeKeyIfTracked(entity))) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop WORLD_DELTA CONSUME ignored: local"
                    + " entity " + entityId + " is not a consumable this client tracks (runtime-minted"
                    + " engine ids differ per client)");
            return null;
        }
        return entity;
    }

    // ---- Phase 13 skeleton mutations (DECIV / OBJECTIVE_OWNERSHIP / GATE_ACTIVATED) ------------

    /**
     * Host: a market decivilized. Captured through vanilla's own {@code ColonyDecivListener} rather
     * than a poll — the listener fires exactly once from inside {@code DecivTracker.decivilize}
     * (api_src {@code intel/deciv/DecivTracker.java:282}), whereas a poll would have to infer deciv
     * from a market leaving the economy, which also happens when a pirate base ends.
     */
    private void captureDeciv(MarketAPI market, boolean fullyDestroyed) {
        if (!isHost() || !isActive() || market == null || replayGuard.isReplaying()) {
            return;
        }
        try {
            // The campaign timestamp is what makes a second deciv on the same market id a distinct
            // payload; without it the ledger latched the first one for the whole session and a
            // colony re-founded on the same planet could never decivilize again on the guest. It is
            // deliberately the campaign clock and not a counter: a repeat fire of the *same* event
            // reads the same timestamp and is still deduped, exactly as before.
            CoopWorldDelta delta = new CoopWorldDelta(market.getId(), CoopWorldDelta.Kind.DECIV, false,
                    CoopSkeletonMutationWatcher.encodeDeciv(fullyDestroyed, campaignTimestamp()),
                    session.localPlayerId());
            if (worldLedger.apply(delta)) {
                reportWorldDelta(delta);
                CoopLog.info(CoopCampaignReplicator.class, "Coop captured DECIV market="
                        + market.getId() + " fullDestroy=" + fullyDestroyed);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to capture DECIV", ex);
        }
    }

    /**
     * Guest: reproduce the host's decivilization by calling the same public static routine the host's
     * tracker called ({@code DecivTracker.decivilize(market, fullDestroy, true)}, api_src
     * {@code intel/deciv/DecivTracker.java:189}). Re-deriving its twenty-odd steps by hand would be a
     * second implementation to keep in sync with every engine update; the vanilla call is exact.
     */
    private void applyDecivToEngine(CoopWorldDelta delta) {
        decivilizeMarket(delta.entityId(),
                CoopSkeletonMutationWatcher.decodeDecivFullDestroy(delta.newStateJson()), "DECIV");
    }

    /**
     * The one place this client ever calls {@code DecivTracker.decivilize} on a peer's behalf, so the
     * idempotence guard is identical no matter which delta asked for it — a {@code DECIV} from the
     * host, or a {@code RAID_RESULT} whose saturation bombardment wiped the colony out on the
     * originator ({@link #handleRaidResult}).
     *
     * <p>Vanilla's routine ends with {@code getEconomy().removeMarket(market)}, so "already done"
     * shows up as an unresolvable market id and the guard costs one lookup.
     *
     * @return {@code true} only when this call actually decivilized the market.
     */
    private boolean decivilizeMarket(String marketId, boolean fullDestroy, String source) {
        SectorAPI sector = Global.getSector();
        if (sector == null || sector.getEconomy() == null || marketId == null) {
            return false;
        }
        MarketAPI market = sector.getEconomy().getMarket(marketId);
        CoopSkeletonMutationWatcher.DecivDecision decision = CoopSkeletonMutationWatcher.decideDeciv(
                market != null,
                market != null && market.hasCondition(Conditions.DECIVILIZED),
                market != null && market.getPrimaryEntity() != null);
        if (decision != CoopSkeletonMutationWatcher.DecivDecision.DECIVILIZE) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop deciv market=" + marketId + " via "
                    + source + " skipped: " + decision);
            return false;
        }
        DecivTracker.decivilize(market, fullDestroy, true);
        // Decivilization strips every submarket, storage included, and drops the market from the
        // economy. The coop unlock flag now names nothing; leaving it would grow the persistent-data
        // set and ship a phantom market id out again in the host's session-start baseline.
        if (CoopStorageUnlock.clearFlag(sector, marketId)) {
            CoopLog.info(CoopCampaignReplicator.class,
                    "Coop cleared storage unlock flag for decivilized market=" + marketId);
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied deciv market=" + marketId
                + " via " + source);
        return true;
    }

    /**
     * Flip a campaign objective's owner the way vanilla's own capture does — {@code setFaction} plus
     * clearing the non-functional memory flag ({@code rulecmd/salvage/Objectives.control}, api_src
     * lines 304-312). Runs on both roles since Phase 12c: host&rarr;guest for a war-sim flip, and
     * guest&rarr;host for an objective the guest captured in its own dialog.
     *
     * <p>Deliberately <em>not</em> mirrored: {@code ListenerUtil.reportObjectiveChangedHands}. Its
     * only core implementor is {@code WarSimScript} ({@code command/WarSimScript.java:314}), which
     * answers by spawning response fleets — the exact simulation the guest suppresses. Skipping it on
     * the host too means a guest capture draws no war-sim retaliation where the host's own capture
     * would; that is the conservative side of the trade (a missing response fleet, not a phantom one)
     * and stays consistent with the guest, whose sim could not mirror the spawn anyway. The
     * dialog-only reputation hit and the comm-sniffer unhack are likewise player-local concerns.
     */
    private void applyObjectiveOwnershipToEngine(CoopWorldDelta delta) {
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            return;
        }
        String factionId = delta.newStateJson().trim();
        if (factionId.isEmpty()) {
            return;
        }
        SectorEntityToken objective = findEntityForDelta(sector, delta.entityId());
        if (objective == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "OBJECTIVE_OWNERSHIP for unknown entity "
                    + delta.entityId() + "; skipping");
            return;
        }
        FactionAPI current = objective.getFaction();
        if (!CoopSkeletonMutationWatcher.shouldSetObjectiveFaction(
                current == null ? null : current.getId(), factionId)) {
            return;
        }
        objective.setFaction(factionId);
        MemoryAPI memory = objective.getMemoryWithoutUpdate();
        if (memory != null) {
            memory.unset(MemFlags.OBJECTIVE_NON_FUNCTIONAL);
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied OBJECTIVE_OWNERSHIP entity="
                + delta.entityId() + " faction=" + factionId);
    }

    /**
     * Mirror the peer's gate state. Vanilla's {@code madeActive} latch is private and derived
     * ({@code GateEntityPlugin.advance}, api_src lines 274-284, sets it once
     * {@code canUseGates() && isScanned(entity)}), so setting the inputs is both sufficient and
     * reflection-free: this client's own gate plugin latches on its next frame.
     *
     * <p>The sector-global flags are applied even when the gate itself does not resolve — they are
     * the half that makes every gate usable — and are only ever set, never unset.
     *
     * <p>Runs on both roles now that either player can scan: host&rarr;guest carries the story's
     * activation plus {@code $canScanGates}, guest&rarr;host carries the guest's own scan.
     * {@code $numGatesScanned} is <em>not</em> on the wire — it is derived here instead, by calling
     * vanilla's own {@code addGateScanned()} whenever this client actually flips a gate's scanned
     * flag from a peer report. That keeps the counter equal to the number of gates this client knows
     * to be scanned on both sides (the Galatia questline reads it as a rules condition) without a
     * shared counter two independent polls would have to agree on.
     */
    private void applyGateStateToEngine(CoopWorldDelta delta) {
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            return;
        }
        CoopSkeletonMutationWatcher.GateState state =
                CoopSkeletonMutationWatcher.decodeGateState(delta.newStateJson());
        MemoryAPI sectorMemory = sector.getMemoryWithoutUpdate();
        SectorEntityToken gate = findEntityForDelta(sector, delta.entityId());
        if (gate == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "GATE_ACTIVATED for unknown entity "
                    + delta.entityId() + "; applying sector gate flags only");
        }
        CoopSkeletonMutationWatcher.GateApply apply = CoopSkeletonMutationWatcher.decideGate(state,
                sectorMemory != null && sectorMemory.getBoolean(GateEntityPlugin.GATES_ACTIVE),
                sectorMemory != null && sectorMemory.getBoolean(GateEntityPlugin.PLAYER_CAN_USE_GATES),
                gate == null || GateEntityPlugin.isScanned(gate),
                sectorMemory != null && sectorMemory.getBoolean(GateEntityPlugin.CAN_SCAN_GATES));
        if (apply.isNoOp()) {
            return;
        }
        if (sectorMemory != null) {
            if (apply.setGatesActive()) {
                sectorMemory.set(GateEntityPlugin.GATES_ACTIVE, true);
            }
            if (apply.setCanUseGates()) {
                sectorMemory.set(GateEntityPlugin.PLAYER_CAN_USE_GATES, true);
            }
            if (apply.setCanScanGates()) {
                sectorMemory.set(GateEntityPlugin.CAN_SCAN_GATES, true);
            }
        }
        if (apply.setScanned() && gate.getMemoryWithoutUpdate() != null) {
            gate.getMemoryWithoutUpdate().set(GateEntityPlugin.GATE_SCANNED, true);
            // Vanilla's own counter, bumped exactly where rules.csv bumps it (alongside
            // "$gateScanned = true"). Idempotent because decideGate only asks for the write when the
            // flag is not already set.
            GateEntityPlugin.addGateScanned();
            // 2026-09-14 (S4-H): the flag and the counter are only two thirds of vanilla's
            // gateScanSel rule; the third is "GateCMD notifyScanned", which puts the gate into
            // GateEntityPlugin.getGateData().scanned (what the Intel > Gates tab lists) and advances
            // the gate plugin once so it activates at once when the quest is already done. Without
            // it the peer's map showed the gate scanned while its intel tab did not.
            try {
                GateCMD.notifyScanned(gate);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Coop GATE_ACTIVATED entity="
                        + delta.entityId() + ": GateCMD.notifyScanned threw; the gate is flagged"
                        + " scanned but may be missing from the Gates intel tab", ex);
            }
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied GATE_ACTIVATED entity="
                + delta.entityId() + " " + apply);
    }

    /**
     * Raise a planet's survey level to the reported one (Phase 12c, plan gap 5). Max-wins by ordinal:
     * the level is monotonic in vanilla (nothing ever lowers it), so taking the higher of the two
     * makes the apply idempotent, commutative and reorder-proof — a SEEN arriving after a FULL, which
     * two independently polling clients can absolutely produce, is simply dropped.
     *
     * <p>FULL goes through {@code Misc.setFullySurveyed} (api_src {@code util/Misc.java:3003-3009})
     * rather than the plain setter, because the enum is only half of "fully surveyed": vanilla also
     * flips every {@code MarketConditionAPI.setSurveyed} bit, and without that the peer's planet reads
     * as FULL with its conditions still hidden. {@code withNotification=false} — the message belongs
     * to the player who actually ran the survey.
     */
    private void applySurveyLevelToEngine(CoopWorldDelta delta) {
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            return;
        }
        MarketAPI market = planetMarketForDelta(sector, delta);
        if (market == null) {
            return;
        }
        MarketAPI.SurveyLevel incoming;
        try {
            incoming = MarketAPI.SurveyLevel.valueOf(delta.newStateJson().trim());
        } catch (IllegalArgumentException ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "SURVEY entity=" + delta.entityId()
                    + " carries unknown level '" + delta.newStateJson() + "'; skipping");
            return;
        }
        MarketAPI.SurveyLevel current = market.getSurveyLevel();
        if (current != null && incoming.ordinal() <= current.ordinal()) {
            return;
        }
        if (incoming == MarketAPI.SurveyLevel.FULL) {
            setFullySurveyed(market);
        } else {
            market.setSurveyLevel(incoming);
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied SURVEY entity=" + delta.entityId()
                + " level=" + incoming + " (was " + current + ")");
    }

    /**
     * Vanilla's routine first, so an engine update to it is picked up for free. Its two writes are
     * repeated inline if the class will not load: every static field on {@code Misc} initializes off
     * {@code Global.getSettings()} ({@code util/Misc.java:196}), which exists in the game and not in
     * a unit test, and a {@code NoClassDefFoundError} there must not cost the guest its survey.
     */
    private static void setFullySurveyed(MarketAPI market) {
        try {
            Misc.setFullySurveyed(market, null, false);
            return;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class,
                    "Misc.setFullySurveyed unavailable; applying its writes directly", ex);
        }
        List<MarketConditionAPI> conditions = market.getConditions();
        if (conditions != null) {
            for (MarketConditionAPI condition : conditions) {
                if (condition != null) {
                    condition.setSurveyed(true);
                }
            }
        }
        market.setSurveyLevel(MarketAPI.SurveyLevel.FULL);
    }

    /**
     * {@code Misc.hasRuins} without the {@code Misc} class dependency — the four condition ids are
     * compile-time constants ({@code util/Misc.java:5883-5889}).
     */
    private static boolean hasRuins(MarketAPI market) {
        return market.hasCondition(Conditions.RUINS_SCATTERED)
                || market.hasCondition(Conditions.RUINS_WIDESPREAD)
                || market.hasCondition(Conditions.RUINS_EXTENSIVE)
                || market.hasCondition(Conditions.RUINS_VAST);
    }

    /**
     * Mirror the {@code $ruinsExplored} flag vanilla's {@code salRuins_postSalvagePerform} rule sets
     * on the acting client only. One-way: the flag is never cleared, so a report that says anything
     * but {@code true} is ignored rather than unsetting a flag the local player earned.
     */
    private void applyRuinsExploredToEngine(CoopWorldDelta delta) {
        if (!Boolean.parseBoolean(delta.newStateJson().trim())) {
            return;
        }
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            return;
        }
        MarketAPI market = planetMarketForDelta(sector, delta);
        if (market == null) {
            return;
        }
        MemoryAPI memory = market.getMemoryWithoutUpdate();
        if (memory == null
                || memory.getBoolean(CoopSkeletonMutationWatcher.RUINS_EXPLORED_FLAG)) {
            return;
        }
        memory.set(CoopSkeletonMutationWatcher.RUINS_EXPLORED_FLAG, true);
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied RUINS_EXPLORED entity="
                + delta.entityId());
    }

    /** Resolves the planet market a {@link CoopWorldDelta.Kind#SURVEY}-family delta targets. */
    private MarketAPI planetMarketForDelta(SectorAPI sector, CoopWorldDelta delta) {
        SectorEntityToken entity = findEntityForDelta(sector, delta.entityId());
        MarketAPI market = entity == null ? null : entity.getMarket();
        if (market == null) {
            CoopLog.warn(CoopCampaignReplicator.class, delta.kind() + " for entity "
                    + delta.entityId() + " with no market here; skipping");
        }
        return market;
    }

    /**
     * Slow poll for the skeleton mutations that have no usable capture event — campaign objective
     * ownership (the war sim's own listener is the sim we suppress guest-side), story gate activation
     * (no event at all), and since Phase 12c planet survey levels plus ruins exploration (four of the
     * five survey mutation paths fire no listener, and rules.csv sets {@code $ruinsExplored} directly).
     *
     * <p><b>Survey and ruins run on both roles</b> for the same reason objectives do: both players
     * survey, and the flip has to reach the other side either way. Apply is max-wins on the level's
     * ordinal, which makes the two independent polls converge no matter what order the deltas land in.
     *
     * <p><b>Objectives run on both roles</b> (Phase 12c, plan gap 3b). The guest can capture a comm
     * relay / nav buoy / sensor array through its own local interaction dialog — {@code
     * Objectives.control} runs entirely client-side — and before this the flip stayed guest-local
     * until the host's war sim happened to overwrite it. Reporting upward on the same
     * {@code WORLD_DELTA(OBJECTIVE_OWNERSHIP)} channel makes the guest's capture authoritative: the
     * host applies it in {@link #applyObjectiveOwnershipToEngine} and rebroadcasts, and the ledger's
     * latest-wins payload dedup absorbs both the host's echo back to the guest and the guest's own
     * next poll (which sees the value it already recorded).
     *
     * <p><b>Gates run on both roles too.</b> They were host-only on the reasoning that the guest's
     * producers were suppressed sims, which is true of the war sim but not of the gate <em>scan</em>:
     * that is a plain rules.csv dialog option ({@code gateScanSel}) the guest runs locally, so a
     * guest scan never left the guest. Reversing the restriction is safe for the same two reasons
     * objectives are: every gate write is set-only and monotone
     * ({@link CoopSkeletonMutationWatcher#decideGate}), so the two polls converge rather than
     * oscillate; and {@link #handleWorldDelta} records the applied payload in the ledger, so the
     * applying side's own next poll reads back a value the ledger already holds and
     * {@link #emitSkeletonDelta} drops it. The host still owns the story flags — the guest cannot set
     * {@code $gatesActive} on its own — and it is the host&rarr;guest half of the same payload that
     * carries {@code $canScanGates}, which is what lets the guest be offered the scan at all.
     *
     * <p><b>Deciv stays host-only.</b> Its guest producer really is suppressed, and a guest-sourced
     * DECIV would delete a colony out of the authoritative world; {@link CoopWorldDelta.Kind#hostOnly}
     * refuses it on arrival.
     */
    private void tickSkeletonMutations() {
        if (!isActive()) {
            return;
        }
        long nowMillis = now();
        if (nowMillis - lastSkeletonPollMillis < SKELETON_POLL_INTERVAL_MILLIS) {
            return;
        }
        lastSkeletonPollMillis = nowMillis;
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null) {
                return;
            }
            MemoryAPI sectorMemory = sector.getMemoryWithoutUpdate();
            boolean gatesActive = sectorMemory != null
                    && sectorMemory.getBoolean(GateEntityPlugin.GATES_ACTIVE);
            boolean canUseGates = sectorMemory != null
                    && sectorMemory.getBoolean(GateEntityPlugin.PLAYER_CAN_USE_GATES);
            boolean canScanGates = sectorMemory != null
                    && sectorMemory.getBoolean(GateEntityPlugin.CAN_SCAN_GATES);

            Map<String, String> objectiveOwners = new LinkedHashMap<>();
            Map<String, String> gateStates = new LinkedHashMap<>();
            Map<String, String> surveyLevels = new LinkedHashMap<>();
            Map<String, String> ruinsExplored = new LinkedHashMap<>();
            Map<String, String> siteStates = new LinkedHashMap<>();
            for (LocationAPI location : sector.getAllLocations()) {
                if (location == null) {
                    continue;
                }
                collectObjectiveOwners(location, objectiveOwners);
                collectSurveyState(location, surveyLevels, ruinsExplored);
                collectGateStates(location, gatesActive, canUseGates, canScanGates, gateStates);
                collectSiteStates(location, siteStates);
            }
            for (CoopSkeletonMutationWatcher.Flip flip
                    : skeletonWatcher.diffObjectiveOwners(objectiveOwners)) {
                emitSkeletonDelta(CoopWorldDelta.Kind.OBJECTIVE_OWNERSHIP, flip);
            }
            for (CoopSkeletonMutationWatcher.Flip flip
                    : skeletonWatcher.diffSurveyLevels(surveyLevels)) {
                emitSkeletonDelta(CoopWorldDelta.Kind.SURVEY, flip);
            }
            for (CoopSkeletonMutationWatcher.Flip flip
                    : skeletonWatcher.diffRuinsExplored(ruinsExplored)) {
                emitSkeletonDelta(CoopWorldDelta.Kind.RUINS_EXPLORED, flip);
            }
            for (CoopSkeletonMutationWatcher.Flip flip
                    : skeletonWatcher.diffGateStates(gateStates)) {
                emitSkeletonDelta(CoopWorldDelta.Kind.GATE_ACTIVATED, flip);
            }
            for (CoopSkeletonMutationWatcher.Flip flip
                    : skeletonWatcher.diffSiteStates(siteStates)) {
                emitSkeletonDelta(CoopWorldDelta.Kind.SITE_STATE, flip);
            }
            if (CoopNexCompat.enabled()) {
                npcMarketSync.poll(isHost());
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Skeleton mutation poll failed", ex);
        }
    }

    /**
     * Keys on the coop id for a player-built objective and on the engine id for a gen-time one, the
     * same rule {@link #consumeKeyIfTracked} uses. A built objective comes out of
     * {@code addCustomEntity(null, ...)}, so its engine id is minted per client and an ownership flip
     * reported under it could never resolve on the peer — which is exactly the
     * "OBJECTIVE_OWNERSHIP for unknown entity" warn this removes.
     */
    private void collectObjectiveOwners(LocationAPI location, Map<String, String> out) {
        List<SectorEntityToken> objectives = location.getEntitiesWithTag(Tags.OBJECTIVE);
        if (objectives == null) {
            return;
        }
        for (SectorEntityToken objective : objectives) {
            if (objective == null || objective.getId() == null || objective.getFaction() == null) {
                continue;
            }
            out.put(coopIdOrEngineId(objective), objective.getFaction().getId());
        }
    }

    /** The coop id a replicated entity was tagged with, or its engine id when it has none. */
    private static String coopIdOrEngineId(SectorEntityToken entity) {
        MemoryAPI memory = entity.getMemoryWithoutUpdate();
        Object coopId = memory == null ? null : memory.get(CoopWorldEntitySpawn.COOP_ENTITY_TAG);
        if (coopId != null && !String.valueOf(coopId).isBlank()) {
            return String.valueOf(coopId);
        }
        return CoopEntityIds.keyOf(entity);
    }

    private void collectGateStates(LocationAPI location, boolean gatesActive, boolean canUseGates,
                                   boolean canScanGates, Map<String, String> out) {
        List<SectorEntityToken> gates = location.getEntitiesWithTag(Tags.GATE);
        if (gates == null) {
            return;
        }
        for (SectorEntityToken gate : gates) {
            if (gate == null || gate.getId() == null) {
                continue;
            }
            out.put(CoopEntityIds.keyOf(gate), CoopSkeletonMutationWatcher.encodeGateState(
                    GateEntityPlugin.isScanned(gate), gatesActive, canUseGates, canScanGates));
        }
    }

    /**
     * Salvage sites whose guardians were beaten or which were brought online (the repaired
     * hypershunt, the opened cryosleeper). Only the non-default ones go in the map: the watcher takes
     * a site it has not seen as default, so the sector's thousand-odd untouched sites cost one memory
     * read each and no map entry.
     *
     * <p>Keyed like the objectives: the coop id for a coop-spawned site, else the gen-time (or abyssal
     * encounter) id. Wrecks are left out: they carry no guardians or repairs, and the wreck sync owns
     * their identity.
     */
    private void collectSiteStates(LocationAPI location, Map<String, String> out) {
        List<SectorEntityToken> sites = location.getEntitiesWithTag(Tags.SALVAGEABLE);
        if (sites == null) {
            return;
        }
        for (SectorEntityToken site : sites) {
            if (site == null || site.getId() == null || site instanceof CampaignFleetAPI) {
                continue;
            }
            MemoryAPI memory = site.getMemoryWithoutUpdate();
            if (memory == null || memory.contains(coop.ambient.CoopWreckBridge.WRECK_ID_KEY)) {
                continue;
            }
            boolean defeated = memory.getBoolean(CoopSkeletonMutationWatcher.SITE_DEFEATED_FLAG);
            boolean usable = memory.getBoolean(CoopSkeletonMutationWatcher.SITE_USABLE_FLAG);
            if (defeated || usable) {
                out.put(coopIdOrEngineId(site),
                        CoopSkeletonMutationWatcher.encodeSiteState(defeated, usable));
            }
        }
    }

    /**
     * Copies a partner's beaten guardians and repairs onto this engine's copy of the site. The
     * guardian half is the same three writes vanilla makes on an outright win
     * ({@code SalvageDefenderInteraction.java:110-113}): drop the defenders, mark them beaten, and
     * stop the script that keeps a damaged guardian fleet alive between visits. While this player is
     * in a dialog with the very site, only the flag is written; vanilla's next roll
     * ({@code SalvageGenFromSeed.java:403-497}) reads it and finds no guardians, and pulling the
     * defender fleet out from under an open dialog could break it.
     *
     * <p>The target must be a salvage site that keys to the same id here, the same symmetric check
     * {@link #findConsumeTarget} makes, so a runtime-minted id that names something else on this
     * engine is never touched.
     */
    private void applySiteStateToEngine(CoopWorldDelta delta) {
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            return;
        }
        SectorEntityToken site = findEntityForDelta(sector, delta.entityId());
        if (site == null || site instanceof CampaignFleetAPI || !site.hasTag(Tags.SALVAGEABLE)
                || !delta.entityId().equals(coopIdOrEngineId(site))) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop SITE_STATE ignored: no salvage site "
                    + delta.entityId() + " on this engine");
            return;
        }
        MemoryAPI memory = site.getMemoryWithoutUpdate();
        if (memory == null) {
            return;
        }
        CoopSkeletonMutationWatcher.SiteApply apply = CoopSkeletonMutationWatcher.decideSite(
                CoopSkeletonMutationWatcher.decodeSiteState(delta.newStateJson()),
                memory.getBoolean(CoopSkeletonMutationWatcher.SITE_DEFEATED_FLAG),
                memory.getBoolean(CoopSkeletonMutationWatcher.SITE_USABLE_FLAG));
        if (apply.isNoOp()) {
            return;
        }
        if (apply.setDefeated()) {
            if (!inDialogWith(site)) {
                memory.unset("$hasDefenders");
                memory.unset("$defenderFleet");
                site.removeScriptsOfClass(
                        com.fs.starfarer.api.impl.campaign.rulecmd.salvage.FleetAdvanceScript.class);
            }
            memory.set(CoopSkeletonMutationWatcher.SITE_DEFEATED_FLAG, true);
        }
        if (apply.setUsable()) {
            memory.set(CoopSkeletonMutationWatcher.SITE_USABLE_FLAG, true);
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied SITE_STATE entity="
                + delta.entityId() + " " + apply);
    }

    /** Whether this player's open interaction dialog, if any, is with {@code entity}. */
    private static boolean inDialogWith(SectorEntityToken entity) {
        try {
            com.fs.starfarer.api.campaign.CampaignUIAPI ui = Global.getSector().getCampaignUI();
            InteractionDialogAPI dialog = ui == null ? null : ui.getCurrentInteractionDialog();
            return dialog != null && dialog.getInteractionTarget() == entity;
        } catch (RuntimeException | LinkageError ex) {
            return true;
        }
    }

    /**
     * Reads every non-star planet's survey level and, for the ones that have ruins, whether those
     * ruins have been salvaged. Both roles: either player can survey, and the survey-data special
     * item can raise the level of a planet light-years from the player who cracked the cache, so the
     * walk is sector-wide rather than scoped to the acting client's system.
     *
     * <p>Ruins-bearing planets are fed on every pass with their current {@code true}/{@code false}
     * value rather than only when explored — the watcher only reports a change to an entry it has
     * seen before, so a map that omits the unexplored planets would never notice one becoming
     * explored.
     */
    private void collectSurveyState(LocationAPI location, Map<String, String> surveyOut,
                                    Map<String, String> ruinsOut) {
        List<PlanetAPI> planets = location.getPlanets();
        if (planets == null) {
            return;
        }
        for (PlanetAPI planet : planets) {
            if (planet == null || planet.isStar() || planet.getId() == null) {
                continue;
            }
            MarketAPI market = planet.getMarket();
            if (market == null) {
                continue;
            }
            MarketAPI.SurveyLevel level = market.getSurveyLevel();
            if (level != null) {
                surveyOut.put(CoopEntityIds.keyOf(planet), level.name());
            }
            if (hasRuins(market)) {
                MemoryAPI memory = market.getMemoryWithoutUpdate();
                ruinsOut.put(CoopEntityIds.keyOf(planet), Boolean.toString(memory != null
                        && memory.getBoolean(CoopSkeletonMutationWatcher.RUINS_EXPLORED_FLAG)));
            }
        }
    }

    /**
     * Record this client's own capture in the ledger (so the peer's echo is inert) and send it. On
     * the host that is a broadcast; on the guest it is the upward report the host then integrates.
     */
    private void emitSkeletonDelta(CoopWorldDelta.Kind kind, CoopSkeletonMutationWatcher.Flip flip) {
        if (emitWorldDelta(kind, flip.entityId(), flip.state())) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop captured " + kind + " entity="
                    + flip.entityId() + " state=" + flip.state());
        }
    }

    /**
     * Records one of this engine's own non-consuming captures in the ledger and sends it, returning
     * whether the ledger accepted it as new. Recording before sending is what makes the peer's echo
     * inert on the originator; every poller-driven kind goes through here.
     */
    private boolean emitWorldDelta(CoopWorldDelta.Kind kind, String entityId, String payload) {
        CoopWorldDelta delta = new CoopWorldDelta(entityId, kind, false, payload,
                session.localPlayerId());
        if (!worldLedger.apply(delta)) {
            return false;
        }
        reportWorldDelta(delta);
        return true;
    }

    /**
     * Teardown: say loudly what the hidden-base hold queues never got to send, and empty them.
     *
     * <p>A pairing that never lands means the host destroyed the base, or the guest never
     * reconciled it, and the traffic parked behind it is now unsendable. It describes goods that
     * moved on this engine and did not move on the other, so it belongs in the log by name rather
     * than being dropped quietly.
     */
    private void reportUnflushedBaseTraffic() {
        if (!heldMarketTxns.isEmpty()) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop session ended with " + heldMarketTxns.size()
                    + " MARKET_TXN(s) still held for unpaired hidden bases; the partner never saw: "
                    + heldMarketTxns);
            heldMarketTxns.clear();
        }
        if (!pendingUnlockReports.isEmpty()) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop session ended with "
                    + pendingUnlockReports.size() + " storage unlock(s) still unreported for"
                    + " unpaired hidden bases; the partner's locker stays shut at: "
                    + pendingUnlockReports);
            pendingUnlockReports.clear();
        }
    }

    /**
     * The same, for a <em>baseline</em>: records the ledger entry idempotently and sends regardless
     * of whether the ledger already held it (red-team P0-1).
     *
     * <p>A reconnect grace is not a teardown — {@code campaignReplicatorShouldBeActive()} keeps this
     * replicator alive across it — so the pollers kept running with no peer attached and
     * {@link #emitWorldDelta} kept burning ledger entries on sends that
     * {@code CoopNetService.send} dropped into an empty peer list. The resume's
     * {@link #rearmSessionBaselines()} re-arms the two pollers, but their first send would then be
     * <em>refused</em> by the ledger for exactly the deltas that were lost. Clearing the ledger
     * instead is not an option: it also holds the CONSUME set, and re-consuming a salvage entity is
     * a double-loot.
     */
    private void emitWorldDeltaBaseline(CoopWorldDelta.Kind kind, String entityId, String payload) {
        CoopWorldDelta delta = new CoopWorldDelta(entityId, kind, false, payload,
                session.localPlayerId());
        worldLedger.apply(delta);
        reportWorldDelta(delta);
    }

    /**
     * Re-arms the two once-per-session Phase 32 channels for a resume (red-team P0-1). Called from
     * the pump's forced full rebroadcast, alongside the NPC set, the base set and the roster.
     *
     * <p>Neither channel heals on its own. The storage-unlock baseline is taken once per session and
     * the commission's first poll is likewise once per session, so a fee paid or a commission signed
     * or ended while the peer was away simply never reached it: the guest's locker stayed shut for
     * the rest of the session (and it could be charged the fee a second time), and its
     * military-submarket access clause read the wrong answer until the host's next commission change.
     */
    public void rearmSessionBaselines() {
        relationSetOwed = true;
        stateTracker.reset();
        storageUnlockSync.reset();
        commissionSync.reset();
        // #62: rearm, not reset: the partner's parked story values outlive a resume.
        storyOutcomes.rearm();
        nexActions.rearm();
        supportFleets.rearm();
        colonyGrowth.rearm();
        colonyDamage.rearm();
        if (CoopNexCompat.enabled() && isActive()) {
            npcMarketSync.rearm(isHost());
        }
    }

    /**
     * Phase 32: storage unlocks. Both roles poll, because either player can pay the fee; the host
     * additionally ships a once-per-session baseline of everything already unlocked, which is the
     * only way a guest joining an older campaign learns about unlocks paid before it arrived.
     */
    private void tickStorageUnlock() {
        try {
            if (isHost()) {
                for (String marketId : storageUnlockSync.takeBaseline()) {
                    if (findMarket(marketId) == null) {
                        // A flag for a market this engine cannot resolve (red-team P2-6/P1-3):
                        // a pirate base destroyed campaigns ago, a decivilized colony, or a phantom
                        // some earlier version wrote under a guest-local id. Sending it makes the
                        // receiver add its own copy of the dead key, so both saves grow and the
                        // baseline burst grows with them, forever. The key itself is kept -- a
                        // market that gets rebuilt under the same id is still worth opening.
                        CoopLog.warn(CoopCampaignReplicator.class, "Coop STORAGE_UNLOCK baseline"
                                + " skipped: no market here for id=" + marketId);
                        continue;
                    }
                    emitWorldDeltaBaseline(CoopWorldDelta.Kind.STORAGE_UNLOCK, marketId, "true");
                }
            }
            String unlocked = storageUnlockSync.pollDockedUnlock(now());
            if (unlocked != null) {
                pendingUnlockReports.add(unlocked);
            }
            flushPendingUnlockReports();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Storage-unlock poll failed", ex);
        }
    }

    /**
     * Reports every captured unlock whose market this engine can name to the peer.
     *
     * <p>An unlock paid at a hidden base the guest has not been paired with yet stays in the queue
     * (red-team P1-3). Reporting it under the local id wrote
     * {@code coop.storageUnlocked:<guest genUID>} into the <em>host's</em> persistent data — a
     * market the host does not have and never will, which its own baseline then re-broadcast every
     * session forever — while the host's actual locker at that base stayed shut. Nothing could clean
     * that up either: the flag migration runs on the side that <em>learns</em> a mapping, and the
     * host never learns one. The local flag is already set, so the paying player's own locker is
     * open either way; only the report waits.
     */
    private void flushPendingUnlockReports() {
        if (pendingUnlockReports.isEmpty()) {
            return;
        }
        for (Iterator<String> it = pendingUnlockReports.iterator(); it.hasNext(); ) {
            String unlocked = it.next();
            if (holdUntilBasePaired(unlocked)) {
                continue;
            }
            it.remove();
            // Phase 32 addition A: the poll reads the local market behind the dialog, so a hidden
            // base's unlock must be reported under the host's id or the far side flags a market that
            // does not exist there.
            String wireUnlocked = marketIds.toWire(unlocked);
            if (emitWorldDelta(CoopWorldDelta.Kind.STORAGE_UNLOCK, wireUnlocked, "true")) {
                CoopLog.info(CoopCampaignReplicator.class,
                        "Coop captured STORAGE_UNLOCK market=" + wireUnlocked
                                + localSuffix(unlocked, wireUnlocked));
            }
        }
    }

    /**
     * #81: story-quest outcomes. Both roles poll, because either player plays the quests; baselines
     * and the host's answers go past the ledger, live changes through it.
     */
    private void tickStoryOutcomes() {
        // #20: a reconnect grace keeps the replicator active; a poll now would report a change into
        // a dead link and mark it sent. Not polling leaves it for the first poll after the resume.
        if (!service.isConnected()) {
            return;
        }
        try {
            for (CoopStoryOutcomeSync.Send send : storyOutcomes.poll(now(), isHost())) {
                CoopStoryOutcomes.Change change = send.change();
                if (send.force()) {
                    emitWorldDeltaBaseline(CoopWorldDelta.Kind.STORY_FLAG, change.entityId(),
                            change.payload());
                } else if (emitWorldDelta(CoopWorldDelta.Kind.STORY_FLAG, change.entityId(),
                        change.payload())) {
                    CoopLog.info(CoopCampaignReplicator.class, "Coop captured STORY_FLAG " + change);
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Story-outcome poll failed", ex);
        }
    }

    /**
     * Host: decides a guest's story change, writing it when it is taken and answering with the
     * host's value when it is not.
     */
    private CoopStoryOutcomeSync.Decision admitGuestStoryChange(CoopWorldDelta delta) {
        CoopStoryOutcomes.Change change = CoopStoryOutcomes.Change.decode(delta.entityId(),
                delta.newStateJson());
        CoopStoryOutcomeSync.Decision decision;
        replayGuard.begin();
        try {
            decision = storyOutcomes.receive(change, true);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply STORY_FLAG", ex);
            return CoopStoryOutcomeSync.Decision.REFUSED;
        } finally {
            replayGuard.end();
        }
        switch (decision) {
            case REFUSED -> CoopLog.warn(CoopCampaignReplicator.class, "Coop refused STORY_FLAG entity="
                    + delta.entityId() + " from " + delta.actingPlayerId()
                    + ": not a shared story outcome");
            case CONFLICT -> {
                CoopStoryOutcomes.Change answer = storyOutcomes.answer(change);
                CoopLog.info(CoopCampaignReplicator.class, "Coop kept the host's STORY_FLAG "
                        + answer + " over the guest's " + change);
                if (isActive()) {
                    emitWorldDeltaBaseline(CoopWorldDelta.Kind.STORY_FLAG, answer.entityId(),
                            answer.payload());
                }
            }
            default -> {
                // APPLIED / ALREADY continue through the ledger; PARKED waits for the mission here.
            }
        }
        return decision;
    }

    /**
     * Phase 32: the host's commission, mirrored to the guest as one memory key. The poll is
     * host-only; the guest runs {@link CoopGuestCommissionGuard}, which retires a commission the
     * guest's own engine started (a Nexerelin faction start grants one during sector setup).
     */
    private void tickCommission() {
        if (isGuest()) {
            try {
                guestCommissionGuard.tick(true, commissionSync.lastRemoteValue(), now());
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Guest commission guard failed", ex);
            }
            return;
        }
        if (!isHost()) {
            return;
        }
        try {
            String factionId = commissionSync.poll(now());
            if (factionId == null) {
                return;
            }
            if (commissionSync.lastPollWasSessionBaseline()) {
                // The session's first read, and it goes out whatever it says and whatever the ledger
                // already holds (red-team P0-1/P1-5). After a resume the ledger's COMMISSION entry
                // is whatever the pre-outage host last polled, which is exactly the value the
                // returning peer may be wrong about.
                emitWorldDeltaBaseline(CoopWorldDelta.Kind.COMMISSION,
                        CoopCommissionSync.ENTITY_ID, factionId);
                CoopLog.info(CoopCampaignReplicator.class, "Coop sending COMMISSION baseline faction="
                        + CoopCommissionSync.describe(factionId));
                return;
            }
            if (emitWorldDelta(CoopWorldDelta.Kind.COMMISSION,
                    CoopCommissionSync.ENTITY_ID, factionId)) {
                CoopLog.info(CoopCampaignReplicator.class,
                        "Coop captured COMMISSION faction=" + CoopCommissionSync.describe(factionId));
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Commission poll failed", ex);
        }
    }

    /**
     * Archon track ({@code coop.nexerelinCompat}): the guest sends the Nexerelin actions its dialogs
     * and agents queued; the host sends its alliances and governed colonies when they change. Here
     * beside the commission because, like it, it must run with the player parked in hyperspace.
     */
    private void sendNexAction(String record) {
        send(CoopMessages.nexAction(session.sessionId(), service.nextSeq(), now(), record));
    }

    /**
     * Archon track ({@code coop.guestSupportFleets}): the guest forwards its support fleet requests and
     * orders; the host sends its set of support fleets when it changes. Beside the commission for the
     * same reason as the Nexerelin actions: a request can be made with the fleet in hyperspace.
     */
    private void sendSupportFleet(String record) {
        send(CoopMessages.supportFleet(session.sessionId(), service.nextSeq(), now(), record));
    }

    private static boolean supportFleetsOn() {
        return coop.config.CoopArchonMode.on(coop.config.CoopOptionsPolicy.active(),
                coop.config.CoopOptionsRegistry.GUEST_SUPPORT_FLEETS);
    }

    private void tickSupportFleets() {
        try {
            supportFleets.tick(supportFleetsOn(), isHost(), now());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop support fleets tick failed", ex);
        }
    }

    /** The support fleet core, for the test bridge. */
    public CoopSupportFleets supportFleetsForBridge() {
        return supportFleets;
    }

    private void tickNexActions() {
        if (!CoopNexCompat.enabled()) {
            return;
        }
        try {
            nexActions.tick(isHost(), now());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop Nexerelin actions tick failed", ex);
        }
    }

    /** Vanilla colony-deciv hook; the only capture point for {@link CoopWorldDelta.Kind#DECIV}. */
    private final class DecivCapture implements ColonyDecivListener {
        @Override
        public void reportColonyAboutToBeDecivilized(MarketAPI market, boolean fullyDestroyed) {
            // No-op: the market still holds its pre-deciv state here, and the guest reproduces the
            // whole transition from the completed report below.
        }

        @Override
        public void reportColonyDecivilized(MarketAPI market, boolean fullyDestroyed) {
            captureDeciv(market, fullyDestroyed);
        }
    }

    /**
     * Per-frame salvage watcher: when a salvageable entity at the local player's location disappears
     * (salvaged/disassembled), report it as a CONSUME world-delta so the other client removes the
     * same entity. Deterministic worldgen means the entity id matches across both clients.
     */
    public void tickWorldDeltas() {
        if (!isActive()) {
            return;
        }
        // Self-throttled, and deliberately ahead of the hyperspace early-return below: objectives and
        // gates flip whether or not the polling client is sitting in a star system.
        tickSkeletonMutations();
        // Same reason (Phase 32): a dialog can be open and a commission can be signed or lost with
        // the player's fleet parked in hyperspace, and the salvage scan below returns early there.
        tickStorageUnlock();
        tickCommission();
        tickStoryOutcomes();
        tickNexActions();
        tickSupportFleets();
        long nowMillis = now();
        if (!shouldScanSalvage(lastSalvageScanMillis, nowMillis)) {
            return;
        }
        lastSalvageScanMillis = nowMillis;
        try {
            SectorAPI sector = Global.getSector();
            CampaignFleetAPI player = sector == null ? null : sector.getPlayerFleet();
            LocationAPI location = player == null ? null : player.getContainingLocation();
            if (location == null) {
                trackedSalvageables.clear();
                watchedLocationId = null;
                return;
            }
            // Scratch set, cleared and refilled: a fresh HashSet per pass was pure churn.
            Set<String> current = salvageScanScratch;
            current.clear();
            constructionScratch.clear();
            if (location.isHyperspace()) {
                // #15: hyperspace watches only the cargo pods this mod replicated (see
                // hyperspaceConsumeKey). Pods dropped there are SPAWNed to the partner, and without
                // this their pickup or decay never reached the other game.
                collectHyperspaceConsumeKeys(location, current);
            } else for (SectorEntityToken entity : location.getAllEntities()) {
                // One getMemoryWithoutUpdate() per entity, not two — the call allocates a Memory for
                // entities that lack one, so the old track-then-key pair did that twice over the whole
                // location every frame.
                String key = consumeKeyIfTracked(entity);
                if (key != null) {
                    current.add(key);
                    observePodState(entity, key);
                    // Same diff, other direction: an id that is present now and was not last pass is
                    // a new entity. Only player constructions are worth a SPAWN.
                    if (!trackedSalvageables.contains(key) && isReplicableConstruction(entity)) {
                        constructionScratch.add(entity);
                    }
                }
            }
            observeDebrisFields(location);
            // Entering a new location: re-seed the baseline silently (the old location's entities are
            // "gone" only because the player moved, not because they were salvaged).
            if (!Objects.equals(CoopLocations.keyOf(location), watchedLocationId)) {
                watchedLocationId = CoopLocations.keyOf(location);
                trackedSalvageables.clear();
                trackedSalvageables.addAll(current);
                constructionScratch.clear();
                if (CoopDebug.diagnosticsEnabled()) {
                    dumpOrbitDiagnostics(location); // dormant; opt-in via CoopDebug
                }
                return;
            }
            // Adds before removes, deliberately: a construction consumes a stable location in the
            // same frame it creates the objective, and reporting the SPAWN first means the peer has
            // the replacement before the CONSUME for what it replaced arrives.
            for (int i = 0; i < constructionScratch.size(); i++) {
                SectorEntityToken built = constructionScratch.get(i);
                String previousKey = consumeKeyIfTracked(built);
                String coopId = reportLocalConstruction(built, location);
                if (coopId != null) {
                    // Tagging changed the entity's consume key from its engine id to its coop id;
                    // the scratch set still holds the old one, and leaving it there would make the
                    // next pass see the engine id vanish and report a phantom CONSUME.
                    current.remove(previousKey);
                    current.add(coopId);
                }
            }
            constructionScratch.clear();
            // A tracked entity that is no longer present was consumed by the local player this pass.
            // Collected first because the report path is free to touch the tracked set.
            salvageConsumedScratch.clear();
            for (String id : trackedSalvageables) {
                if (!current.contains(id)) {
                    salvageConsumedScratch.add(id);
                }
            }
            for (int i = 0; i < salvageConsumedScratch.size(); i++) {
                String id = salvageConsumedScratch.get(i);
                trackedSalvageables.remove(id);
                podStates.remove(id);
                reportLocalSalvageConsume(id);
            }
            salvageConsumedScratch.clear();
            trackedSalvageables.addAll(current);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Salvage watcher failed", ex);
        }
    }

    /** The salvage watcher's timer gate (pure, unit-tested). First pass after a reset always runs. */
    static boolean shouldScanSalvage(long lastScanMillis, long nowMillis) {
        if (lastScanMillis == 0L) {
            return true; // fresh session / post-reset: seed the baseline on the first frame
        }
        long elapsed = nowMillis - lastScanMillis;
        return elapsed < 0L || elapsed >= SALVAGE_SCAN_INTERVAL_MILLIS; // negative = clock stepped back
    }

    /**
     * Dormant diagnostic (off unless {@link CoopDebug#diagnosticsEnabled()}): dump the intrinsic
     * circular-orbit parameters of every orbiting entity in a location, sorted by id, so the host and
     * guest logs can be diffed line-for-line. {@code radius+period+angle} mismatch on the same id =
     * non-deterministic orbit (e.g. the fringe jump-point); matching geometry with a tiny angle delta
     * scaling with 1/period = clock drift. Logged once per system entry while enabled.
     */
    private void dumpOrbitDiagnostics(LocationAPI location) {
        try {
            List<SectorEntityToken> orbiting = new ArrayList<>();
            for (SectorEntityToken e : location.getAllEntities()) {
                if (e instanceof CampaignFleetAPI || e.getOrbit() == null) {
                    continue;
                }
                orbiting.add(e);
            }
            orbiting.sort((a, b) -> String.valueOf(a.getId()).compareTo(String.valueOf(b.getId())));
            CoopLog.info(CoopCampaignReplicator.class, "Coop orbit-dump BEGIN loc=" + location.getId()
                    + " name=" + location.getName() + " entities=" + orbiting.size()
                    + " role=" + service.role());
            for (SectorEntityToken e : orbiting) {
                CoopLog.info(CoopCampaignReplicator.class, String.format(
                        "Coop orbit-dump id=%s type=%s focus=%s r=%.1f ang=%.2f period=%.2f pos=(%.1f,%.1f)",
                        e.getId(), e.getCustomEntityType(),
                        e.getOrbitFocus() == null ? "-" : CoopEntityIds.keyOf(e.getOrbitFocus()),
                        e.getCircularOrbitRadius(), e.getCircularOrbitAngle(), e.getCircularOrbitPeriod(),
                        e.getLocation().x, e.getLocation().y));
            }
            CoopLog.info(CoopCampaignReplicator.class, "Coop orbit-dump END loc=" + location.getId());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "orbit-dump failed", ex);
        }
    }

    /**
     * Host: ~1Hz, broadcast the current orbit angle of every orbiting body in the host player's
     * location, and in the guest's when that is a different system, so the guest can snap out
     * clock-drift in both.
     *
     * <p><b>Host-only was wrong, and it was measured wrong.</b> The old reasoning was that an orbit
     * desync is only visible when both players are in the same system. It is not. On 2026-09-13 with
     * the guest alone in Magec, the Magec Fringe Jump-point sat at (2709, 14537) on the guest and
     * (4671, -15566) on the host, and the Maxios Jump-point 484 su apart — so the guest "parked on
     * the jump point" was in open space as far as the host was concerned, and the host-positioned NPC
     * mirrors jumped in and out of nothing on the guest's map. Every host-authored position that
     * lands in the guest's system (fleet mirrors, encounters, anything keyed to a body) is wrong by
     * exactly that offset until the guest's own system is snapped.
     *
     * <p><b>Two locations were still not enough (S4-F, 2026-09-14).</b> The player locations are the
     * only ones that ever get reset, so every other system keeps its generated jump-point angles
     * forever. Planets are fine — their orbits are deterministic and both engines agree — but the
     * fringe jump-point's orbit is drawn non-deterministically: same focus, same radius, same period,
     * <em>different angle</em>. Magec's ({@code 19f}) sat at (2709, 14537) on the guest and
     * (4671, -15566) on the host, ~30k su apart on a 14.8k-su radius. A guest that jumps into a
     * system the host is not in therefore arrives next to its own stale copy of the in-system jump
     * point, and one second later the first snapshot for that system moves the jump point to the
     * host's angle, possibly to the far side of its orbit — the guest cannot leave the system it just
     * entered. So each tick also sends ONE extra snapshot for the next star system from a rotating
     * cursor ({@link #nextOrbitSweepSystem}), carrying that system's jump points and nothing else.
     *
     * <p>~100 systems in a vanilla sector means ~100 s to first-cover the whole map, after which
     * every jump point in it tracks the shared clock on its own: the reset carries focus, radius,
     * period <em>and</em> angle, so once the geometry matches, angle alone stays matched by the
     * clock reconciler. The periodic re-cover is the backstop for anything that is re-created or
     * re-orbited mid-session.
     *
     * <p><b>Cost stays bounded.</b> At most four snapshots per tick: the host's location, the
     * guest's when it differs, one managed encounter and one jump-point sweep system. The first two use the full
     * {@link #syncableOrbitBodies} filter; the sweep one uses the jump-point-only filter
     * ({@link #jumpPointOrbitBodies}), so it is a handful of entries rather than a system's worth,
     * and a system already sent as a player location this tick is skipped rather than sent twice.
     * The guest's location is read off {@link CoopGuestMirrorHandle#current()} — an O(1) field read,
     * null when no guest is paired or the mirror is not placed. The snapshots are separate
     * {@code ORBIT_SNAPSHOT} messages with their own {@code locationId} and the guest's
     * {@code applyOrbitSnapshot} is idempotent and location-keyed, so they land independently with
     * no keying change and no new message type. The managed encounter turn also repairs original
     * offscreen bodies, including a ghost's exact pose, after independent native batching.
     */
    public void tickOrbitSync() {
        if (!isHost() || !isActive()) {
            return;
        }
        long nowMillis = now();
        if (nowMillis - lastOrbitSyncMillis < ORBIT_SYNC_INTERVAL_MILLIS) {
            return;
        }
        lastOrbitSyncMillis = nowMillis;
        try {
            SectorAPI sector = Global.getSector();
            CampaignFleetAPI player = sector == null ? null : sector.getPlayerFleet();
            CampaignFleetAPI guestMirror = CoopGuestMirrorHandle.current();
            List<LocationAPI> locations = orbitSyncLocations(
                    player == null ? null : player.getContainingLocation(),
                    guestMirror == null ? null : guestMirror.getContainingLocation());
            boolean firstLocation = true;
            Set<String> sentThisTick = new HashSet<>();
            for (LocationAPI location : locations) {
                sentThisTick.add(CoopLocations.keyOf(location));
                List<SectorEntityToken> bodies = syncableOrbitBodies(location);
                List<CoopOrbitSync.OrbitEntry> entries = orbitEntries(bodies);
                // The breakdown tracks a single body count across ticks, so only the first location
                // feeds it; two locations taking turns would report a change every tick and say
                // nothing about either.
                if (firstLocation) {
                    maybeDumpOrbitBreakdown(bodies);
                    firstLocation = false;
                }
                if (!entries.isEmpty()) {
                    sentThisTick.add(CoopLocations.keyOf(location));
                    send(CoopMessages.orbitSnapshot(session.sessionId(), service.nextSeq(), nowMillis,
                            CoopLocations.keyOf(location), CoopOrbitSync.encode(entries)));
                }
            }
            String encounterSent = encounterOrbitSweep.publishNext(sector, nowMillis, sentThisTick);
            if (encounterSent != null) sentThisTick.add(encounterSent);
            tickOrbitSweep(sector, nowMillis, sentThisTick);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Orbit sync capture failed", ex);
        }
    }

    /**
     * S4-F: the third and last snapshot of an orbit-sync tick — the next star system on the rotating
     * cursor, jump points only. See {@link #tickOrbitSync()} for why every system (not just the two
     * the players stand in) needs its jump-point orbits reset.
     *
     * <p>The cursor advances by exactly one system per tick whether or not anything was sent, so a
     * sector of N systems is fully covered in N ticks and the cost per tick is one filtered walk of
     * one system's jump-point list. A system already sent above as a player location is skipped: it
     * just received the full snapshot, which is a superset of this one.
     */
    private void tickOrbitSweep(SectorAPI sector, long nowMillis, Set<String> sentThisTick) {
        List<StarSystemAPI> systems = sector.getStarSystems();
        if (systems == null || systems.isEmpty()) {
            return;
        }
        List<String> systemIds = new ArrayList<>(systems.size());
        for (StarSystemAPI system : systems) {
            systemIds.add(CoopLocations.keyOf(system));
        }
        OrbitSweepStep step = nextOrbitSweepSystem(systemIds, orbitSweepCursor, sentThisTick);
        orbitSweepCursor = step.nextCursor();
        if (step.index() >= 0) {
            StarSystemAPI system = systems.get(step.index());
            List<CoopOrbitSync.OrbitEntry> entries = orbitEntries(jumpPointOrbitBodies(system));
            if (!entries.isEmpty()) {
                orbitSweepSystemsSent++;
                orbitSweepJumpPointsSent += entries.size();
                send(CoopMessages.orbitSnapshot(session.sessionId(), service.nextSeq(), nowMillis,
                        CoopLocations.keyOf(system), CoopOrbitSync.encode(entries)));
                if (CoopDebug.diagnosticsEnabled()) {
                    CoopLog.info(CoopCampaignReplicator.class, "Coop jump-point orbit sweep sent loc="
                            + system.getId() + " jumpPoints=" + entries.size());
                }
            }
        }
        if (step.cycleCompleted()) {
            // One line per full pass over the sector (~100 s), not one per tick: this is the signal
            // that every jump point in the sector has had its orbit reset at least once.
            CoopLog.info(CoopCampaignReplicator.class, "Coop jump-point orbit sweep completed systems="
                    + orbitSweepSystemsSent + " jumpPoints=" + orbitSweepJumpPointsSent
                    + " scanned=" + systemIds.size());
            orbitSweepSystemsSent = 0;
            orbitSweepJumpPointsSent = 0;
        }
    }

    private void resetOrbitSweep() {
        orbitSweepCursor = 0;
        orbitSweepSystemsSent = 0;
        orbitSweepJumpPointsSent = 0;
        encounterOrbitSweep.reset();
    }

    /**
     * One step of the orbit sweep's rotating cursor. Pure so the rotation can be pinned without an
     * engine.
     *
     * @param systemIds     the sector's star-system ids, in the engine's order
     * @param cursor        the position to consider this tick (out-of-range restarts at 0, which is
     *                      what a sector whose system list shrank mid-session hands us)
     * @param alreadySent   ids already snapshot this tick as player locations
     * @return the system to send ({@code index == -1} for "nothing this tick"), the cursor for the
     *         next tick, and whether this step closed a full pass over the sector
     */
    static OrbitSweepStep nextOrbitSweepSystem(List<String> systemIds, int cursor, Set<String> alreadySent) {
        if (systemIds == null || systemIds.isEmpty()) {
            return new OrbitSweepStep(-1, null, 0, false);
        }
        int index = cursor < 0 || cursor >= systemIds.size() ? 0 : cursor;
        int nextCursor = (index + 1) % systemIds.size();
        String systemId = systemIds.get(index);
        // Advance past a skipped system rather than hunting for the next sendable one: the skip is a
        // system that already got a (larger) snapshot this tick, and one advance per tick is what
        // makes a full pass take exactly N ticks.
        boolean skip = systemId == null || (alreadySent != null && alreadySent.contains(systemId));
        return new OrbitSweepStep(skip ? -1 : index, skip ? null : systemId, nextCursor, nextCursor == 0);
    }

    /** {@link #nextOrbitSweepSystem} result: what to send, where the cursor lands, did a pass close. */
    record OrbitSweepStep(int index, String systemId, int nextCursor, boolean cycleCompleted) {
    }

    /** Captures the current circular orbit of each body, in the order given. */
    static List<CoopOrbitSync.OrbitEntry> orbitEntries(List<SectorEntityToken> bodies) {
        List<CoopOrbitSync.OrbitEntry> entries = new ArrayList<>(bodies.size());
        for (SectorEntityToken e : bodies) {
            String entityId = CoopEntityIds.keyOf(e);
            String focusId = CoopEntityIds.keyOf(e.getOrbitFocus());
            CoopOrbitSync.Pose pose = null;
            if (isOwnedEncounterGhost(e, entityId)) {
                Vector2f position = e.getLocation(), velocity = e.getVelocity();
                pose = new CoopOrbitSync.Pose(position.x, position.y, velocity.x, velocity.y, e.getFacing());
            }
            entries.add(new CoopOrbitSync.OrbitEntry(entityId, focusId,
                    e.getCircularOrbitRadius(), e.getCircularOrbitPeriod(),
                    e.getCircularOrbitAngle(), pose));
        }
        return entries;
    }

    private static boolean isOwnedEncounterGhost(SectorEntityToken entity, String entityId) {
        if (entityId == null || !entityId.startsWith("coopenc_") || !CoopWreckCodec.isNativeWreck(entity)) return false;
        MemoryAPI memory = entity.getMemoryWithoutUpdate();
        Object instance = memory == null ? null : memory.get(CoopEncounterWorld.ENCOUNTER_ID_KEY);
        Object ghostType = memory == null ? null : memory.get("$gsType");
        return instance instanceof String text && entityId.startsWith("coopenc_" + text + "_")
                && ghostType instanceof String type && !type.isEmpty();
    }

    /**
     * The locations one orbit-sync tick snapshots, host's first. Pure so it can be tested without an
     * engine: null (no fleet, no guest mirror) and hyperspace are both "nothing to sync", and the
     * guest's location is added only when it is a genuinely different one — identity first, then id,
     * because the same system can be reached through two references.
     */
    static List<LocationAPI> orbitSyncLocations(LocationAPI hostLocation, LocationAPI guestLocation) {
        List<LocationAPI> out = new ArrayList<>(2);
        if (isOrbitSyncableLocation(hostLocation)) {
            out.add(hostLocation);
        }
        if (isOrbitSyncableLocation(guestLocation) && !isSameLocation(hostLocation, guestLocation)) {
            out.add(guestLocation);
        }
        return out;
    }

    private static boolean isOrbitSyncableLocation(LocationAPI location) {
        return location != null && !location.isHyperspace();
    }

    private static boolean isSameLocation(LocationAPI a, LocationAPI b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        String aId = CoopLocations.keyOf(a);
        return aId != null && aId.equals(CoopLocations.keyOf(b));
    }

    /** Guest: snap local orbiting bodies to the host's angles (string-id first, then orbit signature). */
    private void applyOrbitSnapshot(CoopMessages.Message message) {
        if (!isGuest()) {
            return;
        }
        CoopMessages.Payload payload = CoopMessages.payload(message);
        String locationId = payload.requiredString("locationId");
        List<CoopOrbitSync.OrbitEntry> entries = CoopOrbitSync.decode(
                payload.requiredString("orbits"));
        SectorAPI sector = Global.getSector();
        if (sector == null || entries.isEmpty()) {
            return;
        }
        // Find the target system via the first resolvable stable-id body (its containing location);
        // entity ids are global but enumerating one location bounds the signature pool.
        LocationAPI location = null;
        for (CoopOrbitSync.OrbitEntry entry : entries) {
            if (CoopOrbitSync.isStableId(entry.entityId())) {
                SectorEntityToken token = CoopEntityIds.byId(sector, entry.entityId());
                if (token != null && token.getContainingLocation() != null) {
                    location = token.getContainingLocation();
                    break;
                }
            }
        }
        if (location == null) {
            // S4-F: the sweep's payloads are jump points only, and a system whose sole orbiting jump
            // point is the hex-id fringe one has no stable id to resolve through — the very system
            // this sweep exists to fix would be the one silently skipped. Star-system ids come out of
            // the seed-locked generation identical on both engines, so fall back to the message's
            // own locationId. Scanning the system list is affordable here: it only runs when the
            // entity path found nothing.
            location = starSystemById(sector, locationId);
            if (location == null) {
                return;
            }
        }
        replayGuard.begin();
        try {
            // Signature index of local syncable bodies, used only as a fallback when an entity id
            // doesn't resolve. (focus|radius|period; consumed entries are removed to break co-orbit
            // ties like the planet 'barad' sharing an orbit with the hex-id nav buoy.)
            Map<String, List<SectorEntityToken>> bySignature = new HashMap<>();
            for (SectorEntityToken e : syncableOrbitBodies(location)) {
                String focusId = CoopEntityIds.keyOf(e.getOrbitFocus());
                bySignature.computeIfAbsent(
                        CoopOrbitSync.signature(focusId, e.getCircularOrbitRadius(), e.getCircularOrbitPeriod()),
                        k -> new ArrayList<>()).add(e);
            }
            // Id index of the target location's entities, built in one pass. The old code called
            // sector.getEntityById() per entry — a sector-wide scan across every location — and at
            // ~70 entries/s that was a measured 67-82 ms frame stall once per second on the guest
            // (2026-08-20 frame-profiler session). Every body in the snapshot lives in one host
            // location, and under the seed-lock fingerprint the guest's same-id bodies live in the
            // same system, so bounding the lookup to the resolved location is also the safer match.
            Map<String, SectorEntityToken> localById = new HashMap<>();
            for (SectorEntityToken e : location.getAllEntities()) {
                if (e != null && e.getId() != null) {
                    localById.putIfAbsent(CoopEntityIds.keyOf(e), e);
                }
            }
            int snapped = 0;
            for (CoopOrbitSync.OrbitEntry entry : entries) {
                SectorEntityToken local = resolveLocalBody(entry, localById, bySignature);
                if (local != null) {
                    applyOrbitTo(local, entry, localById, sector);
                    snapped++;
                }
            }
            // 1 Hz, and the concat ran whether or not anything would read it (perf audit #18). It
            // earned its keep in the orbit-desync smoke tests, so it stays — behind the same
            // diagnostics gate as the orbit dump it is read alongside.
            // Rate-limited per location (#87): logged on a change of counts or once a minute.
            if (CoopDebug.diagnosticsEnabled()) {
                String suffix = orbitLogGate.admit(locationId, entries.size(), snapped, now());
                if (suffix != null) {
                    CoopLog.info(CoopCampaignReplicator.class, "Coop ORBIT_SNAPSHOT applied loc=" + locationId
                            + " entries=" + entries.size() + " snapped=" + snapped + suffix);
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply ORBIT_SNAPSHOT", ex);
        } finally {
            replayGuard.end();
        }
    }

    /**
     * The star system with this id, or null. {@code SectorAPI.getStarSystem} matches on <em>name</em>,
     * not id, so the id lookup has to walk the list.
     */
    private static LocationAPI starSystemById(SectorAPI sector, String locationId) {
        if (locationId == null || locationId.isEmpty()) {
            return null;
        }
        List<StarSystemAPI> systems = sector.getStarSystems();
        if (systems == null) {
            return null;
        }
        for (StarSystemAPI system : systems) {
            if (system != null && locationId.equals(CoopLocations.keyOf(system))) {
                return system;
            }
        }
        return null;
    }

    /**
     * Resolve the local body for a host orbit entry. ID first: it matches named bodies AND early-gen
     * hex bodies whose ids agree across instances (e.g. the fringe jump-point '1b9'), even when their
     * orbit itself differs — which is exactly why a signature-only match misses it. Falls back to the
     * orbit signature for any body whose id doesn't resolve.
     */
    private SectorEntityToken resolveLocalBody(CoopOrbitSync.OrbitEntry entry,
                                               Map<String, SectorEntityToken> localById,
                                               Map<String, List<SectorEntityToken>> bySignature) {
        SectorEntityToken byId = localById.get(entry.entityId());
        if (byId != null && isSyncableOrbit(byId)) {
            removeFromSignaturePool(bySignature, byId);
            return byId;
        }
        List<SectorEntityToken> candidates = bySignature.get(
                CoopOrbitSync.signature(entry.focusId(), entry.radius(), entry.period()));
        return candidates != null && !candidates.isEmpty() ? candidates.remove(0) : null;
    }

    /**
     * Align a local body to the host entry. If the orbit geometry matches (the common, deterministic
     * case), snap only the angle (preserves any spin / point-down orbit). If radius or period differ
     * — a non-deterministically generated orbit like the fringe jump-point — reset the whole circular
     * orbit so distance and angle both match the host.
     */
    static void applyOrbitTo(SectorEntityToken local, CoopOrbitSync.OrbitEntry entry,
                              Map<String, SectorEntityToken> localById, SectorAPI sector) {
        if (entry.pose() != null && (!entry.entityId().equals(CoopEntityIds.keyOf(local))
                || !isOwnedEncounterGhost(local, entry.entityId())))
            throw new IllegalArgumentException("Exact orbit pose target is not the shared native ghost");
        boolean orbitGeometryDiffers = Math.abs(local.getCircularOrbitRadius() - entry.radius()) > 1f
                || Math.abs(local.getCircularOrbitPeriod() - entry.period()) > 0.5f;
        boolean installedOrbit = false;
        if (orbitGeometryDiffers) {
            // Rare branch (non-deterministic orbit like the fringe jump-point), so the sector-wide
            // lookup fallback is affordable here; the location map still catches the common case.
            SectorEntityToken focus = localById.get(entry.focusId());
            if (focus == null && entry.focusId() != null) {
                focus = CoopEntityIds.byId(sector, entry.focusId());
            }
            if (focus != null) {
                local.setCircularOrbit(focus, entry.angle(), entry.radius(), entry.period());
                installedOrbit = true;
            }
        }
        if (!installedOrbit) local.setCircularOrbitAngle(entry.angle());
        // Native Dire hints may place a new ghost at its focus after installing its orbit.
        // Keep the current Host result even while paused; future snapshots still advance its phase.
        if (entry.pose() != null) {
            CoopOrbitSync.Pose pose = entry.pose();
            local.setLocation(pose.x(), pose.y()); local.getVelocity().set(pose.vx(), pose.vy());
            local.setFacing(pose.facing());
        }
    }

    /**
     * Only navigationally meaningful orbiting bodies are angle-synced: named string-id entities
     * (planets/moons/stations/relays/gates), jump points, and planets. The asteroid swarm is excluded
     * — its hundreds of near-identical orbits collide on signature and would starve the jump-point
     * match (the symptom: every named body aligned but the fringe jump-point still drifting).
     */
    /**
     * The orbit-sync body set for a location: planets/moons, jump points, and stable-id custom
     * entities (stations, relays, buoys) — the landmarks players navigate by.
     *
     * <p>Enumerated by inclusion from the engine's typed lists, NOT via {@code getAllEntities()}.
     * The all-entities sweep was a measured defect (2026-08-17): with the host's fleet parked in an
     * asteroid belt, the engine's materialized asteroids and ring-band segments passed the old
     * per-entity filter and ballooned the 1 Hz snapshot from 13 entries to 358, none of which the
     * guest could match (per-instance ids, and cosmetic anyway). The typed lists exclude asteroid
     * and ring entities structurally, whatever classes or ids the engine gives them.
     */
    private List<SectorEntityToken> syncableOrbitBodies(LocationAPI location) {
        List<SectorEntityToken> bodies = new ArrayList<>();
        addSyncableOrbitBodies(bodies, location.getPlanets());
        addSyncableOrbitBodies(bodies, location.getJumpPoints());
        addSyncableOrbitBodies(bodies, location.getCustomEntities());
        return bodies;
    }

    private void addSyncableOrbitBodies(List<SectorEntityToken> out,
                                        List<? extends SectorEntityToken> candidates) {
        if (candidates == null) {
            return;
        }
        for (SectorEntityToken e : candidates) {
            if (e != null && isSyncableOrbit(e)) {
                out.add(e);
            }
        }
    }

    private boolean isSyncableOrbit(SectorEntityToken e) {
        return hasCircularOrbit(e)
                && (CoopOrbitSync.isStableId(CoopEntityIds.keyOf(e)) || e instanceof JumpPointAPI || e instanceof PlanetAPI);
    }

    /** The part of the orbit-sync filter that is about the orbit rather than about the body. */
    private static boolean hasCircularOrbit(SectorEntityToken e) {
        return !(e instanceof CampaignFleetAPI) && e.getOrbit() != null && e.getCircularOrbitRadius() > 0f;
    }

    /**
     * S4-F sweep body set: the orbiting jump points of a system and nothing else.
     *
     * <p>Narrower than {@link #syncableOrbitBodies} on purpose. The sweep visits every system in the
     * sector, so it has to stay a few entries per snapshot; and jump points are the only bodies the
     * sweep needs — planets/moons/stations are generated deterministically and already agree between
     * the engines down to the clock drift the player-location snapshots correct. Both the typed
     * {@code getJumpPoints()} list and the {@code jump_point}-tagged custom entities count, because
     * a modded or scripted jump point may only be the latter.
     */
    private static List<SectorEntityToken> jumpPointOrbitBodies(LocationAPI location) {
        List<SectorEntityToken> bodies = new ArrayList<>();
        addJumpPointOrbitBodies(bodies, location.getJumpPoints());
        addJumpPointOrbitBodies(bodies, location.getCustomEntities());
        return bodies;
    }

    /** Pure half of {@link #jumpPointOrbitBodies}: appends the orbiting jump points, no duplicates. */
    static void addJumpPointOrbitBodies(List<SectorEntityToken> out,
                                        List<? extends SectorEntityToken> candidates) {
        if (candidates == null) {
            return;
        }
        for (SectorEntityToken e : candidates) {
            if (isJumpPointOrbit(e) && !out.contains(e)) {
                out.add(e);
            }
        }
    }

    /** A jump point (typed or tagged) that actually orbits something. */
    static boolean isJumpPointOrbit(SectorEntityToken e) {
        return e != null && hasCircularOrbit(e)
                && (e instanceof JumpPointAPI || e.hasTag(Tags.JUMP_POINT));
    }

    /**
     * Diagnostics only: logs the orbit-sync body count with a per-class breakdown whenever the count
     * changes, so a future stream balloon names its culprit class directly in the log.
     */
    private void maybeDumpOrbitBreakdown(List<SectorEntityToken> bodies) {
        if (!CoopDebug.diagnosticsEnabled() || bodies.size() == lastOrbitBodyCount) {
            return;
        }
        lastOrbitBodyCount = bodies.size();
        Map<String, Integer> byClass = new LinkedHashMap<>();
        for (SectorEntityToken e : bodies) {
            byClass.merge(e.getClass().getSimpleName(), 1, Integer::sum);
        }
        CoopLog.info(CoopCampaignReplicator.class,
                "Coop orbit-sync bodies=" + bodies.size() + " byClass=" + byClass);
    }

    private void removeFromSignaturePool(Map<String, List<SectorEntityToken>> bySignature,
                                         SectorEntityToken e) {
        String focusId = CoopEntityIds.keyOf(e.getOrbitFocus());
        List<SectorEntityToken> list = bySignature.get(
                CoopOrbitSync.signature(focusId, e.getCircularOrbitRadius(), e.getCircularOrbitPeriod()));
        if (list != null) {
            list.remove(e);
        }
    }

    /**
     * The consume watcher's per-entity step: the tracking key for an entity worth watching, or null.
     *
     * <p><b>Which entities are tracked</b> (Phase 12d widening).
     *
     * <p>Was an allowlist of {@code Tags.SALVAGEABLE} only, which silently missed everything nobody
     * had thought to tag: verified in-game on 2026-08-09, {@code nav_buoy_makeshift} is tagged
     * {@code [nav_buoy, neutrino_high, objective, makeshift]} and {@code cargo_pods} is tagged
     * {@code [has_interaction_dialog, neutrino, salvage_music]} — neither carries {@code salvageable},
     * so disassembling a makeshift structure or emptying a pod reported nothing at all.
     *
     * <p>Now: anything salvage-tagged, anything coop-replicated, or any custom entity. Custom
     * entities cover pods and the makeshift structures without naming either. Planets, stars, and
     * jump points are not custom entities and so stay out; fleets are excluded outright because
     * Phase 9 owns them.
     *
     * <p><b>Which key.</b> Coop-replicated entities key on their coop-assigned id because the engine
     * mints its own per client and the two never match; everything else keys on the engine id, which
     * deterministic worldgen makes identical across clients.
     */
    private String consumeKeyIfTracked(SectorEntityToken entity) {
        if (entity == null) {
            return null;
        }
        // The one memory read the whole per-entity pass gets: getMemoryWithoutUpdate() lazily
        // allocates a save-persisted Memory for entities that lack one, so asking twice (once to
        // decide, once to key) doubled that cost across every entity in the location.
        MemoryAPI memory = entity.getMemoryWithoutUpdate();
        boolean coopReplicated = memory != null && memory.contains(CoopWorldEntitySpawn.COOP_ENTITY_TAG);
        if (!shouldTrackForConsume(
                entity instanceof CampaignFleetAPI,
                entity.hasTag(Tags.SALVAGEABLE),
                coopReplicated,
                entity instanceof CustomCampaignEntityAPI)) {
            return null;
        }
        if (coopReplicated) {
            Object coopId = memory.get(CoopWorldEntitySpawn.COOP_ENTITY_TAG);
            if (coopId != null && !String.valueOf(coopId).isBlank()) {
                return String.valueOf(coopId);
            }
        }
        return CoopEntityIds.keyOf(entity);
    }

    /**
     * #17: report each debris field at the local player's location whose {@code $salvageSeed} changed
     * since the last pass, with its density after the salvage. A field seen for the first time is
     * only recorded. Vanilla's salvage ({@code SalvageEntity}, through the Scavenge ability) lowers
     * the density and rerolls the seed together; the field's own decay changes only the density.
     */
    private void observeDebrisFields(LocationAPI location) {
        List<SectorEntityToken> fields = location.getEntitiesWithTag(Tags.DEBRIS_FIELD);
        if (fields == null) {
            return;
        }
        for (SectorEntityToken field : fields) {
            DebrisFieldTerrainPlugin plugin = debrisPlugin(field);
            if (plugin == null || plugin.getParams() == null) {
                continue;
            }
            MemoryAPI memory = field.getMemoryWithoutUpdate();
            Object seed = memory == null ? null : memory.get(MemFlags.SALVAGE_SEED);
            String key = coopIdOrEngineId(field);
            String seedText = String.valueOf(seed);
            String previous = debrisSeeds.put(key, seedText);
            if (previous != null && !previous.equals(seedText)) {
                String density = densityText(plugin.getParams().density);
                if (emitWorldDelta(CoopWorldDelta.Kind.DEBRIS_STATE, key, density)) {
                    CoopLog.info(CoopCampaignReplicator.class, "Coop reported DEBRIS_STATE entity="
                            + key + " density=" + density);
                }
            }
        }
    }

    /**
     * #16: report a cargo pod whose contents or stabilization changed on this game since this
     * watcher last saw it (or last applied the partner's state to it). A pod seen for the first time
     * is only recorded. While this player's dialog is open with the pod nothing is read, so a visit
     * reports once, after the loot screen is closed.
     */
    private void observePodState(SectorEntityToken entity, String key) {
        if (!(entity instanceof CustomCampaignEntityAPI)
                || !Entities.CARGO_PODS.equals(entity.getCustomEntityType()) || inDialogWith(entity)) {
            return;
        }
        String encoded = podStateOf(entity).encode();
        String previous = podStates.put(key, encoded);
        if (previous != null && !previous.equals(encoded)
                && emitWorldDelta(CoopWorldDelta.Kind.POD_STATE, key, encoded)) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop reported POD_STATE entity=" + key
                    + " stacks=" + CoopPodState.decode(encoded).contents().size());
        }
    }

    private CoopPodState podStateOf(SectorEntityToken pods) {
        boolean stabilized = false;
        int extraDays = 0;
        MemoryAPI memory = pods.getMemoryWithoutUpdate();
        if (memory != null) {
            stabilized = memory.getBoolean(POD_STABILIZED);
        }
        if (pods.getCustomPlugin() instanceof CargoPodsEntityPlugin plugin) {
            extraDays = Math.round(plugin.getExtraDays());
        }
        return new CoopPodState(contentsOf(pods), stabilized, extraDays);
    }

    /** Vanilla's pod-memory flag for a stabilized orbit ({@code CargoPods.stabilizeOrbit}). */
    static final String POD_STABILIZED = "$stabilized";

    /**
     * #16: make this game's copy of a pod hold what the partner's holds. The target has to be a cargo
     * pod that keys to the same id here (the {@link #findConsumeTarget} check), so a runtime engine
     * id naming something else on this game is never touched. Non-ship stacks are replaced; the
     * mothballed ships are rebuilt only when their variants differ, because a pod ship travels as a
     * variant id and a rebuild would make a damaged ship pristine.
     */
    private void applyPodStateToEngine(CoopWorldDelta delta) {
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            return;
        }
        SectorEntityToken pods = findEntityForDelta(sector, delta.entityId());
        if (!(pods instanceof CustomCampaignEntityAPI custom)
                || !Entities.CARGO_PODS.equals(pods.getCustomEntityType())
                || !delta.entityId().equals(consumeKeyIfTracked(pods))) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop POD_STATE ignored: no cargo pods "
                    + delta.entityId() + " on this engine");
            return;
        }
        if (inDialogWith(pods)) {
            // The open loot screen owns the cargo object; this player's own close reports next.
            CoopLog.info(CoopCampaignReplicator.class, "Coop POD_STATE deferred to this player's"
                    + " open dialog with " + delta.entityId());
            return;
        }
        CoopPodState wanted = CoopPodState.decode(delta.newStateJson());
        CargoAPI cargo = custom.getCargo();
        if (cargo != null) {
            for (CargoStackAPI stack : cargo.getStacksCopy()) {
                cargo.removeStack(stack);
            }
            Map<String, Integer> ships = wanted.ships();
            boolean rebuildShips = !ships.equals(new CoopPodState(contentsOf(pods), false, 0).ships());
            if (rebuildShips && cargo.getMothballedShips() != null) {
                cargo.getMothballedShips().clear();
            }
            for (Map.Entry<String, Integer> entry : wanted.contents().entrySet()) {
                if (ships.containsKey(entry.getKey()) && !rebuildShips) {
                    continue;
                }
                addSpawnContent(cargo, entry.getKey(), entry.getValue());
            }
        }
        MemoryAPI memory = pods.getMemoryWithoutUpdate();
        boolean stabilizedHere = memory != null && memory.getBoolean(POD_STABILIZED);
        if (memory != null && wanted.stabilized() != stabilizedHere) {
            if (wanted.stabilized()) {
                memory.set(POD_STABILIZED, true);
            } else {
                memory.unset(POD_STABILIZED);
            }
            if (pods.getCustomPlugin() instanceof CargoPodsEntityPlugin plugin) {
                // What vanilla's stabilize() and destabilize() do to the decay clock.
                plugin.setElapsed(0f);
                plugin.setExtraDays(wanted.extraDays());
            }
        }
        // What this game reads back now, not the payload: the two can differ in a stack this
        // engine could not rebuild, and recording the payload would make the next scan report
        // that difference as a fresh local change.
        podStates.put(delta.entityId(), podStateOf(pods).encode());
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied POD_STATE entity=" + delta.entityId()
                + " stacks=" + wanted.contents().size() + " stabilized=" + wanted.stabilized());
    }

    /**
     * #15: the consume keys of the cargo pods this mod replicated into hyperspace.
     *
     * <p>Only coop-tagged pods, keyed by their coop id. Two things rule out the system walk here:
     * hyperspace holds a large share of the sector's entities, and reading each one's memory
     * allocates a saved Memory for those without one; and anything else there keys on a runtime
     * engine id, which names something different (or nothing) on the partner's game. The floating
     * wrecks have their own host-owned sync ({@code CoopWreckWorld}), which leaves pods out.
     */
    private void collectHyperspaceConsumeKeys(LocationAPI hyperspace, Set<String> out) {
        List<CustomCampaignEntityAPI> customs = hyperspace.getCustomEntities();
        if (customs == null) {
            return;
        }
        for (CustomCampaignEntityAPI entity : customs) {
            String key = hyperspaceConsumeKey(entity);
            if (key != null) {
                out.add(key);
                observePodState(entity, key);
            }
        }
    }

    private static DebrisFieldTerrainPlugin debrisPlugin(SectorEntityToken entity) {
        return entity instanceof CampaignTerrainAPI terrain
                && terrain.getPlugin() instanceof DebrisFieldTerrainPlugin plugin ? plugin : null;
    }

    /** Locale-independent, three decimals: the wire form of a debris field's density. */
    static String densityText(float density) {
        return String.format(java.util.Locale.ROOT, "%.3f", Math.max(0f, density));
    }

    /**
     * #17: lower this game's copy of a salvaged debris field to the partner's density (min-wins, so
     * a field is never refilled) and mark it scavenged. The field's salvage special goes too, as
     * vanilla unsets it on every salvage so the same special is not found twice. The id has to name
     * a debris field that keys the same here, so a runtime id meaning something else is ignored.
     */
    private void applyDebrisStateToEngine(CoopWorldDelta delta) {
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            return;
        }
        SectorEntityToken field = findEntityForDelta(sector, delta.entityId());
        DebrisFieldTerrainPlugin plugin = debrisPlugin(field);
        if (plugin == null || plugin.getParams() == null
                || !delta.entityId().equals(coopIdOrEngineId(field))) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop DEBRIS_STATE ignored: no debris field "
                    + delta.entityId() + " on this engine");
            return;
        }
        float remote;
        try {
            remote = Float.parseFloat(delta.newStateJson().trim());
        } catch (NumberFormatException ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop DEBRIS_STATE with a bad density: "
                    + delta.newStateJson());
            return;
        }
        if (remote < plugin.getParams().density) {
            plugin.getParams().density = Math.max(0f, remote);
        }
        plugin.setScavenged(true);
        MemoryAPI memory = field.getMemoryWithoutUpdate();
        if (memory != null) {
            memory.unset(MemFlags.SALVAGE_SPECIAL_DATA);
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied DEBRIS_STATE entity="
                + delta.entityId() + " density=" + densityText(plugin.getParams().density));
    }

    /** The coop id of a replicated cargo pod in hyperspace, or null for anything else. */
    static String hyperspaceConsumeKey(SectorEntityToken entity) {
        if (entity == null || entity instanceof CampaignFleetAPI
                || !Entities.CARGO_PODS.equals(entity.getCustomEntityType())) {
            return null;
        }
        MemoryAPI memory = entity.getMemoryWithoutUpdate();
        Object coopId = memory == null ? null : memory.get(CoopWorldEntitySpawn.COOP_ENTITY_TAG);
        if (coopId == null || String.valueOf(coopId).isBlank()) {
            return null;
        }
        return String.valueOf(coopId);
    }

    /** Pure decision function (unit-tested) behind {@link #consumeKeyIfTracked}. */
    static boolean shouldTrackForConsume(boolean isFleet, boolean salvageTagged,
                                         boolean coopReplicated, boolean isCustomEntity) {
        if (isFleet) {
            return false; // Phase 9 owns fleet existence
        }
        return salvageTagged || coopReplicated || isCustomEntity;
    }

    /** Finds a replicated entity by coop id, falling back to the engine id for worldgen entities. */
    private SectorEntityToken findEntityForDelta(SectorAPI sector, String entityId) {
        SectorEntityToken byEngineId = CoopEntityIds.byId(sector, entityId);
        if (byEngineId != null) {
            return byEngineId;
        }
        for (LocationAPI location : sector.getAllLocations()) {
            if (location == null) {
                continue;
            }
            for (SectorEntityToken entity : location.getAllEntities()) {
                MemoryAPI memory = entity == null ? null : entity.getMemoryWithoutUpdate();
                if (memory != null
                        && entityId.equals(String.valueOf(memory.get(CoopWorldEntitySpawn.COOP_ENTITY_TAG)))) {
                    return entity;
                }
            }
        }
        return null;
    }

    /**
     * The local player left cargo pods behind (jettison, or cargo left in stable orbit). Replicate
     * them so the partner can actually pick them up — v1 has no direct trade UI, so pods are the
     * only way the two players can hand each other anything (Phase 12d).
     */
    @Override
    public void onPlayerLeftCargoPods(SectorEntityToken pods) {
        if (!isActive() || pods == null || replayGuard.isReplaying()) {
            return;
        }
        try {
            LocationAPI location = pods.getContainingLocation();
            if (location == null) {
                return;
            }
            String coopEntityId = session.localPlayerId() + ":" + pods.getId();
            pods.getMemoryWithoutUpdate().set(CoopWorldEntitySpawn.COOP_ENTITY_TAG, coopEntityId);

            CoopWorldEntitySpawn spawn = new CoopWorldEntitySpawn(
                    coopEntityId,
                    Entities.CARGO_PODS,
                    CoopLocations.keyOf(location),
                    pods.getLocation() == null ? 0f : pods.getLocation().x,
                    pods.getLocation() == null ? 0f : pods.getLocation().y,
                    pods.getVelocity() == null ? 0f : pods.getVelocity().x,
                    pods.getVelocity() == null ? 0f : pods.getVelocity().y,
                    contentsOf(pods));

            CoopWorldDelta delta = new CoopWorldDelta(coopEntityId, CoopWorldDelta.Kind.SPAWN, false,
                    spawn.encode(), session.localPlayerId());
            // Mark locally applied first so the host's echo rebroadcast is a no-op here.
            if (worldLedger.apply(delta)) {
                reportWorldDelta(delta);
                CoopLog.info(CoopCampaignReplicator.class, "Coop reported cargo pod spawn id="
                        + coopEntityId + " stacks=" + spawn.contents().size());
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to report cargo pods", ex);
        }
    }

    /**
     * Vanilla's own back-reference from a built objective to the stable location it replaced
     * ({@code Objectives.build} sets it to the removed entity, api_src
     * {@code rulecmd/salvage/Objectives.java:387}). There is no {@code MemFlags} constant for it.
     */
    private static final String ORIGINAL_STABLE_LOCATION = "$originalStableLocation";

    /**
     * Whether a newly-appeared entity is a player construction the peer needs materialized.
     *
     * <p>Two shapes, both of them halves of the same vanilla round trip. Building runs
     * {@code Objectives.build}: {@code addCustomEntity(null, null, comm_relay_makeshift|
     * nav_buoy_makeshift|sensor_array_makeshift, player)}, copy the stable location's orbit, remove
     * the stable location. Disassembling runs {@code Objectives.salvage}, which does the reverse and
     * puts a fresh {@code stable_location} back. Both create the entity with a null id, so the engine
     * mints one per client and the peer could never resolve it — hence a coop id and a SPAWN, exactly
     * as for cargo pods.
     *
     * <p>Already-coop-tagged entities are excluded, which is what stops the peer's applied copy from
     * being re-reported straight back at the originator.
     */
    private static boolean isReplicableConstruction(SectorEntityToken entity) {
        MemoryAPI memory = entity.getMemoryWithoutUpdate();
        if (memory != null && memory.contains(CoopWorldEntitySpawn.COOP_ENTITY_TAG)) {
            return false;
        }
        return isConstructionShape(entity.hasTag(Tags.OBJECTIVE), entity.hasTag(Tags.MAKESHIFT),
                entity.hasTag(Tags.STABLE_LOCATION));
    }

    /**
     * Pure decision function (unit-tested) behind {@link #isReplicableConstruction}.
     *
     * <p>{@code objective && makeshift} rather than {@code objective} alone: gen-time comm relays and
     * nav buoys carry {@code objective} too, and they exist identically on both clients already —
     * only the makeshift variants are player-built ({@code custom_entities.json} tags them
     * {@code [..., "objective", "makeshift"]}).
     */
    static boolean isConstructionShape(boolean objective, boolean makeshift, boolean stableLocation) {
        return (objective && makeshift) || stableLocation;
    }

    /**
     * Tag a local construction with a coop id and report it as a {@code SPAWN}.
     *
     * @return the assigned coop id, or {@code null} when nothing was reported.
     */
    private String reportLocalConstruction(SectorEntityToken built, LocationAPI location) {
        try {
            String coopEntityId = session.localPlayerId() + ":" + built.getId();
            MemoryAPI memory = built.getMemoryWithoutUpdate();
            if (memory == null) {
                return null;
            }
            memory.set(CoopWorldEntitySpawn.COOP_ENTITY_TAG, coopEntityId);

            SectorEntityToken focus = built.getOrbitFocus();
            CoopWorldEntitySpawn.Orbit orbit = focus == null || focus.getId() == null
                    ? CoopWorldEntitySpawn.Orbit.NONE
                    : new CoopWorldEntitySpawn.Orbit(CoopEntityIds.keyOf(focus), built.getCircularOrbitAngle(),
                            built.getCircularOrbitRadius(), built.getCircularOrbitPeriod());
            FactionAPI faction = built.getFaction();
            CoopWorldEntitySpawn spawn = new CoopWorldEntitySpawn(
                    coopEntityId,
                    built.getCustomEntityType(),
                    CoopLocations.keyOf(location),
                    built.getLocation() == null ? 0f : built.getLocation().x,
                    built.getLocation() == null ? 0f : built.getLocation().y,
                    0f, 0f,
                    Map.of(),
                    faction == null || faction.getId() == null ? "" : faction.getId(),
                    consumedStableLocationId(memory),
                    orbit);

            CoopWorldDelta delta = new CoopWorldDelta(coopEntityId, CoopWorldDelta.Kind.SPAWN, false,
                    spawn.encode(), session.localPlayerId());
            // Ledger first, so the host's echo rebroadcast is a no-op here (same as the pod path).
            if (worldLedger.apply(delta)) {
                reportWorldDelta(delta);
                CoopLog.info(CoopCampaignReplicator.class, "Coop reported construction id="
                        + coopEntityId + " type=" + spawn.entityType() + " faction="
                        + spawn.factionId() + " consumed=" + spawn.consumedEntityId());
            }
            return coopEntityId;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to report a local construction", ex);
            return null;
        }
    }

    /** The stable location vanilla removed to make room for this objective, keyed as a CONSUME would. */
    private String consumedStableLocationId(MemoryAPI memory) {
        Object original = memory.get(ORIGINAL_STABLE_LOCATION);
        if (original instanceof SectorEntityToken token) {
            String key = consumeKeyIfTracked(token);
            return key == null ? "" : key;
        }
        return "";
    }

    /**
     * Everything a pod holds, keyed {@code KIND:id}. Commodities alone would silently drop the
     * weapons, fighters, and ships players most want to hand each other — and a vanishing ship is a
     * far worse failure than a missing crate of supplies.
     */
    private Map<String, Integer> contentsOf(SectorEntityToken pods) {
        Map<String, Integer> out = new LinkedHashMap<>();
        CargoAPI cargo = pods instanceof CustomCampaignEntityAPI custom ? custom.getCargo() : null;
        if (cargo == null) {
            return out;
        }
        for (CargoStackAPI stack : cargo.getStacksCopy()) {
            StackRef ref = classify(stack);
            if (ref == null) {
                continue;
            }
            CoopWorldEntitySpawn.ItemKind kind = spawnKindOf(ref.kind());
            if (kind == null) {
                continue;
            }
            int size = Math.round(stack.getSize());
            if (size > 0) {
                out.merge(CoopWorldEntitySpawn.key(kind, ref.id()), size, Integer::sum);
            }
        }
        FleetDataAPI ships = cargo.getMothballedShips();
        if (ships != null) {
            for (FleetMemberAPI member : ships.getMembersListCopy()) {
                String variantId = shipVariantId(member);
                if (variantId != null) {
                    out.merge(CoopWorldEntitySpawn.key(
                            CoopWorldEntitySpawn.ItemKind.SHIP, variantId), 1, Integer::sum);
                }
            }
        }
        return out;
    }

    /**
     * The pod-content kind a cargo-stack kind maps to, or null when the stack cannot be pod content.
     *
     * <p>Deliberately no {@code default -> COMMODITY}. That default is what mangled a jettisoned AI
     * core: a SPECIAL stack fell through it and was re-materialized on the partner's client as a
     * commodity of the same id, i.e. as nothing at all. Unmapped kinds are now skipped, loudly-shaped
     * (an exhaustive switch, so a new ItemKind is a compile error here rather than a silent
     * mis-materialization).
     */
    private static CoopWorldEntitySpawn.ItemKind spawnKindOf(CoopMarketSync.ItemKind kind) {
        return switch (kind) {
            case COMMODITY -> CoopWorldEntitySpawn.ItemKind.COMMODITY;
            case WEAPON -> CoopWorldEntitySpawn.ItemKind.WEAPON;
            case FIGHTER -> CoopWorldEntitySpawn.ItemKind.FIGHTER;
            case SHIP -> CoopWorldEntitySpawn.ItemKind.SHIP;
            case SPECIAL -> CoopWorldEntitySpawn.ItemKind.SPECIAL;
            // People are not cargo and can never be in a pod.
            case OFFICER, MERC, ADMIN -> null;
        };
    }

    /** Materializes a replicated world entity on this client. */
    private void applySpawnToEngine(CoopWorldDelta delta) {
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            return;
        }
        CoopWorldEntitySpawn spawn = CoopWorldEntitySpawn.decode(delta.newStateJson());
        if (findEntityForDelta(sector, spawn.coopEntityId()) != null) {
            return; // already materialized (duplicate packet, or our own echo)
        }
        LocationAPI location = locationById(sector, spawn.locationId());
        if (location == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "Cannot spawn coop entity "
                    + spawn.coopEntityId() + ": unknown location " + spawn.locationId());
            return;
        }
        SectorEntityToken entity = location.addCustomEntity(null, null, spawn.entityType(),
                spawn.factionId().isBlank() ? Factions.NEUTRAL : spawn.factionId());
        entity.getLocation().set(spawn.x(), spawn.y());
        // Velocity rides the wire because Misc.addCargoPods draws it from Math.random().
        entity.getVelocity().set(spawn.velocityX(), spawn.velocityY());
        if (Entities.CARGO_PODS.equals(spawn.entityType())) {
            // Misc.addCargoPods' own post-creation tweaks. Deliberately not applied to a built
            // objective: a comm relay's sensor profile and discoverability come from its spec, and
            // pinning them to the pod values would make the peer's copy read wrong on the map.
            entity.setSensorProfile(1f);
            entity.setDiscoverable(null);
            entity.setDiscoveryXP(null);
        }
        applySpawnOrbit(sector, entity, spawn);
        entity.getMemoryWithoutUpdate().set(CoopWorldEntitySpawn.COOP_ENTITY_TAG, spawn.coopEntityId());
        removeConsumedStableLocation(sector, spawn);
        if (entity instanceof CustomCampaignEntityAPI custom && custom.getCargo() != null) {
            for (Map.Entry<String, Integer> entry : spawn.contents().entrySet()) {
                addSpawnContent(custom.getCargo(), entry.getKey(), entry.getValue());
            }
        }
        pinMirrorExpiry(entity);
        CoopLog.info(CoopCampaignReplicator.class, "Coop materialized entity " + spawn.coopEntityId()
                + " type=" + spawn.entityType() + " faction=" + spawn.factionId()
                + " in " + spawn.locationId());
    }

    /**
     * Put a replicated construction in the same orbit the originator's copy holds.
     *
     * <p>Vanilla copies the orbit object straight off the entity it replaces
     * ({@code built.setOrbit(entity.getOrbit().makeCopy())}); here the four circular-orbit numbers
     * ride the wire instead, so the apply does not depend on the replaced stable location still being
     * present. Its {@code CONSUME} is emitted by the same watcher pass and may land first.
     *
     * <p>The focus is a gen-time body (a planet or a star), so its engine id resolves on both
     * clients. If it does not, the entity keeps the fixed position that already rode along — wrong as
     * it drifts, but present and interactable, which is the better failure.
     */
    private void applySpawnOrbit(SectorAPI sector, SectorEntityToken entity,
                                 CoopWorldEntitySpawn spawn) {
        CoopWorldEntitySpawn.Orbit orbit = spawn.orbit();
        if (!orbit.isPresent()) {
            return;
        }
        SectorEntityToken focus = findEntityForDelta(sector, orbit.focusId());
        if (focus == null) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop spawn " + spawn.coopEntityId()
                    + " keeps its fixed position: unknown orbit focus " + orbit.focusId());
            return;
        }
        entity.setCircularOrbit(focus, orbit.angle(), orbit.radius(), orbit.period());
    }

    /**
     * Remove the stable location a construction consumed, if this client still has it.
     *
     * <p>Redundant with the {@code CONSUME} the originator's watcher emits for the same entity, and
     * that redundancy is the point: whichever of the two lands first does the removal and the other
     * finds nothing to do. The tag check keeps a stale or malformed id from deleting something else.
     */
    private void removeConsumedStableLocation(SectorAPI sector, CoopWorldEntitySpawn spawn) {
        if (spawn.consumedEntityId().isBlank()) {
            return;
        }
        SectorEntityToken consumed = findEntityForDelta(sector, spawn.consumedEntityId());
        if (consumed == null || consumed.getContainingLocation() == null) {
            return;
        }
        if (!consumed.hasTag(Tags.STABLE_LOCATION)) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop spawn " + spawn.coopEntityId()
                    + " names " + spawn.consumedEntityId() + " as its consumed stable location, but"
                    + " that entity is not one; leaving it alone");
            return;
        }
        consumed.getContainingLocation().removeEntity(consumed);
        CoopLog.info(CoopCampaignReplicator.class, "Coop removed stable location "
                + spawn.consumedEntityId() + " consumed by construction " + spawn.coopEntityId());
    }

    /**
     * Stop a mirrored copy from expiring on a timer of its own.
     *
     * <p>Decay is not a script the creator attaches and we can decline to copy: {@code cargo_pods}
     * declares {@code CargoPodsEntityPlugin} as its {@code pluginClass} in
     * {@code data/config/custom_entities.json}, so every {@code addCustomEntity(Entities.CARGO_PODS,
     * ...)} — including the one above — gets the decay plugin whether we want it or not, running its
     * own {@code elapsed} from zero. Worse, the plugin's {@code maxDays} only grows past its 1-day
     * default inside {@code updateBaseMaxDays()}, which it calls only while the entity is in the
     * <em>local</em> player's current location: the mirror of a pod dropped in a system the receiving
     * player is nowhere near therefore expires after a single day. Whichever copy expires first while
     * its own player is in that location is reported as a {@code CONSUME}, which then takes the
     * still-live original out from under the player who created it.
     *
     * <p>So the mirror never expires; decay stays owned by the creating client, which reports the
     * removal as a {@code CONSUME} and takes the pod out on both sides — which is what the old
     * comment here claimed was already happening.
     */
    void pinMirrorExpiry(SectorEntityToken entity) {
        try {
            if (entity != null && entity.getCustomPlugin() instanceof CargoPodsEntityPlugin pods) {
                pods.setNeverExpire(true);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class,
                    "Failed to pin the mirrored entity's expiry; it may decay on its own", ex);
        }
    }

    /** Adds one {@code KIND:id} content entry back into a materialized pod's cargo. */
    private void addSpawnContent(CargoAPI cargo, String key, int quantity) {
        int split = key.indexOf(':');
        if (split <= 0 || split == key.length() - 1) {
            CoopLog.warn(CoopCampaignReplicator.class, "Malformed spawn content key: " + key);
            return;
        }
        String id = key.substring(split + 1);
        CoopWorldEntitySpawn.ItemKind kind;
        try {
            kind = CoopWorldEntitySpawn.ItemKind.valueOf(key.substring(0, split));
        } catch (IllegalArgumentException ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Unknown spawn content kind in key: " + key);
            return;
        }
        try {
            switch (kind) {
                case COMMODITY -> cargo.addCommodity(id, quantity);
                case WEAPON -> cargo.addWeapons(id, quantity);
                case FIGHTER -> cargo.addFighters(id, quantity);
                case SPECIAL -> addSpecial(cargo, id, quantity);
                // Pod ships still key by variant id, so they still arrive pristine (see
                // CoopWorldEntitySpawn.ItemKind.SHIP).
                case SHIP -> addMothballedShipsByVariant(cargo, id, quantity);
            }
        } catch (RuntimeException | LinkageError ex) {
            // A variant or spec this client cannot resolve: skip that stack rather than lose the pod.
            CoopLog.warn(CoopCampaignReplicator.class, "Could not restore pod content " + key, ex);
        }
    }

    private LocationAPI locationById(SectorAPI sector, String locationId) {
        if (locationId == null || locationId.isBlank()) {
            return null;
        }
        for (LocationAPI location : sector.getAllLocations()) {
            if (location != null && locationId.equals(CoopLocations.keyOf(location))) {
                return location;
            }
        }
        LocationAPI hyperspace = sector.getHyperspace();
        return hyperspace != null && locationId.equals(CoopLocations.keyOf(hyperspace)) ? hyperspace : null;
    }

    /** Test seam: replaces the {@code COLONY_MGMT} engine write, so a test can make it fail. */
    void setColonyMgmtApplyForTest(Predicate<CoopColonyManagement.State> apply) {
        colonyMgmtApply = Objects.requireNonNull(apply, "apply");
    }

    /** Test seam: the guest hire baseline a snapshot would have installed. */
    void setHireBaselineForTest(String marketId, Map<String, CoopMarketSync.ItemKind> baseline) {
        appliedHireables.put(marketId, new LinkedHashMap<>(baseline));
    }

    /** Test seam: the current guest hire baseline for a market, or null. */
    Map<String, CoopMarketSync.ItemKind> hireBaselineForTest(String marketId) {
        return appliedHireables.get(marketId);
    }

    /** Test seam: in play this is reached from the salvage watcher's per-frame removal diff. */
    void reportLocalSalvageConsumeForTest(String entityId) {
        reportLocalSalvageConsume(entityId);
    }

    private void reportLocalSalvageConsume(String entityId) {
        CoopWorldDelta delta = new CoopWorldDelta(entityId, CoopWorldDelta.Kind.CONSUME, true, "",
                session.localPlayerId());
        // Mark applied locally so we never re-report it and the host's rebroadcast echo is a no-op.
        if (worldLedger.apply(delta)) {
            reportWorldDelta(delta);
            // Phase 21 red-team item 11. handleWorldDelta tallies the salvage that arrives over the
            // wire, which is the *other* client's. This is the local one, and behind the same ledger:
            // apply() returns true once per entity, so the echo that comes back cannot double-count.
            tally(StatsSink::onSalvageConsumed);
            CoopLog.info(CoopCampaignReplicator.class, "Coop salvage CONSUME reported entity=" + entityId);
        }
    }

    // ---- World-affecting abilities ------------------------------------------------------------

    @Override
    public void onPlayerActivatedAbility(AbilityPlugin ability, Object param) {
        if (!isActive() || ability == null) {
            return;
        }
        // Entry guard, matching every other capture path: never re-capture while applying a host
        // packet. Latent today (no replay path fires abilities) but the odd one out without it.
        if (replayGuard.isReplaying()) {
            return;
        }
        String abilityId = ability.getId();
        if (!CoopAbilityArbiter.isWorldAffecting(abilityId)) {
            return; // purely-local ability; not arbitrated
        }
        // Guest reports its world-affecting ability up to the host; the host applies/broadcasts.
        if (isGuest() && !replayGuard.isReplaying()) {
            send(CoopMessages.abilityActivate(session.sessionId(), service.nextSeq(), now(),
                    abilityId, session.localPlayerId(), ""));
            CoopLog.info(CoopCampaignReplicator.class, "Coop ABILITY_ACTIVATE (world) abilityId=" + abilityId);
        }
    }

    private void hostHandleAbilityActivate(CoopMessages.Message message) {
        if (!isHost() || !isActive()) {
            return;
        }
        CoopMessages.Payload payload = CoopMessages.payload(message);
        String abilityId = payload.requiredString("abilityId");
        String playerId = payload.requiredString("playerId");
        // The host applies the world-affecting effect against its authoritative NPC fleets/world by
        // running the vanilla ability plugin on the guest's mirror fleet (Phase 12c A1). NPC fleet
        // state changes propagate back to the guest via the Phase 9 NPC_FLEET_SET rebroadcast, and
        // the interdiction standing hit rides the existing REP_DELTA capture.
        CoopAbilityEffectApplier.Decision decision = CoopAbilityEffectApplier.apply(abilityId, playerId);
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied ABILITY_ACTIVATE abilityId=" + abilityId
                + " playerId=" + playerId + " decision=" + decision);
    }

    // ---- Engine helpers (defensive) -----------------------------------------------------------

    // Captures one submarket's stock as the Trade (or Storage) screen shows it: commodities,
    // weapons, fighters and specials (cargo stacks) plus ships (one listing per mothballed hull,
    // carrying its full CoopShipDetail). The hireable officer/merc/admin pool lives on the market
    // rather than in a submarket, so captureHireablePool rides the open-market snapshot only.
    // Which submarkets may be named here is submarketCargo's allowlist.
    private List<CoopMarketSync.StockItem> captureSubmarketStock(MarketAPI market, String specId) {
        List<CoopMarketSync.StockItem> items = new ArrayList<>();
        CargoAPI cargo = submarketCargo(market, specId);
        if (cargo == null) {
            return items;
        }
        for (CargoStackAPI stack : cargo.getStacksCopy()) {
            StackRef ref = classify(stack);
            if (ref == null) {
                continue;
            }
            int qty = Math.max(0, Math.round(stack.getSize()));
            if (qty > 0) {
                items.add(new CoopMarketSync.StockItem(ref.kind(), ref.id(), qty, 0f));
            }
        }
        FleetDataAPI ships = cargo.getMothballedShips();
        if (ships != null) {
            boolean isStorage = Submarkets.SUBMARKET_STORAGE.equals(specId);
            // One listing per member, keyed by the member id rather than the variant id: two hulls of
            // the same variant are not interchangeable once one of them has three D-mods and 40% CR,
            // and a per-variant count could not tell the guest which is which. The id on the wire is
            // origin-namespaced (see CoopMemberIds and the section banner above).
            for (FleetMemberAPI member : ships.getMembersListCopy()) {
                CoopShipDetail detail = stampWireMemberId(captureShipDetail(member));
                if (detail == null && isStorage) {
                    // Phase 32 (P2-9 / ship-detail P0-1): a locker listing is never dropped
                    // silently. captureShipDetail returns null on any throw anywhere in the capture
                    // -- a modded module variant, an accessor that raises -- and the failure is
                    // deterministic, so it recurs on every snapshot. Omitting the line publishes a
                    // locker that does not contain the partner's ship. A degraded line (identity,
                    // hull, CR, damage; no refit) at least keeps the hull in the shared locker and
                    // says out loud what was lost.
                    detail = degradedStoredHullDetail(member);
                }
                if (detail != null) {
                    items.add(new CoopMarketSync.StockItem(CoopMarketSync.ItemKind.SHIP,
                            detail.memberId(), 1, 0f, detail.encode()));
                }
            }
        }
        return items;
    }

    /**
     * The fallback storage listing for a hull whose full capture threw: member identity, ship name,
     * base variant / hull spec, base CR and hull fraction, and nothing else.
     *
     * <p>The rebuild on the far side then produces a pristine hull rather than the battered one --
     * a real loss of D-mods and refit -- but the ship is still in the locker, which is the property
     * a locker has to keep. Returns null (with a WARN) only when even this much cannot be read, and
     * that is the one case where the listing is dropped.
     */
    private CoopShipDetail degradedStoredHullDetail(FleetMemberAPI member) {
        String memberId = memberIdOf(member);
        try {
            String wireId = CoopMemberIds.wireId(session.localPlayerId(), memberId);
            if (wireId.isEmpty()) {
                throw new IllegalStateException("mothballed member has no id");
            }
            String hullSpecId = "";
            String variantId = "";
            ShipVariantAPI variant = member.getVariant();
            if (variant != null) {
                variantId = orBlank(variant.getHullVariantId());
                hullSpecId = variant.getHullSpec() == null ? "" : orBlank(variant.getHullSpec().getHullId());
            }
            // baseVariantId is required text; a hull id is a usable stand-in because createBaseMember
            // falls through to the empty-variant-off-the-hull-spec branch when it names no variant.
            String baseVariantId = variantId.isBlank() ? hullSpecId : variantId;
            if (baseVariantId.isBlank()) {
                throw new IllegalStateException("neither a variant id nor a hull id is readable");
            }
            float baseCR = member.getRepairTracker() == null ? 0f : member.getRepairTracker().getBaseCR();
            float hullFraction = member.getStatus() == null ? 1f : member.getStatus().getHullFraction();
            CoopLog.warn(CoopCampaignReplicator.class, "Coop stored hull member=" + wireId
                    + " could not be captured in full; shipping a degraded listing (" + baseVariantId
                    + ", no refit/D-mods/weapons) so the locker still holds it");
            return new CoopShipDetail(wireId, orBlank(member.getShipName()), baseVariantId, hullSpecId,
                    baseCR, 0, 0, List.of(), List.of(), List.of(), List.of(), List.of(),
                    Map.of(), Map.of(), List.of(), hullFraction, "", Map.of());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop stored hull member="
                    + (memberId.isEmpty() ? "?" : memberId) + " cannot be described at all;"
                    + " it stays on this engine and the partner will not see it", ex);
            return null;
        }
    }

    private static String orBlank(String value) {
        return value == null ? "" : value;
    }

    /**
     * Everything about one listed hull that its variant id does not carry: the D-mod hull swap, perma
     * mods (which is what D-mods are), s-mods, the refit, suppressed mods, weapons, wings, vents/caps
     * and base CR. See {@link CoopShipDetail} for why each of those is separately load-bearing.
     *
     * <p>Phase 32 adds the four things a shared storage locker needs and a shop did not: the owner's
     * weapon groups, the current hull fraction, a renamed variant's display name, and the module
     * variants of a modular hull (by recursion — the Phase 12c gap). Officers are not captured:
     * vanilla keeps the officer with the player when a ship is stored.
     */
    static CoopShipDetail captureShipDetail(FleetMemberAPI member) {
        if (member == null || member.getVariant() == null) {
            return null;
        }
        try {
            String memberId = member.getId();
            if (memberId == null || memberId.isBlank()) {
                CoopLog.warn(CoopCampaignReplicator.class,
                        "Coop ship listing skipped: mothballed member has no id");
                return null;
            }
            float baseCR = member.getRepairTracker() == null ? 0f : member.getRepairTracker().getBaseCR();
            // Status 0 is the ship's own hull; the module slots follow it in getModuleSlots() order,
            // which is what lets captureModules read each module's damage off the same status object
            // (see applyModuleHullFractions for the engine callers that pin that mapping down).
            float hullFraction = member.getStatus() == null ? 1f : member.getStatus().getHullFraction();
            return captureVariantDetail(member.getVariant(), memberId, member.getShipName(),
                    baseCR, hullFraction, 0, member.getStatus());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to capture ship detail for member "
                    + (member.getId() == null ? "?" : member.getId()), ex);
            return null;
        }
    }

    /**
     * Issue #114: {@link #captureShipDetail} for a ship in the player's own live fleet, encoded, for
     * the guest snapshot the host keeps. {@code ""} when the member cannot be read. Never throws.
     */
    public static String encodeLiveShipDetail(FleetMemberAPI member) {
        try {
            CoopShipDetail detail = captureShipDetail(member);
            return detail == null ? "" : detail.encode();
        } catch (RuntimeException | LinkageError ex) {
            return "";
        }
    }

    /**
     * Issue #114: rebuilds one ship of a restored guest fleet from {@link #encodeLiveShipDetail},
     * through the same {@link #createBaseMember} and {@link #applyShipDetail} the storage locker uses,
     * then undoes the one thing that rebuild does for a locker and must not do for a live fleet: it
     * leaves the ship mothballed. Returns null when even the hull cannot be resolved; throws when the
     * detail is malformed or the refit cannot be applied, so the caller can name the ship.
     */
    public static FleetMemberAPI rebuildLiveShip(String encodedDetail) {
        CoopShipDetail detail = CoopShipDetail.decode(encodedDetail);
        FleetMemberAPI member = createBaseMember(detail);
        if (member == null) {
            return null;
        }
        applyShipDetail(member, detail);
        if (member.getRepairTracker() != null) {
            member.getRepairTracker().setMothballed(false);
            member.getRepairTracker().setCR(detail.baseCR());
        }
        return member;
    }

    /** Captures a derelict's variant before recovery has created a fleet member. */
    static CoopShipDetail captureWreckVariant(ShipVariantAPI variant) {
        return captureVariantDetail(Objects.requireNonNull(variant, "variant"),
                "", "", 0f, 1f, 0, null);
    }

    /** Rebuilds a derelict's private variant without creating or registering a fleet member. */
    static ShipVariantAPI rebuildWreckVariant(CoopShipDetail detail) {
        Objects.requireNonNull(detail, "detail");
        ShipVariantAPI stock = stockVariantOrNull(detail.baseVariantId());
        ShipVariantAPI variant;
        if (stock != null) {
            variant = stock.clone();
        } else {
            ShipHullSpecAPI hull = hullSpecOrNull(detail.hullSpecId());
            if (hull == null) {
                throw new IllegalArgumentException("Unknown wreck hull " + detail.hullSpecId()
                        + " and variant " + detail.baseVariantId());
            }
            variant = Global.getSettings().createEmptyVariant(detail.baseVariantId(), hull);
        }
        variant.setSource(VariantSource.REFIT);
        variant.setOriginalVariant(null);
        applyVariantDetail(variant, detail);
        return variant;
    }

    /**
     * The variant half of the capture, which a module re-enters with {@code depth + 1}.
     *
     * <p>A module is a variant with no fleet member behind it, so it carries no member id, no ship
     * name and no base CR of its own; those are the caller's to supply and are empty/zero for a
     * module. Its hull fraction does exist, on the parent member's indexed statuses, which is why
     * {@code status} rides down one level. Recursion stops at
     * {@link CoopShipDetail#MAX_MODULE_NESTING} so a mod that manages to make a module cycle costs a
     * warning rather than the whole snapshot.
     *
     * @param status the member's status when {@code variant} is the member's own variant, null for a
     *               module — only the top level has indexed statuses to read module damage from, so a
     *               module of a module is captured undamaged (accepted limitation; vanilla nests one
     *               level).
     */
    private static CoopShipDetail captureVariantDetail(ShipVariantAPI variant, String memberId,
                                                       String shipName, float baseCR,
                                                       float hullFraction, int depth,
                                                       FleetMemberStatusAPI status) {
        List<String> permaMods = new ArrayList<>(orEmpty(variant.getPermaMods()));
        List<String> sMods = new ArrayList<>(orEmpty(variant.getSMods()));
        List<String> refitMods = new ArrayList<>();
        for (String modId : orEmpty(variant.getNonBuiltInHullmods())) {
            if (!permaMods.contains(modId)) {
                refitMods.add(modId);
            }
        }
        Map<String, String> weapons = new LinkedHashMap<>();
        for (String slotId : orEmptyList(variant.getNonBuiltInWeaponSlots())) {
            String weaponId = variant.getWeaponId(slotId);
            if (weaponId != null) {
                weapons.put(slotId, weaponId);
            }
        }
        Map<String, String> wings = new LinkedHashMap<>();
        List<String> builtInWings = variant.getHullSpec() == null
                ? List.of() : orEmptyList(variant.getHullSpec().getBuiltInWings());
        List<String> allWings = orEmptyList(variant.getWings());
        for (int i = 0; i < allWings.size(); i++) {
            String wingId = allWings.get(i);
            if (wingId == null || wingId.isBlank()) {
                continue;
            }
            if (i < builtInWings.size() && wingId.equals(builtInWings.get(i))) {
                continue; // built-in bay: the hull spec puts it back on its own
            }
            wings.put(Integer.toString(i), wingId);
        }
        List<CoopShipDetail.WeaponGroup> weaponGroups = captureWeaponGroups(variant);
        Map<String, CoopShipDetail> modules = captureModules(variant, memberId, depth, status);
        return new CoopShipDetail(memberId,
                shipName,
                variant.getHullVariantId(),
                variant.getHullSpec() == null ? "" : variant.getHullSpec().getHullId(),
                baseCR,
                variant.getNumFluxVents(),
                variant.getNumFluxCapacitors(),
                permaMods,
                sMods,
                new ArrayList<>(orEmpty(variant.getSModdedBuiltIns())),
                refitMods,
                new ArrayList<>(orEmpty(variant.getSuppressedMods())),
                weapons,
                wings,
                weaponGroups,
                hullFraction,
                variant.getDisplayName() == null ? "" : variant.getDisplayName(),
                modules);
    }

    /**
     * The owner's firing groups. Vanilla autogenerates groups for a variant that has none, so a
     * listing that arrives without any is not wrong — but a player who split a Conquest's broadsides
     * into four alternating groups and then stored it would get them silently re-merged.
     */
    private static List<CoopShipDetail.WeaponGroup> captureWeaponGroups(ShipVariantAPI variant) {
        List<CoopShipDetail.WeaponGroup> groups = new ArrayList<>();
        List<WeaponGroupSpec> specs = variant.getWeaponGroups();
        if (specs == null) {
            return groups;
        }
        for (WeaponGroupSpec spec : specs) {
            if (spec == null) {
                continue;
            }
            // WeaponGroupType has exactly two constants, so a boolean is a total mapping and the
            // record stays free of game API types.
            groups.add(new CoopShipDetail.WeaponGroup(
                    new ArrayList<>(orEmptyList(spec.getSlots())),
                    spec.getType() == WeaponGroupType.ALTERNATING,
                    spec.isAutofireOnByDefault()));
        }
        return groups;
    }

    /**
     * Each module slot's variant as a nested detail; empty for the overwhelmingly common hull.
     *
     * <p>Each module's hull damage comes off {@code status.getHullFraction(slotIndex + 1)}: the
     * member's status list is the ship's own hull followed by the module slots in
     * {@code getModuleSlots()} order (see {@link #applyModuleHullFractions} for the engine callers
     * that establish it). The index is the slot's position in the full list, not a running counter,
     * so a blank slot id or a slot with no variant does not shift the ones after it. A module with no
     * status of its own — {@code status} is null below the top level, or the engine reports fewer
     * statuses than slots — is captured undamaged, which is the pre-Phase-32 behaviour.
     */
    private static Map<String, CoopShipDetail> captureModules(ShipVariantAPI variant, String memberId,
                                                              int depth, FleetMemberStatusAPI status) {
        Map<String, CoopShipDetail> modules = new LinkedHashMap<>();
        List<String> slots = orEmptyList(variant.getModuleSlots());
        if (slots.isEmpty()) {
            return modules;
        }
        if (depth >= CoopShipDetail.MAX_MODULE_NESTING) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop ship listing member=" + memberId
                    + " nests modules deeper than " + CoopShipDetail.MAX_MODULE_NESTING
                    + " levels; the rest are captured as their base variants");
            return modules;
        }
        int statuses = status == null ? 0 : status.getNumStatuses();
        for (int i = 0; i < slots.size(); i++) {
            String slotId = slots.get(i);
            if (slotId == null || slotId.isBlank()) {
                continue;
            }
            ShipVariantAPI moduleVariant = variant.getModuleVariant(slotId);
            if (moduleVariant == null) {
                continue;
            }
            float moduleHull = i + 1 < statuses ? status.getHullFraction(i + 1) : 1f;
            modules.put(slotId, captureVariantDetail(moduleVariant, "", "", 0f, moduleHull,
                    depth + 1, null));
        }
        return modules;
    }

    private static Collection<String> orEmpty(Collection<String> values) {
        return values == null ? List.of() : values;
    }

    private static List<String> orEmptyList(List<String> values) {
        return values == null ? List.of() : values;
    }

    // ---- Hireable officers / mercenaries / administrators (Phase 12c gap 2d) --------------------
    //
    // The pool is rolled per client by the sector's OfficerManagerEvent off Misc.random and
    // Math.random(), so host and guest saw different captains standing at the same bar. The host's
    // pool rides the MARKET_SNAPSHOT alongside the stock (one StockItem per person) and the guest
    // strips its own and rebuilds the host's.
    //
    // There is no vanilla hire event, so a guest hire is detected by diffing the market's hireable set
    // on close against the set the last snapshot applied; a person that vanished was hired.

    /**
     * The people at a market that are actually for hire.
     *
     * <p>The engine's own {@code available} / {@code availableAdmins} lists are protected, so the pool
     * is enumerated the way vanilla's dialog does: comm-directory PERSON entries carrying the
     * {@code $ome_hireable} memory flag.
     */
    private List<PersonAPI> hireablePeople(MarketAPI market) {
        List<PersonAPI> out = new ArrayList<>();
        if (market == null) {
            return out;
        }
        try {
            CommDirectoryAPI directory = market.getCommDirectory();
            if (directory == null || directory.getEntriesCopy() == null) {
                return out;
            }
            for (CommDirectoryEntryAPI entry : directory.getEntriesCopy()) {
                if (entry == null || entry.getType() != CommDirectoryEntryAPI.EntryType.PERSON) {
                    continue;
                }
                if (!(entry.getEntryData() instanceof PersonAPI person)) {
                    continue;
                }
                MemoryAPI memory = person.getMemoryWithoutUpdate();
                if (memory != null && memory.is(OME_HIREABLE, true)) {
                    out.add(person);
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to enumerate hireable people at market "
                    + market.getId(), ex);
        }
        return out;
    }

    private static final String OME_HIREABLE = "$ome_hireable";
    private static final String OME_IS_ADMIN = "$ome_isAdmin";
    private static final String OME_ADMIN_TIER = "$ome_adminTier";

    /** Host: one StockItem per hireable person at the market. */
    private List<CoopMarketSync.StockItem> captureHireablePool(MarketAPI market) {
        List<CoopMarketSync.StockItem> items = new ArrayList<>();
        OfficerManagerEvent manager = officerManager();
        if (manager == null) {
            // The core sector-gen script always installs one, so this means something removed it. Say
            // so: the snapshot that follows claims "no hireables anywhere" and the guest will strip its
            // own pool to match it.
            CoopLog.warn(CoopCampaignReplicator.class, "No OfficerManagerEvent on the host sector;"
                    + " every market snapshot will report an empty hireable pool");
            return items;
        }
        for (PersonAPI person : hireablePeople(market)) {
            CoopPersonDetail detail = capturePersonDetail(manager, person);
            if (detail != null) {
                items.add(new CoopMarketSync.StockItem(detail.stockKind(), detail.personId(),
                        1, 0f, detail.encode()));
            }
        }
        return items;
    }

    private CoopPersonDetail capturePersonDetail(OfficerManagerEvent manager, PersonAPI person) {
        try {
            String personId = person.getId();
            if (personId == null || personId.isBlank()) {
                return null;
            }
            // hiringBonus/salary come from the engine's AvailableOfficer, never from the
            // $ome_hiringBonus / $ome_salary memory keys: those are pre-formatted display strings
            // (Misc.getWithDGS) and parsing them back would be separator-dependent.
            OfficerManagerEvent.AvailableOfficer entry = manager.getOfficer(personId);
            CoopPersonDetail.Role role;
            if (entry != null) {
                role = Misc.isMercenary(person) ? CoopPersonDetail.Role.MERC : CoopPersonDetail.Role.OFFICER;
            } else {
                entry = manager.getAdmin(personId);
                if (entry == null) {
                    CoopLog.debug(CoopCampaignReplicator.class, "Hireable person " + personId
                            + " has no OfficerManagerEvent entry; not replicated");
                    return null;
                }
                role = CoopPersonDetail.Role.ADMIN;
            }
            FullName name = person.getName();
            MemoryAPI memory = person.getMemoryWithoutUpdate();
            int adminTier = 0;
            if (role == CoopPersonDetail.Role.ADMIN && memory != null && memory.contains(OME_ADMIN_TIER)) {
                adminTier = memory.getInt(OME_ADMIN_TIER);
            }
            Map<String, Float> skills = new LinkedHashMap<>();
            if (person.getStats() != null && person.getStats().getSkillsCopy() != null) {
                for (MutableCharacterStatsAPI.SkillLevelAPI skill : person.getStats().getSkillsCopy()) {
                    if (skill != null && skill.getSkill() != null && skill.getSkill().getId() != null) {
                        skills.put(skill.getSkill().getId(), skill.getLevel());
                    }
                }
            }
            return new CoopPersonDetail(personId,
                    name == null ? "" : name.getFirst(),
                    name == null ? "" : name.getLast(),
                    person.getGender() == null ? FullName.Gender.ANY.name() : person.getGender().name(),
                    person.getPortraitSprite(),
                    person.getPersonalityAPI() == null ? "" : person.getPersonalityAPI().getId(),
                    person.getRankId(),
                    person.getPostId(),
                    person.getFaction() == null ? "" : person.getFaction().getId(),
                    person.getStats() == null ? 0 : person.getStats().getLevel(),
                    person.getStats() == null ? 0L : person.getStats().getXP(),
                    role,
                    entry.hiringBonus,
                    entry.salary,
                    adminTier,
                    // The lifetime rides along or the guest's own OfficerManagerEvent deletes the
                    // rebuilt person within its 1-3 day prune tick (see DEFAULT_LIFETIME_DAYS).
                    entry.timeRemaining,
                    skills);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to capture hireable person detail", ex);
            return null;
        }
    }

    /**
     * Guest: replace the market's hireable pool with the host's.
     *
     * <p>Strip-then-add through {@code OfficerManagerEvent} rather than the comm directory directly:
     * {@code addAvailable} is what sets {@code $ome_eventRef} to <em>this client's own</em> manager
     * script, and the hiring dialog reads that reference to complete the hire. Hand-placing a person
     * into the comm directory produces a captain who can be talked to and never hired.
     */
    private void applyHireablePool(MarketAPI market, List<CoopMarketSync.StockItem> items) {
        if (market == null) {
            return;
        }
        OfficerManagerEvent manager = officerManager();
        if (manager == null) {
            CoopLog.warn(CoopCampaignReplicator.class,
                    "No OfficerManagerEvent on this sector; hireable pool not replicated");
            return;
        }
        Map<String, CoopMarketSync.ItemKind> applied = new LinkedHashMap<>();
        try {
            for (PersonAPI person : hireablePeople(market)) {
                OfficerManagerEvent.AvailableOfficer entry = manager.getOfficer(person.getId());
                if (entry == null) {
                    entry = manager.getAdmin(person.getId());
                }
                if (entry != null) {
                    manager.removeAvailable(entry);
                }
            }
            for (CoopMarketSync.StockItem item : items) {
                if (CoopPersonDetail.roleOf(item.kind()) == null || item.detail().isEmpty()) {
                    continue;
                }
                CoopPersonDetail detail = CoopPersonDetail.decode(item.detail());
                PersonAPI person = buildPerson(detail);
                if (person == null) {
                    continue;
                }
                OfficerManagerEvent.AvailableOfficer entry = new OfficerManagerEvent.AvailableOfficer(
                        person, market.getId(), detail.hiringBonus(), detail.salary());
                // Without this the field stays at its 0f default and the local manager's own prune
                // tick deletes the person 1-3 campaign days later — comm-directory entry, hireable
                // flag and all. See CoopPersonDetail.DEFAULT_LIFETIME_DAYS.
                entry.timeRemaining = detail.timeRemainingDays() > 0f
                        ? detail.timeRemainingDays()
                        : CoopPersonDetail.DEFAULT_LIFETIME_DAYS;
                if (detail.role() == CoopPersonDetail.Role.ADMIN) {
                    manager.addAvailableAdmin(entry);
                } else {
                    manager.addAvailable(entry);
                }
                applied.put(detail.personId(), item.kind());
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply hireable pool for market "
                    + market.getId(), ex);
        }
        appliedHireables.put(market.getId(), applied);
        CoopLog.info(CoopCampaignReplicator.class, "Coop applied hireable pool market=" + market.getId()
                + " people=" + applied.size());
    }

    static PersonAPI buildPerson(CoopPersonDetail detail) {
        try {
            PersonAPI person = Global.getFactory().createPerson();
            person.setId(detail.personId());
            person.setName(new FullName(detail.first(), detail.last(), genderOf(detail.gender())));
            if (!detail.factionId().isEmpty()) {
                person.setFaction(detail.factionId());
            }
            if (!detail.portraitSprite().isEmpty()) {
                person.setPortraitSprite(detail.portraitSprite());
            }
            if (!detail.rankId().isEmpty()) {
                person.setRankId(detail.rankId());
            }
            if (!detail.postId().isEmpty()) {
                person.setPostId(detail.postId());
            }
            if (!detail.personalityId().isEmpty()) {
                person.setPersonality(detail.personalityId());
            }
            MutableCharacterStatsAPI stats = person.getStats();
            if (stats != null) {
                // Vanilla's own build order (OfficerManagerEvent.createAdmin): batch the skill writes
                // behind skipRefresh, then refresh once. Refreshing per skill is both slow and,
                // mid-build, wrong.
                stats.setSkipRefresh(true);
                stats.setLevel(detail.level());
                stats.setXP(detail.xp());
                for (Map.Entry<String, Float> skill : detail.skills().entrySet()) {
                    stats.setSkillLevel(skill.getKey(), skill.getValue());
                }
                stats.setSkipRefresh(false);
                stats.refreshCharacterStatsEffects();
            }
            if (detail.role() == CoopPersonDetail.Role.MERC) {
                Misc.setMercenary(person, true);
            }
            if (detail.role() == CoopPersonDetail.Role.ADMIN && person.getMemoryWithoutUpdate() != null) {
                person.getMemoryWithoutUpdate().set(OME_IS_ADMIN, true);
                person.getMemoryWithoutUpdate().set(OME_ADMIN_TIER, detail.adminTier());
            }
            return person;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to rebuild hireable person "
                    + detail.personId(), ex);
            return null;
        }
    }

    private static FullName.Gender genderOf(String name) {
        try {
            return FullName.Gender.valueOf(name);
        } catch (IllegalArgumentException ex) {
            return FullName.Gender.ANY;
        }
    }

    /**
     * Guest: a person that was in the last applied pool and is no longer hireable was hired locally.
     * There is no vanilla hire event, so this close-time diff is the claim.
     *
     * <p>No credit deduction rides with it: credits are per-player and the acting client's own engine
     * already charged the hiring bonus. All the host needs is the availability removal.
     */
    private void reportHiresOnClose(MarketAPI market) {
        Map<String, CoopMarketSync.ItemKind> applied = appliedHireables.get(market.getId());
        if (applied == null || applied.isEmpty()) {
            return;
        }
        Set<String> stillHireable = new HashSet<>();
        for (PersonAPI person : hireablePeople(market)) {
            stillHireable.add(person.getId());
        }
        CoopMarketSync.HireDiff diff = CoopMarketSync.diffHires(applied, stillHireable);
        for (Map.Entry<String, CoopMarketSync.ItemKind> entry : diff.hired().entrySet()) {
            // Stamped open_market because that is the snapshot the hireable pool rides; the host
            // routes hire kinds to the officer manager before the submarket ever matters
            // (hostApplyMarketTxn -> applyHireToEngine), so the id is provenance, not a target.
            sendMarketTxn(market.getId(), Submarkets.SUBMARKET_OPEN, entry.getValue(),
                    entry.getKey(), 1, "");
            CoopLog.info(CoopCampaignReplicator.class, "Coop hire claim " + entry.getValue()
                    + ":" + entry.getKey() + " market=" + market.getId());
        }
        appliedHireables.put(market.getId(), diff.remaining());
    }

    /** Host: a guest hired someone; take them out of the canonical pool. */
    private boolean applyHireToEngine(String marketId, String personId) {
        OfficerManagerEvent manager = officerManager();
        if (manager == null) {
            return false;
        }
        replayGuard.begin();
        try {
            OfficerManagerEvent.AvailableOfficer entry = manager.getOfficer(personId);
            if (entry == null) {
                entry = manager.getAdmin(personId);
            }
            if (entry == null) {
                CoopLog.warn(CoopCampaignReplicator.class, "Coop hire claim for unknown person "
                        + personId + " at market=" + marketId);
                return false;
            }
            manager.removeAvailable(entry);
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to apply hire claim " + personId, ex);
            return false;
        } finally {
            replayGuard.end();
        }
    }

    /**
     * The sector's officer manager. It is placed by the core sector-gen script and lives in the
     * every-frame script list; there is no registry accessor for it.
     */
    private OfficerManagerEvent officerManager() {
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null || sector.getScripts() == null) {
                return null;
            }
            for (EveryFrameScript script : sector.getScripts()) {
                if (script instanceof OfficerManagerEvent manager) {
                    return manager;
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to locate OfficerManagerEvent", ex);
        }
        return null;
    }

    /** Identifying (kind, id) for a fungible cargo stack; null for kinds we don't sync. */
    private record StackRef(CoopMarketSync.ItemKind kind, String id) {
    }

    private StackRef classify(CargoStackAPI stack) {
        if (stack == null) {
            return null;
        }
        // Specials are checked first: a special stack is not a commodity stack, but putting the check
        // last invites the same "unknown -> commodity" fallthrough that mangled jettisoned AI cores.
        if (stack.isSpecialStack() && stack.getSpecialDataIfSpecial() != null) {
            SpecialItemData data = stack.getSpecialDataIfSpecial();
            if (data.getId() == null || data.getId().isBlank()) {
                return null;
            }
            return new StackRef(CoopMarketSync.ItemKind.SPECIAL,
                    CoopMarketSync.specialItemId(data.getId(), data.getData()));
        }
        if (stack.isCommodityStack() && stack.getCommodityId() != null) {
            return new StackRef(CoopMarketSync.ItemKind.COMMODITY, stack.getCommodityId());
        }
        if (stack.isWeaponStack() && stack.getWeaponSpecIfWeapon() != null) {
            return new StackRef(CoopMarketSync.ItemKind.WEAPON, stack.getWeaponSpecIfWeapon().getWeaponId());
        }
        if (stack.isFighterWingStack() && stack.getFighterWingSpecIfWing() != null) {
            return new StackRef(CoopMarketSync.ItemKind.FIGHTER, stack.getFighterWingSpecIfWing().getId());
        }
        return null;
    }

    private String shipVariantId(FleetMemberAPI member) {
        if (member == null || member.getVariant() == null) {
            return null;
        }
        return member.getVariant().getHullVariantId();
    }

    /**
     * Host: run the same stock generation a physical dock runs, before a submarket is snapshotted.
     *
     * <p>Vanilla only stocks a submarket when a player is about to interact with it: the core trade UI
     * calls {@link SubmarketPlugin#updateCargoPrePlayerInteraction()} on the way in, and that call is
     * what actually fills a shop with commodities, weapons, fighters and hulls (see
     * {@code OpenMarketPlugin} in api_src; vanilla's own {@code PK_CMD} stocks a market off-screen by
     * calling exactly this on {@code SUBMARKET_OPEN}). For a market the host has never docked at that
     * call has never run, so {@code getCargoNullOk()} is null and {@link #captureSubmarketStock}
     * would publish an empty shop as canonical — which is what the guest then rendered.
     *
     * <p>Re-roll frequency stays vanilla-equivalent because the plugin self-limits and we add no
     * guard of our own: commodity restock is proportional to {@code sinceLastCargoUpdate} (zeroed on
     * every call, and vanilla explicitly refuses the sub-one-unit add so repeated re-checking cannot
     * accelerate it), and the ship/weapon re-roll is gated by {@code okToUpdateShipsAndWeapons()},
     * i.e. once per 30 campaign days. A guest opening a market N times costs what a player docking N
     * times costs, no more.
     *
     * <p><b>Storage is deliberately not stocked</b> (Phase 32): {@code StoragePlugin}'s
     * {@code updateCargoPrePlayerInteraction} is empty and the locker is not a shop that rolls, so
     * there is nothing to spend. {@link #submarketCargo(MarketAPI, String)} materializes it with
     * {@code getCargo()} instead, which is all a locker ever needs.
     */
    private void ensureSubmarketStocked(MarketAPI market, String specId) {
        if (market == null || Submarkets.SUBMARKET_STORAGE.equals(specId)
                || !isSharedSubmarket(specId) || !market.hasSubmarket(specId)) {
            return;
        }
        SubmarketAPI submarket = market.getSubmarket(specId);
        SubmarketPlugin plugin = submarket == null ? null : submarket.getPlugin();
        if (plugin == null) {
            return;
        }
        boolean neverStocked = submarket.getCargoNullOk() == null;
        replayGuard.begin();
        try {
            plugin.updateCargoPrePlayerInteraction();
            CoopLog.info(CoopCampaignReplicator.class, "Coop pre-snapshot stock update market="
                    + market.getId() + " submarkets=[" + specId + "]"
                    + " neverStockedBefore=" + neverStocked
                    + " stacks=" + stackCount(submarket.getCargoNullOk()));
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Failed to update submarket stock before"
                    + " snapshot market=" + market.getId() + " submarket=" + specId, ex);
        } finally {
            replayGuard.end();
        }
    }

    private int stackCount(CargoAPI cargo) {
        List<CargoStackAPI> stacks = cargo == null ? null : cargo.getStacksCopy();
        return stacks == null ? 0 : stacks.size();
    }

    private CargoAPI submarketCargo(String marketId, String specId) {
        return submarketCargo(findMarket(marketId), specId);
    }

    /**
     * The one accessor every market capture, pre-stock, snapshot apply and per-item delta in this
     * class goes through, and the allowlist that says which submarkets they may reach (Phase 32,
     * replacing the Phase 18 open-market-only fence).
     *
     * <p><b>Allowed</b> — {@link #SHARED_SUBMARKETS}: {@code open_market}, {@code black_market},
     * {@code generic_military} and {@code storage}. All four are the same submarket-cargo shape and
     * are host-canonical, but they are <em>four separate inventories</em>: a snapshot apply is a
     * full replacement, so the specId a snapshot names is the only thing standing between the
     * host's shop roll and the player's parked ships. That is the whole boundary this method exists
     * to hold. Storage is reached with {@code getCargo()} — materialize it, nothing rolls, and a
     * deposit must never be dropped for want of a lazily-built cargo — while the three shops keep
     * {@code getCargoNullOk()} plus their {@link #ensureSubmarketStocked} call, because for a shop
     * "not stocked yet" is a real state that must not be answered with an empty shelf.
     *
     * <p><b>Denied, loudly</b> — {@code local_resources}
     * ({@link Submarkets#LOCAL_RESOURCES}) is a derived view of the colony's own production rather
     * than a stocked shop, so replacing it would fight the economy every month; and anything else is
     * a submarket this build has never reasoned about. Both get a WARN and a null: silently reading
     * the open market instead is exactly how a storage move once landed on the host's shop shelf.
     *
     * <p>Guest-side transaction capture in
     * {@link #onPlayerMarketTransaction(PlayerMarketTransaction)} filters against the same
     * allowlist and stamps the spec id on the wire, so the host applies every {@code MARKET_TXN}
     * to the submarket it actually happened in.
     *
     * <p>{@code CoopCampaignReplicatorStorageFenceTest} pins the boundary in both directions: a
     * storage snapshot reaches storage and nothing else, an open-market snapshot never reaches
     * storage, and {@code local_resources} is never read or written at all.
     */
    private CargoAPI submarketCargo(MarketAPI market, String specId) {
        if (!isSharedSubmarket(specId)) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop market sync refused submarket="
                    + specId + " market=" + (market == null ? "null" : market.getId())
                    + "; only " + SHARED_SUBMARKETS + " are host-canonical shared inventories");
            return null;
        }
        if (market == null || !market.hasSubmarket(specId)) {
            return null;
        }
        SubmarketAPI submarket = market.getSubmarket(specId);
        if (submarket == null) {
            return null;
        }
        // Storage: materialize. The locker rolls nothing, and a guest deposit that arrives before
        // this client ever opened storage here must still land somewhere.
        return Submarkets.SUBMARKET_STORAGE.equals(specId)
                ? submarket.getCargo() : submarket.getCargoNullOk();
    }

    /** True for the four submarkets Phase 32 shares; everything else is denied by the accessor. */
    private static boolean isSharedSubmarket(String specId) {
        return specId != null && SHARED_SUBMARKETS.contains(specId);
    }

    /**
     * The allowlisted submarkets present at this market that the host should snapshot, in a stable
     * order. Storage is included only when the coop unlock says the locker is open — an unlocked
     * storage submarket exists on every market in the sector, and snapshotting one nobody has paid
     * for would ship an empty locker the guest would then apply over its own.
     */
    private List<String> snapshotTargets(MarketAPI market) {
        List<String> targets = new ArrayList<>(SHARED_SUBMARKETS.size());
        if (market == null) {
            return targets;
        }
        for (String specId : SHARED_SUBMARKETS) {
            if (!market.hasSubmarket(specId)) {
                continue;
            }
            if (Submarkets.SUBMARKET_STORAGE.equals(specId)
                    && !CoopStorageUnlock.isUnlocked(Global.getSector(), market)) {
                continue;
            }
            targets.add(specId);
        }
        return targets;
    }

    /** The campaign clock's timestamp, or 0 when there is no readable clock. Total. */
    private long campaignTimestamp() {
        try {
            SectorAPI sector = Global.getSector();
            CampaignClockAPI clock = sector == null ? null : sector.getClock();
            return clock == null ? 0L : clock.getTimestamp();
        } catch (RuntimeException | LinkageError ex) {
            return 0L;
        }
    }

    /**
     * The lookup every market-id-keyed apply in this class goes through, and therefore the
     * one place an inbound id is resolved to a local market (Phase 32 addition A).
     *
     * <p>{@link CoopMarketIds#toLocal(String)} is the identity function for every market whose id
     * already agrees across the two engines -- which is all of them except a mirrored pirate or
     * Luddic-Path base, whose market the vanilla constructor mints with {@code Misc.genUID()} -- and
     * is always the identity on the host. It is also idempotent for an id that is already local, so
     * callers holding a local id (the colony path, the bridge) are unaffected.
     */
    private MarketAPI findMarket(String marketId) {
        return CoopMarketLookup.find(Global.getSector(), marketIds.toLocal(marketId));
    }

    private float playerRelationshipTo(String factionId) {
        FactionAPI player = playerFaction();
        return player == null ? CoopRepDelta.BASELINE : player.getRelationship(factionId);
    }

    private static float clampRelationship(float value) {
        return Math.max(-1f, Math.min(1f, value));
    }

    private FactionAPI playerFaction() {
        SectorAPI sector = Global.getSector();
        return sector == null ? null : sector.getPlayerFaction();
    }

    /** The person a {@code REP_DELTA} names: important people, then contacts on markets (#7). */
    private PersonAPI findPerson(String personId) {
        return CoopContactPeople.find(Global.getSector(), personId);
    }

    private void send(CoopMessages.Message message) {
        service.send(message);
    }

    /**
     * Phase 20.5 unicast: an answer that is only meaningful to the peer that asked. A null or unknown
     * id falls back to a broadcast inside the transport, which is what every pre-lobby and
     * host-originated case wants.
     */
    private void sendTo(String senderId, CoopMessages.Message message) {
        service.sendTo(senderId, message);
    }

    private long now() {
        return clock.getAsLong();
    }

    private boolean isHost() {
        return service.role() == CoopConnectionRole.HOST;
    }

    private boolean isGuest() {
        return service.role() == CoopConnectionRole.GUEST;
    }

    private boolean isActive() {
        return session.handshakeValidated() && session.seedLong() != null && session.sessionId() != null;
    }

    // ---- Accessors (wiring + tests) -----------------------------------------------------------

    public ReplayGuard replayGuard() {
        return replayGuard;
    }

    public float repRelationship(CoopRepDelta.TargetType type, String targetId) {
        return CoopRepDelta.relationship(repTable, type, targetId);
    }

    public CoopFactionRelations factionRelations() {
        return factionRelations;
    }

    public CoopMissionBoardSync missionBoard() {
        return missionBoard;
    }

    public CoopMarketSync marketSync() {
        return marketSync;
    }

    public CoopWorldDelta.Ledger worldLedger() {
        return worldLedger;
    }

    public CoopRaidOutcomeSync.Ledger raidLedger() {
        return raidLedger;
    }

    public CoopColonySync.Ledger colonyLedger() {
        return colonyLedger;
    }

    public CoopColonyManagement.Ledger colonyMgmtLedger() {
        return colonyMgmtLedger;
    }

    public CoopColonyManagement.Diff colonyMgmtDiff() {
        return colonyMgmtDiff;
    }

    public CoopColonyManagement.Poll colonyMgmtPoll() {
        return colonyMgmtPoll;
    }

    /** Test/diagnostic seam: month-end banners not yet posted to the campaign UI. */
    public int pendingIncomeBannerCount() {
        return pendingIncomeBanners.size();
    }

    /** Test/diagnostic seam: the last warning set the guest was told to reconcile against. */
    public List<CoopExpeditionWarning> desiredExpeditionWarnings() {
        return desiredWarnings;
    }

    public CoopSkeletonMutationWatcher skeletonWatcher() {
        return skeletonWatcher;
    }

    // ---- Phase 30 agent-bridge facades (dev tooling) -------------------------------------------
    //
    // The dormant agent bridge (coop.debug.CoopAgentBridge, -Dcoop.debug.bridge=<port>) is the
    // *second* caller of the capture and apply routines below. They stay private because the
    // replication path is their only production caller; these narrow public wrappers exist so the
    // bridge does not grow a parallel set of state readers that could drift from the wire's.
    // Nothing in the replication path calls them.

    /**
     * Bridge-only: one submarket's stock as a dock would show it.
     *
     * <p>{@code stockFirst} is the host/guest split the bridge's {@code market} verb needs. On the
     * host it is {@code true}, so this runs the same {@link #ensureSubmarketStocked} a real dock (and
     * {@link #broadcastMarketSnapshot}) runs before capturing — a market the host has never docked at
     * has no stock at all, and dumping it un-stocked would report an empty shop as canonical. That
     * generation is intended, not a bug: it is exactly what makes a host dump comparable to a guest
     * dump of the same market. On the guest it is {@code false} — the guest is not allowed to roll
     * stock, so the bridge reports its raw current cargo and lets
     * {@link #submarketStockedForBridge} say whether there is any.
     *
     * <p>{@code specId} is checked by the same allowlist the wire uses, so the bridge cannot dump
     * (or generate) a submarket the replication path would refuse to touch.
     */
    public List<CoopMarketSync.StockItem> captureMarketStockForBridge(MarketAPI market, String specId,
                                                                     boolean stockFirst) {
        if (market == null) {
            return new ArrayList<>();
        }
        if (stockFirst) {
            ensureSubmarketStocked(market, specId);
        }
        List<CoopMarketSync.StockItem> items = captureSubmarketStock(market, specId);
        if (Submarkets.SUBMARKET_OPEN.equals(specId)) {
            items.addAll(captureHireablePool(market));
        }
        return items;
    }

    /**
     * Bridge-only: whether this client's copy of that submarket has ever been stocked. False means
     * "never docked here", which the bridge reports as {@code "stocked":false} rather than as an
     * empty shop. Storage answers on {@code getCargoNullOk()} too — a locker nobody has opened on
     * this client is genuinely nothing to compare against.
     */
    public boolean submarketStockedForBridge(MarketAPI market, String specId) {
        if (market == null || !isSharedSubmarket(specId) || !market.hasSubmarket(specId)) {
            return false;
        }
        SubmarketAPI open = market.getSubmarket(specId);
        return open != null && open.getCargoNullOk() != null;
    }

    /**
     * Bridge-only: the market whose host stock this guest is still waiting for after a dock (the
     * Phase 20 sync gate, which holds the trade screens shut meanwhile), or {@code null}. The test
     * runner's scripted trade waits on it exactly as a player's click would.
     */
    public String marketSyncPendingForBridge() {
        return marketSyncGate.isBlocking(now()) ? marketSyncGate.pendingMarketId() : null;
    }

    /** Bridge-only: second caller of {@link #collectSurveyState}. */
    public void collectSurveyStateForBridge(LocationAPI location, Map<String, String> surveyOut,
                                            Map<String, String> ruinsOut) {
        if (location == null) {
            return;
        }
        collectSurveyState(location, surveyOut, ruinsOut);
    }

    /**
     * Bridge-only: second caller of {@link #applySurveyLevelToEngine}, so the {@code surveyset} verb
     * writes through the same max-wins/{@code setFullySurveyed} path a replicated SURVEY delta does.
     */
    public void applySurveyLevelForBridge(String planetId, String surveyLevelName) {
        applySurveyLevelToEngine(new CoopWorldDelta(planetId, CoopWorldDelta.Kind.SURVEY, false,
                surveyLevelName, session.localPlayerId()));
    }

    /**
     * Bridge-only: second caller of {@link #applyObjectiveOwnershipToEngine}, so the
     * {@code objective} verb flips ownership through the same engine writes the dialog's capture
     * ends up producing (faction set + {@code OBJECTIVE_NON_FUNCTIONAL} cleared).
     */
    public void applyObjectiveOwnershipForBridge(String entityId, String factionId) {
        applyObjectiveOwnershipToEngine(new CoopWorldDelta(entityId,
                CoopWorldDelta.Kind.OBJECTIVE_OWNERSHIP, false, factionId, session.localPlayerId()));
    }

    // ---- Phase 32 addition B: credit transfer ----------------------------------------------------

    /**
     * The credit transfer this replicator owns, installed as the static handle the options page
     * reads. Constructed here rather than in the pump because this is the class that already has
     * the session, the sequence counter and the send seam it needs, and because the inbound half is
     * an ordinary case on {@link #handle}.
     */
    private CoopCreditTransfer creditTransfer = CoopCreditTransfer.live(new GrantLink());

    {
        // Field initializer, not the constructor: there are two constructors and only one of them
        // does any work, and installing from a field block cannot be forgotten by a third.
        CoopCreditTransfer.install(creditTransfer);
    }

    // ---- Archon track: give ship / send cargo -----------------------------------------------------

    private final CoopGift.Link giftLink = new CoopGift.Link() {
        @Override
        public boolean canSend() {
            return new GrantLink().canSend();
        }

        @Override
        public String mintLedgerId() {
            return "gift-" + new GrantLink().mintLedgerId();
        }

        @Override
        public void send(String body) {
            CoopCampaignReplicator.this.send(CoopMessages.bodyMessage(CoopMessages.Type.COOP_GIFT,
                    session.sessionId(), service.nextSeq(), now(), body));
        }
    };

    private CoopGift gift = new CoopGift(new GiftEngine(), giftLink);

    {
        CoopGift.install(gift);
    }

    /** Per campaign frame in a live session: retries gifts that could not be added yet. */
    public void tickGifts() {
        try {
            gift.tick();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop gift retry failed", ex);
        }
    }

    /** Test seam: the gift exchange over a fake fleet, with this replicator's real wire. */
    CoopGift replaceGiftEngineForTest(CoopGift.Engine engine) {
        gift = new CoopGift(engine, giftLink);
        CoopGift.install(gift);
        return gift;
    }

    /** Inbound {@code COOP_GIFT}; the pump gates it on a live session. */
    public void handleGift(CoopMessages.Message message) {
        try {
            if (gift.receive(CoopMessages.parseBody(message))) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop gift received seq=" + message.seq());
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop could not apply a gift", ex);
        }
    }

    // ---- Archon track: teleport to partner ------------------------------------------------------

    private final CoopTeleportLive teleportEngine = new CoopTeleportLive(this::isHost);

    private final CoopTeleport.Link teleportLink = new CoopTeleport.Link() {
        @Override
        public boolean canSend() {
            return new GrantLink().canSend();
        }

        @Override
        public boolean isHost() {
            return CoopCampaignReplicator.this.isHost();
        }

        @Override
        public long nowMillis() {
            return now();
        }

        @Override
        public String mintId() {
            return "tp-" + new GrantLink().mintLedgerId();
        }

        @Override
        public void sendRequest(String body) {
            send(CoopMessages.bodyMessage(CoopMessages.Type.TELEPORT_REQUEST, session.sessionId(),
                    service.nextSeq(), now(), body));
        }

        @Override
        public void sendResult(String to, String body) {
            sendTo(to, CoopMessages.bodyMessage(CoopMessages.Type.TELEPORT_RESULT, session.sessionId(),
                    service.nextSeq(), now(), body));
        }
    };

    private CoopTeleport teleport = new CoopTeleport(teleportEngine, teleportLink);

    {
        CoopTeleport.install(teleport);
    }

    /**
     * Wired by the pump, which owns both answers: whether the partner's machine is in a battle, and
     * (host only) whether the guest has a dialog or menu open.
     */
    public void setTeleportPartnerState(java.util.function.BooleanSupplier inBattle,
                                        java.util.function.BooleanSupplier busy) {
        teleportEngine.setPartnerState(inBattle, busy);
    }

    /**
     * Wired by the pump, which owns the interaction gate (host only; both answer null on the guest):
     * the shareable station the guest is docked at, and the one the host is docked at. Teleport to
     * Partner turns into Join partner at station while either is set.
     */
    public void setTeleportStationState(java.util.function.Supplier<String> partnerStation,
                                        java.util.function.Supplier<String> selfStation) {
        teleportEngine.setStationState(partnerStation, selfStation);
    }

    /**
     * Per campaign frame in a live session: gives up on a teleport answer that is not coming, and
     * opens the station's dialog for a Join partner at station in flight.
     */
    public void tickTeleport() {
        try {
            teleport.tick();
            teleportEngine.tickPendingDock();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop teleport timeout check failed", ex);
        }
    }

    /** Inbound {@code TELEPORT_REQUEST} (host) or {@code TELEPORT_RESULT} (guest); the pump gates the session. */
    public void handleTeleport(CoopMessages.Message message) {
        try {
            String body = CoopMessages.parseBody(message);
            if (message.type() == CoopMessages.Type.TELEPORT_REQUEST) {
                teleport.onRequest(body, message.senderId());
            } else if (message.type() == CoopMessages.Type.TELEPORT_RESULT) {
                teleport.onResult(body);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop could not handle " + message.type(), ex);
        }
    }

    /** Test seam: the teleport over a fake fleet, with this replicator's real wire. */
    CoopTeleport replaceTeleportEngineForTest(CoopTeleport.Engine engine) {
        teleport = new CoopTeleport(engine, teleportLink);
        CoopTeleport.install(teleport);
        return teleport;
    }

    /** Captures one of the player's ships for {@link CoopGift#giveShip}; null when it cannot be. */
    public static String encodeShipForGift(FleetMemberAPI member) {
        CoopShipDetail detail = captureShipDetail(member);
        return detail == null ? null : detail.encode();
    }

    /**
     * Archon track: puts the partner's real loadout on one mirror ship, keeping the CR, hull and
     * mothball state the fleet stream already wrote. Refuses a detail for a different hull.
     */
    public static void applyRefitToMirror(FleetMemberAPI member, String encodedDetail) {
        if (member == null || member.getVariant() == null || member.getHullSpec() == null) {
            return;
        }
        CoopShipDetail detail = CoopShipDetail.decode(encodedDetail);
        ShipHullSpecAPI hull = hullSpecOrNull(detail.hullSpecId());
        if (hull == null || !hull.getBaseHullId().equals(member.getHullSpec().getBaseHullId())) {
            return;
        }
        ShipVariantAPI variant = member.getVariant().clone();
        variant.setSource(VariantSource.REFIT);
        variant.setOriginalVariant(null);
        applyVariantDetail(variant, detail);
        member.setVariant(variant, false, true);
    }

    /** This engine's player fleet, as {@link CoopGift} sees it. */
    private static final class GiftEngine implements CoopGift.Engine {

        @Override
        public boolean addShip(String encodedDetail) {
            CampaignFleetAPI fleet = Global.getSector() == null ? null : Global.getSector().getPlayerFleet();
            if (fleet == null) {
                return false;
            }
            CoopShipDetail detail = CoopShipDetail.decode(encodedDetail);
            FleetMemberAPI member = createBaseMember(detail);
            if (member == null) {
                notifyPlayer("A ship from your partner could not be built on this install");
                return false;
            }
            // Built off the fleet, as the storage locker builds it, then made active and added.
            applyShipDetail(member, detail);
            if (member.getRepairTracker() != null) {
                member.getRepairTracker().setMothballed(false);
                member.getRepairTracker().setCR(detail.baseCR());
            }
            fleet.getFleetData().addFleetMember(member);
            fleet.getFleetData().setSyncNeeded();
            notifyPlayer(CoopExchangeText.shipReceived(member.getShipName(),
                    member.getHullSpec().getHullNameWithDashClass(), CoopExchangeAbility.partnerName()));
            return true;
        }

        @Override
        public boolean addCargo(List<CoopGift.Stack> stacks) {
            CampaignFleetAPI fleet = Global.getSector() == null ? null : Global.getSector().getPlayerFleet();
            if (fleet == null || fleet.getCargo() == null) {
                return false;
            }
            int added = 0;
            List<CoopExchangeText.Item> items = new ArrayList<>();
            for (CoopGift.Stack stack : stacks) {
                try {
                    com.fs.starfarer.api.campaign.CargoAPI.CargoItemType type =
                            com.fs.starfarer.api.campaign.CargoAPI.CargoItemType.valueOf(stack.type());
                    Object data = type == com.fs.starfarer.api.campaign.CargoAPI.CargoItemType.SPECIAL
                            ? new com.fs.starfarer.api.campaign.SpecialItemData(stack.id(),
                                    stack.data().isEmpty() ? null : stack.data())
                            : stack.id();
                    fleet.getCargo().addItems(type, data, stack.quantity());
                    added++;
                    items.add(new CoopExchangeText.Item(giftCargoName(type, data, stack.id()), stack.quantity()));
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopCampaignReplicator.class, "Coop gift: skipped cargo " + stack.id(), ex);
                }
            }
            if (added > 0) {
                notifyPlayer(CoopExchangeText.cargoReceived(items, CoopExchangeAbility.partnerName()));
                // #143: every stack is added whatever room is left (nothing is lost); say so when the
                // gift put this fleet over a limit it added to.
                try {
                    String over = CoopSendCargoRoom.receivedOverCapacity(
                            CoopExchangeAbility.roomOf(fleet.getCargo()), CoopSendCargoRoom.touched(stacks));
                    if (!over.isEmpty()) {
                        notifyPlayer(over);
                        CoopLog.info(CoopCampaignReplicator.class, "Coop gift: cargo gift put this fleet over capacity");
                    }
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopCampaignReplicator.class, "Coop gift: could not read the room after a cargo gift", ex);
                }
            }
            return added > 0;
        }

        @Override
        public void notifyPlayer(String text) {
            campaignMessage(text);
        }

        /**
         * What the cargo screen calls one item, read off a scratch cargo holding one of it, so a
         * commodity, weapon, wing and special item all get their own vanilla name; the id when the
         * engine has none.
         */
        private static String giftCargoName(com.fs.starfarer.api.campaign.CargoAPI.CargoItemType type,
                                            Object data, String fallback) {
            try {
                com.fs.starfarer.api.campaign.CargoAPI probe = Global.getFactory().createCargo(true);
                probe.addItems(type, data, 1f);
                for (com.fs.starfarer.api.campaign.CargoStackAPI one : probe.getStacksCopy()) {
                    String name = one.getDisplayName();
                    if (name != null && !name.trim().isEmpty()) {
                        return name;
                    }
                }
            } catch (RuntimeException | LinkageError ex) {
                // fall through to the id
            }
            return fallback;
        }
    }

    /** The wire half of {@link CoopCreditTransfer}, bound to this replicator's session and service. */
    private class GrantLink implements CoopCreditTransfer.Link, CoopSharedTreasury.Link {

        @Override
        public boolean canSend() {
            return isActive() && service.isConnected()
                    && service.role() != coop.net.CoopConnectionRole.NONE;
        }

        @Override
        public String mintLedgerId() {
            // Session id, player id and the transport's own monotonic sequence: unique without a
            // UUID, and readable in a log line next to the seq of the message carrying it.
            //
            // The session id is not decoration (credit red-team P1-3). nextSeq lives on
            // CoopNetService, and loading a save builds a fresh one, so the counter restarts at 1 on
            // the supported rejoin path - while the peer's applied-ledger survives the whole
            // reconnect grace. Without the session prefix a grant from the rejoined session could
            // reuse an id the peer had already paid, and the peer would log "already applied" and
            // credit nothing while the sender showed a "Sent" line.
            return session.sessionId() + "-" + session.localPlayerId() + "-" + service.nextSeq();
        }

        @Override
        public void sendGrant(String ledgerId, int amount, String reason) {
            send(CoopMessages.creditsGrant(session.sessionId(), service.nextSeq(), now(),
                    ledgerId, amount, reason));
        }

        @Override
        public boolean isAuthority() {
            return isHost();
        }
    }

    /**
     * #120: the link of the mirrored counters (shared wallet, experience, story points). Same wire,
     * but it says "cannot send" while a reconnect grace holds credit grants back. Those counters keep
     * an unsent change themselves and send it once the link is proven again, so queueing a grant
     * nobody can deliver only produced whole-value syncs that were stale on arrival and, when the
     * window closed without a resume, a pile of grants to throw away. A gift still queues: the player
     * asked for it, and it is delivered on the resume or returned to the sender.
     */
    private final class CounterLink extends GrantLink {
        @Override
        public boolean canSend() {
            return super.canSend() && !service.creditGrantsHeldForResume();
        }
    }

    /** Non-null only while {@link #beginGrantSettlement} .. {@link #finishGrantSettlement} runs. */
    private CoopGrantSettlement grantSettlement;

    /**
     * #120: the session is ending for good. Every credit grant the transport reports discarded until
     * {@link #finishGrantSettlement} is settled by its kind instead of being treated as a gift.
     */
    public void beginGrantSettlement() {
        grantSettlement = new CoopGrantSettlement(creditTransfer, sharedTreasury, sharedXp,
                sharedStoryPoints);
    }

    /**
     * Ends the settlement, logs what happened to each grant and posts one feed line when money was
     * involved.
     *
     * @param partnerName the partner's display name for the feed line
     * @return the settlement, for the caller's log and tests; never null
     */
    public CoopGrantSettlement finishGrantSettlement(String partnerName) {
        CoopGrantSettlement settled = grantSettlement != null ? grantSettlement
                : new CoopGrantSettlement(creditTransfer, sharedTreasury, sharedXp, sharedStoryPoints);
        grantSettlement = null;
        try {
            settled.report(partnerName);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop could not report the session-end credit"
                    + " settlement", ex);
        }
        return settled;
    }

    private void settleDiscardedGrant(CoopMessages.Message message, String cause) {
        try {
            CoopMessages.CreditsGrant grant = CoopMessages.parseCreditsGrant(message);
            grantSettlement.discarded(grant.ledgerId(), grant.amount(), grant.reason(), cause);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop could not settle a discarded CREDITS_GRANT"
                    + " (cause=" + cause + ")", ex);
        }
    }

    /** The sender-side transfer, for the options page's Send button and for tests. */
    public CoopCreditTransfer creditTransfer() {
        return creditTransfer;
    }

    /**
     * Test seam: swaps the live wallet and feed for a fake while keeping this replicator's real
     * {@link GrantLink}, so a test exercises the actual session id, sequence and ledger-id minting
     * rather than a stand-in for them. Never called from production code.
     */
    CoopCreditTransfer replaceCreditTransferEngineForTest(CoopCreditTransfer.Engine engine) {
        creditTransfer = new CoopCreditTransfer(engine, new GrantLink());
        CoopCreditTransfer.install(creditTransfer);
        return creditTransfer;
    }

    /**
     * Inbound {@code CREDITS_GRANT}: credit the local player once per ledger id. Both roles receive;
     * this is the one message on the wire that moves money and it moves it in either direction.
     *
     * <p>A malformed grant is logged and dropped rather than guessed at — see
     * {@link CoopMessages#parseCreditsGrant}.
     */
    private void handleCreditsGrant(CoopMessages.Message message) {
        try {
            CoopMessages.CreditsGrant grant = CoopMessages.parseCreditsGrant(message);
            if (coop.combat.CoopPartnerOfficerXp.isReason(grant.reason())) {
                // Officer experience for one of our ships, earned in the partner's battle.
                applyPartnerOfficerXp(grant.ledgerId(), grant.amount(), grant.reason());
                return;
            }
            if (sharedStoryPoints.owns(grant.reason())) {
                sharedStoryPoints.receive(grant.ledgerId(), grant.amount(), grant.reason());
                return;
            }
            if (sharedXp.owns(grant.reason())) {
                // Shared experience, never money. Checked before the gift path, which would
                // otherwise pay an xp: grant out as credits.
                sharedXp.receive(grant.ledgerId(), grant.amount(), grant.reason());
                return;
            }
            if (CoopSharedTreasury.isTreasuryReason(grant.reason())) {
                // Applied whatever this side's policy says: the guest can see the host's first
                // deltas before the options snapshot that turns its own half on.
                sharedTreasury.receive(grant.ledgerId(), grant.amount(), grant.reason());
                return;
            }
            creditTransfer.receive(grant.ledgerId(), grant.amount(), grant.reason());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop could not apply a CREDITS_GRANT", ex);
        }
    }

    /**
     * Whether an inbound {@code CREDITS_GRANT} has reached a final state on this side, so the
     * transport may acknowledge it. Routed exactly as {@link #handleCreditsGrant} routes: the
     * Archon counters (officer XP, story points, experience, treasury) keep their own ledgers, and
     * only the gift transfer's is {@link CoopCreditTransfer#hasApplied}. Asking the gift ledger
     * about an Archon grant answered "no" for every one of them, so none was ever acknowledged: the
     * sender's unacknowledged list filled, evicted and re-sent them for ever, and a session end
     * replayed them into a freshly loaded partner that applied them all again.
     */
    public boolean creditGrantSettled(String ledgerId, String reason) {
        if (ledgerId == null) {
            return false;
        }
        if (coop.combat.CoopPartnerOfficerXp.isReason(reason)) {
            return officerXpApplied.contains(ledgerId);
        }
        if (sharedStoryPoints.owns(reason)) {
            return sharedStoryPoints.hasSettled(ledgerId);
        }
        if (sharedXp.owns(reason)) {
            return sharedXp.hasSettled(ledgerId);
        }
        if (CoopSharedTreasury.isTreasuryReason(reason)) {
            return sharedTreasury.hasSettled(ledgerId);
        }
        return creditTransfer.hasApplied(ledgerId);
    }

    // ---- Archon track: shared treasury -------------------------------------------------------------

    /** Persistent-data key: this campaign's two balances have been merged once. */
    static final String TREASURY_SEEDED_KEY = "coop.sharedTreasury.seeded";
    /** Persistent-data key, host save only: the guest's first-session balance is in the pot. */
    static final String TREASURY_PARTNER_MERGED_KEY = "coop.sharedTreasury.partnerMerged";

    /** One wallet for both players while {@code coop.sharedTreasury} is on. Reuses {@link GrantLink}. */
    private CoopSharedTreasury sharedTreasury =
            new CoopSharedTreasury(new TreasuryEngine(this::isHost), new CounterLink());

    /** Test seam: the treasury over a fake wallet, with this replicator's real {@link GrantLink}. */
    CoopSharedTreasury replaceTreasuryEngineForTest(CoopSharedTreasury.Engine engine) {
        sharedTreasury = new CoopSharedTreasury(engine, new CounterLink());
        return sharedTreasury;
    }

    /** Whether the treasury ran last frame, so turning the policy off resets it exactly once. */
    private boolean treasuryRunning;

    /**
     * Per-frame: mirror local wallet changes while the host policy {@code coop.sharedTreasury} is on.
     * Off (the default), this does nothing at all.
     */
    public void tickSharedTreasury() {
        boolean want = false;
        try {
            coop.config.CoopOptionsPolicy policy = coop.config.CoopOptionsPolicy.active();
            want = coop.config.CoopArchonMode.on(policy, coop.config.CoopOptionsRegistry.SHARED_TREASURY);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop shared treasury: could not read policy", ex);
        }
        if (!want) {
            CoopSharedTreasury.setRunning(false); // also clears a flag left by a previous load
            if (treasuryRunning) {
                sharedTreasury.reset();
                treasuryRunning = false;
                CoopLog.info(CoopCampaignReplicator.class, "Coop shared treasury stopped");
            }
            return;
        }
        if (!treasuryRunning) {
            treasuryRunning = true;
            CoopSharedTreasury.setRunning(true);
            CoopWalletLedger.live().clear();
            walletCauses.clear();
            CoopLog.info(CoopCampaignReplicator.class, "Coop shared treasury running");
        }
        if (!isActive()) {
            // Between sessions or inside a reconnect gap: keep the baseline, so the changes made
            // meanwhile are seen as one difference and sent when the session is back.
            return;
        }
        try {
            // #85: label each change; set every frame so a test seam's fresh treasury has it too.
            sharedTreasury.setJournal(walletJournal);
            noteWalletMonthEnd();
            if (isGuest()) {
                settleGuestMonthEnd();
            }
            sharedTreasury.tick();
            long nowMillis = System.currentTimeMillis();
            if (isHost() && nowMillis - lastTreasurySyncMillis >= TREASURY_SYNC_INTERVAL_MILLIS) {
                if (sharedTreasury.sendSync()) {
                    lastTreasurySyncMillis = nowMillis;
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop shared treasury tick failed", ex);
        }
    }

    /** How often the host writes its whole balance to the guest's wallet. */
    static final long TREASURY_SYNC_INTERVAL_MILLIS = 15_000L;
    private long lastTreasurySyncMillis;

    /** Persistent-data key: the settled monthly report the guest last corrected. */
    static final String TREASURY_MONTH_KEY = "coop.sharedTreasury.settledMonth";

    /**
     * Guest only, once per settled month, so the shared pot is billed the way one player would be.
     * The Galatia Academy stipend is paid once, by the host's game: the guest returns its own copy.
     * Storage is shared, so the fee is the host's alone: the guest refunds its own copy (the refund
     * mirrors like any change, so the host's net from it is zero). Debt is settled on the host: when
     * vanilla clamped the guest's wallet at zero, the clamped-away part is sent to the pot as an
     * adjustment and the guest's own debt record is cleared, so next month does not bill it again.
     */
    private void settleGuestMonthEnd() {
        com.fs.starfarer.api.campaign.econ.MonthlyReport report = CoopColonyIncome.settledReport();
        SectorAPI sector = Global.getSector();
        if (report == null || sector == null) {
            return;
        }
        long stamp = report.getTimestamp();
        Object seen = sector.getPersistentData().get(TREASURY_MONTH_KEY);
        if (!(seen instanceof Long)) {
            // First frame with the treasury on: the month already settled predates it.
            sector.getPersistentData().put(TREASURY_MONTH_KEY, stamp);
            return;
        }
        if ((Long) seen == stamp) {
            return;
        }
        sector.getPersistentData().put(TREASURY_MONTH_KEY, stamp);
        long fee = CoopSharedTreasury.storageFee(report.getRoot() == null ? null
                : report.getRoot().getChildren().get(com.fs.starfarer.api.campaign.econ.MonthlyReport.STORAGE));
        if (fee > 0L && new CoopCreditTransfer.LiveEngine().addCredits(fee)) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop shared treasury: refunded this side's storage"
                    + " fee of " + fee + "; the host pays storage for both");
        }
        // The Galatia Academy stipend (Nexerelin pays it on every new game with the stipend on) is
        // the pair's, not each player's: the host's lands once in the pot, and this side gives its own
        // back (the deduction mirrors like any change, so the host's net from it is zero).
        long stipend = CoopSharedTreasury.stipendIncome(report.getRoot() == null ? null
                : report.getRoot().getChildren().get(com.fs.starfarer.api.campaign.econ.MonthlyReport.FLEET));
        if (stipend > 0L && new CoopCreditTransfer.LiveEngine().addCredits(-stipend)) {
            CoopLog.info(CoopCampaignReplicator.class, "Coop shared treasury: returned this side's stipend"
                    + " of " + stipend + "; the host's stipend is paid once for both");
        }
        int debt = report.getDebt();
        if (debt > 0) {
            sharedTreasury.addAdjustment(-debt, CoopWalletReason.Cause.of(CoopWalletReason.Code.MONTH, "debt"));
            report.setDebt(0);
            CoopLog.info(CoopCampaignReplicator.class, "Coop shared treasury: moved this side's month-end"
                    + " debt of " + debt + " to the shared pot (the host settles it)");
        }
    }

    /** True while the shared wallet is in force; the options page hides the gift row then. */
    public boolean sharedTreasuryRunning() {
        return treasuryRunning;
    }

    // ---- #85: what each shared-wallet change was for -----------------------------------------------

    /** Hints from the events that move the wallet; read by the treasury's next tick. */
    private final CoopWalletCauses walletCauses = new CoopWalletCauses();
    /** The settled report the month-end label last saw; 0 before the first read. */
    private long walletMonthStamp;
    /** Docked at this market's name while its dialog is open; null otherwise. */
    private String walletMarketName;

    /** The hints, for tests and the bridge. */
    CoopWalletCauses walletCauses() {
        return walletCauses;
    }

    /** Leaves a hint only while the shared wallet is in force; never throws. */
    private void noteWalletCause(CoopWalletReason.Cause cause, long expected) {
        if (!treasuryRunning || cause == null) {
            return;
        }
        walletCauses.note(cause, expected, System.currentTimeMillis());
    }

    /**
     * The month rolled over since the last frame: the next change is that month's settlement.
     * Labelled from the settled report: its costs outside the colonies are the salary line, the rest
     * of the change is colony income (or the month-end settlement, with no colonies).
     */
    private void noteWalletMonthEnd() {
        try {
            com.fs.starfarer.api.campaign.econ.MonthlyReport report = CoopColonyIncome.settledReport();
            if (report == null) {
                return;
            }
            long stamp = report.getTimestamp();
            if (walletMonthStamp == 0L || stamp == walletMonthStamp) {
                walletMonthStamp = stamp; // the first read is a month already settled
                return;
            }
            walletMonthStamp = stamp;
            com.fs.starfarer.api.campaign.econ.MonthlyReport.FDNode root = report.getRoot();
            long salaries = 0L;
            boolean colonies = false;
            if (root != null && root.getChildren() != null) {
                for (java.util.Map.Entry<String, com.fs.starfarer.api.campaign.econ.MonthlyReport.FDNode> child
                        : root.getChildren().entrySet()) {
                    com.fs.starfarer.api.campaign.econ.MonthlyReport.FDNode node = child.getValue();
                    if (node == null) {
                        continue;
                    }
                    if (com.fs.starfarer.api.campaign.econ.MonthlyReport.OUTPOSTS.equals(child.getKey())) {
                        colonies = node.getChildren() != null && !node.getChildren().isEmpty();
                    } else {
                        salaries += Math.round(node.totalUpkeep - node.totalIncome);
                    }
                }
            }
            walletCauses.noteMonthEnd(salaries, colonies, System.currentTimeMillis());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop shared wallet: could not read the month end", ex);
        }
    }

    /** What the local player is doing, for a change no event explained. Never throws. */
    private CoopWalletReason.Cause walletContext() {
        try {
            SectorAPI sector = Global.getSector();
            com.fs.starfarer.api.campaign.CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
            if (walletMarketName != null) {
                boolean trading = ui != null && ui.getCurrentCoreTab() != null;
                return CoopWalletReason.Cause.of(trading ? CoopWalletReason.Code.TRADE
                        : CoopWalletReason.Code.TALK, walletMarketName);
            }
            if (ui != null && ui.getCurrentInteractionDialog() != null) {
                com.fs.starfarer.api.campaign.SectorEntityToken target =
                        ui.getCurrentInteractionDialog().getInteractionTarget();
                return CoopWalletReason.Cause.of(CoopWalletReason.Code.TALK,
                        target == null ? "" : target.getName());
            }
        } catch (RuntimeException | LinkageError ex) {
            // no context; the change is listed without one
        }
        return null;
    }

    /** A market transaction, as a hint with the transaction's own credit value. Never throws. */
    private void noteWalletTrade(PlayerMarketTransaction transaction) {
        if (!treasuryRunning) {
            return;
        }
        try {
            long value = Math.round(transaction.getCreditValue());
            if (value == 0L) {
                return; // storage, or a swap that cost nothing: no wallet change to label
            }
            boolean paid = value < 0L;
            List<String> ships = new ArrayList<>();
            List<PlayerMarketTransaction.ShipSaleInfo> sales = paid ? transaction.getShipsBought()
                    : transaction.getShipsSold();
            if (sales != null) {
                for (PlayerMarketTransaction.ShipSaleInfo sale : sales) {
                    if (sale != null && sale.getMember() != null && sale.getMember().getHullSpec() != null) {
                        ships.add(sale.getMember().getHullSpec().getHullName());
                    }
                }
            }
            List<String> cargo = new ArrayList<>();
            com.fs.starfarer.api.campaign.CargoAPI moved = paid ? transaction.getBought() : transaction.getSold();
            if (moved != null) {
                for (com.fs.starfarer.api.campaign.CargoStackAPI stack : moved.getStacksCopy()) {
                    if (stack != null) {
                        cargo.add(stack.getDisplayName());
                    }
                }
            }
            String detail = CoopWalletReason.tradeDetail(ships, cargo, transaction.getMarket().getName());
            noteWalletCause(CoopWalletReason.Cause.of(paid ? CoopWalletReason.Code.BUY
                    : CoopWalletReason.Code.SELL, detail), value);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop shared wallet: could not label a trade", ex);
        }
    }

    /** The player-set feed threshold, {@code coop.wallet.feedThreshold}; 0 (off) when unreadable. */
    private static long walletFeedThreshold() {
        try {
            String raw = coop.config.CoopOptionsStore.system().raw(coop.config.CoopOptionsRegistry.WALLET_FEED_THRESHOLD);
            return raw == null || raw.isBlank() ? 0L : Long.parseLong(raw.trim());
        } catch (RuntimeException | LinkageError ex) {
            return 0L;
        }
    }

    /** The campaign date for a list line; "" when there is no clock. */
    private static String walletDate() {
        try {
            SectorAPI sector = Global.getSector();
            return sector == null || sector.getClock() == null ? "" : sector.getClock().getShortDate();
        } catch (RuntimeException | LinkageError ex) {
            return "";
        }
    }

    /** The treasury's journal: labels from {@link #walletCauses}, lines into {@link CoopWalletLedger}. */
    private final CoopSharedTreasury.Journal walletJournal = new CoopSharedTreasury.Journal() {
        @Override
        public List<CoopWalletReason.Part> attribute(long signed) {
            return walletCauses.attribute(signed, System.currentTimeMillis(), walletContext());
        }

        @Override
        public void recordLocal(long signed, CoopWalletReason.Cause cause) {
            String who = cause.forPartner() ? session.remoteName() : session.localName();
            CoopWalletLedger.live().add(walletDate(), who, signed, cause);
        }

        @Override
        public void recordPartner(long signed, CoopWalletReason.Cause cause) {
            String who = cause.forPartner() ? session.localName() : session.remoteName();
            CoopWalletLedger.live().add(walletDate(), who, signed, cause);
            if (cause.forPartner()) {
                return; // our own earning, banked by the partner: no news to us
            }
            String line = CoopWalletLedger.feedLine(who, signed, cause, walletFeedThreshold());
            if (!line.isEmpty()) {
                coop.ui.CoopFeed.post(line, null);
            }
        }
    };

    private void noteTreasuryDiscard(CoopMessages.Message message, String cause) {
        if (message == null || message.type() != CoopMessages.Type.CREDITS_GRANT) {
            return;
        }
        try {
            CoopMessages.CreditsGrant grant = CoopMessages.parseCreditsGrant(message);
            if (CoopSharedTreasury.isTreasuryReason(grant.reason())) {
                sharedTreasury.onDiscarded(grant.ledgerId(), cause);
            } else if (sharedXp.owns(grant.reason())) {
                sharedXp.onDiscarded(grant.ledgerId(), cause);
            } else if (sharedStoryPoints.owns(grant.reason())) {
                sharedStoryPoints.onDiscarded(grant.ledgerId(), cause);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop could not read a discarded treasury grant", ex);
        }
    }

    /** The live wallet, shared with the gift transfer's, plus the persistent merge flag. */
    private static final class TreasuryEngine implements CoopSharedTreasury.Engine {
        private final CoopCreditTransfer.LiveEngine wallet = new CoopCreditTransfer.LiveEngine();
        private final java.util.function.BooleanSupplier host;

        TreasuryEngine(java.util.function.BooleanSupplier host) {
            this.host = host;
        }

        @Override
        public long credits() {
            // Read directly rather than through LiveEngine.credits(): this keeps the float's floor and
            // this class's own NO_WALLET sentinel.
            try {
                SectorAPI sector = Global.getSector();
                com.fs.starfarer.api.campaign.CampaignFleetAPI fleet =
                        sector == null ? null : sector.getPlayerFleet();
                com.fs.starfarer.api.campaign.CargoAPI cargo = fleet == null ? null : fleet.getCargo();
                if (cargo == null || cargo.getCredits() == null) {
                    return CoopSharedTreasury.NO_WALLET;
                }
                return (long) Math.floor(cargo.getCredits().get());
            } catch (RuntimeException | LinkageError ex) {
                return CoopSharedTreasury.NO_WALLET;
            }
        }

        @Override
        public boolean addCredits(long delta) {
            return wallet.addCredits(delta);
        }

        @Override
        public boolean setValue(long value) {
            try {
                SectorAPI sector = Global.getSector();
                com.fs.starfarer.api.campaign.CampaignFleetAPI fleet =
                        sector == null ? null : sector.getPlayerFleet();
                com.fs.starfarer.api.campaign.CargoAPI cargo = fleet == null ? null : fleet.getCargo();
                if (cargo == null || cargo.getCredits() == null) {
                    return false;
                }
                cargo.getCredits().set(value);
                return true;
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Coop shared treasury: could not write " + value, ex);
                return false;
            }
        }

        @Override
        public boolean seeded() {
            try {
                SectorAPI sector = Global.getSector();
                return sector != null && Boolean.TRUE.equals(sector.getPersistentData().get(TREASURY_SEEDED_KEY));
            } catch (RuntimeException | LinkageError ex) {
                return true; // unreadable: never risk merging twice
            }
        }

        @Override
        public void markSeeded() {
            try {
                SectorAPI sector = Global.getSector();
                if (sector != null) {
                    sector.getPersistentData().put(TREASURY_SEEDED_KEY, Boolean.TRUE);
                    if (host.getAsBoolean()
                            && !sector.getPersistentData().containsKey(TREASURY_PARTNER_MERGED_KEY)) {
                        // Seeded under this protocol: the guest's merge is still to come. A save
                        // seeded before it (no key at all) merged both sides already.
                        sector.getPersistentData().put(TREASURY_PARTNER_MERGED_KEY, Boolean.FALSE);
                    }
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Coop shared treasury: could not save the merge flag", ex);
            }
        }

        @Override
        public boolean partnerMerged() {
            try {
                SectorAPI sector = Global.getSector();
                if (sector == null) {
                    return true;
                }
                Object flag = sector.getPersistentData().get(TREASURY_PARTNER_MERGED_KEY);
                if (flag instanceof Boolean) {
                    return (Boolean) flag;
                }
                // No key: either a campaign never seeded, or one seeded before this flag existed,
                // when both sides merged symmetrically and the guest's money is already in.
                return seeded();
            } catch (RuntimeException | LinkageError ex) {
                return true; // unreadable: never risk taking the guest's balance twice
            }
        }

        @Override
        public void markPartnerMerged() {
            try {
                SectorAPI sector = Global.getSector();
                if (sector != null) {
                    sector.getPersistentData().put(TREASURY_PARTNER_MERGED_KEY, Boolean.TRUE);
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Coop shared treasury: could not save the partner merge flag", ex);
            }
        }
    }

    // ---- Archon track: shared experience ----------------------------------------------------------

    /** Persistent-data key: this campaign's two players have been levelled to match once. */
    static final String XP_SEEDED_KEY = "coop.sharedXp.seeded";

    /**
     * Both players level up together while {@code coop.sharedXp} is on: every local XP gain is sent
     * to the partner and added there, and the first session brings the player behind up to the one
     * ahead. Same machinery as the treasury, under the {@code xp:} reason.
     */
    private final CoopSharedTreasury sharedXp = new CoopSharedTreasury(new XpEngine(), new CounterLink(),
            CoopSharedTreasury.XP_PREFIX, CoopSharedTreasury.FirstSession.MAX, "shared XP");

    private boolean xpRunning;

    /** Per-frame, beside the treasury. Off (the default), does nothing at all. */
    public void tickSharedXp() {
        boolean want = false;
        try {
            coop.config.CoopOptionsPolicy policy = coop.config.CoopOptionsPolicy.active();
            want = coop.config.CoopArchonMode.on(policy, coop.config.CoopOptionsRegistry.SHARED_XP);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop shared XP: could not read policy", ex);
        }
        if (!want) {
            if (xpRunning) {
                sharedXp.reset();
                xpRunning = false;
                CoopLog.info(CoopCampaignReplicator.class, "Coop shared XP stopped");
            }
            return;
        }
        if (!xpRunning) {
            xpRunning = true;
            CoopLog.info(CoopCampaignReplicator.class, "Coop shared XP running");
        }
        if (!isActive()) {
            return; // keep the baseline across a gap, as the treasury does
        }
        try {
            sharedXp.tick();
            // Both sides: whoever is ahead raises the other. Heals a player who reloaded an older
            // save (a crash, a missed checkpoint), which the once-per-campaign catch-up never sees.
            long nowMillis = System.currentTimeMillis();
            if (nowMillis - lastXpRaiseMillis >= TREASURY_SYNC_INTERVAL_MILLIS && sharedXp.sendRaise()) {
                lastXpRaiseMillis = nowMillis;
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop shared XP tick failed", ex);
        }
    }

    private long lastXpRaiseMillis;
    private long lastStoryPointSyncMillis;

    /** Set each frame by {@link #tickSharedStoryPoints}; read by {@link XpEngine}. */
    private static volatile boolean storyPointsShared;

    /** The player character's experience, plus the persistent catch-up flag. */
    private static final class XpEngine implements CoopSharedTreasury.Engine {

        @Override
        public long credits() {
            try {
                SectorAPI sector = Global.getSector();
                com.fs.starfarer.api.characters.MutableCharacterStatsAPI stats =
                        sector == null ? null : sector.getPlayerStats();
                return stats == null ? CoopSharedTreasury.NO_WALLET : stats.getXP();
            } catch (RuntimeException | LinkageError ex) {
                return CoopSharedTreasury.NO_WALLET;
            }
        }

        @Override
        public boolean addCredits(long delta) {
            try {
                SectorAPI sector = Global.getSector();
                com.fs.starfarer.api.characters.MutableCharacterStatsAPI stats =
                        sector == null ? null : sector.getPlayerStats();
                if (stats == null) {
                    return false;
                }
                if (delta > 0L) {
                    // No message, no bonus XP (the partner's gain already includes theirs), and
                    // level-ups on, so a mirrored gain levels this player up exactly as it did them.
                    int storyPointsBefore = stats.getStoryPoints();
                    stats.addXP(delta, null, false, false, true);
                    if (storyPointsShared && stats.getStoryPoints() > storyPointsBefore) {
                        // The partner's own gain already earned those story points, and the shared
                        // pool is bringing them here; keeping these too would count them twice.
                        stats.setStoryPoints(storyPointsBefore);
                    }
                } else if (delta < 0L) {
                    stats.setXP(Math.max(0L, stats.getXP() + delta));
                }
                return true;
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Coop shared XP: could not add " + delta, ex);
                return false;
            }
        }

        @Override
        public boolean seeded() {
            try {
                SectorAPI sector = Global.getSector();
                return sector != null && Boolean.TRUE.equals(sector.getPersistentData().get(XP_SEEDED_KEY));
            } catch (RuntimeException | LinkageError ex) {
                return true;
            }
        }

        @Override
        public void markSeeded() {
            try {
                SectorAPI sector = Global.getSector();
                if (sector != null) {
                    sector.getPersistentData().put(XP_SEEDED_KEY, Boolean.TRUE);
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Coop shared XP: could not save the catch-up flag", ex);
            }
        }
    }

    // ---- Archon track: the partner's officers gain experience in our battles ----------------------

    /** The battle dialog being watched: the encounter context plus the XP readings before it. */
    private Object officerXpContext;
    private long officerXpBefore = Long.MIN_VALUE;
    private long officerBonusBefore;
    private final java.util.Set<String> officerXpApplied = new java.util.LinkedHashSet<>();
    /** Issue #82: the owner's one feed line for the officer XP that landed together. */
    private final coop.combat.CoopOfficerXpNotice officerXpNotice = new coop.combat.CoopOfficerXpNotice();

    /**
     * Per-frame on the machine that fights. While a battle dialog is open, remembers its encounter
     * context and the player's XP; when the battle is over, gives each of the partner's officers the
     * share vanilla computed for them and then skipped (see {@link coop.combat.CoopPartnerOfficerXp}),
     * as one {@code oxp:} grant per ship. Runs while {@code coop.sharedXp} is on.
     *
     * @param ownerIdForEngineId maps a mirror member's engine id to the owner's own member id
     */
    public void tickPartnerOfficerXp(java.util.function.Function<String, String> ownerIdForEngineId) {
        try {
            // Issue #82: the owner hears what their officers earned, once the grants stop coming.
            long now = clock.getAsLong();
            if (officerXpNotice.ready(now)) {
                campaignMessage(officerXpNotice.take(CoopExchangeAbility.partnerName(), now));
            }
            coop.config.CoopOptionsPolicy policy = coop.config.CoopOptionsPolicy.active();
            if (!coop.config.CoopArchonMode.on(policy, coop.config.CoopOptionsRegistry.SHARED_XP)
                    || !isActive()) {
                officerXpContext = null;
                officerXpBefore = Long.MIN_VALUE;
                return;
            }
            SectorAPI sector = Global.getSector();
            com.fs.starfarer.api.campaign.CampaignFleetAPI player = sector == null ? null : sector.getPlayerFleet();
            if (player == null || sector.getPlayerStats() == null) {
                return;
            }
            com.fs.starfarer.api.campaign.InteractionDialogAPI dialog =
                    sector.getCampaignUI() == null ? null : sector.getCampaignUI().getCurrentInteractionDialog();
            Object plugin = dialog == null ? null : dialog.getPlugin();
            if (plugin instanceof com.fs.starfarer.api.impl.campaign.FleetInteractionDialogPluginImpl) {
                Object context = ((com.fs.starfarer.api.impl.campaign.FleetInteractionDialogPluginImpl) plugin).getContext();
                if (context instanceof com.fs.starfarer.api.impl.campaign.FleetEncounterContext) {
                    if (officerXpContext != context) {
                        officerXpContext = context;
                        officerXpBefore = sector.getPlayerStats().getXP();
                        officerBonusBefore = sector.getPlayerStats().getBonusXp();
                    }
                    return; // still in the dialog; vanilla hands out XP before it closes
                }
            }
            if (officerXpContext == null || officerXpBefore == Long.MIN_VALUE) {
                return;
            }
            com.fs.starfarer.api.impl.campaign.FleetEncounterContext context =
                    (com.fs.starfarer.api.impl.campaign.FleetEncounterContext) officerXpContext;
            long before = officerXpBefore;
            long bonusBefore = officerBonusBefore;
            officerXpContext = null;
            officerXpBefore = Long.MIN_VALUE;
            long battleXp = coop.combat.CoopPartnerOfficerXp.battleXp(before, sector.getPlayerStats().getXP(),
                    bonusBefore, sector.getPlayerStats().getBonusXp());
            if (battleXp <= 0L) {
                return;
            }
            com.fs.starfarer.api.campaign.FleetEncounterContextPlugin.DataForEncounterSide side = context.getDataFor(player);
            if (side == null || side.getOfficerData() == null || side.getFleetMemberDeploymentData() == null) {
                return;
            }
            java.util.Map<String, Long> shares = partnerOfficerShares(side,
                    fleet -> fleet.getMemoryWithoutUpdate() != null
                            && fleet.getMemoryWithoutUpdate().getBoolean(coop.fleet.CoopMirrorTags.PLAYER_MIRROR_TAG),
                    ownerIdForEngineId, battleXp);
            GrantLink link = new GrantLink();
            for (java.util.Map.Entry<String, Long> share : shares.entrySet()) {
                if (!link.canSend()) {
                    break;
                }
                int amount = (int) Math.min(CoopSharedTreasury.MAX_CHUNK, share.getValue());
                link.sendGrant(link.mintLedgerId(), amount, coop.combat.CoopPartnerOfficerXp.REASON_PREFIX + share.getKey());
            }
            if (!shares.isEmpty()) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop partner officer XP: battle XP " + battleXp
                        + ", sent shares for " + shares.size() + " partner officer(s)");
            }
        } catch (RuntimeException | LinkageError ex) {
            officerXpContext = null;
            officerXpBefore = Long.MIN_VALUE;
            CoopLog.warn(CoopCampaignReplicator.class, "Coop partner officer XP tick failed", ex);
        }
    }

    /**
     * The partner's officers in one side's battle record. Vanilla's {@code tallyOfficerTime} files
     * a captain under {@code getOfficerData} only when its source fleet has it as a registered
     * officer; every other captain goes under {@code getFleetMemberDeploymentData} with
     * {@code person} null. A mirror only sets captains, so the partner's officers are always in the
     * member map. Reading {@code getOfficerData} for them, as this did first, found none, so the
     * partner's officers never earned anything.
     */
    static java.util.List<coop.combat.CoopPartnerOfficerXp.Officer> partnerOfficersIn(
            com.fs.starfarer.api.campaign.FleetEncounterContextPlugin.DataForEncounterSide side,
            java.util.function.Predicate<com.fs.starfarer.api.campaign.CampaignFleetAPI> partnerMirror,
            java.util.function.Function<String, String> ownerIdForEngineId) {
        java.util.List<coop.combat.CoopPartnerOfficerXp.Officer> out = new java.util.ArrayList<>();
        if (side == null || side.getFleetMemberDeploymentData() == null) {
            return out;
        }
        for (java.util.Map.Entry<com.fs.starfarer.api.fleet.FleetMemberAPI,
                com.fs.starfarer.api.campaign.FleetEncounterContextPlugin.DataForEncounterSide.OfficerEngagementData> e
                : side.getFleetMemberDeploymentData().entrySet()) {
            com.fs.starfarer.api.fleet.FleetMemberAPI member = e.getKey();
            com.fs.starfarer.api.campaign.FleetEncounterContextPlugin.DataForEncounterSide.OfficerEngagementData oed = e.getValue();
            if (member == null || oed == null || oed.sourceFleet == null || !partnerMirror.test(oed.sourceFleet)) {
                continue;
            }
            com.fs.starfarer.api.characters.PersonAPI captain = member.getCaptain();
            if (captain == null || captain.isDefault() || captain.isPlayer()) {
                continue; // no officer, or the partner's own character in their flagship
            }
            String ownerId = ownerIdForEngineId.apply(member.getId());
            out.add(new coop.combat.CoopPartnerOfficerXp.Officer(ownerId, oed.timeDeployed));
        }
        return out;
    }

    /**
     * Each partner officer's share of {@code battleXp}, counted as vanilla would count them had
     * they been the fighting player's officers: the side's own officers plus the partner's.
     */
    static java.util.Map<String, Long> partnerOfficerShares(
            com.fs.starfarer.api.campaign.FleetEncounterContextPlugin.DataForEncounterSide side,
            java.util.function.Predicate<com.fs.starfarer.api.campaign.CampaignFleetAPI> partnerMirror,
            java.util.function.Function<String, String> ownerIdForEngineId, long battleXp) {
        java.util.List<coop.combat.CoopPartnerOfficerXp.Officer> partnerOfficers =
                partnerOfficersIn(side, partnerMirror, ownerIdForEngineId);
        if (partnerOfficers.isEmpty()) {
            return java.util.Map.of();
        }
        int own = side.getOfficerData() == null ? 0 : side.getOfficerData().size();
        return coop.combat.CoopPartnerOfficerXp.shares(partnerOfficers, side.getMaxTimeDeployed(),
                own + partnerOfficers.size(), battleXp);
    }

    /** Owner side: one of our officers earned this in the partner's battle. Once per ledger id. */
    private void applyPartnerOfficerXp(String ledgerId, int amount, String reason) {
        String memberId = coop.combat.CoopPartnerOfficerXp.memberIdOf(reason);
        if (memberId == null || amount <= 0 || ledgerId == null || !officerXpApplied.add(ledgerId)) {
            return;
        }
        while (officerXpApplied.size() > CoopSharedTreasury.LEDGER_CAPACITY) {
            java.util.Iterator<String> oldest = officerXpApplied.iterator();
            oldest.next();
            oldest.remove();
        }
        SectorAPI sector = Global.getSector();
        com.fs.starfarer.api.campaign.CampaignFleetAPI fleet = sector == null ? null : sector.getPlayerFleet();
        if (fleet == null) {
            return;
        }
        for (com.fs.starfarer.api.fleet.FleetMemberAPI member : fleet.getFleetData().getMembersListCopy()) {
            if (!memberId.equals(member.getId())) {
                continue;
            }
            com.fs.starfarer.api.characters.PersonAPI captain = member.getCaptain();
            com.fs.starfarer.api.characters.OfficerDataAPI officer =
                    captain == null || captain.isPlayer() ? null : fleet.getFleetData().getOfficerData(captain);
            if (officer == null) {
                CoopLog.info(CoopCampaignReplicator.class, "Coop partner officer XP: " + member.getShipName()
                        + " has no officer now; " + amount + " XP not applied");
                return;
            }
            officer.addXP(amount, null);
            officerXpNotice.add(captain.getNameString(), member.getShipName(), amount, clock.getAsLong());
            CoopLog.info(CoopCampaignReplicator.class, "Coop partner officer XP: " + captain.getNameString()
                    + " on " + member.getShipName() + " gained " + amount + " XP in the partner's battle");
            return;
        }
        CoopLog.info(CoopCampaignReplicator.class, "Coop partner officer XP: no ship " + memberId
                + " in this fleet (lost in the battle?); " + amount + " XP not applied");
    }

    // ---- Archon track: one story point pool ---------------------------------------------------------

    static final String SP_SEEDED_KEY = "coop.sharedStoryPoints.seeded";

    /** One story point pool while {@code coop.sharedStoryPoints} is on; the higher pool wins once. */
    private final CoopSharedTreasury sharedStoryPoints = new CoopSharedTreasury(new StoryPointEngine(),
            new CounterLink(), "sp:", CoopSharedTreasury.FirstSession.MAX, "shared story points");

    private boolean spRunning;

    /** Per-frame, beside the treasury. Off (the default), does nothing at all. */
    private final CoopFreeRespec freeRespec = new CoopFreeRespec();

    /** One best-effort line in the campaign message feed. */
    private static void campaignMessage(String text) {
        try {
            SectorAPI sector = Global.getSector();
            CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
            if (ui != null) {
                ui.addMessage(text);
            }
        } catch (RuntimeException | LinkageError ignored) {
            // a message line is never worth failing the caller over
        }
    }

    /**
     * Archon track, answer 4a: gives back the story point a vanilla skill respec costs. Runs before
     * {@link #tickSharedStoryPoints()} so a respec and its refund usually net to no message at all.
     */
    public void tickFreeRespec() {
        try {
            if (!isActive() || !coop.config.CoopArchonMode.on(coop.config.CoopOptionsPolicy.active(),
                    coop.config.CoopOptionsRegistry.FREE_RESPEC)) {
                freeRespec.reset();
                return;
            }
            SectorAPI sector = Global.getSector();
            com.fs.starfarer.api.characters.MutableCharacterStatsAPI stats =
                    sector == null ? null : sector.getPlayerStats();
            if (stats == null) {
                freeRespec.reset();
                return;
            }
            float levels = 0f;
            for (com.fs.starfarer.api.characters.MutableCharacterStatsAPI.SkillLevelAPI skill
                    : stats.getSkillsCopy()) {
                if (skill != null && skill.getSkill() != null && !skill.getSkill().isAptitudeEffect()) {
                    levels += skill.getLevel();
                }
            }
            if (freeRespec.observe(stats.getStoryPoints(), levels, stats.getPoints()) > 0) {
                stats.addStoryPoints(1);
                CoopLog.info(CoopCampaignReplicator.class,
                        "Coop free respec: gave back the story point the skill respec cost");
                campaignMessage("Skill respec was free: your story point is back");
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop free respec check failed", ex);
        }
    }

    public void tickSharedStoryPoints() {
        boolean want = false;
        try {
            want = coop.config.CoopArchonMode.on(coop.config.CoopOptionsPolicy.active(),
                    coop.config.CoopOptionsRegistry.SHARED_STORY_POINTS);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop shared story points: could not read policy", ex);
        }
        storyPointsShared = want;
        if (!want) {
            if (spRunning) {
                sharedStoryPoints.reset();
                spRunning = false;
                CoopLog.info(CoopCampaignReplicator.class, "Coop shared story points stopped");
            }
            return;
        }
        if (!spRunning) {
            spRunning = true;
            CoopLog.info(CoopCampaignReplicator.class, "Coop shared story points running");
        }
        if (!isActive()) {
            return;
        }
        try {
            sharedStoryPoints.tick();
            // One pool, so the host's count is the pool's, written to the guest like the treasury.
            long nowMillis = System.currentTimeMillis();
            if (isHost() && nowMillis - lastStoryPointSyncMillis >= TREASURY_SYNC_INTERVAL_MILLIS
                    && sharedStoryPoints.sendSync()) {
                lastStoryPointSyncMillis = nowMillis;
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCampaignReplicator.class, "Coop shared story points tick failed", ex);
        }
    }

    /** The player's unspent story points, plus the persistent catch-up flag. */
    private static final class StoryPointEngine implements CoopSharedTreasury.Engine {

        @Override
        public long credits() {
            try {
                SectorAPI sector = Global.getSector();
                return sector == null || sector.getPlayerStats() == null
                        ? CoopSharedTreasury.NO_WALLET : sector.getPlayerStats().getStoryPoints();
            } catch (RuntimeException | LinkageError ex) {
                return CoopSharedTreasury.NO_WALLET;
            }
        }

        @Override
        public boolean addCredits(long delta) {
            try {
                SectorAPI sector = Global.getSector();
                if (sector == null || sector.getPlayerStats() == null) {
                    return false;
                }
                // setStoryPoints, never addStoryPoints/spendStoryPoints: those grant bonus XP or post
                // messages, and the partner's own spend already earned whatever bonus it gives.
                long next = Math.max(0L, sector.getPlayerStats().getStoryPoints() + delta);
                sector.getPlayerStats().setStoryPoints((int) Math.min(Integer.MAX_VALUE, next));
                return true;
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Coop shared story points: could not add " + delta, ex);
                return false;
            }
        }

        @Override
        public boolean seeded() {
            try {
                SectorAPI sector = Global.getSector();
                return sector != null && Boolean.TRUE.equals(sector.getPersistentData().get(SP_SEEDED_KEY));
            } catch (RuntimeException | LinkageError ex) {
                return true;
            }
        }

        @Override
        public void markSeeded() {
            try {
                SectorAPI sector = Global.getSector();
                if (sector != null) {
                    sector.getPersistentData().put(SP_SEEDED_KEY, Boolean.TRUE);
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopCampaignReplicator.class, "Coop shared story points: could not save the flag", ex);
            }
        }
    }
}
