package xyz.uwutils.client;

import xyz.uwutils.gui.ClickGui;
import xyz.uwutils.gui.HudEditor;
import xyz.uwutils.gui.moon.MoonScreen;
import xyz.uwutils.gui.uw.UwUtilsScreen;
import xyz.uwutils.module.SettingsModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;

public final class Overlay {
    private static final Minecraft mc = Minecraft.getMinecraft();

    private Overlay() {
    }

    public static boolean canRender() {
        return Chat.inWorld() && !mc.gameSettings.showDebugInfo &&(mc.currentScreen == null || !SettingsModule.chatAsInventory.isToggled() && mc.currentScreen instanceof GuiChat);
    }

    public static boolean screenOpen() {
        return !(mc.currentScreen == null || ownScreen() || !SettingsModule.chatAsInventory.isToggled() && mc.currentScreen instanceof GuiChat);
    }

    public static boolean ownScreen() {
        return mc.currentScreen instanceof UwUtilsScreen || mc.currentScreen instanceof ClickGui
                || mc.currentScreen instanceof MoonScreen || mc.currentScreen instanceof HudEditor;
    }
}
