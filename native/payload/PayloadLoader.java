import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Loads the UwUtils payload JAR directly from memory. Defined by the native
 * bootstrap with the bootstrap class loader. When the game's class loader is
 * a URLClassLoader (Forge LaunchClassLoader and most launchers), a memory URL
 * is appended to it so game classes redefined by the runtime transformer can
 * resolve xyz.uwutils hook classes through their own defining loader. If
 * that is not possible, install() returns a child loader parented to the game
 * loader instead.
 */
public final class PayloadLoader {

    private PayloadLoader() {
    }

    public static ClassLoader install(byte[] jar, ClassLoader gameLoader) throws Exception {
        if (jar == null || jar.length == 0) {
            throw new IOException("empty payload");
        }
        Map<String, byte[]> entries = new HashMap<String, byte[]>();
        ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(jar));
        byte[] buffer = new byte[8192];
        try {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    if (out.size() > 64 * 1024 * 1024) {
                        throw new IOException("payload entry too large: " + name);
                    }
                }
                entries.put(name, out.toByteArray());
            }
        } finally {
            zip.close();
        }
        if (!entries.containsKey("xyz/uwutils/runtime/NativeBridge.class")) {
            throw new IOException("payload is missing the runtime bridge");
        }
        String namespace = detectNamespace(gameLoader);
        if (namespace == null) {
            throw new IOException("unsupported minecraft runtime: no 1.8.9 namespace");
        }
        System.setProperty("uwutils.namespace", namespace);
        System.setProperty("uwutils.version", "1.8.9");
        boolean forge = loadClass(gameLoader,
                "net.minecraftforge.common.MinecraftForge") != null;
        System.setProperty("uwutils.forge", forge ? "true" : "false");
        boolean remap = "official".equals(namespace) || "named".equals(namespace)
                || "cmpack".equals(namespace);
        if (remap) {
            String resource = "cmpack".equals(namespace)
                    ? "xyz/uwutils/runtime/mappings-cmpack.txt" : MAPPINGS_RESOURCE;
            byte[] mappingBytes = entries.get(resource);
            if (mappingBytes == null) {
                throw new IOException("missing runtime mappings resource");
            }
            applyNamespaceRemap(entries, mappingBytes, namespace);
        }
        if (forge) {
            stripForgeStubs(entries);
        }
        MemoryURLStreamHandler handler = new MemoryURLStreamHandler(entries);
        if (gameLoader instanceof URLClassLoader) {
            try {
                URL root = new URL(null, "uwutils-mem:/", handler);
                if (addUrl(gameLoader, root)) {
                    Thread.currentThread().setContextClassLoader(gameLoader);
                    return gameLoader;
                }
            } catch (MalformedURLException ignored) {
                // Fall through to the child loader below.
            }
        }
        MemoryLoader loader = new MemoryLoader(entries, gameLoader, handler);
        Thread.currentThread().setContextClassLoader(loader);
        return loader;
    }

    private static boolean addUrl(ClassLoader loader, URL url) {
        try {
            Method method = loader.getClass().getMethod("addURL", URL.class);
            method.invoke(loader, url);
            return true;
        } catch (Throwable ignored) {
            // Try the protected URLClassLoader method next.
        }
        try {
            Method method = URLClassLoader.class.getDeclaredMethod("addURL", URL.class);
            method.setAccessible(true);
            method.invoke(loader, url);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static final String MAPPINGS_RESOURCE =
            "xyz/uwutils/runtime/mappings-1.8.9.txt";

    /**
     * Picks the namespace the game is actually running. Vanilla/notch 1.8.9
     * keeps the official names, so {@code ave} resolves. Forge 1.8.9
     * deobfuscates classes but keeps SRG member names, so
     * {@code net.minecraft.client.Minecraft} resolves and carries {@code func_*}
     * methods. Lunar Client bakes MCP/named members on the same class names:
     * {@code Minecraft} exists with {@code clickMouse}/{@code runTick} and no
     * SRG member names. Anything else fails closed instead of defining classes
     * whose references will not link.
     */
    private static String detectNamespace(ClassLoader gameLoader) {
        // Forge 1.8.9 also serves raw jar entries under notch names (ave) from
        // the vanilla jar through its LaunchClassLoader. That copy is not the
        // class the game runs, so the named class must be probed first.
        Class<?> minecraft = loadClass(gameLoader, "net.minecraft.client.Minecraft");
        if (minecraft != null) {
            boolean srg = false;
            boolean named = false;
            try {
                Method[] methods = minecraft.getDeclaredMethods();
                for (int i = 0; i < methods.length; i++) {
                    String name = methods[i].getName();
                    if (name.startsWith("func_")) {
                        srg = true;
                    } else if (name.equals("clickMouse")
                            || name.equals("rightClickMouse")
                            || name.equals("runTick")) {
                        named = true;
                    }
                }
            } catch (Throwable ignored) {
                // Fall through to fail closed.
            }
            if (named) {
                return "named";
            }
            if (srg) {
                return "srg";
            }
            if (loadClass(gameLoader, "com.lunarclient.ApiUtils") != null) {
                return "named";
            }
        }
        if (loadClass(gameLoader, "ave") != null) {
            return "official";
        }
        // CMPack 1.8.9 ships the whole game under two-to-four character
        // obfuscated names with SRG-like members remapped per class: the
        // Minecraft class itself is iE, and neither the MCP class name nor the
        // notch name resolves. Confirm the shape before declaring the table.
        Class<?> cmpack = loadClass(gameLoader, "iE");
        if (cmpack != null
                && cmpack.getDeclaredFields().length >= 40
                && cmpack.getDeclaredMethods().length >= 30) {
            return "cmpack";
        }
        return null;
    }

    private static Class<?> loadClass(ClassLoader gameLoader, String name) {
        ClassLoader[] chain = new ClassLoader[] {
                gameLoader,
                Thread.currentThread().getContextClassLoader(),
                ClassLoader.getSystemClassLoader() };
        for (int i = 0; i < chain.length; i++) {
            ClassLoader loader = chain[i];
            if (loader == null) {
                continue;
            }
            try {
                return Class.forName(name, false, loader);
            } catch (Throwable ignored) {
                // Try the next loader in the chain.
            }
        }
        return null;
    }

    private static void stripForgeStubs(Map<String, byte[]> entries) {
        ArrayList<String> drop = new ArrayList<String>();
        for (String name : entries.keySet()) {
            if (name.startsWith("net/minecraftforge/")) {
                drop.add(name);
            }
        }
        for (int i = 0; i < drop.size(); i++) {
            entries.remove(drop.get(i));
        }
    }

    /**
     * Rewrites every payload class from the SRG namespace the jar is built in
     * to the official (notch), named (MCP) or CMPack namespace the running
     * game uses, before the loader map is handed to a class loader.
     */
    private static void applyNamespaceRemap(Map<String, byte[]> entries,
            byte[] mappingBytes, String namespace) throws IOException {
        // CMPack tables carry the obfuscated names in both right-hand columns.
        boolean official = !"named".equals(namespace);
        Map<String, String> classes = new HashMap<String, String>();
        Map<String, String> members = new HashMap<String, String>();
        Map<String, String> names = new HashMap<String, String>();
        Map<String, List<String>> supers = new HashMap<String, List<String>>();
        parseMappings(mappingBytes, official, classes, members, names, supers);
        // Parent chains let an inherited member resolve through the payload's
        // own superclasses (and then the mapped game hierarchy) instead of
        // being missed by the exact owner key.
        Map<String, List<String>> hierarchy = new HashMap<String, List<String>>();
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            if (!entry.getKey().endsWith(".class")) {
                continue;
            }
            String[] header = readClassHeader(entry.getValue());
            if (header == null) {
                continue;
            }
            ArrayList<String> parents = new ArrayList<String>();
            for (int i = 1; i < header.length; i++) {
                if (header[i] != null) {
                    parents.add(header[i]);
                }
            }
            hierarchy.put(header[0], parents);
        }
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            if (!entry.getKey().endsWith(".class")) {
                continue;
            }
            entry.setValue(remapClass(entry.getValue(), classes, members, names,
                    supers, hierarchy));
        }
    }

    private static void parseMappings(byte[] mappingBytes, boolean official,
            Map<String, String> classes, Map<String, String> members,
            Map<String, String> names, Map<String, List<String>> supers)
            throws IOException {
        String text = new String(mappingBytes, "UTF-8");
        int start = 0;
        int length = text.length();
        while (start < length) {
            int end = text.indexOf('\n', start);
            if (end < 0) {
                end = length;
            }
            int lineEnd = end;
            if (lineEnd > start && text.charAt(lineEnd - 1) == '\r') {
                lineEnd--;
            }
            if (lineEnd > start) {
                String line = text.substring(start, lineEnd);
                char kind = line.charAt(0);
                String[] parts = split(line);
                if (kind == 'C' && parts.length == 4) {
                    classes.put(parts[1], official ? parts[2] : parts[3]);
                } else if ((kind == 'M' || kind == 'O') && parts.length == 6) {
                    members.put(parts[1] + "|" + parts[2] + "|" + parts[3],
                            official ? parts[4] : parts[5]);
                } else if (kind == 'N' && parts.length == 4) {
                    names.put(parts[1], official ? parts[2] : parts[3]);
                } else if (kind == 'S' && parts.length == 3) {
                    List<String> parents = supers.get(parts[1]);
                    if (parents == null) {
                        parents = new ArrayList<String>();
                        supers.put(parts[1], parents);
                    }
                    if (!parents.contains(parts[2])) {
                        parents.add(parts[2]);
                    }
                }
            }
            start = end + 1;
        }
    }

    private static String[] split(String line) {
        int count = 1;
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) == ' ') {
                count++;
            }
        }
        String[] out = new String[count];
        int index = 0;
        int start = 0;
        for (int i = 0; i <= line.length(); i++) {
            if (i == line.length() || line.charAt(i) == ' ') {
                out[index++] = line.substring(start, i);
                start = i + 1;
            }
        }
        return out;
    }

    private static byte[] remapClass(byte[] in, Map<String, String> classes,
            Map<String, String> members, Map<String, String> names,
            Map<String, List<String>> supers, Map<String, List<String>> hierarchy)
            throws IOException {
        if (in.length < 10 || (in[0] & 0xFF) != 0xCA || (in[1] & 0xFF) != 0xFE) {
            return in;
        }
        int minor = u2(in, 4);
        int major = u2(in, 6);
        int cpCount = u2(in, 8);
        ArrayList<Integer> tags = new ArrayList<Integer>();
        ArrayList<byte[]> utfs = new ArrayList<byte[]>();
        ArrayList<int[]> refs = new ArrayList<int[]>();
        ArrayList<byte[]> raws = new ArrayList<byte[]>();
        int p = 10;
        int i = 1;
        while (i < cpCount) {
            int tag = in[p++] & 0xFF;
            tags.add(Integer.valueOf(tag));
            utfs.add(null);
            refs.add(null);
            raws.add(null);
            int slot = tags.size() - 1;
            if (tag == 1) {
                int len = u2(in, p);
                p += 2;
                byte[] value = new byte[len];
                System.arraycopy(in, p, value, 0, len);
                p += len;
                utfs.set(slot, value);
            } else if (tag == 3 || tag == 4) {
                byte[] value = new byte[4];
                System.arraycopy(in, p, value, 0, 4);
                p += 4;
                raws.set(slot, value);
            } else if (tag == 5 || tag == 6) {
                byte[] value = new byte[8];
                System.arraycopy(in, p, value, 0, 8);
                p += 8;
                raws.set(slot, value);
            } else if (tag == 7 || tag == 8 || tag == 16) {
                int a = u2(in, p);
                p += 2;
                refs.set(slot, new int[] { a, 0 });
            } else if (tag == 9 || tag == 10 || tag == 11 || tag == 12 || tag == 18) {
                int a = u2(in, p);
                int b = u2(in, p + 2);
                p += 4;
                refs.set(slot, new int[] { a, b });
            } else if (tag == 15) {
                int a = in[p] & 0xFF;
                int b = u2(in, p + 1);
                p += 3;
                refs.set(slot, new int[] { a, b });
            } else {
                throw new IOException("unsupported constant pool tag " + tag);
            }
            if (tag == 5 || tag == 6) {
                tags.add(Integer.valueOf(0));
                utfs.add(null);
                refs.add(null);
                raws.add(null);
                i += 2;
            } else {
                i += 1;
            }
        }

        ArrayList<String> orig = new ArrayList<String>();
        for (int k = 0; k < utfs.size(); k++) {
            orig.add(utfs.get(k) == null ? null
                    : new String(utfs.get(k), "ISO-8859-1"));
        }
        int originalSize = tags.size();
        int structureStart = p;
        int thisClassIndex = u2(in, structureStart + 2);
        int[] thisClassEntry = refs.get(thisClassIndex - 1);
        String thisClassName = orig.get(thisClassEntry[0] - 1);

        // The transform rule engines compare against SRG method and field
        // descriptors held as string constants. Point those constants at
        // untouched copies before Pass A rewrites the shared class entries.
        boolean preserveStrings = thisClassName.equals(
                "xyz/uwutils/runtime/RuntimeTransformer")
                || thisClassName.equals(
                "xyz/uwutils/runtime/RuntimeDriver");
        if (preserveStrings) {
            HashMap<Integer, Integer> stringCopies = new HashMap<Integer, Integer>();
            for (int k = 0; k < originalSize; k++) {
                if (tags.get(k).intValue() != 8) {
                    continue;
                }
                int[] ref = refs.get(k);
                int originalIndex = ref[0];
                Integer copy = stringCopies.get(Integer.valueOf(originalIndex));
                if (copy == null) {
                    copy = Integer.valueOf(appendUtf(tags, utfs, refs, raws,
                            orig.get(originalIndex - 1)));
                    stringCopies.put(Integer.valueOf(originalIndex), copy);
                }
                ref[0] = copy.intValue();
            }
        }

        // Pass A: class names and descriptors (and signatures) carry class
        // references; every occurrence is rewritten the same way, so shared
        // Utf8 entries can be rewritten in place.
        for (int k = 0; k < originalSize; k++) {
            if (tags.get(k).intValue() != 1) {
                continue;
            }
            String value = orig.get(k);
            String replaced = remapUtf(value, classes);
            if (!replaced.equals(value)) {
                utfs.set(k, replaced.getBytes("ISO-8859-1"));
            }
        }

        // Pass B: member references. SRG member names are not globally unique,
        // so the lookup is owner-qualified and each rewritten reference gets a
        // dedicated name Utf8 / NameAndType so shared entries are never
        // corrupted.
        Map<String, Integer> natCache = new HashMap<String, Integer>();
        for (int k = 0; k < originalSize; k++) {
            int tag = tags.get(k).intValue();
            if (tag != 9 && tag != 10 && tag != 11) {
                continue;
            }
            int[] ref = refs.get(k);
            int classIndex = ref[0];
            int natIndex = ref[1];
            int[] classEntry = refs.get(classIndex - 1);
            int[] natEntry = refs.get(natIndex - 1);
            if (classEntry == null || natEntry == null) {
                continue;
            }
            int ownerNameIndex = classEntry[0];
            int natNameIndex = natEntry[0];
            int natDescIndex = natEntry[1];
            String owner = orig.get(ownerNameIndex - 1);
            String name = orig.get(natNameIndex - 1);
            String desc = orig.get(natDescIndex - 1);
            String official = resolveMember(owner, name, desc, classes,
                    members, names, supers, hierarchy);
            if (official == null) {
                continue;
            }
            String cacheKey = official + "|" + natDescIndex;
            Integer newNat = natCache.get(cacheKey);
            if (newNat == null) {
                int newNameIndex = appendUtf(tags, utfs, refs, raws, official);
                newNat = Integer.valueOf(appendNat(tags, utfs, refs, raws,
                        newNameIndex, natDescIndex));
                natCache.put(cacheKey, newNat);
            }
            refs.set(k, new int[] { classIndex, newNat.intValue() });
        }

        // Pass C: members declared by the payload that override game methods
        // (O rows, keyed by the payload class itself, or an inherited match
        // found by walking the payload/game hierarchy). The descriptor is
        // already official after Pass A, so only the name index changes.
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(in, structureStart, 6);
        p = structureStart + 6;
        int interfaceCount = u2(in, p);
        writeU2(body, interfaceCount);
        p += 2;
        for (int n = 0; n < interfaceCount; n++) {
            body.write(in, p, 2);
            p += 2;
        }
        p = copyMembers(in, p, body, orig, members, thisClassName, classes,
                names, hierarchy, supers, tags, utfs, refs, raws, false);
        p = copyMembers(in, p, body, orig, members, thisClassName, classes,
                names, hierarchy, supers, tags, utfs, refs, raws, true);
        int attributeCount = u2(in, p);
        writeU2(body, attributeCount);
        p += 2;
        for (int n = 0; n < attributeCount; n++) {
            int nameIndex = u2(in, p);
            long attrLength = u4(in, p + 2);
            p += 6;
            writeU2(body, nameIndex);
            writeU4(body, (int) attrLength);
            body.write(in, p, (int) attrLength);
            p += (int) attrLength;
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length + 512);
        writeU4(out, 0xCAFEBABE);
        writeU2(out, minor);
        writeU2(out, major);
        writeU2(out, tags.size() + 1);
        for (int k = 0; k < tags.size(); k++) {
            int tag = tags.get(k).intValue();
            if (tag == 0) {
                continue;
            }
            out.write(tag);
            if (tag == 1) {
                byte[] value = utfs.get(k);
                writeU2(out, value.length);
                out.write(value, 0, value.length);
            } else if (tag == 3 || tag == 4 || tag == 5 || tag == 6) {
                byte[] value = raws.get(k);
                out.write(value, 0, value.length);
            } else if (tag == 7 || tag == 8 || tag == 16) {
                writeU2(out, refs.get(k)[0]);
            } else if (tag == 9 || tag == 10 || tag == 11 || tag == 12 || tag == 18) {
                writeU2(out, refs.get(k)[0]);
                writeU2(out, refs.get(k)[1]);
            } else if (tag == 15) {
                out.write(refs.get(k)[0]);
                writeU2(out, refs.get(k)[1]);
            }
        }
        byte[] tail = body.toByteArray();
        out.write(tail, 0, tail.length);
        return out.toByteArray();
    }

    private static int copyMembers(byte[] in, int p, ByteArrayOutputStream body,
            ArrayList<String> orig, Map<String, String> members,
            String thisClassName, Map<String, String> classes,
            Map<String, String> names, Map<String, List<String>> hierarchy,
            Map<String, List<String>> supers, ArrayList<Integer> tags,
            ArrayList<byte[]> utfs, ArrayList<int[]> refs,
            ArrayList<byte[]> raws, boolean methods)
            throws IOException {
        int count = u2(in, p);
        writeU2(body, count);
        p += 2;
        for (int n = 0; n < count; n++) {
            int access = u2(in, p);
            int nameIndex = u2(in, p + 2);
            int descIndex = u2(in, p + 4);
            int attrCount = u2(in, p + 6);
            p += 8;
            String name = orig.get(nameIndex - 1);
            String desc = orig.get(descIndex - 1);
            String official = members.get(thisClassName + "|" + name + "|" + desc);
            if (official == null && methods && !name.startsWith("<")) {
                official = resolveMember(thisClassName, name, desc, classes,
                        members, names, supers, hierarchy);
            }
            if (official != null) {
                nameIndex = appendUtf(tags, utfs, refs, raws, official);
            }
            writeU2(body, access);
            writeU2(body, nameIndex);
            writeU2(body, descIndex);
            writeU2(body, attrCount);
            for (int a = 0; a < attrCount; a++) {
                int attrName = u2(in, p);
                long attrLength = u4(in, p + 2);
                p += 6;
                writeU2(body, attrName);
                writeU4(body, (int) attrLength);
                body.write(in, p, (int) attrLength);
                p += (int) attrLength;
            }
        }
        return p;
    }

    private static boolean isGameOwner(String owner, Map<String, String> classes) {
        return classes.containsKey(owner) || owner.startsWith("net/minecraft/");
    }

    /**
     * Resolves a member reference against the referenced owner and every
     * supertype reachable from it. Payload classes must walk through their
     * game superclass/interface chain; javac emits inherited member refs with
     * the subclass as owner.
     */
    private static String resolveMember(String owner, String name, String desc,
            Map<String, String> classes, Map<String, String> members,
            Map<String, String> names, Map<String, List<String>> supers,
            Map<String, List<String>> hierarchy) {
        if (name.equals("<init>") || name.equals("<clinit>")) {
            return null;
        }
        ArrayList<String> queue = new ArrayList<String>();
        HashSet<String> seen = new HashSet<String>();
        queue.add(owner);
        for (int qi = 0; qi < queue.size(); qi++) {
            String candidate = queue.get(qi);
            if (candidate == null || !seen.add(candidate)) {
                continue;
            }
            String hit = members.get(candidate + "|" + name + "|" + desc);
            if (hit != null) {
                return hit;
            }
            List<String> payloadParents = hierarchy.get(candidate);
            if (payloadParents != null) {
                for (int i = 0; i < payloadParents.size(); i++) {
                    queue.add(payloadParents.get(i));
                }
            }
            List<String> mappedParents = supers.get(candidate);
            if (mappedParents != null) {
                for (int i = 0; i < mappedParents.size(); i++) {
                    queue.add(mappedParents.get(i));
                }
            }
        }
        if (isGameOwner(owner, classes)) {
            return names.get(name);
        }
        return null;
    }

    /**
     * Reads only the class name and its superclass/interface names from a
     * class file, before any rewriting.
     */
    private static String[] readClassHeader(byte[] in) {
        try {
            if (in == null || in.length < 10
                    || (in[0] & 0xFF) != 0xCA || (in[1] & 0xFF) != 0xFE) {
                return null;
            }
            int cpCount = u2(in, 8);
            String[] utf = new String[cpCount];
            int[] classRef = new int[cpCount];
            int p = 10;
            int i = 1;
            while (i < cpCount) {
                int tag = in[p++] & 0xFF;
                if (tag == 1) {
                    int len = u2(in, p);
                    p += 2;
                    utf[i] = new String(in, p, len, "ISO-8859-1");
                    p += len;
                } else if (tag == 3 || tag == 4) {
                    p += 4;
                } else if (tag == 5 || tag == 6) {
                    p += 8;
                    i += 2;
                    continue;
                } else if (tag == 7) {
                    classRef[i] = u2(in, p);
                    p += 2;
                } else if (tag == 8 || tag == 16 || tag == 19 || tag == 20) {
                    p += 2;
                } else if (tag == 9 || tag == 10 || tag == 11 || tag == 12
                        || tag == 18) {
                    p += 4;
                } else if (tag == 15) {
                    p += 3;
                } else {
                    return null;
                }
                i++;
            }
            p += 2; // access_flags
            int thisIndex = u2(in, p);
            int superIndex = u2(in, p + 2);
            int interfaceCount = u2(in, p + 4);
            p += 6;
            String name = thisIndex > 0 && thisIndex < cpCount
                    ? utf[classRef[thisIndex]] : null;
            if (name == null) {
                return null;
            }
            String[] result = new String[2 + interfaceCount];
            result[0] = name;
            result[1] = superIndex > 0 && superIndex < cpCount
                    ? utf[classRef[superIndex]] : null;
            for (int n = 0; n < interfaceCount; n++) {
                int interfaceIndex = u2(in, p + n * 2);
                result[2 + n] = interfaceIndex > 0 && interfaceIndex < cpCount
                        ? utf[classRef[interfaceIndex]] : null;
            }
            return result;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String remapUtf(String value, Map<String, String> classes) {
        if (value == null || value.indexOf("net/minecraft/") < 0) {
            return value;
        }
        String direct = classes.get(value);
        if (direct != null) {
            return direct;
        }
        StringBuilder out = new StringBuilder(value.length());
        int i = 0;
        while (i < value.length()) {
            int at = value.indexOf("net/minecraft/", i);
            if (at < 0) {
                out.append(value, i, value.length());
                break;
            }
            out.append(value, i, at);
            int end = at;
            while (end < value.length()) {
                char c = value.charAt(end);
                if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || (c >= '0' && c <= '9') || c == '/' || c == '$'
                        || c == '_') {
                    end++;
                } else {
                    break;
                }
            }
            String name = value.substring(at, end);
            String replaced = classes.get(name);
            out.append(replaced != null ? replaced : name);
            i = end;
        }
        return out.toString();
    }

    private static int appendUtf(ArrayList<Integer> tags, ArrayList<byte[]> utfs,
            ArrayList<int[]> refs, ArrayList<byte[]> raws, String value)
            throws IOException {
        int index = tags.size() + 1;
        tags.add(Integer.valueOf(1));
        utfs.add(value.getBytes("ISO-8859-1"));
        refs.add(null);
        raws.add(null);
        return index;
    }

    private static int appendNat(ArrayList<Integer> tags, ArrayList<byte[]> utfs,
            ArrayList<int[]> refs, ArrayList<byte[]> raws, int nameIndex,
            int descIndex) {
        int index = tags.size() + 1;
        tags.add(Integer.valueOf(12));
        utfs.add(null);
        refs.add(new int[] { nameIndex, descIndex });
        raws.add(null);
        return index;
    }

    private static int u2(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 8) | (data[offset + 1] & 0xFF);
    }

    private static long u4(byte[] data, int offset) {
        return ((long) (data[offset] & 0xFF) << 24)
                | ((long) (data[offset + 1] & 0xFF) << 16)
                | ((long) (data[offset + 2] & 0xFF) << 8)
                | (long) (data[offset + 3] & 0xFF);
    }

    private static void writeU2(ByteArrayOutputStream out, int value) {
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    private static void writeU4(ByteArrayOutputStream out, int value) {
        out.write((value >>> 24) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    static final class MemoryLoader extends ClassLoader {
        private final Map<String, byte[]> entries;
        private final MemoryURLStreamHandler handler;

        MemoryLoader(Map<String, byte[]> entries, ClassLoader parent,
                MemoryURLStreamHandler handler) {
            super(parent);
            this.entries = entries;
            this.handler = handler;
        }

        public Collection<String> classNames() {
            Collection<String> names = new ArrayList<String>();
            for (String entry : entries.keySet()) {
                if (entry.endsWith(".class") && !entry.startsWith("META-INF/")) {
                    names.add(entry.substring(0, entry.length() - 6).replace('/', '.'));
                }
            }
            return names;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] data = entries.get(name.replace('.', '/') + ".class");
            if (data == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, data, 0, data.length);
        }

        @Override
        protected URL findResource(String name) {
            if (!entries.containsKey(name)) {
                return null;
            }
            try {
                return new URL(null, "uwutils-mem:/" + name, handler);
            } catch (MalformedURLException exception) {
                return null;
            }
        }

        @Override
        protected Enumeration<URL> findResources(String name) {
            URL url = findResource(name);
            if (url == null) {
                return Collections.enumeration(Collections.<URL>emptyList());
            }
            return Collections.enumeration(Collections.singletonList(url));
        }
    }

    static final class MemoryURLStreamHandler extends URLStreamHandler {
        private final Map<String, byte[]> entries;

        MemoryURLStreamHandler(Map<String, byte[]> entries) {
            this.entries = entries;
        }

        private static String normalize(String path) {
            String value = path == null ? "" : path;
            while (value.startsWith("/")) {
                value = value.substring(1);
            }
            return value;
        }

        @Override
        protected URLConnection openConnection(URL url) throws IOException {
            String path = normalize(url.getPath());
            byte[] data = entries.get(path);
            if (data == null) {
                throw new FileNotFoundException(path);
            }
            return new MemoryURLConnection(url, data);
        }

        @Override
        protected int hashCode(URL url) {
            return url.toExternalForm().hashCode();
        }

        @Override
        protected boolean equals(URL first, URL second) {
            return first.toExternalForm().equals(second.toExternalForm());
        }

        @Override
        protected boolean sameFile(URL first, URL second) {
            return equals(first, second);
        }

        @Override
        protected boolean hostsEqual(URL first, URL second) {
            return true;
        }
    }

    static final class MemoryURLConnection extends URLConnection {
        private final byte[] data;

        MemoryURLConnection(URL url, byte[] data) {
            super(url);
            this.data = data;
        }

        @Override
        public void connect() {
            connected = true;
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(data);
        }

        @Override
        public int getContentLength() {
            return data.length;
        }

        @Override
        public long getContentLengthLong() {
            return data.length;
        }
    }
}
