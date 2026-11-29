package coop.debug;

import java.util.ArrayList;
import java.util.List;

/**
 * Test bot: what the harness does inside the next campaign battle, armed by the bridge's
 * {@code battle} verb and run by {@link CoopTestHarnessCombatPlugin}. Pure: the timeline, the
 * validation and the expiry live here so they can be tested without a combat engine.
 *
 * <p>The timeline is in combat seconds counted from the first frame the plugin sees, paused time
 * included, because the deployment screen holds the engine paused and the bot needs the script to
 * make progress (or to say in the log that it could not) either way.
 *
 * <ol>
 *   <li>At {@link #killEnemiesAfter}: destroy every deployed enemy ship (deploying reserves first),
 *       so the battle is won with kills and vanilla grants experience.</li>
 *   <li>At the same moment, destroy up to {@link #killPartnerShips} of the partner's ships, for the
 *       recovery-offer check.</li>
 *   <li>At {@link #endAfter}: end the battle with the player side as winner.</li>
 * </ol>
 *
 * <p>An armed script that never meets a battle expires after {@link #ARM_TTL_MILLIS}, so a run that
 * stopped halfway cannot surprise a later, real battle.
 */
public final class CoopTestCombatScript {

    /** How long an armed script waits for its battle before it disarms itself. */
    public static final long ARM_TTL_MILLIS = 10L * 60L * 1000L;

    /** Upper bound on every timeline value, in combat seconds. */
    public static final float MAX_SECONDS = 600f;

    /** Upper bound on partner ships the script may destroy. */
    public static final int MAX_PARTNER_KILLS = 5;

    /** One thing the plugin should do this frame. */
    public enum Step { DEPLOY_ENEMY_RESERVES, KILL_ENEMIES, KILL_PARTNER, END }

    public final float killEnemiesAfter;
    public final int killPartnerShips;
    public final float endAfter;
    public final long armedAtMillis;

    private float startedAt = Float.NaN;
    private boolean reservesDeployed;
    private boolean enemiesKilled;
    private int partnerKilled;
    private boolean ended;
    private int enemiesKilledCount;
    private final List<String> partnerKilledIds = new ArrayList<>();

    /**
     * How long after the deployment screen goes the script still lifts a pause. The battle opens
     * paused once the host presses Done (the second Mac run's host had to press Space); a pause the
     * person makes later in the fight is theirs and is left alone.
     */
    public static final float UNPAUSE_WINDOW_SECONDS = 3f;
    private boolean unpauseAtStart;
    private boolean unpauseDone;
    private float clearSince = Float.NaN;
    private boolean deploymentSeen;
    /** Before the deployment screen has shown, how long the start of a battle is left alone. */
    public static final float NO_SCREEN_GRACE_SECONDS = 1.5f;

    private CoopTestCombatScript(float killEnemiesAfter, int killPartnerShips, float endAfter,
                                 long armedAtMillis) {
        this.killEnemiesAfter = killEnemiesAfter;
        this.killPartnerShips = killPartnerShips;
        this.endAfter = endAfter;
        this.armedAtMillis = armedAtMillis;
    }

    /**
     * Validated construction. A negative, non-finite or out-of-range value is refused rather than
     * clamped: a bot that asked for something else should hear so.
     */
    public static CoopTestCombatScript of(double killEnemiesAfter, int killPartnerShips, double endAfter,
                                          long armedAtMillis) {
        requireSeconds("killEnemiesAfter", killEnemiesAfter);
        requireSeconds("endAfter", endAfter);
        if (killPartnerShips < 0 || killPartnerShips > MAX_PARTNER_KILLS) {
            throw new IllegalArgumentException("killPartnerShips must be 0.." + MAX_PARTNER_KILLS
                    + ", got " + killPartnerShips);
        }
        if (endAfter < killEnemiesAfter) {
            throw new IllegalArgumentException("endAfter (" + endAfter + ") must not be before killEnemiesAfter ("
                    + killEnemiesAfter + ")");
        }
        return new CoopTestCombatScript((float) killEnemiesAfter, killPartnerShips, (float) endAfter,
                armedAtMillis);
    }

    private static void requireSeconds(String name, double value) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0d || value > MAX_SECONDS) {
            throw new IllegalArgumentException(name + " must be 0.." + (int) MAX_SECONDS + " seconds, got " + value);
        }
    }

    /** True once the arm has waited too long for a battle that never started. */
    public boolean expired(long nowMillis) {
        return !started() && nowMillis - armedAtMillis > ARM_TTL_MILLIS;
    }

    public boolean started() {
        return !Float.isNaN(startedAt);
    }

    /** First battle frame: the clock the timeline counts from. Idempotent. */
    public void start(float combatSeconds) {
        if (!started()) {
            startedAt = combatSeconds;
        }
    }

    /** Seconds since {@link #start}, or 0 before it. */
    public float elapsed(float combatSeconds) {
        return started() ? Math.max(0f, combatSeconds - startedAt) : 0f;
    }

    /**
     * The steps due at this moment, in the order they must run. Enemy reserves are deployed one frame
     * before the kill (a ship spawned this frame is not reliably killable until the next).
     *
     * @param enemiesDeployed live enemy ships on the field now
     * @param enemyReserves   enemy ships still in reserve now
     */
    public List<Step> due(float combatSeconds, int enemiesDeployed, int enemyReserves) {
        List<Step> steps = new ArrayList<>();
        if (!started() || ended) {
            return steps;
        }
        float t = elapsed(combatSeconds);
        if (t >= killEnemiesAfter) {
            if (!reservesDeployed && enemyReserves > 0) {
                steps.add(Step.DEPLOY_ENEMY_RESERVES);
                return steps;
            }
            if (!enemiesKilled && enemiesDeployed > 0) {
                steps.add(Step.KILL_ENEMIES);
            }
            if (partnerKilled < killPartnerShips) {
                steps.add(Step.KILL_PARTNER);
            }
        }
        if (t >= endAfter) {
            steps.add(Step.END);
        }
        return steps;
    }

    public void markReservesDeployed() {
        reservesDeployed = true;
    }

    public void markEnemiesKilled(int count) {
        enemiesKilled = true;
        enemiesKilledCount += Math.max(0, count);
    }

    /** One partner ship destroyed; a null id (none left to destroy) also counts, so the step ends. */
    public void markPartnerKilled(String memberIdOrNull) {
        partnerKilled++;
        if (memberIdOrNull != null) {
            partnerKilledIds.add(memberIdOrNull);
        }
    }

    public void markEnded() {
        ended = true;
    }

    public boolean ended() {
        return ended;
    }

    public int enemiesKilledCount() {
        return enemiesKilledCount;
    }

    public List<String> partnerKilledIds() {
        return List.copyOf(partnerKilledIds);
    }

    /** Asks the script to lift the pause the battle opens with (the bridge's {@code unpause} argument). */
    /**
     * The share of their weapons' damage the enemy ships deal, 0 to 1 (1 leaves them as they are).
     * A test battle the runner leaves to the script can stand idle for a minute or more while the
     * partner picks and flies a ship; at full strength two pirate Kites wiped out an idle host fleet
     * in about 30 seconds, and the host respawned in another system. Softened, the enemies still
     * fire and hit, and the script ends the fight before anyone is lost.
     */
    private float enemyDamage = 1f;

    /** See {@link #enemyDamage()}. A value outside 0..1 or not finite is refused. */
    public CoopTestCombatScript withEnemyDamage(double share) {
        if (Double.isNaN(share) || Double.isInfinite(share) || share < 0d || share > 1d) {
            throw new IllegalArgumentException("enemyDamage must be 0..1, got " + share);
        }
        this.enemyDamage = (float) share;
        return this;
    }

    public float enemyDamage() {
        return enemyDamage;
    }

    public CoopTestCombatScript withUnpauseAtStart(boolean on) {
        this.unpauseAtStart = on;
        return this;
    }

    public boolean unpauseAtStart() {
        return unpauseAtStart;
    }

    /**
     * True on the one frame the plugin should unpause: the deployment screen and every dialog are
     * gone, the battle is paused, and that is within {@link #UNPAUSE_WINDOW_SECONDS} of the screen
     * going. Never again after that window, so a pause the person makes mid-fight stays. Until the
     * deployment screen has been seen, the first {@link #NO_SCREEN_GRACE_SECONDS} do not count: a
     * screen that opens a frame or two into the battle must not find the window already spent. Pure.
     *
     * @param now combat seconds including paused time ({@code getTotalElapsedTime(true)})
     */
    public boolean unpauseNow(float now, boolean paused, boolean deploymentScreen, boolean dialog) {
        if (!unpauseAtStart || unpauseDone) {
            return false;
        }
        if (deploymentScreen || dialog) {
            deploymentSeen |= deploymentScreen;
            clearSince = Float.NaN;
            return false;
        }
        if (!deploymentSeen && elapsed(now) < NO_SCREEN_GRACE_SECONDS) {
            return false;
        }
        if (Float.isNaN(clearSince)) {
            clearSince = now;
        }
        if (now - clearSince > UNPAUSE_WINDOW_SECONDS) {
            unpauseDone = true;
            return false;
        }
        if (paused) {
            unpauseDone = true;
            return true;
        }
        return false;
    }

    /**
     * Whether the battle should open with both fleets already deployed and no deployment screen
     * (the expanded run's {@code battle autoDeploy=true}). Vanilla has that path inside the combat
     * engine (its pre-deploy switch, which deploys every ship on both sides and skips the screen);
     * {@link CoopTestAutoDeploy} turns it on from the harness plugin's {@code init}, before the
     * battle decides, and off again on the first frame. Test battles only: the switch is read from
     * this armed script, which only the bridge can arm.
     */
    private boolean autoDeploy;
    /** What became of the request: "", "applied", "skipped: why" or "failed: why". */
    private String autoDeployResult = "";

    public CoopTestCombatScript withAutoDeploy(boolean on) {
        this.autoDeploy = on;
        return this;
    }

    public boolean autoDeploy() {
        return autoDeploy;
    }

    public void noteAutoDeploy(String result) {
        this.autoDeployResult = result == null ? "" : result;
    }

    public String autoDeployResult() {
        return autoDeployResult;
    }

    /** One-line state for the log and for the bridge's {@code combatscript} read. */
    public String describe() {
        return "killEnemiesAfter=" + killEnemiesAfter + "s killPartnerShips=" + killPartnerShips
                + " endAfter=" + endAfter + "s started=" + started() + " enemiesKilled=" + enemiesKilledCount
                + " partnerKilled=" + partnerKilledIds + " ended=" + ended
                + (unpauseAtStart ? " unpause=" + (unpauseDone ? "done" : "pending") : "")
                + (enemyDamage < 1f ? " enemyDamage=" + enemyDamage : "")
                + (autoDeploy ? " autoDeploy=" + (autoDeployResult.isEmpty() ? "pending" : autoDeployResult) : "");
    }
}
