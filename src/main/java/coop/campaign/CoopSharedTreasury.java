package coop.campaign;

import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Archon track: one shared treasury for two separate fleets.
 *
 * <p><b>Opt-in.</b> Nothing here runs unless the host policy {@code coop.sharedTreasury} is on, so a
 * campaign that never sets it keeps the shipped per-player wallets, the send-credits row and the
 * colony split exactly as they were.
 *
 * <h2>Model: mirror every wallet change, once</h2>
 *
 * <p>Both engines keep paying their own player the way vanilla and the existing mod already do:
 * market trades, loot, bounties, upkeep, the Phase 24 colony payout and its 50/50 local-half
 * deduction. This class does not intercept any of that. It watches the local wallet each frame, and
 * every change it did not make itself is sent to the partner, who applies the same change. Two
 * wallets that start equal and apply the same set of changes stay equal.
 *
 * <p>That is also why the colony split needs no change: each engine banks the whole colony net and
 * deducts half, so each wallet moves by +50%; mirrored, each ends +100%, which is the shared total.
 *
 * <h2>Transport: the existing reliable credit message</h2>
 *
 * <p>A change rides {@code CREDITS_GRANT} with a {@code treasury:} reason, so it inherits the reliable
 * ack/resend layer, the reconnect-grace hold and the receiver's ledger dedup with no new message
 * type and no change to the policy tables. The grant codec only carries a positive amount, so the
 * sign is in the reason: {@link #REASON_IN} adds, {@link #REASON_OUT} subtracts.
 * {@link CoopCreditTransfer#refund} skips these ids by construction (they are not in its sent set),
 * so a discarded treasury delta is never "refunded"; it is queued here and re-sent under the same
 * ledger id, which the receiver's dedup makes safe if it had in fact been applied.
 *
 * <h2>First session: merge</h2>
 *
 * <p>The first time the treasury runs in a campaign, each side treats its whole balance as one
 * change, so both wallets end at the sum of the two. A persistent flag stops that happening again on
 * the next load.
 *
 * <h2>Accepted edges (first pass)</h2>
 * <ul>
 *   <li>Two spends in the same instant can take the balance below zero briefly. Vanilla tolerates a
 *       negative wallet as debt.</li>
 *   <li>A fleet wipe's vanilla respawn writes the wallet like any other change, so the 20% loss is
 *       shared.</li>
 *   <li>Drift is detected (each delta carries the sender's resulting balance) and logged, never
 *       corrected: a correction would need a canonical absolute balance and a quiet moment, which is
 *       a follow-up.</li>
 * </ul>
 *
 * <p>Pure logic behind two small seams, so every rule above is unit-tested without the game.
 */
public final class CoopSharedTreasury {

    /**
     * What the first session does with the two values. {@link #SUM} is the treasury: both wallets
     * end at the sum. {@link #MAX} is shared experience: the player behind catches up to the one
     * ahead, once, and nothing is doubled.
     */
    public enum FirstSession { SUM, MAX }

    /** Shared experience rides the same machinery under its own reason prefix. */
    public static final String XP_PREFIX = "xp:";

    /** Reason prefix that routes a {@code CREDITS_GRANT} here instead of to the gift transfer. */
    public static final String REASON_PREFIX = "treasury:";
    /** Partner's wallet went up by {@code amount}. */
    public static final String REASON_IN = REASON_PREFIX + "in";
    /** Partner's wallet went down by {@code amount}. */
    public static final String REASON_OUT = REASON_PREFIX + "out";

    /**
     * Largest single grant; bigger changes are split. Equal to {@code CoopMessages.MAX_CREDITS_GRANT}
     * by value (pinned by a test), so this class compiles without the codec.
     */
    static final int MAX_CHUNK = 1_000_000_000;

    /** Bound on the dedup ring and on the outstanding-send map. */
    static final int LEDGER_CAPACITY = 4096;

    /** {@link Engine#credits} sentinel: no player fleet or cargo this frame. */
    public static final long NO_WALLET = Long.MIN_VALUE;

    /** Everything that touches the campaign. */
    public interface Engine {
        /**
         * Local credits, or {@link #NO_WALLET} when there is none to read this frame. A negative
         * balance is real (vanilla debt) and is mirrored like any other.
         */
        long credits();

        /** Adds {@code delta} (negative debits). True when the wallet was written. */
        boolean addCredits(long delta);

        /** Whether this campaign's balances have already been merged once. */
        boolean seeded();

        /** Records that the first-session merge has happened. */
        void markSeeded();

        /**
         * Writes an absolute value (the host's balance on a resync). The default goes through
         * {@link #addCredits}; the live wallet overrides it with an exact {@code set}.
         */
        default boolean setValue(long value) {
            long now = credits();
            return now != NO_WALLET && (value == now || addCredits(value - now));
        }
    }

    /** Everything that touches the wire. */
    public interface Link {
        boolean canSend();

        String mintLedgerId();

        void sendGrant(String ledgerId, int amount, String reason);
    }

    /** Set by the replicator while the policy is on; read by the options page. */
    private static volatile boolean running;

    public static boolean isRunning() {
        return running;
    }

    static void setRunning(boolean value) {
        running = value;
    }

    private final Engine engine;
    private final Link link;
    private final String prefix;
    private final FirstSession firstSession;
    private final String label;
    /** MAX mode: the first-session catch-up message is still to be sent. */
    private boolean seedToSend;
    /** MAX mode: this side's value when it seeded, or Long.MIN_VALUE before. */
    private long mySeedValue = Long.MIN_VALUE;
    /** MAX mode: the ledger id the seed went out under, so a discard re-sends it. */
    private String seedLedgerId;
    private boolean seedApplied;

    /** The wallet value this class last saw or wrote; {@code Long.MIN_VALUE} until the first read. */
    private long lastObserved = Long.MIN_VALUE;
    /** Local change not yet handed to the transport. */
    private long pending;
    /** Partner changes applied before the first baseline read; never echoed back. */
    private long appliedBeforeBaseline;
    /** Sent and not known to be lost: ledger id to signed amount, oldest first. */
    private final LinkedHashMap<String, Long> outstanding = new LinkedHashMap<>();
    /** Discarded by the transport; re-sent under the same id when the link is back. */
    private final List<String> retry = new ArrayList<>();
    /** Ledger ids already applied from the partner. */
    private final Set<String> applied = new LinkedHashSet<>();

    public CoopSharedTreasury(Engine engine, Link link) {
        this(engine, link, REASON_PREFIX, FirstSession.SUM, "shared treasury");
    }

    /**
     * A mirrored counter under its own reason prefix. Used for the treasury (credits, SUM) and for
     * shared experience ({@link #XP_PREFIX}, MAX).
     */
    public CoopSharedTreasury(Engine engine, Link link, String prefix, FirstSession firstSession,
                              String label) {
        if (engine == null || link == null || prefix == null || firstSession == null) {
            throw new NullPointerException("engine, link, prefix and mode are required");
        }
        this.engine = engine;
        this.link = link;
        this.prefix = prefix;
        this.firstSession = firstSession;
        this.label = label == null ? prefix : label;
    }

    /** Whether a grant reason belongs to this counter. */
    public boolean owns(String reason) {
        return reason != null && reason.trim().startsWith(prefix);
    }

    /** Whether a grant reason belongs to the treasury rather than the gift transfer. */
    public static boolean isTreasuryReason(String reason) {
        return reason != null && reason.trim().startsWith(REASON_PREFIX);
    }

    /**
     * One campaign frame: notice local wallet changes and send what can be sent. Call only while the
     * policy is on; when it is off, call {@link #reset} instead so a later enable starts clean.
     */
    public void tick() {
        long now = engine.credits();
        if (now == NO_WALLET) {
            return; // no wallet this frame (wipe/respawn window); try again next frame
        }
        if (lastObserved == Long.MIN_VALUE) {
            if (firstSession == FirstSession.MAX) {
                lastObserved = now;
                if (!engine.seeded()) {
                    if (mySeedValue == Long.MIN_VALUE) {
                        mySeedValue = now;
                    }
                    seedToSend = true;
                    engine.markSeeded();
                    CoopLog.info(CoopSharedTreasury.class, "Coop " + label + ": first session, offering "
                            + mySeedValue + " so the player behind catches up");
                }
            } else if (!engine.seeded()) {
                // First run in this campaign: the whole balance is the change, so both sides merge.
                // Anything the partner already added is theirs, not ours to send back.
                lastObserved = appliedBeforeBaseline;
                engine.markSeeded();
                CoopLog.info(CoopSharedTreasury.class, "Coop shared treasury: first session, merging"
                        + " local balance " + now + " into the shared pot");
            } else {
                lastObserved = now;
            }
        }
        long diff = now - lastObserved;
        if (diff != 0L) {
            pending += diff;
            lastObserved = now;
        }
        flush(now);
    }

    private void flush(long balance) {
        if (!link.canSend()) {
            return;
        }
        if (seedToSend) {
            // Before any delta: the transport is ordered, so the partner sees the seed first.
            if (seedLedgerId == null) {
                try {
                    seedLedgerId = coop.util.CoopText.requireText(link.mintLedgerId(), "ledgerId");
                } catch (RuntimeException ex) {
                    CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + ": no ledger id; will retry", ex);
                    return;
                }
            }
            try {
                link.sendGrant(seedLedgerId, 1, prefix + "seed:" + mySeedValue);
                seedToSend = false;
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + " seed send failed; will retry", ex);
                return;
            }
        }
        if (!retry.isEmpty()) {
            List<String> again = new ArrayList<>(retry);
            retry.clear();
            for (String id : again) {
                Long amount = outstanding.get(id);
                if (amount != null) {
                    sendChunk(id, amount, balance);
                }
            }
        }
        while (pending != 0L) {
            long chunk = Math.max(-MAX_CHUNK, Math.min(MAX_CHUNK, pending));
            String id;
            try {
                id = coop.util.CoopText.requireText(link.mintLedgerId(), "ledgerId");
            } catch (RuntimeException ex) {
                CoopLog.warn(CoopSharedTreasury.class, "Coop shared treasury: no ledger id; will retry", ex);
                return;
            }
            pending -= chunk;
            outstanding.put(id, chunk);
            evictOldest(outstanding);
            sendChunk(id, chunk, balance);
        }
    }

    private void sendChunk(String id, long signed, long balance) {
        String reason = prefix + (signed > 0 ? "in" : "out") + ":" + balance;
        try {
            link.sendGrant(id, (int) Math.abs(signed), reason);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + " send failed ledger=" + id
                    + "; queued to retry", ex);
            if (!retry.contains(id)) {
                retry.add(id);
            }
        }
    }

    /**
     * Applies a partner's change once per ledger id.
     *
     * @return true when the wallet moved; false for a duplicate or a refused write (left unapplied
     *         so a redelivery can still land)
     */
    public boolean receive(String ledgerId, int amount, String reason) {
        String id = coop.util.CoopText.requireText(ledgerId, "ledgerId");
        if (amount <= 0 || amount > MAX_CHUNK) {
            throw new IllegalArgumentException("treasury amount out of range: " + amount);
        }
        if (!owns(reason)) {
            throw new IllegalArgumentException("not a " + label + " reason: " + reason);
        }
        if (applied.contains(id)) {
            return false;
        }
        String body = reason.trim().substring(prefix.length());
        if (body.startsWith("seed:")) {
            return receiveSeed(id, body.substring("seed:".length()));
        }
        if (body.startsWith("sync:")) {
            return receiveSync(id, body.substring("sync:".length()));
        }
        boolean out = body.startsWith("out");
        long signed = out ? -(long) amount : amount;
        long before = engine.credits();
        if (!engine.addCredits(signed)) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + " delta NOT applied ledger=" + id
                    + " delta=" + signed + ": the value could not be written");
            return false;
        }
        applied.add(id);
        evictOldest(applied);
        // Count what the write actually did, not what was asked: a float wallet can round, and an
        // engine may scale a gain. Either way the difference must never be echoed back.
        long after = engine.credits();
        long moved = before != NO_WALLET && after != NO_WALLET ? after - before : signed;
        if (lastObserved != Long.MIN_VALUE) {
            lastObserved += moved; // our own write: never echo it back
        } else if (firstSession == FirstSession.SUM) {
            appliedBeforeBaseline += moved;
        }
        noteDrift(id, body);
        return true;
    }

    /**
     * Sends a change the partner should apply without writing our own wallet: the guest's month-end
     * debt, which vanilla clamped away locally, still belongs to the shared pot.
     */
    public void addAdjustment(long signed) {
        pending += signed;
    }

    /**
     * Host only, at a quiet moment: sends the host's whole balance so the guest's wallet is written
     * to exactly the same number. This is what keeps one whole-number balance across both machines:
     * float rounding above 16,777,216 credits, a month-end clamp, or any write this class could not
     * see is healed at the next sync instead of drifting for ever.
     *
     * @return true when a sync was handed to the transport
     */
    public boolean sendSync() {
        if (lastObserved == Long.MIN_VALUE || !link.canSend()) {
            return false;
        }
        long now = engine.credits();
        if (now == NO_WALLET) {
            return false;
        }
        try {
            String id = coop.util.CoopText.requireText(link.mintLedgerId(), "ledgerId");
            link.sendGrant(id, 1, prefix + "sync:" + now);
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + " sync send failed; next interval retries", ex);
            return false;
        }
    }

    /** Guest side of {@link #sendSync}: adopt the host's balance, as our own (never echoed) write. */
    private boolean receiveSync(String id, String value) {
        applied.add(id);
        evictOldest(applied);
        if (lastObserved == Long.MIN_VALUE) {
            return false; // no baseline yet; the first-session merge is still running
        }
        long target;
        try {
            target = Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + ": unreadable sync '" + value + "'");
            return false;
        }
        long now = engine.credits();
        if (now == NO_WALLET || now == target) {
            return false;
        }
        if (!engine.setValue(target)) {
            return false;
        }
        long after = engine.credits();
        if (after != NO_WALLET) {
            lastObserved += after - now;
        }
        CoopLog.info(CoopSharedTreasury.class, "Coop " + label + ": resynced to the host's balance "
                + target + " (was " + now + ")");
        return true;
    }

    /**
     * MAX mode: the partner's first-session value. Catch up by the gap between their seed and ours,
     * not between their seed and our current value, so our own gains since seeding (already sent to
     * them) are not counted twice.
     */
    private boolean receiveSeed(String id, String value) {
        if (firstSession != FirstSession.MAX) {
            applied.add(id);
            return false;
        }
        long theirs;
        try {
            theirs = Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + ": unreadable seed '" + value + "'");
            applied.add(id);
            return false;
        }
        long now = engine.credits();
        if (now == NO_WALLET) {
            return false; // nothing to write yet; the redelivery or the next session lands it
        }
        if (mySeedValue == Long.MIN_VALUE) {
            mySeedValue = now; // their seed beat our first frame
        }
        applied.add(id);
        evictOldest(applied);
        if (seedApplied) {
            return false;
        }
        seedApplied = true;
        long gap = theirs - mySeedValue;
        if (gap <= 0L) {
            CoopLog.info(CoopSharedTreasury.class, "Coop " + label + ": partner offered " + theirs
                    + ", we are at " + mySeedValue + "; nothing to catch up");
            return false;
        }
        if (!engine.addCredits(gap)) {
            seedApplied = false;
            applied.remove(id);
            return false;
        }
        long after = engine.credits();
        if (lastObserved != Long.MIN_VALUE && after != NO_WALLET) {
            lastObserved += after - now;
        }
        CoopLog.info(CoopSharedTreasury.class, "Coop " + label + ": caught up by " + gap
                + " to match the partner");
        return true;
    }

    /** Logs when the sender's resulting balance and ours disagree with nothing of ours in flight. */
    private void noteDrift(String id, String body) {
        int colon = body.indexOf(':');
        if (colon < 0 || pending != 0L || !retry.isEmpty()) {
            return;
        }
        try {
            long theirs = Long.parseLong(body.substring(colon + 1).trim());
            long ours = engine.credits();
            if (ours != NO_WALLET && Math.abs(ours - theirs) > 1L) {
                CoopLog.info(CoopSharedTreasury.class, "Coop " + label + " drift after ledger=" + id
                        + ": partner reported " + theirs + ", local " + ours
                        + " (expected while changes are in flight; persistent drift is a bug)");
            }
        } catch (NumberFormatException ignored) {
            // an older sender without the balance suffix
        }
    }

    /** The transport threw a treasury grant away; send it again under the same id later. */
    public void onDiscarded(String ledgerId, String cause) {
        if (ledgerId != null && ledgerId.equals(seedLedgerId)) {
            seedToSend = true; // same id again; the receiver's dedup makes a late duplicate safe
            return;
        }
        if (ledgerId == null || !outstanding.containsKey(ledgerId)) {
            return;
        }
        if (!retry.contains(ledgerId)) {
            retry.add(ledgerId);
        }
        CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + " delta discarded ledger=" + ledgerId
                + " cause=" + cause + "; will re-send under the same id");
    }

    /** Policy off or session over: forget the observed baseline so a later enable starts fresh. */
    public void reset() {
        lastObserved = Long.MIN_VALUE;
        pending = 0L;
        appliedBeforeBaseline = 0L;
        seedToSend = false;
    }

    /**
     * The storage fee in a settled report's storage subtree, read without creating nodes (vanilla's
     * {@code getNode} adds what it cannot find). Zero when there is none.
     */
    public static long storageFee(com.fs.starfarer.api.campaign.econ.MonthlyReport.FDNode storage) {
        if (storage == null) {
            return 0L;
        }
        float upkeep = storage.totalUpkeep;
        if (upkeep <= 0f && storage.getChildren() != null) {
            for (com.fs.starfarer.api.campaign.econ.MonthlyReport.FDNode child : storage.getChildren().values()) {
                if (child != null) {
                    upkeep += Math.max(child.totalUpkeep, child.upkeep);
                }
            }
        }
        return upkeep > 0f ? (long) Math.floor(upkeep) : 0L;
    }

    long pendingForTest() {
        return pending;
    }

    int retryCountForTest() {
        return retry.size();
    }

    private static void evictOldest(Set<String> ring) {
        while (ring.size() > LEDGER_CAPACITY) {
            Iterator<String> oldest = ring.iterator();
            oldest.next();
            oldest.remove();
        }
    }

    private static void evictOldest(Map<String, Long> ring) {
        while (ring.size() > LEDGER_CAPACITY) {
            Iterator<String> oldest = ring.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
    }
}
