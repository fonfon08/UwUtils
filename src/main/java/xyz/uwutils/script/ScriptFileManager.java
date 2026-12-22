package xyz.uwutils.script;

import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Compiles scripts entirely in memory. Class outputs stay in byte arrays and
 * payload classes are served from the injected class loader, so the compiler
 * never touches a temp directory.
 */
final class ScriptFileManager extends ForwardingJavaFileManager<StandardJavaFileManager> {
    static final class Output extends SimpleJavaFileObject {
        final String name;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        Output(String name) {
            super(URI.create("mem:///" + name.replace('.', '/') + Kind.CLASS.extension), Kind.CLASS);
            this.name = name;
        }

        @Override
        public OutputStream openOutputStream() {
            return bytes;
        }
    }

    static final class Input extends SimpleJavaFileObject {
        final String name;
        final byte[] data;

        Input(String name, byte[] data) {
            super(URI.create("mem:///" + name.replace('.', '/') + Kind.CLASS.extension), Kind.CLASS);
            this.name = name;
            this.data = data;
        }

        @Override
        public InputStream openInputStream() {
            return new ByteArrayInputStream(data);
        }
    }

    private final ClassLoader resourceLoader;
    private final Map<String, Output> outputs = new LinkedHashMap<String, Output>();

    ScriptFileManager(StandardJavaFileManager delegate, ClassLoader resourceLoader) {
        super(delegate);
        this.resourceLoader = resourceLoader;
    }

    Map<String, byte[]> classBytes() {
        Map<String, byte[]> result = new LinkedHashMap<String, byte[]>();
        for (Map.Entry<String, Output> entry : outputs.entrySet()) {
            result.put(entry.getKey(), entry.getValue().bytes.toByteArray());
        }
        return result;
    }

    @Override
    public JavaFileObject getJavaFileForOutput(Location location, String className,
                                               JavaFileObject.Kind kind, FileObject sibling) {
        Output output = new Output(className);
        outputs.put(className, output);
        return output;
    }

    @Override
    public Iterable<JavaFileObject> list(Location location, String packageName,
                                         Set<JavaFileObject.Kind> kinds, boolean recurse) throws IOException {
        List<JavaFileObject> result = new ArrayList<JavaFileObject>();
        Set<String> seen = new LinkedHashSet<String>();
        for (JavaFileObject file : super.list(location, packageName, kinds, recurse)) {
            result.add(file);
            try {
                String binary = super.inferBinaryName(location, file);
                if (binary != null) {
                    seen.add(binary);
                }
            } catch (RuntimeException ignored) {
            }
        }
        if (kinds.contains(JavaFileObject.Kind.CLASS) && resourceLoader != null) {
            for (String className : loaderClassNames()) {
                if (!inPackage(className, packageName, recurse) || seen.contains(className)) {
                    continue;
                }
                byte[] data = classBytes(className);
                if (data == null) {
                    continue;
                }
                seen.add(className);
                result.add(new Input(className, data));
            }
        }
        return result;
    }

    @Override
    public String inferBinaryName(Location location, JavaFileObject file) {
        if (file instanceof Input) {
            return ((Input) file).name;
        }
        if (file instanceof Output) {
            return ((Output) file).name;
        }
        return super.inferBinaryName(location, file);
    }

    private byte[] classBytes(String className) {
        InputStream stream = resourceLoader.getResourceAsStream(className.replace('.', '/') + ".class");
        if (stream == null) {
            return null;
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = stream.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (IOException exception) {
            return null;
        } finally {
            try {
                stream.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** Injected memory loaders publish their class index; normal loaders rely on the classpath. */
    private Collection<String> loaderClassNames() {
        try {
            Method method = resourceLoader.getClass().getMethod("classNames");
            if (!method.isAccessible()) {
                method.setAccessible(true);
            }
            Object value = method.invoke(resourceLoader);
            if (value instanceof Collection) {
                List<String> names = new ArrayList<String>();
                for (Object item : (Collection<?>) value) {
                    if (item instanceof String) {
                        names.add((String) item);
                    }
                }
                return names;
            }
        } catch (Throwable ignored) {
        }
        return new ArrayList<String>();
    }

    private static boolean inPackage(String className, String packageName, boolean recurse) {
        int dot = className.lastIndexOf('.');
        String actual = dot < 0 ? "" : className.substring(0, dot);
        if (actual.equals(packageName)) {
            return true;
        }
        if (!recurse) {
            return false;
        }
        return packageName.isEmpty() || actual.startsWith(packageName + ".");
    }
}
