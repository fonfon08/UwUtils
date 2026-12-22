package xyz.uwutils.util;

import xyz.uwutils.module.setting.SliderSetting;
import xyz.uwutils.property.Property;

import java.awt.Color;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * User-configured theme: a solid colour or an animated two-colour gradient,
 * picked from the Appearance panel (Theme Color / Gradient / Gradient Color).
 */
public final class Theme {
    public static final Property<Integer> COLOR = new Property<Integer>("Theme Color", 0xFFFDFDFD);
    public static final Property<Boolean> GRADIENT = new Property<Boolean>("Gradient", Boolean.TRUE);
    public static final Property<Integer> COLOR_2 = new Property<Integer>("Gradient Color", 0xFFD2E1E6, GRADIENT::getValue);

    /** Legacy preset names scripts may still pass to getThemeRGB; their old primary colour. */
    private static final Map<String, Integer> LEGACY = new HashMap<String, Integer>();

    static {
        LEGACY.put("aurora", 0xFF7800C8);
        LEGACY.put("cherry", 0xFFFFC8C8);
        LEGACY.put("cotton candy", 0xFF63F9FF);
        LEGACY.put("flare", 0xFFF12711);
        LEGACY.put("flower", 0xFFD7A6E7);
        LEGACY.put("forest", 0xFF228B22);
        LEGACY.put("frost", 0xFFFDFDFD);
        LEGACY.put("gold", 0xFFFFFA00);
        LEGACY.put("grayscale", 0xFFF0F0F0);
        LEGACY.put("inferno", 0xFFFF3300);
        LEGACY.put("royal", 0xFF7DCCF1);
        LEGACY.put("sandstorm", 0xFFC2B280);
        LEGACY.put("sky", 0xFF8CFEFA);
        LEGACY.put("vine", 0xFF00FF19);
    }

    public static SliderSetting timeMultiplier;

    private Theme() {
    }

    public static boolean isGradient() {
        return Boolean.TRUE.equals(GRADIENT.getValue());
    }

    public static int first() {
        Integer value = COLOR.getValue();
        return 0xFF000000 | (value == null ? 0xFFFFFF : value & 0xFFFFFF);
    }

    public static int second() {
        if (!isGradient()) {
            return first();
        }
        Integer value = COLOR_2.getValue();
        return 0xFF000000 | (value == null ? 0xFFFFFF : value & 0xFFFFFF);
    }

    public static int getRGB(double d) {
        int a = first();
        if (!isGradient()) {
            return a;
        }
        return gradient(false, new Color(a), new Color(second()), d);
    }

    public static int[] getRGBArr() {
        int a = first();
        if (!isGradient()) {
            return new int[]{a, a};
        }
        return new int[]{a, second()};
    }

    /** Colour for a theme name passed from a script; legacy names keep their old primary colour. */
    public static int getThemeRGB(String name) {
        if (name == null) {
            return 0;
        }
        String key = name.trim().toLowerCase(Locale.ROOT);
        if (key.equals("default")) {
            return getRGB(0.0);
        }
        if (key.equals("rainbow")) {
            return RenderUtils.rainbow(2L, 0L);
        }
        Integer fixed = LEGACY.get(key);
        return fixed == null ? 0 : fixed;
    }

    public static int gradient(boolean rainbow, Color color, Color color2, double d) {
        double mult = timeMultiplier == null ? 0.5 : timeMultiplier.getInput();
        if (rainbow) {
            long l = (long) Math.max(2.0 * mult, 1.0);
            return RenderUtils.rainbow(l, (long) d);
        }
        double d3 = (double) System.currentTimeMillis() / 1.0E8 * mult * 400000.0;
        double d4 = (Math.sin(d3 + d * (double) 0.55f) + 1.0) * 0.5;
        return RenderUtils.blend(color, color2, d4);
    }
}
