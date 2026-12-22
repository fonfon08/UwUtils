package xyz.uwutils.runtime;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

/** Temporary live diagnostics for the Lunar screen/input investigation. */
public final class RuntimeDiag {
    private RuntimeDiag() {
    }

    private static String last = "";
    private static long lastLog;

    public static void boot() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            runtimeInfo("boot", mc);
        } catch (Throwable throwable) {
            RuntimeLog.failure("diag boot", throwable);
        }
    }

    public static void guiOpen(GuiScreen before, GuiScreen after) {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            RuntimeLog.info("diag " + className(before) + " -> " + className(after)
                    + " " + state(mc) + " " + webosr());
        } catch (Throwable throwable) {
            RuntimeLog.failure("diag guiOpen", throwable);
        }
    }

    public static void tick() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc == null) {
                return;
            }
            long now = System.currentTimeMillis();
            if (now - lastLog < 250L) {
                return;
            }
            String signature = state(mc) + " " + webosr();
            if (signature.equals(last)) {
                return;
            }
            last = signature;
            lastLog = now;
            RuntimeLog.info("diag " + signature);
        } catch (Throwable throwable) {
            RuntimeLog.failure("diag tick", throwable);
        }
    }

    private static void runtimeInfo(String tag, Minecraft mc) {
        RuntimeLog.info("diag " + tag + " " + state(mc) + " " + webosr());
    }

    private static String state(Minecraft mc) {
        String screen = className(mc.currentScreen);
        if (mc.currentScreen != null) {
            screen = screen + "@" + Integer.toHexString(System.identityHashCode(mc.currentScreen));
        }
        return "screen=" + screen + " world=" + (mc.theWorld != null)
                + " player=" + (mc.thePlayer != null);
    }

    private static String className(Object value) {
        return value == null ? "null" : value.getClass().getName();
    }

    private static String webosr() {
        try {
            ClassLoader loader = Minecraft.class.getClassLoader();
            Class<?> apiClass = Class.forName(
                    "com.moonsworth.lunar.client.ui.osr.rgzwjsopxlbbvu", false, loader);
            Object api = apiClass.getMethod("pvxjnwgqvvehqa").invoke(null);
            if (api == null) {
                return "webosr=null";
            }
            Object takes = apiClass.getMethod("cssxtvylhpuzyq").invoke(api);
            Field overlayField = field(apiClass, "gmeytemkbdxxrt");
            Field osrField = field(apiClass, "mfezveuaackgdd");
            Object overlay = overlayField == null ? null : overlayField.get(api);
            Object osr = osrField == null ? null : osrField.get(api);
            StringBuilder out = new StringBuilder("webosr=[takes=").append(takes);
            if (overlay == null) {
                out.append(" overlay=null");
            } else {
                String id = String.valueOf(overlay.getClass().getMethod("getId").invoke(overlay));
                out.append(" overlay=").append(id)
                        .append("/active=").append(overlay.getClass()
                                .getMethod("fiomxqvaeqwfwi").invoke(overlay));
            }
            if (osr == null) {
                out.append(" osr=null");
            } else {
                out.append(" osr=").append(String.valueOf(
                        osr.getClass().getMethod("getPath").invoke(osr)));
            }
            try {
                Class<?> bridgeApi = Class.forName(
                        "com.moonsworth.lunar.dqzijtbjmcqnnv.fahpcbegjwhcpj", false, loader);
                Object bridge = bridgeApi.getMethod("lymfpobcqipuaz").invoke(null);
                Class<?> bridgeBase = Class.forName(
                        "com.moonsworth.lunar.dqzijtbjmcqnnv.kqsgbmqrcnszsl.kewlwgzrxblseh",
                        false, loader);
                Method current = bridgeBase.getMethod("bridge$getCurrentScreen");
                Object screen = bridge == null ? null : current.invoke(bridge);
                out.append(" bridge=").append(className(screen));
            } catch (Throwable throwable) {
                out.append(" bridge=err:").append(throwable.getClass().getSimpleName());
            }
            out.append("]");
            return out.toString();
        } catch (Throwable throwable) {
            return "webosr=unavailable(" + throwable + ")";
        }
    }

    private static Field field(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (Throwable throwable) {
            return null;
        }
    }
}
