package coop.convo;

import com.fs.starfarer.api.campaign.listeners.CampaignInputListener;
import com.fs.starfarer.api.input.InputEventAPI;
import coop.config.CoopOptionsRegistry;
import coop.config.CoopOptionsStore;
import coop.util.CoopLog;

import java.util.List;
import java.util.Locale;
import java.util.function.LongSupplier;
import java.util.function.ToIntFunction;

/**
 * Archon track, Listen in: the key ({@code coop.listenKey}, {@code L} by default) that opens the
 * read-only copy of the partner's conversation, or closes it.
 *
 * <p>The listener takes the key only while it means something: a partner conversation is going (or
 * this player is listening) and this player is on the campaign map with nothing of its own open.
 * Any other press goes on to the game untouched, so a vanilla or mod binding on the same key still
 * works the rest of the time. Down edge only, repeats ignored.
 */
public final class CoopConvoKey implements CampaignInputListener {

    public static final String DEFAULT_NAME = "L";
    /** LWJGL's {@code Keyboard.KEY_NONE}. */
    public static final int KEY_NONE = 0;

    private static final int INPUT_PRIORITY = Integer.MAX_VALUE;

    private final String name;
    private final int code;
    private final LongSupplier clock;

    CoopConvoKey(String name, int code, LongSupplier clock) {
        this.name = name;
        this.code = code;
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    /** The key as configured: the option stack against the real LWJGL keyboard. */
    public static CoopConvoKey resolve() {
        String configured;
        try {
            configured = CoopOptionsStore.system().string(CoopOptionsRegistry.LISTEN_KEY);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopConvoKey.class, "Could not read " + CoopOptionsRegistry.LISTEN_KEY
                    + "; using " + DEFAULT_NAME, ex);
            configured = DEFAULT_NAME;
        }
        return resolve(configured, CoopConvoKey::lwjglKeyIndex);
    }

    /**
     * {@code configured} as an LWJGL key name (upper case), or {@link #DEFAULT_NAME} when blank or
     * unknown, which is warned about.
     */
    static CoopConvoKey resolve(String configured, ToIntFunction<String> lookup) {
        String wanted = configured == null ? "" : configured.trim().toUpperCase(Locale.ROOT);
        if (wanted.isEmpty()) {
            wanted = DEFAULT_NAME;
        }
        int found = safeLookup(lookup, wanted);
        if (found != KEY_NONE) {
            return new CoopConvoKey(wanted, found, null);
        }
        CoopLog.warn(CoopConvoKey.class, "Coop listen-in key " + CoopOptionsRegistry.LISTEN_KEY + "=\""
                + configured + "\" is not an LWJGL key name; using " + DEFAULT_NAME
                + ". Valid names are the org.lwjgl.input.Keyboard KEY_* constants without KEY_ (L, F9, HOME, ...).");
        return new CoopConvoKey(DEFAULT_NAME, safeLookup(lookup, DEFAULT_NAME), null);
    }

    public String name() {
        return name;
    }

    public int code() {
        return code;
    }

    @Override
    public int getListenerInputPriority() {
        return INPUT_PRIORITY;
    }

    @Override
    public void processCampaignInputPreCore(List<InputEventAPI> events) {
        if (events == null || code == KEY_NONE) {
            return;
        }
        CoopConvo convo = CoopConvo.current();
        if (convo == null) {
            return;
        }
        for (InputEventAPI event : events) {
            if (event == null || event.isConsumed() || !isDownEdge(event)) {
                continue;
            }
            try {
                if (!convo.keyWanted() || !CoopConvoLive.isLocalFree()) {
                    continue;
                }
                event.consume();
                String why = convo.pressListen(clock.getAsLong());
                if (why != null) {
                    coop.ui.CoopHudNotice.show(why);
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopConvoKey.class, "Coop listen-in key failed", ex);
            }
        }
    }

    @Override
    public void processCampaignInputPreFleetControl(List<InputEventAPI> events) {
    }

    @Override
    public void processCampaignInputPostCore(List<InputEventAPI> events) {
    }

    private boolean isDownEdge(InputEventAPI event) {
        try {
            return event.isKeyDownEvent() && !event.isRepeat() && event.getEventValue() == code;
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    private static int lwjglKeyIndex(String keyName) {
        try {
            return org.lwjgl.input.Keyboard.getKeyIndex(keyName);
        } catch (RuntimeException | LinkageError ex) {
            return KEY_NONE;
        }
    }

    private static int safeLookup(ToIntFunction<String> lookup, String keyName) {
        if (lookup == null) {
            return KEY_NONE;
        }
        try {
            return lookup.applyAsInt(keyName);
        } catch (RuntimeException | LinkageError ex) {
            return KEY_NONE;
        }
    }
}
