package coop.compat.nex;

import coop.compat.nex.CoopNexState.Alliance;
import coop.compat.nex.CoopNexState.AllianceStep;
import coop.compat.nex.CoopNexState.MarketStep;
import coop.compat.nex.CoopNexState.MarketView;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The host's alliances and governed colonies, and the steps that make the guest's match. Every plan
 * is checked by replaying it on a model of Nexerelin's alliance manager, including its rule that a
 * faction leaving a two-member alliance dissolves it.
 */
class CoopNexStateTest {

    private static Alliance alliance(String name, String... members) {
        return new Alliance(name, "CORPORATE", List.of(members), List.of());
    }

    @Test
    void theTextIsSortedSoTheSameStateIsTheSameText() {
        CoopNexState a = new CoopNexState(List.of(alliance("Zed", "tritachyon", "player"), alliance("Alpha", "b", "a")),
                Set.of("m2", "m1"), Set.of("u1"));
        CoopNexState b = new CoopNexState(List.of(alliance("Alpha", "a", "b"), alliance("Zed", "player", "tritachyon")),
                new LinkedHashSet<>(List.of("m1", "m2")), Set.of("u1"));

        assertEquals(a.encode(), b.encode());
        assertEquals("a|Alpha|CORPORATE|a,b|\na|Zed|CORPORATE|player,tritachyon|\ng|m1\ng|m2\nu|u1", a.encode());
        assertEquals(a, CoopNexState.decode(a.encode()));
    }

    @Test
    void namesWithBarsAndUnknownLinesSurvive() {
        CoopNexState state = new CoopNexState(List.of(new Alliance("The | Pact", "", List.of("a", "b"),
                List.of("a"))), Set.of(), Set.of());
        String text = state.encode() + "\nz|from a newer build";

        CoopNexState back = CoopNexState.decode(text);

        assertEquals("The | Pact", back.alliances().get(0).name());
        assertEquals(List.of("a"), back.alliances().get(0).perma());
        assertEquals(new CoopNexState(List.of(), Set.of(), Set.of()), CoopNexState.decode(""));
        assertEquals(new CoopNexState(List.of(), Set.of(), Set.of()), CoopNexState.decode(null));
    }

    @Test
    void theSameAlliancesNeedNoSteps() {
        List<Alliance> both = List.of(alliance("One", "a", "b", "c"));
        assertEquals(List.of(), CoopNexState.planAlliances(both, both));
    }

    @Test
    void anAllianceOnlyTheGuestHasIsDissolved() {
        List<AllianceStep> steps = CoopNexState.planAlliances(List.of(), List.of(alliance("Stale", "a", "b")));
        assertEquals(List.of(new AllianceStep(AllianceStep.Kind.DISSOLVE, "Stale", "", "", "")), steps);
        assertMatches(List.of(), List.of(alliance("Stale", "a", "b")));
    }

    @Test
    void aNewAllianceIsFoundedThenJoined() {
        List<Alliance> host = List.of(alliance("League", "persean", "player", "sindrian_diktat"));
        List<AllianceStep> steps = CoopNexState.planAlliances(host, List.of());

        assertEquals(AllianceStep.Kind.CREATE, steps.get(0).kind());
        assertEquals("League", steps.get(0).alliance());
        assertEquals("CORPORATE", steps.get(0).alignment());
        assertEquals(AllianceStep.Kind.JOIN, steps.get(1).kind());
        assertMatches(host, List.of());
    }

    @Test
    void thePlayerSwitchingAlliancesOnTheHostMovesThemOnTheGuest() {
        // The guest joined via the host: the player left Two (three members, so it stays) for One.
        List<Alliance> guest = List.of(alliance("One", "hegemony", "luddic_church"),
                alliance("Two", "player", "tritachyon", "pirates"));
        List<Alliance> host = List.of(alliance("One", "hegemony", "luddic_church", "player"),
                alliance("Two", "tritachyon", "pirates"));
        assertMatches(host, guest);
    }

    @Test
    void leavingATwoMemberAllianceDissolvesItAndThePlanAllowsForThat() {
        // On the host the player left a two-member alliance (dissolving it) and formed a new one.
        List<Alliance> guest = List.of(alliance("Old", "player", "hegemony"));
        List<Alliance> host = List.of(alliance("New", "player", "tritachyon"));
        assertMatches(host, guest);

        // And a member leaving an alliance the host kept, when only two remain, ends it there too:
        // the plan re-founds it rather than joining a dissolved one.
        assertMatches(List.of(alliance("Keep", "a", "c")), List.of(alliance("Keep", "a", "b")));
    }

    @Test
    void permaMembersAreMarked() {
        List<Alliance> host = List.of(new Alliance("Core", "MILITARIST", List.of("a", "b"), List.of("a")));
        List<AllianceStep> steps = CoopNexState.planAlliances(host, List.of(alliance("Core", "a", "b")));
        assertEquals(List.of(new AllianceStep(AllianceStep.Kind.PERMA, "Core", "a", "", "")), steps);
    }

    @Test
    void aHostAllianceTheGuestCannotFoundIsSkippedNotBroken() {
        // One member only: Nexerelin never has these, but a bad body must not throw.
        assertEquals(List.of(), CoopNexState.planAlliances(List.of(alliance("Solo", "a")), List.of()));
    }

    // ---- Markets ------------------------------------------------------------------------------------

    @Test
    void theHostListsBoughtAndAutonomousColoniesOnly() {
        CoopNexState state = CoopNexState.fromHost(List.of(), List.of(
                new MarketView("jangala", false, true, false),     // bought from the Hegemony
                new MarketView("chicomoztoc", false, false, false), // the Hegemony's own
                new MarketView("mine", true, true, false),          // the player's, run by the player
                new MarketView("auto", true, false, false),         // the player's, autonomous
                new MarketView("visit", true, true, true)));        // autonomous, control taken for a visit

        assertEquals(Set.of("jangala"), state.governed());
        assertEquals(Set.of("auto", "visit"), state.autonomous(), "a visit does not end autonomy");
    }

    @Test
    void theGuestGetsEachDifferenceAsOneStep() {
        CoopNexState host = new CoopNexState(List.of(), Set.of("bought"), Set.of("auto"));
        List<MarketStep> steps = CoopNexState.planMarkets(host, List.of(
                new MarketView("bought", false, false, false),
                new MarketView("ceded", false, true, false),
                new MarketView("auto", true, true, false),
                new MarketView("revoked", true, false, false),
                new MarketView("same", true, true, false),
                new MarketView("npc", false, false, false)));

        assertEquals(List.of(
                new MarketStep(MarketStep.Kind.GOVERN, "bought"),
                new MarketStep(MarketStep.Kind.UNGOVERN, "ceded"),
                new MarketStep(MarketStep.Kind.GRANT_AUTONOMY, "auto"),
                new MarketStep(MarketStep.Kind.REVOKE_AUTONOMY, "revoked")), steps);
    }

    @Test
    void aColonyTheGuestHasTakenControlOfForAVisitIsLeftAlone() {
        CoopNexState host = new CoopNexState(List.of(), Set.of(), Set.of("auto"));
        assertEquals(List.of(), CoopNexState.planMarkets(host,
                List.of(new MarketView("auto", true, true, true))));
    }

    // ---- A model of Nexerelin's alliance manager, to replay plans on -----------------------------

    private static void assertMatches(List<Alliance> host, List<Alliance> guest) {
        Map<String, Set<String>> world = new LinkedHashMap<>();
        for (Alliance a : guest) {
            world.put(a.name(), new LinkedHashSet<>(a.members()));
        }
        for (AllianceStep step : CoopNexState.planAlliances(host, guest)) {
            switch (step.kind()) {
                case DISSOLVE -> world.remove(step.alliance());
                case LEAVE -> {
                    String in = null;
                    for (Map.Entry<String, Set<String>> e : world.entrySet()) {
                        if (e.getValue().contains(step.faction())) {
                            in = e.getKey();
                        }
                    }
                    assertTrue(in != null, "leave for a faction in no alliance: " + step);
                    if (world.get(in).size() <= 2) {
                        world.remove(in);
                    } else {
                        world.get(in).remove(step.faction());
                    }
                }
                case CREATE -> {
                    assertTrue(!world.containsKey(step.alliance()), "founding one that exists: " + step);
                    for (Set<String> members : world.values()) {
                        assertTrue(!members.contains(step.faction()) && !members.contains(step.other()),
                                "Nexerelin refuses to found an alliance with a faction already in one");
                    }
                    world.put(step.alliance(), new LinkedHashSet<>(List.of(step.faction(), step.other())));
                }
                case JOIN -> {
                    assertTrue(world.containsKey(step.alliance()), "joining one that is gone: " + step);
                    world.get(step.alliance()).add(step.faction());
                }
                case PERMA -> assertTrue(world.containsKey(step.alliance()));
            }
        }
        Map<String, Set<String>> want = new LinkedHashMap<>();
        for (Alliance a : host) {
            want.put(a.name(), new LinkedHashSet<>(a.members()));
        }
        assertEquals(new java.util.TreeMap<>(want), new java.util.TreeMap<>(world));
        assertTrue(new ArrayList<>(world.keySet()).size() == host.size());
    }
}
