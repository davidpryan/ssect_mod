package data.scripts.coopcombat;

import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.loading.*;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.*;

/** Abstract so it compiles against any game version's API; no test builds one directly. */
public abstract class MockShipVariant implements ShipVariantAPI {
    public ShipVariantAPI clone() {
        return null;
    }
    public ShipHullSpecAPI getHullSpec() {
        return null;
    }

    public String displayName;
    public String getDisplayName() {
        return displayName;
    }
    public String getDesignation() {
        return null;
    }
    public Collection<String> getHullMods() {
        return null;
    }
    public void clearHullMods() {

    }
    public EnumSet<ShipHullSpecAPI.ShipTypeHints> getHints() {
        return null;
    }
    public void addMod(String s) {

    }
    public void removeMod(String s) {

    }
    public void addWeapon(String s, String s1) {

    }
    public int getNumFluxVents() {
        return 0;
    }
    public int getNumFluxCapacitors() {
        return 0;
    }
    public List<String> getNonBuiltInWeaponSlots() {
        return null;
    }
    public String getWeaponId(String s) {
        return null;
    }
    public void setNumFluxCapacitors(int i) {

    }
    public void setNumFluxVents(int i) {

    }
    public void setSource(VariantSource variantSource) {

    }
    public void clearSlot(String s) {

    }
    public WeaponSpecAPI getWeaponSpec(String s) {
        return null;
    }
    public Collection<String> getFittedWeaponSlots() {
        return null;
    }
    public void autoGenerateWeaponGroups() {

    }
    public boolean hasUnassignedWeapons() {
        return false;
    }
    public void assignUnassignedWeapons() {

    }
    public WeaponGroupSpec getGroup(int i) {
        return null;
    }
    public int computeOPCost(MutableCharacterStatsAPI mutableCharacterStatsAPI) {
        return 0;
    }
    public int computeWeaponOPCost(MutableCharacterStatsAPI mutableCharacterStatsAPI) {
        return 0;
    }
    public int computeHullModOPCost() {
        return 0;
    }
    public int computeHullModOPCost(MutableCharacterStatsAPI mutableCharacterStatsAPI) {
        return 0;
    }
    public VariantSource getSource() {
        return null;
    }
    public boolean isStockVariant() {
        return false;
    }
    public boolean isEmptyHullVariant() {
        return false;
    }
    public void setHullVariantId(String s) {

    }
    public String getHullVariantId() {
        return null;
    }
    public List<WeaponGroupSpec> getWeaponGroups() {
        return null;
    }
    public void addWeaponGroup(WeaponGroupSpec weaponGroupSpec) {

    }
    public void setVariantDisplayName(String s) {

    }
    public ShipAPI.HullSize getHullSize() {
        return null;
    }
    public boolean isFighter() {
        return false;
    }
    public String getFullDesignationWithHullName() {
        return null;
    }
    public boolean hasHullMod(String s) {
        return false;
    }
    public WeaponSlotAPI getSlot(String s) {
        return null;
    }
    public boolean isCombat() {
        return false;
    }
    public boolean isStation() {
        return false;
    }
    public String getWingId(int i) {
        return null;
    }
    public void setWingId(int i, String s) {

    }
    public List<String> getWings() {
        return null;
    }
    public List<String> getLaunchBaysSlotIds() {
        return null;
    }
    public List<String> getFittedWings() {
        return null;
    }
    public void setHullSpecAPI(ShipHullSpecAPI shipHullSpecAPI) {

    }
    public Set<String> getPermaMods() {
        return null;
    }
    public void clearPermaMods() {

    }
    public void removePermaMod(String s) {

    }
    public void addPermaMod(String s) {

    }
    public void addPermaMod(String modId, boolean isSMod) {

    }
    public boolean isCarrier() {
        return false;
    }
    public List<String> getSortedMods() {
        return null;
    }
    public Set<String> getSuppressedMods() {
        return null;
    }
    public void addSuppressedMod(String s) {

    }
    public void removeSuppressedMod(String s) {

    }
    public void clearSuppressedMods() {

    }
    public boolean isGoalVariant() {
        return false;
    }
    public void setGoalVariant(boolean b) {

    }
    public Collection<String> getNonBuiltInHullmods() {
        return null;
    }
    public FighterWingSpecAPI getWing(int i) {
        return null;
    }
    public int getUnusedOP(MutableCharacterStatsAPI mutableCharacterStatsAPI) {
        return 0;
    }
    public boolean isCivilian() {
        return false;
    }
    public List<String> getModuleSlots() {
        return null;
    }
    public MutableShipStatsAPI getStatsForOpCosts() {
        return null;
    }
    public boolean isLiner() {
        return false;
    }
    public boolean isFreighter() {
        return false;
    }
    public boolean isTanker() {
        return false;
    }
    public boolean isDHull() {
        return false;
    }
    public Map<String, String> getStationModules() {
        return null;
    }
    public List<String> getNonBuiltInWings() {
        return null;
    }
    public boolean hasTag(String s) {
        return false;
    }
    public void addTag(String s) {

    }
    public void removeTag(String s) {

    }
    public Collection<String> getTags() {
        return null;
    }
    public void clearTags() {

    }
    public void clear() {

    }
    public String getOriginalVariant() {
        return "original";
    }
    public void setOriginalVariant(String targetVariant) {

    }
    public ShipVariantAPI getModuleVariant(String slotId) {
        return null;
    }
    public void setModuleVariant(String slotId, ShipVariantAPI variant) {

    }
    public boolean isTransport() {
        return false;
    }
    public String getVariantFilePath() {
        return null;
    }
    public LinkedHashSet<String> getSMods() {
        return null;
    }
    public String getFullDesignationWithHullNameForShip() {
        return null;
    }
    public void refreshBuiltInWings() {

    }
    public boolean hasDMods() {
        return false;
    }
    public LinkedHashSet<String> getSModdedBuiltIns() {
        return null;
    }
    public boolean isMayAutoAssignWeapons() {
        return false;
    }
    public void setMayAutoAssignWeapons(boolean mayAutoAssign) {

    }
    public String getFullDesignationForShip() {
        return "";
    }
    public JSONObject toJSONObject() throws JSONException {
        return null;
    }

    // Added to ShipVariantAPI in 0.98.5a-RC9.
    @Override
    public void clearWings() {

    }

    @Override
    public void clearWeapons() {

    }
}
