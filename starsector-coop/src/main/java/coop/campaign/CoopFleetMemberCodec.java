package coop.campaign;

import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import coop.util.CoopLog;

/**
 * One ship or one officer as text and back, for features outside this package that move a ship
 * between the two games (Nexerelin task groups, {@code coop.compat.nex.CoopNexTaskGroups}). The same
 * capture and rebuild the gift ({@link CoopGift}) and the shared storage use: {@link CoopShipDetail}
 * for a ship's full refit, {@link CoopPersonDetail} for an officer's name, portrait, personality,
 * level and skills. Every method returns {@code null} instead of throwing.
 */
public final class CoopFleetMemberCodec {

    private CoopFleetMemberCodec() {
    }

    public static String encodeShip(FleetMemberAPI member) {
        return CoopCampaignReplicator.encodeShipForGift(member);
    }

    /** A new, active member built from {@link #encodeShip}'s text, not yet in any fleet. */
    public static FleetMemberAPI buildShip(String encoded) {
        try {
            CoopShipDetail detail = CoopShipDetail.decode(encoded);
            FleetMemberAPI member = CoopCampaignReplicator.createBaseMember(detail);
            if (member == null) {
                return null;
            }
            CoopCampaignReplicator.applyShipDetail(member, detail);
            if (member.getRepairTracker() != null) {
                member.getRepairTracker().setMothballed(false);
                member.getRepairTracker().setCR(detail.baseCR());
            }
            return member;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopFleetMemberCodec.class, "Coop could not rebuild a ship", ex);
            return null;
        }
    }

    public static String encodePerson(PersonAPI person) {
        try {
            CoopPersonDetail detail = CoopWreckCodec.captureCaptain(person);
            return detail == null ? null : detail.encode();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopFleetMemberCodec.class, "Coop could not read an officer", ex);
            return null;
        }
    }

    public static PersonAPI buildPerson(String encoded) {
        try {
            return CoopCampaignReplicator.buildPerson(CoopPersonDetail.decode(encoded));
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopFleetMemberCodec.class, "Coop could not rebuild an officer", ex);
            return null;
        }
    }
}
