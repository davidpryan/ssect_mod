package coop.campaign;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static coop.util.CoopText.requireText;

/**
 * The single guest&rarr;host channel for any guest-driven interaction that mutates shared / world /
 * host-owned-fleet state (Phase 12).
 *
 * <p>When either player salvages or explores a world entity (derelict, ruin, debris field, cargo
 * pod, domain probe, research station, sensor-ghost cache), the interacting client resolves it
 * locally via vanilla and keeps the loot in its own per-player cargo (same rule as the solo fighter
 * keeping combat spoils). It then sends a {@code WORLD_DELTA} reporting the entity's consumed/looted
 * state. The host integrates it into authoritative world state and re-broadcasts; every client
 * applies it idempotently so the entity is consumed on <em>both</em> clients and cannot be re-looted
 * by the other. Loot RNG is per-player and need not match (it only fills the actor's cargo), so no
 * determinism fork is needed.
 *
 * <p>The same channel carries stable-location construction — comm relay / nav buoy / sensor array,
 * which ride {@link Kind#SPAWN} rather than the never-wired {@link Kind#CONSTRUCT} — rare
 * shared-world dialog mutations ({@link Kind#PARLEY}: spend SP to make a fleet leave, etc.), and
 * generic consumption ({@link Kind#CONSUME}). Anything not explicitly wired relies on the host
 * self-healing rebroadcast backstop.
 *
 * <p>Phase 13 adds the three skeleton mutations its runtime-content inventory found beyond what
 * Phases 9/12 already replicate: {@link Kind#DECIV}, {@link Kind#OBJECTIVE_OWNERSHIP}, and
 * {@link Kind#GATE_ACTIVATED}. Only {@link Kind#DECIV} is host&rarr;guest
 * ({@link Kind#hostOnly() host-only}): the host owns the deciv sim, and nothing on a guest may
 * delete a colony out of the authoritative world unasked. {@link Kind#OBJECTIVE_OWNERSHIP} is
 * bidirectional since Phase 12c (a guest can capture an objective through its own local dialog) and
 * {@link Kind#GATE_ACTIVATED} became bidirectional when guest gate scanning landed (the guest scans
 * gates in its own dialog, and the {@code $canScanGates} global that unlocks the option rides the
 * same payload host&rarr;guest). All three are captured by {@link CoopSkeletonMutationWatcher} plus a
 * colony-deciv listener.
 *
 * <p>Phase 12c adds two more world-state values to the same poll, both bidirectional because either
 * player produces them: {@link Kind#SURVEY} (a planet's survey level) and
 * {@link Kind#RUINS_EXPLORED}.
 */
public record CoopWorldDelta(String entityId, Kind kind, boolean consumed,
                             String newStateJson, String actingPlayerId) {

    public enum Kind {
        SALVAGE,
        EXPLORE,
        CONSUME,
        /**
         * Reserved and unused. Stable-location construction turned out to need exactly what
         * {@link #SPAWN} already carries — a coop-assigned id, a spec, a position — plus a faction,
         * an orbit and the id of the stable location it consumed, so it was cheaper to widen that
         * payload than to grow a second materializer. Kept as a wire constant so an older peer's
         * delta still parses rather than throwing out of {@code valueOf}.
         */
        CONSTRUCT,
        PARLEY,
        /**
         * A world entity came into existence at runtime and must be materialized on the other client
         * (Phase 12d). Today that means player-created cargo pods — jettisoned cargo, or cargo left
         * in stable orbit — which are how two players hand each other anything at all, v1 having no
         * direct trade UI. The details ride {@link #newStateJson} as a {@link CoopWorldEntitySpawn}.
         *
         * <p>Player <b>constructions</b> ride this kind too: the makeshift comm relay / nav buoy /
         * sensor array {@code Objectives.build} puts on a stable location, and the fresh stable
         * location {@code Objectives.salvage} puts back when one is disassembled. Same reason as the
         * pods — vanilla builds them with {@code addCustomEntity(null, ...)} — and the payload
         * carries the faction, the orbit, and the stable location the build consumed.
         *
         * <p>Unlike every other kind, the {@code entityId} here is <em>coop-assigned</em> rather than
         * an engine id: {@code Misc.addCargoPods} calls {@code addCustomEntity(null, ...)}, so the
         * engine mints an id independently on each client and they never match.
         *
         * <p>Bidirectional: either player builds, and the host applies a guest's construction and
         * rebroadcasts it.
         */
        SPAWN,
        /**
         * A market on the host decivilized (Phase 13). {@code entityId} is the market id;
         * {@link #newStateJson} carries {@code fullDestroy} and the campaign timestamp. Host-only
         * capture, months-to-years cadence. The guest reproduces the vanilla outcome by calling the
         * same public static {@code DecivTracker.decivilize} the host's tracker called.
         *
         * <p>Latest-wins, and the timestamp is why: this is an event rather than a state, and
         * the set-based {@code (kind, entityId)} key latched it for the whole session. Vanilla re-uses
         * the planet's gen-time market object when a colony is founded, so a market that decivilizes,
         * is re-founded and decivilizes again produced a second delta that the host dropped before
         * sending — leaving the guest with a live colony the host no longer has, and nothing later to
         * repair it. See {@code CoopSkeletonMutationWatcher.encodeDeciv(boolean, long)}.
         */
        DECIV,
        /**
         * A campaign objective (comm relay / nav buoy / sensor array) changed hands (Phase 13).
         * {@code entityId} is the objective's engine id — objectives are gen-time entities, so the id
         * matches across clients — and {@link #newStateJson} is the new owning faction id.
         *
         * <p>The only skeleton kind that travels both ways: the host's war sim produces most flips,
         * but the guest can also capture an objective through its own local interaction dialog, so
         * since Phase 12c both roles poll for it and report upward/outward on this kind.
         *
         * <p>{@link #latestWins() Latest-wins}: ownership oscillates (A&rarr;B&rarr;A), which a
         * set-based (kind, entity) key would swallow after the first flip.
         */
        OBJECTIVE_OWNERSHIP,
        /**
         * A story gate's activation state changed on the host (Phase 13). {@code entityId} is the
         * gate's gen-time engine id; {@link #newStateJson} is a
         * {@link CoopSkeletonMutationWatcher#encodeGateState gate-state} triple carrying the gate's
         * own {@code $gateScanned} flag plus the two sector-global gate flags.
         *
         * <p>{@link #latestWins() Latest-wins}: activation arrives in two steps (a gate is scanned
         * first, gates become usable later), so the second step must not be deduped away.
         */
        GATE_ACTIVATED,
        /**
         * A planet's {@code SurveyLevel} rose (Phase 12c). {@code entityId} is the planet's gen-time
         * engine id, so it matches across clients; {@link #newStateJson} is the
         * {@code MarketAPI.SurveyLevel} constant name.
         *
         * <p>Bidirectional: both players survey, and the level is one shared per-market field with no
         * event on four of its five mutation paths, so both roles poll for it.
         *
         * <p>{@link #latestWins() Latest-wins}: the level climbs in steps
         * (SEEN&rarr;PRELIMINARY&rarr;FULL) and a set-based (kind, entity) key would swallow every
         * step after the first, freezing the peer on the first level it heard about.
         */
        SURVEY,
        /**
         * A planet's ruins were salvaged (Phase 12c): the {@code $ruinsExplored} market-memory flag
         * that vanilla's {@code salRuins_postSalvagePerform} rule sets locally and never replicates.
         * {@code entityId} is the planet's gen-time engine id, payload {@code "true"}.
         *
         * <p><b>Not</b> latest-wins, deliberately: this is a single one-way flip
         * (false&rarr;true, never back), so the set-based (kind, entity) key is exactly right and
         * cheaper. Either dedup would behave identically here — the payload never varies.
         */
        RUINS_EXPLORED,
        /**
         * A market's storage submarket was unlocked (Phase 32): either player paid vanilla's
         * one-time 5000-credit fee, and the locker is shared, so it opens on both engines.
         * {@code entityId} is the market id, payload {@code "true"}.
         *
         * <p>Bidirectional — the fee is paid inside whichever player's dock dialog, and
         * {@link CoopStorageUnlockSync} polls for it on both roles.
         *
         * <p><b>Not</b> latest-wins, deliberately, and the payload constant is what makes that
         * right: this is a single one-way flip (locked&rarr;open, never back — vanilla has no
         * re-lock), so the set-based (kind, entity) key is exactly the dedup this wants and it also
         * kills the host's session-start baseline resend for a market the receiver already knows
         * about.
         */
        STORAGE_UNLOCK,
        /**
         * The player's faction commission changed (Phase 32). {@code entityId} is the constant
         * {@link CoopCommissionSync#ENTITY_ID} — there is one commission per campaign, not one per
         * world entity — and the payload is the faction id, or the empty string for "no commission".
         *
         * <p>{@link #hostOnly() Host-only}: the commission is signed, paid and terminated on the
         * host, and the guest mirrors only the memory flag vanilla's military-submarket access check
         * reads. A guest that originated one would be claiming a commission nobody signed.
         *
         * <p>{@link #latestWins() Latest-wins}: a commission is taken, ended, and taken again with
         * the same faction later, so the value returns to one it already held and a set-based key
         * would freeze the guest on the first faction it ever heard about.
         */
        COMMISSION,
        /** Saved exploration flags of one recipe-bearing abyssal entity. Bidirectional. */
        ENCOUNTER_STATE,
        /**
         * A market changed hands (Archon track, {@code coop.nexerelinCompat}). {@code entityId} is the
         * market id of a fingerprinted market (not hidden, in a permanent system), and the payload is
         * the new owning faction id. Captured by {@code coop.compat.nex.CoopMarketOwnershipSync}.
         *
         * <p>Bidirectional, with a host-side rule instead of {@link #hostOnly()}: the host's sims
         * (Nexerelin invasions, rebellions, diplomacy) produce most flips, but a guest can capture a
         * market through its own local invasion dialog. The host admits a guest flip only when the new
         * owner is the player's faction or the player's commission, and answers any other guest flip
         * with the owner it holds, so a guest-local sim leak is undone rather than adopted.
         *
         * <p>{@link #latestWins() Latest-wins}: a market goes A&rarr;B&rarr;A as a war swings.
         */
        MARKET_OWNER,
        /**
         * A market's size changed on the host (Archon track, {@code coop.nexerelinCompat}): Nexerelin
         * grows and shrinks NPC markets, which vanilla never does. Payload is the new size.
         * {@link #hostOnly() Host-only}: the guest's growth sim is removed, and a raid's size loss
         * already reaches the host as a {@code RAID_RESULT}.
         *
         * <p>{@link #latestWins() Latest-wins}: sizes go up and come back down.
         */
        MARKET_SIZE,
        /**
         * An NPC faction founded a colony on the host (Archon track, {@code coop.nexerelinCompat}).
         * Payload is a {@code CoopColonySync.Event} encoding of the finished market, the same blob
         * {@code COLONY_FOUNDED} carries for a player colony. {@link #hostOnly() Host-only}: the
         * guest's colony-expedition sim is removed.
         *
         * <p>{@link #latestWins() Latest-wins}: the payload's event id is unique per founding, so a
         * planet colonized, lost to decivilization and colonized again is applied both times.
         */
        MARKET_CREATED,
        /**
         * A salvage site's lasting state: its guardians were beaten ({@code $defenderFleetDefeated})
         * or it was brought online ({@code $usable}, the repaired hypershunt and the cryosleeper).
         * {@code entityId} is the site's gen-time engine id (or coop id), and the payload is a
         * {@link CoopSkeletonMutationWatcher#encodeSiteState site-state} pair. Polled by both roles
         * in the skeleton poll, because either player fights the guardians and pays for the repair.
         *
         * <p>Without it each engine kept its own copy: the partner met the same guardians again (and
         * took their loot again), could pay the hypershunt's repair a second time, and the colony
         * bonuses that read {@code $usable} worked on one game only.
         *
         * <p>{@link #latestWins() Latest-wins}: the pair rises in two steps (beaten, then repaired),
         * and the apply is a set-only union, so the two polls converge.
         */
        SITE_STATE,
        /**
         * Either way (#94): a player destroyed one of the world's own station fleets on its game,
         * and the other game's copy has to go down too. Station fleets are never mirrored: each game
         * keeps the station it generated, so the battle result names nothing the other side knows.
         * {@code entityId} is a {@link CoopStationKills.Kill#entityId() station key}:
         * {@code market:<host market id>} for a market's orbital station (the other game disrupts
         * its station industry through vanilla's own listener) or {@code fleet:<fleet id>} for a
         * station with no market, such as a Remnant nexus (the other game despawns it as destroyed
         * in battle). The payload carries the system, faction and hull as a fallback match and the
         * kill's game time, so two kills of one station months apart are two deltas.
         *
         * <p>Hidden pirate and Pather bases are not here: {@code CoopBaseAuthority} owns them (#95), and
         * a hidden market is never keyed.
         *
         * <p>{@link #latestWins() Latest-wins} on the payload, so each kill applies once and the
         * host's echo is a no-op. Not host-only: the guest reports its kills, the host its own and
         * any its NPC fleets made.
         */
        STATION_DESTROYED,
        /**
         * Guest&rarr;host: the guest's own conversation with its copy of a host NPC fleet ended
         * something vanilla tracks on the fleet itself, and the host's real fleet has to follow. Today
         * that is a ship in distress helped or sent off ({@code undistress}), crew taken off it
         * ({@code crew|taken|enough}), and a distress-call responder that has given its help
         * ({@code unrespond}). {@code entityId} is the host fleet's id, which is the mirror's
         * {@code $coopNpcFleetId}. See {@code coop.fleet.CoopFleetTalk}.
         *
         * <p>Only the guest produces it: the host's own conversations act on the real fleet directly.
         * The host's rebroadcast is a no-op on the guest, whose mirror follows the host's flags.
         *
         * <p>{@link #latestWins() Latest-wins}, so each distinct outcome for a fleet applies once.
         */
        FLEET_TALK,
        /**
         * Guest&rarr;host (#95): the guest destroyed its mirror of one of the host's hidden pirate or
         * Luddic Path bases. {@code entityId} is the <em>host's</em> market id for that base, the one
         * the host sent in its {@code BASE_SET}; the payload is the base's
         * {@link CoopBaseRecord#identityKey() identity} for the logs only. The host runs vanilla's own
         * kill path on its real base once ({@code CoopBaseAuthority.applyPartnerKill}), and its next
         * {@code BASE_SET} leaves the base out.
         *
         * <p>Keyed by market id and never by system: a base the host builds later in the same system
         * mints a new market id, so a late or replayed report can never name it.
         *
         * <p>Neither latest-wins nor host-only: one kill per market id, and only the guest produces
         * it (the host's own kill is vanilla's). The host's rebroadcast is a no-op on the guest.
         */
        BASE_DESTROYED,
        /**
         * A story-quest outcome (#81): one memory key that {@link CoopStoryOutcomes} allows changed on
         * the sending game. {@code entityId} is {@link CoopStoryOutcomes#entityId}
         * ({@code coop:story:<g|p>:<key>}) and the payload is a {@link CoopStoryOutcomes.Change}
         * {@code prev|next|expire}.
         *
         * <p>Both ways, host-authoritative: the host applies a guest change only when it still holds
         * the guest's {@code prev}, and otherwise answers with its own value
         * ({@link CoopStoryOutcomeSync#receive}). {@link #latestWins() Latest-wins} on the payload,
         * so a key that changes back and forth applies each change once.
         */
        STORY_FLAG,
        /**
         * Both ways (#17): a debris field was salvaged (the Scavenge ability) on the sending game.
         * Vanilla leaves the field in place and only lowers {@code params.density}, which scales
         * every later salvage, so before this the partner's copy stayed full. {@code entityId} is
         * the field's engine id (worldgen fields match across games) and the payload is the new
         * density, three decimals. The apply is min-wins.
         *
         * <p>{@link #latestWins() Latest-wins}: each salvage lowers the value again.
         */
        DEBRIS_STATE,
        /**
         * Both ways (#16): a cargo pod a player only partly emptied, added cargo to, or stabilized.
         * Vanilla keeps such a pod, so before this only the acting player's copy changed and the
         * partner could take the same items again. {@code entityId} is the pod's consume key (its
         * coop id for a replicated pod, else its worldgen engine id), and the payload is a whole
         * {@link CoopPodState}. The host applies a guest's report and rebroadcasts it.
         *
         * <p>{@link #latestWins() Latest-wins}: a pod's contents can return to an earlier state.
         */
        POD_STATE;

        /**
         * Whether the {@link Ledger} should dedup this kind by <em>payload</em> rather than by the
         * plain (kind, entity) pair. True for the Phase 13 kinds whose state is a value that can
         * change repeatedly — including changing back to a value it already held.
         */
        public boolean latestWins() {
            if (this == STORY_FLAG || this == DEBRIS_STATE || this == POD_STATE) {
                return true;
            }
            return this == OBJECTIVE_OWNERSHIP || this == GATE_ACTIVATED || this == SURVEY
                    || this == DECIV || this == COMMISSION || this == ENCOUNTER_STATE
                    || this == MARKET_OWNER || this == MARKET_SIZE || this == MARKET_CREATED
                    || this == SITE_STATE || this == FLEET_TALK || this == STATION_DESTROYED;
        }

        /**
         * Whether only the host may originate this kind, i.e. the host must refuse it when it
         * arrives from a peer.
         *
         * <p>{@link #DECIV}: it deletes a colony out of the authoritative world, it has no
         * legitimate guest producer (the deciv capture is host-gated and the guest's deciv sim is
         * suppressed), and the guest's own saturation bombardment already reaches the host as a
         * {@code RAID_RESULT} that re-drives the transition there.
         *
         * <p>{@link #COMMISSION}: the commission is the host's — it is signed on the host, the host
         * pays its salary and posts its bounties, and the guest only mirrors the memory flag. A
         * guest-originated one could only be an echo of what the host just told it, or a desync.
         *
         * <p>{@link #MARKET_SIZE} and {@link #MARKET_CREATED}: the guest's Nexerelin growth and
         * colony sims are removed, so a guest-originated one is a leak.
         *
         * <p>Guests are trusted friends, so this is not a security boundary — it is the check that
         * keeps a modified or desynced jar from silently erasing a colony, and it costs one enum
         * test per delta.
         */
        public boolean hostOnly() {
            return this == DECIV || this == COMMISSION || this == MARKET_SIZE || this == MARKET_CREATED;
        }
    }

    public CoopWorldDelta {
        entityId = requireText(entityId, "entityId");
        kind = Objects.requireNonNull(kind, "kind");
        newStateJson = newStateJson == null ? "" : newStateJson;
        actingPlayerId = CoopDelimited.normalize(actingPlayerId);
    }

    /**
     * Idempotent record of which world entities have been consumed, so re-applying the same
     * {@code WORLD_DELTA} (host rebroadcast, duplicate packet, both-clients apply) is a no-op and an
     * already-consumed entity can never be looted twice.
     */
    public static final class Ledger {
        /** Consumed entities, keyed by raw entity id (the pre-12b scheme — do not migrate). */
        private final Set<String> consumedEntityIds = new HashSet<>();
        /**
         * Non-consuming deltas (CONSTRUCT/PARLEY), keyed {@code KIND:entityId} so a CONSTRUCT on
         * entity X neither blocks nor is blocked by a later CONSUME on the same X.
         */
        private final Set<String> appliedNonConsuming = new HashSet<>();
        /**
         * Last applied payload for the {@link Kind#latestWins() latest-wins} kinds, keyed
         * {@code KIND:entityId}. These describe a <em>value</em> (who owns this relay, is this gate
         * usable) rather than a one-shot event, and the value can return to one it already held: a
         * comm relay flips Hegemony&rarr;pirate&rarr;Hegemony as the war sim swings, and a set-based
         * key would block every flip after the first, freezing the guest on a stale owner forever.
         * Comparing against the last payload instead applies each genuinely new state exactly once
         * while still absorbing the host's verbatim echo rebroadcast.
         */
        private final Map<String, String> latestState = new HashMap<>();

        /**
         * Applies a delta. Returns {@code true} only the first time a given delta is seen — for a
         * consuming delta that means the first time the entity is marked consumed, for a
         * latest-wins delta the first time that (kind, entity) carries this particular payload, and
         * for any other non-consuming delta (CONSTRUCT/PARLEY) the first time that (kind, entity)
         * pair arrives. Every later apply returns {@code false} (already handled: no double-loot, no
         * re-consume, and no double-apply of the host's echo rebroadcast).
         */
        public boolean apply(CoopWorldDelta delta) {
            Objects.requireNonNull(delta, "delta");
            if (!delta.consumed()) {
                // Kind-prefixed: previously these were never recorded at all, so the host's echo
                // rebroadcast came back to the originator looking like a first apply. Harmless while
                // only consumed=true deltas touched the engine; a real double-apply the moment a
                // CONSTRUCT effect (comm relay placement) is wired in.
                if (consumedEntityIds.contains(delta.entityId())) {
                    return false;
                }
                String key = delta.kind().name() + ":" + delta.entityId();
                if (delta.kind().latestWins()) {
                    String previous = latestState.put(key, delta.newStateJson());
                    return !Objects.equals(previous, delta.newStateJson());
                }
                return appliedNonConsuming.add(key);
            }
            return consumedEntityIds.add(delta.entityId());
        }

        /** Last payload applied for a latest-wins (kind, entity) pair, or {@code null}. */
        public String latestState(Kind kind, String entityId) {
            return latestState.get(Objects.requireNonNull(kind, "kind").name() + ":"
                    + requireText(entityId, "entityId"));
        }

        public boolean isConsumed(String entityId) {
            return consumedEntityIds.contains(requireText(entityId, "entityId"));
        }

        public int size() {
            return consumedEntityIds.size();
        }

        public void clear() {
            consumedEntityIds.clear();
            appliedNonConsuming.clear();
            latestState.clear();
        }
    }
}
