package xyz.uwutils.gui.moon;

import org.lwjgl.opengl.GL11;
import xyz.uwutils.gui.font.TrueTypeFontRenderer;
import xyz.uwutils.gui.moon.ModuleCategory;
import xyz.uwutils.util.render.LockedResolution;
import xyz.uwutils.util.render.OGLUtils;
import xyz.uwutils.util.render.RenderingUtils;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Minimalist OpenMoon drawing kit: flat dark surfaces, crisp 1px borders,
 * closed rounded geometry, symmetric scissor stack, and vector glyphs.
 */
public final class MoonRender {

    public static final int PANEL_BG = 0xF00E0E0E;
    public static final int PANEL_OUTLINE = 0xFF2B2B2B;
    public static final int SEARCH_BG = 0xF5121212;
    public static final int SETTINGS_BG = 0x40000000;
    public static final int HEADER_TEXT = 0xFFEDEDED;
    public static final int TEXT = 0xFFDCDCDC;
    public static final int TEXT_DIM = 0xFFA9A9A9;
    public static final int TEXT_MUTED = 0xFF7C7C7C;
    public static final int TEXT_FAINT = 0xFF595959;
    public static final int DANGER = 0xFFD9534F;
    public static final int DANGER_TEXT = 0xFFFF8A85;
    public static final int WHITE_04 = 0x0AFFFFFF;
    public static final int WHITE_06 = 0x0FFFFFFF;
    public static final int WHITE_12 = 0x1CFFFFFF;
    public static final int DIVIDER = 0x14FFFFFF;
    public static final int SHADOW = 0xCC000000;
    public static final int WELL = 0x6E141414;
    public static final int WELL_STRONG = 0x8A0C0C0C;
    public static final int WELL_BORDER = 0x2EFFFFFF;
    public static final int DROPDOWN_BG = 0x5A121212;
    public static final int TOGGLE_OFF = 0x5A101010;
    public static final int TOGGLE_OFF_OUTLINE = 0xFF2B2B2B;
    public static final int OPTIONS_BG = 0xF5121212;

    private static float alpha = 1.0F;

    private MoonRender() {
    }

    public static float getAlpha() {
        return alpha;
    }

    public static void setAlpha(float value) {
        alpha = Math.max(0.0F, Math.min(1.0F, value));
    }

    private static int modulate(int color) {
        if (alpha >= 0.999F) {
            return color;
        }

        int a = Math.round(((color >>> 24) & 0xFF) * alpha);
        return (a << 24) | (color & 0xFFFFFF);
    }

    /* ------------------------------------------------------------------ wells */

    /**
     * Clean sunken input well: flat dark fill and crisp 0.75px border that
     * leans to the accent colour on focus/hover. No neon glow clutter.
     */
    public static void well(float x, float y, float width, float height, float radius, float accentMix, int accent) {
        float strength = clamp01(accentMix);
        rounded(x, y, width, height, radius, WELL);
        roundedOutline(x - 0.5F, y - 0.5F, width + 1.0F, height + 1.0F, radius + 0.5F, 0.75F,
                mix(WELL_BORDER, accent, strength));
    }

    /** Floating surface for dropdowns and pickers: flat dark panel + crisp rim. */
    public static void surface(float x, float y, float width, float height, float radius) {
        softShadow(x, y, width, height, radius, 5.0F);
        rounded(x, y, width, height, radius, OPTIONS_BG);
        roundedOutline(x - 0.5F, y - 0.5F, width + 1.0F, height + 1.0F, radius + 0.5F, 0.75F, PANEL_OUTLINE);
    }

    /** Soft outer halo built from stacked expanding rounded rects. */
    public static void glow(float x, float y, float width, float height, float radius, int color, float spread) {
        glow(x, y, width, height, radius, color, spread, 6);
    }

    public static void glow(float x, float y, float width, float height, float radius, int color, float spread, int layers) {
        // gamesense-style: no halos. Flat panels only.
    }

    /** Subtle 3-layer drop shadow. */
    public static void softShadow(float x, float y, float width, float height, float radius, float spread) {
        // gamesense-style: hard edges, no drop shadow.
    }

    /** Clean flat Moon slab: subtle shadow, solid body, crisp 1px rim. */
    public static void glass(float x, float y, float width, float height, float radius,
                             int top, int bottom, int rim) {
        softShadow(x, y, width, height, radius, 6.0F);
        roundedGradient(x, y, width, height, radius, top, bottom);
        roundedOutline(x - 0.5F, y - 0.5F, width + 1.0F, height + 1.0F, radius + 0.5F, 0.75F, rim);
    }

    public static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    /* ---------------------------------------------------------------- colour */

    public static int argb(int rgb, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255.0F)));
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    public static int withAlpha(int color, float alpha) {
        return argb(color & 0xFFFFFF, alpha * ((color >>> 24) / 255.0F));
    }

    public static int mix(int from, int to, float t) {
        t = Math.max(0.0F, Math.min(1.0F, t));
        int a = (int) (((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * t);
        int r = (int) (((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
        int g = (int) (((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
        int b = (int) ((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /* ------------------------------------------------------------- primitives */

    public static void rect(float x, float y, float width, float height, int color) {
        if (width <= 0.0F || height <= 0.0F) {
            return;
        }

        boolean culled = disableCull();
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glShadeModel(GL11.GL_FLAT);
        setColor(modulate(color));
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(x, y);
        GL11.glVertex2f(x, y + height);
        GL11.glVertex2f(x + width, y + height);
        GL11.glVertex2f(x + width, y);
        GL11.glEnd();
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        restoreCull(culled);
    }

    public static void outlineRect(float x, float y, float width, float height, float thickness, int color) {
        if (width <= 0.0F || height <= 0.0F || thickness <= 0.0F) {
            return;
        }
        float t = Math.min(thickness, Math.min(width, height) / 2.0F);
        rect(x, y, width, t, color);
        rect(x, y + height - t, width, t, color);
        rect(x, y + t, t, height - t * 2.0F, color);
        rect(x + width - t, y + t, t, height - t * 2.0F, color);
    }

    public static void gradient(float x, float y, float width, float height, int left, int right) {
        RenderingUtils.drawGradientRect(x, y, x + width, y + height, true, modulate(left), modulate(right));
    }

    public static void gradientV(float x, float y, float width, float height, int top, int bottom) {
        RenderingUtils.drawGradientRect(x, y, x + width, y + height, false, modulate(top), modulate(bottom));
    }

    /** Two-colour vertical fill clipped to a rounded rect (closed triangle fan). */
    public static void roundedGradient(float x, float y, float width, float height, float radius, int top, int bottom) {
        if (width <= 0.0F || height <= 0.0F) {
            return;
        }
        gradientV(x, y, width, height, top, bottom);
    }

    private static void gradientPerimeter(float x, float y, float width, float height, float radius,
                                          int steps, int top, int bottom) {
        float right = x + width;
        float bottomY = y + height;
        arcGradient(x + radius, y + radius, radius, 180.0F, 270.0F, steps, y, height, top, bottom);
        arcGradient(right - radius, y + radius, radius, 270.0F, 360.0F, steps, y, height, top, bottom);
        arcGradient(right - radius, bottomY - radius, radius, 0.0F, 90.0F, steps, y, height, top, bottom);
        arcGradient(x + radius, bottomY - radius, radius, 90.0F, 180.0F, steps, y, height, top, bottom);
        // Close triangle fan back to the starting perimeter vertex
        float t0 = clamp01((radius) / height);
        setColor(mix(top, bottom, t0));
        GL11.glVertex2f(x, y + radius);
    }

    private static void arcGradient(float cx, float cy, float radius, float from, float to,
                                    int steps, float baseY, float height, int top, int bottom) {
        for (int i = 0; i <= steps; i++) {
            double angle = Math.toRadians(from + (to - from) * i / steps);
            float py = cy + (float) Math.sin(angle) * radius;
            float t = clamp01((py - baseY) / height);
            setColor(mix(top, bottom, t));
            GL11.glVertex2f(cx + (float) Math.cos(angle) * radius, py);
        }
    }

    public static void circle(float cx, float cy, float radius, int color) {
        if (radius <= 0.0F) {
            return;
        }
        rect(cx - radius, cy - radius, radius * 2.0F, radius * 2.0F, color);
    }

    public static void rounded(float x, float y, float width, float height, float radius, int color) {
        rect(x, y, width, height, color);
    }

    public static void rounded(float x, float y, float width, float height,
                               float rTL, float rTR, float rBR, float rBL, int color) {
        rect(x, y, width, height, color);
    }

    public static void roundedOutline(float x, float y, float width, float height, float radius, float thickness, int color) {
        outlineRect(x, y, width, height, thickness, color);
    }

    public static void triangle(float x1, float y1, float x2, float y2, float x3, float y3, int color) {
        boolean culled = disableCull();
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glShadeModel(GL11.GL_FLAT);
        setColor(modulate(color));
        GL11.glBegin(GL11.GL_TRIANGLES);
        GL11.glVertex2f(x1, y1);
        GL11.glVertex2f(x2, y2);
        GL11.glVertex2f(x3, y3);
        GL11.glEnd();
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        restoreCull(culled);
    }

    /** Rotated arrow head used for chevrons. Angle in degrees, 0 points up. */
    public static void chevron(float cx, float cy, float size, float angle, int color) {
        double a = Math.toRadians(angle);
        float cos = (float) Math.cos(a);
        float sin = (float) Math.sin(a);
        float h = size * 0.5F;
        float tipX = cx;
        float tipY = cy - h;
        float leftX = cx - h;
        float leftY = cy + h;
        float rightX = cx + h;
        float rightY = cy + h;

        triangle(
                cx + (tipX - cx) * cos - (tipY - cy) * sin,
                cy + (tipX - cx) * sin + (tipY - cy) * cos,
                cx + (leftX - cx) * cos - (leftY - cy) * sin,
                cy + (leftX - cx) * sin + (leftY - cy) * cos,
                cx + (rightX - cx) * cos - (rightY - cy) * sin,
                cy + (rightX - cx) * sin + (rightY - cy) * cos,
                color);
    }

    public static void line(float x1, float y1, float x2, float y2, float width, int color) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);

        if (len < 0.0001F) {
            return;
        }

        float nx = -dy / len * width / 2.0F;
        float ny = dx / len * width / 2.0F;
        boolean culled = disableCull();
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glShadeModel(GL11.GL_FLAT);
        setColor(modulate(color));
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(x1 + nx, y1 + ny);
        GL11.glVertex2f(x2 + nx, y2 + ny);
        GL11.glVertex2f(x2 - nx, y2 - ny);
        GL11.glVertex2f(x1 - nx, y1 - ny);
        GL11.glEnd();
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        restoreCull(culled);
    }

    public static void ring(float cx, float cy, float radius, float width, int color) {
        int segments = 18;
        float inner = Math.max(0.0F, radius - width);
        boolean culled = disableCull();
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glShadeModel(GL11.GL_FLAT);
        setColor(modulate(color));
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);

        for (int i = 0; i <= segments; i++) {
            double a = Math.PI * 2.0 * i / segments;
            float cos = (float) Math.cos(a);
            float sin = (float) Math.sin(a);
            GL11.glVertex2f(cx + cos * radius, cy + sin * radius);
            GL11.glVertex2f(cx + cos * inner, cy + sin * inner);
        }

        GL11.glEnd();
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        restoreCull(culled);
    }

    /* ---------------------------------------------------------------- scissor */

    /**
     * Scissor stack: nested calls intersect with the enclosing box instead of
     * replacing it, and always push so beginScissor/endScissor stay balanced.
     */
    private static final Deque<float[]> SCISSORS = new ArrayDeque<>();
    private static final Deque<LockedResolution> SCISSOR_TARGETS = new ArrayDeque<>();

    public static void beginScissor(LockedResolution resolution, float x, float y, float width, float height) {
        if (width <= 0.0F || height <= 0.0F) {
            SCISSORS.push(new float[]{0.0F, 0.0F, 0.0F, 0.0F});
            SCISSOR_TARGETS.push(resolution);
            applyScissor(resolution, 0.0F, 0.0F, 0.0F, 0.0F);
            return;
        }

        float x0 = x;
        float y0 = y;
        float x1 = x + width;
        float y1 = y + height;
        float[] parent = SCISSORS.peek();

        if (parent != null) {
            x0 = Math.max(x0, parent[0]);
            y0 = Math.max(y0, parent[1]);
            x1 = Math.min(x1, parent[0] + parent[2]);
            y1 = Math.min(y1, parent[1] + parent[3]);
        }

        if (x1 <= x0 || y1 <= y0) {
            x1 = x0;
            y1 = y0;
        }

        SCISSORS.push(new float[]{x0, y0, x1 - x0, y1 - y0});
        SCISSOR_TARGETS.push(resolution);
        applyScissor(resolution, x0, y0, x1 - x0, y1 - y0);
    }

    public static void endScissor() {
        if (!SCISSORS.isEmpty()) {
            SCISSORS.pop();
        }

        if (!SCISSOR_TARGETS.isEmpty()) {
            SCISSOR_TARGETS.pop();
        }

        float[] parent = SCISSORS.peek();

        if (parent == null) {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            return;
        }

        applyScissor(SCISSOR_TARGETS.peek(), parent[0], parent[1], parent[2], parent[3]);
    }

    public static void pushScissor(LockedResolution resolution, float x, float y, float width, float height) {
        beginScissor(resolution, x, y, width, height);
    }

    public static void popScissor() {
        endScissor();
    }

    private static void applyScissor(LockedResolution resolution, float x, float y, float width, float height) {
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        OGLUtils.startScissorBox(resolution,
                (int) Math.floor(x),
                (int) Math.floor(y),
                (int) Math.ceil(width),
                (int) Math.ceil(height));
    }

    /* ------------------------------------------------------------------- text */

    public static void string(TrueTypeFontRenderer font, String text, float x, float y, int color) {
        font.drawString(text, x, y, modulate(color));
    }

    public static void stringShadow(TrueTypeFontRenderer font, String text, float x, float y, int color) {
        font.drawStringWithShadow(text, x, y, modulate(color));
    }

    /** Vertically centres a string on {@code centerY} using consistent cap metrics. */
    public static void stringCenter(TrueTypeFontRenderer font, String text, float x, float centerY, int color) {
        float lineHeight = font.getHeight("Ag");
        font.drawString(text, x, centerY - lineHeight / 2.0F, modulate(color));
    }

    /** Vertically centres and horizontally centres on {@code centerX}. */
    public static void stringCenterX(TrueTypeFontRenderer font, String text, float centerX, float centerY, int color) {
        float lineHeight = font.getHeight("Ag");
        font.drawString(text, centerX - font.getWidth(text) / 2.0F, centerY - lineHeight / 2.0F, modulate(color));
    }

    /** Crisp semibold pass (uses native SemiBold fonts for TITLE/TINY). */
    public static void stringBold(TrueTypeFontRenderer font, String text, float x, float centerY, int color) {
        float lineHeight = font.getHeight("Ag");
        float y = centerY - lineHeight / 2.0F;
        int shaded = modulate(color);
        font.drawString(text, x, y, shaded);
        if (font != MoonFonts.TITLE && font != MoonFonts.TINY
                && font != MoonFonts.TOUR_TITLE && font != MoonFonts.TOUR_SMALL) {
            font.drawString(text, x + 0.32F, y, shaded);
        }
    }

    public static void stringBoldCenterX(TrueTypeFontRenderer font, String text, float centerX, float centerY, int color) {
        stringBold(font, text, centerX - font.getWidth(text) / 2.0F, centerY, color);
    }

    public static String trim(TrueTypeFontRenderer font, String text, float maxWidth) {
        if (text == null || text.isEmpty() || font.getWidth(text) <= maxWidth) {
            return text == null ? "" : text;
        }

        String ellipsis = "...";
        float ellipsisWidth = font.getWidth(ellipsis);
        StringBuilder builder = new StringBuilder();

        for (int i = 0; i < text.length(); i++) {
            String candidate = builder.toString() + text.charAt(i);

            if (font.getWidth(candidate) + ellipsisWidth > maxWidth) {
                break;
            }

            builder.append(text.charAt(i));
        }

        return builder + ellipsis;
    }

    /* ------------------------------------------------------------------ glyphs */

    public static void iconCloud(float x, float y, float size, int color) {
        rounded(x + size * 0.06F, y + size * 0.52F, size * 0.88F, size * 0.34F, size * 0.17F, color);
        rounded(x + size * 0.08F, y + size * 0.38F, size * 0.40F, size * 0.40F, size * 0.20F, color);
        rounded(x + size * 0.27F, y + size * 0.13F, size * 0.48F, size * 0.48F, size * 0.24F, color);
        rounded(x + size * 0.54F, y + size * 0.36F, size * 0.38F, size * 0.38F, size * 0.19F, color);
    }

    public static void iconSearch(float x, float y, float size, int color) {
        ring(x + size * 0.42F, y + size * 0.42F, size * 0.32F, Math.max(1.0F, size * 0.11F), color);
        line(x + size * 0.64F, y + size * 0.64F, x + size * 0.90F, y + size * 0.90F, Math.max(1.0F, size * 0.11F), color);
    }

    public static void iconClose(float x, float y, float size, int color) {
        float pad = size * 0.28F;
        line(x + pad, y + pad, x + size - pad, y + size - pad, Math.max(1.0F, size * 0.1F), color);
        line(x + size - pad, y + pad, x + pad, y + size - pad, Math.max(1.0F, size * 0.1F), color);
    }

    public static void iconSliders(float x, float y, float size, int color) {
        float w = Math.max(1.0F, size * 0.1F);
        float rows = size * 0.24F;

        for (int i = 0; i < 3; i++) {
            float ly = y + size * (0.2F + i * 0.3F);
            line(x + size * 0.06F, ly, x + size * 0.94F, ly, w, color);
        }

        rounded(x + size * 0.24F, y + rows - size * 0.07F, size * 0.14F, size * 0.14F, size * 0.07F, color);
        rounded(x + size * 0.58F, y + rows + size * 0.23F, size * 0.14F, size * 0.14F, size * 0.07F, color);
        rounded(x + size * 0.40F, y + rows + size * 0.53F, size * 0.14F, size * 0.14F, size * 0.07F, color);
    }

    public static void iconCloseCircle(float x, float y, float size, int color) {
        iconClose(x, y, size, color);
    }

    public static void iconReset(float x, float y, float size, int color) {
        float w = Math.max(1.0F, size * 0.1F);
        float cx = x + size * 0.5F;
        float cy = y + size * 0.52F;
        float r = size * 0.33F;
        int segments = 12;
        float lastX = 0.0F;
        float lastY = 0.0F;

        for (int i = 0; i <= segments; i++) {
            double a = Math.toRadians(-40.0 + 320.0 * i / segments);
            float px = cx + (float) Math.cos(a) * r;
            float py = cy + (float) Math.sin(a) * r;

            if (i > 0) {
                line(lastX, lastY, px, py, w, color);
            }

            lastX = px;
            lastY = py;
        }

        triangle(x + size * 0.62F, y + size * 0.10F,
                x + size * 0.84F, y + size * 0.24F,
                x + size * 0.58F, y + size * 0.33F, color);
    }

    public static void iconCheck(float x, float y, float size, int color) {
        float w = Math.max(1.0F, size * 0.11F);
        line(x + size * 0.16F, y + size * 0.52F, x + size * 0.42F, y + size * 0.78F, w, color);
        line(x + size * 0.42F, y + size * 0.78F, x + size * 0.86F, y + size * 0.22F, w, color);
    }

    public static void iconArrow(float x, float y, float size, int color) {
        float w = Math.max(1.0F, size * 0.1F);
        line(x + size * 0.18F, y + size * 0.5F, x + size * 0.82F, y + size * 0.5F, w, color);
        line(x + size * 0.58F, y + size * 0.26F, x + size * 0.84F, y + size * 0.5F, w, color);
        line(x + size * 0.84F, y + size * 0.5F, x + size * 0.58F, y + size * 0.74F, w, color);
    }

    public static void iconTrash(float x, float y, float size, int color) {
        float w = Math.max(1.0F, size * 0.1F);
        roundedOutline(x + size * 0.22F, y + size * 0.28F, size * 0.56F, size * 0.62F, 1.5F, w, color);
        line(x + size * 0.12F, y + size * 0.2F, x + size * 0.88F, y + size * 0.2F, w, color);
        line(x + size * 0.38F, y + size * 0.12F, x + size * 0.62F, y + size * 0.12F, w, color);
    }

    public static void categoryIcon(ModuleCategory category, float x, float y, float size, int color) {
        float w = Math.max(1.0F, size * 0.1F);

        switch (category) {
            case COMBAT:
                line(x + size * 0.18F, y + size * 0.82F, x + size * 0.78F, y + size * 0.22F, w * 1.25F, color);
                line(x + size * 0.62F, y + size * 0.16F, x + size * 0.84F, y + size * 0.38F, w, color);
                line(x + size * 0.14F, y + size * 0.62F, x + size * 0.38F, y + size * 0.86F, w, color);
                break;
            case MOVEMENT:
                line(x + size * 0.16F, y + size * 0.22F, x + size * 0.50F, y + size * 0.50F, w, color);
                line(x + size * 0.50F, y + size * 0.50F, x + size * 0.16F, y + size * 0.78F, w, color);
                line(x + size * 0.44F, y + size * 0.22F, x + size * 0.78F, y + size * 0.50F, w, color);
                line(x + size * 0.78F, y + size * 0.50F, x + size * 0.44F, y + size * 0.78F, w, color);
                break;
            case PLAYER:
                ring(x + size * 0.5F, y + size * 0.32F, size * 0.20F, w, color);
                line(x + size * 0.18F, y + size * 0.86F, x + size * 0.28F, y + size * 0.62F, w, color);
                line(x + size * 0.28F, y + size * 0.62F, x + size * 0.72F, y + size * 0.62F, w, color);
                line(x + size * 0.72F, y + size * 0.62F, x + size * 0.82F, y + size * 0.86F, w, color);
                break;
            case VISUAL:
                line(x + size * 0.1F, y + size * 0.5F, x + size * 0.34F, y + size * 0.26F, w, color);
                line(x + size * 0.34F, y + size * 0.26F, x + size * 0.66F, y + size * 0.26F, w, color);
                line(x + size * 0.66F, y + size * 0.26F, x + size * 0.9F, y + size * 0.5F, w, color);
                line(x + size * 0.9F, y + size * 0.5F, x + size * 0.66F, y + size * 0.74F, w, color);
                line(x + size * 0.66F, y + size * 0.74F, x + size * 0.34F, y + size * 0.74F, w, color);
                line(x + size * 0.34F, y + size * 0.74F, x + size * 0.1F, y + size * 0.5F, w, color);
                rounded(x + size * 0.41F, y + size * 0.41F, size * 0.18F, size * 0.18F, size * 0.09F, color);
                break;
            case EXPLOITS:
                line(x + size * 0.62F, y + size * 0.06F, x + size * 0.24F, y + size * 0.54F, w, color);
                line(x + size * 0.24F, y + size * 0.54F, x + size * 0.48F, y + size * 0.54F, w, color);
                line(x + size * 0.48F, y + size * 0.54F, x + size * 0.38F, y + size * 0.94F, w, color);
                line(x + size * 0.38F, y + size * 0.94F, x + size * 0.78F, y + size * 0.44F, w, color);
                line(x + size * 0.78F, y + size * 0.44F, x + size * 0.54F, y + size * 0.44F, w, color);
                line(x + size * 0.54F, y + size * 0.44F, x + size * 0.62F, y + size * 0.06F, w, color);
                break;
            default:
                iconSliders(x, y, size, color);
        }
    }

    public static void iconCrow(float x, float y, float size, int color) {
        float w = Math.max(1.0F, size * 0.1F);
        line(x + size * 0.12F, y + size * 0.62F, x + size * 0.34F, y + size * 0.40F, w, color);
        line(x + size * 0.34F, y + size * 0.40F, x + size * 0.58F, y + size * 0.46F, w, color);
        line(x + size * 0.58F, y + size * 0.46F, x + size * 0.86F, y + size * 0.30F, w, color);
        line(x + size * 0.86F, y + size * 0.30F, x + size * 0.68F, y + size * 0.58F, w, color);
        line(x + size * 0.68F, y + size * 0.58F, x + size * 0.38F, y + size * 0.62F, w, color);
        line(x + size * 0.38F, y + size * 0.62F, x + size * 0.12F, y + size * 0.82F, w, color);
        rounded(x + size * 0.56F, y + size * 0.40F, size * 0.08F, size * 0.08F, size * 0.04F, color);
    }

    /* ---------------------------------------------------------------- internals */

    /**
     * Face culling is still enabled from the world pass when the GUI renders.
     * Every vector primitive disables it for its own draw and restores the
     * previous state, so winding order never decides whether a control shows.
     */
    private static boolean disableCull() {
        boolean enabled = GL11.glIsEnabled(GL11.GL_CULL_FACE);

        if (enabled) {
            GL11.glDisable(GL11.GL_CULL_FACE);
        }

        return enabled;
    }

    private static void restoreCull(boolean enabled) {
        if (enabled) {
            GL11.glEnable(GL11.GL_CULL_FACE);
        }
    }

    private static void setColor(int color) {
        float a = ((color >>> 24) & 0xFF) / 255.0F;
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        GL11.glColor4f(r, g, b, a);
    }

    private static void perimeter(float x, float y, float width, float height,
                                  float rTL, float rTR, float rBR, float rBL, int steps) {
        float right = x + width;
        float bottom = y + height;

        arcPoints(x + rTL, y + rTL, rTL, 180.0F, 270.0F, steps);
        arcPoints(right - rTR, y + rTR, rTR, 270.0F, 360.0F, steps);
        arcPoints(right - rBR, bottom - rBR, rBR, 0.0F, 90.0F, steps);
        arcPoints(x + rBL, bottom - rBL, rBL, 90.0F, 180.0F, steps);
        // Close triangle fan back to the starting perimeter vertex
        GL11.glVertex2f(x, y + rTL);
    }

    private static void arcPoints(float cx, float cy, float radius, float from, float to, int steps) {
        if (radius <= 0.001F) {
            GL11.glVertex2f(cx, cy);
            return;
        }
        for (int i = 0; i <= steps; i++) {
            double angle = Math.toRadians(from + (to - from) * i / steps);
            GL11.glVertex2f(cx + (float) Math.cos(angle) * radius,
                    cy + (float) Math.sin(angle) * radius);
        }
    }

    private static void ring(float x, float y, float width, float height,
                             float outer, float inner, float thickness, int steps) {
        float right = x + width;
        float bottom = y + height;

        float inTLx = x + thickness + inner;
        float inTLy = y + thickness + inner;
        float inTRx = right - thickness - inner;
        float inTRy = y + thickness + inner;
        float inBRx = right - thickness - inner;
        float inBRy = bottom - thickness - inner;
        float inBLx = x + thickness + inner;
        float inBLy = bottom - thickness - inner;

        arcRing(x + outer, y + outer, outer, inTLx, inTLy, inner, 180.0F, 270.0F, steps);
        arcRing(right - outer, y + outer, outer, inTRx, inTRy, inner, 270.0F, 360.0F, steps);
        arcRing(right - outer, bottom - outer, outer, inBRx, inBRy, inner, 0.0F, 90.0F, steps);
        arcRing(x + outer, bottom - outer, outer, inBLx, inBLy, inner, 90.0F, 180.0F, steps);
        // Close triangle strip back to the first outer/inner vertex pair at 180 deg
        GL11.glVertex2f(x, y + outer);
        GL11.glVertex2f(x + thickness, inTLy);
    }

    private static void arcRing(float cxOut, float cyOut, float outer,
                                float cxIn, float cyIn, float inner,
                                float from, float to, int steps) {
        for (int i = 0; i <= steps; i++) {
            double angle = Math.toRadians(from + (to - from) * i / steps);
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);
            GL11.glVertex2f(cxOut + cos * outer, cyOut + sin * outer);
            GL11.glVertex2f(cxIn + cos * inner, cyIn + sin * inner);
        }
    }
}
