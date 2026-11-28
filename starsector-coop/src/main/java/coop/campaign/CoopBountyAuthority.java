package coop.campaign;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.intel.PersonBountyIntel;
import coop.combat.CoopBattleResult;
import coop.combat.CoopBattleResultReconciler;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Archon track, shared host bounties: the host's half. Reads its vanilla person bounties into
 * {@link CoopHostBounty} records for {@code BOUNTY_SET}, and pays a bounty whose target the partner
 * killed on its own game.
 *
 * <h2>Paying a partner's kill</h2>
 *
 * <p>The partner fights the host's bounty fleet as a mirror on its own game and reports the outcome
 * in {@code BATTLE_RESULT}. Without this the host's reconcile then despawned the fleet or took the
 * flagship out of it, and the bounty ended as "someone else got him", paying nobody.
 *
 * <p>Now, before the reconcile runs, each live bounty whose target the result names is checked with
 * {@link CoopBountySync#partnerKilledTarget}. For a kill, the bounty's flagship is taken out of the
 * host's fleet (the partner destroyed it) and the bounty is handed a {@link CoopPartnerKillBattle}
 * through its own public {@code reportBattleOccurred}. Vanilla then does what it does for the host's
 * own kill: adds the credits to the host's wallet, raises the faction's standing with the player,
 * records the bounty as completed, raises the next bounty's level and sends the fleet home. The
 * reconcile that follows finds the bounty already settled, so its despawn no longer ends it as
 * "someone else".
 *
 * <p>The money lands in the host's wallet. With shared credits on, the treasury carries that change
 * to the partner like any other, so it is the shared wallet's. With shared credits off the caller
 * forwards the same amount to the partner ({@code CREDITS_GRANT}, reason {@code bounty:<id>}), so the
 * player who made the kill is the one paid, as Phase 34 asks.
 */
public final class CoopBountyAuthority {

    /** One live bounty as the kill check sees it. The live implementation wraps the vanilla intel. */
    public interface Target {
        String bountyId();

        String coopFleetId();

        String personName();

        /** The host flagship's roster key, or empty when it cannot be read. */
        String flagshipKey();

        /** The host fleet's roster keys, flagship included. */
        List<String> hostKeys();

        /**
         * Takes the flagship out and settles the bounty through vanilla. Returns the credits vanilla
         * paid ({@code 0} for a completion with no reward), or {@code -1} when vanilla did not settle
         * it.
         */
        int payPartnerKill();
    }

    /** One bounty this result paid. */
    public record Credit(String bountyId, String personName, int payment) {
    }

    /** Who collected each bounty this session, for the guest's "collected by you" line. */
    private final Map<String, String> collectedBy = new HashMap<>();

    /** The kill check and payout over any targets. Never throws. */
    public static List<Credit> creditPartnerKills(List<? extends Target> targets, CoopBattleResult result) {
        List<Credit> credits = new ArrayList<>();
        if (targets == null || result == null) {
            return credits;
        }
        for (Target target : targets) {
            try {
                if (!CoopBountySync.partnerKilledTarget(target.coopFleetId(), target.personName(),
                        target.flagshipKey(), target.hostKeys(), result)) {
                    continue;
                }
                int paid = target.payPartnerKill();
                if (paid < 0) {
                    CoopLog.warn(CoopBountyAuthority.class, "Coop bounty on " + target.personName()
                            + " was not settled by vanilla after the partner's kill; it will end as"
                            + " collected by someone else");
                    continue;
                }
                credits.add(new Credit(target.bountyId(), target.personName(), paid));
                CoopLog.info(CoopBountyAuthority.class, "Coop bounty paid for the partner's kill bountyId="
                        + target.bountyId() + " person=" + target.personName() + " payment=" + paid
                        + " battleId=" + result.battleId());
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopBountyAuthority.class, "Coop bounty kill check failed for one target", ex);
            }
        }
        return credits;
    }

    /** Remembers who collected a bounty, until the session ends. */
    public void noteCollected(String bountyId, String playerId) {
        if (bountyId != null && !bountyId.isEmpty() && playerId != null && !playerId.isEmpty()) {
            collectedBy.put(bountyId, playerId);
        }
    }

    public void reset() {
        collectedBy.clear();
    }

    // ---- Live engine ---------------------------------------------------------------------------

    /** The host's vanilla person bounties the player can see, including ones that just ended. */
    static List<PersonBountyIntel> visibleBounties(IntelManagerAPI intel) {
        List<PersonBountyIntel> found = new ArrayList<>();
        if (intel == null) {
            return found;
        }
        List<IntelInfoPlugin> items = intel.getIntel(PersonBountyIntel.class);
        if (items == null) {
            return found;
        }
        for (IntelInfoPlugin item : items) {
            if (item instanceof PersonBountyIntel bounty && !bounty.isEnded() && !bounty.isHidden()
                    && bounty.getPerson() != null) {
                found.add(bounty);
            }
        }
        return found;
    }

    /**
     * The host's set as records, or null when the intel manager could not be read ("no reading",
     * which must not be broadcast as "no bounties").
     */
    public List<CoopHostBounty> captureHost(IntelManagerAPI intel, String hostPlayerId) {
        if (intel == null) {
            return null;
        }
        List<CoopHostBounty> records = new ArrayList<>();
        for (PersonBountyIntel bounty : visibleBounties(intel)) {
            try {
                records.add(capture(bounty, hostPlayerId));
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopBountyAuthority.class, "Coop could not read one person bounty", ex);
            }
        }
        return records;
    }

    private CoopHostBounty capture(PersonBountyIntel bounty, String hostPlayerId) {
        PersonAPI person = bounty.getPerson();
        String bountyId = person.getId();
        CampaignFleetAPI fleet = bounty.getFleet();
        FactionAPI faction = bounty.getFaction();
        SectorEntityToken hideout = bounty.getHideoutLocation();
        LocationAPI system = hideout == null ? null : hideout.getContainingLocation();
        PersonBountyIntel.BountyResult result = bounty.getResult();
        CoopHostBounty.Stage stage = stageOf(result, bounty.isEnding());
        String collector = stage == CoopHostBounty.Stage.COMPLETED
                ? collectedBy.getOrDefault(bountyId, hostPlayerId) : "";
        return new CoopHostBounty(bountyId,
                fleet == null ? "" : fleet.getId(),
                person.getNameString(),
                person.getPortraitSprite(),
                faction == null ? "" : faction.getId(),
                bounty.getBountyType() == null ? "" : bounty.getBountyType().name(),
                (int) bounty.getBountyCredits(),
                bounty.getLevel(),
                stage == CoopHostBounty.Stage.ACTIVE
                        ? CoopHostBounty.bucketDays(bounty.getDuration() - bounty.getElapsedDays()) : 0,
                hideout == null ? "" : hideout.getId(),
                hideout == null ? "" : hideout.getName(),
                system == null ? "" : system.getNameWithLowercaseType(),
                hullText(bounty.getFlagship()),
                stage,
                result == null ? 0 : result.payment,
                collector);
    }

    /** Vanilla's result types onto the four stages. */
    static CoopHostBounty.Stage stageOf(PersonBountyIntel.BountyResult result, boolean ending) {
        if (result == null || result.type == null) {
            return ending ? CoopHostBounty.Stage.ENDED : CoopHostBounty.Stage.ACTIVE;
        }
        return switch (result.type) {
            case END_PLAYER_BOUNTY, END_PLAYER_NO_BOUNTY, END_PLAYER_NO_REWARD -> CoopHostBounty.Stage.COMPLETED;
            case END_TIME -> CoopHostBounty.Stage.EXPIRED;
            case END_OTHER -> CoopHostBounty.Stage.ENDED;
        };
    }

    /** "Eagle-class cruiser", or empty. */
    static String hullText(FleetMemberAPI flagship) {
        try {
            ShipHullSpecAPI spec = flagship == null ? null : flagship.getHullSpec();
            if (spec == null) {
                return "";
            }
            String named = spec.getHullNameWithDashClass();
            String designation = spec.getDesignation();
            if (named == null || named.isEmpty()) {
                return "";
            }
            return designation == null || designation.isEmpty()
                    ? named : named + " " + designation.toLowerCase(Locale.ROOT);
        } catch (RuntimeException | LinkageError ex) {
            return "";
        }
    }

    /** The host's live bounties as kill-check targets. */
    public static List<Target> liveTargets(IntelManagerAPI intel, CampaignFleetAPI hostPlayerFleet) {
        List<Target> targets = new ArrayList<>();
        if (hostPlayerFleet == null) {
            return targets;
        }
        for (PersonBountyIntel bounty : visibleBounties(intel)) {
            try {
                if (bounty.getResult() != null || bounty.isEnding() || bounty.getFleet() == null) {
                    continue;
                }
                targets.add(new LiveTarget(bounty, hostPlayerFleet));
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopBountyAuthority.class, "Coop could not read one live bounty", ex);
            }
        }
        return targets;
    }

    /** One vanilla bounty, read when asked. */
    static final class LiveTarget implements Target {
        private final PersonBountyIntel bounty;
        private final CampaignFleetAPI hostPlayerFleet;

        LiveTarget(PersonBountyIntel bounty, CampaignFleetAPI hostPlayerFleet) {
            this.bounty = Objects.requireNonNull(bounty, "bounty");
            this.hostPlayerFleet = Objects.requireNonNull(hostPlayerFleet, "hostPlayerFleet");
        }

        private FleetMemberAPI personFlagship() {
            CampaignFleetAPI fleet = bounty.getFleet();
            FleetMemberAPI flagship = fleet == null ? null : fleet.getFlagship();
            return flagship != null && flagship.getCaptain() == bounty.getPerson() ? flagship : null;
        }

        @Override
        public String bountyId() {
            return bounty.getPerson().getId();
        }

        @Override
        public String coopFleetId() {
            CampaignFleetAPI fleet = bounty.getFleet();
            return fleet == null ? "" : fleet.getId();
        }

        @Override
        public String personName() {
            return bounty.getPerson().getNameString();
        }

        @Override
        public String flagshipKey() {
            FleetMemberAPI flagship = personFlagship();
            return flagship == null ? "" : keyOf(flagship);
        }

        @Override
        public List<String> hostKeys() {
            List<String> keys = new ArrayList<>();
            CampaignFleetAPI fleet = bounty.getFleet();
            if (fleet == null) {
                return keys;
            }
            for (FleetMemberAPI member : fleet.getFleetData().getMembersListCopy()) {
                keys.add(keyOf(member));
            }
            return keys;
        }

        private static String keyOf(FleetMemberAPI member) {
            return CoopBattleResultReconciler.memberKey(member.getHullId(),
                    CoopBattleResultReconciler.EngineFleets.variantIdOf(member));
        }

        @Override
        public int payPartnerKill() {
            CampaignFleetAPI fleet = bounty.getFleet();
            if (fleet == null) {
                return -1;
            }
            FleetMemberAPI flagship = personFlagship();
            if (flagship != null) {
                // The partner destroyed it; the reconcile's roster diff then accounts for the rest.
                fleet.getFleetData().removeFleetMember(flagship);
            }
            FleetMemberAPI successor = fleet.getFlagship();
            if (successor != null && successor.getCaptain() == bounty.getPerson()) {
                // Whatever took the flagship's place must not still carry the dead target.
                successor.setCaptain(fleet.getFaction().createRandomPerson());
            }
            bounty.reportBattleOccurred(fleet, hostPlayerFleet, new CoopPartnerKillBattle(hostPlayerFleet, fleet));
            PersonBountyIntel.BountyResult result = bounty.getResult();
            if (result == null || stageOf(result, false) != CoopHostBounty.Stage.COMPLETED) {
                return -1;
            }
            return Math.max(0, result.payment);
        }
    }
}
