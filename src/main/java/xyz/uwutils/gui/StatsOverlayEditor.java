package xyz.uwutils.gui;

import xyz.uwutils.module.render.StatsOverlayModule;
import xyz.uwutils.util.RenderUtils;
import net.minecraft.client.gui.GuiButton;
import net.minecraftforge.fml.client.config.GuiButtonExt;

public class StatsOverlayEditor extends HudEditor {
    private static final String HELP = "Edit the HUD position by dragging.";

    private boolean dragging;
    private int dragStartX;
    private int dragStartY;
    private int dragFromX;
    private int dragFromY;
    private GuiButtonExt resetButton;

    @Override
    public void onGuiClosed() {
        this.closed(StatsOverlayModule.resolvedX(StatsOverlayModule.boundsW), StatsOverlayModule.offsetY);
    }

    @Override
    public void initGui() {
        super.initGui();
        this.resetButton = new GuiButtonExt(1, this.width - 90, this.height - 25, 85, 20, "Reset position");
        this.buttonList.add(this.resetButton);
        this.initPos(StatsOverlayModule.resolvedX(StatsOverlayModule.boundsW), StatsOverlayModule.offsetY);
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        if (b == this.resetButton) {
            StatsOverlayModule.offsetX = StatsOverlayModule.RIGHT_ANCHOR;
            StatsOverlayModule.offsetY = StatsOverlayModule.DEFAULT_Y;
        }
    }

    @Override
    protected void mouseReleased(int mx, int my, int button) {
        super.mouseReleased(mx, my, button);
        if (button == 0) {
            this.dragging = false;
        }
    }

    @Override
    protected void mouseClickMove(int mx, int my, int button, long time) {
        super.mouseClickMove(mx, my, button, time);
        if (button != 0) {
            return;
        }
        int x = StatsOverlayModule.boundsX;
        int y = StatsOverlayModule.boundsY;
        int w = StatsOverlayModule.boundsW;
        int h = StatsOverlayModule.boundsH;
        if (this.dragging) {
            int maxX = Math.max(0, RenderUtils.scaledWidth - w);
            int maxY = Math.max(0, RenderUtils.scaledHeight - h);
            int nx = this.dragFromX + (mx - this.dragStartX);
            int ny = this.dragFromY + (my - this.dragStartY);
            StatsOverlayModule.offsetX = Math.max(0, Math.min(maxX, nx));
            StatsOverlayModule.offsetY = Math.max(0, Math.min(maxY, ny));
        } else if (mx > x && mx < x + w && my > y && my < y + h) {
            this.dragging = true;
            this.dragStartX = mx;
            this.dragStartY = my;
            this.dragFromX = StatsOverlayModule.resolvedX(w);
            this.dragFromY = StatsOverlayModule.offsetY;
        }
    }

    @Override
    public void drawScreen(int mx, int my, float p) {
        super.drawScreen(mx, my, p);
        StatsOverlayModule.render();
        int tx = RenderUtils.scaledWidth / 2 - 84;
        int ty = RenderUtils.scaledHeight / 2 - 20;
        InfoHudEditor.rainbowText(HELP, '-', tx, ty, 2L, 0L, true, this.mc.fontRendererObj);
    }
}
