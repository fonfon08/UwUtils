package xyz.uwutils.gui.font;

import net.minecraft.client.Minecraft;

/** Adapts Minecraft's bitmap font renderer to the uwutils FontRenderer interface. */
public final class VanillaFontRenderer implements FontRenderer {

    private net.minecraft.client.gui.FontRenderer renderer() {
        return Minecraft.getMinecraft().fontRendererObj;
    }

    @Override
    public int drawString(String text, float x, float y, int color) {
        return renderer().drawString(text, (int) x, (int) y, color);
    }

    @Override
    public int drawStringWithShadow(String text, float x, float y, int color) {
        return renderer().drawStringWithShadow(text, (int) x, (int) y, color);
    }

    @Override
    public float getWidth(String text) {
        return renderer().getStringWidth(text);
    }

    @Override
    public float getHeight(String text) {
        return renderer().FONT_HEIGHT;
    }
}
