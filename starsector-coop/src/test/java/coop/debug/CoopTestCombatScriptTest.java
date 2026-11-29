package coop.debug;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The test bot's in-battle timeline, without a combat engine. */
class CoopTestCombatScriptTest {

    @Test
    void theOpeningPauseIsLiftedOnceAfterTheDeploymentScreen() {
        CoopTestCombatScript script = CoopTestCombatScript.of(30, 0, 40, 0L).withUnpauseAtStart(true);
        script.start(0f);
        assertFalse(script.unpauseNow(0.1f, true, true, true), "never while the deployment screen is up");
        assertFalse(script.unpauseNow(5f, true, true, true));
        assertTrue(script.unpauseNow(6f, true, false, false), "the host pressed Done and the battle sat paused");
        assertFalse(script.unpauseNow(6.1f, true, false, false), "once only");
        assertTrue(script.describe().contains("unpause=done"), script.describe());
    }

    @Test
    void aPauseThePersonMakesLaterIsLeftAlone() {
        CoopTestCombatScript script = CoopTestCombatScript.of(30, 0, 40, 0L).withUnpauseAtStart(true);
        script.start(0f);
        script.unpauseNow(1f, true, true, false);
        assertFalse(script.unpauseNow(2f, false, false, false), "running already");
        assertFalse(script.unpauseNow(2f + CoopTestCombatScript.UNPAUSE_WINDOW_SECONDS + 0.1f, true, false, false),
                "past the window the pause is the person's");
    }

    @Test
    void aDeploymentScreenThatOpensLateDoesNotFindTheWindowSpent() {
        CoopTestCombatScript script = CoopTestCombatScript.of(30, 0, 40, 0L).withUnpauseAtStart(true);
        script.start(0f);
        assertFalse(script.unpauseNow(0f, true, false, false), "the first frames, before the screen shows");
        assertFalse(script.unpauseNow(0.2f, true, true, false));
        assertTrue(script.unpauseNow(8f, true, false, false));
    }

    @Test
    void withoutTheAskTheScriptNeverUnpauses() {
        CoopTestCombatScript script = CoopTestCombatScript.of(30, 0, 40, 0L);
        script.start(0f);
        assertFalse(script.unpauseNow(2f, true, false, false));
        assertFalse(script.describe().contains("unpause"));
    }

    @Test
    void nothingIsDueBeforeTheBattleStarts() {
        CoopTestCombatScript script = CoopTestCombatScript.of(0, 1, 0, 0L);
        assertEquals(List.of(), script.due(100f, 3, 0));
    }

    @Test
    void reservesAreDeployedOneFrameBeforeTheKill() {
        CoopTestCombatScript script = CoopTestCombatScript.of(5, 0, 8, 0L);
        script.start(10f);
        assertEquals(List.of(), script.due(14f, 0, 2), "not yet at killEnemiesAfter");
        assertEquals(List.of(CoopTestCombatScript.Step.DEPLOY_ENEMY_RESERVES), script.due(15f, 0, 2));
        script.markReservesDeployed();
        assertEquals(List.of(CoopTestCombatScript.Step.KILL_ENEMIES), script.due(15.1f, 2, 0));
        script.markEnemiesKilled(2);
        assertEquals(List.of(), script.due(16f, 0, 0));
        assertEquals(List.of(CoopTestCombatScript.Step.END), script.due(18f, 0, 0));
        script.markEnded();
        assertEquals(List.of(), script.due(30f, 0, 0), "nothing after the end");
        assertEquals(2, script.enemiesKilledCount());
    }

    @Test
    void partnerKillsRunOncePerRequestedShipEvenWhenNoneIsOnTheField() {
        CoopTestCombatScript script = CoopTestCombatScript.of(1, 2, 3, 0L);
        script.start(0f);
        assertEquals(List.of(CoopTestCombatScript.Step.KILL_ENEMIES, CoopTestCombatScript.Step.KILL_PARTNER),
                script.due(1f, 1, 0));
        script.markEnemiesKilled(1);
        script.markPartnerKilled("m1");
        assertEquals(List.of(CoopTestCombatScript.Step.KILL_PARTNER), script.due(1.5f, 0, 0));
        script.markPartnerKilled(null);
        assertEquals(List.of(), script.due(2f, 0, 0));
        assertEquals(List.of("m1"), script.partnerKilledIds());
        assertTrue(script.describe().contains("partnerKilled=[m1]"));
    }

    @Test
    void endIsDueEvenWhenNoEnemyEverDeployed() {
        CoopTestCombatScript script = CoopTestCombatScript.of(2, 0, 4, 0L);
        script.start(0f);
        assertEquals(List.of(), script.due(3f, 0, 0), "no enemies, no reserves: nothing to kill");
        assertEquals(List.of(CoopTestCombatScript.Step.END), script.due(4f, 0, 0));
    }

    @Test
    void startIsIdempotentAndElapsedCountsFromTheFirstFrame() {
        CoopTestCombatScript script = CoopTestCombatScript.of(1, 0, 1, 0L);
        assertFalse(script.started());
        script.start(50f);
        script.start(70f);
        assertEquals(5f, script.elapsed(55f));
    }

    @Test
    void anArmThatNeverMetABattleExpires() {
        CoopTestCombatScript script = CoopTestCombatScript.of(1, 0, 1, 1_000L);
        assertFalse(script.expired(1_000L + CoopTestCombatScript.ARM_TTL_MILLIS));
        assertTrue(script.expired(1_001L + CoopTestCombatScript.ARM_TTL_MILLIS));
        script.start(0f);
        assertFalse(script.expired(Long.MAX_VALUE), "a started script never expires mid-battle");
    }

    @Test
    void badValuesAreRefusedNotClamped() {
        assertThrows(IllegalArgumentException.class, () -> CoopTestCombatScript.of(-1, 0, 1, 0L));
        assertThrows(IllegalArgumentException.class, () -> CoopTestCombatScript.of(Double.NaN, 0, 1, 0L));
        assertThrows(IllegalArgumentException.class, () -> CoopTestCombatScript.of(1, 0, 601, 0L));
        assertThrows(IllegalArgumentException.class, () -> CoopTestCombatScript.of(5, 0, 4, 0L));
        assertThrows(IllegalArgumentException.class, () -> CoopTestCombatScript.of(1, 6, 2, 0L));
        assertThrows(IllegalArgumentException.class, () -> CoopTestCombatScript.of(1, -1, 2, 0L));
    }

    @Test
    void enemiesCanBeSoftenedSoAnIdleFleetSurvivesTheTest() {
        CoopTestCombatScript plain = CoopTestCombatScript.of(90, 0, 100, 0L);
        assertEquals(1f, plain.enemyDamage(), 0.0001f, "full strength unless asked");
        assertFalse(plain.describe().contains("enemyDamage"));
        CoopTestCombatScript soft = CoopTestCombatScript.of(90, 0, 100, 0L).withEnemyDamage(0.15);
        assertEquals(0.15f, soft.enemyDamage(), 0.0001f);
        assertTrue(soft.describe().endsWith("enemyDamage=0.15"), soft.describe());
        assertThrows(IllegalArgumentException.class, () -> plain.withEnemyDamage(1.5));
        assertThrows(IllegalArgumentException.class, () -> plain.withEnemyDamage(-0.1));
        assertThrows(IllegalArgumentException.class, () -> plain.withEnemyDamage(Double.NaN));
    }

    @Test
    void autoDeployIsOffUnlessAskedAndItsResultShowsInTheState() {
        CoopTestCombatScript plain = CoopTestCombatScript.of(30, 0, 40, 0L);
        assertFalse(plain.autoDeploy());
        assertFalse(plain.describe().contains("autoDeploy"), plain.describe());

        CoopTestCombatScript script = CoopTestCombatScript.of(30, 0, 40, 0L).withAutoDeploy(true);
        assertTrue(script.autoDeploy());
        assertTrue(script.describe().contains("autoDeploy=pending"), script.describe());
        script.noteAutoDeploy("applied");
        assertTrue(script.describe().contains("autoDeploy=applied"), script.describe());
        script.noteAutoDeploy(null);
        assertTrue(script.describe().contains("autoDeploy=pending"), "a null result reads as not yet");
    }

    @Test
    void withNoDeploymentScreenTheOpeningPauseIsStillLiftedAfterTheGrace() {
        // Auto-deploy opens the battle without the screen; a pause the battle opens with still goes.
        CoopTestCombatScript script = CoopTestCombatScript.of(30, 0, 40, 0L).withUnpauseAtStart(true)
                .withAutoDeploy(true);
        script.start(0f);
        assertFalse(script.unpauseNow(0.5f, true, false, false), "the first moments are left alone");
        assertTrue(script.unpauseNow(1.6f, true, false, false));
        assertFalse(script.unpauseNow(2f, true, false, false), "once only");
    }
}
