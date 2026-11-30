package coop.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Font;
import java.awt.GraphicsEnvironment;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.Test;

/** The layout tests' theme fixture must give every test the same font, however many ran before. */
class CoopThemeFixtureTest {

    @Test
    void installingTheThemeForEachTestDoesNotGrowTheFont() throws Exception {
        // Same gate as the layout tests that use the fixture: a headless run leaves the JVM's look
        // and feel alone.
        assumeFalse(GraphicsEnvironment.isHeadless(), "Runs where the Swing layout tests run");
        Font[] sizes = new Font[3];
        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < sizes.length; i++) {
                CoopThemeFixture.installAsOnLaunch();
                sizes[i] = UIManager.getFont("defaultFont");
            }
        });
        assertEquals(sizes[0].getSize2D(), sizes[1].getSize2D());
        assertEquals(sizes[0].getSize2D(), sizes[2].getSize2D());
    }
}
