package coop.campaign;

import coop.campaign.CoopSharedTreasuryTest.Grant;
import coop.campaign.CoopSharedTreasuryTest.Wallet;
import coop.campaign.CoopSharedTreasuryTest.Wire;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Archon track, shared experience: the treasury's machinery in MAX mode. Both players end at the same
 * XP, the first session catches the one behind up (never sums), and no gain is counted twice.
 */
class CoopSharedXpTest {

    static final class Pair {
        final Wallet hostXp;
        final Wallet guestXp;
        final Wire hostWire = new Wire("host");
        final Wire guestWire = new Wire("guest");
        final CoopSharedTreasury host;
        final CoopSharedTreasury guest;

        Pair(Wallet hostXp, Wallet guestXp) {
            this.hostXp = hostXp;
            this.guestXp = guestXp;
            host = xp(hostXp, hostWire);
            guest = xp(guestXp, guestWire);
        }

        Pair(long hostValue, long guestValue, boolean seeded) {
            this(new Wallet(hostValue, seeded), new Wallet(guestValue, seeded));
        }

        static CoopSharedTreasury xp(Wallet w, Wire wire) {
            return new CoopSharedTreasury(w, wire, CoopSharedTreasury.XP_PREFIX,
                    CoopSharedTreasury.FirstSession.MAX, "shared XP");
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

        void settle() {
            for (int i = 0; i < 10; i++) {
                host.tick();
                guest.tick();
                if (hostWire.queue.isEmpty() && guestWire.queue.isEmpty()) {
                    return;
                }
                deliver();
            }
            throw new AssertionError("wires never went quiet: shared XP is echoing");
        }
    }

    @Test
    void firstSessionCatchesThePlayerBehindUpAndDoesNotSum() {
        Pair pair = new Pair(50_000, 20_000, false);
        pair.settle();
        assertEquals(50_000, pair.hostXp.credits);
        assertEquals(50_000, pair.guestXp.credits);
        assertTrue(pair.hostXp.seeded);
        assertTrue(pair.guestXp.seeded);
    }

    @Test
    void theGuestAheadPullsTheHostUpToo() {
        Pair pair = new Pair(1_000, 9_000, false);
        pair.settle();
        assertEquals(9_000, pair.hostXp.credits);
        assertEquals(9_000, pair.guestXp.credits);
    }

    @Test
    void gainsOnEitherSideAreSharedOnce() {
        Pair pair = new Pair(10_000, 10_000, true);
        pair.settle();
        pair.hostXp.credits += 1_200; // host wins a battle
        pair.settle();
        pair.guestXp.credits += 300;  // guest finishes a mission
        pair.settle();
        assertEquals(11_500, pair.hostXp.credits);
        assertEquals(11_500, pair.guestXp.credits);
    }

    @Test
    void gainsMadeBeforeTheSeedLandsAreNotCountedTwice() {
        Pair pair = new Pair(1_000, 500, false);
        pair.host.tick();
        pair.guest.tick();
        pair.guestXp.credits += 5;   // the guest gains before the host's seed arrives
        pair.guest.tick();
        pair.hostXp.credits += 10;   // and so does the host
        pair.host.tick();
        pair.settle();
        assertEquals(1_015, pair.hostXp.credits);
        assertEquals(1_015, pair.guestXp.credits);
    }

    @Test
    void aSeedArrivingBeforeTheFirstFrameStillCatchesUp() {
        Pair pair = new Pair(4_000, 1_000, false);
        pair.host.tick();       // host seeds
        pair.deliver();         // guest receives the seed before its own first tick
        pair.settle();
        assertEquals(4_000, pair.hostXp.credits);
        assertEquals(4_000, pair.guestXp.credits);
    }

    @Test
    void aReloadDoesNotCatchUpAgain() {
        Pair pair = new Pair(7_000, 7_000, true);
        pair.settle();
        assertTrue(pair.hostWire.queue.isEmpty());
        assertEquals(7_000, pair.guestXp.credits);
    }

    @Test
    void anEngineThatScalesGainsDoesNotStartAnEchoLoop() {
        // If vanilla's addXP ever scales a gain, the receiver's own wallet moves by a different
        // amount than was sent. That difference must not be sent back as a new gain.
        Wallet scaled = new Wallet(0, true) {
            @Override public boolean addCredits(long delta) {
                credits += delta * 2;
                return true;
            }
        };
        Pair pair = new Pair(new Wallet(0, true), scaled);
        pair.settle();
        pair.hostXp.credits += 100;
        pair.settle(); // throws if it echoes forever
        assertEquals(200, pair.guestXp.credits);
        assertEquals(100, pair.hostXp.credits, "the receiver's scaling must not come back as a gain");
    }

    @Test
    void xpReasonsAreNotTreasuryReasonsAndViceVersa() {
        Pair pair = new Pair(0, 0, true);
        assertTrue(pair.host.owns("xp:in:5"));
        assertFalse(pair.host.owns("treasury:in:5"));
        assertFalse(CoopSharedTreasury.isTreasuryReason("xp:in:5"));
    }

    @Test
    void aDiscardedSeedIsSentAgainUnderTheSameId() {
        Pair pair = new Pair(3_000, 1_000, false);
        pair.host.tick();
        Grant seed = pair.hostWire.queue.remove(0);
        pair.host.onDiscarded(seed.ledgerId(), "test");
        pair.host.tick();
        assertEquals(seed.ledgerId(), pair.hostWire.queue.get(0).ledgerId());
        pair.settle();
        assertEquals(3_000, pair.guestXp.credits);
    }
    @Test
    void aRaiseLiftsAPlayerWhoReloadedAnOlderSave() {
        // Seeded long ago; the guest crashed and reloaded a save 3,000 XP behind. The once-per-
        // campaign seed never runs again, so only the periodic raise heals it.
        Pair pair = new Pair(80_000, 77_000, true);
        pair.settle();
        pair.hostWire.now += CoopSharedTreasury.SYNC_QUIET_MILLIS + 1;
        pair.guestWire.now += CoopSharedTreasury.SYNC_QUIET_MILLIS + 1;
        assertTrue(pair.host.sendRaise());
        assertTrue(pair.guest.sendRaise());
        pair.deliver();
        pair.settle();
        assertEquals(80_000, pair.hostXp.credits, "the one ahead is never lowered");
        assertEquals(80_000, pair.guestXp.credits);
    }

    @Test
    void aRaiseInsideTheQuietWindowWaitsForTheNextOne() {
        Pair pair = new Pair(80_000, 77_000, true);
        pair.settle();
        pair.guestXp.credits += 100;
        pair.guest.tick();                  // gain sent; the guest's quiet window starts
        pair.hostWire.now += CoopSharedTreasury.SYNC_QUIET_MILLIS + 1;
        assertTrue(pair.host.sendRaise());  // 80,000, taken before the guest's 100 arrived
        Grant raise = pair.hostWire.queue.remove(0);
        assertFalse(pair.guest.receive(raise.ledgerId(), raise.amount(), raise.reason()));
        assertTrue(pair.guest.hasSettled(raise.ledgerId()));
        assertEquals(77_100, pair.guestXp.credits);
        pair.settle();
        assertEquals(80_100, pair.hostXp.credits);
        pair.hostWire.now += CoopSharedTreasury.SYNC_QUIET_MILLIS + 1;
        pair.guestWire.now += CoopSharedTreasury.SYNC_QUIET_MILLIS + 1;
        assertTrue(pair.host.sendRaise());
        pair.deliver();
        pair.settle();
        assertEquals(80_100, pair.guestXp.credits);
        assertEquals(80_100, pair.hostXp.credits);
    }

    @Test
    void aRaiseIsNotAcceptedByASumCounter() {
        Wallet w = new Wallet(100, true);
        Wire wire = new Wire("g");
        CoopSharedTreasury t = new CoopSharedTreasury(w, wire);
        t.tick();
        assertFalse(t.receive("x-1", 1, "treasury:raise:900"));
        assertEquals(100, w.credits);
    }
}
