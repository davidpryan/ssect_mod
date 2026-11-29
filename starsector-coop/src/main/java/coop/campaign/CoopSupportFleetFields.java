package coop.campaign;

import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.impl.campaign.fleets.RouteManager;
import com.fs.starfarer.api.impl.campaign.intel.misc.SupportFleetIntel;
import coop.util.CoopLog;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;

/**
 * Reads the protected fields of a vanilla {@link SupportFleetIntel} that it has no getter for: its
 * route, its destination system and its operational days. The script classloader refuses
 * {@code java.lang.reflect}, so this goes through {@link MethodHandles}, resolved once. A field the
 * running game does not have reads as {@code null} (or the fallback) and is logged once.
 */
final class CoopSupportFleetFields {
    private CoopSupportFleetFields() {
    }

    private static MethodHandle route;
    private static MethodHandle dest;
    private static MethodHandle opTime;
    private static MethodHandle setOpTime;
    private static boolean resolved;
    private static boolean warned;

    private static synchronized void resolve() {
        if (resolved) {
            return;
        }
        resolved = true;
        try {
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(SupportFleetIntel.class, MethodHandles.lookup());
            route = lookup.findGetter(SupportFleetIntel.class, "route", RouteManager.RouteData.class);
            dest = lookup.findGetter(SupportFleetIntel.class, "dest", StarSystemAPI.class);
            opTime = lookup.findGetter(SupportFleetIntel.class, "operationalTimeRemaining", float.class);
            setOpTime = lookup.findSetter(SupportFleetIntel.class, "operationalTimeRemaining", float.class);
        } catch (Throwable failure) {
            warn(failure);
        }
    }

    private static void warn(Throwable failure) {
        if (!warned) {
            warned = true;
            CoopLog.warn(CoopSupportFleetFields.class, "Coop cannot read a support fleet intel field", failure);
        }
    }

    static RouteManager.RouteData route(SupportFleetIntel intel) {
        resolve();
        try {
            return route == null || intel == null ? null : (RouteManager.RouteData) route.invoke(intel);
        } catch (Throwable failure) {
            warn(failure);
            return null;
        }
    }

    static StarSystemAPI dest(SupportFleetIntel intel) {
        resolve();
        try {
            return dest == null || intel == null ? null : (StarSystemAPI) dest.invoke(intel);
        } catch (Throwable failure) {
            warn(failure);
            return null;
        }
    }

    /** Operational days left, or {@code -1} when it cannot be read. */
    static float operationalDays(SupportFleetIntel intel) {
        resolve();
        try {
            return opTime == null || intel == null ? -1f : (float) opTime.invoke(intel);
        } catch (Throwable failure) {
            warn(failure);
            return -1f;
        }
    }

    static void setOperationalDays(SupportFleetIntel intel, float days) {
        resolve();
        try {
            if (setOpTime != null && intel != null && Float.isFinite(days)) {
                setOpTime.invoke(intel, days);
            }
        } catch (Throwable failure) {
            warn(failure);
        }
    }
}
