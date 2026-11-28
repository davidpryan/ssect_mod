package coop.campaign;

/**
 * Archon track, answer 4a: the vanilla skill respec (Character screen, 1 story point, 0% bonus XP)
 * is made free by giving the point back.
 *
 * <p>Vanilla has no respec event, so this watches three numbers between campaign ticks. A respec is
 * the only thing that lowers the player's summed skill levels, and it refunds skill points while it
 * spends one story point. When all three move that way in one interval, one story point is owed.
 * Nothing else matches: spending a story point elsewhere never lowers a skill, and levelling up
 * raises points without lowering skills.
 *
 * <p>Pure: the caller reads the numbers and pays the refund. With the shared story point pool on,
 * the spend and the refund both mirror to the partner and cancel out.
 */
public final class CoopFreeRespec {

    private boolean primed;
    private int lastStoryPoints;
    private float lastSkillLevels;
    private int lastPoints;

    /**
     * One observation. Returns how many story points to give back now (0 or 1).
     *
     * @param storyPoints unspent story points
     * @param skillLevels the sum of every skill level the player has (elite counts 2)
     * @param points      unspent skill points
     */
    public int observe(int storyPoints, float skillLevels, int points) {
        int refund = 0;
        if (primed && skillLevels < lastSkillLevels - 0.5f && points > lastPoints
                && storyPoints < lastStoryPoints) {
            refund = 1;
        }
        primed = true;
        lastStoryPoints = storyPoints + refund;
        lastSkillLevels = skillLevels;
        lastPoints = points;
        return refund;
    }

    /** Forget the baseline, so the next observation only primes. */
    public void reset() {
        primed = false;
    }
}
