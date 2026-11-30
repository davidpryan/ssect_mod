package coop.combat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Archon track: the owner's one feed line for the experience their officers earned in the partner's
 * battle ({@link CoopPartnerOfficerXp}). The partner's machine sends one grant per officer; this
 * gathers the ones that land together and words them as one line once no more have come for
 * {@link #QUIET_MILLIS}, so a fleet of ten officers is one line, not ten.
 *
 * <p>Pure: the replicator adds each applied grant and asks for the line every frame.
 */
public final class CoopOfficerXpNotice {

    /** How long after the last grant the line goes out. */
    public static final long QUIET_MILLIS = 1_500L;
    /** Officers named in the line before "and N more". */
    static final int NAMED = 3;

    private final Map<String, Long> gained = new LinkedHashMap<>();
    private long lastAtMillis;

    /** One applied grant: {@code officer} on {@code ship} gained {@code xp}. */
    public void add(String officer, String ship, long xp, long nowMillis) {
        if (xp <= 0L) {
            return;
        }
        String name = officer == null || officer.isBlank() ? "an officer" : officer.trim();
        String key = ship == null || ship.isBlank() ? name : name + " (" + ship.trim() + ")";
        gained.merge(key, xp, Long::sum);
        lastAtMillis = nowMillis;
    }

    /** True when there is a line to post now: grants landed and none came for {@link #QUIET_MILLIS}. */
    public boolean ready(long nowMillis) {
        return !gained.isEmpty() && (nowMillis - lastAtMillis >= QUIET_MILLIS || nowMillis < lastAtMillis);
    }

    /** The line to post now, or "" while grants may still be coming or there are none. */
    public String take(String partnerName, long nowMillis) {
        if (!ready(nowMillis)) {
            return "";
        }
        String line = line(gained, partnerName);
        gained.clear();
        return line;
    }

    /** "Coop: Jane Doe (ISS Kite) gained 1,200 XP fighting alongside Sam." and the many-officer form. */
    static String line(Map<String, Long> gained, String partnerName) {
        String partner = partnerName == null || partnerName.isBlank() ? "your partner" : partnerName.trim();
        if (gained.size() == 1) {
            Map.Entry<String, Long> only = gained.entrySet().iterator().next();
            return "Coop: " + only.getKey() + " gained " + xp(only.getValue()) + " XP fighting alongside " + partner + ".";
        }
        List<String> parts = new ArrayList<>();
        long total = 0L;
        int i = 0;
        for (Map.Entry<String, Long> e : gained.entrySet()) {
            total += e.getValue();
            if (i++ < NAMED) {
                parts.add(e.getKey() + " " + xp(e.getValue()));
            }
        }
        String named = String.join(", ", parts);
        int more = gained.size() - NAMED;
        if (more > 0) {
            named += " and " + more + " more";
        }
        return "Coop: " + gained.size() + " of your officers gained " + xp(total) + " XP fighting alongside "
                + partner + " (" + named + ").";
    }

    private static String xp(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }
}
