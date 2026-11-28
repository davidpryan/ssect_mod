package coop.compat.nex;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import coop.util.CoopLog;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;

/**
 * The only place coop calls into Nexerelin, without linking against it: the class is looked up by
 * name through the game's script class loader and the method through {@link MethodHandles} (the
 * script sandbox refuses {@code java.lang.reflect}). Every call fails closed: when Nexerelin is not
 * enabled, or its signature moved, the caller falls back to the generic path and the log says why
 * once.
 *
 * <p>Pinned against Nexerelin 0.12.3 (master 5d9e073), {@code exerelin.campaign.SectorManager}:
 * {@code public static void transferMarket(MarketAPI market, FactionAPI newOwner, FactionAPI oldOwner,
 * boolean playerInvolved, boolean isCapture, List<String> factionsToNotify, float repChangeStrength,
 * boolean silent)}.
 */
public final class CoopNexBridge {

    /** Nexerelin's mod id in {@code mod_info.json}. */
    public static final String MOD_ID = "nexerelin";

    static final String SECTOR_MANAGER = "exerelin.campaign.SectorManager";

    private static MethodHandle transferMarket;
    private static boolean resolved;

    private CoopNexBridge() {
    }

    /** Whether Nexerelin is enabled in this game. False when the game cannot say. */
    public static boolean nexEnabled() {
        try {
            return Global.getSettings() != null && Global.getSettings().getModManager() != null
                    && Global.getSettings().getModManager().isModEnabled(MOD_ID);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /** A class from the mods' class loader, or {@code null}. */
    static Class<?> findClass(String fqcn) {
        try {
            ClassLoader loader = Global.getSettings() == null ? null : Global.getSettings().getScriptClassLoader();
            if (loader == null) {
                loader = CoopNexBridge.class.getClassLoader();
            }
            return Class.forName(fqcn, false, loader);
        } catch (ClassNotFoundException | RuntimeException | LinkageError ex) {
            return null;
        }
    }

    private static synchronized MethodHandle transferHandle() {
        if (resolved) {
            return transferMarket;
        }
        resolved = true;
        if (!nexEnabled()) {
            return null;
        }
        Class<?> sectorManager = findClass(SECTOR_MANAGER);
        if (sectorManager == null) {
            CoopLog.warn(CoopNexBridge.class, "Coop: Nexerelin is enabled but " + SECTOR_MANAGER
                    + " was not found; market transfers use the generic path");
            return null;
        }
        try {
            transferMarket = MethodHandles.publicLookup().findStatic(sectorManager, "transferMarket",
                    MethodType.methodType(void.class, MarketAPI.class, FactionAPI.class, FactionAPI.class,
                            boolean.class, boolean.class, List.class, float.class, boolean.class));
            CoopLog.info(CoopNexBridge.class, "Coop: market transfers go through Nexerelin's"
                    + " SectorManager.transferMarket");
        } catch (NoSuchMethodException | IllegalAccessException | RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexBridge.class, "Coop: Nexerelin's SectorManager.transferMarket signature"
                    + " is not the pinned one; market transfers use the generic path", ex);
            transferMarket = null;
        }
        return transferMarket;
    }

    /**
     * Gives a market to a faction through Nexerelin's own transfer, so its submarkets, station,
     * admin, tariffs and listeners all follow. Returns false (and does nothing) when that is not
     * available or it threw, so the caller can fall back.
     *
     * @param playerInvolved true only for a capture a player made; Nexerelin then records it as the
     *                       player's (stats, the 60-day recently-captured flag)
     * @param isCapture      true makes Nexerelin treat it as a conquest (rebellion roll, stability
     *                       timeout, credits lost on a player market). Only the host passes true.
     * @param silent         true suppresses Nexerelin's transfer intel
     */
    public static boolean transferMarket(MarketAPI market, FactionAPI newOwner, FactionAPI oldOwner,
                                         boolean playerInvolved, boolean isCapture, boolean silent) {
        MethodHandle handle = transferHandle();
        if (handle == null || market == null || newOwner == null || oldOwner == null) {
            return false;
        }
        try {
            // Rep change strength 0 and nobody to notify: a guest's own capture already reported its
            // reputation changes through GUEST_REP_DELTA, and the guest never applies any.
            handle.invoke(market, newOwner, oldOwner, playerInvolved, isCapture,
                    new ArrayList<String>(), 0f, silent);
            return true;
        } catch (Throwable ex) {
            CoopLog.warn(CoopNexBridge.class, "Coop: Nexerelin's transferMarket threw for "
                    + market.getId() + "; falling back to the generic transfer", ex);
            return false;
        }
    }

    /** Forget the resolved handle (tests). */
    static synchronized void resetForTest() {
        resolved = false;
        transferMarket = null;
    }
}
