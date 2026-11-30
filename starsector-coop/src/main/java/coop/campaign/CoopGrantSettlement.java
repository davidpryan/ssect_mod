package coop.campaign;

import coop.util.CoopLog;

/**
 * #120: what happens to every {@code CREDITS_GRANT} still undelivered when a session ends for good
 * (the reconnect window expired, or a player pressed "Give up"), and the one feed line that says so.
 *
 * <p><b>Why one class decides this.</b> The transport reports each grant it gives up on through the
 * discard listener, and until now every grant was treated as a gift: the pump logged "returned to the
 * sender" for all of them while most were shared-wallet, experience or story-point messages that
 * nobody had debited and nobody refunded. Each kind needs a different answer:
 *
 * <ul>
 *   <li><b>Money one player gave the other</b> (a gift from the options page, a bounty or mission
 *       payout passed on with separate wallets). The sender's wallet was debited when it was sent and
 *       the partner never got it, so it goes back to the sender. A later session does not re-send it:
 *       the partner's record of paid grants is gone with the session, so a re-send of one that did
 *       arrive would pay twice.</li>
 *   <li><b>A shared-wallet change</b> ({@code treasury:in} / {@code treasury:out}). Nobody was
 *       debited for it; it mirrors a change the sender's game already made to its own wallet, and the
 *       partner still owes that change to the shared balance. It is kept and re-sent under the same
 *       ledger id when the next session starts (the receiver's dedup makes a repeat free), and the
 *       host's balance sync then writes both wallets to the same number.</li>
 *   <li><b>A whole-balance sync or raise</b>, for credits, experience or story points. The next one
 *       replaces it, so it is dropped and nothing is lost.</li>
 *   <li><b>Shared experience and story-point changes</b>: kept and re-sent like the wallet's.</li>
 *   <li><b>Officer experience</b> from a partner's battle: dropped (nothing re-sends it), and counted
 *       so the log says so.</li>
 * </ul>
 *
 * <p>No game types: every rule here is unit-tested with fake wallets.
 */
public final class CoopGrantSettlement {

    private final CoopCreditTransfer transfer;
    private final CoopSharedTreasury wallet;
    private final CoopSharedTreasury[] counters;

    private int returned;
    private long returnedCredits;
    private int refundFailed;
    private long refundFailedCredits;
    private int walletKept;
    private long walletKeptNet;
    private int counterKept;
    private int replaced;
    private int officerXpDropped;
    private int notOurs;

    /**
     * @param transfer the gift transfer, which refunds what it sent
     * @param wallet   the shared wallet ({@code treasury:})
     * @param counters the other mirrored counters (shared experience, shared story points)
     */
    public CoopGrantSettlement(CoopCreditTransfer transfer, CoopSharedTreasury wallet,
                               CoopSharedTreasury... counters) {
        if (transfer == null || wallet == null) {
            throw new NullPointerException("transfer and wallet are required");
        }
        this.transfer = transfer;
        this.wallet = wallet;
        this.counters = counters == null ? new CoopSharedTreasury[0] : counters.clone();
    }

    /**
     * One grant the transport will never deliver. Routed the way the receiver routes an arrival
     * ({@code CoopCampaignReplicator.handleCreditsGrant}), so each kind is settled by its owner.
     */
    public void discarded(String ledgerId, int amount, String reason, String cause) {
        if (coop.combat.CoopPartnerOfficerXp.isReason(reason)) {
            officerXpDropped++;
            return;
        }
        for (CoopSharedTreasury counter : counters) {
            if (counter != null && counter.owns(reason)) {
                if (counter.onDiscarded(ledgerId, cause)) {
                    counterKept++;
                } else {
                    replaced++;
                }
                return;
            }
        }
        if (CoopSharedTreasury.isTreasuryReason(reason)) {
            if (wallet.onDiscarded(ledgerId, cause)) {
                walletKept++;
                walletKeptNet += signedWalletChange(amount, reason);
            } else {
                replaced++;
            }
            return;
        }
        switch (transfer.refundQuietly(ledgerId, amount, cause)) {
            case RETURNED -> {
                returned++;
                returnedCredits += amount;
            }
            case FAILED -> {
                refundFailed++;
                refundFailedCredits += amount;
            }
            default -> notOurs++;
        }
    }

    /** The signed amount of a wallet change; zero for the merge, which carries its amount in the reason. */
    static long signedWalletChange(int amount, String reason) {
        String body = reason.trim().substring(CoopSharedTreasury.REASON_PREFIX.length());
        if (body.startsWith("in")) {
            return amount;
        }
        if (body.startsWith("out")) {
            return -(long) amount;
        }
        return 0L;
    }

    /** How many grants this settlement saw. */
    public int total() {
        return returned + refundFailed + walletKept + counterKept + replaced + officerXpDropped + notOurs;
    }

    /** Credits put back in this side's wallet. */
    public long returnedCredits() {
        return returnedCredits;
    }

    /** Shared-wallet changes kept for the next session. */
    public int walletChangesKept() {
        return walletKept;
    }

    /**
     * The one feed line for the player, or null when no money was involved (a dropped sync is not
     * worth a line: nothing was lost and the next one is already on its way).
     *
     * @param partner the partner's display name; blank reads as "your partner"
     */
    public String feedLine(String partner) {
        String who = partner == null || partner.isBlank() ? "your partner" : partner.trim();
        StringBuilder line = new StringBuilder();
        if (returned > 0) {
            line.append(returned == 1 ? "A credit transfer to " : returned + " credit transfers to ")
                    .append(who).append(" had not arrived when the session ended. ")
                    .append(CoopCreditTransfer.format(returnedCredits))
                    .append(" credits went back to your wallet; ").append(who)
                    .append(" did not get them.");
        }
        if (refundFailed > 0) {
            append(line, CoopCreditTransfer.format(refundFailedCredits) + " credits you sent to " + who
                    + " did not arrive and could not be put back in your wallet. See the log.");
        }
        if (walletKept > 0) {
            String net = walletKeptNet == 0L ? "" : " (" + (walletKeptNet > 0 ? "+" : "-")
                    + CoopCreditTransfer.format(Math.abs(walletKeptNet)) + " credits)";
            append(line, (walletKept == 1 ? "A shared-wallet change" : walletKept + " shared-wallet changes")
                    + net + " had not reached " + who + ". No credits were lost: the next session"
                    + " sends it and sets both wallets to the same balance.");
        }
        return line.length() == 0 ? null : "Co-op: " + line;
    }

    private static void append(StringBuilder line, String sentence) {
        if (line.length() > 0) {
            line.append(' ');
        }
        line.append(sentence);
    }

    /** The log line: every grant accounted for by kind. */
    public String logLine() {
        return "Coop session end settled " + total() + " undelivered credit grant(s): "
                + returned + " returned to this side's wallet (" + returnedCredits + " credits), "
                + refundFailed + " refund(s) failed (" + refundFailedCredits + " credits still owed), "
                + walletKept + " shared-wallet change(s) kept to re-send next session (net "
                + walletKeptNet + "), " + counterKept + " shared XP/story-point change(s) kept to"
                + " re-send, " + replaced + " whole-value sync(s) dropped (the next one replaces it), "
                + officerXpDropped + " officer-XP grant(s) dropped, " + notOurs
                + " not sent by this side (nothing to return)";
    }

    /** Posts {@link #feedLine} through the transfer's feeds, and logs {@link #logLine}. */
    public void report(String partner) {
        if (total() == 0) {
            return;
        }
        if (refundFailed > 0) {
            CoopLog.warn(CoopGrantSettlement.class, logLine());
        } else {
            CoopLog.info(CoopGrantSettlement.class, logLine());
        }
        String line = feedLine(partner);
        if (line != null) {
            transfer.announce(line);
        }
    }
}
