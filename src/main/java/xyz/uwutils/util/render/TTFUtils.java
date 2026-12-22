package xyz.uwutils.util.render;

import net.minecraft.util.ResourceLocation;
import net.minecraft.client.Minecraft;

import java.awt.*;
import java.io.IOException;

public final class TTFUtils {

    private TTFUtils() {

    }

    public static Font getFontFromLocation(String fileName, int size) {
        try {
            return Font.createFont(Font.TRUETYPE_FONT, Minecraft.getMinecraft().getResourceManager()
                .getResource(new ResourceLocation("uwutils", "fonts/" + fileName))
                .getInputStream())
                .deriveFont(Font.PLAIN, size);
        } catch (Throwable ignored) {
            return null;
        }
    }

}
