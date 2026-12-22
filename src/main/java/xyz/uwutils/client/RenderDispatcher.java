package xyz.uwutils.client;

import xyz.uwutils.gui.Console;
import xyz.uwutils.module.render.BedESPModule;
import xyz.uwutils.module.render.FallViewModule;
import xyz.uwutils.module.render.NametagsModule;
import xyz.uwutils.module.render.PlayerESPModule;
import xyz.uwutils.module.setting.ButtonSetting;
import xyz.uwutils.util.Render3D;
import xyz.uwutils.util.Strings;
import xyz.uwutils.util.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

public final class RenderDispatcher {
    private static final Minecraft mc = Minecraft.getMinecraft();

    public static boolean playerEsp() {
        return PlayerESPModule.instance != null && PlayerESPModule.instance.isEnabled()
                && (!PlayerESPModule.disableInLobby.isToggled() || Hypixel.state != Hypixel.State.LOBBY);
    }

    public static boolean nametags() {
        return NametagsModule.instance != null && NametagsModule.instance.isEnabled()
                && (!NametagsModule.disableInLobby.isToggled() || Hypixel.state != Hypixel.State.LOBBY);
    }

    public static boolean visible(EntityLivingBase e, ButtonSetting showInvis) {
        if (showInvis != null && !showInvis.isToggled() && e.isInvisible()) {
            return false;
        }
        return !BotCheck.aboveSpawn(e) && Render3D.isVisible(e) && !BotCheck.isBot(e);
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent e) {
        if (!Chat.inWorld()) {
            return;
        }
        float pt = e.partialTicks;
        boolean esp = playerEsp();
        boolean tags = nametags();
        boolean murder = xyz.uwutils.module.minigames.MurderMysteryModule.inGame;
        boolean track = ChatCommands.tracking != null;
        boolean beds = BedESPModule.active;
        if (tags || beds) {
            Render3D.updateCameraPos();
        }
        if (beds) {
            BedESPModule.render(pt);
        }
        if (esp && PlayerESPModule.isShader()) {
            PlayerESPModule.renderShader(pt);
        }
        if (esp || tags || murder || track) {
            EntityPlayer self = null;
            for (EntityPlayer p : mc.theWorld.playerEntities) {
                if (p == mc.thePlayer) {
                    self = p;
                    continue;
                }
                if (p.deathTime != 0) continue;
                if (esp && visible(p, PlayerESPModule.showInvis)) {
                    PlayerESPModule.render(p, pt);
                }
                if (tags && visible(p, NametagsModule.showInvis)) {
                    NametagsModule.render(p, pt);
                }
                if (murder) {
                    xyz.uwutils.module.minigames.MurderMysteryModule.render(p, pt);
                }
                if (!track || !p.getName().equals(ChatCommands.tracking)) continue;
                Render3D.entityBox((Entity) p, 2, Theme.getRGB(0.0), pt);
                if (esp || tags || murder) continue;
                break;
            }
            if (self != null && mc.gameSettings.thirdPersonView != 0 && !self.isPlayerSleeping()) {
                if (esp && PlayerESPModule.renderSelf.isToggled()) {
                    PlayerESPModule.render(self, pt);
                }
                if (tags && NametagsModule.renderSelf.isToggled()) {
                    NametagsModule.render(self, pt);
                }
            }
        }
        BotCheck.renderWatchdog(pt);
        xyz.uwutils.module.player.ScaffoldModule.renderPlaced();
    }

    @SubscribeEvent
    public void onSpecials(RenderLivingEvent.Specials.Pre<?> e) {
        if (PlayerESPModule.shaderPass || e.x == 0.0 && e.y == 0.0 && e.z == 0.0) {
            e.setCanceled(true);
        } else if (nametags() && Chat.inWorld() && visible(e.entity, NametagsModule.showInvis)) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent e) {
        if (e.phase == TickEvent.Phase.START) {
            Irc.countFrame();
            Render3D.updateFrustum(e.renderTickTime);
        } else if (Chat.inWorld()) {
            xyz.uwutils.module.combat.KillAuraModule.onRenderTick();
            xyz.uwutils.module.minigames.SpeedBuildersModule.render();
            boolean visible = Overlay.canRender();
            if (visible) {
                xyz.uwutils.module.player.ScaffoldModule.renderCount();
                xyz.uwutils.module.player.FastPlaceModule.renderCount();
                xyz.uwutils.module.player.AutoPlaceModule.renderCount();
                xyz.uwutils.module.network.BlinkModule.renderTicks();
                xyz.uwutils.module.network.FreezeModule.render();
                FallViewModule.render();
                if (xyz.uwutils.module.render.ScoreboardModule.active()) {
                    xyz.uwutils.module.render.ScoreboardModule.render();
                }
                if (xyz.uwutils.module.render.StatsOverlayModule.instance != null
                        && xyz.uwutils.module.render.StatsOverlayModule.instance.isEnabled()) {
                    xyz.uwutils.module.render.StatsOverlayModule.render();
                }
                if (xyz.uwutils.module.render.TargetHudModule.instance != null
                        && xyz.uwutils.module.render.TargetHudModule.instance.isEnabled()) {
                    xyz.uwutils.module.render.TargetHudModule.renderHud();
                }
                if (xyz.uwutils.module.render.SpotifyModule.instance != null
                        && xyz.uwutils.module.render.SpotifyModule.instance.isEnabled()) {
                    xyz.uwutils.module.render.SpotifyModule.renderHud();
                }
                if (xyz.uwutils.module.render.ArmorStatusModule.instance != null
                        && xyz.uwutils.module.render.ArmorStatusModule.instance.isEnabled()) {
                    xyz.uwutils.module.render.ArmorStatusModule.renderHud();
                }
                if (Console.bps) {
                    mc.fontRendererObj.drawString(bps(mc.thePlayer, 2) + "bps", 20.0f, 20.0f, -1, true);
                }
            }
            InfoHud.render(visible);
        }
    }

    public static double bps(Entity e, int places) {
        double dx = e.posX - e.prevPosX;
        double dz = e.posZ - e.prevPosZ;
        double d = Math.sqrt(dx * dx + dz * dz) * 20.0;
        return Strings.round(d, places);
    }
}
