package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointStanceBookTest {

    @Test
    void remembersTheFirstOriginalIncludingNull() {
        JointStanceBook book = new JointStanceBook();
        assertEquals("aggressive", book.change("p:x", null, "aggressive"));
        assertEquals("cautious", book.change("p:x", "aggressive", "cautious"));
        assertEquals("cautious", book.stanceOf("p:x"));
        assertNull(book.change("p:x", "cautious", ""));
        assertEquals("", book.stanceOf("p:x"));
        assertEquals("timid", book.change("p:y", "steady", "timid"));
        Map<String, String> restore = book.restoreAll();
        assertTrue(restore.containsKey("p:x"));
        assertNull(restore.get("p:x"));
        assertEquals("steady", restore.get("p:y"));
        assertTrue(book.isEmpty());
    }
}
