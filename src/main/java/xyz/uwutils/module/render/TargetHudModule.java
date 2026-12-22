package xyz.uwutils.module.render;

import xyz.uwutils.gui.TargetHudEditor;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.module.setting.ButtonSetting;
import xyz.uwutils.module.setting.SliderSetting;
import xyz.uwutils.util.Blur;
import xyz.uwutils.util.EspShaders;
import xyz.uwutils.util.GlowShader;
import xyz.uwutils.util.RenderUtils;
import xyz.uwutils.util.Strings;
import xyz.uwutils.util.Theme;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.opengl.GL11;

import java.awt.Color;

public class TargetHudModule extends Module {
    public enum Mode {
        Disabled, Modern, Legacy;

        public void render(String s, double d) {
            render(null, s, d);
        }

        public void render(xyz.uwutils.util.Animation fade, String s, double d) {
            if (this == Legacy) {
                legacy(fade, s, d);
            } else {
                modern(fade, s, d);
            }
        }
    }

    private static final int TEXT = new Color(220, 220, 220, 255).getRGB();

    public static SliderSetting modeSetting;
    public static ButtonSetting editPosition, renderEsp, showDifference, showHealth, showWinLoss, traditionalHealthColor;
    public static Mode mode = Mode.Modern;
    public static int offsetX = 70, offsetY = 40;
    private static double shown;
    private static double target = -1.0;
    private static double from = -1.0;
    private static long changedAt = -1L;

    public TargetHudModule(int key) {
        super("TargetHUD", Category.render, key);
    }

    public void link() {
        modeSetting = (SliderSetting) ModuleManager.setting(this, "Mode");
        editPosition = (ButtonSetting) ModuleManager.setting(this, "Edit position");
        renderEsp = (ButtonSetting) ModuleManager.setting(this, "Render ESP");
        showDifference = (ButtonSetting) ModuleManager.setting(this, "Show difference");
        showHealth = (ButtonSetting) ModuleManager.setting(this, "Show health");
        showWinLoss = (ButtonSetting) ModuleManager.setting(this, "Show win/loss");
        traditionalHealthColor = (ButtonSetting) ModuleManager.setting(this, "Traditional health color");
    }

    @Override
    public void guiButtonToggled(ButtonSetting b) {
        if (b == editPosition) {
            mc.displayGuiScreen(new TargetHudEditor());
        }
    }

    @Override
    public void guiUpdate() {
        mode = Mode.values()[(int) modeSetting.getInput()];
    }

    @Override
    public void onDisable() {
        changedAt = -1L;
        from = target = (double) -1L;
    }

    public static String text(String name, float health, double ratio) {
        StringBuilder sb = new StringBuilder(name);
        if (showHealth.isToggled()) {
            sb.append(' ').append(Strings.health(ratio, health));
        }
        float own = Strings.health((net.minecraft.entity.EntityLivingBase) mc.thePlayer);
        if (showDifference.isToggled()) {
            sb.append(' ').append(Strings.healthDifference(own - health, !showHealth.isToggled()));
        }
        if (showWinLoss.isToggled()) {
            boolean win = ratio <= (double) (own / mc.thePlayer.getMaxHealth());
            sb.append(' ').append(Strings.SECTION).append(win ? "aW" : "cL");
        }
        String s = sb.toString();
        int n = s.length();
        if (n < 14) {
            int pad = (16 - n + 1) / 2;
            String sp = "          ".substring(0, pad);
            s = sp + s + sp;
        }
        return s;
    }

    public static void render(xyz.uwutils.util.Animation fade, String name, float health, double ratio) {
        mode.render(fade, text(name, health, ratio), ratio);
    }

    public static void legacy(xyz.uwutils.util.Animation fade, String s, double d) {
        drawSquare(fade, s, d, false);
    }

    public static void modern(xyz.uwutils.util.Animation fade, String s, double d) {
        drawSquare(fade, s, d, true);
    }

    private static void drawSquare(xyz.uwutils.util.Animation fade, String s, double d, boolean smooth) {
        int w = mc.fontRendererObj.getStringWidth(s) + 8;
        int x = RenderUtils.scaledWidth / 2 - w / 2 + offsetX;
        int y = RenderUtils.scaledHeight / 2 + offsetY;
        int x1 = x - 8;
        int y1 = y - 8;
        int x2 = x + w;
        int y2 = y + mc.fontRendererObj.FONT_HEIGHT - 1 + 8;
        int a = fade == null ? 255 : 255 - fade.getValueInt(0, 255, 1);
        if (a <= 0) {
            return;
        }
        int bgA = Math.min(a, 180);
        int barA = Math.min(a, 255);
        int theme = Theme.getRGB(0.0);
        int border = RenderUtils.withAlpha(theme, a);
        int bx1 = x1 + 5;
        int bx2 = x2 - 5;
        int by = y2 + 1;
        boolean falling = target < from;
        if (target == -1.0) {
            target = d;
        } else {
            long now = System.currentTimeMillis();
            long age = now - changedAt;
            long dur = !falling ? 500L : 800L;
            if (d == target) {
                if (age > dur) {
                    shown = d;
                } else {
                    double t = Math.min(1.0, (double) age / (double) dur);
                    t = smooth ? (double) (1.0f - (float) Math.pow(1.0 - t, 5.0)) : t;
                    shown = from + (target - from) * t;
                }
            } else {
                from = age <= dur ? shown : target;
                target = d;
                changedAt = now;
            }
        }
        d = shown;
        int c1;
        if (traditionalHealthColor.isToggled()) {
            c1 = RenderUtils.withAlpha(Strings.healthColor(d), barA);
        } else {
            c1 = RenderUtils.withAlpha(theme, barA);
        }
        // gamesense slab: flat near-black, 1px theme border, square edges.
        RenderUtils.rect((float) x1, (float) y1, (float) x2, (float) y2 + 13.0f, RenderUtils.withAlpha(0x000000, bgA));
        RenderUtils.outline((float) x1, (float) y1, (float) x2, (float) y2 + 13.0f, border);
        RenderUtils.rect((float) bx1, (float) by, (float) bx2, (float) (by + 5), RenderUtils.withAlpha(0x000000, Math.min(a, 255)));
        RenderUtils.rect((float) bx1, (float) by, (float) bx2, (float) (by + 5), RenderUtils.withAlpha(0x2A2A2A, Math.min(a, 255)));
        if (d < 1.0) {
            RenderUtils.rect((float) bx1, (float) by, (float) ((double) bx2 + (double) (bx1 - bx2) * (1.0 - d)), (float) (by + 5), RenderUtils.withAlpha(0x000000, Math.min(a, 255)));
            renderBar(bx1, bx2, by, d, c1);
        }
        GL11.glEnable(3042);
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        mc.fontRendererObj.drawString(s, (float) x, (float) y, RenderUtils.withAlpha(TEXT, RenderUtils.clampAlpha(a)), false);
        GL11.glDisable(3042);
        RenderUtils.resetColor();
    }

    private static void renderBar(int bx1, int bx2, int by, double d, int color) {
        float x2 = (float) ((double) bx2 + (double) (bx1 - bx2) * (1.0 - d));
        RenderUtils.rect((float) bx1, (float) by, x2, (float) (by + 5), color);
        RenderUtils.rect((float) bx1, (float) (by + 3), x2, (float) (by + 5), RenderUtils.withAlpha(0x000000, 90));
    }

    @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
    public void onRenderWorld(net.minecraftforge.client.event.RenderWorldLastEvent e) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        if (!renderEsp.isToggled() || mc.thePlayer == null || mc.theWorld == null || xyz.uwutils.module.network.BacktrackModule.ghost != null) {
            return;
        }
        if (xyz.uwutils.module.combat.KillAuraModule.target != null) {
            xyz.uwutils.util.Render3D.entityBox(xyz.uwutils.module.combat.KillAuraModule.target.entity, 2, Theme.getRGB(0.0), e.partialTicks);
        }
    }
}
