package xyz.uwutils.runtime;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Loader and resolver for the Lunar Mapping Project index embedded in the jar.
 * Maps Lunar Client's ProGuard-obfuscated class, field and method names to the
 * project's named (MCP-style) namespace and back. Descriptors are translated
 * through the same class table, so lookups can be done with either namespace.
 * The index is parsed lazily; the common non-Lunar Forge path never pays for it
 * beyond a streaming scan for the Lunar singleton class.
 */
public final class LunarMappings {
    public static final String RESOURCE = "/xyz/uwutils/runtime/lunar.mappings";

    /** One mapped field or method. */
    public static final class Member {
        private final String ownerObfuscated;
        private final String ownerNamed;
        private final String obfuscatedName;
        private final String namedName;
        private final String obfuscatedDescriptor;
        private final String namedDescriptor;

        Member(String ownerObfuscated, String ownerNamed, String obfuscatedName,
                String namedName, String obfuscatedDescriptor, String namedDescriptor) {
            this.ownerObfuscated = ownerObfuscated;
            this.ownerNamed = ownerNamed;
            this.obfuscatedName = obfuscatedName;
            this.namedName = namedName;
            this.obfuscatedDescriptor = obfuscatedDescriptor;
            this.namedDescriptor = namedDescriptor;
        }

        public String ownerObfuscated() {
            return ownerObfuscated;
        }

        public String ownerNamed() {
            return ownerNamed;
        }

        public String obfuscatedName() {
            return obfuscatedName;
        }

        public String namedName() {
            return namedName;
        }

        public String obfuscatedDescriptor() {
            return obfuscatedDescriptor;
        }

        public String namedDescriptor() {
            return namedDescriptor;
        }

        @Override
        public String toString() {
            return ownerNamed + "." + namedName + namedDescriptor
                    + " -> " + ownerObfuscated + "." + obfuscatedName + obfuscatedDescriptor;
        }
    }

    private static final class ClassRow {
        final String obfuscated;
        final String named;
        final Map<String, Member> fieldsByName = new HashMap<String, Member>();
        final Map<String, Member> fieldsByKey = new HashMap<String, Member>();
        final Map<String, Member> fieldsByObfuscatedKey = new HashMap<String, Member>();
        final Map<String, Member> methodsByName = new HashMap<String, Member>();
        final Map<String, Member> methodsByKey = new HashMap<String, Member>();
        final Map<String, Member> methodsByObfuscatedKey = new HashMap<String, Member>();
        final List<Member> members = new ArrayList<Member>();

        ClassRow(String obfuscated, String named) {
            this.obfuscated = obfuscated;
            this.named = named;
        }
    }

    private static final class Index {
        final Map<String, String> namedToObfuscated = new HashMap<String, String>();
        final Map<String, String> obfuscatedToNamed = new HashMap<String, String>();
        final Map<String, ClassRow> byObfuscated = new HashMap<String, ClassRow>();
        final Map<String, ClassRow> byNamed = new HashMap<String, ClassRow>();
        int memberCount;

        static Index load() {
            Index index = new Index();
            long started = System.nanoTime();
            InputStream stream = LunarMappings.class.getResourceAsStream(RESOURCE);
            if (stream == null) {
                RuntimeLog.info("Lunar mapping index missing from jar: " + RESOURCE);
                return index;
            }
            BufferedReader reader = null;
            try {
                reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"), 1 << 16);
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.length() < 3 || line.charAt(0) == '#') {
                        continue;
                    }
                    String[] parts = split(line);
                    if (parts.length < 3) {
                        continue;
                    }
                    if (line.charAt(0) == 'C' && parts.length >= 3) {
                        index.addClass(parts[1], parts[2]);
                    } else if ((line.charAt(0) == 'F' || line.charAt(0) == 'M')
                            && parts.length >= 5) {
                        index.addMember(line.charAt(0) == 'M', parts[1], parts[2],
                                parts[3], parts[4]);
                    }
                }
            } catch (Throwable throwable) {
                RuntimeLog.failure("Lunar mapping index parse", throwable);
            } finally {
                if (reader != null) {
                    try {
                        reader.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
            long millis = (System.nanoTime() - started) / 1000000L;
            RuntimeLog.info("Lunar mapping index loaded: " + index.byObfuscated.size()
                    + " classes, " + index.memberCount + " members in " + millis + " ms");
            return index;
        }

        private void addClass(String obfuscated, String named) {
            if (!namedToObfuscated.containsKey(named)) {
                namedToObfuscated.put(named, obfuscated);
            }
            if (!obfuscatedToNamed.containsKey(obfuscated)) {
                obfuscatedToNamed.put(obfuscated, named);
            }
            if (!byObfuscated.containsKey(obfuscated)) {
                byObfuscated.put(obfuscated, new ClassRow(obfuscated, named));
            }
            if (!byNamed.containsKey(named)) {
                byNamed.put(named, byObfuscated.get(obfuscated));
            }
        }

        private void addMember(boolean method, String ownerObfuscated, String obfuscatedName,
                String namedName, String obfuscatedDescriptor) {
            ClassRow row = byObfuscated.get(ownerObfuscated);
            if (row == null) {
                return;
            }
            String namedDescriptor = translateDescriptor(this, obfuscatedDescriptor, false);
            if (namedDescriptor == null) {
                namedDescriptor = obfuscatedDescriptor;
            }
            Member member = new Member(row.obfuscated, row.named, obfuscatedName, namedName,
                    obfuscatedDescriptor, namedDescriptor);
            row.members.add(member);
            Map<String, Member> byName = method ? row.methodsByName : row.fieldsByName;
            Map<String, Member> byKey = method ? row.methodsByKey : row.fieldsByKey;
            Map<String, Member> byObfuscatedKey = method
                    ? row.methodsByObfuscatedKey : row.fieldsByObfuscatedKey;
            if (!byName.containsKey(namedName)) {
                byName.put(namedName, member);
            }
            byKey.put(key(namedName, namedDescriptor), member);
            byObfuscatedKey.put(key(obfuscatedName, obfuscatedDescriptor), member);
            ++memberCount;
        }
    }

    private static final class Holder {
        static final Index INDEX = Index.load();
    }

    private LunarMappings() {
    }

    private static Index index() {
        return Holder.INDEX;
    }

    private static String[] split(String line) {
        int count = 1;
        for (int i = 0; i < line.length(); ++i) {
            if (line.charAt(i) == '\t') {
                ++count;
            }
        }
        String[] parts = new String[count];
        int start = 0;
        int slot = 0;
        for (int i = 0; i <= line.length(); ++i) {
            if (i == line.length() || line.charAt(i) == '\t') {
                parts[slot++] = line.substring(start, i);
                start = i + 1;
            }
        }
        return parts;
    }

    private static String key(String name, String descriptor) {
        return name + '\u0000' + descriptor;
    }

    private static String normalizeClass(String name) {
        return name.indexOf('.') >= 0 ? name.replace('.', '/') : name;
    }

    private static InputStream openResource() {
        return LunarMappings.class.getResourceAsStream(RESOURCE);
    }

    /** True when the mapping index resource is packaged in the running jar. */
    public static boolean available() {
        return LunarMappings.class.getResource(RESOURCE) != null;
    }

    /** Number of mapped classes and members in the loaded index. */
    public static int classCount() {
        return index().byObfuscated.size();
    }

    public static int memberCount() {
        return index().memberCount;
    }

    /** Force the index parse (used after Lunar detection succeeds). */
    public static void warm() {
        if (available()) {
            index();
        }
    }

    /**
     * Streaming lookup used for Lunar detection without retaining the index.
     * Returns the obfuscated class name for a named class, or null.
     */
    public static String obfuscatedClassFromResource(String named) {
        String wanted = normalizeClass(named);
        InputStream stream = openResource();
        if (stream == null) {
            return null;
        }
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"), 1 << 16);
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.length() < 3 || line.charAt(0) != 'C' || line.charAt(1) != '\t') {
                    continue;
                }
                int first = 2;
                int middle = line.indexOf('\t', first);
                if (middle < 0) {
                    continue;
                }
                int end = line.indexOf('\t', middle + 1);
                String candidate = end < 0 ? line.substring(middle + 1)
                        : line.substring(middle + 1, end);
                if (candidate.equals(wanted)) {
                    return line.substring(first, middle);
                }
            }
        } catch (Throwable throwable) {
            RuntimeLog.failure("Lunar mapping scan", throwable);
        } finally {
            try {
                reader.close();
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** Obfuscated class name for a named class, or null when unmapped. */
    public static String obfuscatedClass(String named) {
        return index().namedToObfuscated.get(normalizeClass(named));
    }

    /** Named class for an obfuscated class, or null when unmapped. */
    public static String namedClass(String obfuscated) {
        return index().obfuscatedToNamed.get(normalizeClass(obfuscated));
    }

    /** Translated descriptor; unmapped class segments are left unchanged. */
    public static String toObfuscatedDescriptor(String namedDescriptor) {
        return translateDescriptor(index(), namedDescriptor, true);
    }

    /** Translated descriptor; unmapped class segments are left unchanged. */
    public static String toNamedDescriptor(String obfuscatedDescriptor) {
        return translateDescriptor(index(), obfuscatedDescriptor, false);
    }

    private static String translateDescriptor(Index index, String descriptor, boolean toObfuscated) {
        if (descriptor == null) {
            return null;
        }
        Map<String, String> table = toObfuscated
                ? index.namedToObfuscated : index.obfuscatedToNamed;
        StringBuilder out = null;
        int cursor = 0;
        while (true) {
            int type = descriptor.indexOf('L', cursor);
            if (type < 0) {
                break;
            }
            int end = descriptor.indexOf(';', type + 1);
            if (end < 0) {
                break;
            }
            String className = descriptor.substring(type + 1, end);
            String mapped = table.get(className);
            if (mapped != null) {
                if (out == null) {
                    out = new StringBuilder(descriptor.length() + 16);
                }
                out.append(descriptor, cursor, type + 1).append(mapped);
                cursor = end;
            } else {
                if (out != null) {
                    out.append(descriptor, cursor, end);
                }
                cursor = end;
            }
        }
        if (out == null) {
            return descriptor;
        }
        out.append(descriptor, cursor, descriptor.length());
        return out.toString();
    }

    /** Mapped field, looked up by named owner and named field name. */
    public static Member field(String namedOwner, String namedField) {
        ClassRow row = index().byNamed.get(normalizeClass(namedOwner));
        return row == null ? null : row.fieldsByName.get(namedField);
    }

    /** Mapped field, looked up by named owner, named field name and named descriptor. */
    public static Member field(String namedOwner, String namedField, String namedDescriptor) {
        ClassRow row = index().byNamed.get(normalizeClass(namedOwner));
        if (row == null) {
            return null;
        }
        return row.fieldsByKey.get(key(namedField, namedDescriptor));
    }

    /** Mapped method, looked up by named owner and named method name. */
    public static Member method(String namedOwner, String namedMethod) {
        ClassRow row = index().byNamed.get(normalizeClass(namedOwner));
        return row == null ? null : row.methodsByName.get(namedMethod);
    }

    /** Mapped method, looked up by named owner, named method name and named descriptor. */
    public static Member method(String namedOwner, String namedMethod, String namedDescriptor) {
        ClassRow row = index().byNamed.get(normalizeClass(namedOwner));
        if (row == null) {
            return null;
        }
        return row.methodsByKey.get(key(namedMethod, namedDescriptor));
    }

    /** Mapped field, looked up the other way: obfuscated owner/name/descriptor. */
    public static Member namedField(String obfuscatedOwner, String obfuscatedField,
            String obfuscatedDescriptor) {
        ClassRow row = index().byObfuscated.get(normalizeClass(obfuscatedOwner));
        if (row == null) {
            return null;
        }
        if (obfuscatedDescriptor == null) {
            Member byName = null;
            for (Member member : row.members) {
                if (member.obfuscatedName.equals(obfuscatedField)) {
                    byName = member;
                    break;
                }
            }
            return byName;
        }
        return row.fieldsByObfuscatedKey.get(key(obfuscatedField, obfuscatedDescriptor));
    }

    /** Mapped method, looked up the other way: obfuscated owner/name/descriptor. */
    public static Member namedMethod(String obfuscatedOwner, String obfuscatedMethod,
            String obfuscatedDescriptor) {
        ClassRow row = index().byObfuscated.get(normalizeClass(obfuscatedOwner));
        if (row == null) {
            return null;
        }
        if (obfuscatedDescriptor == null) {
            Member byName = null;
            for (Member member : row.members) {
                if (member.obfuscatedName.equals(obfuscatedMethod)) {
                    byName = member;
                    break;
                }
            }
            return byName;
        }
        return row.methodsByObfuscatedKey.get(key(obfuscatedMethod, obfuscatedDescriptor));
    }

    /** All mapped classes in the index as "named -> obfuscated" lines (diagnostics). */
    public static List<String> describeClasses() {
        List<String> lines = new ArrayList<String>();
        for (Map.Entry<String, String> entry : index().namedToObfuscated.entrySet()) {
            lines.add(entry.getKey() + " -> " + entry.getValue());
        }
        Collections.sort(lines);
        return lines;
    }
}
