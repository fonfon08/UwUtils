package net.minecraftforge.fml.client.config;

import net.minecraft.client.gui.GuiButton;

/** Stub button with forge's extra width/height constructor. */
public class GuiButtonExt extends GuiButton {
    public GuiButtonExt(int id, int xPos, int yPos, String displayString) {
        super(id, xPos, yPos, displayString);
    }

    public GuiButtonExt(int id, int xPos, int yPos, int width, int height, String displayString) {
        super(id, xPos, yPos, width, height, displayString);
    }
}
