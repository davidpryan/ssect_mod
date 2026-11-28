package coop.campaign;

import coop.config.CoopArchonMode;
import coop.config.CoopOptionsRegistry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopGuestRelationWatcherTest {

    private static final String HEG = "hegemony";
    private static final String TT = "tritachyon";
    private static final String LC = "luddic_church";

    /** One game's NPC relations, symmetric like the engine's. */
    private static class Game implements CoopGuestRelationWatcher.Relations {
        private final List<String> factions = new ArrayList<>(List.of(HEG, TT, LC));
        private final Map<String, Float> values = new HashMap<>();

        @Override
        public List<String> npcFactionIds() {
            return factions;
        }

        @Override
        public float relationship(String a, String b) {
            return values.getOrDefault(CoopFactionRelations.pairKey(a, b), 0f);
        }

        void set(String a, String b, float value) {
            values.put(CoopFactionRelations.pairKey(a, b), value);
        }
    }

    /** The host's half, as the replicator does it: fold, clamp, answer with the result. */
    private static float hostFold(Game host, String a, String b, float delta) {
        float resulting = Math.max(-1f, Math.min(1f, host.relationship(a, b) + delta));
        host.set(a, b, resulting);
        return resulting;
    }

    // ---- Literals and policy ----------------------------------------------------------------

    @Test
    void theLiteralsArePinned() {
        assertEquals("coop.guestFactionActions", CoopGuestRelationWatcher.KEY);
        assertEquals(CoopOptionsRegistry.GUEST_FACTION_ACTIONS, CoopGuestRelationWatcher.KEY);
        assertEquals("FACTION_PAIR", CoopRepDelta.TargetType.FACTION_PAIR.name());
        assertEquals("hegemony|tritachyon", new CoopGuestRelationWatcher.Change(TT, HEG, 0.1f).targetId(),
                "the wire id is the order-independent pair key");
    }

    @Test
    void itIsAHostPolicyThatArchonModeTurnsOn() {
        CoopOptionsRegistry.Option option = CoopOptionsRegistry.require(CoopGuestRelationWatcher.KEY);
        assertEquals(CoopOptionsRegistry.Tier.POLICY, option.tier());
        assertEquals("true", option.defaultValue(), "its own switch, on by default; in force while Archon mode is on");
        assertTrue(CoopArchonMode.COVERED.contains(CoopGuestRelationWatcher.KEY));
    }

    // ---- Scanning --------------------------------------------------------------------------

    @Test
    void theFirstScanOnlyRecords() {
        Game guest = new Game();
        guest.set(HEG, TT, -0.6f);
        CoopGuestRelationWatcher watcher = new CoopGuestRelationWatcher();
        assertTrue(watcher.scan(guest, 0L).isEmpty(), "what the games disagreed on before is not news");
        assertTrue(watcher.seeded());
    }

    @Test
    void aMoveTheGuestsGameMadeIsReportedOnceAsADifference() {
        Game guest = new Game();
        guest.set(HEG, TT, -0.2f);
        CoopGuestRelationWatcher watcher = new CoopGuestRelationWatcher();
        watcher.scan(guest, 0L);
        guest.set(HEG, TT, -0.5f); // a Nexerelin agent lowered relations
        List<CoopGuestRelationWatcher.Change> changes = watcher.scan(guest, 2_000L);
        assertEquals(1, changes.size());
        assertEquals("hegemony|tritachyon", changes.get(0).targetId());
        assertEquals(-0.3f, changes.get(0).delta(), 1e-6f);
        assertTrue(watcher.scan(guest, 4_000L).isEmpty(), "reported once");
    }

    @Test
    void aValueFromTheHostIsNeverEchoed() {
        Game guest = new Game();
        CoopGuestRelationWatcher watcher = new CoopGuestRelationWatcher();
        watcher.scan(guest, 0L);
        assertNull(watcher.noteHost(HEG, LC, 0.4f, guest.relationship(HEG, LC)));
        guest.set(HEG, LC, 0.4f); // the replicator then sets it
        assertTrue(watcher.scan(guest, 2_000L).isEmpty());
    }

    @Test
    void aGuestMoveIsReportedBeforeTheHostsValueCoversIt() {
        Game guest = new Game();
        CoopGuestRelationWatcher watcher = new CoopGuestRelationWatcher();
        watcher.scan(guest, 0L);
        guest.set(HEG, TT, 0.25f); // the guest's own move, not scanned yet
        CoopGuestRelationWatcher.Change pending = watcher.noteHost(HEG, TT, -0.1f, guest.relationship(HEG, TT));
        assertEquals(0.25f, pending.delta(), 1e-6f);
        guest.set(HEG, TT, -0.1f);
        assertTrue(watcher.scan(guest, 2_000L).isEmpty(), "and not a second time by the scan");
    }

    @Test
    void aFactionThatAppearsMidSessionIsABaseline() {
        Game guest = new Game();
        CoopGuestRelationWatcher watcher = new CoopGuestRelationWatcher();
        watcher.scan(guest, 0L);
        guest.factions.add("new_faction");
        guest.set("new_faction", HEG, -0.7f);
        assertTrue(watcher.scan(guest, 2_000L).isEmpty());
    }

    @Test
    void resetStartsAFreshBaseline() {
        Game guest = new Game();
        CoopGuestRelationWatcher watcher = new CoopGuestRelationWatcher();
        watcher.scan(guest, 0L);
        watcher.reset();
        guest.set(HEG, TT, 0.9f); // moved while the policy was off
        assertTrue(watcher.scan(guest, 1L).isEmpty());
        assertFalse(watcher.shouldScan(2L));
    }

    @Test
    void aScanIsDueEveryInterval() {
        CoopGuestRelationWatcher watcher = new CoopGuestRelationWatcher();
        assertTrue(watcher.shouldScan(0L));
        watcher.scan(new Game(), 1_000L);
        assertFalse(watcher.shouldScan(1_000L + CoopGuestRelationWatcher.SCAN_INTERVAL_MILLIS - 1L));
        assertTrue(watcher.shouldScan(1_000L + CoopGuestRelationWatcher.SCAN_INTERVAL_MILLIS));
        assertTrue(watcher.shouldScan(500L), "a clock that moved backwards scans rather than stalls");
    }

    @Test
    void garbageFromTheEngineIsSkipped() {
        CoopGuestRelationWatcher watcher = new CoopGuestRelationWatcher();
        Game nan = new Game() {
            @Override
            public float relationship(String a, String b) {
                return Float.NaN;
            }
        };
        watcher.scan(nan, 0L);
        assertTrue(watcher.scan(nan, 2_000L).isEmpty());
        assertTrue(watcher.scan(null, 4_000L).isEmpty());
    }

    // ---- Host checks -----------------------------------------------------------------------

    @Test
    void thePairIdParses() {
        assertArrayEquals(new String[]{HEG, TT}, CoopGuestRelationWatcher.parsePair("hegemony|tritachyon"));
        assertNull(CoopGuestRelationWatcher.parsePair(null));
        assertNull(CoopGuestRelationWatcher.parsePair("hegemony"));
        assertNull(CoopGuestRelationWatcher.parsePair("|tritachyon"));
        assertNull(CoopGuestRelationWatcher.parsePair("hegemony|"));
        assertNull(CoopGuestRelationWatcher.parsePair("a|b|c"));
        assertNull(CoopGuestRelationWatcher.parsePair("hegemony|hegemony"));
    }

    @Test
    void theHostRefusesWhatIsNotAnNpcRelationMove() {
        assertTrue(CoopGuestRelationWatcher.acceptable(HEG, TT, true, "player", -0.3f));
        assertFalse(CoopGuestRelationWatcher.acceptable(HEG, TT, false, "player", -0.3f), "unknown faction");
        assertFalse(CoopGuestRelationWatcher.acceptable("player", TT, true, "player", -0.3f),
                "the player's own standing rides the player-reputation path");
        assertFalse(CoopGuestRelationWatcher.acceptable(HEG, HEG, true, "player", -0.3f));
        assertFalse(CoopGuestRelationWatcher.acceptable(HEG, TT, true, "player", Float.NaN));
        assertFalse(CoopGuestRelationWatcher.acceptable(HEG, TT, true, "player", 2.5f));
        assertFalse(CoopGuestRelationWatcher.acceptable(HEG, TT, true, "player", 0.00001f));
        assertFalse(CoopGuestRelationWatcher.acceptable(null, TT, true, "player", 0.3f));
    }

    // ---- Both games together -------------------------------------------------------------------

    @Test
    void bothGamesEndOnTheHostsNumberWhenBothMoveTheSamePair() {
        Game host = new Game();
        Game guest = new Game();
        host.set(HEG, TT, -0.2f);
        guest.set(HEG, TT, -0.2f);
        CoopGuestRelationWatcher watcher = new CoopGuestRelationWatcher();
        watcher.scan(guest, 0L);

        // Same moment: the host's war sim lowers it by 0.1, the guest's agent by 0.3.
        host.set(HEG, TT, -0.3f);
        guest.set(HEG, TT, -0.5f);

        // The host's FACTION_REL_DELTA reaches the guest first.
        CoopGuestRelationWatcher.Change pending = watcher.noteHost(HEG, TT, -0.3f, guest.relationship(HEG, TT));
        guest.set(HEG, TT, -0.3f);
        // The guest's move goes up, the host folds it in and answers.
        float resulting = hostFold(host, pending.factionA(), pending.factionB(), pending.delta());
        assertNull(watcher.noteHost(HEG, TT, resulting, guest.relationship(HEG, TT)));
        guest.set(HEG, TT, resulting);

        assertEquals(-0.6f, host.relationship(HEG, TT), 1e-6f, "both moves count");
        assertEquals(host.relationship(HEG, TT), guest.relationship(HEG, TT), 1e-6f);
        assertTrue(watcher.scan(guest, 2_000L).isEmpty(), "and nothing is echoed afterwards");
    }

    @Test
    void theHostClampsAndTheGuestFollows() {
        Game host = new Game();
        Game guest = new Game();
        host.set(HEG, LC, 0.9f);
        guest.set(HEG, LC, 0.9f);
        CoopGuestRelationWatcher watcher = new CoopGuestRelationWatcher();
        watcher.scan(guest, 0L);
        guest.set(HEG, LC, 1.0f);
        host.set(HEG, LC, 0.95f); // the host moved too, before the guest's move landed
        CoopGuestRelationWatcher.Change change = watcher.scan(guest, 2_000L).get(0);
        float resulting = hostFold(host, change.factionA(), change.factionB(), change.delta());
        assertEquals(1.0f, resulting, 1e-6f, "clamped at the top of the scale");
        assertNull(watcher.noteHost(HEG, LC, resulting, guest.relationship(HEG, LC)));
        guest.set(HEG, LC, resulting);
        assertTrue(watcher.scan(guest, 4_000L).isEmpty());
    }
}
