package coop.joint;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Which definitions ({@link JointViewFrame}'s {@code G D E J Q} records) ride in the next frame. A
 * definition the partner has never had goes first, in the caller's order (nearest ship first);
 * after that each one is repeated every {@link #REFRESH_MILLIS}, oldest first, because a frame can
 * be superseded on a busy link and the partner may open the view at any time. Pure.
 */
public final class JointViewDefSchedule {

    public static final long REFRESH_MILLIS = 3_000L;

    private final Map<String, Long> sentAt = new HashMap<>();

    /**
     * @param present  keys of everything on the field now, in priority order
     * @param maxFresh how many never-sent keys to take
     * @param maxStale how many repeats to take
     * @return the keys to send now; the caller then calls {@link #sent}
     */
    public List<String> pick(List<String> present, long nowMillis, int maxFresh, int maxStale) {
        List<String> out = new ArrayList<>();
        if (present == null) {
            return out;
        }
        int fresh = 0;
        List<String> stale = new ArrayList<>();
        for (String key : present) {
            Long at = sentAt.get(key);
            if (at == null) {
                if (fresh < maxFresh) {
                    out.add(key);
                    fresh++;
                }
            } else if (nowMillis - at >= REFRESH_MILLIS || nowMillis < at) {
                stale.add(key);
            }
        }
        stale.sort((a, b) -> Long.compare(sentAt.get(a), sentAt.get(b)));
        for (int k = 0; k < stale.size() && k < maxStale; k++) {
            out.add(stale.get(k));
        }
        return out;
    }

    public void sent(String key, long nowMillis) {
        sentAt.put(key, nowMillis);
    }

    /** The partner's view has just opened: everything is new to it again. */
    public void reset() {
        sentAt.clear();
    }

    public boolean everSent(String key) {
        return sentAt.containsKey(key);
    }
}
