package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.SpecialItemData;
import coop.config.CoopArchonMode;
import coop.config.CoopOptionsRegistry;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.List;

/**
 * The engine half of {@link CoopPartnerInventory}: reads this player's own hold, and builds the
 * look-only cargo object the screens draw from the partner's picture. Every call is wrapped; a
 * throwable out of here would take an intel page or a dialog down with it.
 */
public final class CoopPartnerInventoryLive implements CoopPartnerInventory.Engine {

    private static boolean readFailureLogged;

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
                    cargo.getTotalPersonnel(), Math.round(cargo.getMaxPersonnel()), kept, cut[0]);
        } catch (RuntimeException | LinkageError ex) {
            if (!readFailureLogged) {
                readFailureLogged = true;
                CoopLog.warn(CoopPartnerInventoryLive.class, "Coop could not read this fleet's cargo for the partner", ex);
            }
            return null;
        }
    }

    /**
     * A new cargo object, attached to no fleet, holding the partner's stacks: what the intel page and
     * the exchange dialog's cargo screen draw. A stack whose commodity, weapon, wing or item this
     * install does not know is left out rather than drawn as a broken icon.
     */
    public static CargoAPI viewCargo(CoopPartnerInventory.Hold hold) {
        CargoAPI cargo = Global.getFactory().createCargo(true);
        if (hold == null) {
            return cargo;
        }
        for (CoopGift.Stack stack : hold.stacks()) {
            try {
                CargoAPI.CargoItemType type = CargoAPI.CargoItemType.valueOf(stack.type());
                if (!known(type, stack.id())) {
                    continue;
                }
                Object data = type == CargoAPI.CargoItemType.SPECIAL
                        ? new SpecialItemData(stack.id(), stack.data().isEmpty() ? null : stack.data())
                        : stack.id();
                cargo.addItems(type, data, stack.quantity());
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
