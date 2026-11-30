package coop.config;

import coop.util.CoopDebug;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Phase 28 milestone 1: the single typed schema for every player-facing {@code coop.*} setting.
 *
 * <p>Governing principle, from the plan: <b>expose preferences, never correctness</b>. Anything the
 * sync design depends on - cadences, gate semantics, fingerprint checks - is deliberately absent,
 * and {@link #notConfigurable()} records that list by name so it cannot erode one knob at a time.
 *
 * <p>The registry is pure data plus validation. It touches no engine class, so it loads and tests
 * without a running game; {@link CoopOptionsStore} is the half that reads files. Entries for options
 * whose owning phase has not built yet ship <em>inert</em>: the schema is here (so the shipped
 * defaults file, and later the options page, are complete), but nothing reads them until that phase
 * wires its key.
 *
 * <h2>Tiers</h2>
 * <ul>
 *   <li>{@link Tier#LAUNCH} - per-client, read before any session exists. File stack plus {@code -D}
 *   only; the title screen has no API, so there is no pre-campaign UI, ever.</li>
 *   <li>{@link Tier#POLICY} - host-authoritative gameplay rules. A value in the launch stack only
 *   <em>seeds</em> a new campaign; from then on {@link CoopOptionsPolicy} holds them in the
 *   campaign's own save and broadcasts them to the guest.</li>
 *   <li>{@link Tier#CLIENT} - local presentation preferences, never synced.</li>
 * </ul>
 */
public final class CoopOptionsRegistry {

    private CoopOptionsRegistry() {
    }

    /** Where an option lives and who owns its value. See the class javadoc. */
    public enum Tier {
        LAUNCH,
        POLICY,
        CLIENT
    }

    /**
     * When a changed value starts counting - the machine-readable half of {@code appliesAt}.
     *
     * <p>The rule the whole phase rests on: <b>nothing applies retroactively</b>. A consumer reads
     * {@link CoopOptionsPolicy#applied(String)}, never the pending value, and calls
     * {@link CoopOptionsPolicy#advanceBoundary(String)} at the moment named here - which is what
     * stops a mid-screen {@code coop.pause.*} flip from yanking the pause out from under a
     * screen the guest already has open.
     *
     * <p>{@link #IMMEDIATE} means there is no boundary to wait for: pending and applied are the same
     * value, and the policy promotes it on the spot.
     */
    public enum ApplyBoundary {
        /** Takes effect the moment it changes (presentation, and the Phase 25 pause strictness). */
        IMMEDIATE,
        /** The next time a vanilla core tab / dialog / menu opens or closes. */
        NEXT_SCREEN_TOGGLE,
        /** The next connection attempt - including "next launch", which is a connection attempt. */
        NEXT_CONNECTION,
        /** The next link drop, i.e. the next time a grace window opens. */
        NEXT_DROP,
        /** The next battle result to divide (Phase 22). */
        NEXT_BATTLE_RESULT,
        /** The next monthly income tick (Phase 24). */
        NEXT_MONTH_TICK,
        /** The next colony founding (Phase 24). */
        NEXT_COLONIZATION
    }

    /** How a raw string is validated. */
    public enum Type {
        BOOL,
        INT,
        STRING,
        ENUM
    }

    /**
     * The outcome of validating one raw value: always a usable {@link #value()}, plus a
     * {@link #warning()} when the raw input had to be clamped or discarded. Callers log the warning
     * once per key and carry on - a typo in a settings file must never stop the game from starting.
     */
    public record Coercion(String value, String warning) {
        public Coercion {
            Objects.requireNonNull(value, "value");
        }

        /** True when the raw value was accepted as-is (modulo trimming and enum canonicalisation). */
        public boolean clean() {
            return warning == null;
        }
    }

    /**
     * One schema entry.
     *
     * @param key           the {@code coop.*} name, identical as a JVM property and as a JSON field
     * @param type          validation kind
     * @param tier          where the value lives
     * @param defaultValue  the value used when no layer supplies one; {@code ""} means "unset"
     * @param allowsEmpty   whether an explicit empty value is meaningful (an unset host port, no
     *                      password) rather than a mistake
     * @param dOnly         {@code true} for the keys that stay {@code -D}-only forever: one-shot
     *                      consent gestures whose friction is the feature, and debug escape hatches
     *                      that must not be discoverable as ordinary settings. Such a key is never
     *                      in the shipped defaults file (see {@link #fileBackedOptions()}), never on
     *                      the in-game options page, and {@code CoopOptionsStore.writeOverrides}
     *                      refuses it - but since Phase 31 it <em>is</em> readable from the
     *                      launcher-written user file through
     *                      {@link CoopOptionsStore#rawOneShot(String)}, which is the only seam that
     *                      may do so and explains why.
     * @param min           inclusive lower bound for {@link Type#INT}
     * @param max           inclusive upper bound for {@link Type#INT}
     * @param allowedValues canonical values for {@link Type#ENUM}, matched case-insensitively
     * @param owner         the phase that owns the behaviour behind the key
     * @param appliesAt     the apply boundary in words, for the file and the page
     * @param boundary      the same boundary the policy layer enforces; see {@link ApplyBoundary}
     * @param description   one line for the shipped defaults file and the options page
     */
    public record Option(String key, Type type, Tier tier, String defaultValue, boolean allowsEmpty,
                         boolean dOnly, int min, int max, List<String> allowedValues,
                         String owner, String appliesAt, ApplyBoundary boundary, String description) {

        public Option {
            Objects.requireNonNull(boundary, "boundary");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(tier, "tier");
            Objects.requireNonNull(defaultValue, "defaultValue");
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(appliesAt, "appliesAt");
            Objects.requireNonNull(description, "description");
            allowedValues = allowedValues == null ? List.of() : List.copyOf(allowedValues);
            if (type == Type.ENUM && allowedValues.isEmpty()) {
                throw new IllegalArgumentException(key + ": an ENUM option needs allowed values");
            }
            if (type == Type.INT && min > max) {
                throw new IllegalArgumentException(key + ": min " + min + " > max " + max);
            }
        }

        /**
         * Validates one raw value from any layer. Never throws and never returns null: an
         * out-of-range integer clamps to the nearest bound, anything else unusable falls back to
         * {@link #defaultValue()}, and either way the reason comes back in
         * {@link Coercion#warning()}.
         *
         * <p>A blank value is read as "not set" rather than as a bad value, because that is what an
         * empty field in a JSON file or a bare {@code -Dcoop.password=} actually means.
         */
        public Coercion coerce(String raw) {
            if (raw == null) {
                return new Coercion(defaultValue, null);
            }
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) {
                return new Coercion(allowsEmpty ? "" : defaultValue, null);
            }
            switch (type) {
                case BOOL:
                    if (trimmed.equalsIgnoreCase("true")) {
                        return new Coercion("true", null);
                    }
                    if (trimmed.equalsIgnoreCase("false")) {
                        return new Coercion("false", null);
                    }
                    return new Coercion(defaultValue,
                            key + "=" + trimmed + " is not true or false; using " + describeDefault());
                case INT: {
                    int parsed;
                    try {
                        parsed = Integer.parseInt(trimmed);
                    } catch (NumberFormatException ex) {
                        return new Coercion(defaultValue,
                                key + "=" + trimmed + " is not an integer; using " + describeDefault());
                    }
                    if (parsed < min) {
                        return new Coercion(String.valueOf(min),
                                key + "=" + parsed + " is below the minimum " + min
                                        + "; clamped to " + min);
                    }
                    if (parsed > max) {
                        return new Coercion(String.valueOf(max),
                                key + "=" + parsed + " is above the maximum " + max
                                        + "; clamped to " + max);
                    }
                    return new Coercion(String.valueOf(parsed), null);
                }
                case ENUM:
                    for (String allowed : allowedValues) {
                        if (allowed.equalsIgnoreCase(trimmed)) {
                            return new Coercion(allowed, null);
                        }
                    }
                    return new Coercion(defaultValue, key + "=" + trimmed + " is not one of "
                            + String.join("/", allowedValues) + "; using " + describeDefault());
                case STRING:
                default:
                    return new Coercion(trimmed, null);
            }
        }

        private String describeDefault() {
            return defaultValue.isEmpty() ? "the default (unset)" : defaultValue;
        }

        /** Human-readable type plus constraints, for the shipped file's comments. */
        public String constraintText() {
            switch (type) {
                case BOOL:
                    return "true|false";
                case INT:
                    return "integer " + min + ".." + max;
                case ENUM:
                    return String.join("|", allowedValues);
                case STRING:
                default:
                    return "text";
            }
        }
    }

    /** One entry of the correctness list: a knob that deliberately does not exist. */
    public record NotConfigurable(String name, String reason) {
        public NotConfigurable {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(reason, "reason");
        }
    }

    // ---- launch / connection -----------------------------------------------------------------

    public static final String HOST_PORT = "coop.hostPort";
    public static final String CONNECT_HOST = "coop.connectHost";
    public static final String CONNECT_PORT = "coop.connectPort";
    public static final String PORT_MAPPING = "coop.portMapping";
    public static final String PASSWORD = "coop.password";
    public static final String PLAYER_NAME = "coop.playerName";

    // ---- host policy -------------------------------------------------------------------------

    public static final String MAX_GUESTS = "coop.maxGuests";
    public static final String RECONNECT_GRACE_SECONDS = "coop.reconnectGraceSeconds";
    /** #115: real minutes between the host's co-op safety saves ({@code coop.save.CoopSafetySave}); 0 is off. */
    public static final String SAFETY_SAVE_MINUTES = "coop.safetySaveMinutes";
    public static final String ALLOW_GUEST_PAUSE = "coop.allowGuestPause";
    /**
     * Issue #146: the master switch for whether a player's menus pause the partner's game. Off, no
     * menu pauses anyone except a market dialog; on, each switch below decides for its own kind of
     * screen. Read through {@code coop.time.CoopPauseSituations}; the table behind the defaults is
     * {@code docs/PAUSE_SITUATIONS.md} (issue #145).
     */
    public static final String PAUSE_PARTNER_MENUS = "coop.pause.partnerMenus";
    /** Personal screens: intel, map, cargo, fleet, refit, character, codex, the in-game menu. */
    public static final String PAUSE_PERSONAL_SCREENS = "coop.pause.personalScreens";
    /** Quick actions: jump points, warning beacons, confirmation and ability popups. */
    public static final String PAUSE_QUICK_ACTIONS = "coop.pause.quickActions";
    /** Every other interaction dialog: planets, derelicts, NPC fleets, stations that are not markets. */
    public static final String PAUSE_ENTITY_DIALOGS = "coop.pause.entityDialogs";
    /** The colony management screen. */
    public static final String PAUSE_COLONY_SCREEN = "coop.pause.colonyScreen";
    /** The Listen in copy of the partner's conversation. */
    public static final String PAUSE_LISTEN_IN = "coop.pause.listenIn";
    public static final String ALLOW_MID_SESSION_JOIN = "coop.allowMidSessionJoin";
    public static final String LOOT_SPLIT = "coop.lootSplit";
    public static final String INCOME_SPLIT = "coop.incomeSplit";
    public static final String GUEST_COLONIZATION_CONSENT = "coop.guestColonizationConsent";
    /** Archon track: one wallet for both players. Read by {@code CoopSharedTreasury}. */
    public static final String SHARED_TREASURY = "coop.sharedTreasury";
    /** Archon track: one switch for every shared-faction rule (see {@link CoopArchonMode}). */
    public static final String ARCHON_MODE = "coop.archonMode";
    /** Archon track: one story point pool for both players. */
    public static final String SHARED_STORY_POINTS = "coop.sharedStoryPoints";
    /** Archon track: the vanilla skill respec gives back the story point it costs. */
    public static final String FREE_RESPEC = "coop.freeRespec";
    /** Archon track: how close Follow Partner keeps the fleet, in campaign units. */
    public static final String FOLLOW_DISTANCE = "coop.followDistance";
    /** Archon track: both players' experience is mirrored, so they level up together. */
    public static final String SHARED_XP = "coop.sharedXp";
    /** Archon track: offer to recover ships lost fighting alongside the partner. */
    public static final String ALLY_RECOVERY = "coop.allyRecovery";
    /** Archon track: saved ship designs (the refit screen's saved variants) are the same on both games. */
    public static final String SHARED_DESIGNS = "coop.sharedDesigns";
    /**
     * Archon track: one set of known blueprints (ships, weapons, fighters, industries, hull mods),
     * with the Doctrine and Blueprints screen's priority and auto-enable flags.
     */
    public static final String SHARED_BLUEPRINTS = "coop.sharedBlueprints";
    /** Archon track: one custom production order book, produced once, by the host. */
    public static final String SHARED_PRODUCTION = "coop.sharedProduction";
    /** Archon track: one roster of colony administrators, and who governs which colony. */
    public static final String SHARED_ADMINS = "coop.sharedAdmins";
    /** Archon track: how the partner commands their own ships in a joint battle (coop.joint). */
    public static final String JOINT_MODE = "coop.joint.mode";
    /** Archon track: what partner orders cost in command points. */
    public static final String JOINT_CP = "coop.joint.cp";
    /** Archon track, experimental: the fighting player commands the partner's ships in a joint battle. */
    public static final String JOINT_COMMAND = "coop.jointCommand";
    /**
     * Issue #51, experimental: friendly host fleets near the guest (patrols, task forces, a support
     * fleet) can join the guest's own battles on the guest's game; the guest reports their losses
     * with its battle result and the host applies them once, holding the real fleets in place until
     * then. Read by {@code coop.combat.CoopGuestBattleAllies} and
     * {@code coop.combat.CoopPartnerBattleAllyHold}. Off until its live checks pass.
     */
    public static final String FRIENDLY_FLEETS_JOIN_GUEST_BATTLES = "coop.friendlyFleetsJoinGuestBattles";
    /**
     * Archon track: Nexerelin support. Market owners, sizes and new NPC colonies are copied from the
     * host, the guest stops running Nexerelin's world sims, and mirrors pulled into a battle are put
     * back out. Read by {@code coop.compat.nex.CoopNexCompat}.
     */
    public static final String NEXERELIN_COMPAT = "coop.nexerelinCompat";
    /**
     * Archon track: shared missions. Each game sends the missions, bounties and story steps its own
     * player holds ({@code MISSION_SET}), the partner sees them on its intel screen, and the host
     * credits its missions for the partner's battles against its fleets ({@code coop.missions}).
     */
    public static final String SHARED_MISSIONS = "coop.sharedMissions";
    /**
     * Archon track, issue #140: shared intel. Every other intel entry a player's game holds (reports,
     * events, discoveries, deals, Nexerelin's entries) shows on the partner's intel screen as a
     * read-only copy, once, riding {@code MISSION_SET}'s {@code intel} field
     * ({@code coop.missions.CoopIntelShareRules}).
     */
    public static final String SHARED_INTEL = "coop.sharedIntel";
    /**
     * Archon track: quests and bounties for the guest. The guest keeps the fleets its own missions
     * spawn instead of sweeping them, and the host shows them as mirrors
     * ({@code coop.compat.quests.CoopGuestQuestFleetSync}). The host also shares its vanilla person
     * bounties, and a guest kill of a bounty target pays through the host's bounty
     * ({@code coop.campaign.CoopBountyAuthority}).
     */
    public static final String GUEST_QUESTS = "coop.guestQuests";
    /**
     * Archon track: faction relations the guest's own game changes (Nexerelin diplomacy and agents,
     * mod quests) are sent to the host, which applies them and shares the result. Read by
     * {@code coop.campaign.CoopGuestRelationWatcher}'s callers in the campaign replicator.
     */
    public static final String GUEST_FACTION_ACTIONS = "coop.guestFactionActions";
    /**
     * Archon track: two players at one station. A player docked at a station their partner is already
     * docked at stands in the same dialog, Teleport to Partner offers Join partner at station, and the
     * station's shop (trade, ship market, refit, storage) serves one of them at a time
     * ({@code coop.interaction.CoopSharedStation}). Read by the host when it rules on a dock claim.
     */
    public static final String SHARE_STATIONS = "coop.shareStations";
    /**
     * Archon track: every campaign ability either player learns (Transverse Jump, Reverse Polarity,
     * Generate Slipsurge, mod abilities) is learned by the other. Read by
     * {@code coop.campaign.CoopSharedKnowledge}, like the five rules below.
     */
    public static final String SHARED_ABILITIES = "coop.sharedAbilities";
    /** Archon track: star systems either player entered, and what either discovered, on both maps. */
    public static final String SHARED_MAP_KNOWLEDGE = "coop.sharedMapKnowledge";
    /** Archon track: one hyperspace topography bar, fed by both players' readings. */
    public static final String SHARED_TOPOGRAPHY = "coop.sharedTopography";
    /** Archon track: the player faction's name, flag and colours, latest edit wins. */
    public static final String SHARED_FACTION_IDENTITY = "coop.sharedFactionIdentity";
    /** Archon track: the doctrine screen's numbers for the player faction's fleets, latest edit wins. */
    public static final String SHARED_FLEET_DOCTRINE = "coop.sharedFleetDoctrine";
    /** Archon track: a contact either player develops is the other's contact too. */
    public static final String SHARED_CONTACTS = "coop.sharedContacts";
    /**
     * Archon track: the guest sees a read-only copy of the host's colony crisis meter
     * ({@code coop.colony.CoopCrisisMeter}). Read on the host; the guest shows what arrives.
     */
    public static final String SHARED_CRISIS_METER = "coop.sharedCrisisMeter";
    /**
     * Archon track, Listen in: while one player is in a conversation, the other can open a read-only
     * copy of it and watch it live, and point at an option ({@code coop.convo.CoopConvo}). Read on
     * both sides; the guest follows the host's value.
     */
    public static final String LISTEN_IN = "coop.listenIn";
    /**
     * Archon track: each player can look at the other's cargo and ships, read-only
     * ({@code coop.campaign.CoopPartnerInventory}). Read on both sides; the guest follows the host's
     * value.
     */
    public static final String PARTNER_INVENTORY = "coop.partnerInventory";
    /**
     * Archon track: support fleets for both players ({@code coop.campaign.CoopSupportFleets}). A
     * guest's request runs once on the host; the guest's game keeps a copy of every support fleet it
     * can talk to. Read on both sides; the guest follows the host's value.
     */
    public static final String GUEST_SUPPORT_FLEETS = "coop.guestSupportFleets";
    /**
     * Archon track: the shared doctrine, {@code coop.joint.JointDoctrine}'s {@code JD1} line. Either
     * player edits it on the options page (design J8); a guest's edit reaches the host as
     * {@code JOINT_DOCTRINE}.
     */
    public static final String JOINT_DOCTRINE = "coop.joint.doctrine";

    // ---- client preferences ------------------------------------------------------------------

    public static final String HUD_DISABLE = "coop.hud.disable";
    public static final String HUD_CORNER = "coop.hudCorner";
    public static final String FEED_VERBOSITY = "coop.feedVerbosity";
    public static final String PARTNER_COLOR = "coop.partnerColor";
    public static final String MARK_KEY = "coop.markKey";
    /** Archon track, Listen in: the key that opens and closes the copy of the partner's conversation. */
    public static final String LISTEN_KEY = "coop.listenKey";
    /** Archon track: the partner line under the link HUD (where they are and what they are doing). */
    public static final String PARTNER_HUD_LINE = "coop.partner.hudLine";
    /** Archon track: the arrow at the screen edge pointing at a partner who is off screen. */
    public static final String PARTNER_ARROW = "coop.partner.arrow";
    /** Archon track: the "Coop Partner" intel entry and its marker on the sector map. */
    public static final String PARTNER_INTEL = "coop.partner.intel";
    /** Archon track: feed lines when the partner arrives in, or leaves, your star system. */
    public static final String PARTNER_NOTICES = "coop.partner.notices";
    /** #85: a partner's shared-wallet change at least this large also gets a feed line; 0 is off. */
    public static final String WALLET_FEED_THRESHOLD = "coop.wallet.feedThreshold";

    // ---- -D only, forever --------------------------------------------------------------------

    public static final String ADOPT_CAMPAIGN_ID = "coop.adoptCampaignId";
    public static final String EXPECTED_CAMPAIGN_ID = "coop.expectedCampaignId";
    public static final String ALLOW_GAME_VERSION_MISMATCH = "coop.allowGameVersionMismatch";
    // CoopRandom (coop-forks.jar, a separate compilation with its own classpath) carries its own
    // copy of this literal rather than depending on this class.
    public static final String NEW_GAME_SEED = "coop.newGameSeed";
    public static final String SECTOR_SIZE = "coop.sectorSize";
    public static final String SECTOR_AGE = "coop.sectorAge";
    public static final String FULL_FIDELITY_GUEST_SYSTEM = "coop.fullFidelityGuestSystem";
    public static final String FF_DISABLE = "coop.ff.disable";
    public static final String CLOCK_DISABLE = "coop.clock.disable";
    public static final String DEBUG_DIAGNOSTICS = "coop.debug.diagnostics";
    public static final String DEBUG_BRIDGE = "coop.debug.bridge";
    public static final String DEBUG_WIRETAP = "coop.debug.wiretap";
    public static final String DEBUG_WIRETAP_SAMPLE = "coop.debug.wiretapSample";
    public static final String DEBUG_FRAME_PROFILE = "coop.debug.frameProfile";
    public static final String DEBUG_INTERACTION_DELAY_MS = "coop.debug.interactionDelayMs";
    /**
     * Launcher memory rather than game settings: the Settings window's Agent bridge checkbox and the
     * port typed beside it. Nothing in the game reads either one; the launcher turns the pair into
     * the {@link #DEBUG_BRIDGE} value it writes at Launch. They are registered here so the settings
     * file the launcher writes has no entry the game would report as unknown.
     */
    public static final String LAUNCHER_BRIDGE_ENABLED = "coop.launcher.bridgeEnabled";
    public static final String LAUNCHER_BRIDGE_PORT = "coop.launcher.bridgePort";

    private static final Map<String, Option> BY_KEY;
    private static final List<Option> ORDERED;
    private static final List<NotConfigurable> NOT_CONFIGURABLE;

    static {
        List<Option> options = new ArrayList<>();

        // -- Tier 1: launch / connection -------------------------------------------------------
        options.add(intOption(HOST_PORT, Tier.LAUNCH, "", true, 1, 65535, "Phase 2",
                "next launch", ApplyBoundary.NEXT_CONNECTION,
                "TCP/UDP port this install listens on as HOST. Empty means \"not hosting\"."
                        + " Setting this and the connect keys together is refused, not guessed."));
        options.add(stringOption(CONNECT_HOST, Tier.LAUNCH, "", true, "Phase 2 / 20",
                "next connect", ApplyBoundary.NEXT_CONNECTION,
                "Host address to join as GUEST (IPv4, IPv6 or name). Empty means \"not joining\"."));
        options.add(intOption(CONNECT_PORT, Tier.LAUNCH, "", true, 1, 65535, "Phase 2 / 20",
                "next connect", ApplyBoundary.NEXT_CONNECTION,
                "Host port to join as GUEST. Required whenever coop.connectHost is set."));
        options.add(enumOption(PORT_MAPPING, Tier.LAUNCH, "auto", List.of("auto", "off"), "Phase 20",
                "next launch", ApplyBoundary.NEXT_CONNECTION,
                "auto asks the router to forward the host port over UPnP; off skips the attempt."
                        + " Guests never map anything - only the host needs to be reachable."));
        options.add(stringOption(PASSWORD, Tier.LAUNCH, "", true, "Phase 20.4",
                "next connection attempt", ApplyBoundary.NEXT_CONNECTION,
                "Lobby password; empty means none. A gatekeeper, not encryption - the proof is"
                        + " SHA-256(password + host nonce) over a plaintext protocol, and what it"
                        + " buys is that a port scanner cannot join. Set it identically on both"
                        + " installs. Becomes a policy-tier value too once milestone 2 syncs"
                        + " policy."));
        options.add(stringOption(PLAYER_NAME, Tier.LAUNCH, "", true, "Phase 20.4",
                "next connection attempt", ApplyBoundary.NEXT_CONNECTION,
                "Name shown to your partner. Empty falls back to the local character's own name."));

        // -- Tier 2: host gameplay policy ------------------------------------------------------
        options.add(intOption(MAX_GUESTS, Tier.POLICY, "1", false, 1, 1, "Phase 20.5 / 27",
                "next connection attempt", ApplyBoundary.NEXT_CONNECTION,
                "Peer-table capacity. v1 supports exactly one guest: the transport is N-ready, the"
                        + " gameplay arbitration is not, so anything else is clamped with a warning."
                        + " Phase 27 raises the bound."));
        options.add(intOption(RECONNECT_GRACE_SECONDS, Tier.POLICY, "60", false, 0, 3600,
                "Phase 20.2", "next drop", ApplyBoundary.NEXT_DROP,
                "How long a dropped socket keeps the session alive before it really ends. 0 restores"
                        + " the pre-20.2 \"every drop ends the session\" behaviour. Each side runs"
                        + " its own timer and they are configured independently on purpose."));
        options.add(intOption(SAFETY_SAVE_MINUTES, Tier.POLICY, "10", false, 0, 60, "#115",
                "immediately", ApplyBoundary.IMMEDIATE,
                "Co-op safety save: every this many minutes of play the host's game autosaves and the"
                        + " guest's game saves the matching copy, so a crash loses at most about this"
                        + " much. Any other save restarts the count. It waits while a screen is open or"
                        + " either player is in a battle, and skips a paused game whose date has not"
                        + " moved. 0 turns it off."));
        options.add(boolOption(ALLOW_GUEST_PAUSE, Tier.POLICY, "true", "Phase 25",
                "immediately", ApplyBoundary.IMMEDIATE,
                "Whether the guest may pause and unpause the shared world. INERT until Phase 25"
                        + " builds. Never gates the screen pause below - that would punish the guest"
                        + " silently."));
        // Issues #142/#146 (the owner's call, 2026-11-29): a player's personal screens and quick
        // actions no longer pause the partner; a pressed pause key stays shared. These replace
        // coop.pauseOnGuestScreens, which governed the guest's core tabs only. The boundary is
        // NEXT_SCREEN_TOGGLE on both sides: CoopPauseSituations.keysAtBoundary holds back only the
        // switches that govern the screen open at that moment.
        options.add(boolOption(PAUSE_PARTNER_MENUS, Tier.POLICY, "true", "Issue #146",
                "next screen open/close", ApplyBoundary.NEXT_SCREEN_TOGGLE,
                "true lets the switches below decide which of a player's screens pause the partner's"
                        + " game. false means no screen pauses the partner, whatever the switches"
                        + " below say. Either way a dialog at a market always pauses (trades are"
                        + " settled against the market as it was when the dialog opened), battles"
                        + " always pause, and the pause key always pauses both players."));
        options.add(boolOption(PAUSE_PERSONAL_SCREENS, Tier.POLICY, "false", "Issue #142",
                "next screen open/close", ApplyBoundary.NEXT_SCREEN_TOGGLE,
                "true pauses both players while either one has a personal screen open: intel, map,"
                        + " cargo, fleet, refit, character, the codex or the game menu, opened from the"
                        + " campaign map. false lets the partner's game keep running."
                        + " In force only while coop.pause.partnerMenus is on."));
        options.add(boolOption(PAUSE_QUICK_ACTIONS, Tier.POLICY, "false", "Issue #142",
                "next screen open/close", ApplyBoundary.NEXT_SCREEN_TOGGLE,
                "true pauses both players during a quick action: a jump point's or a warning"
                        + " beacon's dialog, and a confirmation or ability popup (the transponder)."
                        + " false lets the partner's game keep running."
                        + " In force only while coop.pause.partnerMenus is on."));
        options.add(boolOption(PAUSE_ENTITY_DIALOGS, Tier.POLICY, "true", "Issue #145",
                "next screen open/close", ApplyBoundary.NEXT_SCREEN_TOGGLE,
                "true pauses both players while either one is in any other dialog: a planet, a"
                        + " derelict or salvage site, an NPC fleet, a station that is not a market."
                        + " false lets the partner's game keep running."
                        + " In force only while coop.pause.partnerMenus is on."));
        options.add(boolOption(PAUSE_COLONY_SCREEN, Tier.POLICY, "true", "Issue #145",
                "next screen open/close", ApplyBoundary.NEXT_SCREEN_TOGGLE,
                "true pauses both players while either one has the colony management screen open."
                        + " false lets the partner's game keep running; only one player edits"
                        + " colonies at a time either way."
                        + " In force only while coop.pause.partnerMenus is on."));
        options.add(boolOption(PAUSE_LISTEN_IN, Tier.POLICY, "true", "Issue #145",
                "next screen open/close", ApplyBoundary.NEXT_SCREEN_TOGGLE,
                "true pauses both players while one is watching the other's conversation through"
                        + " Listen in. The conversation itself follows the switch for its own kind of"
                        + " dialog. In force only while coop.pause.partnerMenus is on."));
        options.add(boolOption(ALLOW_MID_SESSION_JOIN, Tier.POLICY, "true", "Phase 27",
                "next connection attempt", ApplyBoundary.NEXT_CONNECTION,
                "Whether a guest may join a campaign already in progress. INERT until Phase 27"
                        + " builds."));
        options.add(enumOption(LOOT_SPLIT, Tier.POLICY, "equal", List.of("equal"), "Phase 22",
                "next battle result", ApplyBoundary.NEXT_BATTLE_RESULT,
                "How salvage from a jointly fought battle is divided. INERT until Phase 22 builds,"
                        + " which is also what defines any value other than equal."));
        // 2026-09-14: Phase 24 shipped without ever reading this key - CoopRewardSplitter hardwires
        // the equal split. The description says so instead of promising a phase that already
        // happened; see CoopOptionsView.INERT_KEYS for the page-side caveat.
        options.add(enumOption(INCOME_SPLIT, Tier.POLICY, "equal", List.of("equal", "host-banks"),
                "Phase 24", "next month tick", ApplyBoundary.NEXT_MONTH_TICK,
                "Not consulted in this build: CoopRewardSplitter hardwires the equal 50/50 split"
                        + " (local upkeep stays with the owner) regardless of this value."));
        // 2026-09-14: same as INCOME_SPLIT above - colonization is trusted unconditionally, the
        // guest is never asked, and this key is never read.
        options.add(boolOption(GUEST_COLONIZATION_CONSENT, Tier.POLICY, "false", "Phase 24",
                "next colonization", ApplyBoundary.NEXT_COLONIZATION,
                "Not consulted in this build: a guest founding a colony is never asked to wait for"
                        + " host consent, regardless of this value. Colonization is trusted."));
        // Archon track: on by default (the owner's call, 2026-11-28), so a new co-op campaign plays
        // as one faction; the host turns it off on the Coop Options page. A campaign that already
        // stored its own value keeps it. Read through effective() on both sides, so the guest follows
        // the host's value as soon as the options snapshot lands. Each rule under it has its own
        // switch, on by default (the owner's call, 2026-11-28 20:17 UTC), and is in force only while
        // this one is on too: see CoopArchonMode.
        options.add(boolOption(ARCHON_MODE, Tier.POLICY, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true turns on every sharing rule at once: shared treasury, shared experience,"
                        + " shared story points, free skill respec, recovery of ships lost alongside"
                        + " the partner, joint command (coop.joint.mode), the guest's own quests and the"
                        + " host's bounties, the guest's faction relation changes, and Nexerelin support."
                        + " Each of those has its own switch, on by default: turn one off to turn just"
                        + " that rule off. false turns all of them off, whatever their own switches say."
                        + " Experimental joint command is not included."));
        options.add(boolOption(SHARED_TREASURY, Tier.POLICY, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true gives both players one shared wallet: every credit change on either side is"
                        + " mirrored to the other. The first session with it on adds the two balances"
                        + " together. false keeps separate wallets and the send-credits row."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_XP, Tier.POLICY, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true mirrors every experience gain to the partner, so both players level up"
                        + " together. The first session brings the player behind up to the one ahead."
                        + " Officers in the partner's battles get their vanilla share. false keeps"
                        + " separate levels."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_STORY_POINTS, Tier.POLICY, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true gives both players one story point pool: a point gained or spent on either side"
                        + " is gained or spent on both. The first session keeps the higher of the two."
                        + " false keeps separate pools."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(FREE_RESPEC, Tier.POLICY, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true makes the vanilla skill respec on the Character screen free: the story point it"
                        + " costs is given back a moment later. Each player still picks their own"
                        + " skills. false keeps the vanilla cost of one story point."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(ALLY_RECOVERY, Tier.POLICY, "true", "Archon track",
                "next battle result", ApplyBoundary.IMMEDIATE,
                "true offers each player the ships they lost fighting alongside their partner, to"
                        + " recover as after their own battle (damaged, possibly with D-mods). false"
                        + " loses them outright, as Fight Alongside always has."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_DESIGNS, Tier.POLICY, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true shares the refit screen's saved ship designs: a design either player saves,"
                        + " replaces or removes shows the same for both. false keeps each player's own."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_BLUEPRINTS, Tier.POLICY, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true gives both players one set of known blueprints: a ship, weapon, fighter,"
                        + " industry or hull mod either player learns is known to both, and the"
                        + " Doctrine and Blueprints screen's priority and auto-enable choices are shared."
                        + " false keeps each player's own."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_PRODUCTION, Tier.POLICY, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true gives both players one custom production order book and delivery point:"
                        + " either player can order or cancel, and the host's game produces the orders"
                        + " once a month and charges them once. false keeps each player's own orders"
                        + " (the guest's are delivered to storage the host's copy then replaces)."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_ADMINS, Tier.POLICY, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true gives both players one roster of colony administrators: an administrator"
                        + " either player hires or lets go is hired or let go for both, either player"
                        + " can choose who governs each colony, and salaries are split like colony"
                        + " upkeep instead of being paid by both. false keeps each player's own roster."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(enumOption(JOINT_MODE, Tier.POLICY, "CO_ADMIRALS",
                List.of("OFF", "OWN_SHIPS", "CO_ADMIRALS", "FIGHTER_ADMIRAL", "PARTNER_ADMIRAL"), "Archon track",
                "next battle", ApplyBoundary.IMMEDIATE,
                "How the partner commands their own ships in a battle the other player fights."
                        + " OWN_SHIPS: each player orders only their own ships (hotkeys over the stream)."
                        + " CO_ADMIRALS: both may order every ship, latest order wins. FIGHTER_ADMIRAL /"
                        + " PARTNER_ADMIRAL: one player commands both fleets. OFF leaves the partner's"
                        + " ships to the allied admiral."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(enumOption(JOINT_CP, Tier.POLICY, "FREE", List.of("FREE", "VANILLA_POOLS", "MOD_LEDGER"),
                "Archon track", "next battle", ApplyBoundary.IMMEDIATE,
                "What a partner order costs. FREE: nothing. VANILLA_POOLS: the allied command-point"
                        + " pool. MOD_LEDGER: a pool this mod keeps."));
        options.add(boolOption(JOINT_COMMAND, Tier.POLICY, "false", "Archon track",
                "next battle", ApplyBoundary.IMMEDIATE,
                "Experimental. true lets the player fighting a battle order the partner's allied ships"
                        + " from the tactical map, as if they were their own. Read once when each"
                        + " battle starts. false leaves the partner's ships to the allied admiral."));
        options.add(boolOption(FRIENDLY_FLEETS_JOIN_GUEST_BATTLES, Tier.POLICY, "false", "Archon track",
                "next battle", ApplyBoundary.IMMEDIATE,
                "Experimental. true lets friendly host fleets near the guest (patrols, task forces,"
                        + " a support fleet) join a battle the guest fights, on the guest's game, the"
                        + " way they join the host's. The guest's battle result carries their losses and"
                        + " the host applies them to the real fleets once; until then the host holds"
                        + " those fleets in place. false keeps every host fleet out of the guest's"
                        + " battles. Off until its in-game checks pass."));
        options.add(boolOption(NEXERELIN_COMPAT, Tier.POLICY, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true makes a campaign with Nexerelin playable in co-op: market owners, market sizes"
                        + " and new NPC colonies are copied from the host, the guest stops running"
                        + " Nexerelin's invasions, diplomacy and colony growth, and fleets pulled into"
                        + " a battle by Nexerelin's dialog are put back out. Guest captures of a market"
                        + " for the player's faction are kept. false leaves Nexerelin unsupported."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_MISSIONS, Tier.POLICY, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true shares missions: each player's missions, bounties, commission and story steps"
                        + " show on the other's intel screen and map, and end there when they end."
                        + " The mission still runs on the game of the player who took it and pays once."
                        + " A battle the guest fights against the host's fleets counts for the host's"
                        + " missions, system bounties and commission, the way the host's own would."
                        + " Two players who take the same job from the same contact keep one copy."
                        + " false keeps each player's missions to themselves."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(GUEST_QUESTS, Tier.POLICY, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true lets the guest take quests and bounties on its own game: a fleet the guest's"
                        + " missions spawn (marked mission-important, watched by a bounty or quest intel,"
                        + " or opted in by a mod) is kept and fought on the guest, and the host sees it"
                        + " as a fleet it cannot engage. The host's person bounties also show on the"
                        + " guest's intel screen, and a guest kill pays the bounty (into the shared"
                        + " credits, or on to the guest when credits are not shared). false sweeps every"
                        + " fleet the host did not send and keeps the host's bounties to the host."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(GUEST_FACTION_ACTIONS, Tier.POLICY, "true", "Archon track",
                "next economy tick", ApplyBoundary.IMMEDIATE,
                "true sends faction relation changes the guest's own game makes (Nexerelin diplomacy"
                        + " and agent actions, quest outcomes) to the host, which applies them and"
                        + " shares the result with both players. false keeps the host's relations only."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARE_STATIONS, Tier.POLICY, "true", "Archon track",
                "next dock", ApplyBoundary.IMMEDIATE,
                "true lets both players dock at one station at the same time: while your partner is"
                        + " docked, Teleport to Partner takes you to the station and docks you there"
                        + " too. The station's shop (trade, ships, refit, storage) serves one player at"
                        + " a time; the other's shop options wait, greyed, until it is free. Time stays"
                        + " paused while either player is in a market dialog. false keeps one player per"
                        + " station."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_ABILITIES, Tier.POLICY, "true", "Archon track",
                "within a few seconds", ApplyBoundary.IMMEDIATE,
                "true teaches each player every campaign ability the other has learned: Transverse"
                        + " Jump from the Galatia Academy story (which only the host can play),"
                        + " Reverse Polarity and Generate Slipsurge from hyperspace topography, and any"
                        + " a mod grants. Nothing is ever taken away. false keeps each player's own."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_MAP_KNOWLEDGE, Tier.POLICY, "true", "Archon track",
                "within a few seconds", ApplyBoundary.IMMEDIATE,
                "true puts what either player has explored on both maps: the star systems they have"
                        + " entered, and the derelicts, caches, probes, beacons and stations they have"
                        + " discovered. No discovery experience is paid twice. false keeps each map"
                        + " to its own player. In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_TOPOGRAPHY, Tier.POLICY, "true", "Archon track",
                "within a few seconds", ApplyBoundary.IMMEDIATE,
                "true gives both players one hyperspace topography survey: every reading either takes"
                        + " moves both bars, and each stage's reward comes to both. The Topographic Data"
                        + " for a full bar goes to the player whose own reading fills it, and both bars"
                        + " then start again together. The first session adds the two bars together."
                        + " false keeps separate surveys."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_FACTION_IDENTITY, Tier.POLICY, "true", "Archon track",
                "within a few seconds", ApplyBoundary.IMMEDIATE,
                "true keeps one name, flag and colours for the shared faction: whichever player sets"
                        + " them last in the faction screen sets them for both. At the start the host's"
                        + " stand. false lets each player name their own."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_FLEET_DOCTRINE, Tier.POLICY, "true", "Archon track",
                "within a few seconds", ApplyBoundary.IMMEDIATE,
                "true keeps one fleet doctrine (the doctrine screen's fleet composition, officer and"
                        + " ship quality, numbers, ship size and aggression) for the shared faction's"
                        + " patrols and fleets: whichever player changes it last sets it for both. At the"
                        + " start the host's stands. Ship priorities belong to shared blueprints."
                        + " false keeps the host's doctrine for the colonies' fleets and the guest's as"
                        + " its own. In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_CONTACTS, Tier.POLICY, "true", "Archon track",
                "within a few seconds", ApplyBoundary.IMMEDIATE,
                "true makes a contact either player develops a contact of the other too, at the same"
                        + " market (suspended when that would go over the other's contact limit)."
                        + " Priority and suspension stay each player's own, and so does losing a contact."
                        + " false keeps separate contacts."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_INTEL, Tier.POLICY, "true", "Archon track",
                "within a few seconds", ApplyBoundary.IMMEDIATE,
                "true shows each player the other's intel entries that are not missions: reports and"
                        + " news, raids and expeditions, discoveries and survey data, deals, production"
                        + " reports and Nexerelin's entries. Each shows once: an entry both games hold is"
                        + " not shown twice. The copy is read-only; whatever the entry pays or changes"
                        + " happens once, on the game that holds it. false shows only your own."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(SHARED_CRISIS_METER, Tier.POLICY, "true", "Archon track",
                "within a few seconds", ApplyBoundary.IMMEDIATE,
                "true shows the guest a read-only copy of the host's colony crisis meter for the shared"
                        + " colonies (progress, what is coming, the factors and the hardest-hit systems)."
                        + " The crises still run only in the host's game. false shows the guest only the"
                        + " warnings for attacks on the way."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(LISTEN_IN, Tier.POLICY, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true lets a player watch the partner's conversations: while one player is talking to"
                        + " someone, at a market or in a fleet encounter, the other gets a message-feed"
                        + " line and can press the listen-in key (coop.listenKey, L) to open a read-only"
                        + " copy that follows the text, the options and the partner's pick live. Only"
                        + " the player in the conversation chooses; clicking an option in the copy"
                        + " flashes it on the partner's screen as a suggestion. false sends nothing."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(PARTNER_INVENTORY, Tier.POLICY, "true", "Archon track",
                "within a few seconds", ApplyBoundary.IMMEDIATE,
                "true lets each player look at the other's cargo and ships: the Coop Partner intel"
                        + " entry lists the partner's fuel, supplies, crew, cargo and ships, and Partner"
                        + " Exchange gains View partner's ships and View partner's cargo, in the game's own"
                        + " screens. Look only: nothing can be taken or changed from them. Each game"
                        + " sends its cargo list when it changes and every half minute, and its real ship"
                        + " loadouts even with Fight Alongside off. false sends neither."
                        + " In force only while Archon mode (coop.archonMode) is on."));
        options.add(boolOption(GUEST_SUPPORT_FLEETS, Tier.POLICY, "true", "Archon track",
                "within a few seconds", ApplyBoundary.IMMEDIATE,
                "true lets both players call support fleets (0.98.5a's resupply fleets and task forces)."
                        + " A guest's request is carried out once, on the host's game, and costs only what"
                        + " the guest's own dialog charged. The fleet follows whichever player last told it"
                        + " to, resupplies whoever talks to it, and takes follow, hold, extend and go-home"
                        + " orders from either player. false leaves the guest's requests as before: they"
                        + " spawn nothing. In force only while Archon mode (coop.archonMode) is on."));
        options.add(stringOption(JOINT_DOCTRINE, Tier.POLICY, "", true, "Archon track",
                "next battle", ApplyBoundary.IMMEDIATE,
                "The shared doctrine for joint battles: retreat ships below a hull or combat-readiness"
                        + " line, a combat stance, and which fleets it covers. Either player sets it on"
                        + " the Coop Options page. Empty means none."));

        // -- Tier 3: per-client preferences ----------------------------------------------------
        options.add(boolOption(HUD_DISABLE, Tier.CLIENT, "false", "Phase 20.6",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true hides the one-line link HUD. Purely local, and live since Phase 28 milestone"
                        + " 3: the HUD re-reads this on its own refresh tick, so a change from the"
                        + " options page shows up without a relaunch."));
        options.add(intOption(FOLLOW_DISTANCE, Tier.CLIENT, "250", false, 100, 2000, "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "How close Follow Partner keeps your fleet to your partner's, in campaign units."
                        + " Behind a moving partner your fleet keeps about half this distance; beside a"
                        + " stopped one, or after you click, you steer freely inside it. 250 stays well"
                        + " inside the range at which a partner's battle pulls you in."));
        options.add(enumOption(HUD_CORNER, Tier.CLIENT, "TR", List.of("TR", "TL", "BR", "BL"),
                "Phase 20.6 / 21", "immediately", ApplyBoundary.IMMEDIATE,
                "Which screen corner the link HUD anchors to. Purely local, and live: re-read on"
                        + " the HUD's refresh tick."));
        options.add(enumOption(FEED_VERBOSITY, Tier.CLIENT, "all",
                List.of("all", "important", "minimal"), "Phase 20.6", "immediately", ApplyBoundary.IMMEDIATE,
                "How much of the coop event feed is shown. INERT until the feed reads the key."));
        // 2026-09-14: Phase 8 shipped a fixed presence-marker colour and never read this key.
        options.add(stringOption(PARTNER_COLOR, Tier.CLIENT, "", true, "Phase 8", "immediately", ApplyBoundary.IMMEDIATE,
                "Not consulted in this build: your partner's presence marker colour is unused,"
                        + " and there is no named vocabulary to set it to."));
        // Read once when the marker listener is installed, which is why this is not IMMEDIATE:
        // resolving it means an option read plus an LWJGL key lookup, and neither belongs on a
        // per-frame path for a key that gets pressed a handful of times a session.
        options.add(stringOption(MARK_KEY, Tier.CLIENT, "F10", false, "Log markers",
                "next game load", ApplyBoundary.NEXT_CONNECTION,
                "Which key writes a COOP-MARK line into BOTH players' logs, so a two-player test"
                        + " session can be lined up afterwards. An LWJGL key name (F10, F12, HOME,"
                        + " ...); an unknown name is warned about in the log and falls back to"
                        + " F10. On a Mac, press fn with F-keys."));
        // Read when the key listener is installed, like coop.markKey.
        options.add(stringOption(LISTEN_KEY, Tier.CLIENT, "L", false, "Archon track",
                "next game load", ApplyBoundary.NEXT_CONNECTION,
                "Which key opens the read-only copy of your partner's conversation (coop.listenIn),"
                        + " and closes it. An LWJGL key name (L, F9, HOME, ...); an unknown name is"
                        + " warned about in the log and falls back to L. The key is taken only while"
                        + " your partner is in a conversation and you are on the map with nothing of"
                        + " your own open, so it does its usual job the rest of the time."));

        // Archon track: the partner helpers. Local presentation, on by default (the owner wants
        // shared features on unless switched off), each re-read by CoopPartnerWatch every 400 ms.
        options.add(boolOption(PARTNER_HUD_LINE, Tier.CLIENT, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true draws a second HUD line under the link line: where your partner is (their"
                        + " system, or the distance and direction in your own), what they are doing (in"
                        + " a battle, at a market, paused) and how many ships they have. Independent of"
                        + " coop.hud.disable."));
        options.add(boolOption(PARTNER_ARROW, Tier.CLIENT, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true draws a small arrow at the edge of the campaign view pointing at your partner"
                        + " when they are off screen or in another system, labelled with the distance."
                        + " Hidden while a dialog, menu or screen is open."));
        options.add(boolOption(PARTNER_INTEL, Tier.CLIENT, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true lists a \"Coop Partner\" entry under Intel, Coop: where your partner is, what"
                        + " they are doing, their fleet and their last few moves. It also marks them on"
                        + " the sector map, with an arrow from you when the entry is selected."));
        options.add(boolOption(PARTNER_NOTICES, Tier.CLIENT, "true", "Archon track",
                "immediately", ApplyBoundary.IMMEDIATE,
                "true posts a message-feed line when your partner arrives in your star system or"
                        + " leaves it. Battle and gift lines are separate and always shown."));
        options.add(intOption(WALLET_FEED_THRESHOLD, Tier.CLIENT, "10000", false, 0, 1_000_000_000,
                "Archon track", "immediately", ApplyBoundary.IMMEDIATE,
                "With the shared treasury on, a change your partner makes to the shared wallet of at"
                        + " least this many credits also posts a message-feed line saying who, how much"
                        + " and what for. 0 turns the lines off. Every change, large or small, is listed"
                        + " on the Coop Partner intel entry either way."));

        // -- -D only, forever ------------------------------------------------------------------
        // One-shot consent gestures (the friction IS the feature) and debug escape hatches. They
        // are listed here so the inventory is complete and the options page can explain them. They
        // are never in the shipped defaults and never writable through CoopOptionsStore.writeOverrides:
        // a standing entry would turn a deliberate one-time gesture into a setting, and would make a
        // debug hatch look like an ordinary preference.
        //
        // Since Phase 31 they ARE read out of the player's own saves/common/coop_options.json.data,
        // because the launcher cannot set a -D and has no other channel. CoopOptionsStore.rawOneShot
        // is that seam and CoopModPlugin republishes what it finds as system properties; what keeps a
        // gesture from becoming a setting is CoopOptionsStore.consumeOneShot, which strikes a consent
        // key out of the file as soon as it has been published for the launch that asked for it.
        // Their defaults below are documentation - the owning class still reads its own property
        // directly.
        options.add(dOnly(ADOPT_CAMPAIGN_ID, Type.BOOL, "false", "Phase 6b",
                "next new game", ApplyBoundary.NEXT_CONNECTION,
                "Overrides the seed lock and adopts an in-flight campaign id. One-shot explicit"
                        + " consent: it loses the other player's progress, so it must be typed."));
        options.add(dOnly(EXPECTED_CAMPAIGN_ID, Type.STRING, "", "Phase 31",
                "next game load", ApplyBoundary.NEXT_CONNECTION,
                "The campaign id the invite is for. The mod says so when the save you load belongs"
                        + " to a different campaign, and names the right one. Warns only, never"
                        + " blocks. One-shot: a stale id must not nag on an unrelated launch."));
        options.add(dOnly(ALLOW_GAME_VERSION_MISMATCH, Type.BOOL, "false", "Phase 31",
                "next launch", ApplyBoundary.NEXT_CONNECTION,
                "Lets the mod run on a Starsector version other than the one it was built for. For"
                        + " testing a new release candidate before the forks are updated."));
        options.add(dOnly(NEW_GAME_SEED, Type.STRING, "", "Phase 6",
                "next new game", ApplyBoundary.NEXT_CONNECTION,
                "Pins the sector seed so both installs generate the same sector. One-shot."));
        options.add(dOnly(SECTOR_SIZE, Type.STRING, "", "Phase 21",
                "next new game", ApplyBoundary.NEXT_CONNECTION,
                "small|normal - pins the new-game sector size on both installs. One-shot."));
        options.add(dOnly(SECTOR_AGE, Type.STRING, "", "Phase 21",
                "next new game", ApplyBoundary.NEXT_CONNECTION,
                "Star age (a StarAge constant, or mixed) pinned on both installs. One-shot."));
        options.add(dOnly(FULL_FIDELITY_GUEST_SYSTEM, Type.BOOL, "true", "Phase 29",
                "next launch", ApplyBoundary.NEXT_CONNECTION,
                "Kill switch for the full-fidelity guest-system driver. A fidelity lever, not a"
                        + " preference - see the correctness list."));
        options.add(dOnly(FF_DISABLE, Type.BOOL, "false", "Phase 7b",
                "next launch", ApplyBoundary.NEXT_CONNECTION,
                "Forces the shared fast-forward lock sticky-unavailable (pre-7b behaviour)."));
        options.add(dOnly(CLOCK_DISABLE, Type.BOOL, "false", "Phase 7c",
                "next launch", ApplyBoundary.NEXT_CONNECTION,
                "Disables the clock reconciler and restores uncorrected drift (pre-7c behaviour)."));
        options.add(dOnly(DEBUG_DIAGNOSTICS, Type.BOOL, "false", "Phase 8",
                "immediately", ApplyBoundary.IMMEDIATE,
                "Master switch for the dormant diagnostics (orbit dumps, dialog state, probes)."));
        options.add(dOnly(DEBUG_BRIDGE, Type.INT, "0", 0, 65535, "Phase 30",
                "next campaign load", ApplyBoundary.NEXT_CONNECTION,
                "Port for the 127.0.0.1 agent bridge. Absent, 0 or unparsable means no socket"
                        + " ever."));
        // The two halves of the launcher's Agent bridge checkbox. Keeping the typed port in its own
        // key is what lets a player untick the box without losing the port they chose: the published
        // key above is removed while the box is off, this one is not.
        options.add(dOnly(LAUNCHER_BRIDGE_ENABLED, Type.BOOL, "false", "Phase 30",
                "next launch", ApplyBoundary.NEXT_CONNECTION,
                "Launcher only. Whether Launch writes an agent bridge port at all. The game reads"
                        + " coop.debug.bridge and ignores this."));
        options.add(dOnly(LAUNCHER_BRIDGE_PORT, Type.INT, "0", 0, 65535, "Phase 30",
                "next launch", ApplyBoundary.NEXT_CONNECTION,
                "Launcher only. The port typed beside the agent bridge checkbox; 0 means the role"
                        + " default, 7801 hosting and 7802 joining. The game ignores this."));
        options.add(dOnly(DEBUG_WIRETAP, Type.BOOL, "false", "Phase 20.1",
                "immediately", ApplyBoundary.IMMEDIATE,
                "Datagram wiretap: per-type size histograms against the 1200 B WAN budget."));
        // No upper bound: CoopWiretap.readSampleInterval only floors the value at 1, and "every
        // 100000th datagram" is a legitimate way to say "almost never".
        options.add(dOnly(DEBUG_WIRETAP_SAMPLE, Type.INT, "10", 1, Integer.MAX_VALUE, "Phase 20.1",
                "immediately", ApplyBoundary.IMMEDIATE,
                "Wiretap sampling interval: log every Nth datagram per (direction, type)."));
        options.add(dOnly(DEBUG_FRAME_PROFILE, Type.BOOL, "false", "Phase 29",
                "immediately", ApplyBoundary.IMMEDIATE,
                "Per-frame pump profiler."));
        // The bound is CoopDebug's, not a second opinion: a javac constant, so naming it here
        // inlines the number and adds no runtime dependency on an engine-touching class.
        options.add(dOnly(DEBUG_INTERACTION_DELAY_MS, Type.INT, "0",
                0, CoopDebug.MAX_INTERACTION_DELAY_MILLIS, "Phase 18",
                "immediately", ApplyBoundary.IMMEDIATE,
                "Makes the host hold every inbound INTERACTION_CLAIM this many ms, widening the"
                        + " claim race to something a human can hit. A test instrument."));

        Map<String, Option> byKey = new LinkedHashMap<>();
        for (Option option : options) {
            Option previous = byKey.put(option.key(), option);
            if (previous != null) {
                throw new IllegalStateException("Duplicate coop option key: " + option.key());
            }
        }
        BY_KEY = Collections.unmodifiableMap(byKey);
        ORDERED = List.copyOf(options);

        NOT_CONFIGURABLE = List.of(
                new NotConfigurable("snapshot and stream cadences (10 Hz fleet mirrors, 5 Hz time,"
                        + " 2-5 Hz battle status)",
                        "QA'd rates, not preferences. Phase 29 adapts the fleet-motion streams"
                                + " automatically between certified tiers - the link picks, never"
                                + " the player."),
                new NotConfigurable("fast-forward AND-over-intents semantics",
                        "Forcing fast-forward on a player skips content they cannot get back."),
                new NotConfigurable("combat auto-pause",
                        "The campaign does not advance during a battle on either side; making that"
                                + " optional desynchronises the world by construction."),
                new NotConfigurable("the pause while a player is in a market dialog",
                        "Trades are settled against the market as it was when the dialog opened"
                                + " (Phase 12); a world that ran on underneath would sell stock and"
                                + " prices that have moved. The coop.pause.* switches cover every"
                                + " other screen."),
                new NotConfigurable("interaction-gate and claim arbitration",
                        "Single-authority arbitration is what stops two players trading against the"
                                + " same market state. A knob here is a duplication bug."),
                new NotConfigurable("seed lock, sector fingerprint and campaign-identity checks",
                        "These are the checks that catch two clients playing different worlds."
                                + " coop.adoptCampaignId is the one sanctioned override and it stays"
                                + " -D-only."),
                new NotConfigurable("the NPC fleet suppressor",
                        "The guest's own spawners must stay off or both sectors populate"
                                + " independently."),
                new NotConfigurable("iron-mode refusal",
                        "Ironman's single-save contract cannot be honoured across two installs;"
                                + " allowing it would silently corrupt one of them."),
                new NotConfigurable("host authority itself",
                        "There is no guest-authority mode to switch to - the whole replication model"
                                + " is built on one authoritative engine."));
    }

    /** Every option, in registration order (launch, policy, client, then the -D-only set). */
    public static List<Option> options() {
        return ORDERED;
    }

    /** The option for {@code key}, or {@code null} if the key is not registered. */
    public static Option option(String key) {
        return key == null ? null : BY_KEY.get(key);
    }

    /**
     * The option for {@code key}; throws when it is not registered. Reading an unregistered key is a
     * programming error (a typo in mod code), not a user mistake, so it fails loudly.
     */
    public static Option require(String key) {
        Option option = option(key);
        if (option == null) {
            throw new IllegalArgumentException("Unknown coop option key: " + key);
        }
        return option;
    }

    public static boolean isRegistered(String key) {
        return option(key) != null;
    }

    /** Options in one tier, in registration order. */
    public static List<Option> byTier(Tier tier) {
        List<Option> result = new ArrayList<>();
        for (Option option : ORDERED) {
            if (option.tier() == tier) {
                result.add(option);
            }
        }
        return List.copyOf(result);
    }

    /** The options that appear in the shipped defaults file: everything except the -D-only set. */
    public static List<Option> fileBackedOptions() {
        List<Option> result = new ArrayList<>();
        for (Option option : ORDERED) {
            if (!option.dOnly()) {
                result.add(option);
            }
        }
        return List.copyOf(result);
    }

    /**
     * The correctness list: things that are deliberately not options, with the reason for each.
     * Documentation only - nothing reads it at runtime. A request to make one of these a knob is a
     * design change to its owning phase, not a registry entry.
     */
    public static List<NotConfigurable> notConfigurable() {
        return NOT_CONFIGURABLE;
    }

    // ---- entry helpers -----------------------------------------------------------------------

    private static Option boolOption(String key, Tier tier, String defaultValue, String owner,
                                     String appliesAt, ApplyBoundary boundary, String description) {
        return new Option(key, Type.BOOL, tier, defaultValue, false, false, 0, 0, List.of(), owner,
                appliesAt, boundary, description);
    }

    private static Option intOption(String key, Tier tier, String defaultValue, boolean allowsEmpty,
                                    int min, int max, String owner, String appliesAt,
                                    ApplyBoundary boundary, String description) {
        return new Option(key, Type.INT, tier, defaultValue, allowsEmpty, false, min, max, List.of(),
                owner, appliesAt, boundary, description);
    }

    private static Option stringOption(String key, Tier tier, String defaultValue,
                                       boolean allowsEmpty, String owner, String appliesAt,
                                       ApplyBoundary boundary, String description) {
        return new Option(key, Type.STRING, tier, defaultValue, allowsEmpty, false, 0, 0, List.of(),
                owner, appliesAt, boundary, description);
    }

    private static Option enumOption(String key, Tier tier, String defaultValue,
                                     List<String> allowedValues, String owner, String appliesAt,
                                     ApplyBoundary boundary, String description) {
        return new Option(key, Type.ENUM, tier, defaultValue, false, false, 0, 0, allowedValues,
                owner, appliesAt, boundary, description);
    }

    private static Option dOnly(String key, Type type, String defaultValue, String owner,
                                String appliesAt, ApplyBoundary boundary, String description) {
        return dOnly(key, type, defaultValue, 0, type == Type.INT ? Integer.MAX_VALUE : 0,
                owner, appliesAt, boundary, description);
    }

    /**
     * A {@code -D}-only key with a real {@link Type#INT} range. Use this whenever the consumer of the
     * key enforces a bound of its own: the registry's bound and the consumer's clamp then say the
     * same number, and the launcher's spinner - which reads {@link Option#min()} and
     * {@link Option#max()} - cannot offer a value the game will silently reduce.
     */
    private static Option dOnly(String key, Type type, String defaultValue, int min, int max,
                                String owner, String appliesAt, ApplyBoundary boundary,
                                String description) {
        boolean allowsEmpty = type == Type.STRING;
        return new Option(key, type, Tier.LAUNCH, defaultValue, allowsEmpty, true, min, max,
                List.of(), owner, appliesAt, boundary, description);
    }
}
