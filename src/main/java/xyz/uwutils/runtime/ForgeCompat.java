package xyz.uwutils.runtime;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Reflection shims for the two Forge runtimes UwUtils meets: real Forge
 * 1.8.9 (deobfuscated class names, SRG member names, FML LoadController) and
 * Lunar's baked Forge flavour (named members). No compile-time Forge member
 * names are linked here, so the same bytecode survives both.
 */
public final class ForgeCompat {
    private ForgeCompat() {
    }

    /**
     * FML only sets an active mod container while dispatching mod lifecycle
     * events. Runtime injection happens after that, so EventBus.register would
     * attribute every listener to the fallback Minecraft container with an
     * error log on each call. Point activeContainer at the Minecraft dummy
     * container once so registrations from injected code and modules stay quiet.
     */
    public static void bindEventBusOwner() {
        if (!"true".equals(System.getProperty("uwutils.forge"))) {
            return;
        }
        try {
            Class<?> loaderClass = Class.forName("net.minecraftforge.fml.common.Loader");
            Object loader = loaderClass.getMethod("instance").invoke(null);
            if (loader == null) {
                return;
            }
            Object minecraft = loaderClass.getMethod("getMinecraftModContainer").invoke(loader);
            Field controllerField = loaderClass.getDeclaredField("modController");
            controllerField.setAccessible(true);
            Object controller = controllerField.get(loader);
            if (controller == null || minecraft == null) {
                return;
            }
            Field active = controller.getClass().getDeclaredField("activeContainer");
            active.setAccessible(true);
            if (active.get(controller) == null) {
                active.set(controller, minecraft);
                RuntimeLog.info("Forge event bus owner bound to Minecraft container");
            }
        } catch (Throwable throwable) {
            RuntimeLog.info("Forge event bus owner unchanged: "
                    + throwable.getClass().getSimpleName());
        }
    }

    /**
     * Registers a client command whether the loaded ClientCommandHandler is
     * Lunar's named flavour ({@code registerCommand}) or real Forge 1.8.9,
     * where the inherited command handler method is SRG {@code func_71560_a}.
     */
    public static void registerClientCommand(Object command) {
        if (command == null) {
            return;
        }
        try {
            Class<?> handlerClass = Class.forName("net.minecraftforge.client.ClientCommandHandler");
            Object handler = handlerClass.getField("instance").get(null);
            if (handler == null) {
                return;
            }
            Method[] methods = handler.getClass().getMethods();
            for (int i = 0; i < methods.length; i++) {
                Method method = methods[i];
                String name = method.getName();
                if (!"registerCommand".equals(name) && !"func_71560_a".equals(name)) {
                    continue;
                }
                Class<?>[] params = method.getParameterTypes();
                if (params.length != 1 || !params[0].isInstance(command)) {
                    continue;
                }
                method.setAccessible(true);
                method.invoke(handler, command);
                return;
            }
            RuntimeLog.info("ClientCommandHandler registration method not found");
        } catch (Throwable throwable) {
            RuntimeLog.failure("register client command", throwable);
        }
    }
}
