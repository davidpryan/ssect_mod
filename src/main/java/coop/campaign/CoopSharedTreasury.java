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
        if (engine == null || link == null) {
            throw new NullPointerException("engine and link are required");
        }
        this.engine = engine;
        this.link = link;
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
            if (!engine.seeded()) {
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
        String reason = (signed > 0 ? REASON_IN : REASON_OUT) + ":" + balance;
        try {
            link.sendGrant(id, (int) Math.abs(signed), reason);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop shared treasury send failed ledger=" + id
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
        if (!isTreasuryReason(reason)) {
            throw new IllegalArgumentException("not a treasury reason: " + reason);
        }
        if (applied.contains(id)) {
            return false;
        }
        String body = reason.trim().substring(REASON_PREFIX.length());
        boolean out = body.startsWith("out");
        long signed = out ? -(long) amount : amount;
        if (!engine.addCredits(signed)) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop shared treasury delta NOT applied ledger=" + id
                    + " delta=" + signed + ": the wallet could not be written");
            return false;
        }
        applied.add(id);
        evictOldest(applied);
        if (lastObserved != Long.MIN_VALUE) {
            lastObserved += signed; // our own write: never echo it back
        } else {
            appliedBeforeBaseline += signed;
        }
        noteDrift(id, body);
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
                CoopLog.info(CoopSharedTreasury.class, "Coop shared treasury drift after ledger=" + id
                        + ": partner reported " + theirs + ", local " + ours
                        + " (expected while changes are in flight; persistent drift is a bug)");
            }
        } catch (NumberFormatException ignored) {
            // an older sender without the balance suffix
        }
    }

    /** The transport threw a treasury grant away; send it again under the same id later. */
    public void onDiscarded(String ledgerId, String cause) {
        if (ledgerId == null || !outstanding.containsKey(ledgerId)) {
            return;
        }
        if (!retry.contains(ledgerId)) {
            retry.add(ledgerId);
        }
        CoopLog.warn(CoopSharedTreasury.class, "Coop shared treasury delta discarded ledger=" + ledgerId
                + " cause=" + cause + "; will re-send under the same id");
    }

    /** Policy off or session over: forget the observed baseline so a later enable starts fresh. */
    public void reset() {
        lastObserved = Long.MIN_VALUE;
        pending = 0L;
        appliedBeforeBaseline = 0L;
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
