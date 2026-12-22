package xyz.uwutils.runtime;

import java.io.IOException;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.DrawBlockHighlightEvent;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerUseItemEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Mouse;

/**
 * Forge-compatible event posting for the runtime driver. On a Forge runtime
 * Forge itself posts these; on the official-namespace runtime (Lunar) the
 * driver injects calls to these methods at the vanilla fire points so the
 * same event bus subscribers fire.
 */
public final class RuntimeEvents {
    private RuntimeEvents() {
    }

    private static boolean post(net.minecraftforge.fml.common.eventhandler.Event event) {
        return MinecraftForge.EVENT_BUS.post(event);
    }

    public static void onClientTickStart() {
        RuntimeDiag.tick();
        post(new TickEvent.ClientTickEvent(TickEvent.Phase.START));
    }

    public static void onClientTickEnd() {
        post(new TickEvent.ClientTickEvent(TickEvent.Phase.END));
    }

    public static void onRenderTickStart(float partialTicks) {
        post(new TickEvent.RenderTickEvent(TickEvent.Phase.START, partialTicks));
    }

    public static void onRenderTickEnd(float partialTicks) {
        post(new TickEvent.RenderTickEvent(TickEvent.Phase.END, partialTicks));
    }

    private static boolean guiOpenCanceled;

    /**
     * Fires GuiOpenEvent after the caller resolved the default screen and
     * before the old screen is closed. Returns event.gui (may be null when
     * closing); guiOpenCanceled() carries the cancel decision separately so a
     * null gui is not mistaken for cancellation.
     */
    public static GuiScreen onGuiOpen(GuiScreen gui) {
        GuiOpenEvent event = new GuiOpenEvent(gui);
        post(event);
        guiOpenCanceled = event.isCanceled();
        RuntimeDiag.guiOpen(gui, event.gui);
        return event.gui;
    }

    public static boolean guiOpenCanceled() {
        return guiOpenCanceled;
    }

    public static boolean onEntityJoin(World world, Entity entity) {
        return post(new EntityJoinWorldEvent(entity, world));
    }

    public static boolean onAttack(EntityPlayer player, Entity target) {
        return post(new AttackEntityEvent(player, target));
    }

    public static boolean onLivingUpdate(EntityLivingBase entity) {
        return post(new LivingEvent.LivingUpdateEvent(entity));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static boolean onSpecialsPre(EntityLivingBase entity,
            RendererLivingEntity renderer, double x, double y, double z) {
        return post(new RenderLivingEvent.Specials.Pre(entity, renderer, x, y, z));
    }

    public static boolean onDrawBlockHighlight(EntityPlayer player,
            MovingObjectPosition target, int subID, float partialTicks) {
        Minecraft mc = Minecraft.getMinecraft();
        ItemStack current = player.getHeldItem();
        return post(new DrawBlockHighlightEvent(mc.renderGlobal, player, target,
                subID, current, partialTicks));
    }

    public static void onRenderWorld(float partialTicks) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.renderGlobal == null) {
            return;
        }
        post(new RenderWorldLastEvent(mc.renderGlobal, partialTicks));
    }

    public static boolean onRenderPlayerPre(EntityPlayer player, RenderPlayer renderer,
            float tick, double x, double y, double z) {
        return post(new RenderPlayerEvent.Pre(player, renderer, tick, x, y, z));
    }

    public static void onRenderPlayerPost(EntityPlayer player, RenderPlayer renderer,
            float tick, double x, double y, double z) {
        post(new RenderPlayerEvent.Post(player, renderer, tick, x, y, z));
    }

    public static IChatComponent onClientChat(byte type, IChatComponent message) {
        ClientChatReceivedEvent event = new ClientChatReceivedEvent(type, message);
        post(event);
        return event.isCanceled() ? null : event.message;
    }

    public static ItemStack onUseFinish(EntityPlayer player, ItemStack item,
            int duration, ItemStack result) {
        PlayerUseItemEvent.Finish event = new PlayerUseItemEvent.Finish(player, item,
                duration, result);
        post(event);
        return event.result;
    }

    /**
     * Replaces GuiScreen.handleInput's direct handleMouseInput call, mirroring
     * Forge's injection in handleInput: Pre per event, skip on cancel, call
     * the virtual handler, Post only while the screen is still current.
     */
    public static void dispatchMouseInput(GuiScreen gui) throws IOException {
        if (post(new GuiScreenEvent.MouseInputEvent.Pre(gui))) {
            return;
        }
        gui.handleMouseInput();
        if (Minecraft.getMinecraft().currentScreen == gui) {
            post(new GuiScreenEvent.MouseInputEvent.Post(gui));
        }
    }

    public static void dispatchKeyboardInput(GuiScreen gui) throws IOException {
        if (post(new GuiScreenEvent.KeyboardInputEvent.Pre(gui))) {
            return;
        }
        gui.handleKeyboardInput();
        if (Minecraft.getMinecraft().currentScreen == gui) {
            post(new GuiScreenEvent.KeyboardInputEvent.Post(gui));
        }
    }

    public static boolean onMouseEvent() {
        MouseEvent event = new MouseEvent(
                Mouse.getEventX(), Mouse.getEventY(),
                Mouse.getEventDX(), Mouse.getEventDY(),
                Mouse.getEventDWheel(), Mouse.getEventButton(),
                Mouse.getEventButtonState(), Mouse.getEventNanoseconds());
        return post(event);
    }

    public static void onKeyInput() {
        post(new InputEvent.KeyInputEvent());
    }
}
