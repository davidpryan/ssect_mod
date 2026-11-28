package coop.joint;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * What the battle view's HUD says and where its maps sit, without any drawing, so it is unit-tested.
 * {@link JointBattleViewPanel} draws it: the corner minimap and the M battle map
 * ({@link MapFit}), the weapon groups panel ({@link #weaponRows}), the ship readout
 * ({@link #shipLines}) and the target line ({@link #targetLine}).
 */
final class JointBattleHud {

    /** Minimap side, in UI units, before it is fitted to the battle's shape. */
    static final float MINIMAP_MIN = 150f;
    static final float MINIMAP_MAX = 250f;

    private JointBattleHud() {
    }

    // ---- maps ------------------------------------------------------------------------------------

    /**
     * A stretch of the battle (centred on {@code centreX, centreY}, {@code mapWidth} by
     * {@code mapHeight} world units) fitted into a box with its shape kept. {@code x, y, w, h} is
     * that stretch's own rectangle inside the box.
     */
    record MapFit(float x, float y, float w, float h, float mapWidth, float mapHeight, float centreX, float centreY) {

        /** The whole battle map, which is centred on 0,0. */
        static MapFit fit(float boxX, float boxY, float boxW, float boxH, float mapWidth, float mapHeight) {
            return fit(boxX, boxY, boxW, boxH, new Area(0f, 0f, mapWidth, mapHeight));
        }

        /** One {@link Area} of the battle. */
        static MapFit fit(float boxX, float boxY, float boxW, float boxH, Area area) {
            float mw = area.w() > 1f && Float.isFinite(area.w()) ? area.w() : 10_000f;
            float mh = area.h() > 1f && Float.isFinite(area.h()) ? area.h() : 10_000f;
            float scale = Math.min(Math.max(1f, boxW) / mw, Math.max(1f, boxH) / mh);
            float w = mw * scale;
            float h = mh * scale;
            float cx = Float.isFinite(area.cx()) ? area.cx() : 0f;
            float cy = Float.isFinite(area.cy()) ? area.cy() : 0f;
            return new MapFit(boxX + (boxW - w) / 2f, boxY + (boxH - h) / 2f, w, h, mw, mh, cx, cy);
        }

        /** UI units per world unit. */
        float scale() {
            return w / mapWidth;
        }

        float[] toMap(float worldX, float worldY) {
            return new float[]{x + w / 2f + (worldX - centreX) * scale(), y + h / 2f + (worldY - centreY) * scale()};
        }

        float[] toWorld(float mapX, float mapY) {
            return new float[]{centreX + (mapX - x - w / 2f) / scale(), centreY + (mapY - y - h / 2f) / scale()};
        }

        boolean contains(float mapX, float mapY) {
            return mapX >= x && mapY >= y && mapX <= x + w && mapY <= y + h;
        }

        /** A point kept inside the map's rectangle, for ships just past the edge. */
        float[] clamp(float[] p) {
            return new float[]{Math.max(x, Math.min(x + w, p[0])), Math.max(y, Math.min(y + h, p[1]))};
        }

        /** Whether a world point is on this stretch of the map. */
        boolean shows(float worldX, float worldY) {
            float[] p = toMap(worldX, worldY);
            return contains(p[0], p[1]);
        }
    }

    /** A world rectangle by its centre and size. */
    record Area(float cx, float cy, float w, float h) {

        /** This area moved {@code k} (0 to 1) of the way to {@code target}. */
        Area toward(Area target, float k) {
            if (target == null) {
                return this;
            }
            float t = Math.max(0f, Math.min(1f, k));
            return new Area(cx + (target.cx - cx) * t, cy + (target.cy - cy) * t, w + (target.w - w) * t,
                    h + (target.h - h) * t);
        }
    }

    /** The corner minimap's least span and padding, in world units: about two screens of the battle. */
    static final float MINIMAP_SPAN = 4_000f;
    static final float MINIMAP_PAD = 800f;
    /** The M battle map's least span and padding, in world units. */
    static final float BATTLE_MAP_SPAN = 6_000f;
    static final float BATTLE_MAP_PAD = 1_500f;

    /**
     * The stretch of the battle worth showing on a map: every point given (the ships in the fight
     * and the corners of the camera's view), padded, at least {@code minSpan} each way, shaped like
     * the box it is drawn in ({@code aspect} = width / height), and kept on the battle map. With no
     * points, or a fight that spreads over the whole map, it is the whole map. A battle map is far
     * bigger than the fighting (ships start near one edge), so fitting the whole map put every ship
     * in one dot.
     */
    static Area activeArea(float[] xs, float[] ys, int count, float pad, float minSpan, float aspect, float mapWidth,
                           float mapHeight) {
        float mw = mapWidth > 1f && Float.isFinite(mapWidth) ? mapWidth : 10_000f;
        float mh = mapHeight > 1f && Float.isFinite(mapHeight) ? mapHeight : 10_000f;
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < count && i < xs.length && i < ys.length; i++) {
            if (!Float.isFinite(xs[i]) || !Float.isFinite(ys[i])) {
                continue;
            }
            minX = Math.min(minX, xs[i]);
            maxX = Math.max(maxX, xs[i]);
            minY = Math.min(minY, ys[i]);
            maxY = Math.max(maxY, ys[i]);
        }
        if (!(minX <= maxX)) {
            return new Area(0f, 0f, mw, mh);
        }
        float w = Math.max(minSpan, maxX - minX + 2f * Math.max(0f, pad));
        float h = Math.max(minSpan, maxY - minY + 2f * Math.max(0f, pad));
        float a = aspect > 0.05f && Float.isFinite(aspect) ? aspect : 1f;
        if (w / h < a) {
            w = h * a;
        } else {
            h = w / a;
        }
        w = Math.min(w, mw);
        h = Math.min(h, mh);
        float cx = clampCentre((minX + maxX) / 2f, w, mw);
        float cy = clampCentre((minY + maxY) / 2f, h, mh);
        return new Area(cx, cy, w, h);
    }

    /** A centre moved so a span {@code span} wide stays on a map {@code map} wide around 0. */
    private static float clampCentre(float centre, float span, float map) {
        float room = Math.max(0f, (map - span) / 2f);
        return Math.max(-room, Math.min(room, centre));
    }

    /** The corner minimap's box: a square in the view's top-right corner, sized by the view. */
    static float[] minimapBox(float viewX, float viewY, float viewW, float viewH) {
        float side = Math.max(MINIMAP_MIN, Math.min(MINIMAP_MAX, Math.min(viewW, viewH) * 0.24f));
        return new float[]{viewX + viewW - side - 12f, viewY + viewH - side - 12f, side, side};
    }

    /**
     * The M battle map's box: the view right of the ship panel ({@code leftReserve} wide) and under
     * the top lines ({@code topY}), so the bars and the status stay in sight while it is open.
     */
    static float[] battleMapBox(float viewX, float viewY, float viewW, float topY, float leftReserve) {
        float left = viewX + Math.max(0f, leftReserve);
        float bottom = viewY + 12f;
        return new float[]{left, bottom, Math.max(100f, viewX + viewW - 12f - left), Math.max(100f, topY - bottom)};
    }

    /** A ship's marker size on a map, in UI units, by hull size (0 default, 1 fighter ... 5 capital). */
    static float markerSize(int hullSize, boolean station, boolean big) {
        float base = switch (hullSize) {
            case 1 -> 1.5f;
            case 2 -> 3f;
            case 3 -> 4f;
            case 4 -> 5.5f;
            case 5 -> 7f;
            default -> 3f;
        };
        if (station) {
            base = Math.max(base, 8f);
        }
        return big ? base * 1.6f : base;
    }

    // ---- weapons ---------------------------------------------------------------------------------

    /** The weapons panel's word for a missile launcher that has no ammo count. */
    static final String NO_AMMO_LIMIT = "no ammo limit";

    /** One line of the weapon groups panel. */
    record WeaponRow(boolean header, boolean selected, String text, char type, float cooldown, boolean disabled,
                     boolean firing) {
    }

    /**
     * The weapon groups panel, top to bottom: a header per group ({@code 1  Autofire}) and one row
     * per weapon, the same weapons merged into one row ({@code 2x Heavy Mauler 37/40}). Empty when
     * the fighting machine sends no {@code L} records; the panel then keeps its one-line group.
     *
     * @param onlySelected list the weapons of the selected group only, the other groups as headers
     */
    static List<WeaponRow> weaponRows(JointViewFrame.Pilot p, Function<String, String> names, boolean onlySelected) {
        List<WeaponRow> rows = new ArrayList<>();
        if (p == null || p.arms().isEmpty()) {
            return rows;
        }
        for (int g = 0; g < p.groups().size(); g++) {
            boolean selected = g == p.group();
            JointViewFrame.Group group = p.groups().get(g);
            List<JointViewFrame.Arm> arms = new ArrayList<>();
            for (JointViewFrame.Arm a : p.arms()) {
                if (a.group() == g) {
                    arms.add(a);
                }
            }
            boolean folded = onlySelected && !selected;
            rows.add(new WeaponRow(true, selected, "Group " + (g + 1) + (group.autofire() ? "   autofire" : "")
                    + (selected ? "   (selected)" : "") + (folded ? "   " + arms.size() + " weapons" : ""), 'o', 0f,
                    false, false));
            if (folded) {
                continue;
            }
            while (!arms.isEmpty()) {
                JointViewFrame.Arm first = arms.remove(0);
                List<JointViewFrame.Arm> same = new ArrayList<>();
                same.add(first);
                for (int k = arms.size() - 1; k >= 0; k--) {
                    if (arms.get(k).weaponId().equals(first.weaponId())) {
                        same.add(arms.remove(k));
                    }
                }
                rows.add(armRow(same, selected, names));
            }
        }
        return rows;
    }

    private static WeaponRow armRow(List<JointViewFrame.Arm> same, boolean selected, Function<String, String> names) {
        JointViewFrame.Arm first = same.get(0);
        int ammo = 0;
        int maxAmmo = 0;
        int disabled = 0;
        int cooldown = 0;
        boolean firing = false;
        for (JointViewFrame.Arm a : same) {
            ammo += a.ammo();
            maxAmmo += a.maxAmmo();
            if (a.has('d')) {
                disabled++;
            } else {
                cooldown = Math.max(cooldown, a.cooldown());
            }
            firing |= a.has('f');
        }
        String name = names == null ? first.weaponId() : names.apply(first.weaponId());
        StringBuilder text = new StringBuilder();
        if (same.size() > 1) {
            text.append(same.size()).append("x ");
        }
        text.append(name == null || name.isBlank() ? first.weaponId() : name);
        if (maxAmmo > 0) {
            text.append("   ").append(ammo).append('/').append(maxAmmo);
        } else if (first.type() == 'm') {
            // A missile the game counts no ammo for (the Salamander MRM): say so, or it reads as empty.
            text.append("   ").append(NO_AMMO_LIMIT);
        }
        if (disabled > 0) {
            text.append(disabled == same.size() ? "   DISABLED" : "   " + disabled + " disabled");
        }
        return new WeaponRow(false, selected, text.toString(), first.type(), cooldown / 100f,
                disabled == same.size(), firing);
    }

    /** How far a range arc's two sides run from the mount before they fade out, in world units. */
    static final float ARC_SIDE_MAX = 500f;

    /**
     * How far a range arc's sides are drawn: under half the reach, and never more than
     * {@link #ARC_SIDE_MAX}, so the sides show the arc's direction without crossing the screen.
     */
    static float arcSideLength(int range) {
        return Math.max(0f, Math.min(ARC_SIDE_MAX, range * 0.4f));
    }

    /** The longest reach of the selected group's working weapons, in world units; 0 with none. */
    static int groupReach(JointViewFrame.Pilot p) {
        int best = 0;
        if (p == null) {
            return 0;
        }
        for (JointViewFrame.Arm a : p.arms()) {
            if (a.group() == p.group() && !a.has('d')) {
                best = Math.max(best, a.range());
            }
        }
        return best;
    }

    // ---- ship and target -------------------------------------------------------------------------

    /** The ship readout under the hull and flux bars, top to bottom. */
    static List<String> shipLines(JointViewFrame.Pilot p, JointViewFrame.Ship st) {
        List<String> lines = new ArrayList<>();
        if (p == null || st == null) {
            return lines;
        }
        JointViewFrame.Status k = p.status();
        String sys = p.system().isEmpty() ? "no system" : p.system() + ": " + switch (p.state()) {
            case 'a' -> "active";
            case 'c' -> String.format(Locale.ROOT, "%.1f s", p.cooldownTenths() / 10f);
            case 'o' -> "no charges";
            case 'r' -> "ready";
            default -> "";
        } + (p.maxAmmo() > 0 ? "  (" + p.ammo() + "/" + p.maxAmmo() + ")" : "");
        if (k == null) {
            lines.add("CR " + p.cr() + "%   " + p.speed() + " su/s   " + sys);
            return lines;
        }
        StringBuilder defence = new StringBuilder();
        switch (k.shield()) {
            case 'f' -> defence.append("Front shield ").append(k.shieldOn() ? "UP" : "down");
            case 'o' -> defence.append("Omni shield ").append(k.shieldOn() ? "UP" : "down");
            case 'p' -> defence.append(k.defense().isBlank() ? "Phase cloak" : k.defense()).append(' ')
                    .append(k.shieldOn() ? "ON" : "off");
            default -> defence.append("No shield");
        }
        if (st.has('o')) {
            defence.append("   OVERLOADED ").append(tenths(k.overloadTenths()));
        } else if (st.has('v')) {
            defence.append("   VENTING ").append(tenths(k.ventTenths()));
        }
        lines.add(defence.toString());
        lines.add(sys);
        String speed = p.speed() + " / " + k.maxSpeed() + " su/s" + (k.boost() ? "   ZERO-FLUX BOOST" : "");
        lines.add(speed);
        String cr = "CR " + p.cr() + "%";
        if (k.peakSeconds() < 0) {
            cr += "   no CR loss";
        } else if (k.peakSeconds() == 0) {
            cr += "   past peak: CR falling";
        } else {
            cr += "   peak " + clock(k.peakSeconds()) + " left";
        }
        lines.add(cr);
        return lines;
    }

    /** One line per fighter wing, and the engage or regroup order; empty for a ship without bays. */
    static List<String> wingLines(JointViewFrame.Pilot p, String pullBackKey) {
        List<String> lines = new ArrayList<>();
        if (p == null || p.wings().isEmpty()) {
            return lines;
        }
        boolean regroup = p.status() != null && p.status().pullBack();
        lines.add("Fighters: " + (regroup ? "REGROUP" : "engage") + "   (" + pullBackKey + " switches)");
        for (JointViewFrame.Wing w : p.wings()) {
            lines.add("  " + (w.name().isEmpty() ? "wing" : w.name()) + "  " + w.alive() + "/" + w.size()
                    + (w.returning() > 0 ? "   " + w.returning() + " rearming" : ""));
        }
        return lines;
    }

    /**
     * The target's distance and whether the selected group reaches it: centre to centre less the
     * target's radius, the way the game measures range to a ship's edge.
     */
    static String targetLine(JointViewFrame.Pilot p, JointViewFrame.Ship me, JointViewFrame.Ship target,
                             float targetRadius) {
        if (p == null || me == null || target == null) {
            return "";
        }
        float dx = target.x() - me.x();
        float dy = target.y() - me.y();
        int distance = Math.max(0, Math.round((float) Math.sqrt(dx * dx + dy * dy) - Math.max(0f, targetRadius)));
        int reach = groupReach(p);
        if (reach <= 0) {
            return "Distance " + distance;
        }
        return "Distance " + distance + "   group " + (p.group() + 1) + " reaches " + reach
                + (distance <= reach ? ": IN RANGE" : ": out of range");
    }

    static String tenths(int tenths) {
        return String.format(Locale.ROOT, "%.1f s", Math.max(0, tenths) / 10f);
    }

    /** Seconds as m:ss. */
    static String clock(int seconds) {
        int s = Math.max(0, seconds);
        return (s / 60) + ":" + String.format(Locale.ROOT, "%02d", s % 60);
    }

    /** Whole numbers with thousands separators, as the game prints hull and flux. */
    static String num(int v) {
        return String.format(Locale.ROOT, "%,d", v);
    }
}
