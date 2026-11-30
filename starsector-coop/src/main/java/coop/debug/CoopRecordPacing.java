package coop.debug;

/**
 * Keeps record mode's own heavy work apart (issue #139): the screenshot, the state timeline's file
 * write and its market dump each cost one frame several to tens of milliseconds, and before this
 * they ran on timers that started together at load (the first shot and the first market dump on the
 * very first frame, then both once a minute, with the 15 s file write and the 2 s sample landing on
 * the same frame every minute). A player saw that as a lag spike once a minute. Now:
 *
 * <ul>
 *   <li>each job's first run is staggered after load ({@link #firstDelayMillis});</li>
 *   <li>no two heavy jobs run within {@link #SPACING_MILLIS} of each other: a job that is due waits
 *       a frame or a few and is not lost ({@link #claim});</li>
 *   <li>after a session goes live (a join or a resume) every heavy job holds off for
 *       {@link #QUIET_AFTER_JOIN_MILLIS}, so record mode adds nothing to the join's own burst.</li>
 * </ul>
 *
 * <p>Pure: the caller passes the time in; campaign and battle threads both call it, so it is
 * synchronized. One instance per launch ({@link #SHARED}).
 */
public final class CoopRecordPacing {

    /** The heavy jobs record mode runs. */
    public enum Job {
        /** The in-mod screenshot: grab and JPEG in a drawn frame, the file write in the next. */
        SHOT("shot", 23_000L),
        /** The state timeline's file write (CoopSelfTest flush). */
        TIMELINE("timeline", 7_000L),
        /** The state timeline's market dump. */
        MARKETS("markets", 41_000L);

        private final String label;
        private final long firstDelayMillis;

        Job(String label, long firstDelayMillis) {
            this.label = label;
            this.firstDelayMillis = firstDelayMillis;
        }

        public String label() {
            return label;
        }
    }

    /** No two heavy jobs closer than this, so no two land in one frame or two frames in a row. */
    public static final long SPACING_MILLIS = 1_500L;
    /** After a session goes live, heavy record work waits this long: the join's burst comes first. */
    public static final long QUIET_AFTER_JOIN_MILLIS = 20_000L;

    public static final CoopRecordPacing SHARED = new CoopRecordPacing();

    private long lastClaimMillis = Long.MIN_VALUE / 2;
    private Job lastJob;
    private long quietUntilMillis = Long.MIN_VALUE / 2;
    private boolean sessionLive;
    private int deferrals;

    /** The first run of a job, as a delay after load; staggered so no two first runs coincide. */
    public static long firstDelayMillis(Job job) {
        return job.firstDelayMillis;
    }

    /**
     * The pump's session state, every frame (cheap). A change from not live to live starts the quiet
     * window; going down ends nothing early.
     */
    public synchronized void noteSession(boolean live, long nowMillis) {
        if (live && !sessionLive) {
            quietUntilMillis = nowMillis + QUIET_AFTER_JOIN_MILLIS;
        }
        sessionLive = live;
    }

    /**
     * Asks to run a due heavy job now. True means run it this frame (and the slot is taken); false
     * means another heavy job ran too recently, or a session just went live: ask again next frame.
     */
    public synchronized boolean claim(Job job, long nowMillis) {
        if (nowMillis < quietUntilMillis || nowMillis - lastClaimMillis < SPACING_MILLIS) {
            deferrals++;
            return false;
        }
        lastClaimMillis = nowMillis;
        lastJob = job;
        return true;
    }

    /** Whether a session just went live and heavy record work is holding off. */
    public synchronized boolean quiet(long nowMillis) {
        return nowMillis < quietUntilMillis;
    }

    /** What ran last and how long ago, for the hitch line; "none" before the first job. */
    public synchronized String lastJobAgo(long nowMillis) {
        if (lastJob == null) {
            return "none";
        }
        return lastJob.label() + " " + Math.max(0L, nowMillis - lastClaimMillis) + " ms ago";
    }

    /** Frames a due job waited, since launch; for the hitch line and tests. */
    public synchronized int deferrals() {
        return deferrals;
    }

    /** A fresh instance with no history, for tests. */
    static CoopRecordPacing forTesting() {
        return new CoopRecordPacing();
    }
}
