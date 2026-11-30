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
 * <p>#85: with a {@link Journal} attached (the treasury only), each change also carries what it was
 * for, as an optional last field of the reason ({@link CoopWalletReason}), and goes as one grant per
 * labelled share. An older receiver ignores the field; the money is the same either way.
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
 *   <li>Drift is detected (each delta carries the sender's resulting balance) and logged; the
 *       host's periodic whole-balance sync ({@link #sendSync}) corrects it at a quiet moment.</li>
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
         * Host only: whether this campaign's pot already holds the partner's first-session merge.
         * Kept in the host's save, so a guest that reloads a save from before its merge cannot add
         * its old balance a second time.
         */
        default boolean partnerMerged() {
            return false;
        }

        /** Host only: records that the partner's merge is in the pot. */
        default void markPartnerMerged() {
        }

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

        /**
         * True on the host. The host decides whether a guest's first-session merge is the first one
         * this campaign has seen (see {@link Engine#partnerMerged}); the default keeps the old
         * symmetric behaviour for callers that never say.
         */
        default boolean isAuthority() {
            return false;
        }

        /** Wall clock for the sync quiet window. */
        default long nowMillis() {
            return System.currentTimeMillis();
        }
    }

    /**
     * #85: what each wallet change was for, and the list both players see. Only the treasury has
     * one; shared experience and story points run without, and send exactly what they always sent.
     */
    public interface Journal {
        /** Splits one local change into labelled parts that add up to it exactly. */
        List<CoopWalletReason.Part> attribute(long signed);

        /** One labelled share of a change this side made, when it is noticed. */
        void recordLocal(long signed, CoopWalletReason.Cause cause);

        /** A change the partner made, once per ledger id, when it arrives. */
        void recordPartner(long signed, CoopWalletReason.Cause cause);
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
    /** SUM mode, guest: the first-session merge is still to be sent. */
    private boolean mergeToSend;
    /** SUM mode, guest: the signed balance this side brings to the pot. */
    private long mergeAmount;
    /** The ledger id the merge went out under, so a discard re-sends it. */
    private String mergeLedgerId;
    /** {@link Link#nowMillis} of the last change this side sent; Long.MIN_VALUE before any. */
    private long lastLocalSendMillis = Long.MIN_VALUE;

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
    /** #85: null for the counters that carry no causes. */
    private Journal journal;
    /** #85: {@link #pending}, labelled; empty without a journal. Oldest first. */
    private final List<PendingPart> pendingParts = new ArrayList<>();
    /** #85: the cause each outstanding id went out with, so a re-send carries it again. */
    private final LinkedHashMap<String, CoopWalletReason.Cause> outstandingCause = new LinkedHashMap<>();

    /** One labelled share of the unsent change; the amount shrinks as chunks go out. */
    private static final class PendingPart {
        long amount;
        final CoopWalletReason.Cause cause;

        PendingPart(long amount, CoopWalletReason.Cause cause) {
            this.amount = amount;
            this.cause = cause;
        }
    }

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

    /** #85: attach the cause journal (the treasury only). Null detaches it. */
    public void setJournal(Journal journal) {
        this.journal = journal;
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
                if (link.isAuthority()) {
                    // The host's pot is the canonical one: its balance goes out as an ordinary
                    // change, and it is seeded from this moment.
                    lastObserved = appliedBeforeBaseline;
                    engine.markSeeded();
                } else {
                    // The guest's balance goes as one merge message the host may refuse: the host
                    // keeps the only record of whether this campaign already has the guest's
                    // money, so a guest save from before its merge cannot add it twice. The guest
                    // marks itself seeded only when a host sync says the merge is in.
                    lastObserved = now;
                    mergeAmount = now - appliedBeforeBaseline;
                    mergeToSend = true;
                }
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
            labelPending(diff);
        }
        flush(now);
    }

    /** #85: label a change this side just made, and put it on this side's list. */
    private void labelPending(long diff) {
        if (journal == null) {
            return;
        }
        List<CoopWalletReason.Part> parts;
        try {
            parts = journal.attribute(diff);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + ": could not label a change", ex);
            parts = null;
        }
        long labelled = 0L;
        if (parts != null) {
            for (CoopWalletReason.Part part : parts) {
                if (part != null && part.amount() != 0L) {
                    addPart(part.amount(), part.cause());
                    labelled += part.amount();
                }
            }
        }
        if (labelled != diff) {
            addPart(diff - labelled, CoopWalletReason.UNKNOWN); // never lose money to a label
        }
        if (pending == 0L) {
            pendingParts.clear(); // nets out with what was unsent: nothing goes to the partner
        }
    }

    private void addPart(long amount, CoopWalletReason.Cause cause) {
        CoopWalletReason.Cause why = cause == null ? CoopWalletReason.UNKNOWN : cause;
        if (journal != null) {
            try {
                journal.recordLocal(amount, why);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + ": could not list a change", ex);
            }
        }
        if (!pendingParts.isEmpty()) {
            PendingPart last = pendingParts.get(pendingParts.size() - 1);
            if (last.cause.equals(why) && Long.signum(last.amount) == Long.signum(amount)) {
                last.amount += amount;
                return;
            }
        }
        pendingParts.add(new PendingPart(amount, why));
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
                noteLocalSend();
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + " seed send failed; will retry", ex);
                return;
            }
        }
        if (mergeToSend) {
            if (mergeLedgerId == null) {
                try {
                    mergeLedgerId = coop.util.CoopText.requireText(link.mintLedgerId(), "ledgerId");
                } catch (RuntimeException ex) {
                    CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + ": no ledger id; will retry", ex);
                    return;
                }
            }
            try {
                link.sendGrant(mergeLedgerId, 1, prefix + "merge:" + mergeAmount);
                mergeToSend = false;
                noteLocalSend();
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + " merge send failed; will retry", ex);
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
        while (pending != 0L || !pendingParts.isEmpty()) {
            if (pending == 0L) {
                pendingParts.clear(); // labelled shares that net to nothing: nothing to send
                break;
            }
            // #85: one grant per labelled share, so each carries its own cause. What no share
            // covers (no journal, or an adjustment) goes as before, without one.
            PendingPart part = pendingParts.isEmpty() ? null : pendingParts.get(0);
            if (part != null && part.amount == 0L) {
                pendingParts.remove(0);
                continue;
            }
            long want = part == null ? pending : part.amount;
            long chunk = Math.max(-MAX_CHUNK, Math.min(MAX_CHUNK, want));
            String id;
            try {
                id = coop.util.CoopText.requireText(link.mintLedgerId(), "ledgerId");
            } catch (RuntimeException ex) {
                CoopLog.warn(CoopSharedTreasury.class, "Coop shared treasury: no ledger id; will retry", ex);
                return;
            }
            pending -= chunk;
            CoopWalletReason.Cause cause = null;
            if (part != null) {
                part.amount -= chunk;
                cause = part.cause;
                if (part.amount == 0L) {
                    pendingParts.remove(0);
                }
            }
            outstanding.put(id, chunk);
            evictOldest(outstanding);
            if (cause != null && cause.code() != CoopWalletReason.Code.UNKNOWN) {
                outstandingCause.put(id, cause);
                evictOldestCause();
            }
            sendChunk(id, chunk, balance);
        }
    }

    private void evictOldestCause() {
        while (outstandingCause.size() > LEDGER_CAPACITY) {
            Iterator<String> oldest = outstandingCause.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
    }

    private void sendChunk(String id, long signed, long balance) {
        String reason = CoopWalletReason.withCause(prefix + (signed > 0 ? "in" : "out") + ":" + balance,
                outstandingCause.get(id));
        try {
            link.sendGrant(id, (int) Math.abs(signed), reason);
            noteLocalSend();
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
        if (body.startsWith("raise:")) {
            return receiveRaise(id, body.substring("raise:".length()));
        }
        if (body.startsWith("merge:")) {
            return receiveMerge(id, body.substring("merge:".length()));
        }
        boolean out = body.startsWith("out");
        long signed = out ? -(long) amount : amount;
        if (awaitingMergeConfirmation()) {
            // Until the host says our merge is in, this wallet holds our own balance only, which is
            // what a reload of this save would merge again. The host's changes reach us whole in
            // the sync that confirms the merge, so this one is settled without a write.
            applied.add(id);
            evictOldest(applied);
            recordPartner(signed, body); // still a change to the shared wallet: list it
            return false;
        }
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
        recordPartner(signed, body);
        return true;
    }

    /** #85: the partner's change, with the cause it carried, on this side's list. */
    private void recordPartner(long signed, String body) {
        if (journal == null) {
            return;
        }
        try {
            journal.recordPartner(signed, CoopWalletReason.decodeBody(body));
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + ": could not list the partner's change", ex);
        }
    }

    /**
     * Sends a change the partner should apply without writing our own wallet: the guest's month-end
     * debt, which vanilla clamped away locally, still belongs to the shared pot.
     */
    public void addAdjustment(long signed) {
        addAdjustment(signed, null);
    }

    /** {@link #addAdjustment(long)}, labelled for the list (#85); null is unlabelled. */
    public void addAdjustment(long signed, CoopWalletReason.Cause cause) {
        if (signed == 0L) {
            return;
        }
        boolean wasZero = pending == 0L;
        pending += signed;
        if (journal != null && cause != null) {
            if (wasZero) {
                pendingParts.clear();
            }
            addPart(signed, cause);
        } else if (!pendingParts.isEmpty()) {
            pendingParts.add(new PendingPart(signed, CoopWalletReason.UNKNOWN));
        }
        if (pending == 0L) {
            pendingParts.clear();
        }
    }

    /**
     * How long after this side last sent a change it ignores a sync or raise. The partner's number
     * was taken before our change reached it, so writing it now would undo our change on screen
     * until the next sync. A round trip is far shorter; the next sync, 15 s later, heals anything
     * skipped.
     */
    static final long SYNC_QUIET_MILLIS = 3_000L;

    /**
     * Host only, at a quiet moment: sends the host's whole balance so the guest's wallet is written
     * to exactly the same number. This is what keeps one whole-number balance across both machines:
     * float rounding above 16,777,216 credits, a month-end clamp, or any write this class could not
     * see is healed at the next sync instead of drifting for ever. The reason also says whether the
     * guest's first-session merge is in the host's pot ({@code :1}), which is what lets the guest
     * mark itself seeded.
     *
     * @return true when a sync was handed to the transport
     */
    public boolean sendSync() {
        return sendWhole("sync:", link.isAuthority() && engine.partnerMerged() ? ":1" : ":0");
    }

    /**
     * MAX mode (experience): sends this side's value so a partner that fell behind (a crash, a
     * reload of an older save) is raised to it. Never lowers anyone, so either side may send it.
     */
    public boolean sendRaise() {
        return sendWhole("raise:", "");
    }

    private boolean sendWhole(String kind, String suffix) {
        if (lastObserved == Long.MIN_VALUE || !link.canSend()) {
            return false;
        }
        // Something of ours is still on its way: the partner would apply it on top of this number.
        if (pending != 0L || !retry.isEmpty() || seedToSend || mergeToSend) {
            return false;
        }
        long now = engine.credits();
        if (now == NO_WALLET || now != lastObserved) {
            return false; // a change this class has not sent yet; the next interval carries it
        }
        try {
            String id = coop.util.CoopText.requireText(link.mintLedgerId(), "ledgerId");
            link.sendGrant(id, 1, prefix + kind + now + suffix);
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + " " + kind + " send failed; next interval retries", ex);
            return false;
        }
    }

    /**
     * Whether a whole-value write from the partner may land now: we have a baseline and nothing of
     * ours is unsent, unseen or recently sent.
     */
    private boolean quietForWholeValue(long now) {
        if (lastObserved == Long.MIN_VALUE || now == NO_WALLET) {
            return false;
        }
        if (now != lastObserved || pending != 0L || !retry.isEmpty() || seedToSend || mergeToSend) {
            return false;
        }
        return lastLocalSendMillis == Long.MIN_VALUE
                || link.nowMillis() - lastLocalSendMillis >= SYNC_QUIET_MILLIS;
    }

    /** Guest side of {@link #sendSync}: adopt the host's balance, as our own (never echoed) write. */
    private boolean receiveSync(String id, String value) {
        applied.add(id);
        evictOldest(applied);
        String[] parts = value.trim().split(":");
        long target;
        try {
            target = Long.parseLong(parts[0].trim());
        } catch (NumberFormatException ex) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + ": unreadable sync '" + value + "'");
            return false;
        }
        if (parts.length > 1 && "1".equals(parts[1].trim()) && !link.isAuthority() && !engine.seeded()) {
            engine.markSeeded();
            CoopLog.info(CoopSharedTreasury.class, "Coop " + label + ": the host has this side's"
                    + " first-session merge; seeded");
        }
        if (awaitingMergeConfirmation()) {
            return false; // the host does not have our merge yet: keep our own balance
        }
        long now = engine.credits();
        if (!quietForWholeValue(now)) {
            return false; // no baseline yet, or a change of ours the host has not seen
        }
        if (now == target) {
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

    /** {@link #sendRaise}'s receiver: catch up to a partner that is ahead, never fall back. */
    private boolean receiveRaise(String id, String value) {
        applied.add(id);
        evictOldest(applied);
        long target;
        try {
            target = Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + ": unreadable raise '" + value + "'");
            return false;
        }
        long now = engine.credits();
        if (firstSession != FirstSession.MAX || !quietForWholeValue(now) || target <= now) {
            return false;
        }
        if (!engine.addCredits(target - now)) {
            return false;
        }
        long after = engine.credits();
        lastObserved += after != NO_WALLET ? after - now : target - now;
        CoopLog.info(CoopSharedTreasury.class, "Coop " + label + ": caught up by " + (target - now)
                + " to the partner's " + target);
        return true;
    }

    /**
     * SUM mode: the partner's first-session balance. The host takes one per campaign and refuses
     * the rest, logged; the guest applies the host's (older peers that merged symmetrically).
     */
    private boolean receiveMerge(String id, String value) {
        long signed;
        try {
            signed = Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + ": unreadable merge '" + value + "'");
            applied.add(id);
            return false;
        }
        if (link.isAuthority() && engine.partnerMerged()) {
            applied.add(id);
            evictOldest(applied);
            CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + ": refused a second first-session"
                    + " merge of " + signed + " ledger=" + id + "; this campaign's pot already has the"
                    + " partner's balance (their save predates the merge). The next sync corrects their"
                    + " wallet.");
            return false;
        }
        long before = engine.credits();
        if (signed != 0L && !engine.addCredits(signed)) {
            CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + " merge NOT applied ledger=" + id
                    + ": the value could not be written");
            return false; // left unapplied so the resume replay can still land it
        }
        applied.add(id);
        evictOldest(applied);
        if (link.isAuthority()) {
            engine.markPartnerMerged();
        }
        long after = engine.credits();
        long moved = before != NO_WALLET && after != NO_WALLET ? after - before : signed;
        if (lastObserved != Long.MIN_VALUE) {
            lastObserved += moved;
        } else {
            appliedBeforeBaseline += moved;
        }
        CoopLog.info(CoopSharedTreasury.class, "Coop " + label + ": took the partner's first-session"
                + " balance of " + signed + " into the pot");
        return true;
    }

    /**
     * SUM mode, guest, before the host's sync has said our first-session merge is in its pot. The
     * wallet then holds only this side's balance (and its own changes), so a crash and a reload of
     * a save from this window merges the same amount the host may already have, and the host's
     * merge flag refuses it. Writing the host's changes in here would make a reload merge the
     * host's money back into the host's pot.
     */
    private boolean awaitingMergeConfirmation() {
        return firstSession == FirstSession.SUM && !link.isAuthority() && !engine.seeded();
    }

    /**
     * This side's value for the periodic state check ({@link CoopStateDigest}), or {@link #NO_WALLET}
     * while it is not settled enough to compare: no baseline yet, a change of ours unsent or sent
     * inside the last {@link #SYNC_QUIET_MILLIS} (the partner may not have it yet), the first-session
     * merge or seed still owed, or the guest still waiting for the host to confirm its merge. A value
     * left out is simply not compared, so a busy wallet costs nothing but a skipped check.
     */
    public long valueForCheck() {
        if (lastObserved == Long.MIN_VALUE || pending != 0L || !retry.isEmpty() || seedToSend || mergeToSend
                || awaitingMergeConfirmation()) {
            return NO_WALLET;
        }
        if (lastLocalSendMillis != Long.MIN_VALUE && link.nowMillis() - lastLocalSendMillis < SYNC_QUIET_MILLIS) {
            return NO_WALLET;
        }
        long now = engine.credits();
        return now == NO_WALLET || now != lastObserved ? NO_WALLET : now;
    }

    /** Whether a partner grant reached a final state here, so the transport may acknowledge it. */
    public boolean hasSettled(String ledgerId) {
        return ledgerId != null && applied.contains(ledgerId.trim());
    }

    private void noteLocalSend() {
        try {
            lastLocalSendMillis = link.nowMillis();
        } catch (RuntimeException ex) {
            lastLocalSendMillis = Long.MIN_VALUE;
        }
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
        // #85: the balance is the field after the direction; a cause token may follow it.
        Long balance = CoopWalletReason.balanceOf(body);
        if (balance == null || pending != 0L || !retry.isEmpty()) {
            return; // an older sender without the balance suffix, or ours still in flight
        }
        long theirs = balance;
        long ours = engine.credits();
        if (ours != NO_WALLET && Math.abs(ours - theirs) > 1L) {
            CoopLog.info(CoopSharedTreasury.class, "Coop " + label + " drift after ledger=" + id
                    + ": partner reported " + theirs + ", local " + ours
                    + " (expected while changes are in flight; persistent drift is a bug)");
        }
    }

    /**
     * The transport threw a grant of this counter away; send it again under the same id later.
     *
     * <p>#120: a session end is no exception. A change that never reached the partner is still owed
     * to the shared value, and the next session is where it can land: this side keeps it, the
     * receiver's ledger dedup makes a redelivery of one it did apply free, and the host's balance
     * sync at the start of the next session corrects anything a reload on either side undid.
     *
     * @return true when the grant is kept to re-send (a change, the first-session seed or merge);
     *         false for a whole-value sync or raise, which the next interval replaces anyway, and
     *         for an id this side did not send
     */
    public boolean onDiscarded(String ledgerId, String cause) {
        if (ledgerId != null && ledgerId.equals(seedLedgerId)) {
            seedToSend = true; // same id again; the receiver's dedup makes a late duplicate safe
            return true;
        }
        if (ledgerId != null && ledgerId.equals(mergeLedgerId)) {
            mergeToSend = true; // same id: the host's dedup and its merge flag make a repeat safe
            return true;
        }
        if (ledgerId == null || !outstanding.containsKey(ledgerId)) {
            return false;
        }
        if (!retry.contains(ledgerId)) {
            retry.add(ledgerId);
        }
        CoopLog.warn(CoopSharedTreasury.class, "Coop " + label + " delta discarded ledger=" + ledgerId
                + " cause=" + cause + "; will re-send under the same id");
        return true;
    }

    /** Policy off or session over: forget the observed baseline so a later enable starts fresh. */
    public void reset() {
        lastObserved = Long.MIN_VALUE;
        pending = 0L;
        pendingParts.clear();
        appliedBeforeBaseline = 0L;
        seedToSend = false;
        mergeToSend = false;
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

    /** The monthly report node vanilla's and Nexerelin's Galatia Academy stipend write under FLEET. */
    public static final String STIPEND_NODE = "GA_stipend";

    /**
     * The Galatia Academy stipend in a settled report's fleet subtree, read without creating nodes.
     * Vanilla's {@code GalatianAcademyStipend} and Nexerelin's {@code Nex_GalatianAcademyStipend} both
     * write it as {@code FLEET/GA_stipend}. Zero when there is none.
     */
    public static long stipendIncome(com.fs.starfarer.api.campaign.econ.MonthlyReport.FDNode fleet) {
        if (fleet == null || fleet.getChildren() == null) {
            return 0L;
        }
        com.fs.starfarer.api.campaign.econ.MonthlyReport.FDNode node = fleet.getChildren().get(STIPEND_NODE);
        if (node == null) {
            return 0L;
        }
        float income = Math.max(node.income, node.totalIncome);
        return income > 0f ? (long) Math.floor(income) : 0L;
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
