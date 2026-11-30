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
import com.fs.starfarer.api.util.Misc;
import coop.ui.CoopSessionIntelFeed;
import coop.ui.CoopSessionIntelModel;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Archon track, answers 5a and 7a: "Partner Exchange" on the ability bar. Opens a small dialog to
 * give some of your ships, or some of your cargo, straight to your partner (see {@link CoopGift}).
 * Local only: listed in {@code CoopAbilityArbiter.LOCAL_ABILITIES}. The words it shows are in
 * {@link CoopExchangeText}.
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
        tooltip.addPara("Give ships or cargo straight to your co-op partner. You can pick several ships"
                + " at once; your flagship stays with you. Officers stay with you too, and an AI core"
                + " goes back into your cargo.", 10f);
        CoopExchangeText.Availability status = availability();
        try {
            tooltip.addPara(status.line(), 10f, status.ready() ? Misc.getPositiveHighlightColor()
                    : Misc.getNegativeHighlightColor(), status.highlight());
        } catch (RuntimeException | LinkageError ex) {
            tooltip.addPara(status.line(), 10f);
        }
    }

    /** Whether a gift can go now, and why not, from the session page's model. */
    private static CoopExchangeText.Availability availability() {
        CoopGift gift = CoopGift.active();
        boolean canSend = gift != null && gift.canSend();
        try {
            CoopSessionIntelModel model = CoopSessionIntelFeed.currentModel();
            return CoopExchangeText.availability(canSend, model.localRole(), model.sessionState(),
                    model.partnerName());
        } catch (RuntimeException | LinkageError ex) {
            return CoopExchangeText.availability(canSend, null, null, null);
        }
    }

    /** The partner's display name, or "" when the session page has none. */
    static String partnerName() {
        try {
            return CoopSessionIntelFeed.currentModel().partnerName();
        } catch (RuntimeException | LinkageError ex) {
            return "";
        }
    }

    @Override
    public boolean hasTooltip() {
        return true;
    }

    /**
     * Ships that may be given: everything but the flagship, and never the last ship. A ship whose
     * captain is an integrated AI core ({@link #hasLockedCaptain}) is not offered either.
     */
    static List<FleetMemberAPI> giveable(CampaignFleetAPI fleet) {
        List<FleetMemberAPI> out = new ArrayList<>();
        List<FleetMemberAPI> all = fleet.getFleetData().getMembersListCopy();
        if (all.size() < 2) {
            return out;
        }
        for (FleetMemberAPI member : all) {
            if (!member.isFlagship() && !hasLockedCaptain(member)) {
                out.add(member);
            }
        }
        return out;
    }

    /** The names of the ships {@link #giveable} leaves out for an integrated AI core, for one line. */
    static List<String> lockedShipNames(CampaignFleetAPI fleet) {
        List<String> out = new ArrayList<>();
        for (FleetMemberAPI member : fleet.getFleetData().getMembersListCopy()) {
            if (!member.isFlagship() && hasLockedCaptain(member)) {
                out.add(member.getShipName());
            }
        }
        return out;
    }

    /**
     * Whether this ship's captain may never leave it: vanilla's {@code Misc.isUnremovable} flag, set when
     * the player integrates an AI core into an automated ship with a story point. The gift carries no
     * captain, and {@link #releaseCaptainForGift} would put the core back into the giver's cargo: an
     * un-integration vanilla does not allow, and a free core. Such a ship stays with the giver, as
     * vanilla's own refit and officer screens keep the core in it.
     */
    static boolean hasLockedCaptain(FleetMemberAPI member) {
        try {
            com.fs.starfarer.api.characters.PersonAPI captain = member.getCaptain();
            if (captain == null || captain.isDefault()) {
                return false;
            }
            // Misc.isUnremovable's own test, read here so this check needs no Misc class init.
            MemoryAPI memory = captain.getMemoryWithoutUpdate();
            return memory != null && memory.is(Misc.CAPTAIN_UNREMOVABLE, true);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /**
     * Whether the partner is fighting a battle right now. Ship gifts wait for it to end: the gift
     * reaches the partner only after their battle (inbound is parked while it runs), so a ship given
     * while its Fight Alongside mirror fights there would arrive in their fleet even if it was
     * destroyed, and the battle's loss report would find nothing to remove here. Cargo is not in a
     * battle, so it can still go.
     */
    static boolean partnerInBattle() {
        try {
            coop.combat.CoopBattleBridge bridge = coop.combat.CoopBattleBridge.active();
            return bridge != null && bridge.isRemoteBattleActive();
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /**
     * The captain stays with the giver, as when a ship is stored: an officer stays on the books,
     * unassigned; an AI core goes back into the cargo hold, as vanilla's refit screen does when
     * a core is taken out. Before this, the core left with the ship's member object and was gone.
     */
    static void releaseCaptainForGift(FleetMemberAPI member, CargoAPI giverCargo) {
        com.fs.starfarer.api.characters.PersonAPI captain = member.getCaptain();
        if (captain == null || captain.isDefault() || captain.isPlayer()) {
            return;
        }
        String coreId = captain.isAICore() ? captain.getAICoreId() : null;
        member.setCaptain(Global.getFactory().createPerson());
        if (coreId != null && !coreId.isEmpty() && giverCargo != null) {
            giverCargo.addCommodity(coreId, 1f);
        }
    }

    /**
     * A vanilla stack as a wire stack; null for anything this cannot name (it stays here). Shared by
     * a cargo gift and the partner's look-only view of this hold ({@link CoopPartnerInventoryLive}).
     */
    static CoopGift.Stack stackToWire(CargoStackAPI stack) {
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

    /** This fleet's three capacities now; null with no fleet. */
    static CoopSendCargoRoom.Room myRoom() {
        CampaignFleetAPI fleet = Global.getSector() == null ? null : Global.getSector().getPlayerFleet();
        CargoAPI cargo = fleet == null ? null : fleet.getCargo();
        return cargo == null ? null : roomOf(cargo);
    }

    /** A live cargo's three capacities, as vanilla's {@code $cargoRoom} / {@code $fuelRoom} / {@code $crewRoom}. */
    static CoopSendCargoRoom.Room roomOf(CargoAPI cargo) {
        try {
            cargo.updateSpaceUsed(); // cached by the engine; a gift just added must count
        } catch (RuntimeException | LinkageError ignored) {
            // a stale read is still worth showing
        }
        return new CoopSendCargoRoom.Room(cargo.getSpaceUsed(), cargo.getMaxCapacity(), cargo.getFuel(),
                cargo.getMaxFuel(), cargo.getTotalPersonnel(), cargo.getMaxPersonnel());
    }

    /** The partner's room from their last picture less what was sent since; null when unknown. */
    static CoopSendCargoRoom.Room partnerRoomNow() {
        CoopPartnerInventory.Received view = CoopPartnerInventory.partnerView();
        return view == null ? null
                : CoopSendCargoRoom.partnerRoomNow(view.hold(), view.receivedAtMillis(), System.currentTimeMillis());
    }

    /** What a picked cargo takes. */
    static CoopSendCargoRoom.Load loadOf(CargoAPI cargo) {
        return cargo == null ? CoopSendCargoRoom.Load.NONE : loadOf(cargo.getStacksCopy());
    }

    /**
     * What some stacks take: fuel and personnel (crew, marines) each against their own limit, the rest
     * by the engine's own cargo space per stack.
     */
    static CoopSendCargoRoom.Load loadOf(List<CargoStackAPI> stacks) {
        float space = 0f;
        float fuel = 0f;
        float personnel = 0f;
        if (stacks != null) {
            for (CargoStackAPI stack : stacks) {
                try {
                    if (stack == null || stack.isNull() || stack.getSize() <= 0f) {
                        continue;
                    }
                    if (stack.isFuelStack()) {
                        fuel += stack.getSize();
                    } else if (stack.isPersonnelStack()) {
                        personnel += stack.getSize();
                    } else {
                        space += stack.getCargoSpace();
                    }
                } catch (RuntimeException | LinkageError ex) {
                    // one unreadable stack costs exactly itself
                }
            }
        }
        return new CoopSendCargoRoom.Load(space, fuel, personnel);
    }

    private static final class ExchangeDialog implements InteractionDialogPlugin {
        private static final Object SHIP = "coop.exchange.ship";
        private static final Object CARGO = "coop.exchange.cargo";
        private static final Object LEAVE = "coop.exchange.leave";
        private static final Object VIEW_SHIPS = "coop.exchange.viewShips";
        private static final Object VIEW_CARGO = "coop.exchange.viewCargo";
        private static final Object SEND_ANYWAY = "coop.exchange.sendAnyway";
        private static final Object BACK = "coop.exchange.back";
        private InteractionDialogAPI dialog;
        /** A pick that does not fit the partner's room, waiting for Send anyway or Back (#143). */
        private CargoAPI oversizedPick;

        @Override
        public void init(InteractionDialogAPI dialog) {
            this.dialog = dialog;
            dialog.getTextPanel().addPara(CoopPartnerInventory.viewOn()
                    ? CoopExchangeText.introWithViews(partnerName()) : CoopExchangeText.intro(partnerName()));
            options();
        }

        private void options() {
            dialog.getOptionPanel().clearOptions();
            dialog.getOptionPanel().addOption("Give ships", SHIP);
            dialog.getOptionPanel().addOption("Send cargo", CARGO);
            // Archon track coop.partnerInventory: look-only views of the partner's fleet and hold.
            if (CoopPartnerInventory.viewOn()) {
                dialog.getOptionPanel().addOption(CoopExchangeText.viewShipsOption(partnerName()), VIEW_SHIPS);
                dialog.getOptionPanel().addOption(CoopExchangeText.viewCargoOption(partnerName()), VIEW_CARGO);
            }
            dialog.getOptionPanel().addOption("Leave", LEAVE);
            dialog.setOptionOnEscape("Leave", LEAVE);
        }

        @Override
        public void optionSelected(String optionText, Object optionData) {
            try {
                if (optionData == LEAVE) {
                    dialog.dismiss();
                } else if (optionData == SEND_ANYWAY) {
                    CargoAPI pick = oversizedPick;
                    oversizedPick = null;
                    options();
                    if (pick != null) {
                        sendCargo(Global.getSector().getPlayerFleet(), pick);
                    }
                } else if (optionData == BACK) {
                    oversizedPick = null;
                    dialog.getTextPanel().addPara("Nothing was sent; the cargo is still in your hold.");
                    options();
                } else if (optionData == SHIP) {
                    pickShip();
                } else if (optionData == CARGO) {
                    pickCargo();
                } else if (optionData == VIEW_SHIPS) {
                    viewPartnerShips();
                } else if (optionData == VIEW_CARGO) {
                    viewPartnerCargo();
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopExchangeAbility.class, "Coop partner exchange failed", ex);
                dialog.getTextPanel().addPara("Something went wrong, so the exchange stopped. Check your"
                        + " fleet and cargo before trying again; starsector.log has the details.");
            }
        }

        private void pickShip() {
            final CampaignFleetAPI fleet = Global.getSector().getPlayerFleet();
            if (partnerInBattle()) {
                dialog.getTextPanel().addPara(CoopExchangeText.shipsWaitForBattle(partnerName()));
                return;
            }
            List<String> locked = lockedShipNames(fleet);
            if (!locked.isEmpty()) {
                dialog.getTextPanel().addPara(CoopExchangeText.integratedCoresStay(locked));
            }
            List<FleetMemberAPI> pool = giveable(fleet);
            if (pool.isEmpty()) {
                dialog.getTextPanel().addPara("You have no ship to spare: your flagship and your last"
                        + " ship stay with you.");
                return;
            }
            dialog.showFleetMemberPickerDialog("Give ships to " + CoopExchangeText.partner(partnerName()),
                    "Give", "Cancel", 3, 7, 58f, true, true, pool, new FleetMemberPickerListener() {
                        @Override
                        public void pickedFleetMembers(List<FleetMemberAPI> members) {
                            if (members == null || members.isEmpty()) {
                                return;
                            }
                            giveShips(fleet, members);
                        }

                        @Override
                        public void cancelledFleetMemberPicking() {
                        }
                    });
        }

        /** One gift per ship, each removed only once its own send went through. */
        private void giveShips(final CampaignFleetAPI fleet, final List<FleetMemberAPI> members) {
            List<String> given = new ArrayList<>();
            List<String> kept = new ArrayList<>();
            if (partnerInBattle()) {
                // The battle started while the picker was open: keep every ship (see partnerInBattle).
                dialog.getTextPanel().addPara(CoopExchangeText.shipsWaitForBattle(partnerName()));
                return;
            }
            for (FleetMemberAPI member : members) {
                if (member == null || member.isFlagship()) {
                    continue; // the picker never offers the flagship; a stale pick still cannot take it
                }
                if (hasLockedCaptain(member)) {
                    kept.add(member.getShipName()); // never offered either; its core cannot leave the ship
                    continue;
                }
                (giveShip(fleet, member) ? given : kept).add(member.getShipName());
            }
            dialog.getTextPanel().addPara(CoopExchangeText.shipsGiven(given, kept, partnerName()));
        }

        private boolean giveShip(final CampaignFleetAPI fleet, final FleetMemberAPI member) {
            CoopGift gift = CoopGift.active();
            String detail = CoopCampaignReplicator.encodeShipForGift(member);
            if (gift == null || detail == null) {
                CoopLog.info(CoopExchangeAbility.class, "Coop gift ship " + member.getShipName()
                        + " could not be packed up; kept");
                return false;
            }
            boolean sent = gift.giveShip(detail, () -> {
                releaseCaptainForGift(member, fleet.getCargo());
                fleet.getFleetData().removeFleetMember(member);
                fleet.getFleetData().setSyncNeeded();
            });
            CoopLog.info(CoopExchangeAbility.class, "Coop gift ship " + member.getShipName() + " sent=" + sent);
            return sent;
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
            dialog.showCargoPickerDialog("Send cargo to " + CoopExchangeText.partner(partnerName()), "Send",
                    "Cancel", true, 310f, copy,
                    new CargoPickerListener() {
                        @Override
                        public void pickedCargo(CargoAPI picked) {
                            if (picked == null || picked.isEmpty()) {
                                return;
                            }
                            // Read again at the click: the partner's picture may have moved on.
                            String over = CoopSendCargoRoom.overflow(partnerRoomNow(), loadOf(picked),
                                    partnerName());
                            if (over.isEmpty()) {
                                sendCargo(fleet, picked);
                                return;
                            }
                            oversizedPick = picked;
                            dialog.getTextPanel().addPara(CoopSendCargoRoom.confirmOversized(over),
                                    Misc.getNegativeHighlightColor());
                            dialog.getOptionPanel().clearOptions();
                            dialog.getOptionPanel().addOption("Send anyway", SEND_ANYWAY);
                            dialog.getOptionPanel().addOption("Back", BACK);
                            dialog.setOptionOnEscape("Back", BACK);
                        }

                        @Override
                        public void cancelledCargoSelection() {
                        }

                        /** Both fleets' free room, before and after what is picked so far (#143). */
                        @Override
                        public void recreateTextPanel(TooltipMakerAPI panel, CargoAPI cargo,
                                                      CargoStackAPI pickedUp, boolean pickedUpFromSource,
                                                      CargoAPI combined) {
                            drawRoom(panel, combined);
                        }
                    });
        }

        /** The send-cargo side panel; a failure costs the panel, never the picker. */
        private static void drawRoom(TooltipMakerAPI panel, CargoAPI picked) {
            try {
                CoopPartnerInventory.Received view = CoopPartnerInventory.partnerView();
                long now = System.currentTimeMillis();
                String age = view == null ? "" : CoopPartnerInventory.age(view.receivedAtMillis(), now);
                List<CoopSendCargoRoom.Line> lines = CoopSendCargoRoom.panel(myRoom(), partnerRoomNow(), age,
                        CoopPartnerInventory.viewOn(), loadOf(picked), partnerName());
                float pad = 0f;
                for (CoopSendCargoRoom.Line line : lines) {
                    if (line.warn()) {
                        panel.addPara(line.text(), Misc.getNegativeHighlightColor(), pad);
                    } else {
                        panel.addPara(line.text(), pad);
                    }
                    pad = 10f;
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopExchangeAbility.class, "Coop could not draw the send-cargo room panel", ex);
            }
        }

        /**
         * The partner's mirror fleet beside this player's, in the dialog's visual panel, with the
         * game's own ship tooltips. The mirror already carries every ship, officer, CR and (with
         * coop.partnerInventory on) the real loadouts; nothing here touches it.
         */
        private void viewPartnerShips() {
            CampaignFleetAPI me = Global.getSector().getPlayerFleet();
            CampaignFleetAPI partner = coop.ui.CoopPartnerWatch.currentFleet();
            int ships = partner == null || partner.getFleetData() == null ? 0 : partner.getFleetData().getNumMembers();
            if (ships <= 0) {
                dialog.getTextPanel().addPara(CoopExchangeText.partnerShipsMissing(partnerName()));
                return;
            }
            dialog.getVisualPanel().showFleetInfo("Your fleet", me,
                    capitalized(CoopExchangeText.possessive(partnerName())) + " fleet", partner);
            dialog.getTextPanel().addPara(CoopExchangeText.partnerShipsShown(partnerName(), ships));
        }

        /**
         * The partner's last cargo picture in the game's cargo screen. The screen holds a new cargo
         * object attached to no fleet, so whatever the player clicks in it, nothing moves anywhere.
         */
        private void viewPartnerCargo() {
            final CoopPartnerInventory.Received view = CoopPartnerInventory.partnerView();
            if (view == null) {
                dialog.getTextPanel().addPara(CoopExchangeText.partnerCargoMissing(partnerName()));
                return;
            }
            CargoAPI copy = CoopPartnerInventoryLive.viewCargo(view.hold());
            final String note = CoopExchangeText.partnerCargoNote(partnerName(),
                    CoopPartnerInventory.summary(view.hold()),
                    CoopPartnerInventory.age(view.receivedAtMillis(), System.currentTimeMillis()));
            dialog.showCargoPickerDialog(CoopExchangeText.partnerCargoTitle(partnerName()), "Close", "Back",
                    true, 310f, copy, new CargoPickerListener() {
                        @Override
                        public void pickedCargo(CargoAPI picked) {
                            if (picked != null && !picked.isEmpty()) {
                                dialog.getTextPanel().addPara(CoopExchangeText.partnerCargoNothingTaken(partnerName()));
                            }
                        }

                        @Override
                        public void cancelledCargoSelection() {
                        }

                        @Override
                        public void recreateTextPanel(TooltipMakerAPI panel, CargoAPI cargo,
                                                      CargoStackAPI pickedUp, boolean pickedUpFromSource,
                                                      CargoAPI combined) {
                            panel.addPara(note, 0f);
                        }

                        /** The logistics strip would show this player's own capacity, not the partner's. */
                        @Override
                        public boolean withLogistics() {
                            return false;
                        }

                        @Override
                        public boolean withReset() {
                            return false;
                        }
                    });
        }

        private static String capitalized(String text) {
            return text == null || text.isEmpty() ? "" : Character.toUpperCase(text.charAt(0)) + text.substring(1);
        }

        private void sendCargo(final CampaignFleetAPI fleet, final CargoAPI picked) {
            List<CoopGift.Stack> stacks = new ArrayList<>();
            final List<CargoStackAPI> going = new ArrayList<>();
            List<CoopExchangeText.Item> items = new ArrayList<>();
            for (CargoStackAPI stack : picked.getStacksCopy()) {
                CoopGift.Stack wire = stackToWire(stack);
                if (wire != null) {
                    stacks.add(wire);
                    going.add(stack);
                    items.add(new CoopExchangeText.Item(displayName(stack, wire.id()), stack.getSize()));
                }
            }
            CoopGift gift = CoopGift.active();
            // Only what went on the wire leaves the hold: a stack stackToWire cannot name stays here
            // rather than being removed with nothing sent for it.
            final CoopSendCargoRoom.Load load = loadOf(going);
            boolean sent = gift != null && !stacks.isEmpty() && gift.giveCargo(stacks, () -> {
                for (CargoStackAPI stack : going) {
                    fleet.getCargo().removeItems(stack.getType(), stack.getData(), stack.getSize());
                }
            });
            if (sent) {
                // The partner's picture does not have this gift yet; count it against their room.
                CoopSendCargoRoom.noteSent(load, System.currentTimeMillis());
            }
            dialog.getTextPanel().addPara(sent ? CoopExchangeText.cargoSent(items, partnerName())
                    : "Nothing was sent; the cargo is still in your hold.");
        }

        /** What the cargo screen calls this stack, or its id when the engine has no name for it. */
        static String displayName(CargoStackAPI stack, String fallback) {
            try {
                String name = stack.getDisplayName();
                return name == null || name.trim().isEmpty() ? fallback : name;
            } catch (RuntimeException | LinkageError ex) {
                return fallback;
            }
        }

        @Override public void optionMousedOver(String optionText, Object optionData) { }
        @Override public void advance(float amount) { }
        @Override public void backFromEngagement(EngagementResultAPI battleResult) { }
        @Override public Object getContext() { return null; }
        @Override public Map<String, MemoryAPI> getMemoryMap() { return null; }
    }
}
