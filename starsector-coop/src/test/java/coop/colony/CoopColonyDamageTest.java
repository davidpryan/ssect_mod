package coop.colony;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopColonyDamageTest {

    private static final class Game implements CoopColonyDamage.Engine, CoopColonyDamage.Link {
        final boolean host;
        final Map<String, CoopColonyDamage.Damage> colonies = new LinkedHashMap<>();
        final List<String> outbox = new ArrayList<>();
        final List<CoopColonyDamage.Damage> applied = new ArrayList<>();
        float days;

        Game(boolean host) {
            this.host = host;
        }

        @Override public Map<String, CoopColonyDamage.Damage> damage() { return new LinkedHashMap<>(colonies); }

        @Override public boolean apply(CoopColonyDamage.Damage damage) {
            applied.add(damage);
            colonies.put(damage.marketId(), damage);
            return true;
        }

        @Override public float nowDays() { return days; }
        @Override public boolean canSend() { return true; }
        @Override public boolean isHost() { return host; }
        @Override public void send(String encoded) { outbox.add(encoded); }
    }

    private static CoopColonyDamage.Damage damage(String market, int unrest, Object... industryDays) {
        Map<String, Float> disrupted = new LinkedHashMap<>();
        for (int i = 0; i < industryDays.length; i += 2) {
            disrupted.put((String) industryDays[i], ((Number) industryDays[i + 1]).floatValue());
        }
        return new CoopColonyDamage.Damage(market, unrest, disrupted);
    }

    @Test
    void anNpcRaidOnTheHostReachesTheGuestCopy() {
        Game hostGame = new Game(true);
        Game guestGame = new Game(false);
        CoopColonyDamage host = new CoopColonyDamage(hostGame, hostGame);
        CoopColonyDamage guest = new CoopColonyDamage(guestGame, guestGame);
        hostGame.colonies.put("market_a", damage("market_a", 0));
        host.tick();
        assertEquals(1, hostGame.outbox.size(), "baseline");

        hostGame.days = 10f;
        hostGame.colonies.put("market_a", damage("market_a", 3, "heavyindustry", 45f, "spaceport", 30f));
        host.tick();
        assertEquals(2, hostGame.outbox.size());
        guest.receive(hostGame.outbox.get(1));

        CoopColonyDamage.Damage got = guestGame.colonies.get("market_a");
        assertEquals(3, got.unrest());
        assertEquals(45f, got.disrupted().get("heavyindustry"), 0.001f);
        assertEquals(30f, got.disrupted().get("spaceport"), 0.001f);
    }

    @Test
    void aCountdownAloneIsNotAChangeButANewOrRepairedDisruptionIs() {
        Game hostGame = new Game(true);
        CoopColonyDamage host = new CoopColonyDamage(hostGame, hostGame);
        hostGame.colonies.put("market_a", damage("market_a", 2, "mining", 30f));
        host.tick();

        hostGame.days = 5f;
        hostGame.colonies.put("market_a", damage("market_a", 2, "mining", 25f));
        host.tick();
        assertEquals(1, hostGame.outbox.size(), "countdown only");

        hostGame.days = 6f;
        hostGame.colonies.put("market_a", damage("market_a", 2, "mining", 40f));
        host.tick();
        assertEquals(2, hostGame.outbox.size(), "a second raid made it longer");

        hostGame.days = 7f;
        hostGame.colonies.put("market_a", damage("market_a", 2));
        host.tick();
        assertEquals(3, hostGame.outbox.size(), "ended long before its countdown");

        hostGame.days = 8f;
        hostGame.colonies.put("market_a", damage("market_a", 1));
        host.tick();
        assertEquals(4, hostGame.outbox.size(), "unrest decayed");
    }

    @Test
    void aDisruptionRunningOutOnTimeIsNotSentAgain() {
        Game hostGame = new Game(true);
        CoopColonyDamage host = new CoopColonyDamage(hostGame, hostGame);
        hostGame.colonies.put("market_a", damage("market_a", 0, "mining", 3f));
        host.tick();
        hostGame.days = 3.2f;
        hostGame.colonies.put("market_a", damage("market_a", 0));
        host.tick();
        assertEquals(1, hostGame.outbox.size());
    }

    @Test
    void anEndedDisruptionIsClearedOnTheGuestBecauseTheRecordIsWhole() {
        Game guestGame = new Game(false);
        CoopColonyDamage guest = new CoopColonyDamage(guestGame, guestGame);
        guestGame.colonies.put("market_a", damage("market_a", 4, "mining", 20f));
        guest.receive(String.join("\n", damage("market_a", 0).encode()));
        assertEquals(0, guestGame.colonies.get("market_a").unrest());
        assertTrue(guestGame.colonies.get("market_a").disrupted().isEmpty());
    }

    @Test
    void theGuestNeverSendsAndTheHostIgnoresGuestRecords() {
        Game guestGame = new Game(false);
        CoopColonyDamage guest = new CoopColonyDamage(guestGame, guestGame);
        guestGame.colonies.put("market_a", damage("market_a", 5, "mining", 9f));
        guest.tick();
        assertTrue(guestGame.outbox.isEmpty());

        Game hostGame = new Game(true);
        CoopColonyDamage host = new CoopColonyDamage(hostGame, hostGame);
        host.receive(String.join("\n", damage("market_a", 5).encode()));
        assertTrue(hostGame.applied.isEmpty());
    }

    @Test
    void rearmSendsEveryColonyAgain() {
        Game hostGame = new Game(true);
        CoopColonyDamage host = new CoopColonyDamage(hostGame, hostGame);
        hostGame.colonies.put("market_a", damage("market_a", 0));
        hostGame.colonies.put("market_b", damage("market_b", 1, "farming", 12.5f));
        host.tick();
        host.tick();
        assertEquals(1, hostGame.outbox.size());
        host.rearm();
        host.tick();
        assertEquals(2, hostGame.outbox.size());
        assertTrue(hostGame.outbox.get(1).contains("market_a") && hostGame.outbox.get(1).contains("farming"));
    }

    @Test
    void malformedLinesAreSkippedAndOrphanDisruptionsDropped() {
        Game guestGame = new Game(false);
        CoopColonyDamage guest = new CoopColonyDamage(guestGame, guestGame);
        guest.receive("C|market_a|x\nD|market_b|mining|5\nD|market_c|mining|-1\nC|market_c|2\nQ|z\n"
                + "D|market_c|odd\\|id|7.5");
        assertEquals(1, guestGame.applied.size());
        CoopColonyDamage.Damage got = guestGame.applied.get(0);
        assertEquals("market_c", got.marketId());
        assertEquals(2, got.unrest());
        assertEquals(7.5f, got.disrupted().get("odd|id"), 0.001f);
        assertEquals(1, got.disrupted().size());
    }
}
