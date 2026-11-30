package coop.net;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code NPC_FLEET_SET} wire form: a sector-sized set travels deflated so it cannot hold the TCP
 * stream for long, and a small one stays plain text.
 */
class CoopNpcFleetSetWireTest {

    @Test
    void aSmallSetTravelsAsPlainText() {
        String set = "fleet-a|hegemony|line one\nfleet-b|pirates|line \"two\"";
        CoopMessages.Message message = CoopMessages.npcFleetSet("session-a", 1L, 1000L, 2000L, set);

        Map<String, Object> payload = CoopMessages.decodePayload(roundTrip(message));

        assertFalse(payload.containsKey("setZ"));
        assertEquals(set, CoopMessages.npcFleetSetBody(payload));
        assertEquals(2000L, ((Number) payload.get("gameTimeMillis")).longValue());
    }

    @Test
    void aLargeSetTravelsDeflatedAndComesBackIdentical() {
        String set = sectorLikeSet(400);
        assertTrue(set.length() >= CoopMessages.NPC_SET_DEFLATE_MIN_CHARS);
        CoopMessages.Message message = CoopMessages.npcFleetSet("session-a", 7L, 1000L, 2000L, set);

        String wire = CoopMessages.encode(message);
        Map<String, Object> payload = CoopMessages.decodePayload(CoopMessages.decode(wire));

        assertTrue(payload.containsKey("setZ"));
        assertFalse(payload.containsKey("set"));
        assertEquals(set, CoopMessages.npcFleetSetBody(payload));
        assertEquals(2000L, ((Number) payload.get("gameTimeMillis")).longValue());
        // The plain form is at least as long as the set itself.
        assertTrue(wire.length() * 2 < set.length(),
                "deflated " + wire.length() + " B against a " + set.length() + " B set");
    }

    @Test
    void nonAsciiTextSurvivesTheDeflatedForm() {
        String set = sectorLikeSet(200) + "\nÅngström’s fleet|ünïcödé";
        CoopMessages.Message message = CoopMessages.npcFleetSet("session-a", 1L, 1000L, 2000L, set);

        assertEquals(set, CoopMessages.npcFleetSetBody(CoopMessages.decodePayload(roundTrip(message))));
    }

    @Test
    void aCorruptOrMislabelledDeflatedSetIsRefused() {
        String set = sectorLikeSet(200);
        Map<String, Object> good = CoopMessages.decodePayload(
                CoopMessages.npcFleetSet("session-a", 1L, 1000L, 2000L, set));
        long length = ((Number) good.get("setLen")).longValue();

        assertThrows(IllegalArgumentException.class, () -> CoopMessages.npcFleetSetBody(
                with(good, "setZ", "not base64 at all!")));
        assertThrows(IllegalArgumentException.class, () -> CoopMessages.npcFleetSetBody(
                with(good, "setZ", java.util.Base64.getEncoder().encodeToString(new byte[]{1, 2, 3, 4}))));
        assertThrows(IllegalArgumentException.class, () -> CoopMessages.npcFleetSetBody(
                with(good, "setLen", length - 1)), "a short declared length is not truncated to");
        assertThrows(IllegalArgumentException.class, () -> CoopMessages.npcFleetSetBody(
                with(good, "setLen", length + 1)));
        assertThrows(IllegalArgumentException.class, () -> CoopMessages.npcFleetSetBody(
                with(good, "setLen", (long) CoopMessages.NPC_SET_MAX_INFLATED_BYTES + 1L)));
        Map<String, Object> noLength = new HashMap<>(good);
        noLength.remove("setLen");
        assertThrows(IllegalArgumentException.class, () -> CoopMessages.npcFleetSetBody(noLength));
    }

    /**
     * Fork #99: the declared length no longer sizes the allocation. A few junk bytes claiming 32 MB
     * are refused outright (deflate cannot expand that far), and a real stream that over-declares
     * allocates only about what it inflates to before the length check refuses it.
     */
    @Test
    void aDeclaredLengthIsNotAllocatedBeforeTheBytesInflate() {
        IllegalArgumentException junk = assertThrows(IllegalArgumentException.class,
                () -> CoopMessages.npcFleetSetBody(Map.of("setZ", "AAAA", "setLen", 33_554_432L)));
        assertTrue(junk.getMessage().contains("cannot inflate"), junk.getMessage());

        String set = sectorLikeSet(200);
        Map<String, Object> good = CoopMessages.decodePayload(
                CoopMessages.npcFleetSet("session-a", 1L, 1000L, 2000L, set));
        long actual = ((Number) good.get("setLen")).longValue();
        long packed = java.util.Base64.getDecoder().decode(String.valueOf(good.get("setZ"))).length;
        long claimed = Math.min(packed * 1000L, CoopMessages.NPC_SET_MAX_INFLATED_BYTES);
        assertTrue(claimed > actual * 4L, "the test needs a real over-declaration");

        assertThrows(IllegalArgumentException.class,
                () -> CoopMessages.npcFleetSetBody(with(good, "setLen", claimed)));
        assertTrue(CoopMessages.lastInflateBufferBytesForTest
                        <= 2L * Math.max(actual, CoopMessages.NPC_SET_INFLATE_START_BYTES),
                "sized from the inflated bytes (" + actual + "), not the claim (" + claimed + "): "
                        + CoopMessages.lastInflateBufferBytesForTest);

        // And the honest length still round-trips.
        assertEquals(set, CoopMessages.npcFleetSetBody(good));
    }

    @Test
    void aMissingSetReadsAsEmpty() {
        assertEquals("", CoopMessages.npcFleetSetBody(Map.of("gameTimeMillis", 1L)));
    }

    private static CoopMessages.Message roundTrip(CoopMessages.Message message) {
        return CoopMessages.decode(CoopMessages.encode(message));
    }

    private static Map<String, Object> with(Map<String, Object> payload, String key, Object value) {
        Map<String, Object> copy = new HashMap<>(payload);
        copy.put(key, value);
        return copy;
    }

    /** Fleet-set-shaped text: repeated vocabulary with random ids and numbers, as a sector has. */
    private static String sectorLikeSet(int fleets) {
        Random random = new Random(42);
        String[] factions = {"hegemony", "tritachyon", "pirates", "luddic_church", "independent"};
        String[] hulls = {"lasher", "wolf", "hammerhead", "eagle", "dominator", "onslaught", "buffalo"};
        StringBuilder out = new StringBuilder();
        for (int f = 0; f < fleets; f++) {
            out.append(Integer.toHexString(random.nextInt())).append('|')
                    .append(factions[random.nextInt(factions.length)]).append("|Patrol ")
                    .append(random.nextInt(9999)).append('|').append(random.nextFloat() * 40000f)
                    .append('|').append(random.nextFloat() * 40000f);
            for (int s = 0; s < 6; s++) {
                String hull = hulls[random.nextInt(hulls.length)];
                out.append(";").append(Long.toHexString(random.nextLong())).append(',').append(hull)
                        .append(',').append(hull).append("_Standard,").append(random.nextFloat());
            }
            out.append('\n');
        }
        return out.toString();
    }
}
