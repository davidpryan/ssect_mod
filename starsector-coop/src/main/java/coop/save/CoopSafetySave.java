package coop.save;

import coop.util.CoopLog;

/**
 * The co-op safety save (#115): a host autosave on a timer, so a crash costs both players at most
 * one interval of play without anyone remembering to press save.
 *
 * <p><b>Why the game's own autosave is not enough.</b> Vanilla 0.98a ships its autosave on, every
 * 30 minutes, plus 2 to 10 more when the fleet has not changed location, skipped near a strong
 * hostile fleet or mid-slipsurge, and the player can set it from 5 minutes to an hour or switch it
 * off ({@code autosaveDefaultIntervalMinutes}, {@code autosaveExtraIntervalMinutesIfNotChangedLocation}
 * in the public 0.98a-RC7 {@code settings.json}; the RC9 values are an owed check). So on default
 * settings a crash can cost about 40 minutes, and a host who turned autosave off loses everything
 * since their last save. The mod also never sees the guest's own timed autosave as anything but an
 * unordered guest save: it carries the pair tag of the last coordinated save while holding a later
 * state, and it takes one of the guest's three autosave slots.
 *
 * <p><b>How it pairs.</b> This class only asks the host's game for an ordinary
 * {@code CampaignUIAPI.autosave()}. Everything after that is the existing chain: the engine runs
 * {@code beforeGameSave} (the host mints a pair tag) and {@code afterGameSave} (the save index row,
 * then {@link CoopSaveCheckpoint#notifyLocalGameSaved}, which sends {@code SAVE_CHECKPOINT}), and the
 * guest parks a coordinated autosave carrying the same tag. So a safety save is a paired save on both
 * disks, exactly like an F5 on the host. Any other host save (F5, the game's own autosave, the
 * pre-battle autosave) resets the timer through {@link #noteLocalSave}, so the two never stack.
 *
 * <p><b>When it holds off.</b> Only the host runs it, only while a gameplay session is live, and
 * never with the interval set to 0 ({@code coop.safetySaveMinutes}). It waits, and retries every
 * frame, while a dialog or screen is open or the campaign is not on screen (the engine silently
 * skips {@code autosave()} then), and while either player is in a battle: a guest in combat would
 * park its half until the battle ended and then write its post-battle state under the host's
 * pre-battle tag. It also skips a moment whose campaign clock has not moved since the last save: a
 * paused, idle game has nothing new to keep, and a fresh save of it would only rotate an older,
 * different save out of both players' three autosave slots.
 *
 * <p>Pure: the clocks and the engine are passed in, so every branch is unit-tested with no game.
 */
public final class CoopSafetySave {

    /** The shipped interval, in real minutes. The issue's target: a crash costs at most this. */
    public static final int DEFAULT_MINUTES = 10;
    /** The longest interval the option accepts; vanilla's own autosave tops out at an hour too. */
    public static final int MAX_MINUTES = 60;
    static final long MINUTE_MILLIS = 60_000L;
    /** No campaign clock reading; never equal to a real one, so it never reads as "clock still". */
    public static final long NO_CLOCK = Long.MIN_VALUE;

    /** Why no safety save runs this frame; {@link #READY} means one runs. */
    public enum Hold {
        /** Due, and the game will honour an autosave now. */
        READY,
        /** {@code coop.safetySaveMinutes} is 0. */
        OFF,
        /** Not the host, or no live session. */
        NOT_HOST_SESSION,
        /** The interval has not run out since the last save. */
        NOT_DUE,
        /** Due, but the campaign clock has not moved since the last save. */
        CLOCK_STILL,
        /** Due, but one of the players is in a battle. */
        BATTLE,
        /** Due, but a dialog or screen is open or the campaign is not on screen. */
        SCREEN
    }

    /**
     * One frame's inputs.
     *
     * @param hostInSession  this game is the host, connected, with a validated gameplay session
     * @param minutes        the option's value; 0 or less turns the safety save off
     * @param nowMillis      wall clock
     * @param campaignClock  the campaign timestamp now, or {@link #NO_CLOCK}
     * @param battleActive   this player or the partner is in a battle
     */
    public record Frame(boolean hostInSession, int minutes, long nowMillis, long campaignClock,
                        boolean battleActive) {
    }

    private boolean armed;
    private long lastSaveAtMillis;
    private long clockAtLastSave = NO_CLOCK;
    /** Local saves the hooks reported; how {@link #tick} tells a real save from a silent no-op. */
    private long localSaveCount;
    private long safetySavesTaken;
    private Hold lastLoggedHold;

    /** The interval in milliseconds, 0 when off; anything above {@link #MAX_MINUTES} is clamped. */
    public static long intervalMillis(int minutes) {
        if (minutes <= 0) {
            return 0L;
        }
        return Math.min(minutes, MAX_MINUTES) * MINUTE_MILLIS;
    }

    /** Parses the option's text; anything unreadable is the shipped default. Never throws. */
    public static int parseMinutes(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return DEFAULT_MINUTES;
        }
        try {
            return Math.max(0, Math.min(MAX_MINUTES, Integer.parseInt(raw.trim())));
        } catch (NumberFormatException ex) {
            return DEFAULT_MINUTES;
        }
    }

    /** Pure: whether {@code intervalMillis} has run out since {@code lastSaveAtMillis}. */
    public static boolean isDue(long lastSaveAtMillis, long nowMillis, long intervalMillis) {
        return intervalMillis > 0L && nowMillis - lastSaveAtMillis >= intervalMillis;
    }

    /**
     * A save of this game just completed (any save: F5, the game's autosave, the pre-battle
     * autosave, a coordinated autosave, or this class's own). Restarts the timer.
     */
    public void noteLocalSave(long nowMillis, long campaignClock) {
        localSaveCount++;
        restartTimer(nowMillis, campaignClock);
    }

    private void restartTimer(long nowMillis, long campaignClock) {
        lastSaveAtMillis = nowMillis;
        clockAtLastSave = campaignClock;
    }

    /**
     * What this frame allows. Also arms the timer on the first frame of a host session (the
     * interval counts from the session start, not from whenever the save was loaded) and disarms it
     * when the session ends.
     */
    public Hold evaluate(Frame frame) {
        if (frame == null || !frame.hostInSession()) {
            armed = false;
            return Hold.NOT_HOST_SESSION;
        }
        if (!armed) {
            armed = true;
            restartTimer(frame.nowMillis(), frame.campaignClock());
        }
        long interval = intervalMillis(frame.minutes());
        if (interval <= 0L) {
            return Hold.OFF;
        }
        if (!isDue(lastSaveAtMillis, frame.nowMillis(), interval)) {
            return Hold.NOT_DUE;
        }
        if (frame.campaignClock() != NO_CLOCK && frame.campaignClock() == clockAtLastSave) {
            return Hold.CLOCK_STILL;
        }
        if (frame.battleActive()) {
            return Hold.BATTLE;
        }
        return Hold.READY;
    }

    /**
     * Takes a safety save when one is due and the game will honour it. Never throws.
     *
     * @return true when an autosave was asked for this frame
     */
    public boolean tick(Frame frame, CoopSaveCheckpoint.AutosaveTarget target) {
        Hold hold = evaluate(frame);
        if (hold == Hold.READY) {
            try {
                if (target == null || !target.canAutosaveNow()) {
                    hold = Hold.SCREEN;
                }
            } catch (RuntimeException | LinkageError ex) {
                hold = Hold.SCREEN;
            }
        }
        if (hold != Hold.READY) {
            logHoldOnce(hold);
            return false;
        }
        lastLoggedHold = null;
        long savesBefore = localSaveCount;
        try {
            // Tags the index row as an autosave, as the other two mod-ordered autosaves do.
            CoopSaveIndex.beginCoopAutosave();
            try {
                target.autosave();
            } finally {
                CoopSaveIndex.endCoopAutosave();
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSafetySave.class, "Coop safety save failed; trying again in "
                    + frame.minutes() + " min", ex);
        }
        if (localSaveCount == savesBefore) {
            // The hooks never reported a save: autosave() was a silent no-op, or the hooks are not
            // routed here. Restart the timer anyway so a refusal is not retried every frame.
            restartTimer(frame.nowMillis(), frame.campaignClock());
            CoopLog.warn(CoopSafetySave.class, "Coop safety save: the game was asked to autosave,"
                    + " but no save reached the save hooks, so the guest was sent no checkpoint");
        } else {
            safetySavesTaken++;
            CoopLog.info(CoopSafetySave.class, "Coop safety save performed (every " + frame.minutes()
                    + " min); the guest's paired autosave follows the checkpoint");
        }
        return true;
    }

    private void logHoldOnce(Hold hold) {
        // Only the holds that keep a due save waiting are worth a line, and each once per wait.
        if (hold == Hold.BATTLE || hold == Hold.SCREEN) {
            if (hold != lastLoggedHold) {
                lastLoggedHold = hold;
                CoopLog.debug(CoopSafetySave.class, "Coop safety save due, waiting: " + hold);
            }
        } else if (hold != Hold.CLOCK_STILL) {
            lastLoggedHold = null;
        }
    }

    /** Safety saves that produced a real save; tests and diagnostics. */
    public long safetySavesTaken() {
        return safetySavesTaken;
    }

    /** Wall clock of the last save this class knows about; tests and diagnostics. */
    public long lastSaveAtMillis() {
        return lastSaveAtMillis;
    }
}
