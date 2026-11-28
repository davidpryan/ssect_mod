package coop.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The options a coop dialog put on screen, by their visible text, so the agent bridge's {@code press}
 * verb can pick one the way a player clicks it (archon-coop/test-bot). The engine's option panel has
 * no public way to list what it shows, and the coop dialogs key their options by private object
 * identities, so each dialog records here what it adds and clears it with the panel.
 *
 * <p>Pure bookkeeping: nothing here touches the engine, and a dialog that never records anything
 * simply offers the bridge nothing to press.
 */
public final class CoopBridgeOptions {

    /** One option as shown: its text, the data the dialog's {@code optionSelected} expects, enabled. */
    public static final class Entry {
        private final String text;
        private final Object data;
        private boolean enabled = true;

        Entry(String text, Object data) {
            this.text = text == null ? "" : text;
            this.data = data;
        }

        public String text() {
            return text;
        }

        public Object data() {
            return data;
        }

        public boolean enabled() {
            return enabled;
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    /** Call alongside {@code clearOptions()}. */
    public void clear() {
        entries.clear();
    }

    /** Call alongside {@code addOption(text, data)}. */
    public void add(String text, Object data) {
        entries.add(new Entry(text, data));
    }

    /** Call alongside {@code setEnabled(data, false)}. */
    public void disable(Object data) {
        for (Entry entry : entries) {
            if (entry.data == data) {
                entry.enabled = false;
            }
        }
    }

    /** What is on screen, in order; a disabled option reads {@code "(disabled) <text>"}. */
    public List<String> texts() {
        List<String> out = new ArrayList<>(entries.size());
        for (Entry entry : entries) {
            out.add(entry.enabled ? entry.text : "(disabled) " + entry.text);
        }
        return out;
    }

    /**
     * The enabled option a test runner means by {@code wanted}: the exact text (ignoring case) first,
     * then the one option that starts with it, then the one that contains it. {@code "#1"} is the
     * first enabled option, {@code "#2"} the second. {@code null} when nothing matches or more than one
     * option matches equally, because pressing the wrong button is worse than pressing none.
     */
    public Entry find(String wanted) {
        if (wanted == null || wanted.trim().isEmpty()) {
            return null;
        }
        String w = wanted.trim();
        if (w.startsWith("#")) {
            int index;
            try {
                index = Integer.parseInt(w.substring(1).trim());
            } catch (NumberFormatException ex) {
                return null;
            }
            int seen = 0;
            for (Entry entry : entries) {
                if (entry.enabled && ++seen == index) {
                    return entry;
                }
            }
            return null;
        }
        String lower = w.toLowerCase(Locale.ROOT);
        for (Entry entry : entries) {
            if (entry.enabled && entry.text.equalsIgnoreCase(w)) {
                return entry;
            }
        }
        Entry match = unique(lower, true);
        return match != null ? match : unique(lower, false);
    }

    private Entry unique(String lower, boolean prefix) {
        Entry found = null;
        for (Entry entry : entries) {
            if (!entry.enabled) {
                continue;
            }
            String text = entry.text.toLowerCase(Locale.ROOT);
            if (prefix ? text.startsWith(lower) : text.contains(lower)) {
                if (found != null) {
                    return null;
                }
                found = entry;
            }
        }
        return found;
    }
}
