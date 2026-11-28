package coop.interaction;

/**
 * Archon track: two players docked at one station ({@code coop.shareStations}), one at the shop at a
 * time. Pure naming rules shared by the gate, the pump and the teleport.
 *
 * <p>A station dock is a {@linkplain CoopInteractionClaim#shared() shared} claim on the station's
 * entity key, so the second player's dock is accepted beside the first. The shop counter is a second
 * entity, {@code coop:shop:<station key>}, claimed exclusively while a player has the trade, ship,
 * refit or storage screen open from that station's dialog. The station claim and the shop claim are
 * never held together by one player: opening the shop moves the player's claim from the station to
 * its counter, and leaving the shop moves it back.
 */
public final class CoopSharedStation {

    /** Prefix of a station's shop-counter claim id. */
    public static final String SHOP_PREFIX = "coop:shop:";

    private CoopSharedStation() {
    }

    /** The shop-counter claim id for a station key. */
    public static String shopIdFor(String stationKey) {
        return SHOP_PREFIX + stationKey;
    }

    /** Whether a claim id is a station's shop counter. */
    public static boolean isShopId(String entityId) {
        return entityId != null && entityId.startsWith(SHOP_PREFIX) && entityId.length() > SHOP_PREFIX.length();
    }

    /** The station key of a shop-counter id; null for any other id. */
    public static String stationOfShop(String entityId) {
        return isShopId(entityId) ? entityId.substring(SHOP_PREFIX.length()) : null;
    }

    /**
     * The station a claim puts its holder at, when that station may be shared: the station of a
     * shop-counter claim, or the entity of a shared dock. Null for every other claim.
     */
    public static String stationOf(CoopInteractionClaim claim) {
        if (claim == null) {
            return null;
        }
        String shop = stationOfShop(claim.entityId());
        if (shop != null) {
            return shop;
        }
        return claim.shared() ? claim.entityId() : null;
    }

    /**
     * Whether a core tab, by its {@code CoreUITabId} name, is the station's shop when it is opened
     * from a station dialog: the cargo screen (trade and storage), the fleet screen (the ship market)
     * and the refit screen (the weapon market). Character, intel, map and colony screens are not.
     */
    public static boolean isShopTab(String coreTabName) {
        return "CARGO".equals(coreTabName) || "FLEET".equals(coreTabName) || "REFIT".equals(coreTabName);
    }
}
