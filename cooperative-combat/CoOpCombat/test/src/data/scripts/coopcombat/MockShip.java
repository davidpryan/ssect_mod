package data.scripts.coopcombat;

import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.CombatListenerManagerAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import org.lwjgl.util.vector.Vector2f;

import java.awt.*;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Abstract so it compiles against any game version's API; no test builds one directly. */
public abstract class MockShip implements ShipAPI {
    public String getFleetMemberId() {
        return null;
    }
    public Vector2f getMouseTarget() {
        return null;
    }
    public boolean isShuttlePod() {
        return false;
    }
    public boolean isDrone() {
        return false;
    }
    public boolean isFighter() {
        return false;
    }
    public boolean isFrigate() {
        return false;
    }
    public boolean isDestroyer() {
        return false;
    }
    public boolean isCruiser() {
        return false;
    }
    public boolean isCapital() {
        return false;
    }
    public HullSize getHullSize() {
        return null;
    }
    public ShipAPI getShipTarget() {
        return null;
    }
    public void setShipTarget(ShipAPI shipAPI) {

    }
    public int getOriginalOwner() {
        return 0;
    }
    public void setOriginalOwner(int i) {

    }
    public void resetOriginalOwner() {

    }
    public MutableShipStatsAPI getMutableStats() {
        return null;
    }
    public boolean isHulk() {
        return false;
    }
    public List<WeaponAPI> getAllWeapons() {
        return null;
    }
    public ShipSystemAPI getPhaseCloak() {
        return null;
    }
    public ShipSystemAPI getSystem() {
        return null;
    }
    public ShipSystemAPI getTravelDrive() {
        return null;
    }
    public void toggleTravelDrive() {

    }
    public void setShield(ShieldAPI.ShieldType shieldType, float v, float v1, float v2) {

    }
    public ShipHullSpecAPI getHullSpec() {
        return null;
    }


    MockShipVariant variant;
    public ShipVariantAPI getVariant() {
        return variant;
    }
    public void useSystem() {

    }
    public FluxTrackerAPI getFluxTracker() {
        return null;
    }

    @SuppressWarnings("deprecation")
    public List<ShipAPI> getWingMembers() {
        return null;
    }
    public ShipAPI getWingLeader() {
        return null;
    }
    public boolean isWingLeader() {
        return false;
    }
    public FighterWingAPI getWing() {
        return null;
    }
    public List<ShipAPI> getDeployedDrones() {
        return null;
    }
    public ShipAPI getDroneSource() {
        return null;
    }
    public Object getWingToken() {
        return null;
    }
    public ArmorGridAPI getArmorGrid() {
        return null;
    }
    public void setRenderBounds(boolean b) {

    }
    public void setCRAtDeployment(float v) {

    }
    public float getCRAtDeployment() {
        return 0;
    }
    public float getCurrentCR() {
        return 0;
    }
    public void setCurrentCR(float v) {

    }
    public float getWingCRAtDeployment() {
        return 0;
    }
    public void setHitpoints(float v) {

    }
    public float getTimeDeployedForCRReduction() {
        return 0;
    }
    public float getFullTimeDeployed() {
        return 0;
    }
    public boolean losesCRDuringCombat() {
        return false;
    }
    public boolean controlsLocked() {
        return false;
    }
    public void setControlsLocked(boolean b) {

    }
    public void setShipSystemDisabled(boolean b) {

    }
    public Set<WeaponAPI> getDisabledWeapons() {
        return null;
    }
    public int getNumFlameouts() {
        return 0;
    }
    public float getHullLevelAtDeployment() {
        return 0;
    }
    public void setSprite(String s, String s1) {

    }
    public SpriteAPI getSpriteAPI() {
        return null;
    }
    public ShipEngineControllerAPI getEngineController() {
        return null;
    }
    public void giveCommand(ShipCommand shipCommand, Object o, int i) {

    }
    public void setShipAI(ShipAIPlugin shipAIPlugin) {

    }
    public ShipAIPlugin getShipAI() {
        return null;
    }
    public void resetDefaultAI() {

    }
    public void turnOnTravelDrive() {

    }
    public void turnOnTravelDrive(float v) {

    }
    public void turnOffTravelDrive() {

    }
    public boolean isRetreating() {
        return false;
    }
    public void abortLanding() {

    }
    public void beginLandingAnimation(ShipAPI shipAPI) {

    }
    public boolean isLanding() {
        return false;
    }
    public boolean isFinishedLanding() {
        return false;
    }
    public boolean isAlive() {
        return false;
    }
    public boolean isInsideNebula() {
        return false;
    }
    public void setInsideNebula(boolean b) {

    }
    public boolean isAffectedByNebula() {
        return false;
    }
    public void setAffectedByNebula(boolean b) {

    }
    public float getDeployCost() {
        return 0;
    }
    public void removeWeaponFromGroups(WeaponAPI weaponAPI) {

    }
    public void applyCriticalMalfunction(Object o) {

    }
    public float getBaseCriticalMalfunctionDamage() {
        return 0;
    }
    public float getEngineFractionPermanentlyDisabled() {
        return 0;
    }
    public float getCombinedAlphaMult() {
        return 0;
    }
    public float getLowestHullLevelReached() {
        return 0;
    }
    public ShipwideAIFlags getAIFlags() {
        return null;
    }
    public List<WeaponGroupAPI> getWeaponGroupsCopy() {
        return null;
    }
    public boolean isHoldFire() {
        return false;
    }
    public boolean isHoldFireOneFrame() {
        return false;
    }
    public void setHoldFireOneFrame(boolean b) {

    }
    public boolean isPhased() {
        return false;
    }
    public boolean isAlly() {
        return false;
    }
    public void setWeaponGlow(float v, Color color, EnumSet<WeaponAPI.WeaponType> enumSet) {

    }
    public void setVentCoreColor(Color color) {

    }
    public void setVentFringeColor(Color color) {

    }
    public Color getVentCoreColor() {
        return null;
    }
    public Color getVentFringeColor() {
        return null;
    }
    public String getHullStyleId() {
        return null;
    }
    public WeaponGroupAPI getWeaponGroupFor(WeaponAPI weaponAPI) {
        return null;
    }
    public void setCopyLocation(Vector2f vector2f, float v, float v1) {

    }
    public Vector2f getCopyLocation() {
        return null;
    }
    public void setAlly(boolean b) {

    }
    public void applyCriticalMalfunction(Object o, boolean b) {

    }
    public String getId() {
        return null;
    }



    public String name;
    public String getName() {
        return name;
    }
    public void setJitter(Object o, Color color, float v, int i, float v1) {

    }
    public void setJitterUnder(Object o, Color color, float v, int i, float v1) {

    }
    public void setJitter(Object o, Color color, float v, int i, float v1, float v2) {

    }
    public void setJitterUnder(Object o, Color color, float v, int i, float v1, float v2) {

    }
    public float getTimeDeployedUnderPlayerControl() {
        return 0;
    }
    public SpriteAPI getSmallTurretCover() {
        return null;
    }
    public SpriteAPI getSmallHardpointCover() {
        return null;
    }
    public SpriteAPI getMediumTurretCover() {
        return null;
    }
    public SpriteAPI getMediumHardpointCover() {
        return null;
    }
    public SpriteAPI getLargeTurretCover() {
        return null;
    }
    public SpriteAPI getLargeHardpointCover() {
        return null;
    }
    public boolean isDefenseDisabled() {
        return false;
    }
    public void setDefenseDisabled(boolean b) {

    }
    public void setPhased(boolean b) {

    }
    public void setExtraAlphaMult(float v) {

    }
    public void setApplyExtraAlphaToEngines(boolean b) {

    }
    public void setOverloadColor(Color color) {

    }
    public void resetOverloadColor() {

    }
    public Color getOverloadColor() {
        return null;
    }
    public boolean isRecentlyShotByPlayer() {
        return false;
    }
    public float getMaxSpeedWithoutBoost() {
        return 0;
    }
    public float getHardFluxLevel() {
        return 0;
    }
    public void fadeToColor(Object o, Color color, float v, float v1, float v2) {

    }
    public boolean isShowModuleJitterUnder() {
        return false;
    }
    public void setShowModuleJitterUnder(boolean b) {

    }
    public void addAfterimage(Color color, float v, float v1, float v2, float v3, float v4, float v5, float v6, float v7, boolean b, boolean b1, boolean b2) {

    }
    public PersonAPI getCaptain() {
        return null;
    }
    public WeaponSlotAPI getStationSlot() {
        return null;
    }
    public void setStationSlot(WeaponSlotAPI weaponSlotAPI) {

    }
    public ShipAPI getParentStation() {
        return null;
    }
    public void setParentStation(ShipAPI shipAPI) {

    }
    public Vector2f getFixedLocation() {
        return null;
    }
    public void setFixedLocation(Vector2f vector2f) {

    }
    public boolean hasRadarRibbonIcon() {
        return false;
    }
    public boolean isTargetable() {
        return false;
    }
    public void setStation(boolean b) {

    }
    public boolean isSelectableInWarroom() {
        return false;
    }
    public boolean isShipWithModules() {
        return false;
    }
    public void setShipWithModules(boolean b) {

    }
    public List<ShipAPI> getChildModulesCopy() {
        return null;
    }
    public boolean isPiece() {
        return false;
    }
    public BoundsAPI getVisualBounds() {
        return null;
    }
    public Vector2f getRenderOffset() {
        return null;
    }
    public ShipAPI splitShip() {
        return null;
    }
    public int getNumFighterBays() {
        return 0;
    }
    public boolean isPullBackFighters() {
        return false;
    }
    public void setPullBackFighters(boolean b) {

    }
    public boolean hasLaunchBays() {
        return false;
    }
    public List<FighterLaunchBayAPI> getLaunchBaysCopy() {
        return null;
    }
    public float getFighterTimeBeforeRefit() {
        return 0;
    }
    public void setFighterTimeBeforeRefit(float v) {

    }
    public List<FighterWingAPI> getAllWings() {
        return null;
    }
    public float getSharedFighterReplacementRate() {
        return 0;
    }
    public boolean areSignificantEnemiesInRange() {
        return false;
    }
    public List<WeaponAPI> getUsableWeapons() {
        return null;
    }
    public Vector2f getModuleOffset() {
        return null;
    }
    public float getMassWithModules() {
        return 0;
    }
    public PersonAPI getOriginalCaptain() {
        return null;
    }
    public boolean isRenderEngines() {
        return false;
    }
    public void setRenderEngines(boolean b) {

    }
    public WeaponGroupAPI getSelectedGroupAPI() {
        return null;
    }
    public void setHullSize(HullSize hullSize) {

    }
    public void ensureClonedStationSlotSpec() {

    }
    public void setMaxHitpoints(float maxArmor) {

    }
    public void setDHullOverlay(String spriteName) {

    }
    public boolean isStation() {
        return false;
    }
    public boolean isStationModule() {
        return false;
    }
    public boolean areAnyEnemiesInRange() {
        return false;
    }
    public void blockCommandForOneFrame(ShipCommand command) {

    }
    public float getMaxTurnRate() {
        return 0;
    }
    public float getTurnAcceleration() {
        return 0;
    }
    public float getTurnDeceleration() {
        return 0;
    }
    public float getDeceleration() {
        return 0;
    }
    public float getAcceleration() {
        return 0;
    }
    public float getMaxSpeed() {
        return 0;
    }
    public float getFluxLevel() {
        return 0;
    }
    public float getCurrFlux() {
        return 0;
    }
    public float getMaxFlux() {
        return 0;
    }
    public float getMinFluxLevel() {
        return 0;
    }
    public float getMinFlux() {
        return 0;
    }
    public void setLightDHullOverlay() {

    }
    public void setMediumDHullOverlay() {

    }
    public void setHeavyDHullOverlay() {

    }
    public boolean isJitterShields() {
        return false;
    }
    public void setJitterShields(boolean jitterShields) {

    }
    public boolean isInvalidTransferCommandTarget() {
        return false;
    }
    public void setInvalidTransferCommandTarget(boolean invalidTransferCommandTarget) {

    }
    public void clearDamageDecals() {

    }
    public void syncWithArmorGridState() {

    }
    public void syncWeaponDecalsWithArmorDamage() {

    }
    public boolean isDirectRetreat() {
        return false;
    }
    public void setRetreating(boolean retreating, boolean direct) {

    }
    public boolean isLiftingOff() {
        return false;
    }
    public void setVariantForHullmodCheckOnly(ShipVariantAPI variant) {

    }
    public Vector2f getShieldCenterEvenIfNoShield() {
        return null;
    }
    public float getShieldRadiusEvenIfNoShield() {
        return 0;
    }
    public FleetMemberAPI getFleetMember() {
        return null;
    }
    public Vector2f getShieldTarget() {
        return null;
    }
    public void setShieldTargetOverride(float x, float y) {

    }
    public CombatListenerManagerAPI getListenerManager() {
        return null;
    }
    public void addListener(Object listener) {

    }
    public void removeListener(Object listener) {

    }
    public void removeListenerOfClass(Class<?> c) {

    }
    public boolean hasListener(Object listener) {
        return false;
    }
    public boolean hasListenerOfClass(Class<?> c) {
        return false;
    }
    public <T> List<T> getListeners(Class<T> c) {
        return null;
    }
    public Object getParamAboutToApplyDamage() {
        return null;
    }
    public void setParamAboutToApplyDamage(Object param) {

    }
    public float getFluxBasedEnergyWeaponDamageMultiplier() {
        return 0;
    }
    public void setName(String name) {

    }
    public void setHulk(boolean isHulk) {

    }
    public void setCaptain(PersonAPI captain) {

    }
    public float getShipExplosionRadius() {
        return 0;
    }
    public void setCircularJitter(boolean circular) {

    }
    public float getExtraAlphaMult() {
        return 0;
    }
    public void setAlphaMult(float alphaMult) {

    }
    public float getAlphaMult() {
        return 0;
    }
    public void setAnimatedLaunch() {

    }
    public void setLaunchingShip(ShipAPI launchingShip) {

    }
    public boolean isNonCombat(boolean considerOrders) {
        return false;
    }
    public float findBestArmorInArc(float facing, float arc) {
        return 0;
    }
    public float getAverageArmorInSlice(float direction, float arc) {
        return 0;
    }
    public void setHoldFire(boolean holdFire) {

    }
    public void cloneVariant() {

    }
    public void setTimeDeployed(float timeDeployed) {

    }
    public void setFluxVentTextureSheet(String textureId) {

    }
    public String getFluxVentTextureSheet() {
        return null;
    }
    public float getAimAccuracy() {
        return 0;
    }
    public float getForceCarrierTargetTime() {
        return 0;
    }
    public void setForceCarrierTargetTime(float forceCarrierTargetTime) {

    }
    public float getForceCarrierPullBackTime() {
        return 0;
    }
    public void setForceCarrierPullBackTime(float forceCarrierPullBackTime) {

    }
    public ShipAPI getForceCarrierTarget() {
        return null;
    }
    public void setForceCarrierTarget(ShipAPI forceCarrierTarget) {

    }
    public void setWing(FighterWingAPI wing) {

    }
    public float getExplosionScale() {
        return 0;
    }
    public void setExplosionScale(float explosionScale) {

    }
    public Color getExplosionFlashColorOverride() {
        return null;
    }
    public void setExplosionFlashColorOverride(Color explosionFlashColorOverride) {

    }
    public Vector2f getExplosionVelocityOverride() {
        return null;
    }
    public void setExplosionVelocityOverride(Vector2f explosionVelocityOverride) {

    }
    public void setNextHitHullDamageThresholdMult(float threshold, float multBeyondThreshold) {

    }
    public boolean isEngineBoostActive() {
        return false;
    }
    public void makeLookDisabled() {

    }
    public void setExtraAlphaMult2(float transparency) {

    }
    public float getExtraAlphaMult2() {
        return 0;
    }
    public void setDrone(boolean isDrone) {

    }
    public CombatEngineLayers getLayer() {
        return null;
    }
    public void setLayer(CombatEngineLayers layer) {

    }
    public boolean isForceHideFFOverlay() {
        return false;
    }
    public void setForceHideFFOverlay(boolean forceHideFFOverlay) {

    }
    public Set<String> getTags() {
        return null;
    }
    public void addTag(String tag) {

    }
    public boolean hasTag(String tag) {
        return false;
    }
    public void setSprite(SpriteAPI sprite) {

    }
    public float getPeakTimeRemaining() {
        return 0;
    }
    public EnumSet<CombatEngineLayers> getActiveLayers() {
        return null;
    }
    public boolean isShipSystemDisabled() {
        return false;
    }
    public boolean isDoNotFlareEnginesWhenStrafingOrDecelerating() {
        return false;
    }
    public void setDoNotFlareEnginesWhenStrafingOrDecelerating(boolean doNotFlare) {

    }
    public PersonAPI getFleetCommander() {
        return null;
    }
    public boolean isDoNotRender() {
        return false;
    }
    public void setDoNotRender(boolean doNotRender) {

    }
    public float getHulkChanceOverride() {
        return 0;
    }
    public void setHulkChanceOverride(float hulkChanceOverride) {

    }
    public float getImpactVolumeMult() {
        return 0;
    }
    public void setImpactVolumeMult(float impactVolumeMult) {

    }
    public Vector2f checkCollisionVsRay(Vector2f from, Vector2f to) {
        return null;
    }
    public boolean isPointInBounds(Vector2f p) {
        return false;
    }
    public boolean wasRemoved() {
        return false;
    }
    public boolean isSpawnDebris() {
        return false;
    }
    public void setSpawnDebris(boolean spawnDebris) {

    }
    public float getDHullOverlayAngleOffset() {
        return 0;
    }
    public void setDHullOverlayAngleOffset(float dHullOverlayAngleOffset) {

    }
    public float getExtraOverlayAngleOffset() {
        return 0;
    }
    public void setExtraOverlayAngleOffset(float extraOverlayAngleOffset) {

    }
    public void setExtraOverlay(String spriteName) {

    }
    public float getExtraOverlayShadowOpacity() {
        return 0;
    }
    public void setExtraOverlayShadowOpacity(float extraOverlayOpacity) {

    }
    public boolean isExtraOverlayMatchHullColor() {
        return false;
    }
    public void setExtraOverlayMatchHullColor(boolean extraOverlayMatchHullColor) {

    }
    public void resetSelectedGroup() {

    }
    public void removeTag(String tag) {

    }
    public boolean isSkipNextDamagedExplosion() {
        return false;
    }
    public void setSkipNextDamagedExplosion(boolean skipNextDamagedExplosion) {

    }
    public void setDefaultAI(FleetMemberAPI member) {

    }
    public boolean isNoDamagedExplosions() {
        return false;
    }
    public void setNoDamagedExplosions(boolean noDamagedExplosions) {

    }
    public boolean isDoNotRenderSprite() {
        return false;
    }
    public void setDoNotRenderSprite(boolean doNotRenderSprite) {

    }
    public boolean isDoNotRenderShield() {
        return false;
    }
    public void setDoNotRenderShield(boolean doNotRenderShield) {

    }
    public boolean isDoNotRenderWeapons() {
        return false;
    }
    public void setDoNotRenderWeapons(boolean doNotRenderWeapons) {

    }
    public void setDoNotRenderVentingAnimation(boolean doNotRenderVentingAnimation) {

    }
    public boolean isDoNotRenderVentingAnimation() {
        return false;
    }
    public String getShipCollisionSoundOverride() {
        return "";
    }
    public void setShipCollisionSoundOverride(String shipCollisionSoundOverride) {

    }
    public String getAsteroidCollisionSoundOverride() {
        return "";
    }
    public void setAsteroidCollisionSoundOverride(String asteroidCollisionSoundOverride) {

    }
    public String getParentPieceId() {
        return "";
    }
    public void setParentPieceId(String parentPieceId) {

    }
    public void applyEffectsAfterShipAddedToCombatEngine() {

    }
    public float getSinceLastDamageTaken() {
        return 0;
    }
    public boolean isNoMuzzleFlash() {
        return false;
    }
    public void setNoMuzzleFlash(boolean noMuzzleFlash) {

    }
    public boolean isBeingIgnored() {
        return false;
    }
    public boolean isBeingIgnored(boolean checkParent) {
        return false;
    }
    public void setBeingIgnored(boolean beingIgnored) {

    }
    public void setLowestHullLevelReached(float lowestHullLevelReached) {

    }
    public void setFleetMember(FleetMemberAPI member) {

    }
    public Vector2f getLocation() {
        return null;
    }
    public Vector2f getVelocity() {
        return null;
    }
    public float getFacing() {
        return 0;
    }
    public void setFacing(float v) {

    }
    public float getAngularVelocity() {
        return 0;
    }
    public void setAngularVelocity(float v) {

    }
    public int getOwner() {
        return 0;
    }
    public void setOwner(int i) {

    }
    public float getCollisionRadius() {
        return 0;
    }
    public CollisionClass getCollisionClass() {
        return null;
    }
    public void setCollisionClass(CollisionClass collisionClass) {

    }
    public float getMass() {
        return 0;
    }
    public void setMass(float v) {

    }
    public BoundsAPI getExactBounds() {
        return null;
    }
    public ShieldAPI getShield() {
        return null;
    }
    public float getHullLevel() {
        return 0;
    }
    public float getHitpoints() {
        return 0;
    }
    public float getMaxHitpoints() {
        return 0;
    }
    public void setCollisionRadius(float v) {

    }
    public Object getAI() {
        return null;
    }
    public boolean isExpired() {
        return false;
    }
    public void setCustomData(String key, Object data) {

    }
    public void removeCustomData(String key) {

    }
    public Map<String, Object> getCustomData() {
        return null;
    }

    // Added to ShipAPI in 0.98.5a-RC9.
    @Override
    public boolean isWasHulk() {
        return false;
    }

    @Override
    public void setWasHulk(boolean wasHulk) {

    }

    @Override
    public boolean isReallyPhaseShip() {
        return false;
    }

    @Override
    public List<ShipCommand> getCommands2() {
        return null;
    }

    @Override
    public List<ShipCommand> getBlockedCommands2() {
        return null;
    }
}
