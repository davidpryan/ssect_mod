package data.scripts.coopcombat.util;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import org.lwjgl.util.vector.Vector2f;

import java.util.Collection;
import java.util.Map;

/**
 * starsector-coop pairing: a player flying from another computer. starsector-coop receives the
 * partner's keys and mouse over its own network link and writes them into engine custom data each
 * frame; this reads them, so that player's actions count as held exactly as if their keys were down
 * on this keyboard, and their mouse gives an aim point.
 *
 * <pre>
 * engine.getCustomData()["coop.remotePilot.p" + playerId] = Map {
 *   "actions"  : Collection&lt;String&gt;  action names held now (TURN_LEFT, FIRE, ...)
 *   "aim"      : float[2]           world point to aim at, absent when not aiming
 *   "atMillis" : Number             wall clock when starsector-coop received it
 * }
 * </pre>
 *
 * Anything older than {@link #STALE_MILLIS}, or of the wrong shape, counts as nothing held. Only
 * plain JDK types cross between the two mods. Which ship each player flies goes back to
 * starsector-coop as {@code coop.pilotedShip.p<N>} ({@link PartnerShips#PILOTED_SHIP_PREFIX}), so it can
 * centre the partner's view on it.
 */
public final class RemotePilot {

    public static final String KEY_PREFIX = "coop.remotePilot.p";
    /**
     * A little longer than starsector-coop's own 600 ms, so the two limits never fight. Long enough to
     * ride out a TCP retransmit on an internet link without letting go of held keys.
     */
    public static final long STALE_MILLIS = 700L;

    private RemotePilot() {
    }

    /** The live entry for a player, or null if there is none or it is stale or malformed. */
    static Map<?, ?> entry(Map<String, Object> customData, int playerId, long nowMillis) {
        if (customData == null) {
            return null;
        }
        Object value = customData.get(KEY_PREFIX + playerId);
        if (!(value instanceof Map)) {
            return null;
        }
        Map<?, ?> entry = (Map<?, ?>) value;
        Object at = entry.get("atMillis");
        if (!(at instanceof Number)) {
            return null;
        }
        long age = nowMillis - ((Number) at).longValue();
        if (age > STALE_MILLIS || age < -STALE_MILLIS) {
            return null;
        }
        return entry;
    }

    public static boolean held(Map<String, Object> customData, int playerId, String action, long nowMillis) {
        if (action == null) {
            return false;
        }
        Map<?, ?> entry = entry(customData, playerId, nowMillis);
        if (entry == null) {
            return false;
        }
        Object actions = entry.get("actions");
        return actions instanceof Collection && ((Collection<?>) actions).contains(action);
    }

    /** The world point the remote player aims at, or null. A new vector each call. */
    public static Vector2f aim(Map<String, Object> customData, int playerId, long nowMillis) {
        Map<?, ?> entry = entry(customData, playerId, nowMillis);
        if (entry == null) {
            return null;
        }
        Object aim = entry.get("aim");
        if (!(aim instanceof float[]) || ((float[]) aim).length < 2) {
            return null;
        }
        float[] xy = (float[]) aim;
        if (!Float.isFinite(xy[0]) || !Float.isFinite(xy[1])) {
            return null;
        }
        return new Vector2f(xy[0], xy[1]);
    }

    /** True while a remote player is sending input for this seat. */
    public static boolean active(Map<String, Object> customData, int playerId, long nowMillis) {
        return entry(customData, playerId, nowMillis) != null;
    }

    // ---- against the live engine -----------------------------------------------------------------

    private static Map<String, Object> liveData() {
        try {
            CombatEngineAPI engine = Global.getCombatEngine();
            return engine == null ? null : engine.getCustomData();
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean heldNow(int playerId, String action) {
        if (playerId <= 1) {
            return false;
        }
        return held(liveData(), playerId, action, System.currentTimeMillis());
    }

    public static Vector2f aimNow(int playerId) {
        if (playerId <= 1) {
            return null;
        }
        return aim(liveData(), playerId, System.currentTimeMillis());
    }
}
