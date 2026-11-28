package coop.joint;

import java.util.Locale;

/**
 * Which kind of keyboard the default order keys are laid out for: the computer the game runs on.
 * A Mac keyboard has no Right Ctrl, numpad, Insert, Home or Page Up, so a Mac gets Right Option as
 * the modifier name and extra fighter keys it has. Both modifiers work everywhere (see
 * {@link JointKeyBindings#modifiersFor}), so a partner typing on a Mac over Parsec into a PC, or on a
 * PC into a Mac, is covered either way.
 */
public enum JointPlatform {
    MAC,
    PC;

    /** From a {@code os.name} value; anything that is not macOS reads as a PC (Windows, Linux). */
    public static JointPlatform of(String osName) {
        if (osName == null) {
            return PC;
        }
        String os = osName.toLowerCase(Locale.ROOT);
        return os.startsWith("mac") || os.contains("os x") || os.contains("darwin") ? MAC : PC;
    }

    /** The computer this game runs on. */
    public static JointPlatform current() {
        try {
            return of(System.getProperty("os.name"));
        } catch (RuntimeException | LinkageError ex) {
            return PC;
        }
    }

    /** What the default modifier is called on this kind of keyboard. */
    public String modifierName() {
        return this == MAC ? "Right Option" : "Right Ctrl";
    }
}
