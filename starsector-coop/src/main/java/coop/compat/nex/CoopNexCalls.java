package coop.compat.nex;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashMap;
import java.util.Map;

/**
 * Calls into Nexerelin by name for {@link CoopNexActions}, without linking against it: classes come
 * from the game's script class loader ({@link CoopNexBridge#findClass}) and members through
 * {@link MethodHandles} (the script sandbox refuses {@code java.lang.reflect}). Handles are cached
 * by signature.
 *
 * <p>Every method throws {@link NexCallException} with a plain reason when the class or member is
 * missing, so a caller can turn it into the one line the guest is shown. Pinned against Nexerelin
 * 0.12.3; the names are listed where each call is made.
 */
final class CoopNexCalls {

    /** A Nexerelin call that could not be made: class or member missing, or it threw. */
    static final class NexCallException extends Exception {
        NexCallException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static final Map<String, MethodHandle> HANDLES = new HashMap<>();
    private static final Map<String, Class<?>> CLASSES = new HashMap<>();

    private CoopNexCalls() {
    }

    /** The class, or an exception naming it. */
    static Class<?> type(String fqcn) throws NexCallException {
        synchronized (CLASSES) {
            Class<?> cached = CLASSES.get(fqcn);
            if (cached != null) {
                return cached;
            }
        }
        Class<?> found = CoopNexBridge.findClass(fqcn);
        if (found == null) {
            throw new NexCallException("Nexerelin class " + fqcn + " not found", null);
        }
        synchronized (CLASSES) {
            CLASSES.put(fqcn, found);
        }
        return found;
    }

    static Object callStatic(String fqcn, String method, Class<?> returns, Class<?>[] params, Object... args)
            throws NexCallException {
        Class<?> owner = type(fqcn);
        MethodHandle handle = handle("s:" + fqcn + "." + method + MethodType.methodType(returns, params), () ->
                MethodHandles.publicLookup().findStatic(owner, method, MethodType.methodType(returns, params)));
        return invoke(handle, fqcn + "." + method, args);
    }

    static Object callVirtual(Object target, String fqcn, String method, Class<?> returns, Class<?>[] params,
                              Object... args) throws NexCallException {
        if (target == null) {
            throw new NexCallException(fqcn + "." + method + " called on nothing", null);
        }
        Class<?> owner = type(fqcn);
        MethodHandle handle = handle("v:" + fqcn + "." + method + MethodType.methodType(returns, params), () ->
                MethodHandles.publicLookup().findVirtual(owner, method, MethodType.methodType(returns, params)));
        Object[] all = new Object[args.length + 1];
        all[0] = target;
        System.arraycopy(args, 0, all, 1, args.length);
        return invoke(handle, fqcn + "." + method, all);
    }

    static Object construct(String fqcn, Class<?>[] params, Object... args) throws NexCallException {
        Class<?> owner = type(fqcn);
        MethodHandle handle = handle("c:" + fqcn + MethodType.methodType(void.class, params), () ->
                MethodHandles.publicLookup().findConstructor(owner, MethodType.methodType(void.class, params)));
        return invoke(handle, "new " + fqcn, args);
    }

    /** A public static field. */
    static Object staticField(String fqcn, String field, Class<?> fieldType) throws NexCallException {
        Class<?> owner = type(fqcn);
        MethodHandle handle = handle("f:" + fqcn + "." + field, () ->
                MethodHandles.publicLookup().findStaticGetter(owner, field, fieldType));
        return invoke(handle, fqcn + "." + field);
    }

    /** A field of any access, read from {@code declaringFqcn} (Nexerelin keeps some state protected). */
    static Object field(Object target, String declaringFqcn, String field, Class<?> fieldType)
            throws NexCallException {
        if (target == null) {
            throw new NexCallException(declaringFqcn + "." + field + " read on nothing", null);
        }
        Class<?> owner = type(declaringFqcn);
        MethodHandle handle = handle("g:" + declaringFqcn + "." + field, () ->
                MethodHandles.privateLookupIn(owner, MethodHandles.lookup()).findGetter(owner, field, fieldType));
        return invoke(handle, declaringFqcn + "." + field, target);
    }

    /** An enum constant by name. */
    static Object enumConstant(String fqcn, String name) throws NexCallException {
        Class<?> owner = type(fqcn);
        return callStatic(fqcn, "valueOf", owner, new Class<?>[] {String.class}, name);
    }

    private interface Finder {
        MethodHandle find() throws ReflectiveOperationException;
    }

    private static MethodHandle handle(String key, Finder finder) throws NexCallException {
        synchronized (HANDLES) {
            MethodHandle cached = HANDLES.get(key);
            if (cached != null) {
                return cached;
            }
        }
        MethodHandle found;
        try {
            found = finder.find();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            throw new NexCallException("Nexerelin member not found: " + key.substring(2), ex);
        }
        synchronized (HANDLES) {
            HANDLES.put(key, found);
        }
        return found;
    }

    private static Object invoke(MethodHandle handle, String name, Object... args) throws NexCallException {
        try {
            return handle.invokeWithArguments(args);
        } catch (Throwable ex) {
            throw new NexCallException(name + " failed: " + ex, ex);
        }
    }

    /** Forget every handle (tests). */
    static void resetForTest() {
        synchronized (HANDLES) {
            HANDLES.clear();
        }
        synchronized (CLASSES) {
            CLASSES.clear();
        }
    }
}
