package coop.save;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import coop.testing.LogCapture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The coordinated-save rules. Two of them are engine facts rather than preferences and are the whole
 * reason this class exists: {@code CampaignUIAPI.autosave()} silently does nothing while a dialog is
 * open (so a checkpoint has to be parked and retried), and a host save can fire twice in quick
 * succession (so the send has to debounce or the guest saves twice for one host save).
 */
class CoopSaveCheckpointTest {

    // ---- Guest: deferral around dialogs ---------------------------------------------------------

    @Test
    void anAutosaveIsRetriedWhileAScreenIsOpenAndPerformedExactlyOnceWhenItClears() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = false;

        checkpoint.onCheckpointReceived(1L, "host save", 1_000L);
        assertTrue(checkpoint.isAutosavePending());

        // Three frames behind an open dialog: nothing happens, and the request survives.
        assertFalse(checkpoint.tick(target, 1_016L));
        assertFalse(checkpoint.tick(target, 1_032L));
        assertFalse(checkpoint.tick(target, 1_048L));
        assertEquals(0, target.autosaves);
        assertTrue(checkpoint.isAutosavePending());

        target.canAutosave = true;
        assertTrue(checkpoint.tick(target, 1_064L));
        assertEquals(1, target.autosaves);
        assertFalse(checkpoint.isAutosavePending());

        // And it does not fire again on every subsequent frame.
        assertFalse(checkpoint.tick(target, 1_080L));
        assertEquals(1, target.autosaves);
    }

    @Test
    void aClearScreenAutosavesOnTheVeryNextTick() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = true;

        checkpoint.onCheckpointReceived(1L, "host save", 1_000L);
        assertTrue(checkpoint.tick(target, 1_016L));

        assertEquals(1, target.autosaves);
    }

    @Test
    void tickDoesNothingWithoutACheckpoint() {
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = true;

        assertFalse(new CoopSaveCheckpoint().tick(target, 1_000L));

        assertEquals(0, target.autosaves);
    }

    // ---- Guest: duplicate suppression -----------------------------------------------------------

    @Test
    void arepeatedCheckpointIdIsIgnored() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = true;

        checkpoint.onCheckpointReceived(7L, "host save", 1_000L);
        assertTrue(checkpoint.tick(target, 1_016L));
        // A resend of the same checkpoint (flaky link, host retry) must not save a second time.
        checkpoint.onCheckpointReceived(7L, "host save", 1_100L);

        assertFalse(checkpoint.isAutosavePending());
        assertFalse(checkpoint.tick(target, 1_116L));
        assertEquals(1, target.autosaves);
    }

    @Test
    void checkpointsArrivingWhileOneIsParkedCollapseIntoASingleAutosave() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = false;

        checkpoint.onCheckpointReceived(1L, "host save", 1_000L);
        checkpoint.tick(target, 1_016L);
        checkpoint.onCheckpointReceived(2L, "host save", 5_000L);
        checkpoint.onCheckpointReceived(3L, "host save", 9_000L);

        target.canAutosave = true;
        assertTrue(checkpoint.tick(target, 9_016L));
        assertFalse(checkpoint.tick(target, 9_032L));
        assertEquals(1, target.autosaves);
    }

    @Test
    void aSupersedingCheckpointDoesNotExtendTheSafetyCap() {
        // One autosave, one episode clock: a host saving on a timer while the player sits in a
        // dialog must not be able to push the cap out forever.
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = false;

        checkpoint.onCheckpointReceived(1L, "host save", 1_000L);
        checkpoint.onCheckpointReceived(2L, "host save", 20_000L);
        checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.SAFETY_CAP_MILLIS);

        assertFalse(checkpoint.isAutosavePending());
    }

    // ---- Guest: the session-end checkpoint must not save ----------------------------------------

    /**
     * The defect: {@code CoopModPlugin.onGameLoad} sends this checkpoint <em>after</em> the engine has
     * swapped the sector out, and the campaign the host just left was never written — Starsector does
     * not autosave the current game when you load another one. Saving on it replaced the guest's
     * coordinated autosave with one ahead of the host's last real save, and the guest rejoins by
     * loading exactly that file.
     */
    @Test
    void aSessionEndCheckpointDoesNotAutosave() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = true;

        checkpoint.onCheckpointReceived(1L, CoopSaveCheckpoint.REASON_SESSION_END, 1_000L);

        assertFalse(checkpoint.isAutosavePending(), "nothing may be parked for a session end");
        assertFalse(checkpoint.tick(target, 1_016L));
        assertEquals(0, target.autosaves);
    }

    /** Padding on the wire must not turn the reason into an ordinary host save. */
    @Test
    void aSessionEndReasonIsRecognisedWithSurroundingWhitespace() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();

        checkpoint.onCheckpointReceived(1L, "  " + CoopSaveCheckpoint.REASON_SESSION_END + " ", 1_000L);

        assertFalse(checkpoint.isAutosavePending());
    }

    /**
     * The autosave already waiting pairs with a host save that really happened, so the session-end
     * notice must leave it alone rather than cancelling it.
     */
    @Test
    void aSessionEndCheckpointDoesNotCancelAnAutosaveParkedFromARealHostSave() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = false;

        checkpoint.onCheckpointReceived(1L, "host save", 1_000L);
        checkpoint.onCheckpointReceived(2L, CoopSaveCheckpoint.REASON_SESSION_END, 1_100L);

        assertTrue(checkpoint.isAutosavePending());
        target.canAutosave = true;
        assertTrue(checkpoint.tick(target, 1_116L));
        assertEquals(1, target.autosaves);
    }

    /** Handled means handled: a resend of the same id is still deduplicated by the ledger. */
    @Test
    void aSessionEndCheckpointStillCountsAsHandledForTheDuplicateLedger() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = true;
        LogCapture log = LogCapture.attach(CoopSaveCheckpoint.class);
        try {
            checkpoint.onCheckpointReceived(4L, CoopSaveCheckpoint.REASON_SESSION_END, 1_000L);
            checkpoint.onCheckpointReceived(4L, CoopSaveCheckpoint.REASON_SESSION_END, 1_100L);

            assertFalse(checkpoint.isAutosavePending());
            assertEquals(0, target.autosaves);
            assertFalse(log.hasWarning(), "a graceful session end is not a warning");
        } finally {
            log.detach();
        }
        // A genuinely new checkpoint after it still saves: the ledger advanced, nothing is wedged.
        checkpoint.onCheckpointReceived(5L, "host save", 2_000L);
        assertTrue(checkpoint.tick(target, 2_016L));
        assertEquals(1, target.autosaves);
    }

    // ---- Guest: give up -------------------------------------------------------------------------

    @Test
    void aCheckpointIsAbandonedWithAWarningAfterTheSafetyCap() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = false;
        LogCapture log = LogCapture.attach(CoopSaveCheckpoint.class);
        try {
            checkpoint.onCheckpointReceived(1L, "host save", 1_000L);

            // One millisecond short of the window: still trying.
            assertFalse(checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.SAFETY_CAP_MILLIS - 1L));
            assertTrue(checkpoint.isAutosavePending());
            assertFalse(log.hasWarning());

            assertFalse(checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.SAFETY_CAP_MILLIS));

            assertFalse(checkpoint.isAutosavePending());
            assertEquals(0, target.autosaves);
            assertTrue(log.hasWarning(), "the give-up path must leave a trace in the log");
            assertTrue(log.warnings().get(0).contains("gave up"), log.warnings().get(0));
        } finally {
            log.detach();
        }
    }

    @Test
    void aThrowingAutosaveDropsTheRequestRatherThanRetryingForever() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = true;
        target.throwOnAutosave = true;

        checkpoint.onCheckpointReceived(1L, "host save", 1_000L);

        assertFalse(checkpoint.tick(target, 1_016L));
        assertFalse(checkpoint.isAutosavePending());
    }

    // ---- Host: send debounce --------------------------------------------------------------------

    @Test
    void twoHostSavesInsideTheDebounceWindowSendOneCheckpoint() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        RecordingSender sender = new RecordingSender();
        checkpoint.setSender(sender);

        assertTrue(checkpoint.onLocalGameSaved("host save", 10_000L));
        // An autosave landing right behind a manual save is one event, not two.
        assertFalse(checkpoint.onLocalGameSaved("host save", 10_500L));
        assertFalse(checkpoint.onLocalGameSaved("host save",
                10_000L + CoopSaveCheckpoint.SEND_DEBOUNCE_MILLIS - 1L));

        assertEquals(1, sender.reasons.size());
        assertEquals(List.of(1L), sender.ids);
    }

    @Test
    void aLaterHostSaveSendsTheNextCheckpointId() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        RecordingSender sender = new RecordingSender();
        checkpoint.setSender(sender);

        checkpoint.onLocalGameSaved("host save", 10_000L);
        assertTrue(checkpoint.onLocalGameSaved(CoopSaveCheckpoint.REASON_SESSION_END,
                10_000L + CoopSaveCheckpoint.SEND_DEBOUNCE_MILLIS));

        assertEquals(List.of(1L, 2L), sender.ids);
        assertEquals(CoopSaveCheckpoint.REASON_SESSION_END, sender.reasons.get(1));
    }

    @Test
    void aRefusedSendDoesNotBurnACheckpointIdOrTheDebounce() {
        // The pump's sender refuses when this client is not a connected host — the case that fires on
        // every guest autosave. It must leave no trace, or the host's first real checkpoint would be
        // numbered wrong and the next genuine save would be debounced away.
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        RecordingSender sender = new RecordingSender();
        sender.accept = false;
        checkpoint.setSender(sender);

        assertFalse(checkpoint.onLocalGameSaved("host save", 10_000L));

        sender.accept = true;
        assertTrue(checkpoint.onLocalGameSaved("host save", 10_100L));
        assertEquals(List.of(1L, 1L), sender.ids);
    }

    @Test
    void aCheckpointWithoutASenderIsSimplyDropped() {
        assertFalse(new CoopSaveCheckpoint().onLocalGameSaved("host save", 10_000L));
    }

    @Test
    void resetForgetsTheDebounceAndTheDuplicateHistory() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        RecordingSender sender = new RecordingSender();
        checkpoint.setSender(sender);
        checkpoint.onLocalGameSaved("host save", 10_000L);
        checkpoint.onCheckpointReceived(1L, "host save", 10_000L);

        checkpoint.reset();

        assertFalse(checkpoint.isAutosavePending());
        assertTrue(checkpoint.onLocalGameSaved("host save", 10_100L));
        assertEquals(List.of(1L, 1L), sender.ids);
        checkpoint.onCheckpointReceived(1L, "host save", 10_200L);
        assertTrue(checkpoint.isAutosavePending());
    }

    // ---- Save pair tags (CoopSavePairing) --------------------------------------------------------
    // The host mints a tag into every save it writes; the guest's coordinated autosave carries the
    // host's. These pin the order: mint before the file is written, adopt on the frame the autosave
    // really runs and never before, the newest checkpoint's tag wins.

    private static class RecordingTags implements CoopSaveCheckpoint.PairTags {
        private boolean host;
        private String current = "";
        private int minted;
        private final List<String> adopted = new ArrayList<>();
        private final List<Integer> autosavesAtAdopt = new ArrayList<>();
        private ScriptedTarget target;

        @Override
        public boolean mintsOnSave() {
            return host;
        }

        @Override
        public void mint() {
            minted++;
            current = "tag-" + minted;
        }

        @Override
        public String currentTag() {
            return current;
        }

        @Override
        public void adopt(String tag, long tagClock) {
            adopted.add(tag + "@" + tagClock);
            current = tag;
            if (target != null) {
                autosavesAtAdopt.add(target.autosaves);
            }
        }
    }

    @Test
    void theHostMintsBeforeTheSaveAndTheGuestDoesNot() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        RecordingTags tags = new RecordingTags();
        checkpoint.setPairTags(tags);

        checkpoint.beforeLocalSave();
        assertEquals(0, tags.minted, "a guest save keeps the host's tag it adopted");

        tags.host = true;
        checkpoint.beforeLocalSave();
        assertEquals(1, tags.minted);
        assertEquals("tag-1", tags.currentTag());
    }

    @Test
    void aThrowingMintNeverStopsTheSave() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        checkpoint.setPairTags(new RecordingTags() {
            @Override
            public boolean mintsOnSave() {
                return true;
            }

            @Override
            public void mint() {
                throw new IllegalStateException("no sector");
            }
        });
        checkpoint.beforeLocalSave(); // must not throw
        new CoopSaveCheckpoint().beforeLocalSave(); // no tags at all: nothing happens
    }

    @Test
    void aSaveWithANewTagIsSentEvenInsideTheDebounce() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        RecordingSender sender = new RecordingSender();
        RecordingTags tags = new RecordingTags();
        tags.host = true;
        checkpoint.setSender(sender);
        checkpoint.setPairTags(tags);

        checkpoint.beforeLocalSave();
        assertTrue(checkpoint.onLocalGameSaved("host save", 10_000L));
        assertFalse(checkpoint.onLocalGameSaved("host save", 10_500L), "the same save twice is one event");

        checkpoint.beforeLocalSave(); // a second save, with a fresh tag in its file
        assertTrue(checkpoint.onLocalGameSaved("host save", 11_000L),
                "the guest's save must carry the tag the host's newest file has");
        assertEquals(List.of(1L, 2L), sender.ids);
    }

    @Test
    void theGuestAdoptsTheHostsTagOnTheFrameItAutosavesAndNotBefore() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        RecordingTags tags = new RecordingTags();
        ScriptedTarget target = new ScriptedTarget();
        tags.target = target;
        checkpoint.setPairTags(tags);
        target.canAutosave = false;

        checkpoint.onCheckpointReceived(1L, "host save", "host-a", 500L, 1_000L);
        assertEquals("host-a", checkpoint.pendingPairTag());
        checkpoint.tick(target, 1_016L);
        assertTrue(tags.adopted.isEmpty(), "a parked autosave has not written anything yet");

        target.canAutosave = true;
        assertTrue(checkpoint.tick(target, 1_032L));
        assertEquals(List.of("host-a@500"), tags.adopted);
        assertEquals(List.of(0), tags.autosavesAtAdopt, "the tag is in place before the autosave runs");
        assertEquals(1, target.autosaves);
        assertEquals("", checkpoint.pendingPairTag());
    }

    @Test
    void aSupersedingCheckpointCarriesTheNewestTag() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        RecordingTags tags = new RecordingTags();
        ScriptedTarget target = new ScriptedTarget();
        checkpoint.setPairTags(tags);
        target.canAutosave = false;

        checkpoint.onCheckpointReceived(1L, "host save", "host-a", 500L, 1_000L);
        checkpoint.onCheckpointReceived(2L, "host save", "host-b", 600L, 1_100L);
        checkpoint.onCheckpointReceived(3L, "host save", "", 0L, 1_200L); // an older host build
        target.canAutosave = true;
        checkpoint.tick(target, 1_300L);
        assertEquals(List.of("host-b@600"), tags.adopted);
    }

    @Test
    void anAbandonedAutosaveLeavesTheOlderTagStanding() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        RecordingTags tags = new RecordingTags();
        ScriptedTarget target = new ScriptedTarget();
        checkpoint.setPairTags(tags);
        target.canAutosave = false;

        checkpoint.onCheckpointReceived(1L, "host save", "host-a", 500L, 1_000L);
        checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.SAFETY_CAP_MILLIS + 1L);
        assertFalse(checkpoint.isAutosavePending());
        target.canAutosave = true;
        checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.SAFETY_CAP_MILLIS + 20L);
        assertTrue(tags.adopted.isEmpty(), "this save never happened, so it never pairs with the host's");
        assertEquals(0, target.autosaves);
    }

    @Test
    void theSessionEndNoticeParksNoTag() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        RecordingTags tags = new RecordingTags();
        ScriptedTarget target = new ScriptedTarget();
        checkpoint.setPairTags(tags);
        target.canAutosave = true;

        checkpoint.onCheckpointReceived(1L, CoopSaveCheckpoint.REASON_SESSION_END, "host-a", 500L, 1_000L);
        checkpoint.tick(target, 1_016L);
        assertTrue(tags.adopted.isEmpty());
        assertEquals(0, target.autosaves);
    }

    private static final class ScriptedTarget implements CoopSaveCheckpoint.AutosaveTarget {
        private boolean canAutosave;
        private boolean throwOnAutosave;
        private int autosaves;

        @Override
        public boolean canAutosaveNow() {
            return canAutosave;
        }

        @Override
        public void autosave() {
            if (throwOnAutosave) {
                throw new IllegalStateException("save failed");
            }
            autosaves++;
        }
    }

    // ---- 0.1.1: the host is told what became of the save ----------------------------------------
    // The live smoke: the host pressed F5 while the guest sat in a dock screen for more than thirty
    // seconds. No guest save happened and nothing on the host's screen ever said so. These four pin
    // the report protocol that closes that.

    @Test
    void aParkedCheckpointReportsItselfDeferredExactlyOnce() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = false;
        RecordingReporter reporter = new RecordingReporter();
        checkpoint.setResultReporter(reporter);

        checkpoint.onCheckpointReceived(7L, "host save", 1_000L);

        // Below the threshold the wire stays quiet: an autosave behind a one-second screen
        // transition is the common case and is nobody's business.
        checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.DEFER_REPORT_MILLIS - 1L);
        assertEquals(List.of(), reporter.outcomes);

        checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.DEFER_REPORT_MILLIS);
        assertEquals(List.of(coop.net.CoopMessages.CHECKPOINT_RESULT_DEFERRED), reporter.outcomes);
        assertEquals(List.of(7L), reporter.ids);
        assertEquals(List.of(CoopSaveCheckpoint.DEFER_REPORT_MILLIS), reporter.waits);

        // Sixty more frames behind the same screen add nothing.
        for (int i = 1; i <= 60; i++) {
            checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.DEFER_REPORT_MILLIS + i * 16L);
        }
        assertEquals(1, reporter.outcomes.size(), "one deferral report per parked episode, not one per frame");
    }

    @Test
    void aDeferredCheckpointReportsTheSaveWhenTheScreenClosesAndAnImmediateOneStaysSilent() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        RecordingReporter reporter = new RecordingReporter();
        checkpoint.setResultReporter(reporter);

        // Case one: no screen, saves on the next tick. The host hears nothing at all, because
        // nothing happened that it did not already assume.
        target.canAutosave = true;
        checkpoint.onCheckpointReceived(1L, "host save", 1_000L);
        assertTrue(checkpoint.tick(target, 1_016L));
        assertEquals(List.of(), reporter.outcomes);

        // Case two: parked long enough to be announced, then saved. Both ends of that get a line.
        target.canAutosave = false;
        checkpoint.onCheckpointReceived(2L, "host save", 2_000L);
        checkpoint.tick(target, 2_000L + CoopSaveCheckpoint.DEFER_REPORT_MILLIS);
        target.canAutosave = true;
        assertTrue(checkpoint.tick(target, 20_000L));

        assertEquals(List.of(coop.net.CoopMessages.CHECKPOINT_RESULT_DEFERRED,
                coop.net.CoopMessages.CHECKPOINT_RESULT_SAVED), reporter.outcomes);
        assertEquals(List.of(2L, 2L), reporter.ids);
        assertEquals(18_000L, reporter.waits.get(1), "the report states the whole wait, not the last frame");
    }

    @Test
    void theSafetyCapReportsTheCheckpointAbandoned() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = false;
        RecordingReporter reporter = new RecordingReporter();
        checkpoint.setResultReporter(reporter);

        checkpoint.onCheckpointReceived(4L, "host save", 1_000L);
        checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.DEFER_REPORT_MILLIS);
        checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.SAFETY_CAP_MILLIS);

        assertFalse(checkpoint.isAutosavePending());
        assertEquals(List.of(coop.net.CoopMessages.CHECKPOINT_RESULT_DEFERRED,
                coop.net.CoopMessages.CHECKPOINT_RESULT_ABANDONED), reporter.outcomes);
        assertEquals(List.of(4L, 4L), reporter.ids);
        assertEquals(CoopSaveCheckpoint.SAFETY_CAP_MILLIS, reporter.waits.get(1));
    }

    /**
     * Supersession is what makes the reports name a checkpoint the host still cares about. The parked
     * autosave keeps its episode clock — so the cap cannot be pushed out by a host saving on a timer
     * — but it takes the newest id, because reporting "checkpoint 1 saved" to a host that has since
     * ordered checkpoints 2 and 3 answers a question nobody is still asking.
     */
    @Test
    void aNewerCheckpointSupersedesTheParkedOneWithoutRestartingItsClock() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = false;
        RecordingReporter reporter = new RecordingReporter();
        checkpoint.setResultReporter(reporter);

        checkpoint.onCheckpointReceived(1L, "host save", 1_000L);
        checkpoint.onCheckpointReceived(2L, "host save", 3_000L);
        checkpoint.onCheckpointReceived(3L, "host save", 4_000L);

        checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.DEFER_REPORT_MILLIS);
        assertEquals(List.of(3L), reporter.ids, "the newest checkpoint is the one the host is waiting on");
        assertEquals(List.of(CoopSaveCheckpoint.DEFER_REPORT_MILLIS), reporter.waits,
                "the wait is measured from the start of the episode, not from the newest checkpoint");

        target.canAutosave = true;
        assertTrue(checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.DEFER_REPORT_MILLIS + 16L));
        assertEquals(1, target.autosaves, "three checkpoints behind one screen are still one autosave");
        assertEquals(List.of(3L, 3L), reporter.ids);
    }

    @Test
    void aReportThatDidNotReachTheWireIsRetriedOnTheNextFrame() {
        // The one thing worse than a deferral the host never hears about is one that was swallowed
        // by a single bad frame and then considered told.
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = false;
        RecordingReporter reporter = new RecordingReporter();
        reporter.accept = false;
        checkpoint.setResultReporter(reporter);

        checkpoint.onCheckpointReceived(1L, "host save", 1_000L);
        checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.DEFER_REPORT_MILLIS);
        checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.DEFER_REPORT_MILLIS + 16L);
        assertEquals(2, reporter.outcomes.size(), "a refused report is still owed");

        reporter.accept = true;
        checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.DEFER_REPORT_MILLIS + 32L);
        checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.DEFER_REPORT_MILLIS + 48L);
        assertEquals(3, reporter.outcomes.size(), "and stops being owed the moment it lands");
    }

    @Test
    void aThrowingReporterDoesNotTakeTheAutosaveDownWithIt() {
        CoopSaveCheckpoint checkpoint = new CoopSaveCheckpoint();
        ScriptedTarget target = new ScriptedTarget();
        target.canAutosave = false;
        checkpoint.setResultReporter((id, outcome, waited) -> {
            throw new IllegalStateException("transport is on fire");
        });

        checkpoint.onCheckpointReceived(1L, "host save", 1_000L);
        checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.DEFER_REPORT_MILLIS);
        assertTrue(checkpoint.isAutosavePending(), "losing a save to a failed report about it would be absurd");

        target.canAutosave = true;
        assertTrue(checkpoint.tick(target, 1_000L + CoopSaveCheckpoint.DEFER_REPORT_MILLIS + 16L));
        assertEquals(1, target.autosaves);
    }

    private static final class RecordingReporter implements CoopSaveCheckpoint.ResultReporter {
        private final List<Long> ids = new ArrayList<>();
        private final List<String> outcomes = new ArrayList<>();
        private final List<Long> waits = new ArrayList<>();
        private boolean accept = true;

        @Override
        public boolean sendCheckpointResult(long checkpointId, String outcome, long waitedMillis) {
            ids.add(checkpointId);
            outcomes.add(outcome);
            waits.add(waitedMillis);
            return accept;
        }
    }

    private static final class RecordingSender implements CoopSaveCheckpoint.Sender {
        private final List<Long> ids = new ArrayList<>();
        private final List<String> reasons = new ArrayList<>();
        private boolean accept = true;

        @Override
        public boolean sendCheckpoint(long checkpointId, String reason) {
            ids.add(checkpointId);
            if (!accept) {
                return false;
            }
            reasons.add(reason);
            return true;
        }
    }

}
