package coop.joint;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.graphics.SpriteAPI;
import coop.util.CoopLog;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/**
 * Partner side: the game's own sprites for the battle view, by file name, loaded once. A texture
 * the game has not drawn yet loads the first time it is bound. Anything that will not load is
 * remembered as missing and drawn as an outline instead.
 *
 * <p>The API names a weapon's base and under sprites but not its barrels, so the barrel is read
 * from the weapon's own file, {@code data/weapons/<id>.wpn} ({@code turretGunSprite},
 * {@code hardpointGunSprite}, and {@code RENDER_BARREL_BELOW} in {@code renderHints}). A weapon
 * whose file lives elsewhere is drawn without its barrel.
 */
final class JointViewSprites {

    /**
     * A weapon's barrel sprites from its file; empty strings when it has none. {@code file} is
     * whether the file was found at all, for the content check.
     */
    record Barrel(String turret, String hardpoint, boolean below, boolean file) {
        static final Barrel NONE = new Barrel("", "", false, false);
    }

    private final Map<String, SpriteAPI> sprites = new HashMap<>();
    private final Map<String, Barrel> barrels = new HashMap<>();
    private int failures;

    /** The sprite for a file name, or null when there is none. Callers set size, angle and colour. */
    SpriteAPI get(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        if (sprites.containsKey(name)) {
            return sprites.get(name);
        }
        SpriteAPI sprite = null;
        try {
            sprite = Global.getSettings().getSprite(name);
            if (sprite != null && (sprite.getWidth() <= 0f || sprite.getHeight() <= 0f)) {
                Global.getSettings().loadTexture(name);
                sprite = Global.getSettings().getSprite(name);
            }
        } catch (Throwable ex) {
            sprite = null;
            if (failures++ < 5) {
                CoopLog.warn(JointViewSprites.class, "Coop battle view could not load sprite " + name, ex);
            }
        }
        sprites.put(name, sprite);
        return sprite;
    }

    Barrel barrel(String weaponId) {
        if (weaponId == null || weaponId.isEmpty()) {
            return Barrel.NONE;
        }
        Barrel known = barrels.get(weaponId);
        if (known != null) {
            return known;
        }
        Barrel found = Barrel.NONE;
        try {
            JSONObject json = Global.getSettings().loadJSON("data/weapons/" + weaponId + ".wpn");
            boolean below = false;
            JSONArray hints = json.optJSONArray("renderHints");
            if (hints != null) {
                for (int i = 0; i < hints.length(); i++) {
                    if ("RENDER_BARREL_BELOW".equals(hints.optString(i))) {
                        below = true;
                    }
                }
            }
            found = new Barrel(json.optString("turretGunSprite", ""), json.optString("hardpointGunSprite", ""), below,
                    true);
        } catch (Throwable ex) {
            found = Barrel.NONE; // not at the usual path: no barrel
        }
        barrels.put(weaponId, found);
        return found;
    }
}
