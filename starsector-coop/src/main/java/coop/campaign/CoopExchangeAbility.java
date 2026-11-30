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
import coop.util.CoopGuard;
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
        // Issue #110: asked every frame by the ability bar; a gift model that throws reads as "not
        // now" for that frame, with one rate-limited WARN, never as a crash.
        return super.isUsable() && CoopGuard.test(CoopExchangeAbility.class, "exchange usable check", () -> {
            CoopGift gift = CoopGift.active();
            return gift != null && gift.canSend();
        }, false);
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

    /**
     * Issue #116: the exchange registers with {@link coop.ui.CoopLinkScreens} while it is open. A
     * drop closes it so the reconnect dialog can take the slot; with a picker or the look-only cargo
     * screen up it closes as soon as that goes. Nothing is half-done either way: a gift leaves this
     * fleet only once its send went through ({@link CoopGift#give}), and a pick confirmed after the
     * drop is refused there with a line.
     */
    private static final class ExchangeDialog implements InteractionDialogPlugin, coop.ui.CoopLinkScreens.Screen {
        private static final Object SHIP = "coop.exchange.ship";
        private static final Object CARGO = "coop.exchange.cargo";
        private static final Object LEAVE = "coop.exchange.leave";
        private static final Object VIEW_SHIPS = "coop.exchange.viewShips";
        private static final Object VIEW_CARGO = "coop.exchange.viewCargo";
        private static final Object REQUESTS = "coop.exchange.requests";
        private static final Object MY_REQUESTS = "coop.exchange.myRequests";
        private static final Object WITHDRAW_ALL = "coop.exchange.withdrawAll";
        private static final Object BACK = "coop.exchange.back";
        /** Request options carry their request's id after one of these prefixes (#84). */
        private static final String SEND_PREFIX = "coop.exchange.req.send:";
        private static final String DECLINE_PREFIX = "coop.exchange.req.decline:";
        /** How many of the partner's requests one page of options answers. */
        private static final int REQUESTS_PER_PAGE = 6;
        private InteractionDialogAPI dialog;
        /** A picker or the look-only cargo screen is up over the dialog. */
        private boolean pickerOpen;
        /** The link dropped: close at the first moment no picker is up. */
        private boolean closeForLink;
        private boolean gone;
        private static final Object SEND_ANYWAY = "coop.exchange.sendAnyway";
        /** A pick that does not fit the partner's room, waiting for Send anyway or Back (#143). */
        private CargoAPI oversizedPick;

        @Override
        public void init(InteractionDialogAPI dialog) {
            this.dialog = dialog;
            coop.ui.CoopLinkScreens.registerWithCurrent(this);
            // Issue #110: an engine callback. A dialog whose options never went up has no way out, so
            // a failure here closes it again; the player is back on the map, nothing was given.
            boolean opened = CoopGuard.run(CoopExchangeAbility.class, "exchange dialog open", () -> {
                dialog.getTextPanel().addPara(CoopPartnerInventory.viewOn()
                        ? CoopExchangeText.introWithViews(partnerName()) : CoopExchangeText.intro(partnerName()));
                options();
            });
            if (!opened) {
                // Fork #28: through leave(), so the screen also stops listening to the link; a bare
                // dismiss left it registered, and the next drop "closed" a dialog that was not there.
                leave();
            }
        }

        /**
         * Issue #110: the pickers call back straight from the engine. A failure is logged and said in
         * the dialog, the same way {@link #optionSelected} reports one.
         */
        private void guardedPick(String step, Runnable body) {
            if (!CoopGuard.run(CoopExchangeAbility.class, step, body)) {
                CoopGuard.run(CoopExchangeAbility.class, "exchange failure line", () ->
                        dialog.getTextPanel().addPara("Something went wrong, so the exchange stopped. Check"
                                + " your fleet and cargo before trying again; starsector.log has the details."));
            }
        }

        private void options() {
            dialog.getOptionPanel().clearOptions();
            dialog.getOptionPanel().addOption("Give ships", SHIP);
            dialog.getOptionPanel().addOption("Send cargo", CARGO);
            // Archon track coop.partnerInventory: look-only views of the partner's fleet and hold.
            if (CoopPartnerInventory.viewOn()) {
                dialog.getOptionPanel().addOption(CoopExchangeText.viewShipsOption(partnerName()), VIEW_SHIPS);
                dialog.getOptionPanel().addOption(CoopExchangeText.viewCargoOption(partnerName()), VIEW_CARGO);
                // #84: the partner's requests, and this player's own, while any are open.
                CoopPartnerRequests requests = CoopPartnerInventory.activeRequests();
                if (requests != null && !requests.incoming().isEmpty()) {
                    dialog.getOptionPanel().addOption(
                            CoopRequestText.requestsOption(partnerName(), requests.incoming().size()), REQUESTS);
                }
                if (requests != null && !requests.outgoing().isEmpty()) {
                    dialog.getOptionPanel().addOption(
                            CoopRequestText.yourRequestsOption(requests.outgoing().size()), MY_REQUESTS);
                }
            }
            dialog.getOptionPanel().addOption("Leave", LEAVE);
            dialog.setOptionOnEscape("Leave", LEAVE);
        }

        @Override
        public void optionSelected(String optionText, Object optionData) {
            try {
                if (optionData == LEAVE) {
                    leave();
                } else if (optionData == SEND_ANYWAY) {
                    CargoAPI pick = oversizedPick;
                    oversizedPick = null;
                    options();
                    if (pick != null) {
                        sendCargo(Global.getSector().getPlayerFleet(), pick);
                    }
                } else if (optionData == SHIP) {
                    pickShip();
                } else if (optionData == CARGO) {
                    pickCargo();
                } else if (optionData == VIEW_SHIPS) {
                    viewPartnerShips();
                } else if (optionData == VIEW_CARGO) {
                    viewPartnerCargo();
                } else if (optionData == REQUESTS) {
                    showRequests();
                } else if (optionData == MY_REQUESTS) {
                    showMyRequests();
                } else if (optionData == WITHDRAW_ALL) {
                    withdrawAll();
                } else if (optionData == BACK) {
                    if (oversizedPick != null) {
                        // #143: Back from the "Send it anyway?" step
                        oversizedPick = null;
                        dialog.getTextPanel().addPara("Nothing was sent; the cargo is still in your hold.");
                    }
                    options();
                } else if (optionData instanceof String data && data.startsWith(SEND_PREFIX)) {
                    sendRequested(data.substring(SEND_PREFIX.length()));
                } else if (optionData instanceof String data && data.startsWith(DECLINE_PREFIX)) {
                    declineRequested(data.substring(DECLINE_PREFIX.length()));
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
            showPicker(() -> dialog.showFleetMemberPickerDialog("Give ships to " + CoopExchangeText.partner(partnerName()),
                    "Give", "Cancel", 3, 7, 58f, true, true, pool, new FleetMemberPickerListener() {
                        @Override
                        public void pickedFleetMembers(List<FleetMemberAPI> members) {
                            pickerClosed();
                            if (members == null || members.isEmpty()) {
                                return;
                            }
                            guardedPick("exchange ship gift", () -> giveShips(fleet, members));
                        }

                        @Override
                        public void cancelledFleetMemberPicking() {
                            pickerClosed();
                        }
                    }));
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
            showPicker(() -> dialog.showCargoPickerDialog("Send cargo to " + CoopExchangeText.partner(partnerName()), "Send",
                    "Cancel", true, 310f, copy,
                    new CargoPickerListener() {
                        @Override
                        public void pickedCargo(CargoAPI picked) {
                            pickerClosed();
                            if (picked == null || picked.isEmpty()) {
                                return;
                            }
                            guardedPick("exchange cargo gift", () -> {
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
                            });
                        }

                        @Override
                        public void cancelledCargoSelection() {
                            pickerClosed();
                        }

                        /** Both fleets' free room, before and after what is picked so far (#143). */
                        @Override
                        public void recreateTextPanel(TooltipMakerAPI panel, CargoAPI cargo,
                                                      CargoStackAPI pickedUp, boolean pickedUpFromSource,
                                                      CargoAPI combined) {
                            drawRoom(panel, combined);
                        }
                    }));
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
            showSpareOfficers();
        }

        /** #84: the partner's officers with no ship, from their last picture, under the ships. */
        private void showSpareOfficers() {
            CoopPartnerInventory.Received view = CoopPartnerInventory.partnerView();
            if (view == null) {
                return;
            }
            List<CoopPartnerInventory.Officer> officers = view.hold().officers();
            if (officers.isEmpty()) {
                dialog.getTextPanel().addPara(CoopRequestText.officersNone(partnerName()));
                return;
            }
            StringBuilder out = new StringBuilder(CoopRequestText.officersHeading()).append(':');
            for (CoopPartnerInventory.Officer officer : officers) {
                out.append("\n- ").append(CoopPartnerInventory.officerLine(officer));
            }
            dialog.getTextPanel().addPara(out.toString());
        }

        /** #84: the partner's storage lockers, from their last picture, beside their cargo. */
        private void showPartnerStorage(CoopPartnerInventory.Hold hold) {
            List<CoopPartnerInventory.Locker> lockers = hold.storage();
            StringBuilder out = new StringBuilder(CoopRequestText.storageIntro(partnerName(), lockers.size()));
            for (CoopPartnerInventory.Locker locker : lockers) {
                out.append("\n- ").append(CoopPartnerInventory.lockerLine(locker, CoopPartnerInventoryLive::displayName));
            }
            dialog.getTextPanel().addPara(out.toString());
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
            showPartnerStorage(view.hold());
            CargoAPI copy = CoopPartnerInventoryLive.viewCargo(view.hold());
            final String note = CoopRequestText.cargoNote(partnerName(),
                    CoopPartnerInventory.summary(view.hold()),
                    CoopPartnerInventory.age(view.receivedAtMillis(), System.currentTimeMillis()));
            showPicker(() -> dialog.showCargoPickerDialog(CoopRequestText.cargoTitle(partnerName()), CoopRequestText.ASK_BUTTON,
                    "Back", true, 310f, copy, new CargoPickerListener() {
                        /**
                         * A pick is a request (#84): the copy is thrown away, nothing moves here,
                         * and the partner chooses whether to send.
                         */
                        @Override
                        public void pickedCargo(CargoAPI picked) {
                            pickerClosed();
                            if (picked != null && !picked.isEmpty()) {
                                askFor(picked);
                            }
                        }

                        @Override
                        public void cancelledCargoSelection() {
                            pickerClosed();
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
                    }));
        }

        /** Each picked stack becomes one request to the partner (#84). */
        private void askFor(CargoAPI picked) {
            CoopPartnerRequests requests = CoopPartnerInventory.activeRequests();
            if (requests == null) {
                dialog.getTextPanel().addPara(CoopRequestText.asked(List.of(), 0, partnerName()));
                return;
            }
            List<CoopExchangeText.Item> items = new ArrayList<>();
            int refused = 0;
            for (CargoStackAPI stack : picked.getStacksCopy()) {
                CoopGift.Stack wire = stackToWire(stack);
                if (wire == null) {
                    continue;
                }
                if (requests.ask(wire, System.currentTimeMillis()) == null) {
                    refused++;
                } else {
                    items.add(new CoopExchangeText.Item(displayName(stack, wire.id()), wire.quantity()));
                }
            }
            CoopLog.info(CoopExchangeAbility.class, "Coop partner request asked=" + items.size()
                    + " refused=" + refused);
            dialog.getTextPanel().addPara(CoopRequestText.asked(items, refused, partnerName()));
            options();
        }

        /** The partner's open requests, each with Send and Say no (#84). */
        private void showRequests() {
            CoopPartnerRequests requests = CoopPartnerInventory.activeRequests();
            List<CoopPartnerRequests.Request> open = requests == null ? List.of() : requests.incoming();
            if (open.isEmpty()) {
                dialog.getTextPanel().addPara(CoopRequestText.requestGone(partnerName()));
                options();
                return;
            }
            int shown = Math.min(REQUESTS_PER_PAGE, open.size());
            dialog.getTextPanel().addPara(CoopRequestText.requestsIntro(partnerName(), open.size(), shown));
            CargoAPI mine = Global.getSector().getPlayerFleet().getCargo();
            dialog.getOptionPanel().clearOptions();
            for (int i = 0; i < shown; i++) {
                CoopPartnerRequests.Request request = open.get(i);
                String item = CoopPartnerInventoryLive.displayName(request.stack());
                float sendable = CoopPartnerRequests.sendable(request, inHold(mine, request.stack()));
                // One String instance for the option and its enabled flag, whatever the panel compares by.
                String sendKey = SEND_PREFIX + request.id();
                dialog.getOptionPanel().addOption(
                        CoopRequestText.sendOption(item, request.stack().quantity(), sendable), sendKey);
                if (!(sendable > 0f)) {
                    dialog.getOptionPanel().setEnabled(sendKey, false);
                }
                dialog.getOptionPanel().addOption(CoopRequestText.declineOption(item, request.stack().quantity()),
                        DECLINE_PREFIX + request.id());
            }
            dialog.getOptionPanel().addOption("Back", BACK);
            dialog.setOptionOnEscape("Back", BACK);
        }

        /** How much of one wire item this cargo holds; 0 for an item this install cannot name. */
        private static float inHold(CargoAPI cargo, CoopGift.Stack stack) {
            try {
                CargoAPI.CargoItemType type = CargoAPI.CargoItemType.valueOf(stack.type());
                return cargo.getQuantity(type, CoopPartnerInventoryLive.itemData(type, stack));
            } catch (RuntimeException | LinkageError ex) {
                return 0f;
            }
        }

        /**
         * One click sends one request through the ordinary gift path, at most once: the request is
         * answered only after the send went through, and an answered request is never offered again.
         */
        private void sendRequested(String id) {
            CoopPartnerRequests requests = CoopPartnerInventory.activeRequests();
            final CoopPartnerRequests.Request request = requests == null ? null : requests.incoming(id);
            if (request == null) {
                dialog.getTextPanel().addPara(CoopRequestText.requestGone(partnerName()));
                showRequestsOrMenu();
                return;
            }
            final CampaignFleetAPI fleet = Global.getSector().getPlayerFleet();
            String item = CoopPartnerInventoryLive.displayName(request.stack());
            final float quantity = CoopPartnerRequests.sendable(request, inHold(fleet.getCargo(), request.stack()));
            if (!(quantity > 0f)) {
                dialog.getTextPanel().addPara(CoopRequestText.noneToSend(item));
                showRequestsOrMenu();
                return;
            }
            final CargoAPI.CargoItemType type = CargoAPI.CargoItemType.valueOf(request.stack().type());
            final Object data = CoopPartnerInventoryLive.itemData(type, request.stack());
            CoopGift.Stack wire = new CoopGift.Stack(request.stack().type(), request.stack().id(),
                    request.stack().data(), quantity);
            CoopGift gift = CoopGift.active();
            boolean sent = gift != null && gift.giveCargo(List.of(wire),
                    () -> fleet.getCargo().removeItems(type, data, quantity));
            if (sent) {
                requests.answer(id, CoopPartnerRequests.Outcome.SENT, quantity);
                dialog.getTextPanel().addPara(CoopRequestText.sent(partnerName(), item, quantity));
            } else {
                dialog.getTextPanel().addPara(CoopRequestText.notSent());
            }
            CoopLog.info(CoopExchangeAbility.class, "Coop partner request " + id + " send qty=" + quantity
                    + " sent=" + sent);
            showRequestsOrMenu();
        }

        private void declineRequested(String id) {
            CoopPartnerRequests requests = CoopPartnerInventory.activeRequests();
            CoopPartnerRequests.Request request = requests == null ? null : requests.incoming(id);
            if (request == null || !requests.answer(id, CoopPartnerRequests.Outcome.DECLINED, 0f)) {
                dialog.getTextPanel().addPara(CoopRequestText.requestGone(partnerName()));
            } else {
                dialog.getTextPanel().addPara(CoopRequestText.declined(partnerName(),
                        CoopPartnerInventoryLive.displayName(request.stack()), request.stack().quantity()));
                CoopLog.info(CoopExchangeAbility.class, "Coop partner request " + id + " declined");
            }
            showRequestsOrMenu();
        }

        private void showRequestsOrMenu() {
            CoopPartnerRequests requests = CoopPartnerInventory.activeRequests();
            if (requests != null && !requests.incoming().isEmpty()) {
                showRequests();
            } else {
                options();
            }
        }

        /** This player's open requests, with a way to take them back (#84). */
        private void showMyRequests() {
            CoopPartnerRequests requests = CoopPartnerInventory.activeRequests();
            List<CoopPartnerRequests.Request> open = requests == null ? List.of() : requests.outgoing();
            if (open.isEmpty()) {
                options();
                return;
            }
            List<String> lines = new ArrayList<>();
            for (CoopPartnerRequests.Request request : open) {
                lines.add(CoopRequestText.requestLine(CoopPartnerInventoryLive.displayName(request.stack()),
                        request.stack().quantity()));
            }
            dialog.getTextPanel().addPara(CoopRequestText.yourRequestsIntro(partnerName(), lines));
            dialog.getOptionPanel().clearOptions();
            dialog.getOptionPanel().addOption(CoopRequestText.WITHDRAW_ALL, WITHDRAW_ALL);
            dialog.getOptionPanel().addOption("Back", BACK);
            dialog.setOptionOnEscape("Back", BACK);
        }

        private void withdrawAll() {
            CoopPartnerRequests requests = CoopPartnerInventory.activeRequests();
            int n = requests == null ? 0 : requests.withdrawAll();
            dialog.getTextPanel().addPara(CoopRequestText.withdrawn(n));
            options();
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
        @Override
        public void advance(float amount) {
            if (closeForLink && !pickerOpen) {
                leave();
            }
        }

        // ---- issue #116: the link to the partner ---------------------------------------------

        @Override
        public String onLinkChanged(coop.ui.CoopLinkScreens.Change change) {
            if (gone || !change.lost()) {
                return "";
            }
            closeForLink = true;
            if (!pickerOpen) {
                leave();
            }
            return CoopExchangeText.closedForLink();
        }

        @Override
        public boolean isGone() {
            return gone;
        }

        private void pickerClosed() {
            pickerOpen = false;
        }

        /**
         * Puts a picker up over the dialog. Fork #28: a show call that throws put no picker up, so
         * {@link #pickerOpen} goes back to false; left true, a link drop would wait for a picker that
         * is not there and never close the exchange.
         */
        private void showPicker(Runnable show) {
            pickerOpen = true;
            try {
                show.run();
            } catch (RuntimeException | LinkageError ex) {
                pickerOpen = false;
                throw ex;
            }
        }

        /** Takes the dialog down and stops listening. Idempotent; never throws. */
        private void leave() {
            if (gone) {
                return;
            }
            gone = true;
            coop.ui.CoopLinkScreens screens = coop.ui.CoopLinkScreens.current();
            if (screens != null) {
                screens.unregister(this);
            }
            try {
                if (dialog != null) {
                    dialog.dismiss();
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopExchangeAbility.class, "Coop partner exchange could not be closed", ex);
            }
        }

        @Override public void backFromEngagement(EngagementResultAPI battleResult) { }
        @Override public Object getContext() { return null; }
        @Override public Map<String, MemoryAPI> getMemoryMap() { return null; }
    }
}
