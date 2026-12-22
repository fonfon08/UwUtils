package xyz.uwutils.module.render;

import xyz.uwutils.client.BotCheck;
import xyz.uwutils.gui.TargetHudEditor;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.module.setting.ButtonSetting;
import xyz.uwutils.module.setting.SliderSetting;
import xyz.uwutils.util.Animation;
import xyz.uwutils.util.Render3D;
import xyz.uwutils.util.RenderUtils;
import xyz.uwutils.util.Strings;
import xyz.uwutils.util.Theme;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.opengl.GL11;

import java.awt.Color;

/**
 * Target HUD: follows the player you are aiming at, the player you last hit or
 * the player who last hit you. No combat module required.
 */
public class TargetHudModule extends Module {
    public enum Mode {
        Disabled, Modern, Legacy;

        public void render(String s, double d) {
            render(null, s, d);
        }

        public void render(Animation fade, String s, double d) {
            if (this == Legacy) {
                legacy(fade, s, d);
            } else {
                modern(fade, s, d);
            }
        }
    }

    private static final int TEXT = new Color(220, 220, 220, 255).getRGB();
    private static final long HUD_HOLD = 250L;
    private static final long HUD_FADE = 400L;
    private static final long ATTACK_HOLD = 5000L;
    private static final long HURT_HOLD = 5000L;
    private static final double MAX_TARGET_DISTANCE = 16.0;

    public static TargetHudModule instance;
    public static SliderSetting modeSetting;
    public static ButtonSetting editPosition, renderEsp, showDifference, showHealth, showWinLoss, traditionalHealthColor;
    public static Mode mode = Mode.Modern;
    public static int offsetX = 70, offsetY = 40;
    private static double shown;
    private static double target = -1.0;
    private static double from = -1.0;
    private static long changedAt = -1L;

    /** Entity currently shown by the HUD; null when nothing is targeted. */
    public static EntityLivingBase currentTarget;
    private static EntityLivingBase lastAttacked;
    private static long lastAttackedAt;
    private static EntityLivingBase lastAttacker;
    private static long lastAttackerAt;
    private static long hudSince = -1L;
    private static Animation hudFade;
    private static String hudName = "";
    private static float hudHealth;
    private static double hudRatio;

    public TargetHudModule(int key) {
        super("TargetHUD", Category.render, key);
        instance = this;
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
        if (modeSetting != null) {
            Mode[] modes = Mode.values();
            int index = Math.max(0, Math.min(modes.length - 1, (int) modeSetting.getInput()));
            mode = modes[index];
        }
    }

    @Override
    public void onDisable() {
        changedAt = -1L;
        from = target = (double) -1L;
        currentTarget = null;
        lastAttacked = null;
        lastAttacker = null;
        hudSince = -1L;
        hudFade = null;
        hudName = "";
        hudHealth = 0.0f;
        hudRatio = 0.0;
    }

    /** Records the player we just hit so the HUD follows the fight. */
    @SubscribeEvent
    public void onAttack(AttackEntityEvent e) {
        if (e.entity != mc.thePlayer || !(e.target instanceof EntityLivingBase)) {
            return;
        }
        EntityLivingBase victim = (EntityLivingBase) e.target;
        if (victim == mc.thePlayer || !victim.isEntityAlive()) {
            return;
        }
        lastAttacked = victim;
        lastAttackedAt = System.currentTimeMillis();
    }

    /** Records whoever hit us so the HUD shows their health while trading. */
    @SubscribeEvent
    public void onHurt(LivingHurtEvent e) {
        if (e.entity != mc.thePlayer || e.source == null) {
            return;
        }
        net.minecraft.entity.Entity source = e.source.getEntity();
        if (source instanceof EntityLivingBase && source != mc.thePlayer && source.isEntityAlive()) {
            lastAttacker = (EntityLivingBase) source;
            lastAttackerAt = System.currentTimeMillis();
        }
    }

    private static boolean valid(EntityLivingBase e) {
        return e != null && e != mc.thePlayer && e.isEntityAlive() && e.worldObj == mc.theWorld
                && e.getDistanceToEntity(mc.thePlayer) <= MAX_TARGET_DISTANCE;
    }

    private static EntityLivingBase pickTarget() {
        if (mc.thePlayer == null || mc.theWorld == null) {
            return null;
        }
        if (mc.objectMouseOver != null && mc.objectMouseOver.entityHit instanceof EntityLivingBase) {
            EntityLivingBase aimed = (EntityLivingBase) mc.objectMouseOver.entityHit;
            if (valid(aimed)) {
                return aimed;
            }
        }
        long now = System.currentTimeMillis();
        if (lastAttacked != null) {
            if (valid(lastAttacked) && now - lastAttackedAt <= ATTACK_HOLD) {
                return lastAttacked;
            }
            if (now - lastAttackedAt > ATTACK_HOLD || !lastAttacked.isEntityAlive()) {
                lastAttacked = null;
            }
        }
        if (lastAttacker != null) {
            if (valid(lastAttacker) && now - lastAttackerAt <= HURT_HOLD) {
                return lastAttacker;
            }
            if (now - lastAttackerAt > HURT_HOLD || !lastAttacker.isEntityAlive()) {
                lastAttacker = null;
            }
        }
        return null;
    }

    @Override
    public void onUpdate() {
        if (mc.thePlayer == null || mc.theWorld == null || mode == Mode.Disabled) {
            return;
        }
        EntityLivingBase found = pickTarget();
        if (found == null) {
            currentTarget = null;
            return;
        }
        currentTarget = found;
        hudName = found.getDisplayName().getUnformattedText();
        hudHealth = found.getHealth() + found.getAbsorptionAmount();
        double max = Math.max(1.0, (double) found.getMaxHealth());
        hudRatio = Math.max(0.0, Math.min(1.0, (double) hudHealth / max));
        hudSince = System.currentTimeMillis();
        hudFade = null;
    }

    /**
     * Draws the HUD on the render tick. Called by RenderDispatcher while in
     * world; holds the last target briefly, then fades the overlay out.
     */
    public static void renderHud() {
        if (mode == Mode.Disabled || hudSince == -1L || mc.thePlayer == null) {
            return;
        }
        long age = System.currentTimeMillis() - hudSince;
        if (age < 0L || age >= HUD_HOLD + HUD_FADE) {
            hudFade = null;
            hudSince = -1L;
            return;
        }
        if (age >= HUD_HOLD && hudFade == null) {
            hudFade = new Animation(HUD_FADE);
            hudFade.start();
        }
        render(hudFade, hudName, hudHealth, hudRatio);
    }

    public static String text(String name, float health, double ratio) {
        StringBuilder sb = new StringBuilder(name);
        if (showHealth.isToggled()) {
            sb.append(' ').append(Strings.health(ratio, health));
        }
        float own = Strings.health((EntityLivingBase) mc.thePlayer);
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

    public static void render(Animation fade, String name, float health, double ratio) {
        mode.render(fade, text(name, health, ratio), ratio);
    }

    public static void legacy(Animation fade, String s, double d) {
        drawSquare(fade, s, d, false);
    }

    public static void modern(Animation fade, String s, double d) {
        drawSquare(fade, s, d, true);
    }

    private static void drawSquare(Animation fade, String s, double d, boolean smooth) {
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

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent e) {
        if (!renderEsp.isToggled() || mc.thePlayer == null || mc.theWorld == null) {
            return;
        }
        EntityLivingBase t = currentTarget;
        if (t == null || !t.isEntityAlive() || t.worldObj != mc.theWorld || BotCheck.isBot(t)) {
            return;
        }
        if (t instanceof EntityPlayer && t == mc.thePlayer) {
            return;
        }
        Render3D.entityBox(t, 2, Theme.getRGB(0.0), e.partialTicks);
    }
}
