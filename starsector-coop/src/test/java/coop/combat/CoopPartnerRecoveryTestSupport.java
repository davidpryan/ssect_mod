package coop.combat;

import com.fs.starfarer.api.fleet.FleetMemberAPI;

/** Shares the recovery pen's package-private seam with tests in other packages. */
public final class CoopPartnerRecoveryTestSupport {
    private CoopPartnerRecoveryTestSupport() {
    }

    public static void hold(FleetMemberAPI member, String partnerName) {
        CoopPartnerRecovery.holdForTest(member, partnerName);
    }
}
