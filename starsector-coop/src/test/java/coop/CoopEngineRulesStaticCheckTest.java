package coop;

import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the engine rules in {@code starsector-coop/CLAUDE.md} ("compile fine and crash in-game") over
 * the whole tree, not just the handful of files the older sandbox tests read (fork issue #30).
 *
 * <p>Each rule here is one the mocked unit tests cannot see: the code compiles, every other test is
 * green, and the game refuses it at class load, kills the thread, or fails to load the save. When a
 * check fires, fix the code; an allow-list entry is only for a reviewed exception, with its reason.
 *
 * <p>"Script-loader code" below means what Starsector's script classloader loads: coop.jar (all of
 * {@code src/main/java} except the four packages built into coop-forks.jar) and the Cooperative
 * Combat jar. coop-forks.jar sits on the system classpath, which the script loader does not police.
 */
class CoopEngineRulesStaticCheckTest {
    private static final Path MOD_ROOT = Path.of("").toAbsolutePath();
    private static final Path MAIN_SOURCES = MOD_ROOT.resolve("src/main/java");
    private static final Path FORK_SOURCES = MOD_ROOT.resolve("forks");
    private static final Path COMBAT_SOURCES = MOD_ROOT.resolve("../cooperative-combat/CoOpCombat/src").normalize();

    /** Built into coop-forks.jar (system classloader), not coop.jar: see build.gradle's forks source set. */
    private static final List<String> FORKS_JAR_PACKAGES = List.of("ambient", "storm", "rng", "presence");

    // ---- what the script classloader refuses ---------------------------------------------------
    // Copied from starsector-runtime-limitations.md ("What the loader refuses"); keep the two aligned.

    private static final Set<String> JAVA_IO_ALLOWED = Set.of(
            "BufferedInputStream", "BufferedReader", "FilterInputStream", "InputStreamReader", "Reader",
            "Serializable", "InvalidClassException", "ObjectStreamException", "InputStream", "IOException",
            "PrintStream", "PrintWriter", "ByteArrayInputStream", "FilterOutputStream", "OutputStream",
            "Closeable", "Flushable", "StringReader", "FileReader");
    private static final Set<String> JAVA_LANG_REFLECT_ALLOWED = Set.of(
            "AnnotatedElement", "InvocationTargetException", "Type", "GenericDeclaration");

    private static final Pattern BLOCKED_TYPE = Pattern.compile("java[./](io|nio[./]file|lang[./]reflect)[./](\\*|\\w+)");

    /** Null when the type passes the loader, else why it does not. */
    static String blockedBecause(String family, String simpleName) {
        String f = family.replace('.', '/');
        switch (f) {
            case "io":
                return JAVA_IO_ALLOWED.contains(simpleName) ? null : "java.io." + simpleName;
            case "nio/file":
                // The loader refuses names starting java.nio.file.File: Files, FileSystems, FileStore...
                return simpleName.startsWith("File") || simpleName.equals("*") ? "java.nio.file." + simpleName : null;
            default:
                return JAVA_LANG_REFLECT_ALLOWED.contains(simpleName) ? null : "java.lang.reflect." + simpleName;
        }
    }

    @Test
    void compiledCoopJarClassesReferenceNoTypeTheScriptClassloaderRefuses() throws Exception {
        // The bytecode, not the source: a blocked type can arrive without being named, through a
        // method descriptor, a catch block or a type the compiler inferred.
        Path classes = mainClassesDir();
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(classes)) {
            for (Path file : (Iterable<Path>) walk::iterator) {
                String rel = classes.relativize(file).toString().replace('\\', '/');
                if (!rel.endsWith(".class") || inForksJar(rel)) {
                    continue;
                }
                Set<String> found = new TreeSet<>();
                for (String utf8 : constantPoolStrings(file)) {
                    Matcher m = BLOCKED_TYPE.matcher(utf8);
                    while (m.find()) {
                        String why = blockedBecause(m.group(1), m.group(2));
                        if (why != null) {
                            found.add(why);
                        }
                    }
                }
                if (!found.isEmpty()) {
                    offenders.add(rel + " " + found);
                }
            }
        }
        assertEquals(List.of(), offenders,
                "Starsector's script classloader refuses these types at runtime (see"
                        + " starsector-runtime-limitations.md); use plain arrays/strings or MethodHandles");
    }

    @Test
    void scriptLoaderSourcesNameNoTypeTheScriptClassloaderRefuses() throws IOException {
        // Source-level twin of the bytecode check, for the Cooperative Combat jar, which this build
        // does not compile, and for a readable file:line on coop.jar code.
        List<String> offenders = new ArrayList<>();
        for (Source source : scriptLoaderSources()) {
            Matcher m = BLOCKED_TYPE.matcher(source.code);
            while (m.find()) {
                String why = blockedBecause(m.group(1), m.group(2));
                if (why != null) {
                    offenders.add(source.where(m.start()) + " " + why);
                }
            }
        }
        assertEquals(List.of(), offenders);
    }

    // ---- no threads, no blocking sockets --------------------------------------------------------

    private static final Map<String, Pattern> THREADING = Map.of(
            "a thread", Pattern.compile("\\bnew\\s+Thread\\s*\\(|\\bextends\\s+Thread\\b|\\bThread\\s*\\.\\s*sleep\\s*\\("),
            "an executor", Pattern.compile("\\bExecutors\\s*\\.|\\bExecutorService\\b|\\bForkJoinPool\\b|\\bCompletableFuture\\b"),
            "a timer", Pattern.compile("\\bjava\\.util\\.Timer\\b|\\bnew\\s+Timer\\s*\\(|\\bTimerTask\\b|\\bjavax\\.swing\\.Timer\\b"),
            "a parallel stream", Pattern.compile("\\.\\s*parallel(Stream)?\\s*\\("));

    /**
     * Reviewed exceptions, by file. Each one touches no sector state off the campaign thread; see
     * the class doc of each. A new entry needs the same argument written down in its class.
     */
    private static final Map<String, Set<String>> THREADING_ALLOWED = Map.of(
            // No quit-to-menu callback exists; a 250 ms poll of Global.getCurrentState() plus a JVM
            // shutdown hook, touching only the transport.
            "coop/net/CoopSessionLeaveWatchdog.java", Set.of("a thread"),
            // Optional JPEG encode worker for the joint-battle stream (settings.encodeThread); pure
            // pixel arrays in, bytes out.
            "coop/joint/JointStreamEncoder.java", Set.of("a thread"));

    @Test
    void scriptLoaderCodeStartsNoThreadsExecutorsOrTimers() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Source source : scriptLoaderSources()) {
            for (Map.Entry<String, Pattern> rule : THREADING.entrySet()) {
                if (THREADING_ALLOWED.getOrDefault(source.rel, Set.of()).contains(rule.getKey())) {
                    continue;
                }
                Matcher m = rule.getValue().matcher(source.code);
                if (m.find()) {
                    offenders.add(source.where(m.start()) + " starts " + rule.getKey());
                }
            }
        }
        assertEquals(List.of(), offenders,
                "Mod threads die silently mid-session: pump from EveryFrameScript.advance() instead");
    }

    private static final Pattern BLOCKING_IO = Pattern.compile(
            "configureBlocking\\s*\\(\\s*true\\b"
                    + "|\\bnew\\s+(Socket|ServerSocket|DatagramSocket|MulticastSocket)\\s*\\("
                    + "|\\b(Http)?URLConnection\\b|\\.\\s*openStream\\s*\\(|\\.\\s*openConnection\\s*\\("
                    + "|\\bjava\\.net\\.http\\b|\\bHttpClient\\b"
                    + "|\\bSelector\\s*\\.\\s*open\\s*\\(|\\bjava\\.nio\\.channels\\.Selector\\b");

    @Test
    void scriptLoaderCodeUsesNoBlockingSockets() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Source source : scriptLoaderSources()) {
            Matcher m = BLOCKING_IO.matcher(source.code);
            while (m.find()) {
                offenders.add(source.where(m.start()) + " " + m.group().trim());
            }
        }
        assertEquals(List.of(), offenders,
                "Every socket is non-blocking and pumped once per frame on the campaign thread");
    }

    // ---- InputEventAPI control names -------------------------------------------------------------

    /**
     * Constants of the control enum the engine resolves {@code InputEventAPI.isControl*(String)}
     * names against (an obfuscated enum in RC9 starfarer_obf.jar). An unknown name throws in the
     * game and passes every mocked test. Add a name here only after finding it in that enum.
     */
    private static final Set<String> CONTROL_ENUM_NAMES = Set.of(
            "GENERAL_PAUSE", "FAST_FORWARD", "GO_SLOW", "GENERAL_CODEX", "GENERAL_EXPAND_TOOLTIP",
            "GENERAL_SCREENSHOT", "GENERAL_TOGGLE_UI", "GENERAL_ZOOM_IN", "GENERAL_ZOOM_OUT", "QUICK_LOAD",
            "QUICK_SAVE", "EXIT", "COMM_MISSION_ACCEPT", "CORE_CARGO", "CORE_CHARACTER", "CORE_CONFIRM",
            "CORE_FLEET", "CORE_INTEL", "CORE_MAP", "CORE_OFFICERS", "CORE_OUTPOSTS", "CORE_REFIT",
            "CORE_REPAIR", "CORE_RESET", "CORE_TAKEALL", "SHIP_ACCELERATE", "SHIP_ACCELERATE_BACKWARDS",
            "SHIP_DECELERATE", "SHIP_FIRE", "SHIP_HOLD_FIRE", "SHIP_PULL_BACK_FIGHTERS", "SHIP_RAISE_FLUX",
            "SHIP_RETREAT", "SHIP_SHIELDS", "SHIP_SHOW_WARROOM", "SHIP_STRAFE_KEY", "SHIP_STRAFE_LEFT_NOTURN",
            "SHIP_STRAFE_RIGHT_NOTURN", "SHIP_TARGET_SHIP", "SHIP_TOGGLE_WEAPON_ARCS", "SHIP_TOGGLE_XPAN_MODE",
            "SHIP_TURN_LEFT", "SHIP_TURN_RIGHT", "SHIP_USE_SYSTEM", "SHIP_VENT_FLUX", "C2_FULL_RETREAT",
            "C2_TOGGLE_AUTOPILOT", "C2_VIDEO_FEED", "C2_VIDEO_FEED_QUICK", "C2_SHOW_STANDING_ORDERS",
            "C2_SHOW_REINFORCEMENTS", "C2_PAN_UP", "C2_PAN_DOWN", "C2_PAN_LEFT", "C2_PAN_RIGHT");

    private static final Pattern CONTROL_CALL = Pattern.compile(
            "\\.\\s*isControl(Activated|DownEvent|UpEvent|Down|Up)\\s*\\(");
    private static final Pattern CONTROL_LIKE_CONSTANT = Pattern.compile(
            "\\bString\\s+(\\w+)\\s*=\\s*\"([A-Z][A-Z0-9_]*)\"");
    private static final Pattern CONTROL_LITERAL_ARG = Pattern.compile(
            "\\.\\s*isControl(?:Activated|DownEvent|UpEvent|Down|Up)\\s*\\(\\s*\"([^\"]*)\"");

    @Test
    void everyControlNameIsAConstantOfTheEnginesControlEnum() throws IOException {
        List<String> offenders = new ArrayList<>();
        int files = 0;
        for (Source source : scriptLoaderSources()) {
            if (!CONTROL_CALL.matcher(source.code).find()) {
                continue;
            }
            files++;
            // Literals survive in the raw text only; comments are stripped first.
            String text = source.codeWithStrings;
            for (Pattern p : List.of(CONTROL_LIKE_CONSTANT, CONTROL_LITERAL_ARG)) {
                Matcher m = p.matcher(text);
                while (m.find()) {
                    String name = m.group(m.groupCount());
                    if (!CONTROL_ENUM_NAMES.contains(name)) {
                        offenders.add(source.where(m.start()) + " \"" + name + "\"");
                    }
                }
            }
        }
        assertTrue(files > 0, "expected at least one input listener to check");
        assertEquals(List.of(), offenders,
                "not a control enum constant (GENERAL_PAUSE, not PAUSE); the game throws on it");
    }

    // ---- CoopGuard takes lambdas ----------------------------------------------------------------

    private static final Pattern GUARD_CALL = Pattern.compile("\\bCoopGuard\\s*\\.\\s*(run|attempt|call|test)\\s*\\(");

    @Test
    void coopGuardBodiesAreLambdasNotMethodReferences() throws IOException {
        // A method reference is linked where it is written, outside the guard, so a class that will
        // not load throws straight past it (see CoopGuard's class doc, issue #110).
        List<String> offenders = new ArrayList<>();
        int calls = 0;
        for (Source source : allMainSources()) {
            Matcher m = GUARD_CALL.matcher(source.code);
            while (m.find()) {
                List<String> args = topLevelArguments(source.code, m.end());
                calls++;
                if (args.size() >= 3) {
                    String body = args.get(2);
                    if (body.contains("::") && !body.contains("->")) {
                        offenders.add(source.where(m.start()) + " body " + body.trim());
                    }
                }
            }
        }
        assertTrue(calls > 10, "expected the guard to be in use; found " + calls + " calls");
        assertEquals(List.of(), offenders, "pass a lambda, () -> X.y(), not X::y");
    }

    // ---- the four packages that live in coop-forks.jar ------------------------------------------

    private static final Pattern COOP_REFERENCE = Pattern.compile("\\bcoop\\.(\\w+)\\.[A-Za-z]");

    @Test
    void forksJarPackagesAreBuiltIntoTheForksJarAndKeptOutOfCoopJar() throws IOException {
        String gradle = Files.readString(MOD_ROOT.resolve("build.gradle"), StandardCharsets.UTF_8);
        int jarStart = gradle.indexOf("\njar {");
        assertTrue(jarStart >= 0, "build.gradle has no jar block");
        String jarBlock = gradle.substring(jarStart, gradle.indexOf("\n}", jarStart));
        int forksStart = gradle.indexOf("forks {");
        assertTrue(forksStart >= 0, "build.gradle has no forks source set");
        String forksBlock = gradle.substring(forksStart, gradle.indexOf("compileClasspath", forksStart));
        for (String pkg : FORKS_JAR_PACKAGES) {
            assertTrue(forksBlock.contains("'src/main/java/coop/" + pkg + "'"),
                    "coop." + pkg + " must be a srcDir of the forks source set (coop-forks.jar)");
            assertTrue(jarBlock.contains("exclude 'coop/" + pkg + "/**'"),
                    "coop." + pkg + " must be excluded from coop.jar, or two copies load in two classloaders");
        }
    }

    @Test
    void forksJarCodeReachesNothingThatOnlyCoopJarHas() throws IOException {
        // The system classloader cannot see coop.jar: a reference from these classes to any other
        // coop package is a NoClassDefFoundError in the game.
        Set<String> reachable = new LinkedHashSet<>(FORKS_JAR_PACKAGES);
        reachable.add("build"); // CoopForksBuildInfo, generated into the forks jar
        List<String> offenders = new ArrayList<>();
        List<Source> sources = new ArrayList<>(forksJarSources());
        for (Source source : sources) {
            Matcher m = COOP_REFERENCE.matcher(source.code);
            while (m.find()) {
                if (!reachable.contains(m.group(1))) {
                    offenders.add(source.where(m.start()) + " uses coop." + m.group(1));
                }
            }
        }
        for (Source source : allMainSources()) {
            for (String pkg : FORKS_JAR_PACKAGES) {
                if (!source.rel.startsWith("coop/" + pkg + "/")
                        && Pattern.compile("^\\s*package\\s+coop\\." + pkg + "\\s*;", Pattern.MULTILINE)
                        .matcher(source.code).find()) {
                    offenders.add(source.rel + " declares package coop." + pkg + " outside its folder");
                }
            }
        }
        assertFalse(sources.isEmpty());
        assertEquals(List.of(), offenders);
    }

    // ---- runtime randomness is never re-seeded ---------------------------------------------------

    private static final Pattern RESEED = Pattern.compile(
            "\\.\\s*setSeed\\s*\\(|\\bMisc\\s*\\.\\s*random\\s*=[^=]|\\bStarSystemGenerator\\s*\\.\\s*random\\s*=[^=]");

    /** Reviewed: each is gen-time, or restores what a host-seeded replay borrowed. */
    private static final Set<String> RESEED_ALLOWED = Set.of(
            // onApplicationLoad, before any game: rebinds the forked Misc.random to the settings seed.
            "coop/CoopModPlugin.java",
            // New-game sector generation data.
            "coop/seed/CoopSeedSync.java",
            // Puts StarSystemGenerator.random back after replaying the host's encounter with its seed.
            "coop/campaign/CoopEncounterWorld.java");

    @Test
    void runtimeRandomnessIsNotReseeded() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Source source : scriptLoaderSources()) {
            if (RESEED_ALLOWED.contains(source.rel)) {
                continue;
            }
            Matcher m = RESEED.matcher(source.code);
            while (m.find()) {
                offenders.add(source.where(m.start()) + " " + m.group().trim());
            }
        }
        assertEquals(List.of(), offenders,
                "Seeds are gen-time only: replicate runtime randomness from the host or suppress it on"
                        + " the guest, never re-seed");
    }

    // ---- saved state holds no transport, lambdas or records --------------------------------------

    /**
     * Intel pages that hold widgets and lambdas and are therefore taken out before every save
     * ({@code CoopModPlugin.beforeGameSave}). Each must have its {@code remove(...)} call there.
     */
    private static final Set<String> REMOVED_BEFORE_SAVE = Set.of(
            "coop.ui.CoopSessionIntel", "coop.ui.CoopSessionStatsIntel", "coop.ui.CoopOptionsPage",
            "coop.ui.CoopPartnerIntel");

    private static final Pattern PERSISTENT_REGISTRATION = Pattern.compile("\\.\\s*(addScript|addListener)\\s*\\(");
    private static final Pattern NEW_INSTANCE = Pattern.compile("^new\\s+([\\w.]+)\\s*(<[^>]*>)?\\s*\\(");

    @Test
    void persistedCoopClassesHoldOnlySaveSafeFields() throws Exception {
        // XStream writes these into the save. It runs no constructor or initialiser on load, writes a
        // non-serializable lambda as nothing, cannot rebuild a record on Java 17, and a socket or the
        // pump in a save is a dead object on load (CLAUDE.md: never store transport in saved state).
        Map<String, Class<?>> bySimpleName = new HashMap<>();
        List<Class<?>> mainClasses = loadMainClasses();
        for (Class<?> c : mainClasses) {
            bySimpleName.putIfAbsent(c.getSimpleName(), c);
        }

        Set<Class<?>> persisted = new LinkedHashSet<>();
        for (Class<?> c : mainClasses) {
            if (IntelInfoPlugin.class.isAssignableFrom(c) && !REMOVED_BEFORE_SAVE.contains(c.getName())
                    && !c.isInterface() && !Modifier.isAbstract(c.getModifiers())) {
                persisted.add(c);
            }
        }
        List<String> offenders = new ArrayList<>();
        for (Source source : allMainSources()) {
            Matcher m = PERSISTENT_REGISTRATION.matcher(source.code);
            while (m.find()) {
                List<String> args = topLevelArguments(source.code, m.end());
                if (m.group(1).equals("addListener") && args.size() >= 2 && args.get(1).trim().equals("true")) {
                    continue; // ListenerManagerAPI.addListener(listener, isTransient = true)
                }
                if (args.isEmpty()) {
                    continue;
                }
                String arg = args.get(0).trim();
                String type = registeredType(source, arg);
                if (type == null) {
                    offenders.add(source.where(m.start()) + " registers '" + arg + "' persistently and this"
                            + " check cannot tell its type; assign it from new X(...) in the same file");
                    continue;
                }
                if (type.contains("{")) {
                    offenders.add(source.where(m.start()) + " registers an anonymous class persistently; it"
                            + " captures its enclosing instance into the save");
                    continue;
                }
                Class<?> c = bySimpleName.get(type.substring(type.lastIndexOf('.') + 1));
                if (c != null) {
                    persisted.add(c);
                }
            }
        }
        assertTrue(persisted.size() > 3, "expected persisted coop classes, found " + persisted);

        String plugin = Files.readString(MAIN_SOURCES.resolve("coop/CoopModPlugin.java"), StandardCharsets.UTF_8);
        for (String name : REMOVED_BEFORE_SAVE) {
            String simple = name.substring(name.lastIndexOf('.') + 1);
            assertTrue(plugin.contains(simple + ".remove("),
                    name + " holds unsaveable fields, so CoopModPlugin.beforeGameSave must remove it");
        }

        for (Class<?> c : persisted) {
            for (Class<?> k = c; k != null && k.getName().startsWith("coop."); k = k.getSuperclass()) {
                for (Field f : k.getDeclaredFields()) {
                    int mod = f.getModifiers();
                    if (Modifier.isStatic(mod) || Modifier.isTransient(mod) || f.isSynthetic()) {
                        continue;
                    }
                    String why = unsaveable(f.getGenericType());
                    if (why != null) {
                        offenders.add(k.getName() + "." + f.getName() + " (" + f.getGenericType().getTypeName()
                                + "): " + why);
                    }
                }
            }
        }
        assertEquals(List.of(), offenders,
                "persisted classes keep primitives, String, enums, engine objects and collections of"
                        + " those; mark anything else transient and rebuild it on load");
    }

    /** Null when XStream round-trips this field type safely, else why not. */
    static String unsaveable(Type type) {
        if (type instanceof ParameterizedType p) {
            String why = unsaveable(p.getRawType());
            if (why != null) {
                return why;
            }
            for (Type arg : p.getActualTypeArguments()) {
                why = unsaveable(arg);
                if (why != null) {
                    return why;
                }
            }
            return null;
        }
        if (type instanceof WildcardType w) {
            for (Type bound : w.getUpperBounds()) {
                String why = unsaveable(bound);
                if (why != null) {
                    return why;
                }
            }
            return null;
        }
        if (type instanceof GenericArrayType g) {
            return unsaveable(g.getGenericComponentType());
        }
        if (!(type instanceof Class<?> c)) {
            return "a type variable; give it a concrete type";
        }
        if (c.isArray()) {
            return unsaveable(c.getComponentType());
        }
        String name = c.getName();
        if (c.isPrimitive() || c == String.class || Number.class.isAssignableFrom(c) && name.startsWith("java.lang.")
                || c == Boolean.class || c == Character.class || c == Object.class || c.isEnum()) {
            return null;
        }
        if (c.isRecord()) {
            return "a record; XStream cannot rebuild one on Java 17";
        }
        if (name.startsWith("com.fs.") || name.startsWith("org.lwjgl.") || name.startsWith("java.awt.Color")) {
            return null; // engine objects: the engine saves them itself
        }
        if (name.startsWith("java.util.") && (Collection.class.isAssignableFrom(c) || Map.class.isAssignableFrom(c))) {
            return null; // the element types are checked through the type arguments
        }
        if (name.startsWith("java.util.function.") || c == Runnable.class) {
            return "a lambda; XStream saves a non-serializable lambda as nothing";
        }
        if (name.startsWith("java.nio.channels.") || name.startsWith("java.net.") || name.startsWith("coop.net.")) {
            return "a transport object";
        }
        return "not a plain saveable type";
    }

    /** The type an add(Script|Listener) argument has, as far as one file says; null when unknown. */
    private static String registeredType(Source source, String arg) {
        Matcher n = NEW_INSTANCE.matcher(arg);
        if (n.find()) {
            int depth = 1;
            int i = n.end();
            for (; i < arg.length() && depth > 0; i++) {
                char ch = arg.charAt(i);
                depth += ch == '(' ? 1 : ch == ')' ? -1 : 0;
            }
            boolean anonymous = arg.substring(i).trim().startsWith("{");
            return anonymous ? n.group(1) + "{" : n.group(1);
        }
        if (arg.equals("this")) {
            String file = source.rel.substring(source.rel.lastIndexOf('/') + 1);
            return file.substring(0, file.length() - ".java".length());
        }
        if (arg.matches("\\w+")) {
            Matcher assigned = Pattern.compile("\\b" + Pattern.quote(arg) + "\\s*=\\s*new\\s+([\\w.]+)").matcher(source.code);
            if (assigned.find()) {
                return assigned.group(1);
            }
        }
        return null;
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private static boolean inForksJar(String relClassPath) {
        for (String pkg : FORKS_JAR_PACKAGES) {
            if (relClassPath.startsWith("coop/" + pkg + "/")) {
                return true;
            }
        }
        return relClassPath.startsWith("coop/build/CoopForksBuildInfo");
    }

    private static Path mainClassesDir() throws URISyntaxException {
        Path location = Path.of(CoopModPlugin.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        assertTrue(Files.isDirectory(location), "main classes are expected in a directory, found " + location);
        return location;
    }

    private static List<Class<?>> loadMainClasses() throws Exception {
        Path classes = mainClassesDir();
        List<Class<?>> out = new ArrayList<>();
        ClassLoader loader = CoopEngineRulesStaticCheckTest.class.getClassLoader();
        try (Stream<Path> walk = Files.walk(classes)) {
            for (Path file : (Iterable<Path>) walk::iterator) {
                String rel = classes.relativize(file).toString().replace('\\', '/');
                if (!rel.endsWith(".class") || !rel.startsWith("coop/") || inForksJar(rel)) {
                    continue;
                }
                String name = rel.substring(0, rel.length() - ".class".length()).replace('/', '.');
                try {
                    out.add(Class.forName(name, false, loader));
                } catch (ClassNotFoundException | LinkageError skipped) {
                    // A class that links to an optional mod (Nexerelin) is not loadable here.
                }
            }
        }
        return out;
    }

    /** Every Utf8 entry of a class file's constant pool. */
    static List<String> constantPoolStrings(Path classFile) throws IOException {
        List<String> out = new ArrayList<>();
        try (DataInputStream in = new DataInputStream(Files.newInputStream(classFile))) {
            in.readInt();
            in.readUnsignedShort();
            in.readUnsignedShort();
            int count = in.readUnsignedShort();
            for (int i = 1; i < count; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> out.add(in.readUTF());
                    case 3, 4 -> in.readInt();
                    case 5, 6 -> {
                        in.readLong();
                        i++;
                    }
                    case 7, 8, 16, 19, 20 -> in.readUnsignedShort();
                    case 9, 10, 11, 12, 17, 18 -> in.readInt();
                    case 15 -> {
                        in.readUnsignedByte();
                        in.readUnsignedShort();
                    }
                    default -> throw new IOException(classFile + ": unknown constant pool tag " + tag);
                }
            }
        }
        return out;
    }

    /** The comma-separated arguments of a call whose '(' ends just before {@code from}. */
    static List<String> topLevelArguments(String code, int from) {
        List<String> args = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int depth = 0;
        for (int i = from; i < code.length(); i++) {
            char ch = code.charAt(i);
            if (ch == '(' || ch == '{' || ch == '[') {
                depth++;
            } else if (ch == ')' || ch == '}' || ch == ']') {
                if (depth == 0) {
                    if (!current.toString().isBlank() || !args.isEmpty()) {
                        args.add(current.toString());
                    }
                    return args;
                }
                depth--;
            } else if (ch == ',' && depth == 0) {
                args.add(current.toString());
                current.setLength(0);
                continue;
            } else if (ch == '<' && depth == 0 && i + 1 < code.length() && Character.isUpperCase(code.charAt(i + 1))) {
                // Generic arguments such as Map<String, X>: skip to the matching '>' so their comma does
                // not split the call.
                int close = code.indexOf('>', i);
                if (close > 0 && code.substring(i, close).matches("<[\\w\\s,.<?]*")) {
                    current.append(code, i, close + 1);
                    i = close;
                    continue;
                }
            }
            current.append(ch);
        }
        return args;
    }

    /** One source file: its text without comments, and without comments or string contents. */
    record Source(String rel, String code, String codeWithStrings) {
        String where(int offset) {
            int line = 1;
            for (int i = 0; i < offset && i < code.length(); i++) {
                if (code.charAt(i) == '\n') {
                    line++;
                }
            }
            return rel + ":" + line;
        }
    }

    private static List<Source> scriptLoaderSources() throws IOException {
        List<Source> out = new ArrayList<>();
        for (Source s : allMainSources()) {
            if (!inForksJar(s.rel)) {
                out.add(s);
            }
        }
        if (Files.isDirectory(COMBAT_SOURCES)) {
            out.addAll(read(COMBAT_SOURCES, "cooperative-combat/"));
        }
        return out;
    }

    private static List<Source> allMainSources() throws IOException {
        return read(MAIN_SOURCES, "");
    }

    private static List<Source> forksJarSources() throws IOException {
        List<Source> out = new ArrayList<>(read(FORK_SOURCES, "forks/"));
        for (Source s : allMainSources()) {
            if (inForksJar(s.rel)) {
                out.add(s);
            }
        }
        return out;
    }

    private static List<Source> read(Path root, String prefix) throws IOException {
        List<Source> out = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : (Iterable<Path>) walk::iterator) {
                if (!file.toString().endsWith(".java")) {
                    continue;
                }
                String text = Files.readString(file, StandardCharsets.UTF_8);
                String rel = prefix + root.relativize(file).toString().replace('\\', '/');
                out.add(new Source(rel, strip(text, true), strip(text, false)));
            }
        }
        return out;
    }

    /**
     * Blanks comments (and, with {@code blankStrings}, the contents of string and char literals and
     * text blocks), keeping every newline so offsets still map to the right line.
     */
    static String strip(String src, boolean blankStrings) {
        StringBuilder out = new StringBuilder(src.length());
        int i = 0;
        while (i < src.length()) {
            char c = src.charAt(i);
            if (src.startsWith("//", i)) {
                while (i < src.length() && src.charAt(i) != '\n') {
                    out.append(' ');
                    i++;
                }
            } else if (src.startsWith("/*", i)) {
                int end = src.indexOf("*/", i + 2);
                end = end < 0 ? src.length() : end + 2;
                for (; i < end; i++) {
                    out.append(src.charAt(i) == '\n' ? '\n' : ' ');
                }
            } else if (src.startsWith("\"\"\"", i)) {
                int end = src.indexOf("\"\"\"", i + 3);
                end = end < 0 ? src.length() : end + 3;
                for (int j = i; j < end; j++) {
                    char ch = src.charAt(j);
                    boolean quote = j < i + 3 || j >= end - 3;
                    out.append(ch == '\n' ? '\n' : (!blankStrings || quote) ? ch : ' ');
                }
                i = end;
            } else if (c == '"' || c == '\'') {
                out.append(c);
                i++;
                while (i < src.length() && src.charAt(i) != c && src.charAt(i) != '\n') {
                    if (src.charAt(i) == '\\' && i + 1 < src.length()) {
                        out.append(blankStrings ? "  " : src.substring(i, i + 2));
                        i += 2;
                        continue;
                    }
                    out.append(blankStrings ? ' ' : src.charAt(i));
                    i++;
                }
                if (i < src.length()) {
                    out.append(src.charAt(i));
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    // ---- the checks check something ---------------------------------------------------------------

    @Test
    void theRulesRecogniseWhatTheyAreMeantToCatch() {
        assertEquals("java.io.ByteArrayOutputStream", blockedBecause("io", "ByteArrayOutputStream"));
        assertEquals(null, blockedBecause("io", "IOException"));
        assertEquals("java.nio.file.Files", blockedBecause("nio/file", "Files"));
        assertEquals(null, blockedBecause("nio.file", "Path"));
        assertEquals("java.lang.reflect.Method", blockedBecause("lang/reflect", "Method"));
        assertEquals(null, blockedBecause("lang.reflect", "InvocationTargetException"));

        String code = strip("Runnable r = x; // new Thread(\nString s = \"new Thread(\"; new Thread(r);", true);
        Matcher m = THREADING.get("a thread").matcher(code);
        assertTrue(m.find());
        assertEquals(code.lastIndexOf("new Thread"), m.start(), "comments and strings are not code");

        assertEquals(List.of("A.class", " \"step\"", " Foo::bar"),
                topLevelArguments("A.class, \"step\", Foo::bar);", 0));
        assertEquals(List.of("x", " new Y(a, b)", " () -> { z(1, 2); }"),
                topLevelArguments("x, new Y(a, b), () -> { z(1, 2); }) rest", 0));

        assertEquals(null, unsaveable(String.class));
        assertTrue(unsaveable(Runnable.class).contains("lambda"));
        assertTrue(unsaveable(java.nio.channels.SocketChannel.class).contains("transport"));
        record Sample(int a) {
        }
        assertTrue(unsaveable(Sample.class).contains("record"));
        assertTrue(CONTROL_ENUM_NAMES.contains("GENERAL_PAUSE"));
        assertFalse(CONTROL_ENUM_NAMES.contains("PAUSE"));
    }
}
