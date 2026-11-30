package coop.save;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import coop.util.CoopLog;

import java.util.Map;

/**
 * Holds the most recent {@link CoopGuestSnapshot} the host received, and writes it into the host
 * save (Phase 16).
 *
 * <p>Static, because the write happens from {@code CoopModPlugin.beforeGameSave()} — a
 * {@code ModPlugin} callback with no handle on the campaign pump — the same arrangement
 * {@code CoopFullFidelitySystemDriver.beginSave()} uses for the same reason.
 *
 * <p><b>{@link #PERSISTENT_KEY} is write-only in v1, by decision (2026-06-10).</b> Nothing reads it
 * back. It is the raw material for recovering a guest who loses their save: the fleet, cargo,
 * credits and officers the host last saw. Documented in {@code README_DEV.md} so a later audit does
 * not flag it as dead state and delete it.
 *
 * <p><b>Issue #114:</b> the held copy ({@link #latest()}), never the saved one, is what the host
 * offers a guest that rejoins after a crash ({@link CoopGuestRestore}). {@link #SAVED_AT_KEY} is the
 * wall-clock stamp every save carries so the guest can tell whether that copy is newer than the save
 * it loaded.
 */
public final class CoopGuestSnapshotStore {

    /** The sector persistent-data key holding the guest's snapshot inside the host save. */
    public static final String PERSISTENT_KEY = "coop.guestFleetSnapshot";
    /** Issue #114: sector persistent data, this machine's wall clock when the save was written. */
    public static final String SAVED_AT_KEY = "coop.savedAtMillis";

    private static volatile CoopGuestSnapshot latest;

    private CoopGuestSnapshotStore() {
    }

    /** Host: record the guest state that arrived on the wire. Latest wins; there is no history. */
    public static void publish(CoopGuestSnapshot snapshot) {
        latest = snapshot;
    }

    /** The snapshot that would be embedded by the next save, or null when none has arrived. */
    public static CoopGuestSnapshot latest() {
        return latest;
    }

    /**
     * Drops the held snapshot (game load, session end). Deliberately does <em>not</em> remove the key
     * from any save: a stale guest snapshot in an old save is exactly the recovery material this
     * exists for, and clearing it would throw away the only copy.
     */
    public static void clear() {
        latest = null;
    }

    /**
     * Writes the held snapshot into {@code persistentData} under {@link #PERSISTENT_KEY}. A missing
     * snapshot leaves whatever is already stored alone — an older snapshot beats none at all.
     *
     * @return true when a snapshot was written.
     */
    public static boolean writeInto(Map<String, Object> persistentData) {
        CoopGuestSnapshot snapshot = latest;
        if (persistentData == null || snapshot == null) {
            return false;
        }
        persistentData.put(PERSISTENT_KEY, snapshot);
        return true;
    }

    /** Issue #114: writes {@code nowMillis} under {@link #SAVED_AT_KEY}. */
    public static void stampSaveTime(Map<String, Object> persistentData, long nowMillis) {
        if (persistentData != null) {
            persistentData.put(SAVED_AT_KEY, Long.valueOf(nowMillis));
        }
    }

    /** Issue #114: the {@link #SAVED_AT_KEY} stamp of the loaded game, or 0 without one. */
    public static long savedAtMillis(Map<String, Object> persistentData) {
        Object value = persistentData == null ? null : persistentData.get(SAVED_AT_KEY);
        return value instanceof Number number ? number.longValue() : 0L;
    }

    /** Engine-facing {@link #stampSaveTime}, for {@code beforeGameSave()}. Never throws. */
    public static void stampSaveTimeIntoCurrentSector() {
        try {
            SectorAPI sector = Global.getSector();
            if (sector != null) {
                stampSaveTime(sector.getPersistentData(), System.currentTimeMillis());
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopGuestSnapshotStore.class, "Failed to stamp the save time", ex);
        }
    }

    /** Engine-facing {@link #savedAtMillis}; 0 when it cannot be read. Never throws. */
    public static long loadedSaveTimeOfCurrentSector() {
        try {
            SectorAPI sector = Global.getSector();
            return sector == null ? 0L : savedAtMillis(sector.getPersistentData());
        } catch (RuntimeException | LinkageError ex) {
            return 0L;
        }
    }

    /**
     * Engine-facing form for {@code CoopModPlugin.beforeGameSave()}. Never throws: a snapshot that
     * cannot be embedded must not be able to fail the player's save.
     */
    public static void writeIntoCurrentSector() {
        try {
            CoopGuestSnapshot snapshot = latest;
            if (snapshot == null) {
                return;
            }
            SectorAPI sector = Global.getSector();
            if (sector == null) {
                return;
            }
            if (writeInto(sector.getPersistentData())) {
                CoopLog.info(CoopGuestSnapshotStore.class, "Coop embedded the guest snapshot in this"
                        + " save under " + PERSISTENT_KEY + ": " + snapshot.summary());
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopGuestSnapshotStore.class,
                    "Failed to embed the coop guest snapshot in the save", ex);
        }
    }
}
