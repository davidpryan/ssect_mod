package coop.combat;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import coop.util.CoopLog;
import org.lwjgl.util.vector.Vector2f;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Issue #51: the engine half of {@link CoopPartnerBattleAllyHold} on the host. Holding a real fleet
 * means: put it back where it was when the guest's battle began, zero its velocity, keep the
 * {@code noEngaging} fader up, and keep it out of the host's own battle pull-in with
 * {@code FLEET_IGNORES_OTHER_FLEETS}.
 *
 * <p><b>Save-safe.</b> These are real, saved fleets. Both memory writes carry a one-day expiry and are
 * refreshed every frame of the hold, so a save taken mid-hold, or a session that dies without a
 * release, leaves nothing behind for longer than a day of game time. The ignore flag is only put back
 * off on release if this hold is what set it ({@link #HELD_FLAG} marks that), so a fleet that carried
 * it before keeps it.
 */
public final class CoopHeldFleetPinner implements CoopPartnerBattleAllyHold.Pinner {

    /** Marks a fleet whose {@code FLEET_IGNORES_OTHER_FLEETS} this hold wrote. */
    public static final String HELD_FLAG = "$coopHeldForPartnerBattle";
    static final float EXPIRE_DAYS = 1f;

    private record Spot(CampaignFleetAPI fleet, float x, float y, boolean wroteIgnore) {
    }

    private final Supplier<SectorAPI> sector;
    private final Map<String, Spot> spots = new HashMap<>();

    public CoopHeldFleetPinner(Supplier<SectorAPI> sector) {
        this.sector = sector;
    }

    @Override
    public void capture(String coopFleetId) {
        try {
            CampaignFleetAPI fleet = find(coopFleetId);
            if (fleet == null) {
                CoopLog.info(CoopHeldFleetPinner.class, "Coop hold: host fleet " + coopFleetId
                        + " not found; nothing to hold");
                return;
            }
            MemoryAPI memory = fleet.getMemoryWithoutUpdate();
            boolean hadIgnore = memory.getBoolean(MemFlags.FLEET_IGNORES_OTHER_FLEETS)
                    && !memory.getBoolean(HELD_FLAG);
            Vector2f at = fleet.getLocation();
            spots.put(coopFleetId, new Spot(fleet, at.x, at.y, !hadIgnore));
            pin(coopFleetId);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopHeldFleetPinner.class, "Coop hold: capture failed for " + coopFleetId, ex);
        }
    }

    @Override
    public void pin(String coopFleetId) {
        Spot spot = spots.get(coopFleetId);
        if (spot == null) {
            return;
        }
        try {
            CampaignFleetAPI fleet = spot.fleet();
            if (!fleet.isAlive()) {
                return;
            }
            fleet.setLocation(spot.x(), spot.y());
            Vector2f velocity = fleet.getVelocity();
            if (velocity != null) {
                velocity.set(0f, 0f);
            }
            fleet.setNoEngaging(1f);
            MemoryAPI memory = fleet.getMemoryWithoutUpdate();
            if (spot.wroteIgnore()) {
                memory.set(MemFlags.FLEET_IGNORES_OTHER_FLEETS, true, EXPIRE_DAYS);
                memory.set(HELD_FLAG, true, EXPIRE_DAYS);
            }
        } catch (RuntimeException | LinkageError ex) {
            // hot path: a fleet that cannot be pinned this frame is pinned the next
        }
    }

    @Override
    public void release(String coopFleetId) {
        Spot spot = spots.remove(coopFleetId);
        if (spot == null) {
            return;
        }
        try {
            MemoryAPI memory = spot.fleet().getMemoryWithoutUpdate();
            if (spot.wroteIgnore() && memory.getBoolean(HELD_FLAG)) {
                memory.unset(MemFlags.FLEET_IGNORES_OTHER_FLEETS);
                memory.unset(HELD_FLAG);
            }
            spot.fleet().setNoEngaging(0f);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopHeldFleetPinner.class, "Coop hold: release failed for " + coopFleetId, ex);
        }
    }

    /** The host's own fleets: the engine id is the {@code coopFleetId} the NPC set is keyed on. */
    private CampaignFleetAPI find(String coopFleetId) {
        SectorAPI s = sector.get();
        if (s == null) {
            return null;
        }
        for (LocationAPI location : s.getAllLocations()) {
            for (CampaignFleetAPI fleet : location.getFleets()) {
                if (fleet != null && coopFleetId.equals(fleet.getId())) {
                    return fleet;
                }
            }
        }
        return null;
    }
}
