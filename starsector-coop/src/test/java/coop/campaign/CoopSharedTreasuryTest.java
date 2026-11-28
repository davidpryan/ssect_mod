package coop.campaign;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Archon track: two engines, each with its own wallet and treasury, joined by a fake wire. The
 * property under test is the one the class exists for: whatever either side spends or earns, both
 * wallets end equal, and nothing is counted twice.
 */
class CoopSharedTreasuryTest {

    /** One engine's wallet plus the persistent merge flag. */
    static class Wallet implements CoopSharedTreasury.Engine {
        long credits;
        boolean seeded;
        boolean partnerMerged;
        boolean refuseWrites;

        Wallet(long credits, boolean seeded) {
            this.credits = credits;
            this.seeded = seeded;
        }

        @Override public long credits() { return credits; }

        @Override public boolean addCredits(long delta) {
            if (refuseWrites) {
                return false;
            }
            credits += delta;
            return true;
        }

        @Override public boolean seeded() { return seeded; }

        @Override public void markSeeded() { seeded = true; }

        @Override public boolean partnerMerged() { return partnerMerged; }

        @Override public void markPartnerMerged() { partnerMerged = true; }
    }

    /** A queued grant on the fake wire. */
    record Grant(String ledgerId, int amount, String reason) { }

    /** Outbound half for one side; grants wait in {@link #queue} until {@link Pair#deliver}. */
    static final class Wire implements CoopSharedTreasury.Link {
        final String player;
        final List<Grant> queue = new ArrayList<>();
        boolean connected = true;
        boolean authority;
        long now = 1_000_000L;
        int seq;

        Wire(String player) { this.player = player; }

        @Override public boolean canSend() { return connected; }

        @Override public boolean isAuthority() { return authority; }

        @Override public long nowMillis() { return now; }

        @Override public String mintLedgerId() { return "s1-" + player + "-" + (++seq); }

        @Override public void sendGrant(String ledgerId, int amount, String reason) {
            queue.add(new Grant(ledgerId, amount, reason));
        }
    }

    static final class Pair {
        final Wallet hostWallet;
        final Wallet guestWallet;
        final Wire hostWire = new Wire("host");
        final Wire guestWire = new Wire("guest");
        final CoopSharedTreasury host;
        final CoopSharedTreasury guest;

        Pair(long hostCredits, long guestCredits, boolean seeded) {
            hostWallet = new Wallet(hostCredits, seeded);
            guestWallet = new Wallet(guestCredits, seeded);
            hostWallet.partnerMerged = seeded;
            hostWire.authority = true;
            host = new CoopSharedTreasury(hostWallet, hostWire);
            guest = new CoopSharedTreasury(guestWallet, guestWire);
        }

        void tickBoth() {
            host.tick();
            guest.tick();
        }

        void deliver() {
            List<Grant> toGuest = new ArrayList<>(hostWire.queue);
            List<Grant> toHost = new ArrayList<>(guestWire.queue);
            hostWire.queue.clear();
            guestWire.queue.clear();
            for (Grant g : toGuest) {
                guest.receive(g.ledgerId(), g.amount(), g.reason());
            }
            for (Grant g : toHost) {
                host.receive(g.ledgerId(), g.amount(), g.reason());
            }
        }

        /** Moves both clocks past the sync quiet window. */
        void passTime() {
            hostWire.now += CoopSharedTreasury.SYNC_QUIET_MILLIS + 1;
            guestWire.now += CoopSharedTreasury.SYNC_QUIET_MILLIS + 1;
        }

        /** A quiet moment, then the host's whole-balance sync, delivered and settled. */
        void hostSync() {
            settle();
            passTime();
            assertTrue(host.sendSync(), "the host was quiet and should have synced");
            deliver();
            settle();
        }

        /** Ticks and delivers until both wires are quiet. */
        void settle() {
            for (int i = 0; i < 10; i++) {
                tickBoth();
                if (hostWire.queue.isEmpty() && guestWire.queue.isEmpty()) {
                    return;
                }
                deliver();
            }
            throw new AssertionError("wires never went quiet: the treasury is echoing");
        }
    }

    @Test
    void firstSessionMergesBothBalancesOnce() {
        Pair pair = new Pair(10_000, 4_000, false);
        pair.settle();
        assertEquals(14_000, pair.hostWallet.credits);
        assertEquals(4_000, pair.guestWallet.credits, "the guest keeps its own until the host confirms");
        assertTrue(pair.hostWallet.seeded);
        assertTrue(pair.hostWallet.partnerMerged);
        assertFalse(pair.guestWallet.seeded, "seeded only by the host's word");
        pair.hostSync();
        assertEquals(14_000, pair.guestWallet.credits);
        assertTrue(pair.guestWallet.seeded);
        assertEquals(14_000, pair.hostWallet.credits);
    }

    @Test
    void aGuestSaveFromBeforeItsMergeCannotAddItsBalanceTwice() {
        Pair pair = new Pair(10_000, 4_000, false);
        pair.hostSync();
        assertEquals(14_000, pair.hostWallet.credits);
        // The guest reloads a save from before the merge: unseeded, its old 4,000 back.
        Wallet reloaded = new Wallet(4_000, false);
        Wire wire = new Wire("guest-next-session"); // a new session mints new ledger ids
        CoopSharedTreasury guest = new CoopSharedTreasury(reloaded, wire);
        guest.tick();
        Grant merge = wire.queue.remove(0);
        assertTrue(merge.reason().startsWith("treasury:merge:"));
        assertFalse(pair.host.receive(merge.ledgerId(), merge.amount(), merge.reason()));
        assertTrue(pair.host.hasSettled(merge.ledgerId()), "refused, but final: acknowledged");
        assertEquals(14_000, pair.hostWallet.credits, "the pot already had the guest's 4,000");
        pair.hostWire.now += CoopSharedTreasury.SYNC_QUIET_MILLIS + 1;
        wire.now += CoopSharedTreasury.SYNC_QUIET_MILLIS + 1;
        assertTrue(pair.host.sendSync());
        Grant sync = pair.hostWire.queue.remove(0);
        assertTrue(sync.reason().endsWith(":1"));
        assertTrue(guest.receive(sync.ledgerId(), sync.amount(), sync.reason()));
        assertEquals(14_000, reloaded.credits);
        assertTrue(reloaded.seeded);
    }

    @Test
    void anUnconfirmedGuestDoesNotTakeTheHostsMoneyIntoItsWallet() {
        // While the host has not confirmed the merge, a reload would merge the wallet again, so
        // the host's own changes must not be in it.
        Pair pair = new Pair(10_000, 4_000, false);
        pair.guestWire.connected = false; // the merge has not left yet
        pair.settle();
        assertEquals(4_000, pair.guestWallet.credits);
        pair.hostWallet.credits += 2_000;
        pair.settle();
        assertEquals(4_000, pair.guestWallet.credits);
        pair.guestWire.connected = true;
        pair.hostSync();
        assertEquals(16_000, pair.hostWallet.credits);
        assertEquals(16_000, pair.guestWallet.credits);
    }

    @Test
    void aSyncBeforeTheMergeLandsSaysNotYetAndWritesNothing() {
        Pair pair = new Pair(10_000, 4_000, false);
        pair.guestWire.connected = false;
        pair.settle();
        pair.passTime();
        assertTrue(pair.host.sendSync());
        assertTrue(pair.hostWire.queue.get(0).reason().endsWith(":0"));
        pair.deliver();
        assertEquals(4_000, pair.guestWallet.credits);
        assertFalse(pair.guestWallet.seeded);
    }

    @Test
    void aCampaignSeededBeforeTheMergeFlagRefusesAnotherMerge() {
        // Host engine with the flag left at its default: the live adapter answers "seeded" for a
        // save from before the flag; this pins the refusal path the answer drives.
        Pair pair = new Pair(14_000, 4_000, true);
        pair.guestWallet.seeded = false;
        pair.hostWallet.partnerMerged = true;
        pair.hostSync();
        assertEquals(14_000, pair.hostWallet.credits);
        assertEquals(14_000, pair.guestWallet.credits);
    }

    @Test
    void aSecondSessionDoesNotMergeAgain() {
        Pair pair = new Pair(14_000, 14_000, true);
        pair.settle();
        assertEquals(14_000, pair.hostWallet.credits);
        assertEquals(14_000, pair.guestWallet.credits);
    }

    @Test
    void earlyPartnerDeltaBeforeFirstBaselineIsNotEchoed() {
        Pair pair = new Pair(10_000, 4_000, false);
        pair.guest.tick();            // guest merges first
        pair.deliver();               // host applies +4000 before its own first tick
        pair.hostSync();
        assertEquals(14_000, pair.hostWallet.credits);
        assertEquals(14_000, pair.guestWallet.credits);
    }

    @Test
    void spendingAndEarningOnBothSidesStaysEqual() {
        Pair pair = new Pair(5_000, 5_000, true);
        pair.settle();
        pair.guestWallet.credits -= 1_200;  // guest buys supplies
        pair.hostWallet.credits += 3_000;   // host loots a battle
        pair.settle();
        assertEquals(6_800, pair.hostWallet.credits);
        assertEquals(6_800, pair.guestWallet.credits);
    }

    @Test
    void colonySplitAddsUpToTheWholeNet() {
        // Each engine banks the full 2,000 net, then the Phase 24 split deducts the 1,000 it gives up.
        Pair pair = new Pair(0, 0, true);
        pair.settle();
        pair.hostWallet.credits += 2_000;
        pair.guestWallet.credits += 2_000;
        pair.tickBoth();
        pair.hostWallet.credits -= 1_000;
        pair.guestWallet.credits -= 1_000;
        pair.settle();
        assertEquals(2_000, pair.hostWallet.credits);
        assertEquals(2_000, pair.guestWallet.credits);
    }

    @Test
    void aGiftNetsToZero() {
        Pair pair = new Pair(5_000, 5_000, true);
        pair.settle();
        pair.hostWallet.credits -= 500;   // CoopCreditTransfer debit
        pair.guestWallet.credits += 500;  // grant applied on the guest
        pair.settle();
        assertEquals(5_000, pair.hostWallet.credits);
        assertEquals(5_000, pair.guestWallet.credits);
    }

    @Test
    void changesWhileDisconnectedAreSentOnResume() {
        Pair pair = new Pair(1_000, 1_000, true);
        pair.settle();
        pair.guestWire.connected = false;
        pair.guestWallet.credits -= 300;
        pair.guest.tick();
        pair.guestWallet.credits -= 200;
        pair.guest.tick();
        assertTrue(pair.guestWire.queue.isEmpty());
        assertEquals(-500, pair.guest.pendingForTest());
        pair.guestWire.connected = true;
        pair.settle();
        assertEquals(500, pair.hostWallet.credits);
        assertEquals(500, pair.guestWallet.credits);
    }

    @Test
    void aDuplicateDeliveryPaysNothing() {
        Pair pair = new Pair(1_000, 1_000, true);
        pair.settle();
        pair.hostWallet.credits += 700;
        pair.host.tick();
        Grant grant = pair.hostWire.queue.get(0);
        assertTrue(pair.guest.receive(grant.ledgerId(), grant.amount(), grant.reason()));
        assertFalse(pair.guest.receive(grant.ledgerId(), grant.amount(), grant.reason()));
        assertEquals(1_700, pair.guestWallet.credits);
    }

    @Test
    void aDiscardedDeltaIsResentUnderTheSameIdNotRefunded() {
        Pair pair = new Pair(1_000, 1_000, true);
        pair.settle();
        pair.hostWallet.credits -= 400;
        pair.host.tick();
        Grant lost = pair.hostWire.queue.remove(0);
        pair.host.onDiscarded(lost.ledgerId(), "session-end");
        assertEquals(600, pair.hostWallet.credits, "a treasury delta is never refunded");
        assertEquals(1, pair.host.retryCountForTest());
        pair.host.tick();
        Grant again = pair.hostWire.queue.get(0);
        assertEquals(lost.ledgerId(), again.ledgerId());
        pair.settle();
        assertEquals(600, pair.guestWallet.credits);
    }

    @Test
    void aRefusedWalletWriteStaysUnappliedForRedelivery() {
        Pair pair = new Pair(1_000, 1_000, true);
        pair.settle();
        pair.hostWallet.credits += 50;
        pair.host.tick();
        Grant grant = pair.hostWire.queue.get(0);
        pair.guestWallet.refuseWrites = true;
        assertFalse(pair.guest.receive(grant.ledgerId(), grant.amount(), grant.reason()));
        pair.guestWallet.refuseWrites = false;
        assertTrue(pair.guest.receive(grant.ledgerId(), grant.amount(), grant.reason()));
        assertEquals(1_050, pair.guestWallet.credits);
    }

    @Test
    void noWalletThisFrameSendsNothing() {
        Wallet wallet = new Wallet(CoopSharedTreasury.NO_WALLET, true);
        Wire wire = new Wire("host");
        CoopSharedTreasury treasury = new CoopSharedTreasury(wallet, wire);
        treasury.tick();
        assertTrue(wire.queue.isEmpty());
    }

    @Test
    void hugeChangesAreSplitIntoChunksTheCodecAccepts() {
        Pair pair = new Pair(0, 0, true);
        pair.settle();
        pair.hostWallet.credits += 2_500_000_000L;
        pair.host.tick();
        assertEquals(3, pair.hostWire.queue.size());
        for (Grant g : pair.hostWire.queue) {
            assertTrue(g.amount() > 0 && g.amount() <= CoopSharedTreasury.MAX_CHUNK);
        }
        pair.settle();
        assertEquals(2_500_000_000L, pair.guestWallet.credits);
    }

    @Test
    void onlyTreasuryReasonsAreRoutedHere() {
        assertTrue(CoopSharedTreasury.isTreasuryReason("treasury:in:500"));
        assertTrue(CoopSharedTreasury.isTreasuryReason("treasury:out"));
        assertFalse(CoopSharedTreasury.isTreasuryReason("gift"));
        assertFalse(CoopSharedTreasury.isTreasuryReason("bounty:abc"));
        assertFalse(CoopSharedTreasury.isTreasuryReason(null));
    }

    @Test
    void reasonsFitTheCodecLimit() {
        Pair pair = new Pair(0, 0, true);
        pair.settle();
        pair.hostWallet.credits -= 999_999_999L;
        pair.host.tick();
        assertTrue(pair.hostWire.queue.get(0).reason().length() <= 64);
    }

    @Test
    void debtIsARealBalanceAndIsMirrored() {
        Pair pair = new Pair(100, 100, true);
        pair.settle();
        pair.guestWallet.credits -= 600; // vanilla lets upkeep push the wallet into debt
        pair.settle();
        assertEquals(-500, pair.hostWallet.credits);
        assertEquals(-500, pair.guestWallet.credits);
    }

    @Test
    void resetStartsFromTheCurrentBalanceWithoutSendingIt() {
        Pair pair = new Pair(1_000, 1_000, true);
        pair.settle();
        pair.host.reset();
        pair.hostWallet.credits += 900; // happened while the policy was off
        pair.settle();
        assertEquals(1_900, pair.hostWallet.credits);
        assertEquals(1_000, pair.guestWallet.credits, "changes made while off are not shared");
    }
}
