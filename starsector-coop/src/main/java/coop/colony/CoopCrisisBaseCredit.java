package coop.colony;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathBaseIntel;
import com.fs.starfarer.api.impl.campaign.intel.bases.PirateBaseIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.HAPatherBaseDestroyedFactor;
import com.fs.starfarer.api.impl.campaign.intel.events.HAPirateBaseDestroyedFactor;
import com.fs.starfarer.api.impl.campaign.intel.events.HostileActivityEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.StandardLuddicPathActivityCause2;
import com.fs.starfarer.api.impl.campaign.rulecmd.HA_CMD;
import com.fs.starfarer.api.util.Misc;
import coop.util.CoopLog;

/**
 * Fork issue #110: a base the guest destroyed lowers the host's colony crisis meter, as vanilla does
 * for a base the host destroys.
 *
 * <p>Vanilla adds {@code HAPirateBaseDestroyedFactor} / {@code HAPatherBaseDestroyedFactor} only in
 * {@code HostileActivityEventIntel.reportBattleOccurred}, for a battle in the host player's current
 * system. A guest's kill reaches the host as {@code WORLD_DELTA(BASE_DESTROYED)} and runs the base's
 * own kill path ({@code CoopBaseAuthority}), which never reports a battle, so the meter never heard.
 * This computes the same points the same way, with the base's own system, and adds the factor.
 *
 * <p>Two halves: {@link #assess} runs <em>before</em> the base ends, because vanilla's pirate test
 * ({@code HA_CMD.baseInvolved}: the base still supports activity at a player colony) reads the live
 * base, and {@link #apply} runs after the kill landed. The point formulas are pure and unit-tested.
 */
public final class CoopCrisisBaseCredit {

    private CoopCrisisBaseCredit() {
    }

    /** What the kill is worth on the meter; {@link #NONE} when nothing. */
    public record Credit(int points, boolean pather) {
        public static final Credit NONE = new Credit(0, false);

        public boolean any() {
            return points < 0;
        }
    }

    /**
     * Vanilla's pirate-base points: {@code -HA_pirateBase[tier]}, tier clamped to 0..4, and nothing
     * when the base supports no activity at a player colony.
     */
    public static int pirateBasePoints(int tierOrdinal, boolean involved, int[] table) {
        if (!involved || table == null || table.length == 0) {
            return 0;
        }
        int tier = Math.max(0, Math.min(4, tierOrdinal));
        tier = Math.min(tier, table.length - 1);
        return -1 * table[tier];
    }

    /**
     * Vanilla's Pather-base points: nothing without Pather interest in the player's systems, else
     * {@code -min(max, flat + perCell * round(activeCells))}.
     */
    public static int patherBasePoints(float totalInterest, float activeCells, int flat, int perCell, int max) {
        if (totalInterest <= 0f) {
            return 0;
        }
        return -1 * Math.min(max, flat + perCell * Math.round(activeCells));
    }

    /** Host, before the base's kill path runs. Never throws. */
    public static Credit assess(Object base) {
        try {
            HostileActivityEventIntel meter = HostileActivityEventIntel.get();
            if (meter == null || meter.isEnded() || meter.isEnding()) {
                return Credit.NONE;
            }
            if (base instanceof PirateBaseIntel pirate) {
                StarSystemAPI system = pirate.getSystem();
                int[] table = new int[5];
                for (int i = 0; i < table.length; i++) {
                    table[i] = Global.getSettings().getIntFromArray("HA_pirateBase", i);
                }
                int tier = pirate.getTier() == null ? 0 : pirate.getTier().ordinal();
                return new Credit(pirateBasePoints(tier, HA_CMD.baseInvolved(system, pirate), table), false);
            }
            if (base instanceof LuddicPathBaseIntel) {
                float totalInterest = 0f;
                float activeCells = 0f;
                for (StarSystemAPI system : Misc.getPlayerSystems(false)) {
                    totalInterest += StandardLuddicPathActivityCause2.getPatherInterest(system, 0f, 0f, 1f);
                    activeCells += StandardLuddicPathActivityCause2.getPatherInterest(system, 0f, 0f, 1f, true);
                }
                return new Credit(patherBasePoints(totalInterest, activeCells,
                        Global.getSettings().getInt("HA_patherBaseFlat"),
                        Global.getSettings().getInt("HA_patherBasePerActiveCell"),
                        Global.getSettings().getInt("HA_patherBaseMax")), true);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCrisisBaseCredit.class, "Coop could not work out the crisis credit for a partner's base kill", ex);
        }
        return Credit.NONE;
    }

    /** Host, after the kill landed: adds the factor. Returns whether it was added. Never throws. */
    public static boolean apply(Credit credit, String baseName) {
        if (credit == null || !credit.any()) {
            return false;
        }
        try {
            HostileActivityEventIntel meter = HostileActivityEventIntel.get();
            if (meter == null || meter.isEnded() || meter.isEnding()) {
                return false;
            }
            meter.addFactor(credit.pather() ? new HAPatherBaseDestroyedFactor(credit.points())
                    : new HAPirateBaseDestroyedFactor(credit.points()));
            CoopLog.info(CoopCrisisBaseCredit.class, "Coop partner's base kill " + baseName
                    + " lowered the colony crisis meter by " + (-credit.points()));
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCrisisBaseCredit.class, "Coop could not credit the colony crisis meter for " + baseName, ex);
            return false;
        }
    }
}
