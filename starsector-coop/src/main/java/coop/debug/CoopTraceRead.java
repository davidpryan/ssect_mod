package coop.debug;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashMap;
import java.util.Map;

/**
 * Reads one number off an object for the burst trace ({@link CoopTestBurst}) without the object's
 * class having to grow a getter for it: a public no-argument method of that name returning a number
 * when there is one, else a field of that name, else NaN. Looked up once per class and name.
 *
 * <p>This keeps the trace from fighting other work over the motion classes: a getter another branch
 * adds (say {@code CoopMotionTimeline.streamRate()}) is read as soon as it exists, and until then the
 * field is, or nothing. Method handles are what the game's script classloader allows for this; the
 * reflection package it refuses (docs/starsector-runtime-limitations.md). Game thread only.
 */
public final class CoopTraceRead {

    private static final MethodHandle MISSING = MethodHandles.constant(Object.class, null);
    private static final Map<String, MethodHandle> HANDLES = new HashMap<>();
    private static final Class<?>[] NUMBER_TYPES = {double.class, float.class, long.class, int.class};

    private CoopTraceRead() {
    }

    /** {@code target.name()} or {@code target.name} as a double; NaN when it has neither or it throws. */
    public static double number(Object target, String name) {
        if (target == null || name == null) {
            return Double.NaN;
        }
        MethodHandle handle = handle(target.getClass(), name);
        if (handle == MISSING) {
            return Double.NaN;
        }
        try {
            Object value = handle.invoke(target);
            return value instanceof Number n ? n.doubleValue() : Double.NaN;
        } catch (Throwable ex) {
            return Double.NaN;
        }
    }

    private static MethodHandle handle(Class<?> type, String name) {
        String key = type.getName() + "#" + name;
        MethodHandle cached = HANDLES.get(key);
        if (cached != null) {
            return cached;
        }
        MethodHandle found = find(type, name);
        HANDLES.put(key, found);
        return found;
    }

    private static MethodHandle find(Class<?> type, String name) {
        MethodHandles.Lookup lookup;
        try {
            lookup = MethodHandles.privateLookupIn(type, MethodHandles.lookup());
        } catch (Throwable ex) {
            lookup = MethodHandles.publicLookup();
        }
        for (Class<?> returns : NUMBER_TYPES) {
            try {
                return asObject(lookup.findVirtual(type, name, MethodType.methodType(returns)));
            } catch (Throwable ignored) {
                // try the next return type, then the field
            }
        }
        for (Class<?> returns : NUMBER_TYPES) {
            try {
                return asObject(lookup.findGetter(type, name, returns));
            } catch (Throwable ignored) {
                // try the next type
            }
        }
        return MISSING;
    }

    private static MethodHandle asObject(MethodHandle handle) {
        return handle.asType(MethodType.methodType(Object.class, Object.class));
    }
}
