package coop.time;

/** Stands in for RC9's StarfarerSettings accessors (no field named {@code class} is possible in Java source). */
public final class CoopFastForwardToggleFake {
    static boolean flag;
    private CoopFastForwardToggleFake() { }
    public static boolean Oo0000() { return flag; }
    public static void ö00000(boolean value) { flag = value; }
    /** A decoy with the getter's shape: binding it would flip some other setting. */
    public static boolean OO0000() { return true; }
}
