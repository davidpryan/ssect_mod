package coop.net;

/**
 * The certified send rates the UDP state streams ({@code FLEET_SNAPSHOT}, {@code NPC_FLEET_MOTION})
 * are allowed to run at (Phase 29 M2). Discrete and code-chosen: a free rate dial would turn every
 * desync report into "what rate were you running?", and each tier has to be certified on the shaped
 * matrix once rather than a continuum of them never.
 *
 * <p>Intervals are <em>game</em> time, not wall time — {@link CoopStreamCadence} measures the stream
 * clock, so under fast-forward the wall-clock send rate rises with the FF factor and the receiver's
 * interpolation buffer keeps the same depth in game seconds.
 *
 * <p><b>{@link #TOP} is enabled since 2026-11-28</b> (user decision, to cut the lag between the two
 * players' views). The plan had held it back for a shaped-matrix pass showing MTU headroom at the
 * doubled volume. The rate does not change a datagram's size, and the 2026-09-02 histogram had every
 * composed datagram at 920 B or less against the 1,200 B budget; what doubles is the packet count.
 * The controller still has to see 30 s of clean link before it climbs, and any loss, latency or
 * backlog trigger drops it straight back, so a link that cannot carry 20 Hz never keeps it.
 */
public enum CoopCadenceTier {

    /** 5 Hz. The degraded floor: loss, latency, outbound backlog, or the TCP-wrapped fallback. */
    FLOOR(5),
    /** 10 Hz. What a healthy link runs at, and the rate every pre-M2 build ran at unconditionally. */
    DEFAULT(10),
    /** 20 Hz. A clean link climbs here after 30 s; see the class doc. */
    TOP(20);

    /** Whether {@link #TOP} may be climbed to (and accepted from a peer's announcement). */
    public static final boolean TOP_TIER_ENABLED = true;

    private final int hz;
    private final long intervalMillis;

    CoopCadenceTier(int hz) {
        this.hz = hz;
        this.intervalMillis = 1000L / hz;
    }

    /** The tier's rate in hertz; this is what travels on {@code LINK_STATUS} and shows on the HUD. */
    public int hz() {
        return hz;
    }

    /** The send interval in milliseconds of stream time. */
    public long intervalMillis() {
        return intervalMillis;
    }

    /** The highest tier the ladder may climb to right now. */
    public static CoopCadenceTier highestEnabled() {
        return TOP_TIER_ENABLED ? TOP : DEFAULT;
    }

    /** One step up the enabled ladder, or this tier when it is already the highest enabled one. */
    public CoopCadenceTier upshift() {
        CoopCadenceTier ceiling = highestEnabled();
        if (ordinal() >= ceiling.ordinal()) {
            return ceiling;
        }
        return values()[ordinal() + 1];
    }

    /**
     * The tier a peer's announced {@code cadenceHz} names.
     *
     * <p>Anything unrecognised — an older peer's absent field arrives as the parser's 10, a newer
     * peer's tier we have no member for, a garbage number from a spoofer that got past the session
     * token — becomes {@link #DEFAULT} rather than throwing. A cadence is a performance hint; a link
     * report is not worth dropping over one, and 10 Hz is what every build before M2 sent at.
     *
     * <p>{@link #TOP} would likewise be refused if it were switched off again: a peer must not be able
     * to talk this side into a rate this build does not run.
     */
    public static CoopCadenceTier fromHz(int hz) {
        for (CoopCadenceTier tier : values()) {
            if (tier.hz == hz) {
                return tier == TOP && !TOP_TIER_ENABLED ? DEFAULT : tier;
            }
        }
        return DEFAULT;
    }
}
