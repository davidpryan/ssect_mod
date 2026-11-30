package coop.ui;

import coop.net.CoopConnectionRole;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Wording and geometry of {@link CoopPartnerStatus}: everything the partner helpers say. */
class CoopPartnerStatusTest {

    private static final String DOT = CoopHudState.SEPARATOR_DOT;

    private static CoopPartnerStatus sameSystem(float distance, float bearing) {
        return new CoopPartnerStatus("Alice", true, "corvus", "Corvus", false, true, distance, bearing,
                CoopPartnerStatus.Activity.NONE, "", "", 14, 182);
    }

    private static CoopPartnerStatus otherSystem(float ly, float bearing) {
        return new CoopPartnerStatus("Alice", true, "askonia", "Askonia", false, false, ly, bearing,
                CoopPartnerStatus.Activity.NONE, "", "", 14, 182);
    }

    @Test
    void bearingFollowsTheStarsectorConvention() {
        assertEquals(0f, CoopPartnerStatus.bearing(0, 0, 10, 0), 1e-4);
        assertEquals(90f, CoopPartnerStatus.bearing(0, 0, 0, 10), 1e-4);
        assertEquals(180f, CoopPartnerStatus.bearing(0, 0, -10, 0), 1e-4);
        assertEquals(270f, CoopPartnerStatus.bearing(0, 0, 0, -10), 1e-4);
    }

    @Test
    void compassHasEightPointsWithNorthUp() {
        assertEquals("E", CoopPartnerStatus.compass(0f));
        assertEquals("NE", CoopPartnerStatus.compass(45f));
        assertEquals("N", CoopPartnerStatus.compass(90f));
        assertEquals("NW", CoopPartnerStatus.compass(135f));
        assertEquals("W", CoopPartnerStatus.compass(180f));
        assertEquals("SW", CoopPartnerStatus.compass(225f));
        assertEquals("S", CoopPartnerStatus.compass(270f));
        assertEquals("SE", CoopPartnerStatus.compass(315f));
        assertEquals("E", CoopPartnerStatus.compass(359f));
        assertEquals("SE", CoopPartnerStatus.compass(-45f));
        assertEquals("N", CoopPartnerStatus.compass(67.6f));
    }

    @Test
    void unitsRoundSoTheLineDoesNotFlicker() {
        assertEquals("650 su", CoopPartnerStatus.formatUnits(640f));
        assertEquals("3.1k su", CoopPartnerStatus.formatUnits(3_120f));
        assertEquals("12k su", CoopPartnerStatus.formatUnits(12_400f));
        assertEquals("0 su", CoopPartnerStatus.formatUnits(-5f));
    }

    @Test
    void lightYearsKeepOneDecimalUnderTen() {
        assertEquals("under 0.1 ly", CoopPartnerStatus.formatLightYears(0.04f));
        assertEquals("4.2 ly", CoopPartnerStatus.formatLightYears(4.24f));
        assertEquals("12 ly", CoopPartnerStatus.formatLightYears(12.4f));
    }

    @Test
    void theHudLineNamesThePlaceDistanceDirectionAndFleet() {
        assertEquals("Partner Alice · Corvus, 3.1k su NE · 14 ships",
                sameSystem(3_100f, 45f).hudLine(DOT));
        assertEquals("Partner Alice · Askonia, 12 ly W · 14 ships",
                otherSystem(12.3f, 180f).hudLine(DOT));
    }

    @Test
    void aPartnerCloseByIsBesideYouWithNoDirection() {
        CoopPartnerStatus close = sameSystem(250f, 10f);
        assertTrue(close.beside());
        assertEquals("Partner Alice · beside you · 14 ships", close.hudLine(DOT));
        assertEquals("Beside you in Corvus.", close.whereSentence());
        assertEquals("", close.arrowLabel(DOT), "no arrow beside you, so no label");
        assertTrue(sameSystem(CoopPartnerStatus.BESIDE_DISTANCE, 0f).beside());
        assertEquals("Partner Alice · Corvus, 650 su E · 14 ships", sameSystem(650f, 0f).hudLine(DOT));
    }

    @Test
    void anUnlocatedPartnerStillShowsWhatTheyAreDoing() {
        CoopPartnerStatus away = CoopPartnerStatus.unlocated("Alice",
                CoopPartnerStatus.Activity.IN_BATTLE, "Pirate Raiders", "5/6 vs 3/8");
        assertEquals("Partner Alice · location unknown · fighting Pirate Raiders (5/6 vs 3/8)",
                away.hudLine(DOT));
        assertEquals("Alice" + DOT + "in battle", away.arrowLabel(DOT));
        assertEquals("", away.fleetSentence());
    }

    @Test
    void activityWording() {
        CoopPartnerStatus base = sameSystem(3_000f, 0f);
        assertEquals("at Jangala", with(base, CoopPartnerStatus.Activity.IN_DIALOG, "Jangala").activityText());
        assertEquals("in a dialog", with(base, CoopPartnerStatus.Activity.IN_DIALOG, "").activityText());
        assertEquals("paused", with(base, CoopPartnerStatus.Activity.PAUSED, "").activityText());
        assertEquals("in a menu", with(base, CoopPartnerStatus.Activity.IN_MENU, "").activityText());
        assertEquals("in battle", with(base, CoopPartnerStatus.Activity.IN_BATTLE, "").activityText());
        assertEquals("", base.activityText());
        assertEquals("Flying.", base.activitySentence());
    }

    @Test
    void theGatesClaimIdSaysShoppingHiringOrColonyManagement() {
        assertEquals(CoopPartnerStatus.Activity.SHOPPING, CoopPartnerStatus.dialogActivity(
                coop.interaction.CoopSharedStation.shopIdFor("jangala_station")));
        assertEquals(CoopPartnerStatus.Activity.HIRING, CoopPartnerStatus.dialogActivity(
                coop.interaction.CoopSharedStation.commIdFor("jangala_station")));
        assertEquals(CoopPartnerStatus.Activity.MANAGING_COLONIES,
                CoopPartnerStatus.dialogActivity("coop:colony-management"));
        assertEquals(CoopPartnerStatus.Activity.IN_DIALOG, CoopPartnerStatus.dialogActivity("jangala_station"));
        assertEquals(CoopPartnerStatus.Activity.IN_DIALOG, CoopPartnerStatus.dialogActivity(""));
        assertEquals(CoopPartnerStatus.Activity.IN_DIALOG, CoopPartnerStatus.dialogActivity(null));
        assertEquals(CoopPartnerStatus.Activity.IN_DIALOG, CoopPartnerStatus.dialogActivity("coop:shop:"),
                "a shop prefix with no station is no shop");
    }

    @Test
    void shoppingHiringAndColonyManagementWording() {
        CoopPartnerStatus base = sameSystem(3_000f, 0f);
        CoopPartnerStatus shop = with(base, CoopPartnerStatus.Activity.SHOPPING, "Jangala");
        assertEquals("shopping at Jangala", shop.activityText());
        assertEquals("Using the shop at Jangala: trade, ships, refit or storage.", shop.activitySentence());
        assertEquals("shopping", with(base, CoopPartnerStatus.Activity.SHOPPING, "").activityText());
        CoopPartnerStatus hire = with(base, CoopPartnerStatus.Activity.HIRING, "Jangala");
        assertEquals("hiring at Jangala", hire.activityText());
        assertEquals("Talking to someone for hire in Jangala's comm directory.", hire.activitySentence());
        CoopPartnerStatus colony = with(base, CoopPartnerStatus.Activity.MANAGING_COLONIES, "colony management");
        assertEquals("managing colonies", colony.activityText());
        assertEquals("In colony management.", colony.activitySentence());
        assertTrue(colony.hudLine(DOT).contains(DOT + "managing colonies"), colony.hudLine(DOT));
    }

    @Test
    void longNamesAreClippedOnTheHudLineButNotOnThePage() {
        String enemy = "Luddic Path Raiding Fleet of Great Length";
        CoopPartnerStatus fighting = with(sameSystem(3_000f, 0f), CoopPartnerStatus.Activity.IN_BATTLE, enemy);
        assertTrue(fighting.activityText().length() <= "fighting ".length() + CoopPartnerStatus.DETAIL_MAX);
        assertTrue(fighting.activityText().endsWith(".."));
        assertTrue(fighting.activitySentence().contains(enemy));
    }

    @Test
    void arrowLabelsAreShort() {
        assertEquals("Alice 3.1k su", sameSystem(3_100f, 0f).arrowLabel(DOT));
        assertEquals("Alice · Askonia 12 ly", otherSystem(12f, 0f).arrowLabel(DOT));
        CoopPartnerStatus hyper = new CoopPartnerStatus("Alice", true, "hyperspace", "hyperspace", true,
                false, 4.2f, 0f, CoopPartnerStatus.Activity.NONE, "", "", 3, 40);
        assertEquals("Alice · hyperspace 4.2 ly", hyper.arrowLabel(DOT));
        assertEquals("In hyperspace, 4.2 ly to the E of you.", hyper.whereSentence());
    }

    @Test
    void blankInputsAreNormalised() {
        CoopPartnerStatus status = new CoopPartnerStatus("  ", true, null, null, false, true, Float.NaN,
                Float.POSITIVE_INFINITY, null, null, null, -3, -1);
        assertEquals(CoopPartnerStatus.DEFAULT_NAME, status.name());
        assertEquals(0f, status.distance());
        assertEquals(0f, status.bearingDegrees());
        assertEquals(CoopPartnerStatus.Activity.NONE, status.activity());
        assertEquals(0, status.ships());
        assertEquals("", status.fleetText());
    }

    @Test
    void oneShipIsSingular() {
        CoopPartnerStatus solo = new CoopPartnerStatus("Alice", true, "c", "Corvus", false, true, 3_000f, 0f,
                CoopPartnerStatus.Activity.NONE, "", "", 1, 5);
        assertEquals("1 ship", solo.fleetText());
        assertEquals("1 ship, 5 fleet points.", solo.fleetSentence());
    }

    @Test
    void thePauseHolderSaysWhenThePartnerPausedOrIsReadingAScreen() {
        assertEquals(CoopPartnerStatus.Activity.PAUSED,
                CoopPartnerStatus.activityFromPauseHolder(CoopConnectionRole.HOST, "guest"));
        assertEquals(CoopPartnerStatus.Activity.IN_MENU,
                CoopPartnerStatus.activityFromPauseHolder(CoopConnectionRole.HOST, "guest's screen"));
        assertEquals(CoopPartnerStatus.Activity.NONE,
                CoopPartnerStatus.activityFromPauseHolder(CoopConnectionRole.HOST, "you"));
        assertEquals(CoopPartnerStatus.Activity.PAUSED,
                CoopPartnerStatus.activityFromPauseHolder(CoopConnectionRole.GUEST, "host"));
        assertEquals(CoopPartnerStatus.Activity.NONE,
                CoopPartnerStatus.activityFromPauseHolder(CoopConnectionRole.GUEST, "your screen"));
        assertEquals(CoopPartnerStatus.Activity.IN_MENU,
                CoopPartnerStatus.activityFromPauseHolder(CoopConnectionRole.GUEST, "host's screen"));
        assertEquals(CoopPartnerStatus.Activity.NONE,
                CoopPartnerStatus.activityFromPauseHolder(CoopConnectionRole.GUEST, "combat"));
        assertEquals(CoopPartnerStatus.Activity.NONE,
                CoopPartnerStatus.activityFromPauseHolder(CoopConnectionRole.NONE, "guest"));
        assertEquals(CoopPartnerStatus.Activity.NONE,
                CoopPartnerStatus.activityFromPauseHolder(CoopConnectionRole.HOST, null));
    }

    /** The holder words this class matches are the ones the HUD really produces for each role. */
    @Test
    void theHolderWordsMatchTheHudsOwnMapping() {
        assertEquals("guest", CoopHudState.displayHolder(CoopHudState.HOLDER_GUEST, CoopConnectionRole.HOST));
        assertEquals("guest's screen",
                CoopHudState.displayHolder(CoopHudState.HOLDER_GUEST_SCREEN, CoopConnectionRole.HOST));
        assertEquals("host", CoopHudState.displayHolder(CoopHudState.HOLDER_HOST, CoopConnectionRole.GUEST));
    }

    @Test
    void battleScoreNeedsBothSides() {
        assertEquals("5/6 vs 3/8", CoopPartnerStatus.battleScore(5, 6, 3, 8));
        assertEquals("", CoopPartnerStatus.battleScore(0, 0, 3, 8));
        assertEquals("", CoopPartnerStatus.battleScore(5, 6, 0, 0));
    }

    @Test
    void theHudLineFallsBackToThePipeSeparator() {
        assertFalse(sameSystem(3_000f, 0f).hudLine(null).contains("·"));
        assertTrue(sameSystem(3_000f, 0f).hudLine(null).contains(" | "));
    }

    private static CoopPartnerStatus with(CoopPartnerStatus base, CoopPartnerStatus.Activity activity, String detail) {
        return new CoopPartnerStatus(base.name(), base.located(), base.locationId(), base.locationName(),
                base.inHyperspace(), base.sameLocation(), base.distance(), base.bearingDegrees(), activity,
                detail, "", base.ships(), base.fleetPoints());
    }
}
