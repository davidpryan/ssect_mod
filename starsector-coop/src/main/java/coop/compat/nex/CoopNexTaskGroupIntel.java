package coop.compat.nex;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;
import com.fs.starfarer.api.ui.ButtonAPI;
import com.fs.starfarer.api.ui.IntelUIAPI;
import com.fs.starfarer.api.ui.SectorMapAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import coop.compat.nex.CoopNexTaskGroups.Group;
import coop.ui.CoopFeed;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The guest's stand-in for one Nexerelin task group on the host's game ({@link CoopNexTaskGroups}).
 * It shows what the host sent (commander, ships, task, where it is), points the map at the guest's
 * mirror of the group's fleet, and gives the guest the orders Nexerelin gives the host: "Give orders"
 * opens {@link CoopNexTaskGroupOrdersDialog}, "Disband" merges the group into the guest's fleet. The
 * guest's save keeps it with the last group the host sent; the host's next list updates or ends it.
 */
public class CoopNexTaskGroupIntel extends BaseIntelPlugin {

    static final Object BUTTON_ORDERS = new Object();
    static final Object BUTTON_DISBAND = new Object();

    private String groupId;
    private String line = "";
    private transient Group group;

    public CoopNexTaskGroupIntel(Group first) {
        this.groupId = first == null ? "" : first.id();
        update(first);
    }

    public String groupId() {
        return groupId == null ? "" : groupId;
    }

    void update(Group next) {
        if (next == null) {
            return;
        }
        group = next;
        line = CoopNexTaskGroups.encodeGroups(List.of(next));
    }

    Group group() {
        if (group == null) {
            List<Group> decoded = CoopNexTaskGroups.decodeGroups(line);
            group = decoded.isEmpty() ? new Group(groupId(), "", "", 0, 0, "", "", "") : decoded.get(0);
        }
        return group;
    }

    @Override
    protected String getName() {
        return group().title() + " (host's game)";
    }

    @Override
    public FactionAPI getFactionForUIColors() {
        return Global.getSector().getPlayerFaction();
    }

    @Override
    public String getIcon() {
        return Global.getSector().getPlayerFaction().getCrest();
    }

    @Override
    public Set<String> getIntelTags(SectorMapAPI map) {
        Set<String> tags = super.getIntelTags(map);
        tags.add(Tags.INTEL_MILITARY);
        return tags;
    }

    @Override
    protected void addBulletPoints(TooltipMakerAPI info, IntelInfoPlugin.ListInfoMode mode) {
        List<String> lines = group().describe();
        bullet(info);
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            info.addPara(lines.get(i), 3f);
        }
        unindent(info);
    }

    @Override
    public void createSmallDescription(TooltipMakerAPI info, float width, float height) {
        float pad = 10f;
        for (String text : group().describe()) {
            info.addPara(text, pad);
        }
        info.addPara("This task group runs on the host's game; either of you can give it orders. Disbanding"
                + " it merges its ships into your fleet.", Misc.getGrayColor(), pad);
        ButtonAPI orders = info.addButton("Give orders", BUTTON_ORDERS, getFactionForUIColors().getBaseUIColor(),
                getFactionForUIColors().getDarkUIColor(), (int) width, 20f, pad * 2f);
        orders.setEnabled(Global.getSector().getPlayerFleet() != null);
        info.addButton("Disband", BUTTON_DISBAND, getFactionForUIColors().getBaseUIColor(),
                getFactionForUIColors().getDarkUIColor(), (int) width, 20f, pad);
    }

    @Override
    public boolean doesButtonHaveConfirmDialog(Object buttonId) {
        return buttonId == BUTTON_DISBAND;
    }

    @Override
    public void createConfirmationPrompt(Object buttonId, TooltipMakerAPI prompt) {
        prompt.addPara("Disband " + group().title() + "? Its ships and officers join your fleet.", 0f);
    }

    @Override
    public void buttonPressConfirmed(Object buttonId, IntelUIAPI ui) {
        if (buttonId == BUTTON_ORDERS) {
            ui.showDialog(Global.getSector().getPlayerFleet(), new CoopNexTaskGroupOrdersDialog(groupId(),
                    group().title()));
        } else if (buttonId == BUTTON_DISBAND) {
            CoopNexActions.queue(CoopNexActions.TASKGROUP_DISBAND, Map.of(CoopNexTaskGroups.F_GROUP, groupId()));
            CoopFeed.post("Co-op: asked the host's game to disband " + group().title() + ".", Misc.getHighlightColor());
        }
    }

    @Override
    public SectorEntityToken getMapLocation(SectorMapAPI map) {
        CampaignFleetAPI mirror = CoopNexTaskGroupsLive.mirror(group().fleetId());
        return mirror;
    }

    @Override
    public String getSortString() {
        return group().title();
    }
}
