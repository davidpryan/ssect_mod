package coop.save;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.FleetDataAPI;
import com.fs.starfarer.api.campaign.SpecialItemData;
import com.fs.starfarer.api.characters.FullName;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.characters.OfficerDataAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetMemberType;
import coop.campaign.CoopCampaignReplicator;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.List;

/**
 * Engine side of {@link CoopGuestRestore} (issue #114): reads the guest's fleet into the plan's pure
 * view, and carries a plan out on the live fleet.
 *
 * <p>Ships are rebuilt from their {@code CoopShipDetail} blob through the same code the shared storage
 * locker uses ({@link CoopCampaignReplicator#rebuildLiveShip}), so a restored ship has its weapons,
 * hull mods, D-mods and s-mods. A ship without a readable blob (a format 1 snapshot) falls back to its
 * stock variant, or an empty hull, with a WARN naming it.
 *
 * <p>Every step is guarded on its own: one ship or stack that cannot be restored costs exactly
 * itself, and the {@link Result} says how many did not make it, for the feed line.
 */
public final class CoopGuestRestoreApplier {

    private CoopGuestRestoreApplier() {
    }

    /** What a restore did. */
    public record Result(int shipsAdded, int shipsRemoved, int shipsRefitted, int cargoChanged,
                         int officersChanged, boolean creditsChanged, int failures) {
        public String summary() {
            return "shipsAdded=" + shipsAdded + " shipsRemoved=" + shipsRemoved
                    + " shipsRefitted=" + shipsRefitted + " cargoChanged=" + cargoChanged
                    + " officersChanged=" + officersChanged + " creditsChanged=" + creditsChanged
                    + " failures=" + failures;
        }
    }

    /** The guest's fleet as {@link CoopGuestRestore#plan} reads it. Never throws. */
    public static CoopGuestRestore.Current readCurrent(CampaignFleetAPI fleet) {
        List<CoopGuestRestore.CurrentShip> ships = new ArrayList<>();
        List<CoopGuestSnapshot.CargoStack> cargo = new ArrayList<>();
        List<CoopGuestRestore.CurrentOfficer> officers = new ArrayList<>();
        double credits = 0d;
        if (fleet == null) {
            return new CoopGuestRestore.Current(ships, cargo, officers, credits);
        }
        try {
            for (FleetMemberAPI member : fleet.getFleetData().getMembersListCopy()) {
                try {
                    if (member == null || member.isFighterWing()) {
                        continue;
                    }
                    ships.add(new CoopGuestRestore.CurrentShip(member.getId(),
                            CoopCampaignReplicator.encodeLiveShipDetail(member), isPlayerShip(member)));
                } catch (RuntimeException | LinkageError ignored) {
                    // One unreadable member costs itself.
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore could not read the fleet", ex);
        }
        try {
            CargoAPI hold = fleet.getCargo();
            if (hold != null) {
                credits = hold.getCredits() == null ? 0d : hold.getCredits().get();
                for (CargoStackAPI stack : hold.getStacksCopy()) {
                    try {
                        if (stack == null || stack.isNull()) {
                            continue;
                        }
                        cargo.add(new CoopGuestSnapshot.CargoStack(stack.getType().name(),
                                stackId(stack), stack.getSize()));
                    } catch (RuntimeException | LinkageError ignored) {
                        // One unreadable stack costs itself.
                    }
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore could not read the cargo", ex);
        }
        try {
            for (OfficerDataAPI data : fleet.getFleetData().getOfficersCopy()) {
                PersonAPI person = data == null ? null : data.getPerson();
                if (person == null) {
                    continue;
                }
                MutableCharacterStatsAPI stats = person.getStats();
                officers.add(new CoopGuestRestore.CurrentOfficer(person.getNameString(),
                        stats == null ? 0 : stats.getLevel(), skills(stats)));
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore could not read the officers", ex);
        }
        return new CoopGuestRestore.Current(ships, cargo, officers, credits);
    }

    /** Carries {@code plan} out on {@code fleet}. Never throws. */
    public static Result apply(CampaignFleetAPI fleet, CoopGuestRestore.Plan plan) {
        int failures = 0;
        int added = 0;
        int removed = 0;
        int refitted = 0;
        int cargoChanged = 0;
        int officersChanged = 0;
        boolean creditsChanged = false;
        if (fleet == null || plan == null) {
            return new Result(0, 0, 0, 0, 0, false, plan == null ? 0 : 1);
        }
        FleetDataAPI data;
        try {
            data = fleet.getFleetData();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore could not reach the fleet", ex);
            return new Result(0, 0, 0, 0, 0, false, 1);
        }

        // Officers first, so the ships added below can be given their captains.
        for (String name : plan.removeOfficers()) {
            try {
                PersonAPI person = officerNamed(data, name);
                if (person == null) {
                    continue;
                }
                FleetMemberAPI ship = data.getMemberWithCaptain(person);
                if (ship != null) {
                    ship.setCaptain(null);
                }
                data.removeOfficer(person);
                officersChanged++;
            } catch (RuntimeException | LinkageError ex) {
                failures++;
                CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore could not remove officer "
                        + name, ex);
            }
        }
        for (CoopGuestSnapshot.Officer officer : plan.addOfficers()) {
            try {
                PersonAPI person = Global.getFactory().createPerson();
                person.setFaction(fleet.getFaction() == null ? "player" : fleet.getFaction().getId());
                person.setName(fullName(officer.getName()));
                person.setPostId("officer");
                person.setRankId("spaceLieutenant");
                writeOfficer(person, officer);
                data.addOfficer(person);
                officersChanged++;
            } catch (RuntimeException | LinkageError ex) {
                failures++;
                CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore could not add officer "
                        + officer.getName(), ex);
            }
        }
        for (CoopGuestSnapshot.Officer officer : plan.updateOfficers()) {
            try {
                PersonAPI person = officerNamed(data, officer.getName());
                if (person != null) {
                    writeOfficer(person, officer);
                    officersChanged++;
                }
            } catch (RuntimeException | LinkageError ex) {
                failures++;
                CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore could not update officer "
                        + officer.getName(), ex);
            }
        }

        for (String memberId : plan.removeShips()) {
            try {
                FleetMemberAPI member = memberWithId(data, memberId);
                if (member != null) {
                    data.removeFleetMember(member);
                    removed++;
                }
            } catch (RuntimeException | LinkageError ex) {
                failures++;
                CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore could not remove ship "
                        + memberId, ex);
            }
        }
        for (CoopGuestSnapshot.Ship ship : plan.refitShips()) {
            try {
                FleetMemberAPI old = memberWithId(data, ship.getFleetMemberId());
                FleetMemberAPI rebuilt = rebuild(ship);
                if (old == null || rebuilt == null) {
                    failures++;
                    continue;
                }
                PersonAPI captain = old.getCaptain();
                boolean flagship = old.isFlagship();
                data.removeFleetMember(old);
                data.addFleetMember(rebuilt);
                if (captain != null && !captain.isDefault()) {
                    rebuilt.setCaptain(captain);
                }
                if (flagship) {
                    rebuilt.setFlagship(true);
                }
                refitted++;
            } catch (RuntimeException | LinkageError ex) {
                failures++;
                CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore could not refit ship "
                        + ship.getFleetMemberId(), ex);
            }
        }
        for (CoopGuestSnapshot.Ship ship : plan.addShips()) {
            try {
                FleetMemberAPI rebuilt = rebuild(ship);
                if (rebuilt == null) {
                    failures++;
                    continue;
                }
                data.addFleetMember(rebuilt);
                PersonAPI captain = officerNamed(data, ship.getCaptainName());
                if (captain != null && data.getMemberWithCaptain(captain) == null) {
                    rebuilt.setCaptain(captain);
                }
                added++;
            } catch (RuntimeException | LinkageError ex) {
                failures++;
                CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore could not add ship "
                        + ship.getFleetMemberId() + " hull=" + ship.getHullId(), ex);
            }
        }

        CargoAPI hold = null;
        try {
            hold = fleet.getCargo();
        } catch (RuntimeException | LinkageError ex) {
            failures++;
        }
        if (hold != null) {
            for (CoopGuestRestore.CargoDelta delta : plan.cargo()) {
                try {
                    CargoAPI.CargoItemType type = CargoAPI.CargoItemType.valueOf(delta.type());
                    Object item = itemData(type, delta.id());
                    if (delta.delta() > 0) {
                        hold.addItems(type, item, (float) delta.delta());
                    } else {
                        hold.removeItems(type, item, (float) -delta.delta());
                    }
                    cargoChanged++;
                } catch (RuntimeException | LinkageError ex) {
                    failures++;
                    CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore could not change cargo "
                            + delta.type() + " " + delta.id(), ex);
                }
            }
            if (plan.creditsDelta() != 0d) {
                try {
                    if (plan.creditsDelta() > 0) {
                        hold.getCredits().add((float) plan.creditsDelta());
                    } else {
                        hold.getCredits().subtract((float) -plan.creditsDelta());
                    }
                    creditsChanged = true;
                } catch (RuntimeException | LinkageError ex) {
                    failures++;
                    CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore could not set credits", ex);
                }
            }
            try {
                hold.removeEmptyStacks();
            } catch (RuntimeException | LinkageError ignored) {
                // Cosmetic.
            }
        }
        try {
            data.sort();
            data.setSyncNeeded();
            data.syncIfNeeded();
            fleet.forceSync();
        } catch (RuntimeException | LinkageError ignored) {
            // The engine syncs on its own next frame.
        }
        return new Result(added, removed, refitted, cargoChanged, officersChanged, creditsChanged,
                failures);
    }

    /** The ship from its detail blob, else its stock variant, else an empty hull; null if none resolve. */
    private static FleetMemberAPI rebuild(CoopGuestSnapshot.Ship ship) {
        if (!ship.getDetail().isEmpty()) {
            try {
                FleetMemberAPI member = CoopCampaignReplicator.rebuildLiveShip(ship.getDetail());
                if (member != null) {
                    return member;
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore could not rebuild the refit of"
                        + " ship " + ship.getFleetMemberId() + "; falling back to its stock variant", ex);
            }
        }
        FleetMemberAPI member = null;
        if (Global.getSettings().doesVariantExist(ship.getVariantId())) {
            member = Global.getFactory().createFleetMember(FleetMemberType.SHIP, ship.getVariantId());
        } else {
            ShipHullSpecAPI hull;
            try {
                hull = Global.getSettings().getHullSpec(ship.getHullId());
            } catch (RuntimeException ex) {
                hull = null;
            }
            if (hull != null) {
                member = Global.getFactory().createFleetMember(FleetMemberType.SHIP,
                        Global.getSettings().createEmptyVariant(ship.getHullId() + "_restored", hull));
            }
        }
        if (member == null) {
            CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore cannot build ship "
                    + ship.getFleetMemberId() + ": neither variant " + ship.getVariantId()
                    + " nor hull " + ship.getHullId() + " exists on this install");
            return null;
        }
        CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore rebuilt ship " + ship.getFleetMemberId()
                + " from its stock variant: no refit detail, so its loadout and D-mods are not restored");
        if (!ship.getFleetMemberId().isEmpty()) {
            member.setId(ship.getFleetMemberId());
        }
        if (!ship.getShipName().isEmpty()) {
            member.setShipName(ship.getShipName());
        }
        if (member.getRepairTracker() != null) {
            member.getRepairTracker().setCR(ship.getCr());
        }
        if (member.getStatus() != null) {
            member.getStatus().setHullFraction(ship.getHullFraction());
        }
        return member;
    }

    private static void writeOfficer(PersonAPI person, CoopGuestSnapshot.Officer officer) {
        if (!officer.getPersonality().isEmpty()) {
            person.setPersonality(officer.getPersonality());
        }
        MutableCharacterStatsAPI stats = person.getStats();
        if (stats == null) {
            return;
        }
        for (MutableCharacterStatsAPI.SkillLevelAPI skill : stats.getSkillsCopy()) {
            if (skill != null && skill.getSkill() != null && skill.getLevel() > 0f) {
                stats.setSkillLevel(skill.getSkill().getId(), 0f);
            }
        }
        for (String part : officer.getSkills().split(",")) {
            int colon = part.lastIndexOf(':');
            if (colon <= 0) {
                continue;
            }
            try {
                stats.setSkillLevel(part.substring(0, colon).trim(),
                        Float.parseFloat(part.substring(colon + 1).trim()));
            } catch (RuntimeException ex) {
                CoopLog.warn(CoopGuestRestoreApplier.class, "Coop restore skipped skill " + part
                        + " of officer " + officer.getName(), ex);
            }
        }
        stats.setLevel(officer.getLevel());
    }

    private static PersonAPI officerNamed(FleetDataAPI data, String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        for (OfficerDataAPI officer : data.getOfficersCopy()) {
            PersonAPI person = officer == null ? null : officer.getPerson();
            if (person != null && name.trim().equals(person.getNameString().trim())) {
                return person;
            }
        }
        return null;
    }

    private static FleetMemberAPI memberWithId(FleetDataAPI data, String memberId) {
        for (FleetMemberAPI member : data.getMembersListCopy()) {
            if (member != null && memberId.equals(member.getId())) {
                return member;
            }
        }
        return null;
    }

    /** The player's own ship: the flagship, or the member the player captains. */
    private static boolean isPlayerShip(FleetMemberAPI member) {
        try {
            if (member.isFlagship()) {
                return true;
            }
            PersonAPI captain = member.getCaptain();
            return captain != null && captain.isPlayer();
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    /** "First Last" back into a {@code FullName}; a single word is a first name. */
    static FullName fullName(String name) {
        String trimmed = name == null ? "" : name.trim();
        int space = trimmed.lastIndexOf(' ');
        String first = space < 0 ? trimmed : trimmed.substring(0, space);
        String last = space < 0 ? "" : trimmed.substring(space + 1);
        return new FullName(first, last, FullName.Gender.ANY);
    }

    /** The {@code addItems} data object for a snapshot stack id; mirrors the factory's stack ids. */
    static Object itemData(CargoAPI.CargoItemType type, String id) {
        if (type == CargoAPI.CargoItemType.SPECIAL) {
            int colon = id.indexOf(':');
            return colon < 0 ? new SpecialItemData(id, null)
                    : new SpecialItemData(id.substring(0, colon), id.substring(colon + 1));
        }
        return id;
    }

    private static String stackId(CargoStackAPI stack) {
        if (stack.isCommodityStack()) {
            return stack.getCommodityId();
        }
        if (stack.isWeaponStack() && stack.getWeaponSpecIfWeapon() != null) {
            return stack.getWeaponSpecIfWeapon().getWeaponId();
        }
        if (stack.isFighterWingStack() && stack.getFighterWingSpecIfWing() != null) {
            return stack.getFighterWingSpecIfWing().getId();
        }
        if (stack.isSpecialStack() && stack.getSpecialDataIfSpecial() != null) {
            String id = stack.getSpecialDataIfSpecial().getId();
            String data = stack.getSpecialDataIfSpecial().getData();
            return data == null || data.isEmpty() ? id : id + ":" + data;
        }
        Object data = stack.getData();
        return data == null ? "" : String.valueOf(data);
    }

    private static String skills(MutableCharacterStatsAPI stats) {
        if (stats == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (MutableCharacterStatsAPI.SkillLevelAPI skill : stats.getSkillsCopy()) {
            if (skill == null || skill.getSkill() == null || skill.getLevel() <= 0f) {
                continue;
            }
            if (out.length() > 0) {
                out.append(',');
            }
            out.append(skill.getSkill().getId()).append(':').append(skill.getLevel());
        }
        return out.toString();
    }
}
