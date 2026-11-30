package coop.ambient;

import coop.ambient.CoopDistressBridge.Call;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** #93: the host's record of the distress calls it rolled around the guest. */
class CoopDistressBridgeTest {

    @Test
    void aRecordRoundTripsInOrder() {
        String encoded = CoopDistressBridge.encode(List.of(new Call("sys_a", 5L), new Call("Gamma Pegasi", -7L)));
        assertEquals("sys_a@5,Gamma Pegasi@-7", encoded);
        assertEquals(List.of(new Call("sys_a", 5L), new Call("Gamma Pegasi", -7L)), CoopDistressBridge.decode(encoded));
        assertEquals("sys_a@5", new Call("sys_a", 5L).id());
    }

    @Test
    void decodingIsLenientAndCollapsesDuplicates() {
        assertEquals(List.of(), CoopDistressBridge.decode(null));
        assertEquals(List.of(), CoopDistressBridge.decode(""));
        assertEquals(List.of(new Call("a", 1L), new Call("b", 2L)),
                CoopDistressBridge.decode("a@1,,@3,c@,d@x,a@1,b@2,noat"));
    }

    @Test
    void appendAddsTheCallAndPrunesExpiredOnes() {
        String encoded = CoopDistressBridge.append("", "a", 1L, ts -> false);
        encoded = CoopDistressBridge.append(encoded, "b", 2L, ts -> false);
        assertEquals("a@1,b@2", encoded);
        assertEquals("b@2,c@3", CoopDistressBridge.append(encoded, "c", 3L, ts -> ts < 2L));
        assertEquals("a@1,b@2", CoopDistressBridge.append(encoded, "a", 1L, ts -> false), "the same call once");
    }

    @Test
    void anUnsafeSystemIdIsNeverRecorded() {
        assertEquals("a@1", CoopDistressBridge.append("a@1", "x,y", 2L, ts -> false));
        assertEquals("a@1", CoopDistressBridge.append("a@1", "x@y", 2L, ts -> false));
        assertEquals("a@1", CoopDistressBridge.append("a@1", "", 2L, ts -> false));
        assertEquals("a@1", CoopDistressBridge.append("a@1", null, 2L, ts -> false));
        assertEquals("a@1", CoopDistressBridge.append("a@1", "x".repeat(129), 2L, ts -> false));
    }

    @Test
    void theRecordIsBoundedOldestFirst() {
        String encoded = "";
        for (int i = 0; i < CoopDistressBridge.MAX_CALLS + 5; i++) {
            encoded = CoopDistressBridge.append(encoded, "s" + i, i, ts -> false);
        }
        List<Call> calls = CoopDistressBridge.decode(encoded);
        assertEquals(CoopDistressBridge.MAX_CALLS, calls.size());
        assertEquals("s5", calls.get(0).systemId());
    }

    @Test
    void pruneDropsOnlyExpiredCalls() {
        assertEquals("b@20", CoopDistressBridge.prune("a@10,b@20", ts -> ts < 15L));
        assertEquals("a@10,b@20", CoopDistressBridge.prune("a@10,b@20", null));
        assertEquals("", CoopDistressBridge.prune("a@10", ts -> true));
    }
}
