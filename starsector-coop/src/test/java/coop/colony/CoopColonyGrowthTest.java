package coop.colony;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopColonyGrowthTest {

    /** One game: its colonies' bonuses and sizes, and what it sent. */
    private static final class Game implements CoopColonyGrowth.Engine, CoopColonyGrowth.Link {
        final boolean host;
        final List<CoopColonyGrowth.Bonus> bonuses = new ArrayList<>();
        final Map<String, CoopColonyGrowth.Size> sizes = new LinkedHashMap<>();
        final List<String> outbox = new ArrayList<>();
        final List<CoopColonyGrowth.Size> applied = new ArrayList<>();
        boolean canSend = true;

        Game(boolean host) {
            this.host = host;
        }

        @Override public List<CoopColonyGrowth.Bonus> bonuses() { return new ArrayList<>(bonuses); }

        @Override public boolean addBonus(CoopColonyGrowth.Bonus bonus) {
            // The receiver's own copy starts on its own clock, a little later than the sender's.
            bonuses.add(new CoopColonyGrowth.Bonus(bonus.marketId(), bonus.pointsPerMonth(), bonus.durDays(),
                    bonus.startTime() + 7, bonus.desc()));
            return true;
        }

        @Override public Map<String, CoopColonyGrowth.Size> sizes() { return new LinkedHashMap<>(sizes); }

        @Override public boolean applySize(CoopColonyGrowth.Size size) {
            applied.add(size);
            sizes.put(size.marketId(), size);
            return true;
        }

        @Override public boolean canSend() { return canSend; }
        @Override public boolean isHost() { return host; }
        @Override public void send(String encoded) { outbox.add(encoded); }
    }

    private static CoopColonyGrowth.Bonus rescue(String market) {
        return new CoopColonyGrowth.Bonus(market, 3f, 90f, 123456789L, "Rescued abandoned miners");
    }

    @Test
    void aGuestRescueBonusReachesTheHostOnceAndIsNotSentBack() {
        Game hostGame = new Game(true);
        Game guestGame = new Game(false);
        CoopColonyGrowth host = new CoopColonyGrowth(hostGame, hostGame);
        CoopColonyGrowth guest = new CoopColonyGrowth(guestGame, guestGame);

        guestGame.bonuses.add(rescue("market_jangala2"));
        guest.tick();
        assertEquals(1, guestGame.outbox.size());

        host.receive(guestGame.outbox.get(0));
        assertEquals(1, hostGame.bonuses.size());
        assertEquals(123456789L + 7, hostGame.bonuses.get(0).startTime());
        assertEquals("Rescued abandoned miners", hostGame.bonuses.get(0).desc());

        // The host's own copy reads back as the same bonus: nothing goes back to the guest.
        host.tick();
        assertTrue(hostGame.outbox.stream().noneMatch(m -> m.contains("Rescued")), hostGame.outbox.toString());
        // And a repeat delivery adds nothing.
        host.receive(guestGame.outbox.get(0));
        assertEquals(1, hostGame.bonuses.size());
        // Nor does the guest send it again.
        guest.tick();
        assertEquals(1, guestGame.outbox.size());
    }

    @Test
    void aHostBonusReachesTheGuestToo() {
        Game hostGame = new Game(true);
        Game guestGame = new Game(false);
        CoopColonyGrowth host = new CoopColonyGrowth(hostGame, hostGame);
        CoopColonyGrowth guest = new CoopColonyGrowth(guestGame, guestGame);

        hostGame.bonuses.add(rescue("market_a"));
        host.tick();
        guest.receive(hostGame.outbox.get(0));
        assertEquals(1, guestGame.bonuses.size());
        guest.tick();
        assertTrue(guestGame.outbox.isEmpty());
    }

    @Test
    void aBonusBothGamesAlreadyHoldIsNotAddedTwice() {
        Game hostGame = new Game(true);
        Game guestGame = new Game(false);
        CoopColonyGrowth host = new CoopColonyGrowth(hostGame, hostGame);
        CoopColonyGrowth guest = new CoopColonyGrowth(guestGame, guestGame);
        hostGame.bonuses.add(rescue("market_a"));
        guestGame.bonuses.add(rescue("market_a"));

        host.tick();
        guest.tick();
        guest.receive(hostGame.outbox.get(0));
        host.receive(guestGame.outbox.get(0));

        assertEquals(1, hostGame.bonuses.size());
        assertEquals(1, guestGame.bonuses.size());
    }

    @Test
    void theHostSendsEveryColonyFirstThenOnlyChangesAndTheGuestFollows() {
        Game hostGame = new Game(true);
        Game guestGame = new Game(false);
        CoopColonyGrowth host = new CoopColonyGrowth(hostGame, hostGame);
        CoopColonyGrowth guest = new CoopColonyGrowth(guestGame, guestGame);
        hostGame.sizes.put("market_a", new CoopColonyGrowth.Size("market_a", 4, 1234.5f));
        hostGame.sizes.put("market_b", new CoopColonyGrowth.Size("market_b", 3, 100f));
        guestGame.sizes.put("market_a", new CoopColonyGrowth.Size("market_a", 5, 9999f));

        host.tick();
        assertEquals(1, hostGame.outbox.size());
        guest.receive(hostGame.outbox.get(0));
        assertEquals(4, guestGame.sizes.get("market_a").size());
        assertEquals(1234.5f, guestGame.sizes.get("market_a").weight(), 0.0001f);
        assertEquals(2, guestGame.applied.size());

        host.tick();
        assertEquals(1, hostGame.outbox.size(), "nothing changed, nothing sent");

        hostGame.sizes.put("market_b", new CoopColonyGrowth.Size("market_b", 4, 101f));
        host.tick();
        assertEquals(2, hostGame.outbox.size());
        assertTrue(hostGame.outbox.get(1).contains("market_b"));
        assertTrue(!hostGame.outbox.get(1).contains("market_a"));

        host.rearm();
        host.tick();
        assertEquals(3, hostGame.outbox.size());
        assertTrue(hostGame.outbox.get(2).contains("market_a") && hostGame.outbox.get(2).contains("market_b"));
    }

    @Test
    void theGuestNeverSendsSizesAndTheHostIgnoresThem() {
        Game hostGame = new Game(true);
        Game guestGame = new Game(false);
        CoopColonyGrowth host = new CoopColonyGrowth(hostGame, hostGame);
        CoopColonyGrowth guest = new CoopColonyGrowth(guestGame, guestGame);
        guestGame.sizes.put("market_a", new CoopColonyGrowth.Size("market_a", 6, 1f));
        guest.tick();
        assertTrue(guestGame.outbox.isEmpty());

        host.receive(new CoopColonyGrowth.Size("market_a", 6, 1f).encode());
        assertTrue(hostGame.applied.isEmpty());
    }

    @Test
    void nothingIsSentWhileTheLinkIsDownAndItIsSentOnceItIsUp() {
        Game guestGame = new Game(false);
        CoopColonyGrowth guest = new CoopColonyGrowth(guestGame, guestGame);
        guestGame.bonuses.add(rescue("market_a"));
        guestGame.canSend = false;
        guest.tick();
        assertTrue(guestGame.outbox.isEmpty());
        guestGame.canSend = true;
        guest.tick();
        assertEquals(1, guestGame.outbox.size());
    }

    @Test
    void malformedLinesAreSkippedAndTheRestApplied() {
        Game guestGame = new Game(false);
        CoopColonyGrowth guest = new CoopColonyGrowth(guestGame, guestGame);
        String report = "S|market_a|zero|1\nS|market_b|99|1\nX|what\n"
                + new CoopColonyGrowth.Size("market_c", 5, 42f).encode() + "\n"
                + rescue("market_c|odd\nname").encode();
        guest.receive(report);
        assertEquals(1, guestGame.applied.size());
        assertEquals("market_c", guestGame.applied.get(0).marketId());
        assertEquals(1, guestGame.bonuses.size());
        assertEquals("market_c|odd\nname", guestGame.bonuses.get(0).marketId());
    }

    @Test
    void theCodecRoundTripsFractionsAndEscapes() {
        CoopColonyGrowth.Bonus bonus = new CoopColonyGrowth.Bonus("m|1", -2.5f, 90f, -5L, "a|b \\ c");
        Game game = new Game(true);
        CoopColonyGrowth growth = new CoopColonyGrowth(game, game);
        growth.receive(bonus.encode());
        CoopColonyGrowth.Bonus back = game.bonuses.get(0);
        assertEquals(bonus.key(), back.key());
        assertEquals(-5L + 7, back.startTime());
    }
}
