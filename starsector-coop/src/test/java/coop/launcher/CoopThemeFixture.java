package coop.launcher;

import javax.swing.UIManager;

/**
 * Installs the launcher theme for a Swing layout test exactly as one real launch does.
 *
 * <p>{@link CoopTheme#install()} runs once per launcher process. It reads {@code defaultFont} and
 * puts it back one point larger through {@link UIManager#put}, which writes the developer-defaults
 * table; that table survives the look-and-feel reset inside the next {@code install()}. So every
 * {@code @BeforeEach} that installed the theme made the font one point larger than the last, and a
 * layout test's result depended on how many launcher tests had run before it in the same JVM
 * (#128: it passed alone on the Mac and failed the full suite). Clearing the override first makes
 * each test start from the look and feel's own font, the same font a real launch starts from.
 */
final class CoopThemeFixture {
    private CoopThemeFixture() {
    }

    /** Call on the event thread. Production keeps calling {@link CoopTheme#install()} directly. */
    static void installAsOnLaunch() {
        // A null value removes the key from the developer table, so the look and feel's own
        // defaultFont is what install() derives from.
        UIManager.put("defaultFont", null);
        CoopTheme.install();
    }
}
