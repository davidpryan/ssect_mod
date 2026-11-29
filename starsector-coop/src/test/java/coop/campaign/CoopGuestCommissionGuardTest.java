package coop.campaign;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The guest backstop that ends a commission the guest's own engine started. The case it exists
 * for is a Nexerelin faction start: {@code NexUtilsFaction.grantCommission} runs during sector
 * setup on both computers, so without this the guest would pay a second salary into the shared
 * wallet and settle its own commission bounties next to the host's.
 */
class CoopGuestCommissionGuardTest {

    private static final long T0 = 5_000_000L;

    @Test
    void theHostIsNeverTouched() {
        FakeEngine engine = new FakeEngine();
        engine.live.add(engine.commission("hegemony"));
        CoopGuestCommissionGuard guard = new CoopGuestCommissionGuard(engine);

        assertEquals(0, guard.tick(false, "", T0));
        assertEquals(List.of(), engine.retired);
        assertEquals(0, engine.restoreCalls);
    }

    @Test
    void aGuestCommissionIsRetiredAndTheHostValuePutBack() {
        FakeEngine engine = new FakeEngine();
        Object own = engine.commission("hegemony");
        engine.live.add(own);
        CoopGuestCommissionGuard guard = new CoopGuestCommissionGuard(engine);

        assertEquals(1, guard.tick(true, "tritachyon", T0));

        assertEquals(List.of(own), engine.retired);
        assertEquals("tritachyon", engine.restored);
        assertEquals(1, engine.notices.size());
        assertTrue(engine.notices.get(0).contains("Hegemony"));
        assertTrue(engine.notices.get(0).contains("share the host's commission"));
    }

    @Test
    void withNothingFromTheHostYetTheKeyIsCleared() {
        // The host's once-per-session baseline sets it when it lands; until then the guest's own
        // faction must not linger as $fcm_faction (military submarket, Nexerelin's player faction).
        FakeEngine engine = new FakeEngine();
        engine.live.add(engine.commission("hegemony"));
        CoopGuestCommissionGuard guard = new CoopGuestCommissionGuard(engine);

        guard.tick(true, null, T0);

        assertEquals("", engine.restored);
        assertFalse(engine.notices.get(0).contains("share the host's commission"));
    }

    @Test
    void noCommissionMeansNoWrites() {
        FakeEngine engine = new FakeEngine();
        CoopGuestCommissionGuard guard = new CoopGuestCommissionGuard(engine);

        assertEquals(0, guard.tick(true, "hegemony", T0));
        assertEquals(0, engine.restoreCalls, "the mirror owns the key while nothing is wrong");
        assertEquals(List.of(), engine.notices);
    }

    @Test
    void thePollIsThrottled() {
        FakeEngine engine = new FakeEngine();
        CoopGuestCommissionGuard guard = new CoopGuestCommissionGuard(engine);

        guard.tick(true, "", T0);
        engine.live.add(engine.commission("hegemony"));
        assertEquals(0, guard.tick(true, "", T0 + 100));
        assertEquals(1, guard.tick(true, "",
                T0 + CoopGuestCommissionGuard.POLL_INTERVAL_MILLIS));
    }

    @Test
    void aCommissionThatSurvivesIsRetiredAgainButNotRetold() {
        // retire() cannot fail loudly (each engine step is caught), so a commission that is still
        // listed next poll is taken down again; the player hears about it once.
        FakeEngine engine = new FakeEngine();
        Object own = engine.commission("hegemony");
        engine.live.add(own);
        engine.keepAfterRetire = true;
        CoopGuestCommissionGuard guard = new CoopGuestCommissionGuard(engine);

        guard.tick(true, "", T0);
        guard.tick(true, "", T0 + CoopGuestCommissionGuard.POLL_INTERVAL_MILLIS);

        assertEquals(List.of(own, own), engine.retired);
        assertEquals(1, engine.notices.size());
    }

    @Test
    void resetForgetsWhatWasAlreadyTold() {
        FakeEngine engine = new FakeEngine();
        Object own = engine.commission("hegemony");
        engine.live.add(own);
        engine.keepAfterRetire = true;
        CoopGuestCommissionGuard guard = new CoopGuestCommissionGuard(engine);

        guard.tick(true, "", T0);
        guard.reset();
        guard.tick(true, "", T0 + 1);

        assertEquals(2, engine.notices.size());
    }

    @Test
    void noticeTextNamesTheFactionAndStaysShort() {
        String text = CoopGuestCommissionGuard.noticeText("Persean League", "");
        assertTrue(text.contains("Persean League"));
        assertTrue(text.length() < 120, text);
        assertTrue(CoopGuestCommissionGuard.noticeText(null, "x").contains("faction"));
    }

    private static final class FakeEngine implements CoopGuestCommissionGuard.Engine {
        final List<Object> live = new ArrayList<>();
        final Map<Object, String> factions = new HashMap<>();
        final List<Object> retired = new ArrayList<>();
        final List<String> notices = new ArrayList<>();
        String restored;
        int restoreCalls;
        boolean keepAfterRetire;

        Object commission(String factionId) {
            Object token = new Object();
            factions.put(token, factionId);
            return token;
        }

        @Override
        public List<Object> liveCommissions() {
            return new ArrayList<>(live);
        }

        @Override
        public String factionIdOf(Object commission) {
            return factions.get(commission);
        }

        @Override
        public String factionNameOf(String factionId) {
            return factionId == null ? null
                    : Character.toUpperCase(factionId.charAt(0)) + factionId.substring(1);
        }

        @Override
        public void retire(Object commission) {
            retired.add(commission);
            if (!keepAfterRetire) {
                live.remove(commission);
            }
        }

        @Override
        public void restoreHostCommission(String hostFactionId) {
            restored = hostFactionId;
            restoreCalls++;
        }

        @Override
        public void notice(String text) {
            notices.add(text);
        }
    }
}
