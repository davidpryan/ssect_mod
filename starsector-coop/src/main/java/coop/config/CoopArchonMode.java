package coop.config;

import java.util.Set;

/**
 * Archon track: one host switch, {@code coop.archonMode}, on by default, that turns on every sharing
 * rule at once: the shared-faction rules, the guest's own quests and the host's bounties, the guest's
 * faction moves, and Nexerelin support (harmless without Nexerelin). The owner asked for everything as
 * shared as possible by default (2026-11-28). Each rule keeps its own switch too; a rule is on when its
 * own switch is on <em>or</em> Archon mode is. Experimental rules ({@code coop.jointCommand}) are never
 * covered.
 *
 * <p>Pure apart from reading the policy passed in.
 */
public final class CoopArchonMode {

    private CoopArchonMode() {
    }

    /** The boolean rules Archon mode turns on. */
    public static final Set<String> COVERED = Set.of(
            CoopOptionsRegistry.SHARED_TREASURY,
            CoopOptionsRegistry.SHARED_XP,
            CoopOptionsRegistry.SHARED_STORY_POINTS,
            CoopOptionsRegistry.FREE_RESPEC,
            CoopOptionsRegistry.ALLY_RECOVERY,
            CoopOptionsRegistry.GUEST_QUESTS,
            CoopOptionsRegistry.GUEST_FACTION_ACTIONS,
            CoopOptionsRegistry.NEXERELIN_COMPAT);

    /** What {@code coop.joint.mode} reads as under Archon mode when its own value is OFF. */
    public static final String ARCHON_JOINT_MODE = "CO_ADMIRALS";

    /** Whether a boolean rule is in force. */
    public static boolean on(CoopOptionsPolicy policy, String key) {
        if (policy == null || key == null) {
            return false;
        }
        if (policy.effectiveBool(key)) {
            return true;
        }
        return COVERED.contains(key) && policy.effectiveBool(CoopOptionsRegistry.ARCHON_MODE);
    }

    /** The live policy's reading of {@link #on(CoopOptionsPolicy, String)}; false with no policy. */
    public static boolean on(String key) {
        return on(CoopOptionsPolicy.active(), key);
    }

    /** {@code coop.joint.mode}, raised from OFF to {@link #ARCHON_JOINT_MODE} under Archon mode. */
    public static String jointMode(CoopOptionsPolicy policy) {
        if (policy == null) {
            return "OFF";
        }
        String mode = policy.effective(CoopOptionsRegistry.JOINT_MODE);
        if ((mode == null || "OFF".equalsIgnoreCase(mode.trim()))
                && policy.effectiveBool(CoopOptionsRegistry.ARCHON_MODE)) {
            return ARCHON_JOINT_MODE;
        }
        return mode;
    }
}
