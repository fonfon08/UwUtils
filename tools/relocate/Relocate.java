import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

/**
 * Build-time relocation of the bundled ASM 9 tree under the payload's private
 * package. The game classes Lunar bakes are Java 17 bytecode (major 61); the
 * mixin jar's vendored org.spongepowered.asm.lib ASM 5 refuses anything past
 * Java 8, so the runtime transformer carries its own ASM 9. It is relocated
 * out of org.objectweb.asm because Forge, Lunar's loader and other launchers
 * put their own, older ASM on the parent classpath.
 *
 * Two modes:
 *   Relocate dir &lt;outDir&gt; &lt;classDir&gt;[;classDir...] &lt;asmJar&gt;[;asmJar...]
 *     writes the relocated tree as loose class files into outDir.
 *   Relocate jar &lt;jarFile&gt; &lt;asmJar&gt;[;asmJar...]
 *     rewrites the jar in place: every xyz/uwutils/runtime/*.class entry has
 *     org/objectweb/asm references remapped, then the ASM 9 jars are relocated
 *     and added under xyz/uwutils/runtime/asm/. Idempotent: an ASM class
 *     already present in the jar is left as is.
 */
public final class Relocate {
    private static final String FROM = "org/objectweb/asm/";
    private static final String TO = "xyz/uwutils/runtime/asm/";
    private static final String RUNTIME = "xyz/uwutils/runtime/";

    private static final Remapper REMAPPER = new Remapper() {
        @Override
        public String map(String internalName) {
            if (internalName.startsWith(FROM)) {
                return TO + internalName.substring(FROM.length());
            }
            return internalName;
        }
    };

    public static void main(String[] args) throws IOException {
        if (args.length == 4 && "dir".equals(args[0])) {
            relocateDir(Paths.get(args[1]), split(args[2], File.pathSeparator),
                    split(args[3], File.pathSeparator));
            return;
        }
        if (args.length == 3 && "jar".equals(args[0])) {
            relocateJar(Paths.get(args[1]), split(args[2], File.pathSeparator));
            return;
        }
        System.err.println("usage: Relocate dir <outDir> <classDirs> <asmJars>");
        System.err.println("       Relocate jar <jarFile> <asmJars>");
        System.exit(2);
    }

    private static void relocateDir(Path out, List<Path> classDirs, List<Path> asmJars)
            throws IOException {
        int runtimeClasses = 0;
        int asmClasses = 0;
        for (Path classDir : classDirs) {
            if (!Files.isDirectory(classDir)) {
                continue;
            }
            List<Path> files = new ArrayList<Path>();
            try (Stream<Path> walk = Files.walk(classDir)) {
                walk.filter(Files::isRegularFile)
                        .filter(path -> path.toString().endsWith(".class"))
                        .forEach(files::add);
            }
            for (Path file : files) {
                String relative = classDir.relativize(file).toString().replace('\\', '/');
                if (!relative.startsWith(RUNTIME)) {
                    continue;
                }
                write(out.resolve(relative), relocate(Files.readAllBytes(file)));
                ++runtimeClasses;
            }
        }
        for (Path jar : asmJars) {
            if (!Files.isRegularFile(jar)) {
                continue;
            }
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (entry.isDirectory() || !name.startsWith(FROM) || !name.endsWith(".class")) {
                        continue;
                    }
                    write(out.resolve(TO + name.substring(FROM.length())),
                            relocate(readAll(zip.getInputStream(entry))));
                    ++asmClasses;
                }
            }
        }
        finish(runtimeClasses, asmClasses, out.toString());
    }

    private static void relocateJar(Path jar, List<Path> asmJars) throws IOException {
        if (!Files.isRegularFile(jar)) {
            throw new IOException("missing jar: " + jar);
        }
        Path tmp = Files.createTempFile(jar.getParent(), "relocated-", ".jar");
        int runtimeClasses = 0;
        int asmClasses = 0;
        Set<String> written = new HashSet<String>();
        try (ZipFile zip = new ZipFile(jar.toFile());
                ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(tmp))) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                byte[] data = readAll(zip.getInputStream(entry));
                if (!entry.isDirectory() && name.startsWith(RUNTIME) && name.endsWith(".class")) {
                    if (name.startsWith(TO)) {
                        // Already relocated on an earlier pass.
                        ++asmClasses;
                    } else {
                        data = relocate(data);
                        ++runtimeClasses;
                    }
                }
                ZipEntry replacement = new ZipEntry(name);
                if (entry.getTime() != -1L) {
                    replacement.setTime(entry.getTime());
                }
                out.putNextEntry(replacement);
                out.write(data);
                out.closeEntry();
                written.add(name);
            }
            for (Path asmJar : asmJars) {
                if (!Files.isRegularFile(asmJar)) {
                    continue;
                }
                try (ZipFile asmZip = new ZipFile(asmJar.toFile())) {
                    Enumeration<? extends ZipEntry> asmEntries = asmZip.entries();
                    while (asmEntries.hasMoreElements()) {
                        ZipEntry entry = asmEntries.nextElement();
                        String name = entry.getName();
                        if (entry.isDirectory() || !name.startsWith(FROM) || !name.endsWith(".class")) {
                            continue;
                        }
                        String target = TO + name.substring(FROM.length());
                        if (!written.add(target)) {
                            continue;
                        }
                        out.putNextEntry(new ZipEntry(target));
                        out.write(relocate(readAll(asmZip.getInputStream(entry))));
                        out.closeEntry();
                        ++asmClasses;
                    }
                }
            }
        } catch (IOException failure) {
            Files.deleteIfExists(tmp);
            throw failure;
        }
        finish(runtimeClasses, asmClasses, jar.toString());
        Files.move(tmp, jar, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void finish(int runtimeClasses, int asmClasses, String target)
            throws IOException {
        System.out.println("relocated " + runtimeClasses + " runtime classes, "
                + asmClasses + " ASM classes -> " + target);
        if (runtimeClasses == 0) {
            throw new IllegalStateException("no runtime classes found to relocate");
        }
        if (asmClasses == 0) {
            throw new IllegalStateException("no ASM classes found to relocate");
        }
    }

    private static List<Path> split(String value, String separator) {
        List<Path> out = new ArrayList<Path>();
        for (String part : value.split(Pattern.quote(separator))) {
            if (!part.isEmpty()) {
                out.add(Paths.get(part));
            }
        }
        return out;
    }

    private static void write(Path target, byte[] data) throws IOException {
        Files.createDirectories(target.getParent());
        Files.write(target, data);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream source = in; ByteArrayOutputStream sink = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = source.read(buffer)) != -1) {
                sink.write(buffer, 0, read);
            }
            return sink.toByteArray();
        }
    }

    private static byte[] relocate(byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(0);
        reader.accept(new ClassRemapper(writer, REMAPPER), 0);
        return writer.toByteArray();
    }
}
