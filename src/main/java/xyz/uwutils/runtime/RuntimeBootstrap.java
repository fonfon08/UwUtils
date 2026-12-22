package xyz.uwutils.runtime;

import net.minecraftforge.common.MinecraftForge;
import xyz.uwutils.UwUtilsMod;
import xyz.uwutils.client.ClientConfig;
import xyz.uwutils.client.Keystrokes;
import xyz.uwutils.client.KeystrokesGui;
import xyz.uwutils.client.RenderDispatcher;
import xyz.uwutils.gui.ClickGui;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.script.ScriptDelegated;
import xyz.uwutils.script.ScriptEvents;
import xyz.uwutils.script.ScriptReflection;

final class RuntimeBootstrap {
    private RuntimeBootstrap() {
    }

    static void boot() {
        RuntimeLog.info("RuntimeBootstrap.boot begin");
        if (UwUtilsMod.initialized) {
            RuntimeLog.info("UwUtils was initialized at Forge startup; runtime injection skipped");
            NativeBridge.progress(100, "UwUtils already initialized");
            return;
        }
        NativeBridge.progress(92, "Detecting game environment");
        try {
            LunarSupport.detect(net.minecraft.client.Minecraft.class.getClassLoader());
        } catch (Throwable throwable) {
            RuntimeLog.failure("Lunar detection", throwable);
        }
        NativeBridge.progress(94, "Installing runtime resources");
        ForgeCompat.bindEventBusOwner();
        RuntimeResourcePack.install();
        ModuleManager.init();
        NativeBridge.progress(95, "Registering client modules");
        ScriptReflection.init();
        ScriptEvents.bind(ScriptDelegated.class);
        ClickGui.instance = new ClickGui();
        ClientConfig.load();
        xyz.uwutils.backend.AuthManager.restoreAsync();
        MinecraftForge.EVENT_BUS.register(new UwUtilsMod());
        MinecraftForge.EVENT_BUS.register(new RenderDispatcher());
        ForgeCompat.registerClientCommand(new KeystrokesGui.Command());
        MinecraftForge.EVENT_BUS.register(new Keystrokes());
        Keystrokes.instance = new Keystrokes();
        Keystrokes.load();
        RuntimeLog.info("runtime handlers registered");
        NativeBridge.progress(97, "Applying runtime hooks");
        RuntimeTransformer.applyAll();
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
            if (mc != null && mc.currentScreen instanceof net.minecraft.client.gui.GuiMainMenu
                    && !(mc.currentScreen instanceof xyz.uwutils.gui.UwUtilsMainMenu)) {
                mc.displayGuiScreen(new xyz.uwutils.gui.UwUtilsMainMenu());
            }
        } catch (Throwable throwable) {
            RuntimeLog.failure("main menu swap", throwable);
        }
        RuntimeDiag.boot();
        RuntimeLog.info("RuntimeBootstrap.boot finished");
    }
}
