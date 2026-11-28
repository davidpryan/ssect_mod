package coop.campaign;

/** Lets tests outside this package clear the process-wide "treasury running" flag. */
public final class CoopSharedTreasuryTestAccess {

    private CoopSharedTreasuryTestAccess() {
    }

    public static void stop() {
        CoopSharedTreasury.setRunning(false);
    }
}
