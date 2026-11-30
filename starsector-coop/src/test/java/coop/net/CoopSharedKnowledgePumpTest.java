package coop.net;

import coop.campaign.CoopSharedKnowledge;
import coop.testing.RecordingNetService;
import coop.testing.TestSessions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Archon track shared knowledge on the wire: the pump sends {@code KNOWLEDGE_SET} once a session is
 * live, and applies one that arrives. The merge rules themselves are {@code CoopSharedKnowledgeTest}.
 */
class CoopSharedKnowledgePumpTest {

    @Test
    void theHostSendsItsKnowledgeOnceTheSessionIsLive() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        AtomicLong now = new AtomicLong(1_000L);
        CoopNetPump pump = new CoopNetPump(service, TestSessions.activeHostSession(), now::get);
        MiniEngine engine = new MiniEngine(true);
        engine.abilities.add("fracture_jump");
        pump.installSharedKnowledgeForTest(new CoopSharedKnowledge(engine));

        pump.advance(0f);

        List<CoopMessages.Message> sets = service.sent.stream()
                .filter(m -> m.type() == CoopMessages.Type.KNOWLEDGE_SET).toList();
        assertEquals(1, sets.size(), "one whole state at the session's start");
        assertEquals("session-a", sets.get(0).sessionId());
        String body = CoopMessages.parseBody(sets.get(0));
        assertTrue(body.startsWith(CoopSharedKnowledge.HEADER), body);
        assertTrue(body.contains("fracture_jump"), body);
    }

    @Test
    void theGuestLearnsWhatArrivesInAKnowledgeSet() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        AtomicLong now = new AtomicLong(1_000L);
        CoopNetPump pump = new CoopNetPump(service, TestSessions.activeGuestSession(), now::get);
        MiniEngine engine = new MiniEngine(false);
        pump.installSharedKnowledgeForTest(new CoopSharedKnowledge(engine));
        String hostBody = new CoopSharedKnowledge.State(Set.of("fracture_jump"), null, null, null, null,
                null, null).encode();
        service.inbound.add(CoopMessages.bodyMessage(CoopMessages.Type.KNOWLEDGE_SET,
                "session-a", 5L, 1_000L, hostBody));

        pump.advance(0f);

        assertEquals(List.of("fracture_jump"), engine.learned);
        assertTrue(engine.abilities.contains("fracture_jump"));
    }

    /** Only abilities; every other part reads as absent. */
    private static final class MiniEngine implements CoopSharedKnowledge.Engine {
        final boolean host;
        final Set<String> abilities = new LinkedHashSet<>();
        final List<String> learned = new ArrayList<>();
        final Map<String, String> saved = new LinkedHashMap<>();

        MiniEngine(boolean host) {
            this.host = host;
        }

        @Override public boolean ruleOn(String key) { return true; }
        @Override public boolean isHost() { return host; }
        @Override public Set<String> learnedAbilities() { return new LinkedHashSet<>(abilities); }

        @Override
        public String learnAbility(String abilityId) {
            learned.add(abilityId);
            return abilities.add(abilityId) ? abilityId : null;
        }

        @Override public Set<String> enteredSystems() { return Set.of(); }
        @Override public boolean markSystemEntered(String systemId) { return false; }
        @Override public Map<String, String> discoveredEntities() { return Map.of(); }
        @Override public boolean markDiscovered(String entityId, String type) { return false; }
        @Override public int topographyProgress() { return -1; }
        @Override public int topographyMax() { return 1000; }
        @Override public int writeTopographyProgress(int progress) { return -1; }
        @Override public CoopSharedKnowledge.Identity identity() { return null; }
        @Override public void applyIdentity(CoopSharedKnowledge.Identity identity) { }
        @Override public CoopSharedKnowledge.Doctrine doctrine() { return null; }
        @Override public void applyDoctrine(CoopSharedKnowledge.Doctrine doctrine) { }
        @Override public Map<String, CoopSharedKnowledge.Contact> developedContacts() { return Map.of(); }
        @Override public boolean addContact(CoopSharedKnowledge.Contact contact) { return false; }
        @Override public void updateContact(String personId, List<String> addTags, float rel) { }
        @Override public String stored(String key) { return saved.get(key); }
        @Override public void store(String key, String value) { saved.put(key, value); }
        @Override public void notice(String line) { }
    }
}
