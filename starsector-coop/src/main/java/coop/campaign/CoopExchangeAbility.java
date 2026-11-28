package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoPickerListener;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.FleetMemberPickerListener;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.InteractionDialogPlugin;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.combat.EngagementResultAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.abilities.BaseDurationAbility;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Archon track, answers 5a and 7a: "Partner Exchange" on the ability bar. Opens a small dialog to
 * give one of your ships, or some of your cargo, straight to your partner (see {@link CoopGift}).
 * Local only: listed in {@code CoopAbilityArbiter.LOCAL_ABILITIES}.
 */
public class CoopExchangeAbility extends BaseDurationAbility {

    /** Matches the {@code abilities.csv} row. */
    public static final String ABILITY_ID = "coop_exchange";

    @Override
    protected void activateImpl() {
        try {
            CampaignFleetAPI fleet = Global.getSector().getPlayerFleet();
            if (fleet != null && getFleet() == fleet) {
                Global.getSector().getCampaignUI().showInteractionDialog(new ExchangeDialog(), fleet);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopExchangeAbility.class, "Coop could not open the partner exchange", ex);
        }
    }

    @Override protected void applyEffect(float amount, float level) { }
    @Override protected void deactivateImpl() { }
    @Override protected void cleanupImpl() { }

    @Override
    public boolean isUsable() {
        CoopGift gift = CoopGift.active();
        return super.isUsable() && gift != null && gift.canSend();
    }

    @Override
    public void createTooltip(TooltipMakerAPI tooltip, boolean expanded) {
        tooltip.addTitle("Partner Exchange");
        tooltip.addPara("Give one of your ships, or some of your cargo, straight to your partner."
                + " Officers stay with you. Needs a connected partner.", 10f);
    }

    @Override
    public boolean hasTooltip() {
        return true;
    }

    /** Ships that may be given: everything but the flagship, and never the last ship. */
    static List<FleetMemberAPI> giveable(CampaignFleetAPI fleet) {
        List<FleetMemberAPI> out = new ArrayList<>();
        List<FleetMemberAPI> all = fleet.getFleetData().getMembersListCopy();
        if (all.size() < 2) {
            return out;
        }
        for (FleetMemberAPI member : all) {
            if (!member.isFlagship()) {
                out.add(member);
            }
        }
        return out;
    }

    private static final class ExchangeDialog implements InteractionDialogPlugin {
        private static final Object SHIP = "coop.exchange.ship";
        private static final Object CARGO = "coop.exchange.cargo";
        private static final Object LEAVE = "coop.exchange.leave";
        private InteractionDialogAPI dialog;

        @Override
        public void init(InteractionDialogAPI dialog) {
            this.dialog = dialog;
            dialog.getTextPanel().addPara("Hand a ship or cargo to your partner. It arrives in their"
                    + " fleet in a moment. Officers stay with you.");
            options();
        }

        private void options() {
            dialog.getOptionPanel().clearOptions();
            dialog.getOptionPanel().addOption("Give a ship", SHIP);
            dialog.getOptionPanel().addOption("Send cargo", CARGO);
            dialog.getOptionPanel().addOption("Leave", LEAVE);
            dialog.setOptionOnEscape("Leave", LEAVE);
        }

        @Override
        public void optionSelected(String optionText, Object optionData) {
            try {
                if (optionData == LEAVE) {
                    dialog.dismiss();
                } else if (optionData == SHIP) {
                    pickShip();
                } else if (optionData == CARGO) {
                    pickCargo();
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopExchangeAbility.class, "Coop partner exchange failed", ex);
                dialog.getTextPanel().addPara("Something went wrong; nothing was sent.");
            }
        }

        private void pickShip() {
            final CampaignFleetAPI fleet = Global.getSector().getPlayerFleet();
            List<FleetMemberAPI> pool = giveable(fleet);
            if (pool.isEmpty()) {
                dialog.getTextPanel().addPara("You have no ship to spare: your flagship and your last"
                        + " ship stay with you.");
                return;
            }
            dialog.showFleetMemberPickerDialog("Give a ship to your partner", "Give", "Cancel", 3, 7,
                    58f, true, false, pool, new FleetMemberPickerListener() {
                        @Override
                        public void pickedFleetMembers(List<FleetMemberAPI> members) {
                            if (members == null || members.isEmpty()) {
                                return;
                            }
                            giveShip(fleet, members.get(0));
                        }

                        @Override
                        public void cancelledFleetMemberPicking() {
                        }
                    });
        }

        private void giveShip(final CampaignFleetAPI fleet, final FleetMemberAPI member) {
            CoopGift gift = CoopGift.active();
            String detail = CoopCampaignReplicator.encodeShipForGift(member);
            if (gift == null || detail == null) {
                dialog.getTextPanel().addPara("That ship could not be packed up; you kept it.");
                return;
            }
            boolean sent = gift.giveShip(detail, () -> {
                if (member.getCaptain() != null && !member.getCaptain().isDefault()) {
                    // The officer stays with this player, unassigned, as when a ship is stored.
                    member.setCaptain(Global.getFactory().createPerson());
                }
                fleet.getFleetData().removeFleetMember(member);
                fleet.getFleetData().setSyncNeeded();
            });
            dialog.getTextPanel().addPara(sent ? "Gave the " + member.getShipName() + " to your partner."
                    : "Nothing was sent; you kept the " + member.getShipName() + ".");
            CoopLog.info(CoopExchangeAbility.class, "Coop gift ship " + member.getShipName() + " sent=" + sent);
        }

        private void pickCargo() {
            final CampaignFleetAPI fleet = Global.getSector().getPlayerFleet();
            CargoAPI copy = Global.getFactory().createCargo(false);
            for (CargoStackAPI stack : fleet.getCargo().getStacksCopy()) {
                if (!stack.isNull() && stack.getSize() > 0f) {
                    copy.addItems(stack.getType(), stack.getData(), stack.getSize());
                }
            }
            copy.sort();
            dialog.showCargoPickerDialog("Send cargo to your partner", "Send", "Cancel", true, 310f, copy,
                    new CargoPickerListener() {
                        @Override
                        public void pickedCargo(CargoAPI picked) {
                            if (picked == null || picked.isEmpty()) {
                                return;
                            }
                            sendCargo(fleet, picked);
                        }

                        @Override
                        public void cancelledCargoSelection() {
                        }

                        @Override
                        public void recreateTextPanel(TooltipMakerAPI panel, CargoAPI cargo,
                                                      CargoStackAPI pickedUp, boolean pickedUpFromSource,
                                                      CargoAPI combined) {
                        }
                    });
        }

        private void sendCargo(final CampaignFleetAPI fleet, final CargoAPI picked) {
            List<CoopGift.Stack> stacks = new ArrayList<>();
            for (CargoStackAPI stack : picked.getStacksCopy()) {
                CoopGift.Stack wire = toWire(stack);
                if (wire != null) {
                    stacks.add(wire);
                }
            }
            CoopGift gift = CoopGift.active();
            boolean sent = gift != null && !stacks.isEmpty() && gift.giveCargo(stacks, () -> {
                for (CargoStackAPI stack : picked.getStacksCopy()) {
                    fleet.getCargo().removeItems(stack.getType(), stack.getData(), stack.getSize());
                }
            });
            dialog.getTextPanel().addPara(sent ? "Sent " + stacks.size() + " stack"
                    + (stacks.size() == 1 ? "" : "s") + " to your partner." : "Nothing was sent.");
        }

        /** A vanilla stack as a wire stack; null for anything this cannot name (it stays here). */
        static CoopGift.Stack toWire(CargoStackAPI stack) {
            if (stack == null || stack.isNull() || stack.getSize() <= 0f) {
                return null;
            }
            String id;
            String data = "";
            if (stack.isCommodityStack()) {
                id = stack.getCommodityId();
            } else if (stack.isWeaponStack()) {
                id = stack.getWeaponSpecIfWeapon().getWeaponId();
            } else if (stack.isFighterWingStack()) {
                id = stack.getFighterWingSpecIfWing().getId();
            } else if (stack.isSpecialStack()) {
                id = stack.getSpecialDataIfSpecial().getId();
                data = stack.getSpecialDataIfSpecial().getData();
            } else {
                return null;
            }
            return new CoopGift.Stack(stack.getType().name(), id, data, stack.getSize());
        }

        @Override public void optionMousedOver(String optionText, Object optionData) { }
        @Override public void advance(float amount) { }
        @Override public void backFromEngagement(EngagementResultAPI battleResult) { }
        @Override public Object getContext() { return null; }
        @Override public Map<String, MemoryAPI> getMemoryMap() { return null; }
    }
}
