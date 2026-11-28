package coop.compat.nex;

import coop.campaign.CoopWorldDelta;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Host and guest wired through a fake link, each with its own ledger, the way
 * {@code CoopCampaignReplicator.handleWorldDelta} orders things: direction check, the host's
 * ownership rule, ledger, apply, host rebroadcast.
 */
class CoopMarketOwnershipSyncTest {

    // ---- fakes ---------------------------------------------------------------------------------

    static final class Market {
        String faction;
        int size;
        boolean playerOwned;

        Market(String faction, int size) {
            this.faction = faction;
            this.size = size;
            this.playerOwned = "player".equals(faction);
        }
    }

    static final class FakeEngine implements CoopMarketOwnershipSync.Engine {
        final Map<String, Market> markets = new LinkedHashMap<>();
        String commission;
        final List<String> transfers = new ArrayList<>();
        final List<String> created = new ArrayList<>();
        long clock;

        @Override
        public Map<String, CoopMarketStateWatcher.MarketState> markets() {
            Map<String, CoopMarketStateWatcher.MarketState> out = new LinkedHashMap<>();
            markets.forEach((id, m) -> out.put(id, new CoopMarketStateWatcher.MarketState(m.faction, m.size,
                    m.playerOwned)));
            return out;
        }

        @Override
        public String playerFactionId() {
            return "player";
        }

        @Override
        public String commissionFactionId() {
            return commission;
        }

        @Override
        public boolean transferOwner(String marketId, String factionId, boolean playerCapture) {
            Market m = markets.get(marketId);
            if (m == null || factionId.equals(m.faction)) {
                return false;
            }
            m.faction = factionId;
            m.playerOwned = "player".equals(factionId);
            transfers.add(marketId + "->" + factionId + (playerCapture ? " (capture)" : ""));
            return true;
        }

        @Override
        public boolean setSize(String marketId, int size) {
            Market m = markets.get(marketId);
            if (m == null || m.size == size) {
                return false;
            }
            m.size = size;
            return true;
        }

        @Override
        public String captureCreated(String marketId, String eventId) {
            Market m = markets.get(marketId);
            return m == null ? null : eventId + "|" + marketId + "|" + m.faction + "|" + m.size;
        }

        @Override
        public boolean applyCreated(String encodedEvent) {
            String[] parts = encodedEvent.split("\\|");
            created.add(parts[1]);
            markets.put(parts[1], new Market(parts[2], Integer.parseInt(parts[3])));
            return true;
        }

        @Override
        public long timestamp() {
            return ++clock;
        }
    }

    static final class Side {
        final boolean host;
        final FakeEngine engine = new FakeEngine();
        final CoopWorldDelta.Ledger ledger = new CoopWorldDelta.Ledger();
        final List<CoopWorldDelta> outbox = new ArrayList<>();
        final CoopMarketOwnershipSync sync;
        boolean linkUp = true;
        int refusedHostOnly;
        int sent;

        Side(boolean host) {
            this.host = host;
            this.sync = new CoopMarketOwnershipSync(engine, new CoopMarketOwnershipSync.Wire() {
                @Override
                public boolean emit(CoopWorldDelta.Kind kind, String marketId, String payload) {
                    CoopWorldDelta delta = delta(kind, marketId, payload);
                    if (!ledger.apply(delta)) {
                        return false;
                    }
                    send(delta);
                    return true;
                }

                @Override
                public void emitBaseline(CoopWorldDelta.Kind kind, String marketId, String payload) {
                    CoopWorldDelta delta = delta(kind, marketId, payload);
                    ledger.apply(delta);
                    send(delta);
                }
            });
        }

        CoopWorldDelta delta(CoopWorldDelta.Kind kind, String marketId, String payload) {
            return new CoopWorldDelta(marketId, kind, false, payload, host ? "host" : "guest");
        }

        void send(CoopWorldDelta delta) {
            if (linkUp) {
                outbox.add(delta);
                sent++;
            }
        }

        void receive(CoopWorldDelta delta) {
            if (host && delta.kind().hostOnly()) {
                refusedHostOnly++;
                return;
            }
            if (host && delta.kind() == CoopWorldDelta.Kind.MARKET_OWNER
                    && !sync.admitGuestOwner(delta.entityId(), delta.newStateJson())) {
                return;
            }
            if (ledger.apply(delta)) {
                sync.apply(delta, host);
            }
            if (host) {
                send(delta);
            }
        }

        void add(String id, String faction, int size) {
            engine.markets.put(id, new Market(faction, size));
        }

        Market market(String id) {
            return engine.markets.get(id);
        }
    }

    private final Side host = new Side(true);
    private final Side guest = new Side(false);

    private void both(String id, String faction, int size) {
        host.add(id, faction, size);
        guest.add(id, faction, size);
    }

    /** Delivers everything in flight, both ways, until the link is quiet. */
    private void pump() {
        for (int round = 0; round < 20; round++) {
            if (host.outbox.isEmpty() && guest.outbox.isEmpty()) {
                return;
            }
            List<CoopWorldDelta> toGuest = new ArrayList<>(host.outbox);
            List<CoopWorldDelta> toHost = new ArrayList<>(guest.outbox);
            host.outbox.clear();
            guest.outbox.clear();
            toGuest.forEach(guest::receive);
            toHost.forEach(host::receive);
        }
        throw new AssertionError("the link never went quiet: an echo loop");
    }

    private void pollBoth() {
        host.sync.poll(true);
        guest.sync.poll(false);
        pump();
    }

    private void seed() {
        pollBoth();
        assertEquals(0, host.sent + guest.sent, "seeding sends nothing");
    }

    // ---- host to guest -------------------------------------------------------------------------

    @Test
    void anOwnerChangeOnTheHostReachesTheGuestAndDoesNotEcho() {
        both("market_a", "hegemony", 6);
        seed();
        host.market("market_a").faction = "persean";
        pollBoth();
        assertEquals("persean", guest.market("market_a").faction);
        int sentAfter = host.sent + guest.sent;
        pollBoth();
        assertEquals(sentAfter, host.sent + guest.sent, "the guest's next poll must not report it back");
    }

    @Test
    void aSizeChangeOnTheHostReachesTheGuest() {
        both("market_a", "hegemony", 6);
        seed();
        host.market("market_a").size = 7;
        pollBoth();
        assertEquals(7, guest.market("market_a").size);
    }

    @Test
    void aWarThatSwingsBackIsAppliedEachTime() {
        both("market_a", "hegemony", 6);
        seed();
        for (String owner : List.of("persean", "hegemony", "persean")) {
            host.market("market_a").faction = owner;
            pollBoth();
            assertEquals(owner, guest.market("market_a").faction);
        }
    }

    @Test
    void aNewNpcColonyIsBuiltOnTheGuest() {
        both("market_a", "hegemony", 6);
        seed();
        host.add("market_new", "tritachyon", 3);
        pollBoth();
        assertEquals(List.of("market_new"), guest.engine.created);
        assertEquals("tritachyon", guest.market("market_new").faction);
    }

    @Test
    void aNewPlayerColonyIsLeftToColonyFounded() {
        both("market_a", "hegemony", 6);
        seed();
        host.add("market_mine", "player", 3);
        pollBoth();
        assertTrue(guest.engine.created.isEmpty());
        assertNull(guest.market("market_mine"));
    }

    // ---- guest to host -------------------------------------------------------------------------

    @Test
    void aGuestCaptureForThePlayerIsKeptAndTheHostSizeWins() {
        both("market_a", "hegemony", 6);
        seed();
        // The guest's own invasion: Nexerelin hands it over and shrinks it on the guest only.
        guest.market("market_a").faction = "player";
        guest.market("market_a").size = 5;
        guest.market("market_a").playerOwned = true;
        pollBoth();
        assertEquals("player", host.market("market_a").faction);
        assertEquals(List.of("market_a->player (capture)"), host.engine.transfers);
        assertEquals(6, guest.market("market_a").size, "the host follows a capture with its own size");
        assertEquals(0, host.sync.refusedCount());
    }

    @Test
    void aGuestCaptureForTheCommissionIsKept() {
        both("market_a", "persean", 5);
        seed();
        host.engine.commission = "hegemony";
        guest.market("market_a").faction = "hegemony";
        pollBoth();
        assertEquals("hegemony", host.market("market_a").faction);
    }

    @Test
    void aGuestFlipNoPlayerMadeIsUndone() {
        both("market_a", "hegemony", 6);
        seed();
        // A guest-local rebellion or leaked sim gives the market away.
        guest.market("market_a").faction = "luddic_path";
        pollBoth();
        assertEquals("hegemony", host.market("market_a").faction);
        assertEquals("hegemony", guest.market("market_a").faction);
        assertEquals(1, host.sync.refusedCount());
        int sentAfter = host.sent + guest.sent;
        pollBoth();
        assertEquals(sentAfter, host.sent + guest.sent, "once corrected, quiet");
    }

    @Test
    void aGuestSizeChangeIsNeverSentAndAForgedOneIsRefused() {
        both("market_a", "hegemony", 6);
        seed();
        guest.market("market_a").size = 3;
        pollBoth();
        assertEquals(0, guest.sent);
        host.receive(new CoopWorldDelta("market_a", CoopWorldDelta.Kind.MARKET_SIZE, false, "3", "guest"));
        assertEquals(1, host.refusedHostOnly);
        assertEquals(6, host.market("market_a").size);
    }

    @Test
    void aGuestReportForAMarketTheHostLacksIsDropped() {
        assertFalse(host.sync.admitGuestOwner("market_nowhere", "player"));
        assertEquals(0, host.sent);
    }

    // ---- resume --------------------------------------------------------------------------------

    @Test
    void changesMadeWhileTheLinkWasDownAreHealedOnResume() {
        both("market_a", "hegemony", 6);
        both("market_b", "pirates", 4);
        seed();
        host.linkUp = false;
        host.market("market_a").faction = "persean";
        host.market("market_b").size = 5;
        pollBoth();
        assertEquals("hegemony", guest.market("market_a").faction, "lost in the grace");
        host.linkUp = true;
        host.sync.rearm(true);
        pump();
        assertEquals("persean", guest.market("market_a").faction);
        assertEquals(5, guest.market("market_b").size);
    }

    @Test
    void theGuestHasNoBaselineToResend() {
        both("market_a", "hegemony", 6);
        guest.sync.rearm(false);
        assertEquals(0, guest.sent);
    }

    // ---- rules ---------------------------------------------------------------------------------

    @Test
    void theOwnershipRule() {
        assertEquals(CoopMarketOwnershipSync.Verdict.ACCEPT,
                CoopMarketOwnershipSync.judgeGuestOwner("player", "hegemony", "player", null));
        assertEquals(CoopMarketOwnershipSync.Verdict.ACCEPT,
                CoopMarketOwnershipSync.judgeGuestOwner("hegemony", "persean", "player", "hegemony"));
        assertEquals(CoopMarketOwnershipSync.Verdict.ALREADY,
                CoopMarketOwnershipSync.judgeGuestOwner("hegemony", "hegemony", "player", null));
        assertEquals(CoopMarketOwnershipSync.Verdict.REFUSE,
                CoopMarketOwnershipSync.judgeGuestOwner("pirates", "hegemony", "player", ""));
        assertEquals(CoopMarketOwnershipSync.Verdict.REFUSE,
                CoopMarketOwnershipSync.judgeGuestOwner("", "hegemony", "player", null));
    }

    @Test
    void sizesOutsideOneToTwentyAreRejected() {
        assertEquals(6, CoopMarketOwnershipSync.parseSize(" 6 "));
        assertEquals(-1, CoopMarketOwnershipSync.parseSize("0"));
        assertEquals(-1, CoopMarketOwnershipSync.parseSize("21"));
        assertEquals(-1, CoopMarketOwnershipSync.parseSize("big"));
        assertEquals(-1, CoopMarketOwnershipSync.parseSize(null));
    }

    @Test
    void clearReseedsSoASessionStartSendsNothing() {
        both("market_a", "hegemony", 6);
        seed();
        host.sync.clear();
        host.market("market_a").faction = "persean";
        host.sync.poll(true);
        assertEquals(0, host.sent);
        assertNotNull(host.market("market_a"));
    }
}
