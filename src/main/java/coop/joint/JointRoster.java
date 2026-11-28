package coop.joint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One frame's view of every ship in a joint battle, in the terms joint command needs. Built by
 * {@code JointRosterReader} on the fighting machine; also the shape the tactical snapshot carries
 * to the partner. Pure and immutable.
 *
 * <p><b>Keys.</b> A key is stable for the whole battle and the same on both machines:
 * {@code p:<owner fleetMemberId>} for the partner's ships (the id in the owner's own fleet, not the
 * mirror's, see {@link JointHooks#setIdentity}), {@code f:<fleetMemberId>} for the fighter's,
 * {@code n:} for NPC allies and {@code e:} for enemies.
 */
public final class JointRoster {

    /** Hull size buckets, matching {@code ShipAPI.HullSize} order without the fighter/default noise. */
    public static final int FRIGATE = 1;
    public static final int DESTROYER = 2;
    public static final int CRUISER = 3;
    public static final int CAPITAL = 4;

    /**
     * @param allyManager  the ally task manager governs it ({@code DeployedFleetMemberAPI.isAlly()})
     * @param piloted      a human flies it (the player ship, or a Cooperative Combat pilot); orders do
     *                     not move it, so joint command skips it as a subject
     * @param assignment   current assignment type name, or empty for none (search and destroy)
     */
    public record Entry(String key, JointShipOwner owner, boolean allyManager, int hullSize,
                        boolean station, boolean alive, boolean retreating, boolean piloted,
                        float x, float y, float facing, float hullLevel, float cr, float flux,
                        String name, String assignment) {
        public Entry {
            key = key == null ? "" : key;
            owner = owner == null ? JointShipOwner.ENEMY : owner;
            name = name == null ? "" : name;
            assignment = assignment == null ? "" : assignment;
            hullLevel = clamp01(hullLevel);
            cr = clamp01(cr);
            flux = clamp01(flux);
        }

        /** Alive, not a station, not already leaving the field. */
        public boolean fieldable() {
            return alive && !station && !retreating;
        }

        public float distanceSquaredTo(float px, float py) {
            float dx = x - px;
            float dy = y - py;
            return dx * dx + dy * dy;
        }
    }

    private static final JointRoster EMPTY = new JointRoster(List.of());

    private final List<Entry> entries;
    private final Map<String, Entry> byKey;

    private JointRoster(List<Entry> entries) {
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
        Map<String, Entry> map = new LinkedHashMap<>();
        for (Entry entry : this.entries) {
            map.putIfAbsent(entry.key(), entry);
        }
        this.byKey = Collections.unmodifiableMap(map);
    }

    public static JointRoster of(List<Entry> entries) {
        return entries == null || entries.isEmpty() ? EMPTY : new JointRoster(entries);
    }

    public static JointRoster empty() {
        return EMPTY;
    }

    public List<Entry> entries() {
        return entries;
    }

    public Entry get(String key) {
        return key == null ? null : byKey.get(key);
    }

    public boolean hasPartnerShips() {
        for (Entry entry : entries) {
            if (entry.owner() == JointShipOwner.PARTNER_FLEET) {
                return true;
            }
        }
        return false;
    }

    /** Ships {@code seat} may order under {@code mode}: alive, not stations, not human-piloted. */
    public List<Entry> commandableBy(JointSeat seat, JointCommandMode mode) {
        List<Entry> out = new ArrayList<>();
        for (Entry entry : entries) {
            if (entry.alive() && !entry.station() && !entry.piloted()
                    && mode.canCommand(seat, entry.owner())) {
                out.add(entry);
            }
        }
        return out;
    }

    /**
     * The ships {@code seat}'s hotkeys order, alive, not stations, not human-piloted: the
     * "wingmen". The partner's are their own fleet (design J3). The fighter's are the partner's
     * fleet (design J2): the fighter's own ships are in vanilla's war room already, and the hotkeys
     * are the fallback for the ships it does not show.
     */
    public List<Entry> wingmenOf(JointSeat seat) {
        List<Entry> out = new ArrayList<>();
        JointShipOwner pool = seat == JointSeat.FIGHTER ? JointShipOwner.PARTNER_FLEET
                : seat == null ? null : seat.ownFleet();
        for (Entry entry : entries) {
            if (entry.owner() == pool && entry.alive() && !entry.station() && !entry.piloted()) {
                out.add(entry);
            }
        }
        return out;
    }

    static float clamp01(float value) {
        if (!Float.isFinite(value)) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, value));
    }
}
