package coop.combat;

import java.util.List;
import java.util.function.Function;

/**
 * Archon track: the contract between this mod and Nick XR's Cooperative Combat (MIT,
 * https://bitbucket.org/NickWWest/starsectorcoopcombat), so the partner can fly their own ship in a
 * battle that runs on the other player's machine.
 *
 * <p>There is no compile-time dependency either way. This mod writes two keys into each combat
 * ship's custom data; the Cooperative Combat fork reads them when its "partner ships only" and
 * "auto-pilot partner flagship" options are on. Either mod without the other behaves exactly as it
 * did before.
 *
 * <p>Pure apart from one remembered value (the partner's reported flagship id): constants, the
 * deploy rules, the flagship pick and the banner wording, all unit-tested.
 */
public final class CoopPartnerPilot {

    private CoopPartnerPilot() {
    }

    /** Cooperative Combat's mod id, from its {@code mod_info.json}. */
    public static final String COOP_COMBAT_MOD_ID = "CoOpCombat";

    /** Custom-data key on every ship that belongs to the partner's (mirrored) fleet. */
    public static final String PARTNER_SHIP_KEY = "coop.partnerShip";

    /** Custom-data key on the partner's flagship only. */
    public static final String PARTNER_FLAGSHIP_KEY = "coop.partnerFlagship";

    /**
     * Engine custom data this mod writes while joint-command hotkeys are live: the LWJGL key code of
     * the first order modifier ({@code Integer}: Right Ctrl, or Right Option on a Mac). While it is
     * held the Cooperative Combat fork ignores its own keys, because the same keys then give fleet
     * orders (design J4). Kept for forks that know only one modifier.
     */
    public static final String ORDER_MODIFIER_KEY = "coop.orderModifierKey";

    /**
     * Engine custom data written beside {@link #ORDER_MODIFIER_KEY}: every key that counts as the
     * order modifier ({@code List<Integer>}, Right Ctrl and Right Option by default). A fork that
     * reads it pauses its keys while any of them is held.
     */
    public static final String ORDER_MODIFIER_KEYS = "coop.orderModifierKeys";

    /**
     * Engine custom data the Cooperative Combat fork writes at combat start, one per player:
     * {@code "coop.ccKeys.p2"} is a {@code Map<String, Integer>} of its action names to key codes.
     */
    public static final String COOP_COMBAT_KEYS_PREFIX = "coop.ccKeys.p";

    /** Seconds of combat time before the flagship check runs; after the allied admiral's deployment. */
    public static final float DEPLOY_CHECK_AFTER_SECONDS = 4f;

    /** Past this, the battle is under way and a late spawn would surprise everyone; give up. */
    public static final float DEPLOY_CHECK_UNTIL_SECONDS = 15f;

    /**
     * Last argument to {@code CombatFleetManagerAPI.spawnFleetMember}: the initial burn into the map
     * a normal deployment gets. Unverified in game; 0 would spawn it standing still.
     */
    public static final float SPAWN_INITIAL_BURN_SECONDS = 1.5f;

    /**
     * Whether this frame is the moment to check the partner's flagship and deploy it if the allied
     * admiral left it in reserve.
     */
    public static boolean shouldCheckDeploy(float elapsedSeconds, boolean alreadyChecked,
                                            boolean flagshipKnown) {
        return !alreadyChecked && flagshipKnown
                && elapsedSeconds >= DEPLOY_CHECK_AFTER_SECONDS
                && elapsedSeconds <= DEPLOY_CHECK_UNTIL_SECONDS;
    }

    /**
     * Whether a reserve the allied admiral held back may be pushed into the battle as the partner's
     * flagship. Never a mothballed ship or one at zero combat readiness: the deploy-next hotkey
     * ({@code JointDeployPicker}) refuses those too, and a mothballed hull spawned into a fight is not
     * something vanilla can produce.
     */
    public static boolean canForceDeploy(boolean mothballed, float cr) {
        return !mothballed && Float.isFinite(cr) && cr > 0f;
    }

    // ---- which mirror ship is the partner's flagship ----------------------------------------------

    /**
     * The partner's own flagship, by the fleet member id it has in the partner's fleet, as their
     * {@code FLEET_REFIT} last said; null until one arrives. The fleet stream does not say which ship
     * is the flagship, so without this the mirror fleet's {@code getFlagship()} is whatever the engine
     * picked, or nothing at all, and "auto-pilot my flagship" could hand the partner the wrong ship.
     */
    private static volatile String partnerFlagshipOwnerId;

    /** Set by the pump from each {@code FLEET_REFIT}; null or blank forgets it. */
    public static void notePartnerFlagship(String ownerMemberId) {
        partnerFlagshipOwnerId = ownerMemberId == null || ownerMemberId.isBlank() ? null : ownerMemberId.trim();
    }

    public static String partnerFlagshipOwnerId() {
        return partnerFlagshipOwnerId;
    }

    /**
     * Picks the partner's flagship among their mirror ships: the one whose owner-side id is the
     * flagship the partner reported; failing that (no report yet, or an older partner build, or the
     * reported ship is not in this mirror) whatever the engine calls the mirror's flagship.
     *
     * @param ownerIdOf mirror member to the id it has in the partner's own fleet
     */
    public static <M> M pickFlagship(List<M> mirrorMembers, Function<M, String> ownerIdOf, String reportedOwnerId,
                                     M engineFlagship) {
        if (reportedOwnerId != null && !reportedOwnerId.isBlank() && mirrorMembers != null && ownerIdOf != null) {
            for (M member : mirrorMembers) {
                if (member == null) {
                    continue;
                }
                String ownerId;
                try {
                    ownerId = ownerIdOf.apply(member);
                } catch (RuntimeException ex) {
                    ownerId = null;
                }
                if (reportedOwnerId.equals(ownerId)) {
                    return member;
                }
            }
        }
        return engineFlagship;
    }

    /** Shown on the fighting player's screen the first time partner ships are seen. */
    public static String fighterBanner() {
        return "Coop: your partner's fleet joined. Partner, open your stream to this screen and press"
                + " Pilot Next Ship to fly your flagship.";
    }

    /** Shown on the partner's paused campaign when their fleet joins someone else's battle. */
    public static String ownerHint(String pilotName) {
        String who = pilotName == null || pilotName.isBlank() ? "your partner" : pilotName.trim();
        return "Coop: to fly your flagship, open your Parsec or Steam Remote Play stream to " + who
                + "'s screen and press Cooperative Combat's Pilot Next Ship key.";
    }

    /** Shown once when joint command is on and the partner's ships take orders from this player. */
    public static String jointCommandBanner(int ships) {
        return "Coop: joint command. Your partner's " + ships + (ships == 1 ? " ship takes" : " ships take")
                + " your orders from the tactical map for this battle.";
    }

    /**
     * Whether the combat plugin has anything to do. Tagging and the flagship deploy serve
     * Cooperative Combat; joint command works without it.
     */
    public static boolean pluginActive(boolean coopCombatEnabled, boolean jointCommand) {
        return coopCombatEnabled || jointCommand;
    }
}
