package coop.campaign;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Which story-quest outcomes are shared between the two games (#81), and how a memory value is
 * written on the wire. Pure: no engine calls, so the allow-list is unit-tested on its own.
 *
 * <p><b>Why memory.</b> Vanilla's story quests record what happened as memory flags: sector memory
 * ({@code $global.*} in {@code rules.csv}) and the player character's memory ({@code $player.*},
 * which is {@code getCharacterData().getMemoryWithoutUpdate()}). Later dialog, colony crises and
 * other quests read those flags and nothing else. They live in the save of the game where the quest
 * was played, so the partner's game kept asking questions the faction had already answered.
 * {@link CoopStoryOutcomeSync} copies the flags named here to the partner. The full inventory, with
 * the reason for each choice, is {@code archon-coop/research/STORY_OUTCOMES.md}.
 *
 * <p><b>Two shapes.</b>
 * <ul>
 *   <li>{@link #GLOBAL_KEYS} and {@link #PLAYER_KEYS}: single outcomes that are shared whenever they
 *       change. Kanta's protection, the Persean League membership and its House Hannan payments,
 *       the colony-crisis deals and victories, and a few world-story facts.</li>
 *   <li>{@link #FAMILIES}: one story mission each. Every sector-memory key the mission's
 *       {@code rules.csv} rows and script write starts with the mission's prefix (or is listed
 *       with it). Those keys are shared only while the mission is <em>not</em> running on the game
 *       that holds them: vanilla's {@code BaseHubMission} keeps its in-progress state under the same
 *       prefix and removes it when the mission ends, so what is left once the mission's
 *       {@link Family#refKey() reference} is gone is exactly its outcome: completed or failed, and
 *       every choice made on the way. While the mission runs on a game, that game neither sends nor
 *       takes the family's keys; a partner value that arrives then waits until it ends.</li>
 * </ul>
 *
 * <p><b>What is never shared.</b> Values that are not a boolean, number or string (mission and
 * entity references); a key ending in {@code _ref}, {@code _inProgress} or {@code _stage}; the
 * character's personal record ({@code $player.met*}, ethos and faith answers, skills): each player
 * is their own character, and only what the shared faction did is the faction's. The gate flags
 * ride {@code WORLD_DELTA(GATE_ACTIVATED)} and the commission rides {@code COMMISSION}, so they are
 * not here either.
 */
public final class CoopStoryOutcomes {

    /** The memory a key lives in. */
    public enum Scope {
        /** Sector memory, {@code $global} in rules. */
        GLOBAL("g"),
        /** The player character's memory, {@code $player} in rules. */
        PLAYER("p"),
        /**
         * A market's memory, {@code $market} in rules (#43). The key is {@code <market id>:<$key>}
         * ({@link #heldKey}); market ids are gen-time, the same on both games.
         */
        MARKET("m"),
        /**
         * An important person's memory, {@code $person} in rules (#43). The key is
         * {@code <person id>:<$key>}; story people (Kanta, Baird, ...) have fixed ids.
         */
        PERSON("q");

        private final String wire;

        Scope(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }

        /** Whether a key in this scope names its holder ({@code <id>:<$key>}). */
        public boolean held() {
            return this == MARKET || this == PERSON;
        }

        static Scope fromWire(String wire) {
            for (Scope scope : values()) {
                if (scope.wire.equals(wire)) {
                    return scope;
                }
            }
            return null;
        }
    }

    /**
     * One story mission's keys.
     *
     * @param id        the name used in logs and in the inventory
     * @param refKey    the sector-memory key vanilla sets to the running mission
     *                  ({@code setGlobalReference}); present means "running on this game"
     * @param prefixes  key prefixes, with the {@code $}
     * @param extraKeys keys the mission writes that do not carry its prefix
     */
    public record Family(String id, String refKey, List<String> prefixes, Set<String> extraKeys) {
        public Family {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(refKey, "refKey");
            prefixes = List.copyOf(prefixes);
            extraKeys = Set.copyOf(extraKeys);
        }

        /** Whether {@code key} is one of this mission's keys (before the never-shared suffixes). */
        public boolean covers(String key) {
            if (key == null) {
                return false;
            }
            if (extraKeys.contains(key)) {
                return true;
            }
            for (String prefix : prefixes) {
                if (key.startsWith(prefix)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** The wire form of "no value": the key is not set. */
    public static final String ABSENT = "-";

    /** Entity-id prefix of a {@link CoopWorldDelta.Kind#STORY_FLAG} delta. Namespaced like the commission's. */
    public static final String ENTITY_PREFIX = "coop:story:";

    /** Suffixes that mark a running mission's own state, never its outcome. */
    static final List<String> NEVER_SUFFIXES = List.of("_ref", "_inProgress", "_stage");

    /**
     * Sector-memory outcomes shared whenever they change. Each is read by rows outside the quest
     * that set it, so a partner without it saw the quest as not done.
     */
    public static final Set<String> GLOBAL_KEYS = Set.of(
            // Kanta's Den: the first meeting, and the Hamatsu handed over.
            "$didKantasDenIntro", "$gaveHamatsuToKanta",
            // The Onslaught Mk.1 and the ZGR deals around it (read by 30-odd rows).
            "$foundOneslaught", "$gaveZGRoneslaughtAccess", "$gaveZGRdwellerData",
            "$gaveZGRthreatData", "$foundZGRabyssMercs", "$foundGAabyssExpedition",
            "$firstGlamorRotanevVisitInvite",
            // One-off bar scenes that do not repeat once seen.
            "$didSDBarRaid", "$didPatherBarAssassin",
            // Siyavong and the Alpha Site threads after At the Gates.
            "$talkedtoAdonyaAfterGAATG", "$toldSiyavongAboutAlphaSite",
            "$knowSiyavongIsLookingForSyZal", "$ttBriberyContactSet");

    /**
     * Character-memory outcomes that belong to the shared faction rather than to the character:
     * deals, memberships, protection and colony-crisis results. Vanilla keeps them in
     * {@code $player} memory because solo there is one player; in co-op both players run the same
     * faction, so a deal one of them made binds both.
     */
    public static final Set<String> PLAYER_KEYS = Set.of(
            // Kanta's protection (KantaCMD gainProtection / loseProtection, A Favor for Kanta).
            "$kantaProtection", "$everHadKantaProtection", "$gavePristineNanoforgeToKanta",
            "$kantaBluffs",
            // Persean League membership and House Hannan (PerseanLeagueMembership,
            // GensHannanMachinations).
            "$isLeagueMember", "$hasGoodPLMembershipDeal", "$payingHouseHannan",
            "$leftLeagueWhenGoodDeal", "$numTimesLeftLeague", "$defeatedLeagueBlockade",
            "$defeatedLeaguePunEx", "$defeatedLeagueSDF", "$agreedToPayHouseHannanAgain",
            // Colony crises: deals made and attacks beaten (the *HostileActivityFactor classes,
            // HA_CMD, TriTachyonDeal).
            "$patherAgreement", "$patherAgreementPermanent", "$defeatedPatherExpedition",
            "$hasTriTachDeal", "$brokeTriTachDeal", "$counterRaidedTriTach",
            "$defeatedTTMercAttack", "$bribedTTMercAttack",
            "$makeDiktatDeal", "$brokeDiktatDeal", "$defeatedDiktatAttack",
            "$defeatedHegemony", "$hegemonyInspectionAttempts", "$hegemonyInspectionsDefeated",
            "$defeatedLargePirateRaid",
            "$defeatedLuddicChurchExpedition", "$madeImmigrationDealWithLuddicChurch",
            "$brokeLuddicChurchDeal", "$excommunicatedFromChurch",
            // Unlocks: dweller weapons from shrouded substrate, and the planetkiller turned in.
            "$canMakeDwellerWeapons", "$turnedInPlanetkiller", "$turnedInPlanetkillerToKnights");

    /** The story missions whose outcomes are shared once the mission is over. */
    public static final List<Family> FAMILIES = List.of(
            // Galatia Academy. A guest cannot start these (CoopStoryChainGate), so they flow host to
            // guest; the guest's later dialog then knows how the chain went.
            family("gaIntro", "$gaIntro_ref", List.of("$gaIntro_"), Set.of()),
            family("gaIntro2", "$gaIntro2_ref", List.of("$gaIntro2"), Set.of()),
            family("gaTTB", "$gaTTB_ref", List.of("$gaTTB_"), Set.of("$bairdWillTalk")),
            family("gaTTS", "$gaTTS_ref", List.of("$gaTTS_"), Set.of()),
            family("gaKA", "$gaKA_ref", List.of("$gaKA_"), Set.of("$foundGargoyle", "$metArroyo")),
            family("gaFC", "$gaFC_ref", List.of("$gaFC_"), Set.of("$foundCoureuse")),
            family("gaPZ", "$gaPZ_ref", List.of("$gaPZ_"),
                    Set.of("$foundHamatsu", "$bairdToldPlayerToKeepZig", "$metCallisto")),
            family("gaATG", "$gaATG_ref", List.of("$gaATG_"),
                    Set.of("$murderedCloneLoke", "$numGatesScanned")),
            family("gaDHO", "$gaDHO_ref", List.of("$gaDHO_"), Set.of()),
            family("gaTJ", "$gaTJ_ref", List.of("$gaTJ_"), Set.of()),
            family("gaBA", "$gaBA_ref", List.of("$gaBA_"), Set.of()),
            family("gaRR", "$gaRR_ref", List.of("$gaRR_"), Set.of()),
            family("gaOp", "$gaOp_ref", List.of("$gaOp_"), Set.of()),
            family("gaCO", "$gaCO_ref", List.of("$gaCO_"), Set.of()),
            family("gaVIP", "$gaVIP_ref", List.of("$gaVIP_"), Set.of()),
            family("gaDA", "$gaDA_ref", List.of("$gaDA_"), Set.of()),
            family("gaData", "$gaData_ref", List.of("$gaData_"), Set.of()),
            family("gaProbe", "$gaProbe_ref", List.of("$gaProbe_"), Set.of()),
            family("gaRH", "$gaRH_ref", List.of("$gaRH_"), Set.of()),
            // The Luddic arc.
            family("lpp", "$lpp_ref", List.of("$lpp_"),
                    Set.of("$jangalaProtestIncident", "$jaspisMadeOffer")),
            family("lke", "$lke_ref", List.of("$lke"),
                    Set.of("$angeredDardanKato", "$askedVirensToSetUpCottonMeeting", "$shotVirens",
                            "$sedgeSmashedTea")),
            family("bffi", "$bffi_ref", List.of("$bffi_", "$bfin_", "$BFFI", "$bornanew"),
                    Set.of("$jethroName")),
            family("locrlf", "$locrlf_ref", List.of("$locrlf_"), Set.of()),
            // The Usurpers (the Sindrian Diktat arc).
            family("sdtu", "$sdtu_ref", List.of("$sdtu", "$SDTU_"),
                    Set.of("$gotHyderTrust", "$knowsMacarioThinksAndradaIrrelevant",
                            "$toldARCplayerHatesSD", "$toldARCplayerIsARC", "$toldARCplayerIsLuddic",
                            "$toldARCplayerIsSiyavong", "$toldMUAplayerIsSiyavong")),
            // Recover a Planetkiller.
            family("pk", "$pk_ref", List.of("$pk_", "$pkCache"),
                    Set.of("$discoveredSentinel", "$leftCrewOnSentinel", "$gavePKtoDiktat",
                            "$soldPKtoDiktat", "$soldPKtoDiktatForExecutor", "$toldAboutSentinel",
                            "$tookInfirmFromSentinel", "$deliveredInfirmFromSentinel",
                            "$gotSentinelCrewBack", "$preparingExecutor",
                            "$toldPathWillGiveThemPK")),
            // A New Hope, Sword of Eventide, A Favor for Kanta, and the two secret-outpost jobs.
            family("anh", "$anh_ref", List.of("$anh_"), Set.of()),
            family("soe", "$soe_ref", List.of("$soe_"), Set.of()),
            family("affk", "$affk_ref", List.of("$affk_"), Set.of()),
            family("rsom", "$rsom_ref", List.of("$rsom_"), Set.of()),
            family("rdsm", "$rdsm_ref", List.of("$rdsm_"), Set.of()));

    private CoopStoryOutcomes() {
    }

    private static Family family(String id, String refKey, List<String> prefixes,
                                 Set<String> extraKeys) {
        return new Family(id, refKey, prefixes, extraKeys);
    }

    /**
     * The story mission {@code key} belongs to, or null. Sector memory has families, and so do
     * market and person memory (#43), where only a family's keys are shared; the player's memory
     * has none.
     */
    public static Family familyOf(Scope scope, String key) {
        if (scope == null || scope == Scope.PLAYER || key == null) {
            return null;
        }
        String memoryKey = scope.held() ? memoryKey(key) : key;
        if (memoryKey == null) {
            return null;
        }
        for (Family family : FAMILIES) {
            if (family.covers(memoryKey)) {
                return family;
            }
        }
        return null;
    }

    /** A market or person key: {@code <holder id>:<$key>}. */
    public static String heldKey(String holderId, String memoryKey) {
        return holderId + ":" + memoryKey;
    }

    /**
     * The holder id of a market or person key, or null when it is not one. The split is at the
     * first {@code :$}: memory keys start with {@code $}, and ids never hold one.
     */
    public static String holderId(String heldKey) {
        int at = heldKey == null ? -1 : heldKey.indexOf(":$");
        return at <= 0 ? null : heldKey.substring(0, at);
    }

    /** The memory key of a market or person key, or null when it is not one. */
    public static String memoryKey(String heldKey) {
        int at = heldKey == null ? -1 : heldKey.indexOf(":$");
        if (at <= 0 || heldKey.length() < at + 3) {
            return null;
        }
        return heldKey.substring(at + 1);
    }

    /** Whether {@code key} in {@code scope} is a shared story outcome: the whole allow-list. */
    public static boolean allowed(Scope scope, String key) {
        if (scope == null || key == null) {
            return false;
        }
        if (scope.held()) {
            String memoryKey = memoryKey(key);
            return memoryKey != null && allowed(Scope.GLOBAL, memoryKey)
                    && !GLOBAL_KEYS.contains(memoryKey) && familyOf(scope, key) != null;
        }
        if (!key.startsWith("$") || key.length() < 2) {
            return false;
        }
        for (String suffix : NEVER_SUFFIXES) {
            if (key.endsWith(suffix)) {
                return false;
            }
        }
        return switch (scope) {
            case PLAYER -> PLAYER_KEYS.contains(key);
            case GLOBAL -> GLOBAL_KEYS.contains(key) || familyOf(scope, key) != null;
            case MARKET, PERSON -> false;
        };
    }

    // ---- Wire form ---------------------------------------------------------------------------

    /** The delta's entity id for one key: {@code coop:story:<g|p|m|q>:<key>}. */
    public static String entityId(Scope scope, String key) {
        return ENTITY_PREFIX + scope.wire() + ":" + key;
    }

    /** A parsed entity id. */
    public record Ref(Scope scope, String key) {
    }

    /** The scope and key behind an entity id, or null when it is not a story id. */
    public static Ref parseEntityId(String entityId) {
        if (entityId == null || !entityId.startsWith(ENTITY_PREFIX)) {
            return null;
        }
        String rest = entityId.substring(ENTITY_PREFIX.length());
        int colon = rest.indexOf(':');
        if (colon <= 0 || colon == rest.length() - 1) {
            return null;
        }
        Scope scope = Scope.fromWire(rest.substring(0, colon));
        return scope == null ? null : new Ref(scope, rest.substring(colon + 1));
    }

    /**
     * A memory value in wire form, or null when it is not one this channel carries. Booleans,
     * numbers and strings only: anything else in memory is an object reference (a mission, an
     * entity, a person) that names something on this game alone.
     */
    public static String encodeValue(Object value) {
        if (value == null) {
            return ABSENT;
        }
        if (value instanceof Boolean b) {
            return "b:" + b;
        }
        if (value instanceof Integer i) {
            return "i:" + i;
        }
        if (value instanceof Long l) {
            return "l:" + l;
        }
        if (value instanceof Float f) {
            return "f:" + f;
        }
        if (value instanceof Double d) {
            return "d:" + d;
        }
        if (value instanceof String s) {
            return "s:" + s;
        }
        return null;
    }

    /**
     * The value behind a wire form: null for {@link #ABSENT}.
     *
     * @throws IllegalArgumentException for a form {@link #encodeValue} never writes
     */
    public static Object decodeValue(String encoded) {
        if (encoded == null || ABSENT.equals(encoded)) {
            return null;
        }
        if (encoded.length() < 2 || encoded.charAt(1) != ':') {
            throw new IllegalArgumentException("Not a story value: " + encoded);
        }
        String body = encoded.substring(2);
        return switch (encoded.charAt(0)) {
            case 'b' -> Boolean.parseBoolean(body);
            case 'i' -> Integer.parseInt(body);
            case 'l' -> Long.parseLong(body);
            case 'f' -> Float.parseFloat(body);
            case 'd' -> Double.parseDouble(body);
            case 's' -> body;
            default -> throw new IllegalArgumentException("Not a story value: " + encoded);
        };
    }

    /**
     * One change of one key: it was {@code prev} and is now {@code next} on the game that sends it,
     * with {@code next}'s remaining expiry in days (0 for none). {@code prev} is what lets the host
     * tell a change the guest made from a stale guest value: see
     * {@link CoopStoryOutcomeSync#receive}.
     */
    public record Change(Scope scope, String key, String prev, String next, float expireDays) {
        public Change {
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(key, "key");
            prev = prev == null ? ABSENT : prev;
            next = next == null ? ABSENT : next;
            expireDays = Float.isFinite(expireDays) && expireDays > 0f ? expireDays : 0f;
        }

        public String entityId() {
            return CoopStoryOutcomes.entityId(scope, key);
        }

        /** {@code prev|next|expire}, escaped by {@link CoopDelimited}. */
        public String payload() {
            return CoopDelimited.field(prev) + "|" + CoopDelimited.field(next) + "|"
                    + (expireDays > 0f ? Float.toString(expireDays) : "0");
        }

        /** The change a delta carries, or null when the delta is not a well-formed story change. */
        public static Change decode(String entityId, String payload) {
            Ref ref = parseEntityId(entityId);
            if (ref == null || payload == null) {
                return null;
            }
            List<String> fields = CoopDelimited.split(payload);
            if (fields.size() != 3) {
                return null;
            }
            try {
                decodeValue(fields.get(0));
                decodeValue(fields.get(1));
                return new Change(ref.scope(), ref.key(), fields.get(0), fields.get(1),
                        Float.parseFloat(fields.get(2)));
            } catch (IllegalArgumentException ex) {
                return null;
            }
        }

        @Override
        public String toString() {
            return scope.name().toLowerCase(Locale.ROOT) + "." + key + " " + prev + " -> " + next
                    + (expireDays > 0f ? " (expires in " + expireDays + " days)" : "");
        }
    }
}
