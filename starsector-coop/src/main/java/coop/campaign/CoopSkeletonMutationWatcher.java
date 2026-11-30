package coop.campaign;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure decision half of the Phase 13 skeleton-mutation capture: a client polls the pollable skeleton
 * mutations (campaign-objective ownership, story-gate activation, and since Phase 12c planet survey
 * levels and ruins exploration) and this class decides which of them changed since the last poll.
 * The replicator supplies the engine readings and turns the returned flips into {@code WORLD_DELTA}
 * broadcasts. Every one of them is polled on both roles, because either player produces them and the
 * flip has to reach the other side.
 *
 * <p><b>Why survey is a poll too.</b> {@code SurveyLevel} is one shared field per market with five
 * mutation paths — the survey dialog panel, the {@code remote_survey} ability
 * ({@code abilities/RemoteSurveyAbility.java:98}), system-entry SEEN marking
 * ({@code CoreScript.markSystemAsEntered:441-443}), salvaged survey-data caches
 * ({@code SurveyDataSpecial.java:160}, which can target a planet a couple of light-years away) and
 * story rulecmds — and only the first has any listener at all. A sector-wide poll is the only
 * capture that covers all five. Same for {@code $ruinsExplored}, which rules.csv sets directly.
 *
 * <p><b>Why a poll.</b> Objective ownership flips come out of the host's war sim
 * ({@code WarSimScript.processStarSystem} &rarr; {@code Objectives.control}, api_src
 * {@code command/WarSimScript.java:144-186} and {@code rulecmd/salvage/Objectives.java:290-322}).
 * There <em>is</em> an {@code ObjectiveEventListener.reportObjectiveChangedHands} hook, but its only
 * core implementor is {@code WarSimScript} itself — the sim the guest suppresses — so a poll over the
 * gen-time objective entities is both simpler and a superset (it also catches ownership set by
 * dialog capture or by any mod). Gates have no event at all: {@code GateEntityPlugin.advance} latches
 * its private {@code madeActive} field from {@code canUseGates() && isScanned(entity)}
 * ({@code GateEntityPlugin.java:274-284}), so the poll reads the underlying flags instead.
 *
 * <p><b>Why gates run on both roles.</b> They used to be host-only, on the reasoning that the
 * guest's producers were all suppressed sims. That is true of the war sim, but not of the gate
 * <em>scan</em>: it is a plain rules.csv dialog option the guest runs locally, so a guest scan stayed
 * guest-local forever. Both roles polling is safe because every gate write is set-only and monotone
 * (see {@link #decideGate}) and because the applying side records the payload in the delta ledger
 * before its own next poll reads it back, so an echo resolves to the value already recorded and
 * emits nothing.
 *
 * <p><b>Seeding.</b> The first diff after a session starts records the baseline silently — the two
 * clients start from the same deterministic skeleton, so reporting the whole sector as "changed"
 * would be pure noise. Gates are the one exception: a gate already in a non-default state at seed
 * time <em>is</em> reported, because a gate scanned before the session began (Galatia, via the
 * academy questline) is exactly the state a joining guest is missing. Objectives have no comparable
 * "default", and there are hundreds of them, so their seed pass stays silent.
 *
 * <p>Salvage sites (beaten guardians, the repaired hypershunt, the opened cryosleeper) are the
 * second exception, and go further: a site this watcher has not seen always counts as default, so the
 * caller feeds only the few sites that are not, and the first poll reports them (see
 * {@link #diffSiteStates}).
 *
 * <p>Entities that appear after the baseline is seeded are recorded silently as well: a war-sim
 * <em>built</em> objective is a brand-new entity whose engine id is minted per client and therefore
 * would never resolve on the other side. Only gen-time entities that change state are reported.
 */
public final class CoopSkeletonMutationWatcher {

    /** One reportable state change: the entity's id and its new state payload. */
    public record Flip(String entityId, String state) {
        public Flip {
            entityId = Objects.requireNonNull(entityId, "entityId");
            state = state == null ? "" : state;
        }
    }

    /** Decoded {@link #encodeGateState} payload. */
    public record GateState(boolean scanned, boolean gatesActive, boolean canUseGates,
                            boolean canScanGates) {
    }

    /** A gate nobody has scanned, in a campaign where gates are not active: nothing to report. */
    public static final String DEFAULT_GATE_STATE = encodeGateState(false, false, false, false);

    /** Decoded {@link #encodeSiteState} payload. */
    public record SiteState(boolean defendersDefeated, boolean usable) {
    }

    /**
     * Vanilla's entity-memory flag for "this site's guardians were beaten", set by
     * {@code SalvageDefenderInteraction} on an outright win (api_src
     * {@code rulecmd/salvage/SalvageDefenderInteraction.java:110-113}) and read by
     * {@code SalvageGenFromSeed} before it rolls defenders (line 405).
     */
    public static final String SITE_DEFEATED_FLAG = "$defenderFleetDefeated";

    /**
     * Vanilla's entity-memory flag for a site brought online: rules.csv sets it when the hypershunt
     * is repaired ({@code cTapRepairSel}) and when the cryosleeper is first opened after its
     * guardian ({@code cryo_infoText}). {@code PopulationAndInfrastructure} and {@code Cryorevival}
     * read it for the colony bonuses, and {@code CoronalTapParticleScript} for the tap's effect.
     */
    public static final String SITE_USABLE_FLAG = "$usable";

    /** A site nobody has beaten or repaired: the state every site starts in. */
    public static final String DEFAULT_SITE_STATE = encodeSiteState(false, false);

    /**
     * Vanilla's market-memory flag for "somebody has already salvaged this planet's ruins", set by
     * the {@code salRuins_postSalvagePerform} rules.csv command and read by mission generation
     * ({@code HubMissionWithSearch.java:752}, {@code Misc.java:2905/5881}). There is no
     * {@code MemFlags} constant for it in the API — vanilla uses the raw string everywhere.
     */
    public static final String RUINS_EXPLORED_FLAG = "$ruinsExplored";

    private final Map<String, String> objectiveOwners = new LinkedHashMap<>();
    private final Map<String, String> gateStates = new LinkedHashMap<>();
    private final Map<String, String> surveyLevels = new LinkedHashMap<>();
    private final Map<String, String> ruinsExplored = new LinkedHashMap<>();
    private final Map<String, String> siteStates = new LinkedHashMap<>();
    private final Map<String, String> objectiveStates = new LinkedHashMap<>();
    private boolean objectivesSeeded;
    private boolean gatesSeeded;
    private boolean surveyLevelsSeeded;
    private boolean ruinsSeeded;

    /**
     * Diffs {@code entityId -> owning faction id} against the remembered map. Returns one flip per
     * objective whose owner actually changed; the seeding pass returns nothing.
     */
    public List<Flip> diffObjectiveOwners(Map<String, String> current) {
        List<Flip> flips = diff(objectiveOwners, current, objectivesSeeded, null);
        objectivesSeeded = true;
        return flips;
    }

    /**
     * Diffs {@code entityId -> } {@link #encodeGateState} against the remembered map. On the seeding
     * pass only gates already in a non-default state are reported (see the class note).
     */
    public List<Flip> diffGateStates(Map<String, String> current) {
        List<Flip> flips = diff(gateStates, current, gatesSeeded, DEFAULT_GATE_STATE);
        gatesSeeded = true;
        return flips;
    }

    /**
     * Diffs {@code planetId -> } {@code MarketAPI.SurveyLevel} name against the remembered map. Seeds
     * silently: a fresh sector has hundreds of planets, all at the level deterministic worldgen gave
     * both clients, and reporting that as "changed" would put ~800 deltas on the wire at every
     * session start. Every planet is present from the first poll (planets are gen-time), so a level
     * that rises later is still caught.
     */
    public List<Flip> diffSurveyLevels(Map<String, String> current) {
        List<Flip> flips = diff(surveyLevels, current, surveyLevelsSeeded, null);
        surveyLevelsSeeded = true;
        return flips;
    }

    /**
     * Diffs {@code planetId -> "true"/"false"} ({@link #RUINS_EXPLORED_FLAG}) against the remembered
     * map. Same silent seeding as the survey levels, and for the same reason: the caller feeds every
     * ruins-bearing planet on every pass, explored or not, so the flip is a value change on an entry
     * that has been in the baseline since the first poll.
     */
    public List<Flip> diffRuinsExplored(Map<String, String> current) {
        List<Flip> flips = diff(ruinsExplored, current, ruinsSeeded, null);
        ruinsSeeded = true;
        return flips;
    }

    /**
     * Diffs {@code siteId -> } {@link #encodeSiteState} against the remembered map. Unlike every other
     * diff here, a site this watcher has not seen is always taken to have been in the default state,
     * seeded or not, so the caller may feed only the sites that are <em>not</em> default (a handful
     * out of the sector's thousand-odd salvage sites). That also makes the first poll report a site
     * beaten or repaired before the session began, which is what a partner whose save never heard of
     * it is missing, exactly as with gates.
     */
    public List<Flip> diffSiteStates(Map<String, String> current) {
        return diff(siteStates, current, false, DEFAULT_SITE_STATE);
    }

    /**
     * #18: diffs {@code objectiveId -> } {@link #encodeObjectiveState} against the remembered map.
     * The caller feeds every objective on every pass; one this watcher has not seen counts as
     * default, so the first poll reports a hack or reset made before the session, and a hack that
     * expires is reported as its return to default.
     */
    public List<Flip> diffObjectiveStates(Map<String, String> current) {
        return diff(objectiveStates, current, false, DEFAULT_OBJECTIVE_STATE);
    }

    /** An objective's hack and factory-reset flags, the payload of {@code OBJECTIVE_STATE}. */
    public record ObjectiveState(boolean hacked, boolean reset) {
    }

    /** Vanilla's objective-memory flags ({@code BaseCampaignObjectivePlugin.HACKED} / {@code RESET}). */
    public static final String OBJECTIVE_HACKED_FLAG = "$cob_hacked";
    public static final String OBJECTIVE_RESET_FLAG = "$cob_reset";

    public static String encodeObjectiveState(boolean hacked, boolean reset) {
        return hacked + "," + reset;
    }

    public static final String DEFAULT_OBJECTIVE_STATE = encodeObjectiveState(false, false);

    public static ObjectiveState decodeObjectiveState(String payload) {
        String[] parts = payload == null ? new String[0] : payload.trim().split(",", -1);
        if (parts.length != 2) {
            throw new IllegalArgumentException("Objective state needs 2 fields: " + payload);
        }
        return new ObjectiveState(Boolean.parseBoolean(parts[0]), Boolean.parseBoolean(parts[1]));
    }

    /**
     * @param seedBaseline the value a not-yet-seen entity is assumed to have held, or {@code null} to
     *                     treat every not-yet-seen entity as silently new.
     */
    private static List<Flip> diff(Map<String, String> baseline, Map<String, String> current,
                                   boolean seeded, String seedBaseline) {
        Objects.requireNonNull(current, "current");
        List<Flip> flips = new ArrayList<>();
        for (Map.Entry<String, String> entry : current.entrySet()) {
            String entityId = entry.getKey();
            String state = entry.getValue() == null ? "" : entry.getValue();
            String previous = baseline.get(entityId);
            if (previous == null && !seeded) {
                // Seeding pass: only a state that differs from the known default is worth reporting.
                previous = seedBaseline;
            }
            if (previous != null && !previous.equals(state)) {
                flips.add(new Flip(entityId, state));
            }
        }
        // Entities that vanished (system unloaded, objective destroyed) leave the baseline without
        // reporting: their disappearance is not an ownership change.
        baseline.keySet().retainAll(current.keySet());
        baseline.putAll(current);
        return flips;
    }

    /** Forgets every baseline so the next poll re-seeds silently (session end / reconnect). */
    public void clear() {
        objectiveOwners.clear();
        gateStates.clear();
        surveyLevels.clear();
        ruinsExplored.clear();
        siteStates.clear();
        objectiveStates.clear();
        objectivesSeeded = false;
        gatesSeeded = false;
        surveyLevelsSeeded = false;
        ruinsSeeded = false;
    }

    /** Last owner this watcher recorded for an objective, or {@code null}. Tests + diagnostics. */
    public String objectiveOwner(String entityId) {
        return objectiveOwners.get(entityId);
    }

    /** Last gate state this watcher recorded, or {@code null}. Tests + diagnostics. */
    public String gateState(String entityId) {
        return gateStates.get(entityId);
    }

    /** Last survey level this watcher recorded for a planet, or {@code null}. Tests + diagnostics. */
    public String surveyLevel(String planetId) {
        return surveyLevels.get(planetId);
    }

    /** Last {@code $ruinsExplored} value this watcher recorded, or {@code null}. Tests + diagnostics. */
    public String ruinsExplored(String planetId) {
        return ruinsExplored.get(planetId);
    }

    /** Last site state this watcher recorded, or {@code null} for a default site. Tests + diagnostics. */
    public String siteState(String siteId) {
        return siteStates.get(siteId);
    }

    // ---- Guest-apply decisions ----------------------------------------------------------------
    //
    // Pure: the replicator reads the engine, asks these what to do, and performs only the writes
    // they ask for. Every one of them is idempotent by construction — re-applying the same delta
    // resolves to a skip, which is what makes the host's echo rebroadcast harmless even if it were
    // to slip past the ledger.

    /** What a guest should do with an incoming {@link CoopWorldDelta.Kind#DECIV}. */
    public enum DecivDecision {
        DECIVILIZE,
        /**
         * No such market in the economy. Also the already-applied case: vanilla's
         * {@code decivilize()} ends with {@code getEconomy().removeMarket(market)}, so a market that
         * already went through this is gone from the lookup.
         */
        SKIP_UNKNOWN_MARKET,
        SKIP_ALREADY_DECIVILIZED,
        /** A market with no primary entity would NPE inside vanilla's routine. */
        SKIP_NO_PRIMARY_ENTITY
    }

    public static DecivDecision decideDeciv(boolean marketInEconomy, boolean alreadyDecivilized,
                                            boolean hasPrimaryEntity) {
        if (!marketInEconomy) {
            return DecivDecision.SKIP_UNKNOWN_MARKET;
        }
        if (alreadyDecivilized) {
            return DecivDecision.SKIP_ALREADY_DECIVILIZED;
        }
        if (!hasPrimaryEntity) {
            return DecivDecision.SKIP_NO_PRIMARY_ENTITY;
        }
        return DecivDecision.DECIVILIZE;
    }

    /**
     * Whether an objective's faction actually needs setting. False for a blank payload and for a
     * delta that names the faction the objective already flies — the idempotent re-apply case.
     */
    public static boolean shouldSetObjectiveFaction(String currentFactionId, String newFactionId) {
        if (newFactionId == null) {
            return false;
        }
        String target = newFactionId.trim();
        return !target.isEmpty() && !target.equals(currentFactionId);
    }

    /** The writes a {@link CoopWorldDelta.Kind#GATE_ACTIVATED} still needs, given local state. */
    public record GateApply(boolean setGatesActive, boolean setCanUseGates, boolean setScanned,
                            boolean setCanScanGates) {
        public boolean isNoOp() {
            return !setGatesActive && !setCanUseGates && !setScanned && !setCanScanGates;
        }
    }

    /**
     * Flags are set, never unset. Two reasons, and both matter more now that the poll runs on both
     * roles: clearing a flag the peer set from its own Janus device would take a working gate away
     * from it, and monotone set-only writes are what make two independently polling clients
     * <em>converge</em> — each apply moves the local state towards the union of both, so neither
     * side can produce a payload that talks the other back down into an endless flip-flop.
     */
    public static GateApply decideGate(GateState desired, boolean gatesActiveNow,
                                       boolean canUseGatesNow, boolean scannedNow,
                                       boolean canScanGatesNow) {
        Objects.requireNonNull(desired, "desired");
        return new GateApply(
                desired.gatesActive() && !gatesActiveNow,
                desired.canUseGates() && !canUseGatesNow,
                desired.scanned() && !scannedNow,
                desired.canScanGates() && !canScanGatesNow);
    }

    /** The writes a {@link CoopWorldDelta.Kind#SITE_STATE} still needs, given local state. */
    public record SiteApply(boolean setDefeated, boolean setUsable) {
        public boolean isNoOp() {
            return !setDefeated && !setUsable;
        }
    }

    /**
     * Set-only, like the gates and for the same two reasons: neither flag ever goes back in vanilla,
     * and a union is what lets two independently polling engines converge. A delta that would only
     * clear a flag asks for nothing.
     */
    public static SiteApply decideSite(SiteState desired, boolean defeatedNow, boolean usableNow) {
        Objects.requireNonNull(desired, "desired");
        return new SiteApply(desired.defendersDefeated() && !defeatedNow,
                desired.usable() && !usableNow);
    }

    // ---- Payload encodings --------------------------------------------------------------------
    //
    // The envelope parser is flat (no JSON arrays), so every payload here is a single delimited
    // string riding CoopWorldDelta.newStateJson.

    /**
     * {@code scanned|gatesActive|canUseGates|canScanGates}. The three globals are sector-memory flags
     * ({@code GateEntityPlugin.GATES_ACTIVE} / {@code PLAYER_CAN_USE_GATES} / {@code CAN_SCAN_GATES},
     * api_src {@code GateEntityPlugin.java:40-42}) and are repeated on every gate record so each
     * delta is self-contained — the peer can apply one packet and be correct.
     *
     * <p>{@code canScanGates} is the guest's whole reason for being able to scan anything.
     * rules.csv gates the "Scan the Gate" option on {@code $global.canScanGates}
     * ({@code gateOpenDialogCanScan1} / {@code gateScanOpt}), vanilla only ever sets it from the
     * host's own questline, and nothing else in the mod syncs it — so before this rode along, a guest
     * could only ever use gates the host had already scanned. Riding it on the per-gate payload
     * rather than on its own kind means a flip in it reports itself through every gate record with no
     * new wire kind and no new poll.
     */
    public static String encodeGateState(boolean scanned, boolean gatesActive, boolean canUseGates,
                                         boolean canScanGates) {
        return scanned + "|" + gatesActive + "|" + canUseGates + "|" + canScanGates;
    }

    /** Tolerant of a missing trailing field, so a short payload decodes as "flag not set". */
    public static GateState decodeGateState(String payload) {
        List<String> fields = CoopDelimited.split(CoopDelimited.normalize(payload));
        return new GateState(
                fields.size() > 0 && Boolean.parseBoolean(fields.get(0)),
                fields.size() > 1 && Boolean.parseBoolean(fields.get(1)),
                fields.size() > 2 && Boolean.parseBoolean(fields.get(2)),
                fields.size() > 3 && Boolean.parseBoolean(fields.get(3)));
    }

    /** {@code defendersDefeated|usable}. */
    public static String encodeSiteState(boolean defendersDefeated, boolean usable) {
        return defendersDefeated + "|" + usable;
    }

    /** Tolerant of a missing trailing field, so a short payload decodes as "flag not set". */
    public static SiteState decodeSiteState(String payload) {
        List<String> fields = CoopDelimited.split(CoopDelimited.normalize(payload));
        return new SiteState(
                fields.size() > 0 && Boolean.parseBoolean(fields.get(0)),
                fields.size() > 1 && Boolean.parseBoolean(fields.get(1)));
    }

    /** Separates the {@code fullDestroy} flag from the occurrence stamp. */
    private static final char DECIV_SEP = '#';

    /** {@code fullDestroy} — the one parameter of {@code DecivTracker.decivilize} that changes the outcome. */
    public static String encodeDeciv(boolean fullDestroy) {
        return Boolean.toString(fullDestroy);
    }

    /**
     * As {@link #encodeDeciv(boolean)}, plus the campaign timestamp the deciv happened at.
     *
     * <p>Decivilization is an <em>event</em>, not a state, and a market id can carry more than one of
     * them in a session: vanilla re-uses the planet's gen-time market object when a colony is founded,
     * so a colony that decivilizes, is re-founded on the same planet and decivilizes again produces
     * two deltas with the same {@code (kind, entityId)}. The stamp makes the second one a distinct
     * payload, which is what the latest-wins ledger keys on.
     *
     * <p>The campaign timestamp rather than a counter, deliberately: it separates two events months
     * apart while reading <em>identical</em> for a repeat report of the same one, so the host's echo
     * rebroadcast and a same-frame double fire of the vanilla listener are both still deduped.
     */
    public static String encodeDeciv(boolean fullDestroy, long campaignTimestamp) {
        return fullDestroy + String.valueOf(DECIV_SEP) + campaignTimestamp;
    }

    /** Reads the flag out of either payload form; the occurrence stamp is ledger-only. */
    public static boolean decodeDecivFullDestroy(String payload) {
        String text = CoopDelimited.normalize(payload).trim();
        int sep = text.indexOf(DECIV_SEP);
        return Boolean.parseBoolean(sep < 0 ? text : text.substring(0, sep));
    }
}
