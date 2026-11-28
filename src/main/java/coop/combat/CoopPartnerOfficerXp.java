package coop.combat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Archon track: experience for the partner's officers after a battle the partner fought in as an ally.
 *
 * <p>Vanilla's {@code FleetEncounterContext.gainOfficerXP} already computes a share for every officer
 * on the player's side, then skips any whose source fleet is not the player's own. The partner's
 * officers are exactly those. This class repeats vanilla's rule for them, so each gets the share it
 * would have had as one of the fighting player's officers, and the owner's machine applies it:
 * {@code share = clamp(timeDeployed / maxTimeDeployed, 0, 1) * battleXp / officerCount}.
 *
 * <p>{@code battleXp} is the fighting player's base gain for the battle: the rise in their XP minus
 * what the bonus-XP pool paid in, because vanilla gives officers the base figure only.
 *
 * <p>Pure, unit-tested.
 */
public final class CoopPartnerOfficerXp {

    private CoopPartnerOfficerXp() {
    }

    /** Grant reason prefix: {@code oxp:<owner member id>}. */
    public static final String REASON_PREFIX = "oxp:";

    /** One partner officer's battle record. */
    public record Officer(String ownerMemberId, float timeDeployed) {
    }

    /** The fighting player's base battle XP from their XP and bonus pool before and after. */
    public static long battleXp(long xpBefore, long xpAfter, long bonusBefore, long bonusAfter) {
        long gained = xpAfter - xpBefore;
        long bonusPaid = Math.max(0L, bonusBefore - bonusAfter);
        return Math.max(0L, gained - bonusPaid);
    }

    /**
     * Each partner officer's share, keyed by the owner's member id. Officers with no id or no share
     * are left out.
     *
     * @param officerCount every officer on the player's side, as vanilla counts them (at least 1)
     */
    public static Map<String, Long> shares(List<Officer> partnerOfficers, float maxTimeDeployed,
                                           int officerCount, long battleXp) {
        Map<String, Long> out = new LinkedHashMap<>();
        if (partnerOfficers == null || battleXp <= 0L) {
            return out;
        }
        float max = maxTimeDeployed < 1f ? 1f : maxTimeDeployed;
        float num = officerCount < 1 ? 1f : officerCount;
        for (Officer officer : partnerOfficers) {
            if (officer == null || officer.ownerMemberId() == null || officer.ownerMemberId().isBlank()) {
                continue;
            }
            float f = officer.timeDeployed() / max;
            if (Float.isNaN(f) || f < 0f) {
                f = 0f;
            }
            if (f > 1f) {
                f = 1f;
            }
            long xp = (long) (f * battleXp / num);
            if (xp > 0L) {
                out.merge(officer.ownerMemberId(), xp, Long::sum);
            }
        }
        return out;
    }

    /** Whether a grant reason is an officer-XP grant. */
    public static boolean isReason(String reason) {
        return reason != null && reason.trim().startsWith(REASON_PREFIX);
    }

    /** The owner member id in an officer-XP reason, or null. */
    public static String memberIdOf(String reason) {
        if (!isReason(reason)) {
            return null;
        }
        String id = reason.trim().substring(REASON_PREFIX.length()).trim();
        return id.isEmpty() ? null : id;
    }
}
