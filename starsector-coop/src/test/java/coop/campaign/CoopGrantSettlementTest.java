package coop.campaign;

import coop.net.CoopMessages;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #120: a session that ends for good with credit grants still undelivered. For every grant kind:
 * queue it, end the session, start a new one, and compare both wallets, with the shared wallet on and
 * off. The property is the issue's: no credit is lost or made twice, both wallets end at the right
 * value, and the player who sent money reads one plain line about it.
 *
 * <p>Each side is the real {@link CoopCreditTransfer} and {@link CoopSharedTreasury} over one fake
 * wallet, joined by a fake wire that holds grants until {@link #deliver}. "The session ends" is what
 * {@code CoopNetPump.endSessionAfterDrop} does: every grant still on the wire is handed to a
 * {@link CoopGrantSettlement}, and the gift ledger is cleared with the session.
 */
class CoopGrantSettlementTest {

    private static final long START = 10_000L;

    /** One wallet behind both engines, as in the game: the gift transfer and the treasury share it. */
    static final class Wallet implements CoopCreditTransfer.Engine, CoopSharedTreasury.Engine {
        long credits;
        boolean refuseWrites;
        final String partner;
        final List<String> feed = new ArrayList<>();
        final List<String> intel = new ArrayList<>();

        Wallet(long credits, String partner) {
            this.credits = credits;
            this.partner = partner;
        }

        @Override public long credits() { return credits; }

        @Override public boolean addCredits(long delta) {
            if (refuseWrites) {
                return false;
            }
            credits += delta;
            return true;
        }

        @Override public void feed(String line) { feed.add(line); }

        @Override public void intel(String line) { intel.add(line); }

        @Override public String partnerName() { return partner; }

        // Both campaigns already merged in an earlier session: the case a reconnect is.
        @Override public boolean seeded() { return true; }

        @Override public void markSeeded() { }

        @Override public boolean partnerMerged() { return true; }
    }

    /** Grants wait here until delivered or until the session ends. */
    static final class Wire implements CoopCreditTransfer.Link, CoopSharedTreasury.Link {
        final String player;
        final boolean host;
        String session = "s1";
        boolean up = true;
        /** A reconnect grace: the pump's write gate refuses credit grants. */
        boolean held;
        long now = 1_000_000L;
        int seq;
        final List<CoopMessages.Message> queue = new ArrayList<>();

        Wire(String player, boolean host) {
            this.player = player;
            this.host = host;
        }

        @Override public boolean canSend() { return up; }

        @Override public String mintLedgerId() { return session + "-" + player + "-" + (++seq); }

        @Override public void sendGrant(String ledgerId, int amount, String reason) {
            queue.add(CoopMessages.creditsGrant(session, ++seq, now, ledgerId, amount, reason));
        }

        @Override public boolean isAuthority() { return host; }

        @Override public long nowMillis() { return now; }
    }

    /** {@code CoopCampaignReplicator.CounterLink}: the same wire, refusing while grants are held. */
    static final class CounterWire implements CoopSharedTreasury.Link {
        final Wire wire;

        CounterWire(Wire wire) { this.wire = wire; }

        @Override public boolean canSend() { return wire.canSend() && !wire.held; }

        @Override public String mintLedgerId() { return wire.mintLedgerId(); }

        @Override public void sendGrant(String ledgerId, int amount, String reason) {
            wire.sendGrant(ledgerId, amount, reason);
        }

        @Override public boolean isAuthority() { return wire.isAuthority(); }

        @Override public long nowMillis() { return wire.nowMillis(); }
    }

    static final class Side {
        final Wallet wallet;
        final Wire wire;
        final CoopCreditTransfer gifts;
        final CoopSharedTreasury treasury;
        final boolean shared;

        Side(String player, String partner, boolean host, boolean shared) {
            this.wallet = new Wallet(START, partner);
            this.wire = new Wire(player, host);
            this.gifts = new CoopCreditTransfer(wallet, wire);
            this.treasury = new CoopSharedTreasury(wallet, new CounterWire(wire));
            this.shared = shared;
        }

        /** One campaign frame of a live session; the replicator skips the treasury between sessions. */
        void tick() {
            if (shared) {
                treasury.tick();
            }
        }

        /** The receiver's routing, as {@code handleCreditsGrant} does it. */
        void receive(CoopMessages.Message message) {
            CoopMessages.CreditsGrant grant = CoopMessages.parseCreditsGrant(message);
            if (CoopSharedTreasury.isTreasuryReason(grant.reason())) {
                treasury.receive(grant.ledgerId(), grant.amount(), grant.reason());
            } else {
                gifts.receive(grant.ledgerId(), grant.amount(), grant.reason());
            }
        }

        /** {@code endSessionAfterDrop}: settle what is still on the wire, then the session's ledger goes. */
        CoopGrantSettlement endSession() {
            CoopGrantSettlement settlement = new CoopGrantSettlement(gifts, treasury);
            for (CoopMessages.Message message : wire.queue) {
                CoopMessages.CreditsGrant grant = CoopMessages.parseCreditsGrant(message);
                settlement.discarded(grant.ledgerId(), grant.amount(), grant.reason(), "session-end");
            }
            wire.queue.clear();
            wire.up = false;
            wire.held = false;
            gifts.clear();
            settlement.report(wallet.partner);
            return settlement;
        }

        void startSession(String sessionId) {
            wire.session = sessionId;
            wire.up = true;
        }
    }

    private Side host;
    private Side guest;

    private void play(boolean sharedWallet) {
        host = new Side("host", "Guest", true, sharedWallet);
        guest = new Side("guest", "Host", false, sharedWallet);
        // First frames of the session: each treasury takes its baseline.
        host.tick();
        guest.tick();
        assertTrue(host.wire.queue.isEmpty() && guest.wire.queue.isEmpty());
    }

    private static void deliver(Side from, Side to) {
        List<CoopMessages.Message> batch = new ArrayList<>(from.wire.queue);
        from.wire.queue.clear();
        for (CoopMessages.Message message : batch) {
            to.receive(message);
        }
    }

    /** The link dies, the reconnect window closes without a resume, and both sides end the session. */
    private void endSession() {
        host.wire.up = false;
        guest.wire.up = false;
        host.endSession();
        guest.endSession();
    }

    /** The next session: a few frames each way, then the host's balance sync once both are quiet. */
    private void nextSession() {
        host.startSession("s2");
        guest.startSession("s2");
        for (int frame = 0; frame < 3; frame++) {
            host.tick();
            guest.tick();
            deliver(host, guest);
            deliver(guest, host);
        }
        host.wire.now += CoopSharedTreasury.SYNC_QUIET_MILLIS + 1L;
        guest.wire.now += CoopSharedTreasury.SYNC_QUIET_MILLIS + 1L;
        if (host.shared) {
            host.treasury.sendSync();
            deliver(host, guest);
        }
    }

    /** While apart, the player still in the game earns and spends (the CR-W1 steps). */
    private static void earnAndSpendWhileApart(Side side) {
        side.wallet.credits += 1_500L;
        side.wallet.credits -= 300L;
    }

    private static long feedLinesMentioning(Side side, String text) {
        return side.wallet.feed.stream().filter(line -> line.contains(text)).count();
    }

    // ---- gift from the options page --------------------------------------------------------------

    @Test
    void anUndeliveredGiftGoesBackToTheSenderWithSeparateWallets() {
        play(false);
        assertEquals(CoopCreditTransfer.Result.SENT, host.gifts.send(4_000));
        assertEquals(1, host.wire.queue.size(), "queued, never written");

        endSession();
        earnAndSpendWhileApart(guest);
        nextSession();

        assertEquals(START, host.wallet.credits, "the gift came back");
        assertEquals(START + 1_200L, guest.wallet.credits, "and was never paid out as well");
        assertEquals(1, feedLinesMentioning(host, "4,000 credits went back to your wallet"),
                host.wallet.feed.toString());
        assertEquals(0, feedLinesMentioning(host, "could not be delivered and were returned"),
                "one line for the session end, not one per grant");
        assertTrue(guest.wallet.feed.isEmpty(), guest.wallet.feed.toString());
    }

    @Test
    void anUndeliveredGiftLeavesBothWalletsEqualWithTheSharedWallet() {
        // The options page hides the gift row while the wallet is shared; this is the safety net for
        // a gift that was already in flight when the wallet came on.
        play(true);
        assertEquals(CoopCreditTransfer.Result.SENT, host.gifts.send(4_000));
        host.tick(); // the debit is a wallet change, mirrored as treasury:out
        host.wallet.feed.clear(); // the "Sent" line

        endSession();
        earnAndSpendWhileApart(guest);
        nextSession();

        long expected = START + 1_200L; // the gift cancelled out; the guest's earnings are shared
        assertEquals(expected, host.wallet.credits);
        assertEquals(expected, guest.wallet.credits);
        assertEquals(1, host.wallet.feed.size(), host.wallet.feed.toString());
    }

    // ---- bounty and mission payouts passed on with separate wallets --------------------------------

    @Test
    void anUndeliveredBountyPayoutStaysWithTheHostWithSeparateWallets() {
        assertForwardedPayoutComesBack(true);
    }

    @Test
    void anUndeliveredMissionPayoutStaysWithTheHostWithSeparateWallets() {
        assertForwardedPayoutComesBack(false);
    }

    private void assertForwardedPayoutComesBack(boolean bounty) {
        play(false);
        host.wallet.credits += 3_000L; // vanilla pays the host for the partner's kill or battle
        CoopCreditTransfer.Result result = bounty
                ? host.gifts.forwardBountyPayout(3_000, "bounty:b-1", "Kade")
                : host.gifts.forwardMissionPayout(3_000, "mission:battle-1");
        assertEquals(CoopCreditTransfer.Result.SENT, result);

        endSession();
        nextSession();

        assertEquals(START + 3_000L, host.wallet.credits,
                "nothing re-sends it, so it is the host's to send on from the options page");
        assertEquals(START, guest.wallet.credits, "not paid as well");
        assertEquals(1, feedLinesMentioning(host, "Guest did not get them"), host.wallet.feed.toString());
    }

    @Test
    void aPayoutWithTheSharedWalletIsAWalletChangeAndReachesBothWallets() {
        // With the wallet shared nothing is passed on (CoopBountySync.forwardsPayout): the host's
        // wallet simply went up, and that change is what was in flight.
        play(true);
        host.wallet.credits += 3_000L;
        host.tick();
        assertEquals(1, host.wire.queue.size());

        endSession();
        earnAndSpendWhileApart(guest);
        nextSession();

        long expected = START + 3_000L + 1_200L;
        assertEquals(expected, host.wallet.credits);
        assertEquals(expected, guest.wallet.credits);
        assertEquals(1, feedLinesMentioning(host, "No credits were lost"), host.wallet.feed.toString());
    }

    // ---- shared-wallet changes -------------------------------------------------------------------

    @Test
    void aGuestSpendInFlightIsKeptAndLandsInTheNextSession() {
        play(true);
        guest.wallet.credits -= 2_000L;
        guest.tick();
        assertEquals(1, guest.wire.queue.size(), "treasury:out:2000 on the wire");

        endSession();
        earnAndSpendWhileApart(host);
        nextSession();

        long expected = START - 2_000L + 1_200L;
        assertEquals(expected, host.wallet.credits, "the guest's purchase was not free");
        assertEquals(expected, guest.wallet.credits);
        assertEquals(1, guest.wallet.feed.size(), guest.wallet.feed.toString());
        assertTrue(guest.wallet.feed.get(0).contains("(-2,000 credits)"), guest.wallet.feed.toString());
        assertFalse(guest.wallet.feed.get(0).contains("went back"),
                "a wallet change is not a refund: nobody was debited for it");
    }

    @Test
    void withSeparateWalletsASpendIsNotMirroredAndNothingIsSettled() {
        play(false);
        guest.wallet.credits -= 2_000L;
        guest.tick();
        assertTrue(guest.wire.queue.isEmpty());

        endSession();
        earnAndSpendWhileApart(host);
        nextSession();

        assertEquals(START + 1_200L, host.wallet.credits);
        assertEquals(START - 2_000L, guest.wallet.credits);
        assertTrue(host.wallet.feed.isEmpty() && guest.wallet.feed.isEmpty());
    }

    @Test
    void aSharedWalletChangeTheReceiverAlreadyAppliedIsNotAppliedTwice() {
        // Written and applied, but the acknowledgement died with the socket: the sender keeps it, the
        // re-send carries the same ledger id, and the receiver's dedup pays nothing.
        play(true);
        host.wallet.credits += 700L;
        host.tick();
        CoopMessages.Message written = host.wire.queue.get(0);
        guest.receive(written);

        endSession();
        nextSession();

        assertEquals(START + 700L, host.wallet.credits);
        assertEquals(START + 700L, guest.wallet.credits);
    }

    @Test
    void aStaleBalanceSyncIsDroppedWithoutALineAndTheNextOneMatchesTheWallets() {
        play(true);
        host.wire.now += CoopSharedTreasury.SYNC_QUIET_MILLIS + 1L;
        assertTrue(host.treasury.sendSync());

        endSession();
        earnAndSpendWhileApart(host);
        nextSession();

        assertEquals(START + 1_200L, host.wallet.credits);
        assertEquals(START + 1_200L, guest.wallet.credits);
        assertTrue(host.wallet.feed.isEmpty(), "nothing was lost, so nothing to tell the player");
    }

    @Test
    void duringAReconnectGraceTheWalletKeepsItsChangeInsteadOfQueueingIt() {
        play(true);
        host.wire.held = true;
        host.wallet.credits += 900L;
        host.treasury.sendSync();
        host.tick();
        assertTrue(host.wire.queue.isEmpty(), "nothing queued that the grace could strand");

        endSession();
        nextSession();

        assertEquals(START + 900L, host.wallet.credits);
        assertEquals(START + 900L, guest.wallet.credits);
        assertTrue(host.wallet.feed.isEmpty(), host.wallet.feed.toString());
    }

    // ---- the settlement itself ------------------------------------------------------------------

    @Test
    void severalKindsAtOnceGiveOneLineThatSaysWhatHappenedToEach() {
        play(true);
        host.gifts.send(1_000);
        host.gifts.send(2_000);
        host.tick();
        assertEquals(3, host.wire.queue.size());
        host.wallet.feed.clear(); // the two "Sent" lines

        CoopGrantSettlement settled = host.endSession();

        assertEquals(3, settled.total());
        assertEquals(3_000L, settled.returnedCredits());
        assertEquals(1, settled.walletChangesKept());
        assertEquals(1, host.wallet.feed.size(), host.wallet.feed.toString());
        String line = host.wallet.feed.get(0);
        assertTrue(line.startsWith("Co-op: 2 credit transfers to Guest"), line);
        assertTrue(line.contains("3,000 credits went back to your wallet"), line);
        assertTrue(line.contains("A shared-wallet change (-3,000 credits)"), line);
        assertEquals(List.of(line), host.wallet.intel, "the same line on the intel page");
    }

    @Test
    void aRefundTheWalletRefusesIsReportedAndStillOwed() {
        play(false);
        host.gifts.send(4_000);
        host.wallet.feed.clear();
        host.wallet.refuseWrites = true;

        CoopGrantSettlement settled = host.endSession();

        assertEquals(0L, settled.returnedCredits());
        assertTrue(host.wallet.feed.get(0).contains("could not be put back in your wallet"),
                host.wallet.feed.toString());
        assertTrue(settled.logLine().contains("1 refund(s) failed (4000 credits still owed)"),
                settled.logLine());
        host.wallet.refuseWrites = false;
        assertTrue(host.gifts.refund("s1-host-1", 4_000, "shutdown"),
                "the ledger kept it, so a later report can still pay it back");
        assertEquals(START, host.wallet.credits);
    }

    @Test
    void grantsThisSideDidNotSendAndOfficerExperienceMoveNoMoney() {
        play(false);
        CoopGrantSettlement settlement = new CoopGrantSettlement(host.gifts, host.treasury);

        settlement.discarded("someone-else-1", 5_000, "gift", "session-end");
        settlement.discarded("s1-host-9", 40, "oxp:member-7", "session-end");
        settlement.discarded("s1-host-10", 1, "treasury:sync:10000:1", "session-end");

        assertEquals(3, settlement.total());
        assertEquals(START, host.wallet.credits);
        assertNull(settlement.feedLine("Guest"), "no money moved, so no line");
        assertTrue(settlement.logLine().contains("1 officer-XP grant(s) dropped"), settlement.logLine());
        assertTrue(settlement.logLine().contains("1 not sent by this side"), settlement.logLine());
    }
}
