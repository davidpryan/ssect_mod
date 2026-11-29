package coop.campaign;

import com.fs.starfarer.api.impl.campaign.intel.misc.SupportFleetIntel;

import java.util.ArrayList;
import java.util.List;

/**
 * What the test bridge's {@code archon} verb shows of support fleets on this game, one row per support
 * fleet intel: {@code standIn|<mirror found>|<entry>} for a guest's stand-in, else
 * {@code <class>|<entry>} with the entry the host's set would carry for it ({@code SupportFleetIntel}
 * on the guest is its own request not yet forwarded).
 */
public final class CoopSupportFleetsBridge {
    private CoopSupportFleetsBridge() {
    }

    public static List<String> rows() {
        List<String> out = new ArrayList<>();
        for (SupportFleetIntel intel : CoopSupportFleetHostLive.intels()) {
            try {
                if (intel instanceof CoopRemoteSupportFleetIntel standIn) {
                    out.add("standIn|" + (standIn.mirror() != null) + "|" + standIn.entry().encode());
                } else {
                    CoopSupportFleetEntry entry = CoopSupportFleetHostLive.entryOf(intel);
                    out.add(intel.getClass().getSimpleName() + "|" + (entry == null ? "ended" : entry.encode()));
                }
            } catch (RuntimeException | LinkageError ex) {
                out.add("unreadable|" + ex.getClass().getSimpleName());
            }
        }
        return out;
    }
}
