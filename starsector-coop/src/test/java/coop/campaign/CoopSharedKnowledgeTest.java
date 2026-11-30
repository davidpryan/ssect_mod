package coop.campaign;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import coop.config.CoopOptionsRegistry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Archon track shared knowledge: the {@code KS1} codec, each part's merge rule, the send cadence,
 * and two sides converging through each other's bodies. The engine is a plain fake; the live
 * engine's game calls are signature-checked against the RC9 jars by compiling it.
 */
class CoopSharedKnowledgeTest {

    private static final long T0 = 1_000_000L;

    // ---- codec ----------------------------------------------------------------------------------

    @Test
    void aFullStateRoundTripsThroughItsBody() {
        CoopSharedKnowledge.Identity identity = new CoopSharedKnowledge.Identity("Free | Stars", "the Free Stars",
                "are", "FSS", "a", "graphics/logo.png", "graphics/crest.png", "ff102030", 3, "");
        CoopSharedKnowledge.Doctrine doctrine = new CoopSharedKnowledge.Doctrine(3, 2, 2, 4, 1, 2, 3, 5);
        CoopSharedKnowledge.Contact contact = new CoopSharedKnowledge.Contact("p1", "jangala", "Ana", "Bell\nX",
                "FEMALE", "graphics/portraits/a.png", "hegemony", "spaceCommander", "baseCommander", "HIGH");
        CoopSharedKnowledge.State state = new CoopSharedKnowledge.State(
                Set.of("fracture_jump", "reverse_polarity"), Set.of("system_a", "system_b"),
                Map.of("derelict_1", "derelict_ship", "cache_2", "weapons_cache"),
                new CoopSharedKnowledge.Topography(420, 1, 130),
                new CoopSharedKnowledge.Versioned<>(7, identity),
                new CoopSharedKnowledge.Versioned<>(2, doctrine),
                Map.of("p1", contact));

        CoopSharedKnowledge.State back = CoopSharedKnowledge.State.decode(state.encode());

        assertEquals(state, back);
        assertEquals("Free | Stars", back.identity().value().displayName(), "a | inside a field survives");
        assertEquals("Bell\nX", back.contacts().get("p1").lastName(), "a newline inside a field survives");
    }

    @Test
    void anUnknownOrBrokenLineCostsOnlyItself() {
        String body = CoopSharedKnowledge.HEADER + "\nA|fracture_jump\nZ|from|a|newer|build\nT|notanumber|1|2"
                + "\nS|system_a\nR|1|2";
        CoopSharedKnowledge.State state = CoopSharedKnowledge.State.decode(body);

        assertEquals(Set.of("fracture_jump"), state.abilities());
        assertEquals(Set.of("system_a"), state.systems());
        assertNull(state.topography(), "the bad topography line is skipped");
        assertNull(state.doctrine(), "a short doctrine line is skipped");
    }

    @Test
    void aBodyWithoutTheHeaderIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> CoopSharedKnowledge.State.decode("A|x"));
        assertThrows(IllegalArgumentException.class, () -> CoopSharedKnowledge.State.decode(""));
    }

    // ---- abilities ------------------------------------------------------------------------------

    @Test
    void theGuestLearnsTheHostsTransverseJumpButNotTheModsOwnAbilities() {
        FakeEngine guest = new FakeEngine(false);
        guest.abilities.add("transponder");
        FakeEngine host = new FakeEngine(true);
        host.abilities.addAll(List.of("transponder", "fracture_jump", "coop_ally"));
        CoopSharedKnowledge sync = new CoopSharedKnowledge(guest);

        CoopSharedKnowledge.Applied applied = sync.receive(new CoopSharedKnowledge(host).localState().encode());

        assertEquals(List.of("Transverse Jump"), applied.abilities());
        assertTrue(guest.abilities.contains("fracture_jump"));
        assertFalse(guest.learnCalls.contains("coop_ally"), "the mod grants its own abilities on every load");
        assertTrue(guest.notices.get(0).contains("Transverse Jump"), guest.notices.toString());
    }

    @Test
    void anAbilityThisInstallDoesNotKnowIsNotCounted() {
        FakeEngine guest = new FakeEngine(false);
        guest.unknownAbilities.add("some_mod_ability");
        CoopSharedKnowledge sync = new CoopSharedKnowledge(guest);

        CoopSharedKnowledge.Applied applied = sync.receive(body(Set.of("some_mod_ability"), Set.of(), Map.of()));

        assertTrue(applied.abilities().isEmpty());
        assertTrue(guest.notices.isEmpty());
    }

    // ---- map ------------------------------------------------------------------------------------

    @Test
    void thePartnersExploredSystemsAndDiscoveriesReachThisMap() {
        FakeEngine me = new FakeEngine(true);
        me.systems.put("system_a", true);
        me.systems.put("system_b", false);
        me.systems.put("system_c", false);
        me.discoverable.put("derelict_1", "derelict_ship");
        me.discoverable.put("cache_2", "weapons_cache");
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);

        CoopSharedKnowledge.Applied applied = sync.receive(body(Set.of(),
                Set.of("system_a", "system_b", "system_unknown"),
                Map.of("derelict_1", "derelict_ship", "cache_2", "a_different_type", "gone_3", "derelict_ship")));

        assertEquals(1, applied.systems(), "system_a was known and system_unknown does not exist here");
        assertTrue(me.systems.get("system_b"));
        assertFalse(me.systems.get("system_c"));
        assertEquals(1, applied.discovered(), "a type mismatch is a different entity under a reused id");
        assertTrue(me.discovered.containsKey("derelict_1"));
        assertFalse(me.discovered.containsKey("cache_2"));
        assertEquals(List.of("Co-op: your partner's map added 1 explored star system and 1 discovery to yours."),
                me.notices);
    }

    @Test
    void aRuleThatIsOffHereMergesNothing() {
        FakeEngine me = new FakeEngine(false);
        me.off.add(CoopOptionsRegistry.SHARED_MAP_KNOWLEDGE);
        me.systems.put("system_b", false);
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);

        sync.receive(body(Set.of(), Set.of("system_b"), Map.of()));

        assertFalse(me.systems.get("system_b"));
    }

    @Test
    void aRuleThatIsOffOnTheSenderSendsNothingForIt() {
        FakeEngine me = new FakeEngine(true);
        me.off.add(CoopOptionsRegistry.SHARED_ABILITIES);
        me.abilities.add("fracture_jump");
        me.systems.put("system_a", true);

        CoopSharedKnowledge.State state = new CoopSharedKnowledge(me).localState();

        assertTrue(state.abilities().isEmpty());
        assertEquals(Set.of("system_a"), state.systems());
    }

    // ---- topography -----------------------------------------------------------------------------

    @Test
    void theFirstReadCountsTheBarItFindsAndLaterRisesAreReadings() {
        FakeEngine me = new FakeEngine(true);
        me.topography = 120;
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);

        assertEquals(120, sync.localState().topography().own());
        me.topography = 150;
        assertEquals(150, sync.localState().topography().own());
        assertEquals(150, sync.localState().topography().own(), "no reading, no change");
    }

    @Test
    void readingsTakenBetweenSessionsStillCount() {
        FakeEngine me = new FakeEngine(true);
        me.topography = 100;
        new CoopSharedKnowledge(me).localState();
        me.topography = 180; // played on without a session; the save keeps the last bar seen

        assertEquals(180, new CoopSharedKnowledge(me).localState().topography().own());
    }

    @Test
    void thePartnersReadingsMoveThisBarButNeverFillIt() {
        FakeEngine me = new FakeEngine(false);
        me.topography = 900;
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);
        sync.localState();

        CoopSharedKnowledge.Applied first = sync.receive(topo(60, 0, 300));
        assertEquals(60, first.topographyGain());
        assertEquals(960, me.topography);

        CoopSharedKnowledge.Applied second = sync.receive(topo(200, 0, 440));
        assertEquals(999, me.topography, "one short of the top: the Topographic Data is for a filling reading");
        assertEquals(39, second.topographyGain());
        assertEquals(0, me.topographyFills);

        assertEquals(0, sync.receive(topo(200, 0, 440)).topographyGain(), "the same total adds nothing again");
        assertEquals(900, sync.localState().topography().own(), "the partner's readings are not counted as ours");
    }

    @Test
    void whenThisSidesOwnReadingFillsTheBarItCountsOneFill() {
        FakeEngine me = new FakeEngine(true);
        me.topography = 990;
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);
        sync.localState();

        me.topography = 320; // vanilla: filled, Topographic Data given, bar restarted
        CoopSharedKnowledge.Topography topo = sync.localState().topography();

        assertEquals(1, topo.cycles());
        assertEquals(1000, topo.own(), "990 found, then the 10 to the top");
        assertEquals(320, topo.progress());
    }

    @Test
    void whenThePartnerFillsTheBarThisSideRestartsWithThem() {
        FakeEngine me = new FakeEngine(false);
        me.topography = 999;
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);
        sync.localState();

        CoopSharedKnowledge.Applied applied = sync.receive(topo(1500, 1, 310));

        assertTrue(applied.topographyRestarted());
        assertEquals(310, me.topography);
        assertEquals(0, me.topographyFills, "no second Topographic Data on this side");
        assertEquals(999, sync.localState().topography().own(), "the restart is not a reading of ours");
        assertEquals(0, sync.localState().topography().cycles(), "nor a fill of ours");
        assertTrue(me.notices.get(me.notices.size() - 1).contains("Topographic Data"));
    }

    @Test
    void whenThePartnerLoadsAnOlderSaveTheirNextReadingsStillCount() {
        FakeEngine me = new FakeEngine(true);
        me.topography = 100;
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);
        sync.localState();

        assertEquals(400, sync.receive(topo(400, 0, 500)).topographyGain());
        assertEquals(500, me.topography);

        // The partner loads a save from before those readings: their running total goes back.
        CoopSharedKnowledge.Applied reloaded = sync.receive(topo(150, 0, 250));
        assertEquals(0, reloaded.topographyGain(), "going back adds nothing and takes nothing away");
        assertEquals(500, me.topography);

        CoopSharedKnowledge.Applied next = sync.receive(topo(210, 0, 310));
        assertEquals(60, next.topographyGain(), "a reading after the reload counts without passing 400 first");
        assertEquals(560, me.topography);
    }

    @Test
    void twoSidesTakingReadingsEndOnTheSameBar() {
        FakeEngine host = new FakeEngine(true);
        FakeEngine guest = new FakeEngine(false);
        CoopSharedKnowledge h = new CoopSharedKnowledge(host);
        CoopSharedKnowledge g = new CoopSharedKnowledge(guest);
        host.topography = 40;
        guest.topography = 25;
        exchange(h, g);
        assertEquals(65, host.topography);
        assertEquals(65, guest.topography);

        host.topography += 30;
        guest.topography += 15;
        exchange(h, g);
        assertEquals(110, host.topography);
        assertEquals(110, guest.topography);
    }

    // ---- faction look and doctrine ---------------------------------------------------------------

    @Test
    void atTheStartTheHostsFactionLookStands() {
        FakeEngine host = new FakeEngine(true);
        host.identity = look("Free Stars");
        FakeEngine guest = new FakeEngine(false);
        guest.identity = look("");
        CoopSharedKnowledge h = new CoopSharedKnowledge(host);
        CoopSharedKnowledge g = new CoopSharedKnowledge(guest);

        exchange(h, g);

        assertEquals("Free Stars", guest.identity.displayName());
        assertEquals("Free Stars", host.identity.displayName());
        assertEquals(0, host.identityWrites, "the host keeps its own at a tie");
    }

    @Test
    void theLatestEditWinsWhicheverSideMadeIt() {
        FakeEngine host = new FakeEngine(true);
        host.identity = look("Free Stars");
        FakeEngine guest = new FakeEngine(false);
        guest.identity = look("Free Stars");
        CoopSharedKnowledge h = new CoopSharedKnowledge(host);
        CoopSharedKnowledge g = new CoopSharedKnowledge(guest);
        exchange(h, g);

        guest.identity = look("Archon League");
        exchange(h, g);
        assertEquals("Archon League", host.identity.displayName());

        host.identity = look("Archon Compact");
        exchange(h, g);
        assertEquals("Archon Compact", guest.identity.displayName());
        assertEquals("Archon Compact", host.identity.displayName(), "the adopted value is not an edit to undo");
    }

    @Test
    void anEditMadeBetweenSessionsStillWins() {
        FakeEngine host = new FakeEngine(true);
        host.identity = look("Free Stars");
        FakeEngine guest = new FakeEngine(false);
        guest.identity = look("Free Stars");
        exchange(new CoopSharedKnowledge(host), new CoopSharedKnowledge(guest));

        guest.identity = look("Renamed Offline"); // edited with no session; the save kept what it saw
        exchange(new CoopSharedKnowledge(host), new CoopSharedKnowledge(guest));

        assertEquals("Renamed Offline", host.identity.displayName());
    }

    @Test
    void theDoctrineFollowsTheSameRule() {
        FakeEngine host = new FakeEngine(true);
        host.doctrine = new CoopSharedKnowledge.Doctrine(3, 2, 2, 3, 3, 2, 3, 2);
        FakeEngine guest = new FakeEngine(false);
        guest.doctrine = new CoopSharedKnowledge.Doctrine(5, 1, 1, 2, 2, 3, 2, 4);
        CoopSharedKnowledge h = new CoopSharedKnowledge(host);
        CoopSharedKnowledge g = new CoopSharedKnowledge(guest);

        exchange(h, g);
        assertEquals(host.doctrine, guest.doctrine, "the host's stands at the start");

        guest.doctrine = new CoopSharedKnowledge.Doctrine(1, 5, 1, 2, 2, 3, 2, 5);
        exchange(h, g);
        assertEquals(new CoopSharedKnowledge.Doctrine(1, 5, 1, 2, 2, 3, 2, 5), host.doctrine);
        assertTrue(host.notices.stream().anyMatch(l -> l.contains("fleet doctrine")), host.notices.toString());
    }

    // ---- contacts -------------------------------------------------------------------------------

    @Test
    void aContactThePartnerDevelopedBecomesOursOnce() {
        FakeEngine me = new FakeEngine(true);
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);
        CoopSharedKnowledge.Contact contact = new CoopSharedKnowledge.Contact("p9", "jangala", "Ana", "Bell",
                "FEMALE", "", "hegemony", "", "", "MEDIUM");
        String body = new CoopSharedKnowledge.State(null, null, null, null, null, null, Map.of("p9", contact)).encode();

        CoopSharedKnowledge.Applied first = sync.receive(body);
        CoopSharedKnowledge.Applied second = sync.receive(body);

        assertEquals(List.of("Ana Bell"), first.contacts());
        assertTrue(second.contacts().isEmpty());
        assertEquals(1, me.addContactCalls);
        assertTrue(me.notices.get(0).contains("Ana Bell is now your contact too"), me.notices.toString());
    }

    // ---- #117: a contact removed or lost on one game ---------------------------------------------

    private static CoopSharedKnowledge.Contact ana() {
        return new CoopSharedKnowledge.Contact("p9", "jangala", "Ana", "Bell", "FEMALE", "", "hegemony",
                "", "", "MEDIUM");
    }

    @Test
    void aContactRemovedOnOneGameIsEndedOnTheOtherAndNeverComesBack() {
        FakeEngine host = new FakeEngine(true);
        FakeEngine guest = new FakeEngine(false);
        CoopSharedKnowledge h = new CoopSharedKnowledge(host);
        CoopSharedKnowledge g = new CoopSharedKnowledge(guest);
        host.contacts.put("p9", ana());
        exchange(h, g);
        exchange(h, g);
        assertTrue(guest.contacts.containsKey("p9"), "shared first");

        host.contacts.remove("p9");
        String staleFromGuest = g.localState().encode();
        exchange(h, g);
        h.receive(staleFromGuest);

        assertFalse(host.contacts.containsKey("p9"), "the partner's copy, even a stale one, does not bring it back");
        assertFalse(guest.contacts.containsKey("p9"), "the partner ends its copy");
        assertEquals(List.of("p9"), guest.dropCalls);

        exchange(h, g);
        exchange(h, g);
        assertFalse(host.contacts.containsKey("p9"));
        assertFalse(guest.contacts.containsKey("p9"));
        assertTrue(CoopSharedKnowledge.readIds(host.saved.get(CoopSharedKnowledge.CONTACTS_DROPPED)).isEmpty(),
                "settled once neither game holds it");
        assertTrue(CoopSharedKnowledge.readIds(guest.saved.get(CoopSharedKnowledge.CONTACTS_DROPPED)).isEmpty());
    }

    @Test
    void aContactDevelopedAgainLaterIsSharedAgain() {
        FakeEngine host = new FakeEngine(true);
        FakeEngine guest = new FakeEngine(false);
        CoopSharedKnowledge h = new CoopSharedKnowledge(host);
        CoopSharedKnowledge g = new CoopSharedKnowledge(guest);
        host.contacts.put("p9", ana());
        exchange(h, g);
        exchange(h, g);
        guest.contacts.remove("p9");
        for (int i = 0; i < 3; i++) {
            exchange(h, g);
        }
        assertFalse(host.contacts.containsKey("p9"));

        guest.contacts.put("p9", ana());
        exchange(h, g);
        exchange(h, g);

        assertTrue(host.contacts.containsKey("p9"), "a new mission's contact is a new contact");
        assertTrue(guest.contacts.containsKey("p9"));
    }

    @Test
    void aRemovalMadeWhileThePartnerWasAwayStillCountsAndAnOldPeersBodyStillMerges() {
        FakeEngine me = new FakeEngine(true);
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);
        me.contacts.put("p9", ana());
        sync.localState();
        me.contacts.remove("p9");
        CoopSharedKnowledge fresh = new CoopSharedKnowledge(me);

        assertEquals(java.util.Set.of("p9"), fresh.localState().droppedContacts(), "the seen list is saved");
        String oldPeerBody = new CoopSharedKnowledge.State(null, null, null, null, null, null,
                Map.of("p9", ana())).encode();
        assertFalse(oldPeerBody.contains("\nX|"));
        fresh.receive(oldPeerBody);
        assertFalse(me.contacts.containsKey("p9"), "still dropped while the partner lists it");

        CoopSharedKnowledge.Contact other = new CoopSharedKnowledge.Contact("p3", "jangala", "Cy", "Dee",
                "MALE", "", "hegemony", "", "", "MEDIUM");
        fresh.receive(new CoopSharedKnowledge.State(null, null, null, null, null, null,
                Map.of("p3", other)).encode());
        assertTrue(me.contacts.containsKey("p3"), "other contacts merge as before");
    }

    @Test
    void droppedContactsRoundTripOnTheWire() {
        CoopSharedKnowledge.State state = new CoopSharedKnowledge.State(null, null, null, null, null, null,
                Map.of(), java.util.Set.of("p9", "a|b"));
        assertEquals(state.droppedContacts(), CoopSharedKnowledge.State.decode(state.encode()).droppedContacts());
    }

    @Test
    void aContactCarriesItsTypeTagsAndRelationshipAndAnOldLineStillReads() {
        CoopSharedKnowledge.Contact contact = new CoopSharedKnowledge.Contact("p9", "jangala", "Ana", "Bell",
                "FEMALE", "", "hegemony", "", "", "MEDIUM",
                CoopSharedKnowledge.Contact.joinTags(List.of("trade", "military", "bad,tag", "")), 0.25f);
        assertEquals("military,trade", contact.tags());
        String body = new CoopSharedKnowledge.State(null, null, null, null, null, null, Map.of("p9", contact)).encode();

        CoopSharedKnowledge.Contact back = CoopSharedKnowledge.State.decode(body).contacts().get("p9");

        assertEquals(List.of("military", "trade"), back.tagList());
        assertEquals(0.25f, back.rel(), 1e-6);
        String oldBody = body.replace("|military,trade|0.25", "");
        assertFalse(oldBody.equals(body), "the old ten-field form: " + body);
        CoopSharedKnowledge.Contact old = CoopSharedKnowledge.State.decode(oldBody).contacts().get("p9");
        assertTrue(old.tagList().isEmpty());
        assertFalse(old.hasRel(), "an older build's line says nothing about the relationship");
    }

    @Test
    void theGuestTakesTheHostsRelationshipAndBothAddMissingContactTypes() {
        CoopSharedKnowledge.Contact mine = new CoopSharedKnowledge.Contact("p9", "jangala", "Ana", "Bell",
                "FEMALE", "", "hegemony", "", "", "MEDIUM", "trade", 0f);
        CoopSharedKnowledge.Contact theirs = new CoopSharedKnowledge.Contact("p9", "jangala", "Ana", "Bell",
                "FEMALE", "", "hegemony", "", "", "MEDIUM", "military,trade", 0.3f);
        String body = new CoopSharedKnowledge.State(null, null, null, null, null, null, Map.of("p9", theirs)).encode();

        FakeEngine guest = new FakeEngine(false);
        guest.contacts.put("p9", mine);
        CoopSharedKnowledge.Applied applied = new CoopSharedKnowledge(guest).receive(body);
        assertTrue(applied.contacts().isEmpty(), "already a contact: no feed line, no second add");
        assertEquals(0, guest.addContactCalls);
        assertEquals(List.of("p9 [military] 0.3"), guest.updateCalls);

        FakeEngine host = new FakeEngine(true);
        host.contacts.put("p9", mine);
        new CoopSharedKnowledge(host).receive(body);
        assertEquals(List.of("p9 [military] NaN"), host.updateCalls, "the host keeps its own relationship");

        FakeEngine same = new FakeEngine(false);
        same.contacts.put("p9", theirs);
        new CoopSharedKnowledge(same).receive(body);
        assertTrue(same.updateCalls.isEmpty(), "nothing to change, nothing written");
    }

    // ---- sending --------------------------------------------------------------------------------

    @Test
    void anUnchangedStateIsResentOnlyAfterTheResendInterval() {
        FakeEngine me = new FakeEngine(true);
        me.abilities.add("fracture_jump");
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);

        assertNotNull(sync.tick(T0, "s1"), "a new session sends at once");
        assertNull(sync.tick(T0 + 1, "s1"), "throttled");
        assertNull(sync.tick(T0 + CoopSharedKnowledge.POLL_MILLIS, "s1"), "unchanged");
        me.abilities.add("reverse_polarity");
        assertNotNull(sync.tick(T0 + 2 * CoopSharedKnowledge.POLL_MILLIS, "s1"), "changed");
        assertNotNull(sync.tick(T0 + 2 * CoopSharedKnowledge.POLL_MILLIS + CoopSharedKnowledge.RESEND_MILLIS, "s1"),
                "the half-minute resend");
    }

    @Test
    void aNewSessionOrAResumeSendsAtOnce() {
        FakeEngine me = new FakeEngine(true);
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);
        assertNotNull(sync.tick(T0, "s1"));
        assertNotNull(sync.tick(T0 + 1, "s2"), "a new session id");
        sync.rearm();
        assertNotNull(sync.tick(T0 + 2, "s2"), "a resume");
    }

    @Test
    void aSideThatKnowsNothingSendsNothingUntilItDoes() {
        FakeEngine me = new FakeEngine(true);
        me.identity = null;
        me.doctrine = null;
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);

        assertNull(sync.tick(T0, "s1"), "no sector yet, so nothing to share");
        me.abilities.add("fracture_jump");
        String body = sync.tick(T0 + CoopSharedKnowledge.POLL_MILLIS, "s1");
        assertNotNull(body, "the first real state goes out at once");
        assertTrue(body.contains("fracture_jump"), body);
    }

    @Test
    void withEveryRuleOffNothingIsSent() {
        FakeEngine me = new FakeEngine(true);
        me.off.addAll(CoopSharedKnowledge.RULES);
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);

        assertNull(sync.tick(T0, "s1"));
        assertFalse(sync.anyRuleOn());
    }

    @Test
    void whatOneSideLearnsFromTheOtherIsNotSentBackAsNews() {
        FakeEngine host = new FakeEngine(true);
        host.abilities.add("fracture_jump");
        host.systems.put("system_a", true);
        FakeEngine guest = new FakeEngine(false);
        guest.systems.put("system_a", false);
        CoopSharedKnowledge h = new CoopSharedKnowledge(host);
        CoopSharedKnowledge g = new CoopSharedKnowledge(guest);

        exchange(h, g);
        CoopSharedKnowledge.Applied echo = h.receive(g.localState().encode());

        assertFalse(echo.any(), echo.summary());
    }

    @Test
    void theRulesAreTheSixArchonSwitches() {
        assertEquals(6, CoopSharedKnowledge.RULES.size());
        for (String key : CoopSharedKnowledge.RULES) {
            assertTrue(coop.config.CoopArchonMode.COVERED.contains(key), key);
            assertTrue(CoopOptionsRegistry.isRegistered(key), key);
            assertEquals("true", CoopOptionsRegistry.require(key).defaultValue(), key + " is on by default");
        }
    }

    // ---- the state check's digest ------------------------------------------------------------------

    @Test
    void theStateCheckDigestMatchesOnceBothSidesHaveMerged() {
        FakeEngine host = new FakeEngine(true);
        host.abilities.addAll(List.of("transponder", "fracture_jump", "coop_ally"));
        host.systems.put("system_a", true);
        host.systems.put("system_b", false);
        FakeEngine guest = new FakeEngine(false);
        guest.abilities.addAll(List.of("transponder", "coop_follow"));
        guest.systems.put("system_a", false);
        guest.systems.put("system_b", true);
        CoopSharedKnowledge h = new CoopSharedKnowledge(host);
        CoopSharedKnowledge g = new CoopSharedKnowledge(guest);

        assertFalse(h.checkDigest().isEmpty());
        assertFalse(h.checkDigest().equals(g.checkDigest()), "before the exchange the two games differ");

        exchange(h, g);

        assertEquals(h.checkDigest(), g.checkDigest(), "the mod's own coop_ abilities are not compared");
    }

    @Test
    void theStateCheckDigestLeavesOutWhatMayRightlyDiffer() {
        FakeEngine me = new FakeEngine(true);
        CoopSharedKnowledge sync = new CoopSharedKnowledge(me);
        String before = sync.checkDigest();

        me.discovered.put("derelict_1", "derelict_ship");
        me.topography = 250;
        me.contacts.put("p1", new CoopSharedKnowledge.Contact("p1", "jangala", "Ana", "Bell", "FEMALE",
                "graphics/portraits/a.png", "hegemony", "spaceCommander", "baseCommander", "HIGH"));
        assertEquals(before, sync.checkDigest(), "discoveries, the bar and contacts are not compared");

        me.doctrine = new CoopSharedKnowledge.Doctrine(5, 1, 1, 3, 3, 2, 3, 2);
        assertFalse(before.equals(sync.checkDigest()), "the doctrine is");
        assertTrue(me.saved.isEmpty(), "reading the digest records nothing in the save");
    }

    @Test
    void theStateCheckDigestIsEmptyWithItsFourRulesOff() {
        FakeEngine me = new FakeEngine(true);
        me.off.addAll(List.of(CoopOptionsRegistry.SHARED_ABILITIES, CoopOptionsRegistry.SHARED_MAP_KNOWLEDGE,
                CoopOptionsRegistry.SHARED_FACTION_IDENTITY, CoopOptionsRegistry.SHARED_FLEET_DOCTRINE));

        assertEquals("", new CoopSharedKnowledge(me).checkDigest(), "not compared rather than compared empty");
    }

    // ---- helpers --------------------------------------------------------------------------------

    /** One send each way, the order a real session's first exchange has. */
    private static void exchange(CoopSharedKnowledge host, CoopSharedKnowledge guest) {
        String fromHost = host.localState().encode();
        String fromGuest = guest.localState().encode();
        guest.receive(fromHost);
        host.receive(fromGuest);
    }

    private static String body(Set<String> abilities, Set<String> systems, Map<String, String> discovered) {
        return new CoopSharedKnowledge.State(abilities, systems, discovered, null, null, null, null).encode();
    }

    private static String topo(long own, int cycles, int progress) {
        return new CoopSharedKnowledge.State(null, null, null,
                new CoopSharedKnowledge.Topography(own, cycles, progress), null, null, null).encode();
    }

    private static CoopSharedKnowledge.Identity look(String name) {
        return new CoopSharedKnowledge.Identity(name, "", "", "", "", "", "graphics/crest.png", "", 0, "");
    }

    /** A sector in miniature; everything the rules may touch, in plain collections. */
    static final class FakeEngine implements CoopSharedKnowledge.Engine {
        final boolean host;
        final Set<String> off = new LinkedHashSet<>();
        final Set<String> abilities = new LinkedHashSet<>();
        final Set<String> unknownAbilities = new LinkedHashSet<>();
        final List<String> learnCalls = new ArrayList<>();
        final Map<String, Boolean> systems = new LinkedHashMap<>();
        final Map<String, String> discoverable = new LinkedHashMap<>();
        final Map<String, String> discovered = new LinkedHashMap<>();
        int topography = -1;
        int topographyFills;
        CoopSharedKnowledge.Identity identity = look("");
        int identityWrites;
        CoopSharedKnowledge.Doctrine doctrine = new CoopSharedKnowledge.Doctrine(3, 2, 2, 3, 3, 2, 3, 2);
        int doctrineWrites;
        final Map<String, CoopSharedKnowledge.Contact> contacts = new LinkedHashMap<>();
        int addContactCalls;
        final Map<String, String> saved = new HashMap<>();
        final List<String> notices = new ArrayList<>();

        FakeEngine(boolean host) {
            this.host = host;
        }

        @Override public boolean ruleOn(String key) { return !off.contains(key); }
        @Override public boolean isHost() { return host; }
        @Override public Set<String> learnedAbilities() { return new LinkedHashSet<>(abilities); }

        @Override
        public String learnAbility(String abilityId) {
            learnCalls.add(abilityId);
            if (unknownAbilities.contains(abilityId) || !abilities.add(abilityId)) {
                return null;
            }
            return "fracture_jump".equals(abilityId) ? "Transverse Jump" : abilityId;
        }

        @Override
        public Set<String> enteredSystems() {
            Set<String> out = new LinkedHashSet<>();
            systems.forEach((id, entered) -> {
                if (entered) {
                    out.add(id);
                }
            });
            return out;
        }

        @Override
        public boolean markSystemEntered(String systemId) {
            Boolean entered = systems.get(systemId);
            if (entered == null || entered) {
                return false;
            }
            systems.put(systemId, true);
            return true;
        }

        @Override public Map<String, String> discoveredEntities() { return new LinkedHashMap<>(discovered); }

        @Override
        public boolean markDiscovered(String entityId, String customEntityType) {
            if (!customEntityType.equals(discoverable.get(entityId))) {
                return false;
            }
            discovered.put(entityId, discoverable.remove(entityId));
            return true;
        }

        @Override public int topographyProgress() { return topography; }
        @Override public int topographyMax() { return 1000; }

        @Override
        public int writeTopographyProgress(int progress) {
            if (progress >= 1000) {
                topographyFills++;
                topography = 300;
            } else {
                topography = Math.max(0, progress);
            }
            return topography;
        }

        @Override public CoopSharedKnowledge.Identity identity() { return identity; }

        @Override
        public void applyIdentity(CoopSharedKnowledge.Identity identity) {
            identityWrites++;
            this.identity = identity;
        }

        @Override public CoopSharedKnowledge.Doctrine doctrine() { return doctrine; }

        @Override
        public void applyDoctrine(CoopSharedKnowledge.Doctrine doctrine) {
            doctrineWrites++;
            this.doctrine = doctrine;
        }

        @Override public Map<String, CoopSharedKnowledge.Contact> developedContacts() { return new LinkedHashMap<>(contacts); }

        @Override
        public boolean addContact(CoopSharedKnowledge.Contact contact) {
            addContactCalls++;
            contacts.put(contact.personId(), contact);
            return true;
        }

        final List<String> updateCalls = new ArrayList<>();

        @Override
        public void updateContact(String personId, List<String> addTags, float rel) {
            updateCalls.add(personId + " " + addTags + " " + rel);
        }

        final List<String> dropCalls = new ArrayList<>();

        @Override
        public boolean dropContact(String personId) {
            dropCalls.add(personId);
            return contacts.remove(personId) != null;
        }

        @Override public String stored(String key) { return saved.get(key); }
        @Override public void store(String key, String value) { saved.put(key, value); }
        @Override public void notice(String line) { notices.add(line); }
    }
}
