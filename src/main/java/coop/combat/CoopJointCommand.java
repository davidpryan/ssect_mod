package coop.combat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Archon track, experimental: hands the fighting player command of the partner's deployed ships.
 *
 * <p>Vanilla treats a ship whose {@code ShipAPI.isAlly()} is true as "not player-controlled": the
 * fighting player cannot order it from the tactical map, and the allied admiral flies it. Clearing
 * that flag on the partner's ships, and only on the combat ship, lets the player give them orders
 * like their own. The campaign {@code FleetMemberAPI.isAlly()} flag is never touched, because
 * {@code FleetEncounterContext} reads it after the battle to keep recovery, experience and loot off
 * an allied fleet's ships. Touching it could duplicate a partner hull on recovery.
 *
 * <p>Every flag this class clears it restores when the battle ends, so the ship is back to exactly
 * what the engine made it before anything reads it after combat.
 *
 * <p>Pure: the game calls go through {@link Flags}, so the bookkeeping is unit-tested.
 *
 * @param <S> the ship type ({@code ShipAPI} in game)
 */
public final class CoopJointCommand<S> {

    /** The three ship calls this needs. */
    public interface Flags<S> {
        String id(S ship);

        boolean isAlly(S ship);

        void setAlly(S ship, boolean ally);
    }

    private final Flags<S> flags;
    private final Map<String, S> granted = new LinkedHashMap<>();
    private boolean restored;

    public CoopJointCommand(Flags<S> flags) {
        this.flags = flags;
    }

    /**
     * Makes one partner ship commandable. Does nothing for a ship already handled, a ship that was
     * never an ally, or once the battle has been restored.
     *
     * @return true when this call cleared the flag
     */
    public boolean grant(S ship) {
        if (restored || ship == null) {
            return false;
        }
        String id = flags.id(ship);
        if (id == null || granted.containsKey(id) || !flags.isAlly(ship)) {
            return false;
        }
        flags.setAlly(ship, false);
        granted.put(id, ship);
        return true;
    }

    /** Puts every cleared flag back. Safe to call more than once; later grants are refused. */
    public List<String> restoreAll() {
        restored = true;
        List<String> ids = new ArrayList<>(granted.keySet());
        for (S ship : granted.values()) {
            flags.setAlly(ship, true);
        }
        granted.clear();
        return ids;
    }

    public int grantedCount() {
        return granted.size();
    }

    public boolean isRestored() {
        return restored;
    }
}
