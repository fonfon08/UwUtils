package xyz.uwutils.runtime;

import net.minecraft.client.Minecraft;

public final class NativeBridge {
    private static volatile boolean started;
    private static volatile boolean booted;

    private NativeBridge() {
    }

    public static native byte[] gcb(Class<?> targetClass);

    public static native int scb(Class<?> targetClass, byte[] bytecode);

    /** Enables the persistent ClassFileLoadHook routed to transformOnLoad. */
    public static native int enableLoadHook(ClassLoader gameLoader, Class<?> hookClass);

    /** True when a class with this internal name is loaded in the JVM. */
    public static native boolean isLoaded(String internalName);

    /**
     * Returns the already-loaded Class for this internal name via JVMTI
     * GetLoadedClasses, bypassing ClassLoader.loadClass. Lunar's Genesis loader
     * refuses loadClass lookups for game classes, so this is the only way to
     * reach classes that were defined before injection.
     */
    public static native Class<?> findLoadedClass(String internalName);

    public static Class<?> findLoadedClassSafe(String internalName) {
        try {
            return findLoadedClass(internalName);
        } catch (Throwable throwable) {
            RuntimeLog.failure("findLoadedClass " + internalName, throwable);
            return null;
        }
    }

    /** Last JVMTI failure recorded by the native bridge; empty when none. */
    public static native String lastError();

    /** SHA-256 hardware identifier computed natively; unavailable in the mod-jar path. */
    public static native String hwid();

    private static native void nativeProgress(int percent, String message);

    /** Last native failure detail, safe when the bridge is not registered. */
    public static String lastNativeError() {
        try {
            String detail = lastError();
            return detail == null ? "" : detail;
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** Reports injector progress; a no-op when the native bridge is not registered. */
    public static void progress(int percent, String message) {
        try {
            nativeProgress(percent, message);
        } catch (Throwable ignored) {
        }
    }

    /** Safe wrappers for JVMTI helpers; unavailable on the mod-jar path. */
    public static boolean isLoadedSafe(String internalName) {
        try {
            return isLoaded(internalName);
        } catch (Throwable throwable) {
            RuntimeLog.failure("isLoaded " + internalName, throwable);
            return false;
        }
    }

    public static boolean enableLoadHookSafe(ClassLoader gameLoader, Class<?> hookClass) {
        try {
            return enableLoadHook(gameLoader, hookClass) == 0;
        } catch (Throwable throwable) {
            RuntimeLog.failure("enableLoadHook", throwable);
            return false;
        }
    }

    public static synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        RuntimeLog.info("NativeBridge.start requested");
        try {
            final Minecraft mc = Minecraft.getMinecraft();
            if (mc == null) {
                progress(97, "Waiting for the Minecraft instance");
                startWaiter();
            } else if (mc.isCallingFromMinecraftThread()) {
                progress(98, "Starting runtime bootstrap");
                boot();
            } else {
                progress(97, "Scheduling runtime bootstrap");
                mc.addScheduledTask(new Runnable() {
                    @Override
                    public void run() {
                        boot();
                    }
                });
            }
        } catch (Throwable throwable) {
            RuntimeLog.failure("schedule runtime bootstrap", throwable);
            progress(-1, "Failed to schedule runtime bootstrap");
        }
    }

    private static void startWaiter() {
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                for (int attempt = 0; attempt < 600; ++attempt) {
                    final Minecraft mc = Minecraft.getMinecraft();
                    if (mc != null) {
                        progress(97, "Scheduling runtime bootstrap");
                        mc.addScheduledTask(new Runnable() {
                            @Override
                            public void run() {
                                boot();
                            }
                        });
                        return;
                    }
                    try {
                        Thread.sleep(100L);
                    } catch (InterruptedException interrupted) {
                        return;
                    }
                }
                RuntimeLog.info("Minecraft instance was not available within 60 seconds");
                progress(-1, "Minecraft instance was not available");
            }
        }, "UwUtils bootstrap");
        thread.setDaemon(true);
        thread.start();
    }

    private static void boot() {
        if (booted) {
            return;
        }
        booted = true;
        progress(90, "Initializing runtime");
        try {
            RuntimeBootstrap.boot();
            progress(100, "Injection complete");
        } catch (Throwable throwable) {
            RuntimeLog.failure("runtime bootstrap", throwable);
            String detail = throwable.getClass().getSimpleName();
            if (throwable.getMessage() != null && throwable.getMessage().length() > 0) {
                detail = detail + ": " + throwable.getMessage();
            }
            progress(-1, "Runtime bootstrap failed: " + detail);
        }
    }
}
