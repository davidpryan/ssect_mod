package coop.config;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Archon track: one host switch, {@code coop.archonMode}, on by default, that turns on every sharing
 * rule at once: the shared-faction rules, joint command, shared missions, the guest's own quests
 * and the host's bounties, the guest's faction moves, two players at one station, Nexerelin support
 * (harmless without Nexerelin), and the shared knowledge of {@code coop.campaign.CoopSharedKnowledge}
 * (abilities, map, hyperspace topography, the faction's name and flag, fleet doctrine, contacts). The owner
 * asked for everything as shared as possible by default (2026-11-28), and then for a switch per rule
 * under the Archon switch (2026-11-28 20:17 UTC): "make it all in one, but then also toggles".
 *
 * <p>So each rule keeps its own switch, on by default, and a rule is in force when Archon mode is on
 * <em>and</em> its own switch is on. Turning one rule's switch off turns that rule off while the rest
 * stay shared; turning Archon mode off turns all of them off at once, whatever their own switches
 * say. {@code coop.joint.mode} is the enum among them: its own value ({@code CO_ADMIRALS} by default)
 * is the one in force under Archon mode, and it reads {@code OFF} without it. Experimental rules
 * ({@code coop.jointCommand}) are never covered.
 *
 * <p>Campaigns stored by a build from before the per-rule switches read "on when its own switch is
 * on <em>or</em> Archon mode is". {@link #migrateFromEitherRule} rewrites their stored values once
 * so every rule stays exactly as it was.
 *
 * <p>Pure apart from reading the policy passed in.
 */
public final class CoopArchonMode {

    private CoopArchonMode() {
    }

    /** The boolean rules Archon mode turns on, in the order the options page lists them. */
    public static final List<String> COVERED_ORDER = List.of(
            CoopOptionsRegistry.SHARED_TREASURY,
            CoopOptionsRegistry.SHARED_XP,
            CoopOptionsRegistry.SHARED_STORY_POINTS,
            CoopOptionsRegistry.FREE_RESPEC,
            CoopOptionsRegistry.ALLY_RECOVERY,
            CoopOptionsRegistry.SHARED_DESIGNS,
            CoopOptionsRegistry.SHARED_BLUEPRINTS,
            CoopOptionsRegistry.SHARED_PRODUCTION,
            CoopOptionsRegistry.SHARED_ADMINS,
            CoopOptionsRegistry.SHARED_CRISIS_METER,
            CoopOptionsRegistry.SHARED_MISSIONS,
            CoopOptionsRegistry.SHARED_INTEL,
            CoopOptionsRegistry.GUEST_QUESTS,
            CoopOptionsRegistry.GUEST_FACTION_ACTIONS,
            CoopOptionsRegistry.SHARE_STATIONS,
            CoopOptionsRegistry.NEXERELIN_COMPAT,
            CoopOptionsRegistry.SHARED_ABILITIES,
            CoopOptionsRegistry.SHARED_MAP_KNOWLEDGE,
            CoopOptionsRegistry.SHARED_TOPOGRAPHY,
            CoopOptionsRegistry.SHARED_FACTION_IDENTITY,
            CoopOptionsRegistry.SHARED_FLEET_DOCTRINE,
            CoopOptionsRegistry.SHARED_CONTACTS,
            CoopOptionsRegistry.LISTEN_IN,
            CoopOptionsRegistry.PARTNER_INVENTORY,
            CoopOptionsRegistry.GUEST_SUPPORT_FLEETS);

    /** The boolean rules Archon mode turns on. */
    public static final Set<String> COVERED = Set.copyOf(COVERED_ORDER);

    /** {@code coop.joint.mode}'s default, the mode in force under Archon mode unless the host picks another. */
    public static final String ARCHON_JOINT_MODE = "CO_ADMIRALS";

    /** What {@code coop.joint.mode} reads as without Archon mode. */
    public static final String JOINT_OFF = "OFF";

    /**
     * Persistent-data marker: the campaign's stored rules already use the per-rule switches. A
     * campaign without it was stored by an older build and is migrated once on the host.
     */
    public static final String RULES_VERSION_KEY = "coop.archonRulesVersion";
    /** The current value of {@link #RULES_VERSION_KEY}. */
    public static final String RULES_VERSION = "2";

    /** True for every rule under the Archon switch: the covered booleans and {@code coop.joint.mode}. */
    public static boolean isUnderArchon(String key) {
        return key != null && (COVERED.contains(key) || CoopOptionsRegistry.JOINT_MODE.equals(key));
    }

    /** Whether a boolean rule is in force. */
    public static boolean on(CoopOptionsPolicy policy, String key) {
        if (policy == null || key == null) {
            return false;
        }
        boolean own = policy.effectiveBool(key);
        if (!COVERED.contains(key)) {
            return own;
        }
        return own && policy.effectiveBool(CoopOptionsRegistry.ARCHON_MODE);
    }

    /** The live policy's reading of {@link #on(CoopOptionsPolicy, String)}; false with no policy. */
    public static boolean on(String key) {
        return on(CoopOptionsPolicy.active(), key);
    }

    /** {@code coop.joint.mode} as it is in force: its own value under Archon mode, {@code OFF} without it. */
    public static String jointMode(CoopOptionsPolicy policy) {
        if (policy == null || !policy.effectiveBool(CoopOptionsRegistry.ARCHON_MODE)) {
            return JOINT_OFF;
        }
        String mode = policy.effective(CoopOptionsRegistry.JOINT_MODE);
        return mode == null || mode.trim().isEmpty() ? JOINT_OFF : mode.trim();
    }

    /**
     * The values that keep an older campaign's rules exactly as they were. That build read a covered
     * rule as on when its own switch or Archon mode was on, and raised {@code coop.joint.mode} OFF to
     * {@link #ARCHON_JOINT_MODE} under Archon mode.
     *
     * <ul>
     *   <li>Archon mode was on: everything was on, so every switch goes on and an OFF joint mode
     *   becomes {@link #ARCHON_JOINT_MODE}.</li>
     *   <li>Archon mode was off but some rule was on by its own switch: Archon mode goes on and the
     *   switches keep their values, so the same rules and only those stay on.</li>
     *   <li>Nothing was on: Archon mode stays off and the switches take their new defaults, which do
     *   nothing until the host turns Archon mode on.</li>
     * </ul>
     *
     * @param stored the campaign's stored values; a rule with no stored value had the old default
     *               (off, or {@code OFF})
     * @return the new values of {@code coop.archonMode}, every covered rule and {@code coop.joint.mode}
     */
    public static Map<String, String> migrateFromEitherRule(Map<String, String> stored) {
        Map<String, String> in = stored == null ? Map.of() : stored;
        boolean archon = Boolean.parseBoolean(trim(in.get(CoopOptionsRegistry.ARCHON_MODE)));
        String mode = trim(in.get(CoopOptionsRegistry.JOINT_MODE));
        boolean modeOff = mode.isEmpty() || JOINT_OFF.equalsIgnoreCase(mode);
        boolean anyOwn = !modeOff;
        for (String key : COVERED_ORDER) {
            anyOwn |= Boolean.parseBoolean(trim(in.get(key)));
        }
        Map<String, String> out = new LinkedHashMap<>();
        if (archon || !anyOwn) {
            out.put(CoopOptionsRegistry.ARCHON_MODE, String.valueOf(archon));
            for (String key : COVERED_ORDER) {
                out.put(key, "true");
            }
            out.put(CoopOptionsRegistry.JOINT_MODE, modeOff ? ARCHON_JOINT_MODE : mode);
            return out;
        }
        out.put(CoopOptionsRegistry.ARCHON_MODE, "true");
        for (String key : COVERED_ORDER) {
            out.put(key, String.valueOf(Boolean.parseBoolean(trim(in.get(key)))));
        }
        out.put(CoopOptionsRegistry.JOINT_MODE, modeOff ? JOINT_OFF : mode);
        return out;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
