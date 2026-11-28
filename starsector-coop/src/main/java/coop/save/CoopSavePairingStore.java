package coop.save;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignClockAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import coop.util.CoopLog;

import java.util.UUID;

/**
 * The engine side of {@link CoopSavePairing}: reads and writes the pair tag in the loaded sector's
 * persistent data, and formats campaign dates. Total: every call is wrapped, and a store that cannot
 * reach the engine reads as "no tag", which the pairing check treats as a save from before tags.
 */
public final class CoopSavePairingStore {

    private CoopSavePairingStore() {
    }

    /** This game's stamp right now. */
    public static CoopSavePairing.Stamp current() {
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null) {
                return CoopSavePairing.Stamp.none(0L);
            }
            return CoopSavePairing.fromPersistentData(sector.getPersistentData(), clockNow(sector));
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSavePairingStore.class, "Coop could not read this game's save pair tag", ex);
            return CoopSavePairing.Stamp.none(0L);
        }
    }

    /**
     * Host, just before a save is written: a fresh tag goes into the sector, so it is inside the
     * file, unless the clock has not moved since the current one was minted
     * ({@link CoopSavePairing#reusableTag}). Returns the tag, or {@code ""} when nothing could be
     * written.
     */
    public static String mintIntoCurrentSector() {
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null) {
                return "";
            }
            long clock = clockNow(sector);
            String kept = CoopSavePairing.reusableTag(
                    CoopSavePairing.fromPersistentData(sector.getPersistentData(), clock));
            if (!kept.isEmpty()) {
                CoopLog.info(CoopSavePairingStore.class, "Coop save pair tag kept for this save (the clock"
                        + " has not moved since it was minted): " + kept);
                return kept;
            }
            String tag = CoopSavePairing.mintTag(clock, UUID.randomUUID().getLeastSignificantBits());
            CoopSavePairing.writePersistentData(sector.getPersistentData(), tag, clock);
            CoopLog.info(CoopSavePairingStore.class, "Coop save pair tag minted for this save: " + tag);
            return tag;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSavePairingStore.class, "Coop could not write a save pair tag", ex);
            return "";
        }
    }

    /** Guest, just before its coordinated autosave: the host's tag goes into this save. */
    public static void adoptIntoCurrentSector(String tag, long tagClock) {
        if (tag == null || tag.trim().isEmpty()) {
            return;
        }
        try {
            SectorAPI sector = Global.getSector();
            if (sector != null) {
                CoopSavePairing.writePersistentData(sector.getPersistentData(), tag, tagClock);
                CoopLog.info(CoopSavePairingStore.class, "Coop coordinated autosave carries the host's"
                        + " save pair tag " + tag.trim());
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSavePairingStore.class, "Coop could not adopt the host's save pair tag", ex);
        }
    }

    /** The game's own date text for a campaign timestamp ("c206.3.12" style), or {@code ""}. */
    public static String formatDate(long timestamp) {
        try {
            SectorAPI sector = Global.getSector();
            CampaignClockAPI clock = sector == null ? null : sector.getClock();
            if (clock == null || timestamp <= 0L) {
                return "";
            }
            String text = clock.createClock(timestamp).getDateString();
            return text == null ? "" : text.trim();
        } catch (RuntimeException | LinkageError ex) {
            return "";
        }
    }

    private static long clockNow(SectorAPI sector) {
        CampaignClockAPI clock = sector.getClock();
        return clock == null ? 0L : clock.getTimestamp();
    }
}
