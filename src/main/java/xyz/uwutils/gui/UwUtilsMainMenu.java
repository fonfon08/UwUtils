package xyz.uwutils.gui;

import org.lwjgl.opengl.GL11;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiLanguage;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiSelectWorld;
import net.minecraft.client.gui.GuiYesNoCallback;
import xyz.uwutils.gui.alt.GuiKuroAltManager;
import xyz.uwutils.gui.font.TrueTypeFontRenderer;
import xyz.uwutils.gui.moon.MoonRender;
import xyz.uwutils.util.render.TTFUtils;

import java.io.IOException;

/**
 * uwutils main menu: flat violet-black backdrop, a single crescent mark,
 * lowercase wordmark, and quiet text navigation.
 */
public class UwUtilsMainMenu extends GuiScreen implements GuiYesNoCallback {

    private static final String BRAND = "UwUtils";
    private static final String VERSION = "1.0.1";
    private static final String TAGLINE = "made by fonfon";

    private static final int[] IDS = {1, 2, 0, 5, 6, 4};
    private static final String[] LABELS = {
            "Singleplayer", "Multiplayer", "Options", "Language", "Alt Manager", "Quit"};

    private static final float NAV_PAD_X = 10.0F;
    private static final float NAV_PAD_Y = 4.0F;
    private static final float NAV_GAP = 8.0F;

    private static TrueTypeFontRenderer brandFont;
    private static TrueTypeFontRenderer navFont;
    private static TrueTypeFontRenderer tagFont;

    private final int[][] navBounds = new int[LABELS.length][4];
    private final float[] navRawWidths = new float[LABELS.length];
    private final float[] navHover = new float[LABELS.length];

    private float titleScale = 1.0F;
    private float titleHeightPx = 32.0F;
    private float titleCenterY;
    private float navScale = 1.0F;
    private float navPillHeight;
    private float navX;
    private float navY;

    private static TrueTypeFontRenderer load(String fileName, int size, int fallbackStyle) {
        java.awt.Font font = TTFUtils.getFontFromLocation(fileName, size);
        if (font == null) {
            font = new java.awt.Font("SansSerif", fallbackStyle, size);
        }
        return new TrueTypeFontRenderer(font, true, true);
    }

    /**
     * Builds the three menu fonts once. Every step is guarded: a missing asset
     * must never leave initGui half-done, because displayGuiScreen would then
     * hold a screen with zero size and the menu stops taking input.
     */
    private static void ensureFonts() {
        if (brandFont != null) {
            return;
        }

        brandFont = load("Silkscreen-Regular.ttf", 84, java.awt.Font.BOLD);
        brandFont.generateTextures();

        navFont = load("Silkscreen-Regular.ttf", 20, java.awt.Font.PLAIN);
        navFont.generateTextures();

        tagFont = load("Silkscreen-Regular.ttf", 13, java.awt.Font.PLAIN);
        tagFont.generateTextures();
    }

    /**
     * Returns true if this GUI should pause the game when it is displayed in single-player
     */
    public boolean doesGuiPauseGame() {
        return false;
    }

    protected void keyTyped(char typedChar, int keyCode) throws IOException {
    }

    public void initGui() {
        ensureFonts();
        for (int i = 0; i < navHover.length; i++) {
            navHover[i] = 0.0F;
        }
        this.layout();
    }

    private void layout() {
        ensureFonts();

        float rawNavW = 0.0F;
        this.navPillHeight = navFont.getHeight("Ag") + NAV_PAD_Y * 2.0F;

        for (int i = 0; i < LABELS.length; i++) {
            this.navRawWidths[i] = navFont.getWidth(LABELS[i]) + NAV_PAD_X * 2.0F;
            rawNavW += this.navRawWidths[i];

            if (i < LABELS.length - 1) {
                rawNavW += NAV_GAP;
            }
        }

        this.navScale = Math.max(0.3F, Math.min(1.0F, (this.width - 24.0F) / Math.max(1.0F, rawNavW)));
        this.navX = (this.width - rawNavW * this.navScale) / 2.0F;
        this.navY = this.height - this.navPillHeight * this.navScale - 24.0F;

        float rawX = 0.0F;
        for (int i = 0; i < LABELS.length; i++) {
            float pillW = this.navRawWidths[i];
            float px = this.navX + rawX * this.navScale;
            this.navBounds[i] = new int[]{
                    (int) Math.floor(px),
                    (int) Math.floor(this.navY),
                    (int) Math.ceil(pillW * this.navScale),
                    (int) Math.ceil(this.navPillHeight * this.navScale)};
            rawX += pillW + NAV_GAP;
        }

        String title = BRAND;
        float titleWidth = brandFont.getWidth(title);
        float titleHeight = brandFont.getHeight(title);
        float widthScale = (this.width * 0.62F) / Math.max(1.0F, titleWidth);
        float heightScale = (this.height * 0.22F) / Math.max(1.0F, titleHeight);
        this.titleScale = Math.max(0.35F, Math.min(2.1F, Math.min(widthScale, heightScale)));
        this.titleHeightPx = titleHeight * this.titleScale;
        this.titleCenterY = Math.max(70.0F,
                Math.min(this.height * 0.44F, this.navY - 62.0F));
    }

    protected void actionPerformed(GuiButton button) throws IOException {
        this.activate(button.id);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (mouseButton != 0) {
            return;
        }

        this.layout();

        for (int i = 0; i < this.navBounds.length; i++) {
            int[] b = this.navBounds[i];

            if (inside(mouseX, mouseY, b[0], b[1], b[2], b[3])) {
                this.activate(IDS[i]);
                return;
            }
        }
    }

    private void activate(int id) throws IOException {
        if (id == 0) {
            this.mc.displayGuiScreen(new GuiOptions(this, this.mc.gameSettings));
        } else if (id == 5) {
            this.mc.displayGuiScreen(new GuiLanguage(this, this.mc.gameSettings, this.mc.getLanguageManager()));
        } else if (id == 1) {
            this.mc.displayGuiScreen(new GuiSelectWorld(this));
        } else if (id == 2) {
            this.mc.displayGuiScreen(new GuiMultiplayer(this));
        } else if (id == 6) {
            this.mc.displayGuiScreen(new GuiKuroAltManager(this));
        } else if (id == 4) {
            this.mc.shutdown();
        }
    }

    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.layout();

        MoonRender.setAlpha(1.0F);
        MoonRender.gradientV(0.0F, 0.0F, this.width, this.height, 0xFF070A12, 0xFF0E1626);
        this.drawHeader();
        this.drawTitle();
        this.drawNav(mouseX, mouseY);

        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    private void drawHeader() {
        drawCrescent(20.0F, 20.0F, 5.0F, 0xCCDCE9FF);
        tagFont.drawString(BRAND, 30.0F, 14.0F, 0x99A8C4E8);

        String version = VERSION;
        float versionWidth = tagFont.getWidth(version);
        tagFont.drawString(version, this.width - 16.0F - versionWidth, 14.0F, 0x668FA6C8);
    }

    private void drawTitle() {
        float centerX = this.width / 2.0F;
        float crescentR = Math.max(7.0F, Math.min(11.0F, this.width * 0.011F));
        drawCrescent(centerX, this.titleCenterY - this.titleHeightPx / 2.0F - crescentR - 17.0F,
                crescentR, 0xFFE4F0FF);

        String title = BRAND;
        float textWidth = brandFont.getWidth(title);
        float textHeight = brandFont.getHeight(title);

        GL11.glPushMatrix();
        GL11.glTranslatef(centerX, this.titleCenterY, 0.0F);
        GL11.glScalef(this.titleScale, this.titleScale, 1.0F);
        brandFont.drawString(title, -textWidth / 2.0F, -textHeight / 2.0F + 1.5F, 0x66000000);
        brandFont.drawString(title, -textWidth / 2.0F, -textHeight / 2.0F, 0xFFF2F7FF);
        GL11.glPopMatrix();

        float tagWidth = tagFont.getWidth(TAGLINE);
        tagFont.drawString(TAGLINE,
                centerX - tagWidth / 2.0F,
                this.titleCenterY + this.titleHeightPx / 2.0F + 12.0F,
                0xAAB9D0F0);
    }

    private void drawNav(int mouseX, int mouseY) {
        GL11.glPushMatrix();
        GL11.glTranslatef(this.navX, this.navY, 0.0F);
        GL11.glScalef(this.navScale, this.navScale, 1.0F);

        float rawX = 0.0F;

        for (int i = 0; i < LABELS.length; i++) {
            int[] bound = this.navBounds[i];
            boolean over = inside(mouseX, mouseY, bound[0], bound[1], bound[2], bound[3]);
            this.navHover[i] += ((over ? 1.0F : 0.0F) - this.navHover[i]) * 0.28F;
            float hover = this.navHover[i];
            float pillWidth = this.navRawWidths[i];

            if (hover > 0.01F) {
                MoonRender.rounded(rawX, 0.0F, pillWidth, this.navPillHeight, 6.0F,
                        MoonRender.argb(0x6EA8FE, 0.10F * hover));
            }

            int color = MoonRender.mix(0xFF8AA0C4, 0xFFF4F9FF, hover);
            MoonRender.stringCenterX(navFont, LABELS[i],
                    rawX + pillWidth / 2.0F, this.navPillHeight / 2.0F, color);

            rawX += pillWidth + NAV_GAP;
        }

        GL11.glPopMatrix();
    }

    private static void drawCrescent(float cx, float cy, float radius, int color) {
        float cutRadius = radius * 0.84F;
        float distance = radius * 0.48F;
        double phi = Math.toRadians(-38.0D);
        double ux = Math.cos(phi);
        double uy = Math.sin(phi);
        double a = (radius * radius - cutRadius * cutRadius + distance * distance)
                / (2.0D * distance);
        double hSq = radius * radius - a * a;

        if (hSq <= 0.0001D) {
            MoonRender.circle(cx, cy, radius, color);
            return;
        }

        double h = Math.sqrt(hSq);
        double theta = Math.atan2(h, a);
        double g1 = Math.atan2(h, a - distance);
        double outerSweep = Math.PI * 2.0D - 2.0D * theta;
        double innerSweep = Math.PI * 2.0D - 2.0D * g1;
        float cutX = cx + (float) (ux * distance);
        float cutY = cy + (float) (uy * distance);

        boolean culled = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        if (culled) {
            GL11.glDisable(GL11.GL_CULL_FACE);
        }

        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glShadeModel(GL11.GL_FLAT);
        GL11.glColor4f(((color >> 16) & 0xFF) / 255.0F,
                ((color >> 8) & 0xFF) / 255.0F,
                (color & 0xFF) / 255.0F,
                ((color >>> 24) & 0xFF) / 255.0F);

        int segments = 32;
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= segments; i++) {
            double t = i / (double) segments;
            double outerAngle = phi + theta + t * outerSweep;
            double innerAngle = phi + g1 + t * innerSweep;
            GL11.glVertex2d(cx + Math.cos(outerAngle) * radius,
                    cy + Math.sin(outerAngle) * radius);
            GL11.glVertex2d(cutX + Math.cos(innerAngle) * cutRadius,
                    cutY + Math.sin(innerAngle) * cutRadius);
        }
        GL11.glEnd();

        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        if (culled) {
            GL11.glEnable(GL11.GL_CULL_FACE);
        }
    }

    private static boolean inside(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }
}
