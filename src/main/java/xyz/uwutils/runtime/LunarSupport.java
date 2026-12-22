package xyz.uwutils.runtime;

/**
 * Lunar Client integration. UwUtils's runtime bytecode targets the Forge
 * 1.8.9 SRG namespace that Lunar's Forge flavour runs on; this class uses the
 * embedded Lunar Mapping Project index to find Lunar's ProGuard-obfuscated
 * client classes under their named identities, detects the client inside the
 * running JVM and offers a namespace-aware class lookup for the runtime bridge.
 */
public final class LunarSupport {
    public static final String LUNAR_CLIENT_CLASS = "com/moonsworth/lunar/client/Lunar";

    private static volatile boolean probed;
    private static volatile boolean detected;
    private static volatile String detectedVia;

    private LunarSupport() {
    }

    /** True after detect() found the Lunar client singleton in the JVM. */
    public static boolean isDetected() {
        return detected;
    }

    /** How the singleton was located: "named", "obfuscated:<name>" or null. */
    public static String detectedVia() {
        return detectedVia;
    }

    /**
     * Loads a class by its named identity, falling back to the mapped
     * obfuscated name through the Lunar index. Returns null when neither loads.
     */
    public static Class<?> resolveClass(String named, ClassLoader loader) {
        String normalized = named.replace('.', '/');
        Class<?> direct = load(normalized.replace('/', '.'), loader);
        if (direct != null) {
            return direct;
        }
        String obfuscated = LunarMappings.obfuscatedClass(normalized);
        if (obfuscated == null) {
            return null;
        }
        return load(obfuscated.replace('/', '.'), loader);
    }

    /** Probes for com.moonsworth.lunar.client.Lunar once per process. */
    public static boolean detect(ClassLoader loader) {
        if (probed) {
            return detected;
        }
        synchronized (LunarSupport.class) {
            if (probed) {
                return detected;
            }
            ClassLoader search = loader != null ? loader : LunarSupport.class.getClassLoader();
            String via = null;
            // Anchors, newest first. Lunar 1.8 v2 ships its bootstrap and state
            // holders directly in the baked bundle under com.moonsworth.lunar.client,
            // the older mapping index names the main class Lunar, and the
            // com.lunarclient package carries the stable API layer.
            String[] anchors = {
                    LUNAR_CLIENT_CLASS,
                    "com/moonsworth/lunar/client/yzupzsqzjhhecr",
                    "com/moonsworth/lunar/client/femmoxkfvbpbve",
                    "com/lunarclient/Constants",
                    "com/lunarclient/ApiUtils",
            };
            for (int i = 0; i < anchors.length && via == null; i++) {
                if (load(anchors[i].replace('/', '.'), search) != null) {
                    via = anchors[i].equals(LUNAR_CLIENT_CLASS) ? "named"
                            : "named:" + anchors[i].substring(anchors[i].lastIndexOf('/') + 1);
                }
            }
            if (via == null) {
                String obfuscated = LunarMappings.obfuscatedClassFromResource(LUNAR_CLIENT_CLASS);
                if (obfuscated != null) {
                    if (load(obfuscated.replace('/', '.'), search) != null) {
                        via = "obfuscated:" + obfuscated;
                    }
                }
            }
            if (via == null) {
                String[] resources = {
                        "com/moonsworth/lunar/client/yzupzsqzjhhecr.class",
                        "com/lunarclient/Constants.class",
                        "com/moonsworth/lunar/client/Lunar.class",
                };
                for (int i = 0; i < resources.length && via == null; i++) {
                    if (search.getResource(resources[i]) != null) {
                        via = "resource:" + resources[i];
                    }
                }
            }
            detected = via != null;
            detectedVia = via;
            if (detected) {
                RuntimeLog.info("Lunar Client detected via " + via + "; loading mapping index");
                LunarMappings.warm();
                RuntimeLog.info("Lunar mapping index ready: " + LunarMappings.classCount()
                        + " classes, " + LunarMappings.memberCount() + " members");
            } else {
                RuntimeLog.info("Lunar Client not present in this JVM; Forge SRG runtime assumed");
            }
            probed = true;
            return detected;
        }
    }

    private static Class<?> load(String binaryName, ClassLoader loader) {
        try {
            return Class.forName(binaryName, false, loader);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
