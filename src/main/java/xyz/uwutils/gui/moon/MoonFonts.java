package xyz.uwutils.gui.moon;

import xyz.uwutils.gui.font.TrueTypeFontRenderer;
import xyz.uwutils.util.render.TTFUtils;

import java.awt.Font;

/** Font set for UwUtils: Silkscreen Regular at every size, with safe fallbacks. */
public final class MoonFonts {

    public static final TrueTypeFontRenderer TITLE;
    public static final TrueTypeFontRenderer BODY;
    public static final TrueTypeFontRenderer SMALL;
    public static final TrueTypeFontRenderer TINY;
    /** Full-size pass (1px per glyph pixel) for the onboarding card. */
    public static final TrueTypeFontRenderer TOUR_TITLE;
    public static final TrueTypeFontRenderer TOUR_BODY;
    public static final TrueTypeFontRenderer TOUR_SMALL;

    static {
        TITLE = new TrueTypeFontRenderer(loadFont("Silkscreen-Regular.ttf", 21), true, true);
        BODY = new TrueTypeFontRenderer(loadFont("Silkscreen-Regular.ttf", 17), true, true);
        SMALL = new TrueTypeFontRenderer(loadFont("Silkscreen-Regular.ttf", 15), true, true);
        TINY = new TrueTypeFontRenderer(loadFont("Silkscreen-Regular.ttf", 12), true, true);
        TOUR_TITLE = new TrueTypeFontRenderer(loadFont("Silkscreen-Regular.ttf", 21), true, true, 1.0F);
        TOUR_BODY = new TrueTypeFontRenderer(loadFont("Silkscreen-Regular.ttf", 14), true, true, 1.0F);
        TOUR_SMALL = new TrueTypeFontRenderer(loadFont("Silkscreen-Regular.ttf", 11), true, true, 1.0F);

        TITLE.generateTextures();
        BODY.generateTextures();
        SMALL.generateTextures();
        TINY.generateTextures();
        TOUR_TITLE.generateTextures();
        TOUR_BODY.generateTextures();
        TOUR_SMALL.generateTextures();
    }

    private static Font loadFont(String fileName, int size) {
        Font font = TTFUtils.getFontFromLocation(fileName, size);
        if (font != null) {
            return font;
        }
        Font fallback = TTFUtils.getFontFromLocation("font.ttf", size);
        if (fallback != null) {
            return fallback;
        }
        return new Font("SansSerif", Font.PLAIN, size);
    }

    private MoonFonts() {
    }
}
