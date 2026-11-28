package coop.joint;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Which key presses the game itself must not see while an order modifier is held (william's pick,
 * 2026-11-28: hide player 2's keys from vanilla).
 *
 * <p>The Cooperative Combat fork hides player 2's keys from the game while no modifier is held. With
 * one held, joint command reads the chord before the game's own controls do and hides all of it:
 * every Cooperative Combat key of the partner's, not only the nine that are orders, so Right Option
 * plus L on a Mac does not also fire the tactical map's light-escort shortcut, and Right Ctrl plus
 * Enter does not also retreat player 1's flagship. The fighter's order keys the same way.
 *
 * <p>Escape and the modifier keys themselves always reach the game. A seat with no modifier
 * ({@code MODIFIER=0}) hides nothing here. Held-key controls such as map panning on the numpad and
 * arrows read the keyboard directly and cannot be hidden by anyone.
 */
public final class JointChordGuard {

    /** LWJGL {@code KEY_ESCAPE}: the way out of every screen; never hidden. */
    public static final int ESCAPE = 1;

    public static final JointChordGuard NONE = new JointChordGuard(Set.of(), false, Set.of(), false);

    private final Set<Integer> partnerKeys;
    private final boolean partnerNeedsModifier;
    private final Set<Integer> fighterKeys;
    private final boolean fighterNeedsModifier;

    private JointChordGuard(Set<Integer> partnerKeys, boolean partnerNeedsModifier, Set<Integer> fighterKeys,
            boolean fighterNeedsModifier) {
        this.partnerKeys = partnerKeys;
        this.partnerNeedsModifier = partnerNeedsModifier;
        this.fighterKeys = fighterKeys;
        this.fighterNeedsModifier = fighterNeedsModifier;
    }

    /**
     * @param ccKeys  player 2's Cooperative Combat keys as the fork publishes them ({@code coop.ccKeys.p2});
     *                null or empty means the shipped defaults, and an action missing from it keeps its
     *                shipped key, as {@link JointKeyBindings#fromCoopCombat} does
     * @param partner the partner's order keys (they may add keys through {@code coop.joint.partnerKeys})
     * @param fighter the fighting player's order keys
     */
    public static JointChordGuard of(Map<String, Integer> ccKeys, JointKeyBindings partner, JointKeyBindings fighter) {
        JointKeyBindings p = partner == null ? JointKeyBindings.none() : partner;
        JointKeyBindings f = fighter == null ? JointKeyBindings.none() : fighter;
        Set<Integer> modifiers = new LinkedHashSet<>(p.modifiers());
        modifiers.addAll(f.modifiers());

        Set<Integer> partnerSet = new LinkedHashSet<>();
        if (ccKeys == null || ccKeys.isEmpty()) {
            partnerSet.addAll(JointKeyBindings.COOP_COMBAT_P2_DEFAULTS);
        } else {
            JointKeyBindings.COOP_COMBAT_P2_DEFAULT_KEYS.forEach((action, code) -> {
                Integer own = ccKeys.get(action);
                partnerSet.add(own == null || own <= 0 ? code : own);
            });
            ccKeys.values().forEach(code -> {
                if (code != null) {
                    partnerSet.add(code);
                }
            });
        }
        partnerSet.addAll(p.asMap().keySet());
        return new JointChordGuard(clean(partnerSet, modifiers), !p.modifiers().isEmpty(),
                clean(f.asMap().keySet(), modifiers), !f.modifiers().isEmpty());
    }

    private static Set<Integer> clean(Collection<Integer> keys, Set<Integer> modifiers) {
        Set<Integer> out = new LinkedHashSet<>();
        for (Integer code : keys) {
            if (code != null && code > 0 && code <= 255 && code != ESCAPE && !modifiers.contains(code)) {
                out.add(code);
            }
        }
        return Collections.unmodifiableSet(out);
    }

    /**
     * Whether a press of this key (or its repeat) is to be hidden from the game. The plugin hides the
     * release of every press it hid, and only those, so the game never sees half a key stroke.
     *
     * @param partnerModifierHeld whether one of the partner's modifiers is down now
     * @param fighterModifierHeld whether one of the fighter's modifiers is down now
     */
    public boolean hides(int keyCode, boolean partnerModifierHeld, boolean fighterModifierHeld) {
        return (partnerNeedsModifier && partnerModifierHeld && partnerKeys.contains(keyCode))
                || (fighterNeedsModifier && fighterModifierHeld && fighterKeys.contains(keyCode));
    }

    /** The partner's keys hidden while their modifier is held (for logs and tests). */
    public Set<Integer> partnerKeys() {
        return partnerKeys;
    }

    /** The fighter's keys hidden while their modifier is held (for logs and tests). */
    public Set<Integer> fighterKeys() {
        return fighterKeys;
    }
}
