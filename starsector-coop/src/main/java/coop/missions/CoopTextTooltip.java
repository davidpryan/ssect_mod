package coop.missions;

import com.fs.starfarer.api.ui.ButtonAPI;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.PositionAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.UIComponentAPI;
import com.fs.starfarer.api.ui.UIPanelAPI;

import java.util.ArrayList;
import java.util.List;

/**
 * Archon track, shared missions: a {@link TooltipMakerAPI} that draws nothing and writes down the
 * text an intel entry adds to it, so the owner's game can send the partner the same words vanilla
 * would show in its own intel screen ({@code createSmallDescription}, {@code createIntelInfo}).
 *
 * <p>Only the text calls record: titles, paragraphs (with their {@code %s} highlights filled in),
 * section headings, grid label/value pairs and labelled values. Images, buttons, tables, icons and
 * custom panels are skipped; their methods return inert stand-ins so vanilla code that chains on the
 * result ({@code info.addSpacer(0).getPosition().inTL(...)}) does not fail. A label's later
 * {@code setText} or {@code setHighlight} edits the line it made.
 *
 * <p>Generated from the RC9 interface by a scratch script (every abstract method, the text ones
 * overridden), then committed as source: the game jars are never in this repository.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation"})
public final class CoopTextTooltip implements TooltipMakerAPI {

    private final List<CoopMissionLine> sink;
    private String bulletPrefix = "";
    private final Position position = new Position();

    public CoopTextTooltip() {
        this(new ArrayList<>());
    }

    private CoopTextTooltip(List<CoopMissionLine> sink) {
        this.sink = sink;
    }

    /** Every line recorded so far, by this tooltip and the sub-tooltips it handed out. */
    public List<CoopMissionLine> lines() {
        return List.copyOf(sink);
    }

    private LabelAPI add(CoopMissionLine.Kind kind, String text) {
        return record(kind, text, List.of());
    }

    private LabelAPI addFilled(String format, String... args) {
        String text = CoopMissionLine.fill(format, args);
        List<String> highlights = new ArrayList<>();
        if (args != null) {
            for (String a : args) {
                if (a != null && !a.isEmpty()) {
                    highlights.add(a);
                }
            }
        }
        return record(CoopMissionLine.Kind.PARA, text, highlights);
    }

    private LabelAPI record(CoopMissionLine.Kind kind, String text, List<String> highlights) {
        if (sink.size() >= CoopSharedMission.MAX_LINES || text == null || text.isBlank()) {
            return new Label();
        }
        // A paragraph in bulleted-list mode is kept as a bullet, without the prefix: the partner's
        // entry draws it in its own bulleted-list mode, the way vanilla drew it.
        CoopMissionLine.Kind shown = kind == CoopMissionLine.Kind.PARA && !bulletPrefix.isEmpty()
                ? CoopMissionLine.Kind.BULLET : kind;
        sink.add(new CoopMissionLine(shown, text, highlights));
        return new Label(sink, sink.size() - 1);
    }

    private void addGridLine(String label, String value) {
        String l = label == null ? "" : label.trim();
        String v = value == null ? "" : value.trim();
        if (l.isEmpty() && v.isEmpty()) {
            return;
        }
        String text = l.isEmpty() ? v : v.isEmpty() ? l : l + ": " + v;
        record(CoopMissionLine.Kind.GRID, text, v.isEmpty() ? List.of() : List.of(v));
    }

    /** Vanilla's {@code addParaWithMarkup} marks highlights as {@code {{word}}}; keep the word. */
    static String stripMarkup(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("{{", "").replace("}}", "");
    }

    private TooltipMakerAPI child() {
        CoopTextTooltip sub = new CoopTextTooltip(sink);
        sub.bulletPrefix = bulletPrefix;
        return sub;
    }

    @Override public com.fs.starfarer.api.ui.LabelAPI addTitle(java.lang.String a0) { return add(CoopMissionLine.Kind.TITLE, a0); }
    @Override public void setTitleFont(java.lang.String a0) {  }
    @Override public void setTitleSmallOrbitron() {  }
    @Override public void setTitleFontColor(java.awt.Color a0) {  }
    @Override public void setParaFont(java.lang.String a0) {  }
    @Override public void setParaFontColor(java.awt.Color a0) {  }
    @Override public void setParaSmallInsignia() {  }
    @Override public com.fs.starfarer.api.ui.LabelAPI addPara(java.lang.String a0, float a1, java.awt.Color a2, java.lang.String... a3) { return addFilled(a0, a3); }
    @Override public com.fs.starfarer.api.ui.LabelAPI addPara(java.lang.String a0, float a1) { return add(CoopMissionLine.Kind.PARA, a0); }
    @Override public com.fs.starfarer.api.ui.LabelAPI addPara(java.lang.String a0, java.awt.Color a1, float a2) { return add(CoopMissionLine.Kind.PARA, a0); }
    @Override public com.fs.starfarer.api.ui.LabelAPI addSectionHeading(java.lang.String a0, com.fs.starfarer.api.ui.Alignment a1, float a2) { return add(CoopMissionLine.Kind.HEADING, a0); }
    @Override public com.fs.starfarer.api.ui.LabelAPI addSectionHeading(java.lang.String a0, java.awt.Color a1, java.awt.Color a2, com.fs.starfarer.api.ui.Alignment a3, float a4) { return add(CoopMissionLine.Kind.HEADING, a0); }
    @Override public void beginGrid(float a0, int a1) {  }
    @Override public void beginGrid(float a0, int a1, java.awt.Color a2) {  }
    @Override public java.lang.Object addToGrid(int a0, int a1, java.lang.String a2, java.lang.String a3) { addGridLine(a2, a3); return null; }
    @Override public java.lang.Object addToGrid(int a0, int a1, java.lang.String a2, java.lang.String a3, java.awt.Color a4) { addGridLine(a2, a3); return null; }
    @Override public void setGridLabelColor(java.awt.Color a0) {  }
    @Override public void addGrid(float a0) {  }
    @Override public void beginGridFlipped(float a0, int a1, float a2, float a3) {  }
    @Override public void beginGridFlipped(float a0, int a1, java.awt.Color a2, float a3, float a4) {  }
    @Override public void addStatModGrid(float a0, float a1, float a2, float a3, com.fs.starfarer.api.combat.MutableStat a4) {  }
    @Override public void addStatModGrid(float a0, float a1, float a2, float a3, com.fs.starfarer.api.combat.StatBonus a4) {  }
    @Override public void addStatGridForShips(float a0, float a1, float a2, float a3, com.fs.starfarer.api.campaign.CampaignFleetAPI a4, int a5, boolean a6, com.fs.starfarer.api.ui.TooltipMakerAPI.FleetMemberValueGetter a7) {  }
    @Override public void setGridFontDefault() {  }
    @Override public void setGridFont(java.lang.String a0) {  }
    @Override public void addStatModGrid(float a0, float a1, float a2, float a3, com.fs.starfarer.api.combat.MutableStat a4, com.fs.starfarer.api.ui.TooltipMakerAPI.StatModValueGetter a5) {  }
    @Override public void addStatModGrid(float a0, float a1, float a2, float a3, com.fs.starfarer.api.combat.StatBonus a4, com.fs.starfarer.api.ui.TooltipMakerAPI.StatModValueGetter a5) {  }
    @Override public void setParaSmallOrbitron() {  }
    @Override public com.fs.starfarer.api.ui.LabelAPI addTitle(java.lang.String a0, java.awt.Color a1) { return add(CoopMissionLine.Kind.TITLE, a0); }
    @Override public void setParaFontVictor14() {  }
    @Override public void addImage(java.lang.String a0, float a1) {  }
    @Override public void addImage(java.lang.String a0, float a1, float a2) {  }
    @Override public void setParaFontDefault() {  }
    @Override public void setParaOrbitronLarge() {  }
    @Override public void setParaOrbitronVeryLarge() {  }
    @Override public void setParaInsigniaLarge() {  }
    @Override public void setParaInsigniaVeryLarge() {  }
    @Override public void setTitleOrbitronLarge() {  }
    @Override public void setTitleOrbitronVeryLarge() {  }
    @Override public void beginIconGroup() {  }
    @Override public void setIconSpacingMedium() {  }
    @Override public void setIconSpacingWide() {  }
    @Override public void addIcons(com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI a0, int a1, com.fs.starfarer.api.ui.IconRenderMode a2) {  }
    @Override public void addIcons(com.fs.starfarer.api.campaign.econ.CommoditySpecAPI a0, int a1, com.fs.starfarer.api.ui.IconRenderMode a2) {  }
    @Override public void addIconGroup(float a0) {  }
    @Override public void addIconGroup(float a0, float a1) {  }
    @Override public void cancelGrid() {  }
    @Override public void addIconGroupAndCenter(float a0) {  }
    @Override public void addStatModGrid(float a0, float a1, float a2, float a3, com.fs.starfarer.api.combat.StatBonus a4, boolean a5, com.fs.starfarer.api.ui.TooltipMakerAPI.StatModValueGetter a6) {  }
    @Override public void showCargo(com.fs.starfarer.api.campaign.CargoAPI a0, int a1, boolean a2, float a3) {  }
    @Override public void showShips(java.util.List<com.fs.starfarer.api.fleet.FleetMemberAPI> a0, int a1, boolean a2, float a3) {  }
    @Override public com.fs.starfarer.api.ui.UIPanelAPI beginTable(com.fs.starfarer.api.campaign.FactionAPI a0, float a1, java.lang.Object... a2) { return new Panel(); }
    @Override public com.fs.starfarer.api.ui.UIPanelAPI beginTable2(com.fs.starfarer.api.campaign.FactionAPI a0, float a1, boolean a2, boolean a3, java.lang.Object... a4) { return new Panel(); }
    @Override public com.fs.starfarer.api.ui.UIPanelAPI beginTable(java.awt.Color a0, java.awt.Color a1, java.awt.Color a2, float a3, java.lang.Object... a4) { return new Panel(); }
    @Override public com.fs.starfarer.api.ui.UIPanelAPI beginTable(java.awt.Color a0, java.awt.Color a1, java.awt.Color a2, float a3, boolean a4, boolean a5, java.lang.Object... a6) { return new Panel(); }
    @Override public java.lang.Object addRow(java.lang.Object... a0) { return null; }
    @Override public java.lang.Object addRowWithGlow(java.lang.Object... a0) { return null; }
    @Override public void addTooltipToAddedRow(com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator a0, com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipLocation a1) {  }
    @Override public void addTooltipToAddedRow(com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator a0, com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipLocation a1, boolean a2) {  }
    @Override public void addTable(java.lang.String a0, int a1, float a2) {  }
    @Override public void setGridValueColor(java.awt.Color a0) {  }
    @Override public com.fs.starfarer.api.ui.TooltipMakerAPI beginImageWithText(java.lang.String a0, float a1) { return child(); }
    @Override public com.fs.starfarer.api.ui.UIPanelAPI addImageWithText(float a0) { return new Panel(); }
    @Override public void addIconGroup(float a0, int a1, float a2) {  }
    @Override public com.fs.starfarer.api.ui.LabelAPI addPara(java.lang.String a0, float a1, java.awt.Color a2, java.awt.Color a3, java.lang.String... a4) { return addFilled(a0, a4); }
    @Override public void setButtonFontDefault() {  }
    @Override public void setButtonFontVictor10() {  }
    @Override public void setButtonFontVictor14() {  }
    @Override public com.fs.starfarer.api.ui.ButtonAPI addButton(java.lang.String a0, java.lang.Object a1, float a2, float a3, float a4) { return new Button(); }
    @Override public com.fs.starfarer.api.ui.ButtonAPI addButton(java.lang.String a0, java.lang.Object a1, java.awt.Color a2, java.awt.Color a3, float a4, float a5, float a6) { return new Button(); }
    @Override public com.fs.starfarer.api.ui.ButtonAPI addButton(java.lang.String a0, java.lang.Object a1, java.awt.Color a2, java.awt.Color a3, com.fs.starfarer.api.ui.Alignment a4, com.fs.starfarer.api.ui.CutStyle a5, float a6, float a7, float a8) { return new Button(); }
    @Override public void setBulletedListMode(java.lang.String a0) { bulletPrefix = a0 == null ? "" : a0; }
    @Override public void setBulletWidth(java.lang.Float a0) {  }
    @Override public com.fs.starfarer.api.ui.UIComponentAPI addCustom(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1) { return new Component(); }
    @Override public java.lang.String getBulletedListPrefix() { return bulletPrefix; }
    @Override public void addImage(java.lang.String a0, float a1, float a2, float a3) {  }
    @Override public float getTextWidthOverride() { return 0f; }
    @Override public void setTextWidthOverride(float a0) {  }
    @Override public void addImages(float a0, float a1, float a2, float a3, java.lang.String... a4) {  }
    @Override public void resetGridRowHeight() {  }
    @Override public void setLowGridRowHeight() {  }
    @Override public void setGridRowHeight(float a0) {  }
    @Override public java.lang.String shortenString(java.lang.String a0, float a1) { return ""; }
    @Override public void addStatModGrid(float a0, float a1, float a2, float a3, com.fs.starfarer.api.combat.MutableStat a4, boolean a5, com.fs.starfarer.api.ui.TooltipMakerAPI.StatModValueGetter a6) {  }
    @Override public void addShipList(int a0, int a1, float a2, java.awt.Color a3, java.util.List<com.fs.starfarer.api.fleet.FleetMemberAPI> a4, float a5) {  }
    @Override public void setParaFontOrbitron() {  }
    @Override public com.fs.starfarer.api.ui.LabelAPI addPara(java.lang.String a0, float a1, java.awt.Color[] a2, java.lang.String... a3) { return addFilled(a0, a3); }
    @Override public com.fs.starfarer.api.ui.UIComponentAPI addSpacer(float a0) { return new Component(); }
    @Override public void addStoryPointUseInfo(float a0, float a1, boolean a2) {  }
    @Override public void addStoryPointUseInfo(float a0, int a1, float a2, boolean a3) {  }
    @Override public void setForceProcessInput(boolean a0) {  }
    @Override public void addPlaythroughDataPanel(float a0, float a1) {  }
    @Override public void setBulletColor(java.awt.Color a0) {  }
    @Override public void addRelationshipBar(com.fs.starfarer.api.characters.PersonAPI a0, float a1) {  }
    @Override public void addRelationshipBar(com.fs.starfarer.api.characters.PersonAPI a0, float a1, float a2) {  }
    @Override public void addRelationshipBar(com.fs.starfarer.api.campaign.FactionAPI a0, float a1) {  }
    @Override public void addRelationshipBar(com.fs.starfarer.api.campaign.FactionAPI a0, float a1, float a2) {  }
    @Override public void addRelationshipBar(float a0, float a1) {  }
    @Override public void addRelationshipBar(float a0, float a1, float a2) {  }
    @Override public void addImportanceIndicator(com.fs.starfarer.api.campaign.PersonImportance a0, float a1, float a2) {  }
    @Override public void addTooltipToPrevious(com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator a0, com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipLocation a1) {  }
    @Override public com.fs.starfarer.api.ui.ButtonAPI addAreaCheckbox(java.lang.String a0, java.lang.Object a1, java.awt.Color a2, java.awt.Color a3, java.awt.Color a4, float a5, float a6, float a7) { return new Button(); }
    @Override public void showShips(java.util.List<com.fs.starfarer.api.fleet.FleetMemberAPI> a0, int a1, boolean a2, boolean a3, float a4) {  }
    @Override public void setGridFontSmallInsignia() {  }
    @Override public void showFullSurveyReqs(com.fs.starfarer.api.campaign.PlanetAPI a0, boolean a1, float a2) {  }
    @Override public void showCost(java.lang.String a0, boolean a1, float a2, java.awt.Color a3, java.awt.Color a4, float a5, java.lang.String[] a6, int[] a7, boolean[] a8) {  }
    @Override public void showCost(java.lang.String a0, boolean a1, java.awt.Color a2, java.awt.Color a3, float a4, java.lang.String[] a5, int[] a6) {  }
    @Override public void showCost(java.awt.Color a0, java.awt.Color a1, float a2, java.lang.String[] a3, int[] a4) {  }
    @Override public void showCost(java.lang.String a0, boolean a1, float a2, float a3, java.awt.Color a4, java.awt.Color a5, float a6, java.lang.String[] a7, int[] a8, boolean[] a9) {  }
    @Override public com.fs.starfarer.api.ui.UIComponentAPI getPrev() { return new Component(); }
    @Override public com.fs.starfarer.api.ui.ButtonAPI addAreaCheckbox(java.lang.String a0, java.lang.Object a1, java.awt.Color a2, java.awt.Color a3, java.awt.Color a4, float a5, float a6, float a7, boolean a8) { return new Button(); }
    @Override public com.fs.starfarer.api.ui.UIComponentAPI addSkillPanel(com.fs.starfarer.api.characters.PersonAPI a0, float a1) { return new Component(); }
    @Override public com.fs.starfarer.api.ui.UIComponentAPI addSkillPanelOneColumn(com.fs.starfarer.api.characters.PersonAPI a0, float a1) { return new Component(); }
    @Override public float computeStringWidth(java.lang.String a0) { return 0f; }
    @Override public com.fs.starfarer.api.ui.TextFieldAPI addTextField(float a0, float a1) { return null; }
    @Override public com.fs.starfarer.api.ui.TextFieldAPI addTextField(float a0, java.lang.String a1, float a2) { return null; }
    @Override public com.fs.starfarer.api.ui.TextFieldAPI addTextField(float a0, float a1, java.lang.String a2, float a3) { return null; }
    @Override public com.fs.starfarer.api.ui.ButtonAPI addCheckbox(float a0, float a1, java.lang.String a2, com.fs.starfarer.api.ui.ButtonAPI.UICheckboxSize a3, float a4) { return new Button(); }
    @Override public com.fs.starfarer.api.ui.ButtonAPI addCheckbox(float a0, float a1, java.lang.String a2, java.lang.String a3, java.awt.Color a4, com.fs.starfarer.api.ui.ButtonAPI.UICheckboxSize a5, float a6) { return new Button(); }
    @Override public void setAreaCheckboxFont(java.lang.String a0) {  }
    @Override public void setAreaCheckboxFontDefault() {  }
    @Override public com.fs.starfarer.api.ui.UIComponentAPI addLabelledValue(java.lang.String a0, java.lang.String a1, java.awt.Color a2, java.awt.Color a3, float a4, float a5) { addGridLine(a0, a1); return new Component(); }
    @Override public float getHeightSoFar() { return 0f; }
    @Override public com.fs.starfarer.api.ui.IntelUIAPI getIntelUI() { return null; }
    @Override public com.fs.starfarer.api.ui.EventProgressBarAPI addEventProgressBar(com.fs.starfarer.api.impl.campaign.intel.events.BaseEventIntel a0, float a1) { return null; }
    @Override public com.fs.starfarer.api.ui.UIComponentAPI addCustomDoNotSetPosition(com.fs.starfarer.api.ui.UIComponentAPI a0) { return new Component(); }
    @Override public com.fs.starfarer.api.ui.UIComponentAPI addEventStageMarker(com.fs.starfarer.api.impl.campaign.intel.events.BaseEventIntel.EventStageDisplayData a0) { return new Component(); }
    @Override public com.fs.starfarer.api.ui.UIComponentAPI addEventProgressMarker(com.fs.starfarer.api.impl.campaign.intel.events.BaseEventIntel a0) { return new Component(); }
    @Override public com.fs.starfarer.api.ui.TooltipMakerAPI beginImageWithText(java.lang.String a0, float a1, float a2, boolean a3) { return child(); }
    @Override public com.fs.starfarer.api.ui.LabelAPI addSectionHeading(java.lang.String a0, java.awt.Color a1, java.awt.Color a2, com.fs.starfarer.api.ui.Alignment a3, float a4, float a5) { return add(CoopMissionLine.Kind.HEADING, a0); }
    @Override public com.fs.starfarer.api.ui.TooltipMakerAPI beginSubTooltip(float a0) { return child(); }
    @Override public void endSubTooltip() {  }
    @Override public void setHeightSoFar(float a0) {  }
    @Override public com.fs.starfarer.api.ui.UIPanelAPI createSectorMap(float a0, float a1, com.fs.starfarer.api.ui.MapParams a2, java.lang.String a3) { return new Panel(); }
    @Override public com.fs.starfarer.api.ui.UIPanelAPI createSectorMap(float a0, float a1, com.fs.starfarer.api.ui.MapParams a2, java.lang.String a3, java.awt.Color a4, java.awt.Color a5) { return new Panel(); }
    @Override public float getWidthSoFar() { return 0f; }
    @Override public void addTooltipToPrevious(com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator a0, com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipLocation a1, boolean a2) {  }
    @Override public com.fs.starfarer.api.ui.LabelAPI createLabel(java.lang.String a0, java.awt.Color a1) { return new Label(); }
    @Override public com.fs.starfarer.api.ui.LabelAPI createLabel(java.lang.String a0, java.awt.Color a1, float a2) { return new Label(); }
    @Override public void addTableHeaderTooltip(int a0, com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator a1) {  }
    @Override public void addTableHeaderTooltip(int a0, java.lang.String a1) {  }
    @Override public com.fs.starfarer.api.ui.UIPanelAPI addSectorMap(float a0, float a1, com.fs.starfarer.api.campaign.StarSystemAPI a2, float a3) { return new Panel(); }
    @Override public void addTooltipTo(com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator a0, com.fs.starfarer.api.ui.UIComponentAPI a1, com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipLocation a2) {  }
    @Override public void addTooltipTo(com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator a0, com.fs.starfarer.api.ui.UIComponentAPI a1, com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipLocation a2, boolean a3) {  }
    @Override public com.fs.starfarer.api.ui.UIComponentAPI createRect(java.awt.Color a0, float a1) { return new Component(); }
    @Override public void makeTableItemsClickable() {  }
    @Override public void setIdForAddedRow(java.lang.Object a0) {  }
    @Override public void setExternalScroller(com.fs.starfarer.api.ui.ScrollPanelAPI a0) {  }
    @Override public com.fs.starfarer.api.ui.ScrollPanelAPI getExternalScroller() { return null; }
    @Override public void setBgAlpha(float a0) {  }
    @Override public void setButtonFontOrbitron20() {  }
    @Override public void setButtonFontOrbitron20Bold() {  }
    @Override public void setButtonFontOrbitron24() {  }
    @Override public void setButtonFontOrbitron24Bold() {  }
    @Override public void showPlanetInfo(com.fs.starfarer.api.campaign.PlanetAPI a0, float a1) {  }
    @Override public void showPlanetInfo(com.fs.starfarer.api.campaign.PlanetAPI a0, float a1, float a2, boolean a3, float a4) {  }
    @Override public void showPlanetInfo(com.fs.starfarer.api.campaign.PlanetAPI a0, float a1, float a2, com.fs.starfarer.api.ui.TooltipMakerAPI.PlanetInfoParams a3, float a4) {  }
    @Override public com.fs.starfarer.api.ui.ButtonAPI addCheckbox(float a0, float a1, java.lang.String a2, java.lang.Object a3, com.fs.starfarer.api.ui.ButtonAPI.UICheckboxSize a4, float a5) { return new Button(); }
    @Override public com.fs.starfarer.api.ui.ButtonAPI addCheckbox(float a0, float a1, java.lang.String a2, java.lang.Object a3, java.lang.String a4, java.awt.Color a5, com.fs.starfarer.api.ui.ButtonAPI.UICheckboxSize a6, float a7) { return new Button(); }
    @Override public com.fs.starfarer.api.ui.UIComponentAPI addSkillPanel(com.fs.starfarer.api.characters.PersonAPI a0, boolean a1, float a2) { return new Component(); }
    @Override public com.fs.starfarer.api.ui.UIComponentAPI addSkillPanelOneColumn(com.fs.starfarer.api.characters.PersonAPI a0, boolean a1, float a2) { return new Component(); }
    @Override public void addCodexEntries(java.lang.String a0, java.util.Set<java.lang.String> a1, boolean a2, float a3) {  }
    @Override public void setCodexEntryId(java.lang.String a0) {  }
    @Override public java.lang.String getCodexEntryId() { return ""; }
    @Override public void setCodexEntryFleetMember(com.fs.starfarer.api.fleet.FleetMemberAPI a0) {  }
    @Override public void setCodexTempEntry(com.fs.starfarer.api.impl.codex.CodexEntryPlugin a0) {  }
    @Override public com.fs.starfarer.api.ui.LabelAPI addParaWithMarkup(java.lang.String a0, float a1) { return add(CoopMissionLine.Kind.PARA, stripMarkup(a0)); }
    @Override public com.fs.starfarer.api.ui.LabelAPI addParaWithMarkup(java.lang.String a0, java.awt.Color a1, float a2) { return add(CoopMissionLine.Kind.PARA, stripMarkup(a0)); }
    @Override public com.fs.starfarer.api.ui.LabelAPI addParaWithMarkup(java.lang.String a0, float a1, java.lang.String... a2) { return addFilled(stripMarkup(a0), a2); }
    @Override public com.fs.starfarer.api.ui.LabelAPI addParaWithMarkup(java.lang.String a0, java.awt.Color a1, float a2, java.lang.String... a3) { return addFilled(stripMarkup(a0), a3); }
    @Override public void showCargo(com.fs.starfarer.api.campaign.CargoAPI a0, int a1, boolean a2, float a3, float a4, float a5) {  }
    @Override public void setActionListenerDelegate(com.fs.starfarer.api.ui.TooltipMakerAPI.ActionListenerDelegate a0) {  }
    @Override public com.fs.starfarer.api.ui.PositionAPI addComponent(com.fs.starfarer.api.ui.UIComponentAPI a0) { return position; }
    @Override public void removeComponent(com.fs.starfarer.api.ui.UIComponentAPI a0) {  }
    @Override public void bringComponentToTop(com.fs.starfarer.api.ui.UIComponentAPI a0) {  }
    @Override public void sendToBottom(com.fs.starfarer.api.ui.UIComponentAPI a0) {  }
    @Override public com.fs.starfarer.api.ui.UIComponentAPI wrapAndAdd(com.fs.starfarer.api.ui.UIComponentAPI a0, com.fs.starfarer.api.util.FaderUtil a1) { return new Component(); }
    @Override public com.fs.starfarer.api.ui.PositionAPI createPosition() { return position; }
    @Override public void clearChildren() {  }
    @Override public java.util.List<com.fs.starfarer.api.ui.UIComponentAPI> getChildrenCopy2() { return null; }
    @Override public com.fs.starfarer.api.ui.PositionAPI getPosition() { return position; }
    @Override public void render(float a0) {  }
    @Override public void advance(float a0) {  }
    @Override public void setOpacity(float a0) {  }
    @Override public float getOpacity() { return 0f; }
    @Override public void focusLost() {  }
    @Override public float getWidth() { return 0f; }
    @Override public float getHeight() { return 0f; }
    @Override public float getX() { return 0f; }
    @Override public float getY() { return 0f; }
    @Override public com.fs.starfarer.api.ui.UIPanelAPI getParent() { return new Panel(); }
    @Override public void setParent2(com.fs.starfarer.api.ui.UIPanelAPI a0) {  }
    @Override public void setPosition2(com.fs.starfarer.api.ui.PositionAPI a0) {  }
    @Override public void processInput(java.util.List<com.fs.starfarer.api.input.InputEventAPI> a0) {  }

    /** A label that edits the line it was returned for, or nothing when it made no line. */
    static final class Label implements LabelAPI {
        private final List<CoopMissionLine> sink;
        private final int index;
        private final Position position = new Position();

        Label() {
            this(null, -1);
        }

        Label(List<CoopMissionLine> sink, int index) {
            this.sink = sink;
            this.index = index;
        }

        private CoopMissionLine line() {
            return sink == null || index < 0 || index >= sink.size() ? null : sink.get(index);
        }

        private void setLineText(String text) {
            CoopMissionLine line = line();
            if (line != null) {
                sink.set(index, new CoopMissionLine(line.kind(), text, line.highlights()));
            }
        }

        private String lineText() {
            CoopMissionLine line = line();
            return line == null ? "" : line.text();
        }

        private void setLineHighlights(String... highlights) {
            CoopMissionLine line = line();
            if (line != null) {
                sink.set(index, new CoopMissionLine(line.kind(), line.text(),
                        highlights == null ? List.of() : java.util.Arrays.asList(highlights)));
            }
        }

        private void highlightRange(int start, int end) {
            CoopMissionLine line = line();
            if (line != null && start >= 0 && end > start && end <= line.text().length()) {
                setLineHighlights(line.text().substring(start, end));
            }
        }

        @Override public void setHighlight(int a0, int a1) { highlightRange(a0, a1); }
        @Override public void highlightFirst(java.lang.String a0) { setLineHighlights(a0); }
        @Override public void highlightLast(java.lang.String a0) { setLineHighlights(a0); }
        @Override public void setHighlight(java.lang.String... a0) { setLineHighlights(a0); }
        @Override public void unhighlightIndex(int a0) {  }
        @Override public void setHighlightColor(java.awt.Color a0) {  }
        @Override public void setHighlightColors(java.awt.Color... a0) {  }
        @Override public void setAlignment(com.fs.starfarer.api.ui.Alignment a0) {  }
        @Override public void setText(java.lang.String a0) { setLineText(a0); }
        @Override public java.lang.String getText() { return lineText(); }
        @Override public void setOpacity(float a0) {  }
        @Override public float getOpacity() { return 0f; }
        @Override public com.fs.starfarer.api.ui.PositionAPI getPosition() { return position; }
        @Override public void italicize() {  }
        @Override public void italicize(float a0) {  }
        @Override public void unitalicize() {  }
        @Override public com.fs.starfarer.api.ui.PositionAPI autoSizeToWidth(float a0) { return position; }
        @Override public float computeTextWidth(java.lang.String a0) { return 0f; }
        @Override public float computeTextHeight(java.lang.String a0) { return 0f; }
        @Override public void flash(float a0, float a1) {  }
        @Override public void render(float a0) {  }
        @Override public void advance(float a0) {  }
        @Override public void setHighlightOnMouseover(boolean a0) {  }
        @Override public void setColor(java.awt.Color a0) {  }
        @Override public java.awt.Color getColor() { return null; }
        @Override public java.awt.Color getBackgroundColor() { return null; }
        @Override public void setBackgroundColor(java.awt.Color a0) {  }
        @Override public java.awt.Color getAdditiveColor() { return null; }
        @Override public void setAdditiveColor(java.awt.Color a0) {  }
        @Override public boolean isBlinking() { return false; }
        @Override public void stopBlinking() {  }
        @Override public void blink(float a0, float a1) {  }
        @Override public void focusLost() {  }
        @Override public float getWidth() { return 0f; }
        @Override public float getHeight() { return 0f; }
        @Override public float getX() { return 0f; }
        @Override public float getY() { return 0f; }
        @Override public com.fs.starfarer.api.ui.UIPanelAPI getParent() { return new Panel(); }
        @Override public void setParent2(com.fs.starfarer.api.ui.UIPanelAPI a0) {  }
        @Override public void setPosition2(com.fs.starfarer.api.ui.PositionAPI a0) {  }
        @Override public void processInput(java.util.List<com.fs.starfarer.api.input.InputEventAPI> a0) {  }
    }

    /** A position that accepts every call and returns itself. */
    static final class Position implements PositionAPI {
        @Override public float getX() { return 0f; }
        @Override public float getY() { return 0f; }
        @Override public float getWidth() { return 0f; }
        @Override public float getHeight() { return 0f; }
        @Override public float getCenterX() { return 0f; }
        @Override public float getCenterY() { return 0f; }
        @Override public com.fs.starfarer.api.ui.PositionAPI setLocation(float a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI setSize(float a0, float a1) { return this; }
        @Override public boolean containsEvent(com.fs.starfarer.api.input.InputEventAPI a0) { return false; }
        @Override public com.fs.starfarer.api.ui.PositionAPI setXAlignOffset(float a0) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI setYAlignOffset(float a0) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI inTL(float a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI inTMid(float a0) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI inTR(float a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI inRMid(float a0) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI inMid() { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI inBR(float a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI inBMid(float a0) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI inBL(float a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI inLMid(float a0) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI leftOfTop(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI leftOfMid(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI leftOfBottom(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI rightOfTop(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI rightOfMid(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI rightOfBottom(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI aboveLeft(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI aboveMid(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI aboveRight(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI belowLeft(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI belowMid(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI belowRight(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1) { return this; }
        @Override public void setSuspendRecompute(boolean a0) {  }
        @Override public boolean isSuspendRecompute() { return false; }
        @Override public void recompute() {  }
        @Override public void setHeight(float a0) {  }
        @Override public void setWidth(float a0) {  }
        @Override public void setRoundCoordinates(boolean a0) {  }
        @Override public void add2(com.fs.starfarer.api.ui.PositionAPI a0) {  }
        @Override public void remove2(com.fs.starfarer.api.ui.PositionAPI a0) {  }
        @Override public void clearChildren() {  }
        @Override public com.fs.starfarer.api.ui.PositionAPI getParent() { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI setParent2(com.fs.starfarer.api.ui.PositionAPI a0) { return this; }
        @Override public void setWithSortRecurvsive(boolean a0) {  }
        @Override public boolean intersects2(com.fs.starfarer.api.ui.PositionAPI a0) { return false; }
        @Override public void overlap2(com.fs.starfarer.api.ui.PositionAPI a0) {  }
        @Override public com.fs.starfarer.api.ui.PositionAPI setOffset(float a0, float a1) { return this; }
        @Override public com.fs.starfarer.api.ui.PositionAPI relativeTo2(com.fs.starfarer.api.ui.UIComponentAPI a0, float a1, float a2, float a3, float a4, float a5, float a6) { return this; }
    }

    static final class Component implements UIComponentAPI {
        private final Position position = new Position();

        @Override public com.fs.starfarer.api.ui.PositionAPI getPosition() { return position; }
        @Override public void render(float a0) {  }
        @Override public void advance(float a0) {  }
        @Override public void setOpacity(float a0) {  }
        @Override public float getOpacity() { return 0f; }
        @Override public void focusLost() {  }
        @Override public float getWidth() { return 0f; }
        @Override public float getHeight() { return 0f; }
        @Override public float getX() { return 0f; }
        @Override public float getY() { return 0f; }
        @Override public com.fs.starfarer.api.ui.UIPanelAPI getParent() { return new Panel(); }
        @Override public void setParent2(com.fs.starfarer.api.ui.UIPanelAPI a0) {  }
        @Override public void setPosition2(com.fs.starfarer.api.ui.PositionAPI a0) {  }
        @Override public void processInput(java.util.List<com.fs.starfarer.api.input.InputEventAPI> a0) {  }
    }

    static final class Panel implements UIPanelAPI {
        private final Position position = new Position();

        @Override public com.fs.starfarer.api.ui.PositionAPI addComponent(com.fs.starfarer.api.ui.UIComponentAPI a0) { return position; }
        @Override public void removeComponent(com.fs.starfarer.api.ui.UIComponentAPI a0) {  }
        @Override public void bringComponentToTop(com.fs.starfarer.api.ui.UIComponentAPI a0) {  }
        @Override public void sendToBottom(com.fs.starfarer.api.ui.UIComponentAPI a0) {  }
        @Override public com.fs.starfarer.api.ui.UIComponentAPI wrapAndAdd(com.fs.starfarer.api.ui.UIComponentAPI a0, com.fs.starfarer.api.util.FaderUtil a1) { return new Component(); }
        @Override public com.fs.starfarer.api.ui.PositionAPI createPosition() { return position; }
        @Override public void clearChildren() {  }
        @Override public java.util.List<com.fs.starfarer.api.ui.UIComponentAPI> getChildrenCopy2() { return null; }
        @Override public com.fs.starfarer.api.ui.PositionAPI getPosition() { return position; }
        @Override public void render(float a0) {  }
        @Override public void advance(float a0) {  }
        @Override public void setOpacity(float a0) {  }
        @Override public float getOpacity() { return 0f; }
        @Override public void focusLost() {  }
        @Override public float getWidth() { return 0f; }
        @Override public float getHeight() { return 0f; }
        @Override public float getX() { return 0f; }
        @Override public float getY() { return 0f; }
        @Override public com.fs.starfarer.api.ui.UIPanelAPI getParent() { return new Panel(); }
        @Override public void setParent2(com.fs.starfarer.api.ui.UIPanelAPI a0) {  }
        @Override public void setPosition2(com.fs.starfarer.api.ui.PositionAPI a0) {  }
        @Override public void processInput(java.util.List<com.fs.starfarer.api.input.InputEventAPI> a0) {  }
    }

    static final class Button implements ButtonAPI {
        private final Position position = new Position();

        @Override public void setShortcut(int a0, boolean a1) {  }
        @Override public void setEnabled(boolean a0) {  }
        @Override public boolean isEnabled() { return false; }
        @Override public void setButtonPressedSound(java.lang.String a0) {  }
        @Override public void setMouseOverSound(java.lang.String a0) {  }
        @Override public void setButtonDisabledPressedSound(java.lang.String a0) {  }
        @Override public boolean isChecked() { return false; }
        @Override public void setChecked(boolean a0) {  }
        @Override public void highlight() {  }
        @Override public void unhighlight() {  }
        @Override public boolean isHighlighted() { return false; }
        @Override public void setHighlightBrightness(float a0) {  }
        @Override public float getHighlightBrightness() { return 0f; }
        @Override public void setQuickMode(boolean a0) {  }
        @Override public void setClickable(boolean a0) {  }
        @Override public float getGlowBrightness() { return 0f; }
        @Override public void setGlowBrightness(float a0) {  }
        @Override public void setText(java.lang.String a0) {  }
        @Override public java.lang.String getText() { return ""; }
        @Override public void setSkipPlayingPressedSoundOnce(boolean a0) {  }
        @Override public void setHighlightBounceDown(boolean a0) {  }
        @Override public void setShowTooltipWhileInactive(boolean a0) {  }
        @Override public void setRightClicksOkWhenDisabled(boolean a0) {  }
        @Override public void setFlashBrightness(float a0) {  }
        @Override public void flash(boolean a0, float a1, float a2) {  }
        @Override public void flash(boolean a0) {  }
        @Override public void flash() {  }
        @Override public void setPerformActionWhenDisabled(boolean a0) {  }
        @Override public boolean isPerformActionWhenDisabled() { return false; }
        @Override public boolean isSkipPlayingPressedSoundOnce() { return false; }
        @Override public java.lang.Object getCustomData() { return null; }
        @Override public void setCustomData(java.lang.Object a0) {  }
        @Override public void setShortcutNoHighlight(int a0) {  }
        @Override public com.fs.starfarer.api.ui.PositionAPI getPosition() { return position; }
        @Override public void render(float a0) {  }
        @Override public void advance(float a0) {  }
        @Override public void setOpacity(float a0) {  }
        @Override public float getOpacity() { return 0f; }
        @Override public void focusLost() {  }
        @Override public float getWidth() { return 0f; }
        @Override public float getHeight() { return 0f; }
        @Override public float getX() { return 0f; }
        @Override public float getY() { return 0f; }
        @Override public com.fs.starfarer.api.ui.UIPanelAPI getParent() { return new Panel(); }
        @Override public void setParent2(com.fs.starfarer.api.ui.UIPanelAPI a0) {  }
        @Override public void setPosition2(com.fs.starfarer.api.ui.PositionAPI a0) {  }
        @Override public void processInput(java.util.List<com.fs.starfarer.api.input.InputEventAPI> a0) {  }
    }
}
