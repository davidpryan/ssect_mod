package coop.joint;

/**
 * The few battle facts the authority checks targets against.
 *
 * @param mapWidth  {@code CombatEngineAPI.getMapWidth()}; the map spans -w/2..w/2
 * @param mapHeight {@code getMapHeight()}
 * @param objectiveCount {@code getObjectives().size()}
 * @param combatOver {@code isCombatOver()}
 */
public record JointBattlefield(float mapWidth, float mapHeight, int objectiveCount, boolean combatOver) {

    public boolean contains(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            return false;
        }
        return Math.abs(x) <= mapWidth / 2f && Math.abs(y) <= mapHeight / 2f;
    }
}
