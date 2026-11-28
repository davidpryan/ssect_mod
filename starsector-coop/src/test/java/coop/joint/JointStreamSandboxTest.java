package coop.joint;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The battle stream compiles and passes its tests on a desktop JDK, where nothing refuses a class.
 * The game's script classloader does: it refuses {@code java.io} except a short allow-list (checked
 * against the RC9 {@code ScriptClassLoader} on 2026-11-28), {@code java.nio.file.File*},
 * {@code java.lang.reflect}, {@code javax.script} and {@code java.util.prefs}. This pins the stream's
 * sources to what the game lets a mod load.
 */
class JointStreamSandboxTest {

    private static final Path JOINT = Path.of("src/main/java/coop/joint");

    /** The RC9 allow-list inside java.io. */
    private static final Set<String> ALLOWED_JAVA_IO = Set.of("BufferedInputStream", "BufferedReader",
            "FilterInputStream", "InputStreamReader", "Reader", "Serializable", "InvalidClassException",
            "ObjectStreamException", "InputStream", "IOException", "PrintStream", "PrintWriter",
            "ByteArrayInputStream", "FilterOutputStream", "OutputStream", "Closeable", "Flushable",
            "StringReader", "FileReader");

    private static List<Path> streamSources() throws IOException {
        try (Stream<Path> files = Files.list(JOINT)) {
            return files.filter(p -> {
                String n = p.getFileName().toString();
                return n.startsWith("JointStream") || n.equals("JointJpeg.java") || n.equals("JointByteSink.java")
                        || n.equals("JointFrameCodec.java") || n.equals("JointScreenGrab.java");
            }).sorted().toList();
        }
    }

    @Test
    void streamSourcesUseOnlyClassesTheGameAllows() throws IOException {
        List<Path> sources = streamSources();
        assertFalse(sources.isEmpty());
        Pattern javaIo = Pattern.compile("java\\.io\\.([A-Za-z]+)");
        List<String> offenders = new ArrayList<>();
        for (Path p : sources) {
            String text = Files.readString(p, StandardCharsets.UTF_8);
            Matcher m = javaIo.matcher(text);
            while (m.find()) {
                if (!ALLOWED_JAVA_IO.contains(m.group(1))) {
                    offenders.add(p.getFileName() + ": java.io." + m.group(1));
                }
            }
            for (String banned : List.of("ByteArrayOutputStream", "java.lang.reflect", "java.nio.file",
                    "javax.script", "java.util.prefs")) {
                if (text.contains(banned)) {
                    offenders.add(p.getFileName() + ": " + banned);
                }
            }
        }
        assertEquals(List.of(), offenders, "the game's script classloader refuses these");
    }

    @Test
    void imageIoIsNeverAskedForItsDiskCache() throws IOException {
        // ImageIO.read(InputStream), ImageIO.write and createImage*Stream write a temporary file per
        // call while ImageIO's disk cache is on (the default). The stream uses MemoryCache* streams.
        List<String> offenders = new ArrayList<>();
        for (Path p : streamSources()) {
            String text = Files.readString(p, StandardCharsets.UTF_8);
            for (String call : List.of("ImageIO.read(", "ImageIO.write(", "createImageOutputStream",
                    "createImageInputStream", "ImageIO.setUseCache")) {
                if (text.contains(call)) {
                    offenders.add(p.getFileName() + ": " + call);
                }
            }
        }
        assertEquals(List.of(), offenders);
    }
}
