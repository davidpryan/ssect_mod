package coop.joint;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The "deploy my next ship" hotkey (design answer Q9: the allied admiral picks deployments, the
 * flagship is always added, and a partner hotkey deploys the next ship). Pure: picks which of the
 * partner's reserves comes in next and where; the combat plugin spawns it with
 * {@code CombatFleetManagerAPI.spawnFleetMember}.
 *
 * <p>Order: the flagship first (so a press in the first seconds does what
 * {@code CoopPartnerPilotCombatPlugin} would do anyway, and that plugin then finds it deployed),
 * then combat ships in the owner's fleet order, then civilian ships. Mothballed ships and ships at
 * zero combat readiness never deploy. A ship that would push side 0 past its deployment-point limit
 * is skipped in favour of a smaller one that fits; if none fits, nothing deploys.
 */
public final class JointDeployPicker {

    /**
     * @param fleetOrder position in the owner's fleet list (the order the deploy dialog shows)
     * @param deployCost {@code FleetMemberAPI.getDeploymentPointsCost()}
     */
    public record Reserve(String memberId, String name, boolean flagship, boolean civilian, boolean mothballed,
                          float cr, float deployCost, int fleetOrder) {
    }

    public record Pick(Reserve reserve, String message) {
        public boolean deploys() {
            return reserve != null;
        }
    }

    /** Seconds between two presses that both deploy. */
    public static final float COOLDOWN_SECONDS = 2f;

    private JointDeployPicker() {
    }

    /**
     * @param currentStrength {@code getCurrStrength()} of side 0
     * @param maxStrength     {@code getMaxStrength()}; 0 or less means "do not check"
     */
    public static Pick pick(List<Reserve> reserves, float currentStrength, float maxStrength) {
        if (reserves == null || reserves.isEmpty()) {
            return new Pick(null, "No ships left in reserve");
        }
        List<Reserve> usable = new ArrayList<>();
        for (Reserve r : reserves) {
            if (r != null && !r.mothballed() && r.cr() > 0f) {
                usable.add(r);
            }
        }
        if (usable.isEmpty()) {
            return new Pick(null, "No reserve ship is ready to fight");
        }
        usable.sort(Comparator.comparing((Reserve r) -> !r.flagship())
                .thenComparing(Reserve::civilian)
                .thenComparingInt(Reserve::fleetOrder));
        for (Reserve r : usable) {
            if (maxStrength <= 0f || currentStrength + r.deployCost() <= maxStrength + 0.01f) {
                return new Pick(r, "Deploying " + (r.name() == null || r.name().isBlank() ? "a ship" : r.name()));
            }
        }
        return new Pick(null, "Not enough deployment points for any reserve ship");
    }

    /**
     * Where the n-th hotkey deploy enters: spread along the player's edge so ships do not stack.
     * Returns {x, y, facing}; facing 90 is "up the map", as vanilla deploys side 0.
     */
    public static float[] entryPoint(int n, float mapWidth, float mapHeight) {
        float spacing = Math.min(600f, Math.max(200f, mapWidth / 12f));
        int slot = Math.floorMod(n, 5) - 2;
        return new float[]{slot * spacing, -mapHeight / 2f + 1200f, 90f};
    }
}
