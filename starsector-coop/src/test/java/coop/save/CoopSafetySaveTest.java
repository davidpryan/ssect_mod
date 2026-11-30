package coop.save;

import coop.config.CoopOptionsRegistry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #115: the co-op safety save's schedule, and that each one becomes a paired save on both games
 * through the existing checkpoint chain.
 */
class CoopSafetySaveTest {

    private static final long MIN = 60_000L;

    /** A frame for a live host session at {@code now}, campaign clock {@code clock}. */
    private static CoopSafetySave.Frame host(long now, long clock) {
        return new CoopSafetySave.Frame(true, 10, now, clock, false);
    }

    /** Stands in for the engine: the autosave runs the save hooks the way the game does. */
    private static final class Target implements CoopSaveCheckpoint.AutosaveTarget {
        boolean canAutosave = true;
        boolean runsHooks = true;
        int autosaves;
        CoopSafetySave safety;
        CoopSaveCheckpoint checkpoint;
        long now;
        long clock;

        @Override
        public boolean canAutosaveNow() {
            return canAutosave;
        }

        @Override
        public void autosave() {
            autosaves++;
            if (!runsHooks) {
                return;
            }
            if (checkpoint != null) {
                checkpoint.beforeLocalSave();
                checkpoint.onLocalGameSaved(CoopSaveCheckpoint.REASON_HOST_SAVE, now);
            } else if (safety != null) {
                safety.noteLocalSave(now, clock);
            }
        }
    }

    // ---- the pure helpers -----------------------------------------------------------------------

    @Test
    void theIntervalIsMinutesClampedAndZeroIsOff() {
        assertEquals(0L, CoopSafetySave.intervalMillis(0));
        assertEquals(0L, CoopSafetySave.intervalMillis(-5));
        assertEquals(10 * MIN, CoopSafetySave.intervalMillis(10));
        assertEquals(60 * MIN, CoopSafetySave.intervalMillis(600));
    }

    @Test
    void unreadableOptionTextIsTheShippedDefault() {
        assertEquals(CoopSafetySave.DEFAULT_MINUTES, CoopSafetySave.parseMinutes(null));
        assertEquals(CoopSafetySave.DEFAULT_MINUTES, CoopSafetySave.parseMinutes(" "));
        assertEquals(CoopSafetySave.DEFAULT_MINUTES, CoopSafetySave.parseMinutes("ten"));
        assertEquals(0, CoopSafetySave.parseMinutes("0"));
        assertEquals(0, CoopSafetySave.parseMinutes("-3"));
        assertEquals(25, CoopSafetySave.parseMinutes(" 25 "));
        assertEquals(CoopSafetySave.MAX_MINUTES, CoopSafetySave.parseMinutes("999"));
    }

    @Test
    void theOptionShipsOnAtTenMinutesAsAHostPolicy() {
        CoopOptionsRegistry.Option option = CoopOptionsRegistry.require(CoopOptionsRegistry.SAFETY_SAVE_MINUTES);
        assertEquals(CoopOptionsRegistry.Tier.POLICY, option.tier());
        assertEquals(String.valueOf(CoopSafetySave.DEFAULT_MINUTES), option.defaultValue());
        assertEquals(0, option.min());
        assertEquals(CoopSafetySave.MAX_MINUTES, option.max());
        assertEquals(CoopSafetySave.DEFAULT_MINUTES, CoopSafetySave.parseMinutes(option.defaultValue()));
    }

    @Test
    void dueOnlyOnceTheIntervalHasRunOut() {
        assertFalse(CoopSafetySave.isDue(0L, 10 * MIN - 1, 10 * MIN));
        assertTrue(CoopSafetySave.isDue(0L, 10 * MIN, 10 * MIN));
        assertFalse(CoopSafetySave.isDue(0L, 99 * MIN, 0L));
    }

    // ---- the schedule ---------------------------------------------------------------------------

    @Test
    void theTimerCountsFromTheSessionStartNotFromTheLoad() {
        CoopSafetySave safety = new CoopSafetySave();
        Target target = new Target();
        target.safety = safety;

        // No session yet: nothing, however long it has been.
        assertFalse(safety.tick(new CoopSafetySave.Frame(false, 10, 50 * MIN, 1L, false), target));
        // The session starts at minute 50; nine minutes in, still nothing.
        assertFalse(safety.tick(host(50 * MIN, 100L), target));
        assertFalse(safety.tick(host(59 * MIN, 200L), target));
        assertEquals(0, target.autosaves);
        // Ten minutes in: one save, and not again on the next frame.
        target.now = 60 * MIN;
        target.clock = 300L;
        assertTrue(safety.tick(host(60 * MIN, 300L), target));
        assertFalse(safety.tick(host(60 * MIN + 16, 301L), target));
        assertEquals(1, target.autosaves);
        assertEquals(1L, safety.safetySavesTaken());
    }

    @Test
    void itSavesAgainEveryIntervalWhilePlayGoesOn() {
        CoopSafetySave safety = new CoopSafetySave();
        Target target = new Target();
        target.safety = safety;
        safety.evaluate(host(0L, 0L));
        int saves = 0;
        for (long now = 0L; now <= 35 * MIN; now += 1000L) {
            target.now = now;
            target.clock = now; // the campaign clock moves with play
            if (safety.tick(host(now, now), target)) {
                saves++;
            }
        }
        assertEquals(3, saves); // minutes 10, 20, 30
        assertEquals(3, target.autosaves);
    }

    @Test
    void zeroMinutesTurnsItOff() {
        CoopSafetySave safety = new CoopSafetySave();
        Target target = new Target();
        safety.evaluate(new CoopSafetySave.Frame(true, 0, 0L, 0L, false));
        assertEquals(CoopSafetySave.Hold.OFF,
                safety.evaluate(new CoopSafetySave.Frame(true, 0, 90 * MIN, 5L, false)));
        assertFalse(safety.tick(new CoopSafetySave.Frame(true, 0, 90 * MIN, 5L, false), target));
        assertEquals(0, target.autosaves);
    }

    @Test
    void theGuestNeverRunsIt() {
        CoopSafetySave safety = new CoopSafetySave();
        Target target = new Target();
        for (long now = 0L; now <= 30 * MIN; now += MIN) {
            assertFalse(safety.tick(new CoopSafetySave.Frame(false, 10, now, now, false), target));
        }
        assertEquals(0, target.autosaves);
    }

    @Test
    void anyOtherSaveRestartsTheCount() {
        CoopSafetySave safety = new CoopSafetySave();
        Target target = new Target();
        target.safety = safety;
        safety.evaluate(host(0L, 0L));
        // An F5 (or the game's own autosave) at minute 8.
        safety.noteLocalSave(8 * MIN, 800L);
        assertEquals(CoopSafetySave.Hold.NOT_DUE, safety.evaluate(host(10 * MIN, 1000L)));
        assertFalse(safety.tick(host(17 * MIN, 1700L), target));
        target.now = 18 * MIN;
        target.clock = 1800L;
        assertTrue(safety.tick(host(18 * MIN, 1800L), target));
        assertEquals(1, target.autosaves);
    }

    @Test
    void aPausedGameWhoseDateHasNotMovedIsNotSavedAgain() {
        CoopSafetySave safety = new CoopSafetySave();
        Target target = new Target();
        target.safety = safety;
        safety.evaluate(host(0L, 500L));
        assertEquals(CoopSafetySave.Hold.CLOCK_STILL, safety.evaluate(host(30 * MIN, 500L)));
        assertFalse(safety.tick(host(30 * MIN, 500L), target));
        assertEquals(0, target.autosaves);
        // The moment the clock moves, the overdue save runs.
        target.now = 31 * MIN;
        target.clock = 501L;
        assertTrue(safety.tick(host(31 * MIN, 501L), target));
    }

    @Test
    void aBattleOnEitherSideHoldsTheSaveUntilItEnds() {
        CoopSafetySave safety = new CoopSafetySave();
        Target target = new Target();
        target.safety = safety;
        safety.evaluate(host(0L, 0L));
        CoopSafetySave.Frame inBattle = new CoopSafetySave.Frame(true, 10, 12 * MIN, 1200L, true);
        assertEquals(CoopSafetySave.Hold.BATTLE, safety.evaluate(inBattle));
        assertFalse(safety.tick(inBattle, target));
        assertEquals(0, target.autosaves);
        target.now = 15 * MIN;
        target.clock = 1500L;
        assertTrue(safety.tick(host(15 * MIN, 1500L), target));
        assertEquals(1, target.autosaves);
    }

    @Test
    void anOpenScreenHoldsTheSaveAndItRunsWhenTheScreenCloses() {
        CoopSafetySave safety = new CoopSafetySave();
        Target target = new Target();
        target.safety = safety;
        target.canAutosave = false;
        safety.evaluate(host(0L, 0L));
        assertFalse(safety.tick(host(10 * MIN, 1000L), target));
        assertFalse(safety.tick(host(11 * MIN, 1100L), target));
        assertEquals(0, target.autosaves);
        target.canAutosave = true;
        target.now = 12 * MIN;
        target.clock = 1200L;
        assertTrue(safety.tick(host(12 * MIN, 1200L), target));
        assertEquals(1, target.autosaves);
    }

    @Test
    void anAutosaveThatNeverReachedTheHooksIsNotRetriedEveryFrame() {
        CoopSafetySave safety = new CoopSafetySave();
        Target target = new Target();
        target.safety = safety;
        target.runsHooks = false;
        safety.evaluate(host(0L, 0L));
        assertTrue(safety.tick(host(10 * MIN, 1000L), target));
        assertEquals(0L, safety.safetySavesTaken());
        // Next frames: not due again until another full interval.
        assertFalse(safety.tick(host(10 * MIN + 16, 1001L), target));
        assertFalse(safety.tick(host(19 * MIN, 1900L), target));
        assertEquals(1, target.autosaves);
        assertTrue(safety.tick(host(20 * MIN, 2000L), target));
        assertEquals(2, target.autosaves);
    }

    @Test
    void anAutosaveThatThrowsIsSwallowedAndRetriedNextInterval() {
        CoopSafetySave safety = new CoopSafetySave();
        CoopSaveCheckpoint.AutosaveTarget throwing = new CoopSaveCheckpoint.AutosaveTarget() {
            @Override
            public boolean canAutosaveNow() {
                return true;
            }

            @Override
            public void autosave() {
                throw new IllegalStateException("disk full");
            }
        };
        safety.evaluate(host(0L, 0L));
        assertTrue(safety.tick(host(10 * MIN, 1000L), throwing));
        assertFalse(safety.tick(host(11 * MIN, 1100L), throwing));
        assertEquals(10 * MIN, safety.lastSaveAtMillis());
    }

    @Test
    void aNewSessionStartsANewCount() {
        CoopSafetySave safety = new CoopSafetySave();
        Target target = new Target();
        safety.evaluate(host(0L, 0L));
        // The session drops at minute 9 and a new one starts at minute 30.
        safety.evaluate(new CoopSafetySave.Frame(false, 10, 9 * MIN, 900L, false));
        assertEquals(CoopSafetySave.Hold.NOT_DUE, safety.evaluate(host(30 * MIN, 3000L)));
        assertFalse(safety.tick(host(39 * MIN, 3900L), target));
        assertEquals(0, target.autosaves);
    }

    // ---- pairing through the checkpoint chain ---------------------------------------------------

    /** The host's hooks restart the timer and send the checkpoint; the guest saves the copy. */
    @Test
    void aSafetySaveIsAPairedSaveOnBothGames() {
        CoopSafetySave safety = new CoopSafetySave();
        CoopSaveCheckpoint hostCheckpoint = new CoopSaveCheckpoint();
        CoopSaveCheckpoint guestCheckpoint = new CoopSaveCheckpoint();
        Target hostTarget = new Target();
        hostTarget.checkpoint = hostCheckpoint;
        String[] hostTag = {""};
        hostCheckpoint.setPairTags(new CoopSaveCheckpoint.PairTags() {
            private int minted;

            @Override
            public boolean mintsOnSave() {
                return true;
            }

            @Override
            public void mint() {
                hostTag[0] = "tag-" + (++minted);
            }

            @Override
            public String currentTag() {
                return hostTag[0];
            }

            @Override
            public void adopt(String tag, long tagClock) {
            }
        });
        List<String> guestAdopted = new ArrayList<>();
        guestCheckpoint.setPairTags(new CoopSaveCheckpoint.PairTags() {
            @Override
            public boolean mintsOnSave() {
                return false;
            }

            @Override
            public void mint() {
            }

            @Override
            public String currentTag() {
                return "";
            }

            @Override
            public void adopt(String tag, long tagClock) {
                guestAdopted.add(tag);
            }
        });
        // The wire: the checkpoint the host sends is the one the guest receives.
        hostCheckpoint.setSender((checkpointId, reason) -> {
            guestCheckpoint.onCheckpointReceived(checkpointId, reason, hostTag[0], 1000L, hostTarget.now);
            return true;
        });
        hostCheckpoint.setLocalSaveListener(() -> safety.noteLocalSave(hostTarget.now, hostTarget.clock));
        Target guestTarget = new Target();
        guestTarget.runsHooks = false;

        safety.evaluate(host(0L, 0L));
        hostTarget.now = 10 * MIN;
        hostTarget.clock = 1000L;
        assertTrue(safety.tick(host(10 * MIN, 1000L), hostTarget));
        assertEquals(1L, safety.safetySavesTaken());
        assertEquals(10 * MIN, safety.lastSaveAtMillis());
        assertTrue(guestCheckpoint.isAutosavePending());
        assertEquals("tag-1", guestCheckpoint.pendingPairTag());

        assertTrue(guestCheckpoint.tick(guestTarget, 10 * MIN + 16));
        assertEquals(1, guestTarget.autosaves);
        assertEquals(List.of("tag-1"), guestAdopted);
    }

    @Test
    void theLocalSaveListenerSkipsTheSessionEndNoticeAndCannotBreakTheCheckpoint() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        int[] heard = {0};
        checkpoint.setLocalSaveListener(() -> heard[0]++);
        checkpoint.onLocalGameSaved(CoopSaveCheckpoint.REASON_HOST_SAVE, 1_000L);
        checkpoint.onLocalGameSaved(CoopSaveCheckpoint.REASON_SESSION_END, 10_000L);
        assertEquals(1, heard[0]);

        int[] sent = {0};
        checkpoint.setSender((id, reason) -> {
            sent[0]++;
            return true;
        });
        checkpoint.setLocalSaveListener(() -> {
            throw new IllegalStateException("listener bug");
        });
        assertTrue(checkpoint.onLocalGameSaved(CoopSaveCheckpoint.REASON_HOST_SAVE, 20_000L));
        assertEquals(1, sent[0]);
    }
}
