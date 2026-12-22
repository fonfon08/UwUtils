package xyz.uwutils.gui.moon;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.resources.I18n;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;
import xyz.uwutils.gui.font.FontManager;
import xyz.uwutils.gui.font.FontRenderer;
import xyz.uwutils.gui.font.VanillaFontRenderer;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.notification.NotificationManager;
import xyz.uwutils.property.Property;
import xyz.uwutils.property.impl.DoubleProperty;
import xyz.uwutils.property.impl.EnumProperty;
import xyz.uwutils.util.MoveUtils;
import xyz.uwutils.util.render.Colors;
import xyz.uwutils.util.render.LockedResolution;
import xyz.uwutils.util.render.RenderingUtils;
import xyz.uwutils.util.render.Translate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * UwUtils HUD: watermark, arraylist, coords/fps/potion/bps readouts and notifications.
 * Rendered in the locked (display / 2) coordinate space under its own ortho projection.
 */
public final class MoonHud {

    private static final float DARK_FACTOR = 0.49F;
    private static final float ROW_HEIGHT = 10.5F;
    private static final float RIGHT_EDGE = 3.0F;

    public static final Property<Boolean> cFontProperty = new Property<Boolean>("CFont", Boolean.TRUE);
    public static final Property<Boolean> watermarkProperty = new Property<Boolean>("Watermark", Boolean.TRUE);
    public static final Property<String> watermarkTextProperty = new Property<String>(
            "Watermark Text", "UwUtils \24771.0.1", watermarkProperty::getValue);
    public static final EnumProperty<ColorMode> watermarkColorModeProperty = new EnumProperty<ColorMode>(
            "W-Color Mode", ColorMode.BLEND, watermarkProperty::getValue);
    public static final Property<Integer> watermarkColorProperty = new Property<Integer>(
            "W-Color", Colors.PURPLE, watermarkProperty::getValue);
    public static final Property<Integer> secondWatermarkColorProperty = new Property<Integer>(
            "W-Color-2", Colors.INDIGO, () -> watermarkProperty.getValue()
                    && watermarkColorModeProperty.getValue() == ColorMode.BLEND);
    public static final DoubleProperty watermarkFadeSpeedProperty = new DoubleProperty(
            "W-Fade Speed", 1.0,
            () -> watermarkProperty.getValue()
                    && watermarkColorModeProperty.getValue() != ColorMode.RAINBOW
                    && watermarkColorModeProperty.getValue() != ColorMode.STATIC,
            0.1, 5.0, 0.1);
    public static final Property<Boolean> arrayListProperty = new Property<Boolean>("ArrayList", Boolean.TRUE);
    public static final EnumProperty<ArrayListPosition> arrayListPositionProperty = new EnumProperty<ArrayListPosition>(
            "ArrayList Pos", ArrayListPosition.TOP, arrayListProperty::getValue);
    public static final EnumProperty<SortingMode> sortingModeProperty = new EnumProperty<SortingMode>(
            "A-Sort Mode", SortingMode.LENGTH, arrayListProperty::getValue);
    public static final EnumProperty<ColorMode> arrayListColorModeProperty = new EnumProperty<ColorMode>(
            "A-Color Mode", ColorMode.BLEND, arrayListProperty::getValue);
    public static final DoubleProperty arrayListFadeSpeedProperty = new DoubleProperty(
            "A-Fade Speed", 1.0,
            () -> arrayListProperty.getValue()
                    && arrayListColorModeProperty.getValue() != ColorMode.RAINBOW
                    && arrayListColorModeProperty.getValue() != ColorMode.STATIC,
            0.1, 5.0, 0.1);
    public static final Property<Integer> arrayListColorProperty = new Property<Integer>(
            "A-Color", Colors.PURPLE,
            () -> arrayListProperty.getValue() && arrayListColorModeProperty.getValue() != ColorMode.RAINBOW);
    public static final Property<Integer> secondaryArrayListColorProperty = new Property<Integer>(
            "A-Color-2", Colors.INDIGO,
            () -> arrayListProperty.getValue() && arrayListColorModeProperty.getValue() == ColorMode.BLEND);
    public static final Property<Boolean> notificationsProperty = new Property<Boolean>("Notifications", Boolean.TRUE);
    public static final Property<Boolean> bpsProperty = new Property<Boolean>("BPS", Boolean.TRUE);
    public static final Property<Boolean> coordsProperty = new Property<Boolean>("Coords", Boolean.FALSE);
    public static final Property<Boolean> fpsProperty = new Property<Boolean>("FPS", Boolean.TRUE);
    public static final Property<Boolean> potionsProperty = new Property<Boolean>("Potions", Boolean.TRUE);

    private static final List<Property<?>> ELEMENTS = Arrays.<Property<?>>asList(
            cFontProperty, watermarkProperty, watermarkTextProperty, watermarkColorModeProperty,
            watermarkColorProperty, secondWatermarkColorProperty, watermarkFadeSpeedProperty,
            arrayListProperty, arrayListPositionProperty, sortingModeProperty, arrayListColorModeProperty,
            arrayListFadeSpeedProperty, arrayListColorProperty, secondaryArrayListColorProperty,
            notificationsProperty, bpsProperty, coordsProperty, fpsProperty, potionsProperty);

    private static final NotificationManager NOTIFICATIONS = new NotificationManager();
    private static final List<Module> moduleCache = new ArrayList<Module>();
    private static final Map<Module, String> displayLabelCache = new HashMap<Module, String>();
    private static final Map<Module, Translate> translates = new HashMap<Module, Translate>();
    private static final VanillaFontRenderer VANILLA_FONT = new VanillaFontRenderer();

    private static double lastDist;

    private MoonHud() {
    }

    public static List<Property<?>> elements() {
        return ELEMENTS;
    }

    public static NotificationManager notifications() {
        return NOTIFICATIONS;
    }

    public enum ColorMode {
        FADE, BLEND, RAINBOW, STATIC
    }

    public enum ArrayListPosition {
        TOP, BOTTOM
    }

    public enum SortingMode {
        LENGTH, ALPHABETICAL
    }

    private static Translate translate(Module module) {
        Translate translate = translates.get(module);
        if (translate == null) {
            translate = new Translate(0.0, 0.0);
            translates.put(module, translate);
        }
        return translate;
    }

    private static FontRenderer getFontRenderer() {
        return cFontProperty.getValue() ? FontManager.FR : VANILLA_FONT;
    }

    private static String getDisplayLabel(Module module) {
        return module.getDisplayName().toLowerCase();
    }

    /** Once-per-client-tick state: bps sample, module cache, labels and ordering. */
    public static void tick() {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) {
            return;
        }
        if (cFontProperty.getValue()) {
            FontManager.ensureInit();
        }

        if (bpsProperty.getValue()) {
            double xDist = player.posX - player.lastTickPosX;
            double zDist = player.posZ - player.lastTickPosZ;
            lastDist = StrictMath.sqrt(xDist * xDist + zDist * zDist);
        }

        moduleCache.clear();
        displayLabelCache.clear();
        for (Module module : ModuleManager.hudOrder) {
            if (module == null || module.isProfile() || module.isHidden()
                    || module == ModuleManager.hud || module == ModuleManager.gui
                    || module == ModuleManager.commandLine) {
                continue;
            }
            moduleCache.add(module);
            displayLabelCache.put(module, getDisplayLabel(module));
        }

        final FontRenderer fontRenderer = getFontRenderer();
        if (sortingModeProperty.getValue() == SortingMode.ALPHABETICAL) {
            moduleCache.sort((a, b) -> displayLabelCache.get(a).compareTo(displayLabelCache.get(b)));
        } else {
            moduleCache.sort((a, b) -> Float.compare(
                    fontRenderer.getWidth(displayLabelCache.get(b)),
                    fontRenderer.getWidth(displayLabelCache.get(a))));
        }
    }

    public static void render() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null) {
            return;
        }

        FontManager.ensureInit();
        LockedResolution lr = RenderingUtils.getLockedResolution();
        if (lr.getWidth() <= 0 || lr.getHeight() <= 0) {
            return;
        }

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glOrtho(0.0, lr.getWidth(), lr.getHeight(), 0.0, 1000.0, 3000.0);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glTranslatef(0.0F, 0.0F, -2000.0F);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        try {
            renderLocked(mc, lr);
        } finally {
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private static void renderLocked(Minecraft mc, LockedResolution lockedResolution) {
        final boolean topArrayList = arrayListPositionProperty.getValue() == ArrayListPosition.TOP;
        final int textHeight = 12;
        final int textOffset = textHeight - 2;
        final int offset = topArrayList ? textHeight : -textHeight;
        final int screenX = lockedResolution.getWidth();
        final int screenY = lockedResolution.getHeight();
        int notificationYOffset = 2;
        int potionY = topArrayList ? screenY - offset : 1;

        final FontRenderer fontRenderer = getFontRenderer();

        if (coordsProperty.getValue() && mc.thePlayer != null) {
            final String coords = String.format("X: \2477%.0f \247FY: \2477%.1f \247FZ: \2477%.0f",
                    mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ);
            fontRenderer.drawStringWithShadow(coords, screenX - 2 - fontRenderer.getWidth(coords), potionY, -1);
            if (topArrayList) {
                notificationYOffset += textHeight;
            }
            potionY -= offset;
        }

        if (fpsProperty.getValue()) {
            final String fps = "FPS: " + Minecraft.getDebugFPS();
            fontRenderer.drawStringWithShadow(fps, screenX - 2 - fontRenderer.getWidth(fps), potionY, -1);
            if (topArrayList) {
                notificationYOffset += textHeight;
            }
            potionY -= offset;
        }

        if (potionsProperty.getValue() && mc.thePlayer != null) {
            for (PotionEffect effect : mc.thePlayer.getActivePotionEffects()) {
                if (effect.getPotionID() < 0 || effect.getPotionID() >= Potion.potionTypes.length) {
                    continue;
                }
                Potion potion = Potion.potionTypes[effect.getPotionID()];
                if (potion == null) {
                    continue;
                }
                String effectName = I18n.format(potion.getName()) + " " + (effect.getAmplifier() + 1)
                        + " \2477" + Potion.getDurationString(effect);
                fontRenderer.drawStringWithShadow(effectName,
                        screenX - 2 - fontRenderer.getWidth(effectName),
                        potionY,
                        potion.getLiquidColor());
                float potionNameHeight = fontRenderer.getHeight(effectName);
                if (!topArrayList) {
                    potionNameHeight = -potionNameHeight;
                } else {
                    notificationYOffset += (int) potionNameHeight;
                }
                potionY -= (int) potionNameHeight;
            }
        }

        if (bpsProperty.getValue() && mc.thePlayer != null) {
            float timerSpeed = 1.0F;
            try {
                timerSpeed = MoveUtils.timer().timerSpeed;
            } catch (Throwable ignored) {
            }
            fontRenderer.drawStringWithShadow(
                    String.format("%.2f blocks/s", lastDist * 20.0 * timerSpeed),
                    2,
                    screenY - (mc.currentScreen instanceof GuiChat ? 24 : 11),
                    -1);
        }

        long currentMillis = -1L;

        if (watermarkProperty.getValue()) {
            long ms = Math.max(1L, (long) (watermarkFadeSpeedProperty.getValue().floatValue() * 1000L));
            currentMillis = System.currentTimeMillis();

            final int watermarkColor = watermarkColorProperty.getValue() == null
                    ? Colors.PURPLE : watermarkColorProperty.getValue();
            int wColor;
            switch (watermarkColorModeProperty.getValue()) {
                case FADE:
                    wColor = RenderingUtils.fadeBetween(watermarkColor,
                            RenderingUtils.darker(watermarkColor, DARK_FACTOR),
                            currentMillis % ms / (ms / 2.0F));
                    break;
                case BLEND:
                    int second = secondWatermarkColorProperty.getValue() == null
                            ? Colors.INDIGO : secondWatermarkColorProperty.getValue();
                    wColor = RenderingUtils.fadeBetween(watermarkColor, second,
                            currentMillis % ms / (ms / 2.0F));
                    break;
                case RAINBOW:
                    wColor = RenderingUtils.getRainbow(currentMillis, 2000, 0);
                    break;
                default:
                    wColor = watermarkColor;
                    break;
            }
            String text = watermarkTextProperty.getValue();
            if (text != null) {
                float tw = fontRenderer.getWidth(text);
                MoonRender.rect(2.0F, 2.0F, tw + 8.0F, 12.0F, 0xB4000000);
                MoonRender.rect(2.0F, 2.0F, 2.0F, 14.0F, wColor | 0xFF000000);
                MoonRender.outlineRect(2.5F, 2.5F, tw + 7.0F, 9.0F, 0.5F, 0x33FFFFFF);
                fontRenderer.drawString(text, 7.0F, 4.0F, 0xFFFFFFFF);
            }
        }

        if (arrayListProperty.getValue()) {
            long ms = Math.max(1L, (long) (arrayListFadeSpeedProperty.getValue().floatValue() * 1000L));
            if (currentMillis == -1L) {
                currentMillis = System.currentTimeMillis();
            }

            int arrayListColor = arrayListColorProperty.getValue() == null
                    ? Colors.PURPLE : arrayListColorProperty.getValue();
            int secondaryColor = secondaryArrayListColorProperty.getValue() == null
                    ? Colors.INDIGO : secondaryArrayListColorProperty.getValue();

            float y = topArrayList ? 3.0F : screenY - ROW_HEIGHT;
            boolean cFont = cFontProperty.getValue();
            int visibleModuleIndex = 0;

            for (Module module : moduleCache) {
                Translate translate = translate(module);
                String name = displayLabelCache.get(module);
                if (name == null) {
                    name = getDisplayLabel(module);
                    displayLabelCache.put(module, name);
                }
                float moduleWidth = fontRenderer.getWidth(name);
                boolean visible = module.isVisible();
                float targetX = screenX - moduleWidth - RIGHT_EDGE;

                if (visible) {
                    translate.animate(targetX, y);
                    if (!topArrayList) {
                        notificationYOffset += textHeight;
                    }
                    y += topArrayList ? ROW_HEIGHT : -ROW_HEIGHT;
                } else {
                    translate.animate(screenX + 4.0F, y);
                }

                float translateX = (float) translate.getX();
                float translateY = (float) translate.getY();
                if (!visible && translateX >= screenX - 0.5F) {
                    continue;
                }

                final float aOffset = (currentMillis + (visibleModuleIndex * 100L)) % ms / (ms / 2.0F);
                int aColor;
                switch (arrayListColorModeProperty.getValue()) {
                    case FADE:
                        aColor = RenderingUtils.fadeBetween(arrayListColor,
                                RenderingUtils.darker(arrayListColor, DARK_FACTOR), aOffset);
                        break;
                    case BLEND:
                        aColor = RenderingUtils.fadeBetween(arrayListColor, secondaryColor, aOffset);
                        break;
                    case RAINBOW:
                        aColor = RenderingUtils.getRainbow(currentMillis, 2000, visibleModuleIndex);
                        break;
                    default:
                        aColor = arrayListColor;
                        break;
                }

                // gamesense arraylist: right-aligned text, flat accent strip at the right edge.
                float nameHeight = fontRenderer.getHeight(name);
                MoonRender.rect(translateX - 2.0F, translateY + (cFont ? 0.0F : 1.0F), screenX - (translateX - 2.0F),
                        11.0F, 0x66000000);
                MoonRender.rect(screenX - 2.0F, translateY + (cFont ? 0.0F : 1.0F), 2.0F, 11.0F,
                        aColor | 0xFF000000);
                fontRenderer.drawStringWithShadow(name, translateX, translateY - (cFont ? 1.0F : 0.0F), -1);
                visibleModuleIndex++;
            }
        }

        if (notificationsProperty.getValue()) {
            NOTIFICATIONS.render(null, lockedResolution, true, notificationYOffset);
        }
    }
}
