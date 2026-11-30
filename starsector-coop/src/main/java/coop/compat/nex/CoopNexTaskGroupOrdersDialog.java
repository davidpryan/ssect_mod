package coop.compat.nex;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BaseCampaignEntityPickerListener;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.InteractionDialogPlugin;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.combat.EngagementResultAPI;
import com.fs.starfarer.api.util.Misc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static coop.compat.nex.CoopNexTaskGroups.*;

/**
 * The guest's orders for one task group on the host's game, the ones Nexerelin's command menu
 * ({@code Nex_SpecialForcesCommands}) gives the host: patrol a system, orbit a location, follow
 * me, wait at my location, auto-assign, and go to a market and despawn there. A place is picked with
 * the game's own entity picker; each order goes to the host as one
 * {@link CoopNexActions#TASKGROUP_ORDER} and the answer comes back as a feed line.
 */
final class CoopNexTaskGroupOrdersDialog implements InteractionDialogPlugin {

    private static final String LEAVE = "leave";

    private final String groupId;
    private final String title;
    private InteractionDialogAPI dialog;

    CoopNexTaskGroupOrdersDialog(String groupId, String title) {
        this.groupId = groupId;
        this.title = title;
    }

    @Override
    public void init(InteractionDialogAPI dialog) {
        this.dialog = dialog;
        dialog.getTextPanel().addPara("Orders for " + title + ". The group runs on the host's game, which"
                + " carries out each order once.");
        options();
    }

    private void options() {
        OptionPanelAPI options = dialog.getOptionPanel();
        options.clearOptions();
        options.addOption("Patrol a system", ORDER_PATROL);
        options.addOption("Orbit a location", ORDER_ORBIT);
        options.addOption("Follow me", ORDER_FOLLOW);
        options.addOption("Wait at my location", ORDER_WAIT);
        options.addOption("Auto-assign", ORDER_AUTO);
        options.addOption("Go to a market and despawn (ships to its storage)", ORDER_DESPAWN);
        options.addOption("Leave", LEAVE);
        options.setShortcut(LEAVE, org.lwjgl.input.Keyboard.KEY_ESCAPE, false, false, false, true);
    }

    @Override
    public void optionSelected(String optionText, Object optionData) {
        if (!(optionData instanceof String order) || LEAVE.equals(order)) {
            dialog.dismiss();
            return;
        }
        switch (order) {
            case ORDER_PATROL -> pick("Pick a system to patrol", systems(), entity -> {
                StarSystemAPI system = entity.getStarSystem();
                send(order, system == null ? Map.of() : Map.of(F_SYSTEM, system.getId()));
            });
            case ORDER_ORBIT, ORDER_DESPAWN -> pick(ORDER_ORBIT.equals(order) ? "Pick a location to orbit"
                    : "Pick a market to despawn at", markets(), entity -> {
                MarketAPI market = entity.getMarket();
                send(order, market == null ? Map.of()
                        : Map.of(CoopNexActions.F_MARKET, CoopNexDialogRequests.wireId(market.getId())));
            });
            case ORDER_WAIT -> {
                CampaignFleetAPI player = Global.getSector().getPlayerFleet();
                LocationAPI here = player == null ? null : player.getContainingLocation();
                if (here == null) {
                    return;
                }
                Map<String, String> fields = new LinkedHashMap<>();
                fields.put(F_LOCATION, here.isHyperspace() ? CoopNexTaskGroupsLive.HYPERSPACE
                        : here instanceof StarSystemAPI system ? system.getId() : "");
                fields.put(F_X, Float.toString(player.getLocation().x));
                fields.put(F_Y, Float.toString(player.getLocation().y));
                send(order, fields);
            }
            default -> send(order, Map.of());
        }
    }

    private interface Picked {
        void picked(SectorEntityToken entity);
    }

    private void pick(String heading, List<SectorEntityToken> entities, Picked then) {
        dialog.showCampaignEntityPicker(heading, "Destination:", "Confirm", Global.getSector().getPlayerFaction(),
                entities, new BaseCampaignEntityPickerListener() {
                    @Override
                    public void pickedEntity(SectorEntityToken entity) {
                        then.picked(entity);
                    }

                    @Override
                    public void cancelledEntityPicking() {
                        options();
                    }

                    @Override
                    public boolean canConfirmSelection(SectorEntityToken entity) {
                        return entity != null;
                    }
                });
    }

    private void send(String order, Map<String, String> extra) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put(F_GROUP, groupId);
        fields.put(F_ORDER, order);
        fields.putAll(extra);
        CoopNexActions.queue(CoopNexActions.TASKGROUP_ORDER, fields);
        dialog.getTextPanel().addPara("Sent to the host's game. Its answer shows in your feed.",
                Misc.getHighlightColor());
        options();
    }

    /** {@code getTargetsForOrder("patrol")}: every star system's center. */
    private static List<SectorEntityToken> systems() {
        List<SectorEntityToken> out = new ArrayList<>();
        for (StarSystemAPI system : Global.getSector().getStarSystems()) {
            if (system.getCenter() != null && !system.hasTag(com.fs.starfarer.api.impl.campaign.ids.Tags.THEME_HIDDEN)) {
                out.add(system.getCenter());
            }
        }
        return out;
    }

    /** {@code getTargetsForOrder}: every market's primary entity, hidden undiscovered ones left out. */
    private static List<SectorEntityToken> markets() {
        List<SectorEntityToken> out = new ArrayList<>();
        for (MarketAPI market : Global.getSector().getEconomy().getMarketsCopy()) {
            SectorEntityToken entity = market.getPrimaryEntity();
            if (entity == null || (market.isHidden() && entity.isDiscoverable())) {
                continue;
            }
            out.add(entity);
        }
        return out;
    }

    @Override
    public void optionMousedOver(String optionText, Object optionData) {
    }

    @Override
    public void advance(float amount) {
    }

    @Override
    public void backFromEngagement(EngagementResultAPI battleResult) {
    }

    @Override
    public Object getContext() {
        return null;
    }

    @Override
    public Map<String, MemoryAPI> getMemoryMap() {
        return null;
    }
}
