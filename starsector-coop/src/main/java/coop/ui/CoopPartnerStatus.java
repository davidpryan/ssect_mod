package coop.ui;

import coop.interaction.CoopSharedStation;
import coop.net.CoopConnectionRole;

import java.util.Locale;

/**
 * Archon track: what this client knows about its partner right now, for the small campaign helpers -
 * the partner line under the link HUD, the off-screen arrow, the "Coop Partner" intel entry and the
 * arrival notices.
 *
 * <p>Immutable and engine-free. {@link CoopPartnerWatch} builds one a few times a second from the
 * partner's mirror fleet, the battle bridge and the pump; everything a player reads is worded here so
 * it is unit-testable without a sector.
 *
 * @param name           the partner's display name, never blank
 * @param located        whether the partner's mirror fleet was found in this client's world
 * @param locationId     the engine id of the partner's location, or "" when not located
 * @param locationName   "Corvus", "hyperspace", or "" when not located
 * @param inHyperspace   the partner is in hyperspace
 * @param sameLocation   the partner is in the same location as this player
 * @param distance       campaign units when {@code sameLocation}, light years otherwise
 * @param bearingDegrees from this player to the partner, Starsector convention (0 = east, 90 = north)
 * @param activity       what the partner is doing, as far as this client can tell
 * @param activityDetail the enemy fleet for a battle, the place for a dialog, else ""
 * @param battleScore    "5/6 vs 3/8" (ships up on each side) during a battle with a status, else ""
 * @param ships          ships in the partner's fleet as mirrored here, or 0 when not located
 * @param fleetPoints    fleet points of that fleet, or 0
 * @param travel         the HUD's words for the partner's running travel abilities
 *                       ({@code CoopPartnerTravel.describe}): "following you, running dark", or ""
 */
public record CoopPartnerStatus(String name,
                                boolean located,
                                String locationId,
                                String locationName,
                                boolean inHyperspace,
                                boolean sameLocation,
                                float distance,
                                float bearingDegrees,
                                Activity activity,
                                String activityDetail,
                                String battleScore,
                                int ships,
                                int fleetPoints,
                                String travel) {

    /** What the partner is doing. Ordered by how much it matters when two are true at once. */
    public enum Activity {
        NONE,
        IN_BATTLE,
        IN_DIALOG,
        PAUSED,
        IN_MENU,
        /** At a station's shop: its trade, ship, refit or storage screen. */
        SHOPPING,
        /** Talking to someone for hire in a station's comm directory. */
        HIRING,
        /** In the colony editor, which is no place. */
        MANAGING_COLONIES;

        /** A dialog at a place (its dock, shop or hire desk): moving between them is one visit. */
        public boolean atPlace() {
            return this == IN_DIALOG || this == SHOPPING || this == HIRING;
        }
    }

    /**
     * The gate's claim id for the colony editor; {@code CoopNetPump.COLONY_MANAGEMENT_ENTITY_ID} is
     * the same string (a test holds the two together).
     */
    public static final String COLONY_MANAGEMENT_CLAIM = "coop:colony-management";

    /**
     * What a partner holding the gate claim {@code claimId} is doing: at a station's shop or hire
     * desk ({@link CoopSharedStation}), in colony management, or in a plain dialog.
     */
    public static Activity dialogActivity(String claimId) {
        if (CoopSharedStation.isShopId(claimId)) {
            return Activity.SHOPPING;
        }
        if (CoopSharedStation.isCommId(claimId)) {
            return Activity.HIRING;
        }
        if (COLONY_MANAGEMENT_CLAIM.equals(claimId)) {
            return Activity.MANAGING_COLONIES;
        }
        return Activity.IN_DIALOG;
    }

    /**
     * Same location and closer than this, centre to centre (campaign units): "beside you", with no
     * direction and no arrow. Teleport to Partner lands two fleet radii plus 100 su away, so this
     * covers a landing for fleets up to 250 su in radius each.
     */
    public static final float BESIDE_DISTANCE = 600f;

    /** Longest enemy or place name the HUD line carries before it is cut with "..". */
    static final int DETAIL_MAX = 26;

    /** Used when the partner has no display name yet. */
    static final String DEFAULT_NAME = "Partner";

    private static final String[] COMPASS = {"E", "NE", "N", "NW", "W", "SW", "S", "SE"};

    public CoopPartnerStatus {
        name = name == null || name.trim().isEmpty() ? DEFAULT_NAME : name.trim();
        locationId = locationId == null ? "" : locationId;
        locationName = locationName == null ? "" : locationName.trim();
        activity = activity == null ? Activity.NONE : activity;
        activityDetail = activityDetail == null ? "" : activityDetail.trim();
        battleScore = battleScore == null ? "" : battleScore.trim();
        if (!Float.isFinite(distance) || distance < 0f) {
            distance = 0f;
        }
        if (!Float.isFinite(bearingDegrees)) {
            bearingDegrees = 0f;
        }
        ships = Math.max(0, ships);
        fleetPoints = Math.max(0, fleetPoints);
        travel = travel == null ? "" : travel.trim();
    }

    /** A reading with no travel abilities running (the shape before fork #72). */
    public CoopPartnerStatus(String name, boolean located, String locationId, String locationName,
                             boolean inHyperspace, boolean sameLocation, float distance, float bearingDegrees,
                             Activity activity, String activityDetail, String battleScore, int ships,
                             int fleetPoints) {
        this(name, located, locationId, locationName, inHyperspace, sameLocation, distance, bearingDegrees,
                activity, activityDetail, battleScore, ships, fleetPoints, "");
    }

    /** A partner whose fleet this client cannot see (mid-jump, or the mirror not built yet). */
    public static CoopPartnerStatus unlocated(String name, Activity activity, String detail, String score) {
        return new CoopPartnerStatus(name, false, "", "", false, false, 0f, 0f, activity, detail, score,
                0, 0);
    }

    // ---- geometry ----------------------------------------------------------------------------------

    /** Starsector-convention bearing (0 = east, 90 = north) from (fromX, fromY) to (toX, toY). */
    public static float bearing(float fromX, float fromY, float toX, float toY) {
        double degrees = Math.toDegrees(Math.atan2(toY - fromY, toX - fromX));
        if (degrees < 0) {
            degrees += 360.0;
        }
        return (float) degrees;
    }

    /** Eight-point compass for a Starsector bearing: N is screen-up, E is screen-right. */
    public static String compass(float bearingDegrees) {
        float normalized = bearingDegrees % 360f;
        if (normalized < 0f) {
            normalized += 360f;
        }
        int index = Math.round(normalized / 45f) % COMPASS.length;
        return COMPASS[index];
    }

    /** "650 su", "3.1k su", "12k su": rounded so the line does not flicker as fleets move. */
    public static String formatUnits(float units) {
        float value = Math.max(0f, units);
        if (value < 1000f) {
            return (Math.round(value / 50f) * 50) + " su";
        }
        if (value < 10_000f) {
            return String.format(Locale.ROOT, "%.1fk su", value / 1000f);
        }
        return Math.round(value / 1000f) + "k su";
    }

    /** "under 0.1 ly", "4.2 ly", "12 ly". */
    public static String formatLightYears(float ly) {
        float value = Math.max(0f, ly);
        if (value < 0.1f) {
            return "under 0.1 ly";
        }
        if (value < 10f) {
            return String.format(Locale.ROOT, "%.1f ly", value);
        }
        return Math.round(value) + " ly";
    }

    // ---- wording -----------------------------------------------------------------------------------

    /** True when the partner is close enough that a direction would be noise. */
    public boolean beside() {
        return located && sameLocation && distance <= BESIDE_DISTANCE;
    }

    /** The distance as read: units in the same location, light years otherwise. */
    public String distanceText() {
        return sameLocation ? formatUnits(distance) : formatLightYears(distance);
    }

    /**
     * Where the partner is, short: "beside you", "Corvus, 3.1k su NE", "Askonia, 12 ly NE",
     * "hyperspace, 4.2 ly SW", or "location unknown".
     */
    public String whereText() {
        if (!located) {
            return "location unknown";
        }
        if (beside()) {
            return "beside you";
        }
        String place = locationName.isEmpty() ? "somewhere" : locationName;
        return place + ", " + distanceText() + " " + compass(bearingDegrees);
    }

    /** What the partner is doing, short, or "" when nothing worth saying ("flying"). */
    public String activityText() {
        return switch (activity) {
            case IN_BATTLE -> (activityDetail.isEmpty() ? "in battle" : "fighting " + clip(activityDetail))
                    + (battleScore.isEmpty() ? "" : " (" + battleScore + ")");
            case IN_DIALOG -> activityDetail.isEmpty() ? "in a dialog" : "at " + clip(activityDetail);
            case SHOPPING -> activityDetail.isEmpty() ? "shopping" : "shopping at " + clip(activityDetail);
            case HIRING -> activityDetail.isEmpty() ? "hiring" : "hiring at " + clip(activityDetail);
            case MANAGING_COLONIES -> "managing colonies";
            case PAUSED -> "paused";
            case IN_MENU -> "in a menu";
            case NONE -> "";
        };
    }

    /** "14 ships", "1 ship", or "" when nothing is known. */
    public String fleetText() {
        if (!located || ships <= 0) {
            return "";
        }
        return ships + (ships == 1 ? " ship" : " ships");
    }

    /**
     * The partner row under the link HUD: {@code Partner Alice · Corvus, 3.1k su NE · fighting
     * Pirate Raiders (5/6 vs 3/8) · 14 ships}. Segments with nothing to say are left out.
     *
     * @param separator the HUD's separator, {@link CoopHudState#SEPARATOR_DOT} when the font has it
     */
    public String hudLine(String separator) {
        String sep = separator == null || separator.isEmpty() ? CoopHudState.SEPARATOR_PIPE : separator;
        StringBuilder line = new StringBuilder("Partner ").append(name);
        line.append(sep).append(whereText());
        String doing = activityText();
        if (!doing.isEmpty()) {
            line.append(sep).append(doing);
        } else if (!travel.isEmpty()) {
            // Fork #72: only while flying; a battle or a dialog says more than a burn does.
            line.append(sep).append(travel);
        }
        String fleet = fleetText();
        if (!fleet.isEmpty()) {
            line.append(sep).append(fleet);
        }
        return line.toString();
    }

    /**
     * The arrow's label: {@code Alice 3.1k su}, {@code Alice · Askonia 12 ly}, with
     * {@code · in battle} added while the partner fights. Empty when the partner is beside you,
     * since no arrow is drawn then.
     */
    public String arrowLabel(String separator) {
        if (beside()) {
            return "";
        }
        String sep = separator == null || separator.isEmpty() ? CoopHudState.SEPARATOR_PIPE : separator;
        StringBuilder label = new StringBuilder(name);
        if (located) {
            if (sameLocation) {
                label.append(' ').append(distanceText());
            } else {
                label.append(sep).append(locationName.isEmpty() ? "somewhere" : locationName)
                        .append(' ').append(distanceText());
            }
        }
        if (activity == Activity.IN_BATTLE) {
            label.append(sep).append("in battle");
        }
        return label.toString();
    }

    /** "Where:" line for the intel page, in full sentences. */
    public String whereSentence() {
        if (!located) {
            return "Not in sight right now. They may be jumping, or their fleet has not arrived on"
                    + " your side yet.";
        }
        if (beside()) {
            return "Beside you in " + placeName() + ".";
        }
        if (sameLocation) {
            return "In " + placeName() + " with you, " + formatUnits(distance) + " to the "
                    + compass(bearingDegrees) + ".";
        }
        return "In " + placeName() + ", " + formatLightYears(distance) + " to the "
                + compass(bearingDegrees) + " of you.";
    }

    /** "Doing:" line for the intel page. */
    public String activitySentence() {
        return switch (activity) {
            case IN_BATTLE -> "In a battle" + (activityDetail.isEmpty() ? "" : " with " + activityDetail)
                    + (battleScore.isEmpty() ? "" : ". Ships up, theirs vs the enemy's: " + battleScore)
                    + ".";
            case IN_DIALOG -> activityDetail.isEmpty() ? "In a dialog." : "At " + activityDetail + ".";
            case SHOPPING -> "Using the shop" + (activityDetail.isEmpty() ? "" : " at " + activityDetail)
                    + ": trade, ships, refit or storage.";
            case HIRING -> "Talking to someone for hire"
                    + (activityDetail.isEmpty() ? "" : " in " + activityDetail + "'s comm directory") + ".";
            case MANAGING_COLONIES -> "In colony management.";
            case PAUSED -> "Has the game paused.";
            case IN_MENU -> "Reading a screen (map, fleet, cargo or the like).";
            case NONE -> travelSentence();
        };
    }

    /** "Flying.", or with the travel words: "Following you, on sustained burn and running dark." */
    private String travelSentence() {
        if (travel.isEmpty()) {
            return "Flying.";
        }
        String[] parts = travel.split(", ");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].endsWith("burn") ? "on " + parts[i] : parts[i];
            if (i == 0) {
                out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            } else {
                out.append(i == parts.length - 1 ? " and " : ", ").append(part);
            }
        }
        return out.append('.').toString();
    }

    /** "Fleet:" line for the intel page, or "" when not located. */
    public String fleetSentence() {
        if (!located || ships <= 0) {
            return "";
        }
        return fleetText() + (fleetPoints > 0 ? ", " + fleetPoints + " fleet points" : "") + ".";
    }

    private String placeName() {
        if (locationName.isEmpty()) {
            return "an unnamed place";
        }
        return inHyperspace ? "hyperspace" : locationName;
    }

    static String clip(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() <= DETAIL_MAX ? trimmed : trimmed.substring(0, DETAIL_MAX - 2).trim() + "..";
    }

    // ---- activity from the pause holder ------------------------------------------------------------

    /**
     * Whether the shared pause holder, as the HUD words it for {@code localRole}
     * ({@link CoopHudState#displayHolder}), says the partner paused or is reading a screen.
     */
    public static Activity activityFromPauseHolder(CoopConnectionRole localRole, String displayHolder) {
        if (displayHolder == null || localRole == null) {
            return Activity.NONE;
        }
        String holder = displayHolder.trim();
        if (localRole == CoopConnectionRole.HOST) {
            if ("guest".equals(holder)) {
                return Activity.PAUSED;
            }
            if ("guest's screen".equals(holder)) {
                return Activity.IN_MENU;
            }
        } else if (localRole == CoopConnectionRole.GUEST && "host".equals(holder)) {
            return Activity.PAUSED;
        } else if (localRole == CoopConnectionRole.GUEST && "host's screen".equals(holder)) {
            return Activity.IN_MENU;
        }
        return Activity.NONE;
    }

    /** "5/6 vs 3/8" from alive and total counts, or "" when either side is empty. */
    public static String battleScore(int ownAlive, int ownTotal, int enemyAlive, int enemyTotal) {
        if (ownTotal <= 0 || enemyTotal <= 0) {
            return "";
        }
        return ownAlive + "/" + ownTotal + " vs " + enemyAlive + "/" + enemyTotal;
    }
}
