package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.SpecialItemData;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.characters.OfficerDataAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.util.Misc;
import coop.config.CoopArchonMode;
import coop.config.CoopOptionsRegistry;
import coop.util.CoopLog;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The engine half of {@link CoopPartnerInventory}: reads this player's own hold, and builds the
 * look-only cargo object the screens draw from the partner's picture. Every call is wrapped; a
 * throwable out of here would take an intel page or a dialog down with it.
 */
public final class CoopPartnerInventoryLive implements CoopPartnerInventory.Engine {

    private static boolean readFailureLogged;
    private static boolean storageFailureLogged;
    private static boolean officerFailureLogged;
    private static boolean logisticsFailureLogged;

    /**
     * Storage changes only when a player stands at a market, so the walk over every market runs at
     * most this often; the cargo hold is still read on every poll.
     */
    static final long STORAGE_READ_MILLIS = 30_000L;

    private List<CoopPartnerInventory.Locker> storage = List.of();
    private long storageReadAt = Long.MIN_VALUE;

    @Override
    public boolean ruleOn() {
        return CoopArchonMode.on(CoopOptionsRegistry.PARTNER_INVENTORY);
    }

    @Override
    public CoopPartnerInventory.Hold localHold() {
        try {
            CampaignFleetAPI fleet = Global.getSector() == null ? null : Global.getSector().getPlayerFleet();
            CargoAPI cargo = fleet == null ? null : fleet.getCargo();
            if (cargo == null) {
                return null;
            }
            List<CoopGift.Stack> stacks = new ArrayList<>();
            for (CargoStackAPI stack : cargo.getStacksCopy()) {
                try {
                    CoopGift.Stack wire = CoopExchangeAbility.stackToWire(stack);
                    if (wire != null) {
                        stacks.add(wire);
                    }
                } catch (RuntimeException | LinkageError ex) {
                    // One unreadable stack costs exactly itself.
                }
            }
            int[] cut = new int[1];
            List<CoopGift.Stack> kept = CoopPartnerInventory.prepare(stacks, cut);
            long credits = cargo.getCredits() == null ? 0L : (long) Math.floor(cargo.getCredits().get());
            return new CoopPartnerInventory.Hold(credits, Math.round(cargo.getSpaceUsed()),
                    Math.round(cargo.getMaxCapacity()), Math.round(cargo.getMaxFuel()),
                    cargo.getTotalPersonnel(), Math.round(cargo.getMaxPersonnel()), kept, cut[0],
                    storage(), spareOfficers(fleet), logistics(fleet));
        } catch (RuntimeException | LinkageError ex) {
            if (!readFailureLogged) {
                readFailureLogged = true;
                CoopLog.warn(CoopPartnerInventoryLive.class, "Coop could not read this fleet's cargo for the partner", ex);
            }
            return null;
        }
    }

    /**
     * This fleet's own supply and fuel use, crew need and repairs (fork #41), or null when the
     * engine will not say; the picture then goes out without the line, as from an older build.
     */
    static CoopPartnerInventory.Logistics logistics(CampaignFleetAPI fleet) {
        try {
            com.fs.starfarer.api.fleet.FleetLogisticsAPI logistics = fleet.getLogistics();
            if (logistics == null || fleet.getFleetData() == null) {
                return null;
            }
            return new CoopPartnerInventory.Logistics(logistics.getTotalSuppliesPerDay(),
                    logistics.getFuelCostPerLightYear(), Math.round(fleet.getFleetData().getMinCrew()),
                    fleet.getFleetData().areAnyShipsPerformingRepairs());
        } catch (RuntimeException | LinkageError ex) {
            if (!logisticsFailureLogged) {
                logisticsFailureLogged = true;
                CoopLog.warn(CoopPartnerInventoryLive.class, "Coop could not read this fleet's logistics for the partner", ex);
            }
            return null;
        }
    }

    /** Every storage locker this game has with something in it, re-read every half minute (#84). */
    private List<CoopPartnerInventory.Locker> storage() {
        long now = System.currentTimeMillis();
        if (storageReadAt != Long.MIN_VALUE && now - storageReadAt < STORAGE_READ_MILLIS && now >= storageReadAt) {
            return storage;
        }
        storageReadAt = now;
        List<CoopPartnerInventory.Locker> lockers = new ArrayList<>();
        try {
            for (MarketAPI market : Global.getSector().getEconomy().getMarketsCopy()) {
                CoopPartnerInventory.Locker locker = locker(market);
                if (locker != null) {
                    lockers.add(locker);
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            if (!storageFailureLogged) {
                storageFailureLogged = true;
                CoopLog.warn(CoopPartnerInventoryLive.class, "Coop could not read this game's storage for the partner", ex);
            }
        }
        storage = CoopPartnerInventory.prepareStorage(lockers);
        return storage;
    }

    /**
     * One market's locker, read only where this player has storage access (vanilla's own test), so
     * a market never opened does not get an empty locker made for it. Abandoned stations sit outside
     * the economy (#111) and are not walked here; their lockers show from the station's market once
     * it is registered, otherwise not at all (see ARCHON_TRACK, "Partner storage and officers").
     */
    private static CoopPartnerInventory.Locker locker(MarketAPI market) {
        try {
            if (market == null || !Misc.playerHasStorageAccess(market)) {
                return null;
            }
            CargoAPI cargo = Misc.getStorageCargo(market);
            if (cargo == null) {
                return null;
            }
            List<CoopGift.Stack> stacks = new ArrayList<>();
            for (CargoStackAPI stack : cargo.getStacksCopy()) {
                try {
                    CoopGift.Stack wire = CoopExchangeAbility.stackToWire(stack);
                    if (wire != null) {
                        stacks.add(wire);
                    }
                } catch (RuntimeException | LinkageError ex) {
                    // one unreadable stack costs exactly itself
                }
            }
            List<String> ships = new ArrayList<>();
            if (cargo.getMothballedShips() != null) {
                for (FleetMemberAPI member : cargo.getMothballedShips().getMembersListCopy()) {
                    ships.add(shipLabel(member));
                }
            }
            return CoopPartnerInventory.prepareLocker(market.getId(), market.getName(), stacks, ships);
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    private static String shipLabel(FleetMemberAPI member) {
        String name = member.getShipName();
        String hull = member.getHullSpec() == null ? "" : member.getHullSpec().getHullNameWithDashClass();
        if (name == null || name.isBlank()) {
            return hull;
        }
        return hull == null || hull.isBlank() ? name : name + " (" + hull + ")";
    }

    /** The officers on this fleet's books who captain no ship (#84). */
    static List<CoopPartnerInventory.Officer> spareOfficers(CampaignFleetAPI fleet) {
        List<CoopPartnerInventory.Officer> out = new ArrayList<>();
        try {
            Set<PersonAPI> captains = new HashSet<>();
            for (FleetMemberAPI member : fleet.getFleetData().getMembersListCopy()) {
                if (member.getCaptain() != null) {
                    captains.add(member.getCaptain());
                }
            }
            for (OfficerDataAPI data : fleet.getFleetData().getOfficersCopy()) {
                PersonAPI person = data == null ? null : data.getPerson();
                if (person == null || person.isPlayer() || person.isAICore() || captains.contains(person)) {
                    continue;
                }
                out.add(officer(person));
            }
        } catch (RuntimeException | LinkageError ex) {
            if (!officerFailureLogged) {
                officerFailureLogged = true;
                CoopLog.warn(CoopPartnerInventoryLive.class, "Coop could not read this fleet's officers for the partner", ex);
            }
        }
        return CoopPartnerInventory.prepareOfficers(out);
    }

    private static CoopPartnerInventory.Officer officer(PersonAPI person) {
        List<CoopPartnerInventory.Skill> skills = new ArrayList<>();
        int level = 0;
        if (person.getStats() != null) {
            level = person.getStats().getLevel();
            for (MutableCharacterStatsAPI.SkillLevelAPI skill : person.getStats().getSkillsCopy()) {
                try {
                    if (skill == null || skill.getSkill() == null || skill.getLevel() <= 0f
                            || skill.getSkill().isAptitudeEffect()) {
                        continue;
                    }
                    skills.add(new CoopPartnerInventory.Skill(skill.getSkill().getName(), skill.getLevel() >= 2f));
                } catch (RuntimeException | LinkageError ex) {
                    // skipped
                }
            }
        }
        String personality = "";
        try {
            personality = person.getPersonalityAPI() == null ? "" : person.getPersonalityAPI().getDisplayName();
        } catch (RuntimeException | LinkageError ignored) {
            // no personality line
        }
        return new CoopPartnerInventory.Officer(person.getNameString(), level, personality, skills);
    }

    /** What the cargo screen calls one item; its id when this install has no name for it. */
    public static String displayName(CoopGift.Stack stack) {
        try {
            CargoAPI.CargoItemType type = CargoAPI.CargoItemType.valueOf(stack.type());
            if (!known(type, stack.id())) {
                return stack.id();
            }
            CargoAPI probe = Global.getFactory().createCargo(true);
            probe.addItems(type, itemData(type, stack), 1f);
            for (CargoStackAPI one : probe.getStacksCopy()) {
                String name = one.getDisplayName();
                if (name != null && !name.isBlank()) {
                    return name;
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
            // the id below
        }
        return stack.id();
    }

    /** The vanilla data object for a wire stack: the id, or a {@link SpecialItemData}. */
    static Object itemData(CargoAPI.CargoItemType type, CoopGift.Stack stack) {
        return type == CargoAPI.CargoItemType.SPECIAL
                ? new SpecialItemData(stack.id(), stack.data().isEmpty() ? null : stack.data())
                : stack.id();
    }

    /** Puts the request notices (#84) in the campaign feed. */
    public static void postNotices(List<CoopPartnerRequests.Notice> notices) {
        if (notices == null || notices.isEmpty()) {
            return;
        }
        String partner = CoopExchangeAbility.partnerName();
        for (CoopPartnerRequests.Notice notice : notices) {
            try {
                CoopPartnerRequests.Request request = notice.request();
                String item = displayName(request.stack());
                String line = notice.kind() == CoopPartnerRequests.Notice.Kind.ASKED
                        ? CoopRequestText.feedAsked(partner, item, request.stack().quantity())
                        : CoopRequestText.feedAnswered(partner, item, request.stack().quantity(),
                        notice.answer().outcome(), notice.answer().quantity());
                if (line != null) {
                    coop.ui.CoopFeed.post(line, notice.kind() == CoopPartnerRequests.Notice.Kind.ASKED
                            ? Misc.getHighlightColor() : Color.WHITE);
                }
            } catch (RuntimeException | LinkageError ex) {
                // a feed line is never worth failing the pump over
            }
        }
    }

    /**
     * A new cargo object, attached to no fleet, holding the partner's stacks: what the intel page and
     * the exchange dialog's cargo screen draw. A stack whose commodity, weapon, wing or item this
     * install does not know is left out rather than drawn as a broken icon.
     */
    public static CargoAPI viewCargo(CoopPartnerInventory.Hold hold) {
        return viewCargo(hold == null ? null : hold.stacks());
    }

    /** The same look-only cargo object for any list of wire stacks (a storage locker's, #84). */
    public static CargoAPI viewCargo(List<CoopGift.Stack> stacks) {
        CargoAPI cargo = Global.getFactory().createCargo(true);
        if (stacks == null) {
            return cargo;
        }
        for (CoopGift.Stack stack : stacks) {
            try {
                CargoAPI.CargoItemType type = CargoAPI.CargoItemType.valueOf(stack.type());
                if (!known(type, stack.id())) {
                    continue;
                }
                cargo.addItems(type, itemData(type, stack), stack.quantity());
            } catch (RuntimeException | LinkageError ex) {
                // Skipped; the rest still draws.
            }
        }
        try {
            cargo.sort();
        } catch (RuntimeException | LinkageError ignored) {
            // unsorted is still readable
        }
        return cargo;
    }

    /** Whether this install has the spec a stack names. */
    static boolean known(CargoAPI.CargoItemType type, String id) {
        if (type == null || id == null || id.isEmpty()) {
            return false;
        }
        try {
            SettingsAPI settings = Global.getSettings();
            return switch (type) {
                case RESOURCES -> settings.getCommoditySpec(id) != null;
                case WEAPONS -> settings.getWeaponSpec(id) != null;
                case FIGHTER_CHIP -> settings.getFighterWingSpec(id) != null;
                case SPECIAL -> settings.getSpecialItemSpec(id) != null;
                default -> false;
            };
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }
}
