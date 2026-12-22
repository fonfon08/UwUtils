package xyz.uwutils;

import xyz.uwutils.client.Chat;
import xyz.uwutils.client.ChatCommands;
import xyz.uwutils.client.ClientConfig;
import xyz.uwutils.client.Hypixel;
import xyz.uwutils.client.Irc;
import xyz.uwutils.client.MiddleClickFriends;
import xyz.uwutils.client.Sounds;
import xyz.uwutils.gui.ClickGui;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;
import xyz.uwutils.client.RenderDispatcher;
import xyz.uwutils.module.HudModule;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.util.Zoom;
import xyz.uwutils.util.RotationManager;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

@Mod(modid = "uwutils", name = "UwUtils", version = "1.0.0", clientSideOnly = true, acceptedMinecraftVersions = "[1.8.9]")
public class UwUtilsMod {
    private static final Minecraft mc = Minecraft.getMinecraft();
    public static volatile boolean initialized;

    @Mod.EventHandler
    public void init(FMLInitializationEvent e) {
        initialized = true;
        ModuleManager.init();
        xyz.uwutils.script.ScriptReflection.init();
        xyz.uwutils.script.ScriptEvents.bind(xyz.uwutils.script.ScriptDelegated.class);
        ClickGui.instance = new ClickGui();
        ClientConfig.load();
        xyz.uwutils.backend.AuthManager.restoreAsync();
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(new RenderDispatcher());
        xyz.uwutils.runtime.ForgeCompat.registerClientCommand(new xyz.uwutils.client.KeystrokesGui.Command());
        MinecraftForge.EVENT_BUS.register(new xyz.uwutils.client.Keystrokes());
        xyz.uwutils.client.Keystrokes.instance = new xyz.uwutils.client.Keystrokes();
        xyz.uwutils.client.Keystrokes.load();
    }

    private static boolean isDown(int key) {
        return key != 0 && (key < 0 ? Mouse.isButtonDown(key + 100) : Keyboard.isKeyDown(key));
    }

    private final java.util.Map<Module, Boolean> held = new java.util.HashMap<Module, Boolean>();

    private boolean pollBind(Module m) {
        if (m.getKeycode() == 0 || m.getKeycode() == -1) {
            return false;
        }
        boolean wasHeld = Boolean.TRUE.equals(this.held.get(m));
        if (isDown(m.getKeycode())) {
            if (!wasHeld) {
                m.toggle();
                wasHeld = true;
            }
        } else {
            wasHeld = false;
        }
        this.held.put(m, wasHeld);
        return wasHeld;
    }

    private static boolean firstTick = true;
    private static boolean insertHeld;

    /** INSERT toggles the ClickGUI: closes it when open, opens it in world or on the vanilla main menu. */
    private static void pollInsertKey() {
        boolean down = Keyboard.isKeyDown(Keyboard.KEY_INSERT);
        if (down && !insertHeld) {
            if (mc.currentScreen instanceof xyz.uwutils.gui.uw.UwUtilsScreen) {
                mc.displayGuiScreen(null);
            } else if (ModuleManager.gui != null && (mc.currentScreen == null
                    || mc.currentScreen instanceof net.minecraft.client.gui.GuiMainMenu)) {
                ModuleManager.gui.enable();
            }
        }
        insertHeld = down;
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        pollInsertKey();
        if (xyz.uwutils.util.PacketQueue.active) {
            xyz.uwutils.util.PacketQueue.tick();
        }
        if (mc.thePlayer == null || mc.theWorld == null) {
            return;
        }
        if (firstTick) {
            firstTick = false;
            xyz.uwutils.script.ScriptManager.reload();
            xyz.uwutils.client.Profiles.loadDefault();
            Zoom.find();
        }
        boolean profileHandled = false;
        for (Module m : ModuleManager.modules) {
            if (m.moduleCategory() == Category.profiles) {
                if (profileHandled || mc.currentScreen != null || !this.pollBind(m)) continue;
                profileHandled = true;
                continue;
            }
            if (mc.currentScreen == null) {
                // INSERT is owned by pollInsertKey; a second toggle here would
                // reopen the GUI on the same key press that just closed it.
                if (m != ModuleManager.gui) {
                    this.pollBind(m);
                }
            } else if (mc.currentScreen instanceof ClickGui
                    || mc.currentScreen instanceof xyz.uwutils.gui.moon.MoonScreen
                    || mc.currentScreen instanceof xyz.uwutils.gui.uw.UwUtilsScreen) {
                m.guiUpdate();
            }
            if (!m.isEnabled()) continue;
            m.onUpdate();
        }
        if (ModuleManager.hud.isEnabled()) {
            HudModule.sort();
        }
        Sounds.flush();
        if (xyz.uwutils.client.KeystrokesGui.open) {
            xyz.uwutils.client.KeystrokesGui.open = false;
            mc.displayGuiScreen(new xyz.uwutils.client.KeystrokesGui());
        }
        if (mc.thePlayer.isRiding()) {
            if (RotationManager.rotating) {
                RotationManager.updateBody(RotationManager.serverYaw);
            }
            RotationManager.wasRotating = RotationManager.rotating;
            RotationManager.setLast(RotationManager.serverYaw, RotationManager.serverPitch, RotationManager.lastPitch);
        }
    }

    @SubscribeEvent
    public void onChat(ClientChatReceivedEvent e) {
        if (e.type == 2 || !Chat.inWorld()) {
            return;
        }
        String s = Chat.strip(e.message.getUnformattedText());
        if (s.isEmpty()) {
            return;
        }
        if (ChatCommands.pingSentAt > 0L) {
            ChatCommands.onChat(e, s);
        }
        for (String name : new String[]{"AntiBot", "AutoWho", "AutoRequeue", "Duels Stats", "NoFall", "Sky Wars", "Speed Builders", "Stats Overlay"}) {
            Module m = ModuleManager.enabled(name);
            if (m != null) {
                m.onChat(e, s);
            }
        }
        if (s.charAt(0) == ' ') {
            boolean bedWars = ModuleManager.enabled("Bed Wars") != null;
            boolean bedEsp = ModuleManager.enabled("BedESP") != null && xyz.uwutils.module.render.BedESPModule.optimizeForBedWars.isToggled();
            boolean autoWho = ModuleManager.enabled("AutoWho") != null && xyz.uwutils.module.minigames.AutoWhoModule.runBedWarsInGame.isToggled();
            if (bedWars || bedEsp || autoWho) {
                xyz.uwutils.module.minigames.BedWarsModule.onGameStartChat(e, s, bedWars, bedEsp, autoWho);
            }
        }
                if (Hypixel.onChat(s)) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onJoinQueue(EntityJoinWorldEvent e) {
        if (e.entity == mc.thePlayer) {
            xyz.uwutils.util.PacketQueue.onJoinWorld();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onJoin(EntityJoinWorldEvent e) {
        if (e.entity == mc.thePlayer) {
            Hypixel.joinedAt = System.currentTimeMillis();
            Hypixel.pendingLocraw = true;
        }
    }

    @SubscribeEvent
    public void onMouse(MouseEvent e) {
        xyz.uwutils.util.ClickUtils.onMouse(e);
    }
}
