package coop.campaign;

import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The periodic state check's pure half: the codec, the hashes and the guest's streak rules. */
class CoopStateDigestTest {

    private static Map<CoopStateDigest.Domain, String> digest(Object... pairs) {
        Map<CoopStateDigest.Domain, String> out = new EnumMap<>(CoopStateDigest.Domain.class);
        for (int i = 0; i < pairs.length; i += 2) {
            out.put((CoopStateDigest.Domain) pairs[i], (String) pairs[i + 1]);
        }
        return out;
    }

    // ---- codec -----------------------------------------------------------------------------------

    @Test
    void aDigestRoundTripsInDomainOrder() {
        Map<CoopStateDigest.Domain, String> in = digest(
                CoopStateDigest.Domain.MARKETS, "m1",
                CoopStateDigest.Domain.RELATIONS, "r1",
                CoopStateDigest.Domain.TREASURY, "12345");
        String wire = CoopStateDigest.encode(in);
        assertEquals("rel=r1;cr=12345;mkt=m1", wire);
        assertEquals(in, CoopStateDigest.decode(wire));
    }

    @Test
    void anUnknownCodeFromANewerPartnerIsSkipped() {
        Map<CoopStateDigest.Domain, String> out = CoopStateDigest.decode("rel=r1;zzz=9;broken;=x;rep=");
        assertEquals(digest(CoopStateDigest.Domain.RELATIONS, "r1"), out);
        assertTrue(CoopStateDigest.decode(null).isEmpty());
        assertTrue(CoopStateDigest.decode(" ").isEmpty());
    }

    @Test
    void aValueCannotBreakTheFraming() {
        String wire = CoopStateDigest.encode(digest(CoopStateDigest.Domain.XP, "a;b=c"));
        assertEquals("xp=a_b_c", wire);
    }

    @Test
    void wireCodesAreFixed() {
        // A rename would make two builds of the mod disagree on every digest forever.
        assertEquals("rel", CoopStateDigest.Domain.RELATIONS.code());
        assertEquals("rep", CoopStateDigest.Domain.STANDINGS.code());
        assertEquals("cr", CoopStateDigest.Domain.TREASURY.code());
        assertEquals("xp", CoopStateDigest.Domain.XP.code());
        assertEquals("sp", CoopStateDigest.Domain.STORY_POINTS.code());
        assertEquals("mkt", CoopStateDigest.Domain.MARKETS.code());
        assertEquals("kn", CoopStateDigest.Domain.KNOWLEDGE.code());
        assertEquals("fs", CoopStateDigest.Domain.FACTION.code());
        assertEquals("ms", CoopStateDigest.Domain.MISSIONS.code());
    }

    @Test
    void theNewerSharedStateIsLogOnlyAndTheFactionIsNeverRepaired() {
        for (CoopStateDigest.Domain domain : List.of(CoopStateDigest.Domain.RELATIONS,
                CoopStateDigest.Domain.STANDINGS, CoopStateDigest.Domain.TREASURY, CoopStateDigest.Domain.XP,
                CoopStateDigest.Domain.STORY_POINTS, CoopStateDigest.Domain.MARKETS)) {
            assertTrue(domain.warns() && domain.repairs(), domain + " keeps its warning");
        }
        assertFalse(CoopStateDigest.Domain.KNOWLEDGE.warns());
        assertTrue(CoopStateDigest.Domain.KNOWLEDGE.repairs());
        assertFalse(CoopStateDigest.Domain.MISSIONS.warns());
        assertTrue(CoopStateDigest.Domain.MISSIONS.repairs());
        assertFalse(CoopStateDigest.Domain.FACTION.warns());
        assertFalse(CoopStateDigest.Domain.FACTION.repairs());
    }

    @Test
    void domainListsRoundTrip() {
        Set<CoopStateDigest.Domain> domains = EnumSet.of(CoopStateDigest.Domain.RELATIONS,
                CoopStateDigest.Domain.STORY_POINTS);
        assertEquals("rel,sp", CoopStateDigest.encodeDomains(domains));
        assertEquals(domains, CoopStateDigest.decodeDomains("rel, sp,nope"));
        assertTrue(CoopStateDigest.decodeDomains("").isEmpty());
        assertTrue(CoopStateDigest.decodeDomains(null).isEmpty());
    }

    // ---- hashing ---------------------------------------------------------------------------------

    @Test
    void theHashIgnoresInsertionOrderAndSeesEveryValue() {
        Map<String, String> a = new LinkedHashMap<>();
        a.put("x", "1");
        a.put("y", "2");
        Map<String, String> b = new LinkedHashMap<>();
        b.put("y", "2");
        b.put("x", "1");
        assertEquals(CoopStateDigest.hashLines(a), CoopStateDigest.hashLines(b));
        b.put("x", "3");
        assertNotEquals(CoopStateDigest.hashLines(a), CoopStateDigest.hashLines(b));
        assertEquals(16, CoopStateDigest.hashLines(a).length());
    }

    @Test
    void keysAndValuesCannotBleedIntoEachOther() {
        assertNotEquals(CoopStateDigest.hashLines(Map.of("ab", "c")), CoopStateDigest.hashLines(Map.of("a", "bc")));
    }

    @Test
    void relationsAreComparedToThreeDecimals() {
        Map<String, Float> a = new TreeMap<>(Map.of("hegemony|tritachyon", -0.5f));
        Map<String, Float> b = new TreeMap<>(Map.of("hegemony|tritachyon", -0.50001f));
        Map<String, Float> c = new TreeMap<>(Map.of("hegemony|tritachyon", -0.51f));
        assertEquals(CoopStateDigest.hashRelations(a), CoopStateDigest.hashRelations(b),
                "float noise below what the game shows is not a desync");
        assertNotEquals(CoopStateDigest.hashRelations(a), CoopStateDigest.hashRelations(c));
    }

    // ---- the relation set ------------------------------------------------------------------------

    @Test
    void theRelationSetRoundTripsExactly() {
        Map<String, Float> pairs = new TreeMap<>();
        pairs.put(CoopFactionRelations.pairKey("hegemony", "tritachyon"), -0.65f);
        pairs.put(CoopFactionRelations.pairKey("luddic_church", "pirates"), 0.123456f);
        pairs.put(CoopFactionRelations.pairKey("odd|id", "other"), 0.1f);
        Map<String, Float> back = CoopStateDigest.decodeRelations(CoopStateDigest.encodeRelations(pairs));
        assertEquals(-0.65f, back.get(CoopFactionRelations.pairKey("hegemony", "tritachyon")));
        assertEquals(0.123456f, back.get(CoopFactionRelations.pairKey("luddic_church", "pirates")),
                "Float.toString round-trips bit for bit");
        assertEquals(2, back.size(), "a key with a second bar cannot be split and is not sent");
    }

    @Test
    void anEmptyOrShortRelationSetIsHandled() {
        assertTrue(CoopStateDigest.decodeRelations(CoopStateDigest.encodeRelations(Map.of())).isEmpty());
        assertTrue(CoopStateDigest.decodeRelations("").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> CoopStateDigest.decodeRelations("2\na|b|0.1"));
    }

    // ---- the guest's tracker ---------------------------------------------------------------------

    private static final Map<CoopStateDigest.Domain, String> HOST = digest(
            CoopStateDigest.Domain.RELATIONS, "r", CoopStateDigest.Domain.TREASURY, "100");
    private static final Map<CoopStateDigest.Domain, String> OFF = digest(
            CoopStateDigest.Domain.RELATIONS, "x", CoopStateDigest.Domain.TREASURY, "100");

    @Test
    void oneMismatchIsNeverActedOn() {
        CoopStateDigest.Tracker tracker = new CoopStateDigest.Tracker();
        CoopStateDigest.Outcome first = tracker.compare(HOST, OFF);
        assertTrue(first.quiet());
        assertEquals(EnumSet.of(CoopStateDigest.Domain.RELATIONS), first.differing());
        assertTrue(tracker.compare(HOST, HOST).quiet(), "a change in flight that landed");
        assertTrue(tracker.compare(HOST, OFF).quiet(), "and the streak started again");
    }

    @Test
    void twoInARowAskForARepairOfThatDomainOnly() {
        CoopStateDigest.Tracker tracker = new CoopStateDigest.Tracker();
        tracker.compare(HOST, OFF);
        CoopStateDigest.Outcome second = tracker.compare(HOST, OFF);
        assertEquals(EnumSet.of(CoopStateDigest.Domain.RELATIONS), second.repair());
        assertTrue(second.warn().isEmpty());
        assertEquals(1L, tracker.repairsRequested());

        CoopStateDigest.Outcome after = tracker.compare(HOST, HOST);
        assertEquals(EnumSet.of(CoopStateDigest.Domain.RELATIONS), after.healed(), "the repair took");
        assertTrue(after.recovered().isEmpty(), "nobody was warned, so nobody is told");
    }

    @Test
    void repairsThatDoNotTakeWarnOnceThenRecover() {
        CoopStateDigest.Tracker tracker = new CoopStateDigest.Tracker();
        List<CoopStateDigest.Outcome> outcomes = new java.util.ArrayList<>();
        for (int i = 0; i < CoopStateDigest.REPAIR_AFTER * CoopStateDigest.WARN_AFTER_REPAIRS; i++) {
            outcomes.add(tracker.compare(HOST, OFF));
        }
        CoopStateDigest.Outcome last = outcomes.get(outcomes.size() - 1);
        assertEquals(EnumSet.of(CoopStateDigest.Domain.RELATIONS), last.warn());
        assertEquals(EnumSet.of(CoopStateDigest.Domain.RELATIONS), tracker.warned());
        long warnings = outcomes.stream().filter(o -> !o.warn().isEmpty()).count();
        assertEquals(1L, warnings);

        for (int i = 0; i < CoopStateDigest.REPAIR_AFTER * 2; i++) {
            CoopStateDigest.Outcome more = tracker.compare(HOST, OFF);
            assertTrue(more.warn().isEmpty(), "told once, not every two minutes");
        }
        assertEquals(CoopStateDigest.WARN_AFTER_REPAIRS + 2L, tracker.repairsRequested(), "repairs keep going");

        CoopStateDigest.Outcome back = tracker.compare(HOST, HOST);
        assertEquals(EnumSet.of(CoopStateDigest.Domain.RELATIONS), back.recovered());
        assertTrue(tracker.warned().isEmpty());
    }

    @Test
    void aLogOnlyDomainIsRepairedThreeTimesThenLeftAloneAndNeverWarned() {
        CoopStateDigest.Tracker tracker = new CoopStateDigest.Tracker();
        Map<CoopStateDigest.Domain, String> host = digest(CoopStateDigest.Domain.KNOWLEDGE, "k1");
        Map<CoopStateDigest.Domain, String> guest = digest(CoopStateDigest.Domain.KNOWLEDGE, "k2");
        List<CoopStateDigest.Outcome> outcomes = new java.util.ArrayList<>();
        for (int i = 0; i < CoopStateDigest.REPAIR_AFTER * CoopStateDigest.WARN_AFTER_REPAIRS; i++) {
            outcomes.add(tracker.compare(host, guest));
        }
        assertEquals(CoopStateDigest.WARN_AFTER_REPAIRS, tracker.repairsRequested());
        assertTrue(outcomes.stream().allMatch(o -> o.warn().isEmpty()), "nobody is warned");
        CoopStateDigest.Outcome last = outcomes.get(outcomes.size() - 1);
        assertEquals(EnumSet.of(CoopStateDigest.Domain.KNOWLEDGE), last.stuck());
        assertTrue(CoopStateDigest.logLine(last).contains("log only"), CoopStateDigest.logLine(last));
        assertTrue(tracker.warned().isEmpty());

        for (int i = 0; i < CoopStateDigest.REPAIR_AFTER * 3; i++) {
            CoopStateDigest.Outcome more = tracker.compare(host, guest);
            assertTrue(more.quiet(), "logged once, and no repair every two minutes for good");
            assertTrue(more.differing().isEmpty(), "nor a 'differs this time' line every minute");
        }
        assertEquals(CoopStateDigest.WARN_AFTER_REPAIRS, tracker.repairsRequested());

        CoopStateDigest.Outcome back = tracker.compare(host, host);
        assertEquals(EnumSet.of(CoopStateDigest.Domain.KNOWLEDGE), back.healed(), "logged as back in step");
        assertTrue(back.recovered().isEmpty(), "and nobody is told, since nobody was warned");
        assertTrue(tracker.stuck().isEmpty());
        tracker.compare(host, guest);
        assertEquals(EnumSet.of(CoopStateDigest.Domain.KNOWLEDGE), tracker.compare(host, guest).repair(),
                "a new streak is repaired again");
    }

    @Test
    void aNeverRepairedDomainIsLoggedOnceAfterTwoMisses() {
        CoopStateDigest.Tracker tracker = new CoopStateDigest.Tracker();
        Map<CoopStateDigest.Domain, String> host = digest(CoopStateDigest.Domain.FACTION, "f1");
        Map<CoopStateDigest.Domain, String> guest = digest(CoopStateDigest.Domain.FACTION, "f2");

        assertTrue(tracker.compare(host, guest).quiet());
        CoopStateDigest.Outcome second = tracker.compare(host, guest);
        assertTrue(second.repair().isEmpty(), "a forced baseline would pick a winner between two edits");
        assertEquals(EnumSet.of(CoopStateDigest.Domain.FACTION), second.stuck());
        assertTrue(tracker.compare(host, guest).quiet());
        assertEquals(0L, tracker.repairsRequested());
        assertEquals(EnumSet.of(CoopStateDigest.Domain.FACTION), tracker.compare(host, host).healed());
    }

    @Test
    void aDomainOneSideCannotReadIsNotCompared() {
        CoopStateDigest.Tracker tracker = new CoopStateDigest.Tracker();
        Map<CoopStateDigest.Domain, String> noWallet = digest(CoopStateDigest.Domain.RELATIONS, "r");
        Map<CoopStateDigest.Domain, String> wrongWallet = digest(CoopStateDigest.Domain.RELATIONS, "r",
                CoopStateDigest.Domain.TREASURY, "5");
        tracker.compare(HOST, wrongWallet);
        // A frame with a wallet change in flight leaves the streak exactly where it was...
        assertTrue(tracker.compare(HOST, noWallet).quiet());
        // ...so the next real mismatch is the second in a row.
        assertEquals(EnumSet.of(CoopStateDigest.Domain.TREASURY), tracker.compare(HOST, wrongWallet).repair());
    }

    @Test
    void resetForgetsEveryStreak() {
        CoopStateDigest.Tracker tracker = new CoopStateDigest.Tracker();
        tracker.compare(HOST, OFF);
        tracker.reset();
        assertTrue(tracker.compare(HOST, OFF).quiet(), "a mismatch from before the edge does not count");
        assertTrue(tracker.compare(null, OFF).quiet());
    }

    // ---- the words -------------------------------------------------------------------------------

    @Test
    void theWarningNamesThePartsInPlainWordsAndNeverSaysReload() {
        String text = CoopStateDigest.warning(EnumSet.of(CoopStateDigest.Domain.RELATIONS,
                CoopStateDigest.Domain.TREASURY), false, "Host");
        assertTrue(text.contains("relations between factions and the shared wallet"), text);
        assertTrue(text.contains("reconnect"), text);
        assertFalse(text.contains("load"), "the guest's own save holds the drift: " + text);

        String markets = CoopStateDigest.warning(EnumSet.of(CoopStateDigest.Domain.MARKETS), true, "");
        assertTrue(markets.contains("your partner's"), markets);
        assertTrue(markets.contains("reconnect would be refused"), markets);
        assertEquals("", CoopStateDigest.warning(EnumSet.noneOf(CoopStateDigest.Domain.class), true, "x"));
    }

    @Test
    void theRecoveryLineAndTheLogLine() {
        assertEquals("Co-op: your faction standings back in step with Ana.",
                CoopStateDigest.recoveredNotice(EnumSet.of(CoopStateDigest.Domain.STANDINGS), true, "Ana"));
        CoopStateDigest.Outcome outcome = new CoopStateDigest.Outcome(
                EnumSet.of(CoopStateDigest.Domain.XP), EnumSet.noneOf(CoopStateDigest.Domain.class),
                EnumSet.of(CoopStateDigest.Domain.RELATIONS), EnumSet.noneOf(CoopStateDigest.Domain.class),
                EnumSet.of(CoopStateDigest.Domain.XP));
        String line = CoopStateDigest.logLine(outcome);
        assertTrue(line.contains("repair requested for xp"), line);
        assertTrue(line.contains("back in step: rel"), line);
    }
}
