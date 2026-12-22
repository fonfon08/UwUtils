package xyz.uwutils.gui.moon;

import org.lwjgl.input.Mouse;
import xyz.uwutils.util.render.LockedResolution;

/**
 * Draggable, collapsible, scrollable OpenMoon-style panel: 140 wide by default,
 * 28px header, 12px rounded corners, flat dark surface, crisp 0.75px border.
 * Subclasses can override the chrome hooks while inheriting the lifecycle.
 */
public abstract class MoonPanel {

    public static final float WIDTH = 140.0F;
    public static final float HEADER = 28.0F;
    public static final float RADIUS = 12.0F;

    private static final float CHEVRON_ZONE = 16.0F;
    private static final float MIN_BODY = 24.0F;

    protected float x;
    protected float y;
    protected float width = WIDTH;
    protected float height = HEADER;
    protected float scroll;
    protected float scrollAnim;
    protected boolean collapsed;
    protected boolean dragging;
    protected boolean draggable = true;
    protected boolean headerHovered;
    private boolean moved;
    private boolean layoutDirty;
    private float dragOffsetX;
    private float dragOffsetY;
    private float dragStartX;
    private float dragStartY;
    private boolean dragMoved;
    private float lastMouseX;
    private float lastMouseY;
    protected final MoonTimed appear;
    private final MoonTimed collapseAnim = new MoonTimed(0.0F, 180L, MoonTimed.Ease.IN_OUT_CUBIC);
    private final MoonAnim hover = new MoonAnim(0.0F, 0.35F);

    protected MoonPanel(float x, float y) {
        this.x = x;
        this.y = y;
        this.appear = new MoonTimed(0.0F, 200L, MoonTimed.Ease.OUT_CUBIC);
    }

    /** Stable key used to persist this panel's layout in moon.json. */
    public abstract String panelId();

    /** Default layout slot within the panel's group. */
    public int defaultSlot() {
        return 0;
    }

    protected abstract String title();

    protected abstract void drawIcon(float x, float y, float size, int color);

    protected abstract String badge();

    protected abstract float contentHeight();

    protected abstract void layout(float contentTop);

    protected abstract void drawContent(int mouseX, int mouseY);

    protected abstract boolean mouseDownContent(int mouseX, int mouseY, int button);

    protected abstract void mouseUpContent(int mouseX, int mouseY, int button);

    protected abstract boolean keyContent(char typedChar, int keyCode);

    protected abstract MoonTooltip tooltip(int mouseX, int mouseY);

    /* -------------------------------------------------------------- chrome hooks */

    protected float headerHeight() {
        return HEADER;
    }

    protected float cornerRadius() {
        return RADIUS;
    }

    protected int panelBackground() {
        return MoonRender.PANEL_BG;
    }

    protected boolean shadowed() {
        return true;
    }

    protected boolean bordered() {
        return true;
    }

    protected float bodyPaddingTop() {
        return 2.0F;
    }

    protected float hoverValue() {
        return hover.get();
    }

    protected float collapseProgress() {
        return collapseAnim.get();
    }

    /** Per-frame hook for content animations; called before height and layout. */
    protected void updateContent() {
    }

    /** Draws the header chrome; category panels override for flat MUSH titles. */
    protected void drawHeader(float drawY, int mouseX, int mouseY, float expandProgress) {
        float header = headerHeight();
        float radius = cornerRadius();

        if (hover.get() > 0.01F) {
            if (radius <= 0.0F) {
                MoonRender.rect(x, drawY, width, header, MoonRender.argb(0xFFFFFF, 0.04F * hover.get()));
            } else {
                float bottomR = expandProgress > 0.05F ? 0.0F : radius;
                MoonRender.rounded(x, drawY, width, header, radius, radius, bottomR, bottomR,
                        MoonRender.argb(0xFFFFFF, 0.04F * hover.get()));
            }
        }

        if (expandProgress > 0.05F) {
            MoonRender.rect(x + 8.0F, drawY + header - 0.5F, width - 16.0F, 0.5F,
                    MoonRender.argb(0xFFFFFF, 0.094F * expandProgress));
        }

        float headerCenterY = drawY + header / 2.0F;
        drawIcon(x + 9.0F, headerCenterY - 4.5F, 9.0F,
                MoonRender.mix(MoonRender.TEXT_DIM, 0xFFFFFFFF, hover.get()));

        String label = title();
        String badge = badge();
        boolean hasBadge = badge != null && !badge.isEmpty();
        float chevronSpace = 13.0F;
        float badgeWidth = hasBadge ? MoonFonts.TINY.getWidth(badge) + 8.0F : 0.0F;
        float labelX = x + 9.0F + 9.0F + 5.0F;
        float badgeX = x + width - 7.0F - chevronSpace - badgeWidth;
        float labelRight = x + width - 7.0F - chevronSpace - (hasBadge ? badgeWidth + 4.0F : 0.0F);
        float labelWidth = Math.max(12.0F, labelRight - labelX);
        MoonRender.stringBold(MoonFonts.TITLE, MoonRender.trim(MoonFonts.TITLE, label, labelWidth),
                labelX, headerCenterY, MoonRender.mix(MoonRender.HEADER_TEXT, 0xFFFFFFFF, hover.get()));

        if (hasBadge) {
            float badgeY = headerCenterY - 6.0F;
            MoonRender.rounded(badgeX, badgeY, badgeWidth, 12.0F, 4.0F, MoonRender.WHITE_12);
            MoonRender.stringCenterX(MoonFonts.TINY, badge, badgeX + badgeWidth / 2.0F, headerCenterY,
                    MoonRender.TEXT_DIM);
        }

        float angle = 180.0F * collapseAnim.get();
        MoonRender.chevron(x + width - 10.5F, headerCenterY, 4.6F, angle,
                MoonRender.mix(MoonRender.TEXT_MUTED, 0xFFFFFFFF, hover.get()));
    }

    /* ---------------------------------------------------------------- lifecycle */

    public void open(int index) {
        dragging = false;
        appear.snap(0.0F);
        appear.to(1.0F);
        collapseAnim.snap(collapsed ? 1.0F : 0.0F);
        float header = headerHeight();
        height = header + Math.max(0.0F, targetHeight() - header) * (1.0F - collapseAnim.get());
    }

    public void close() {
        appear.to(0.0F);
        dragging = false;
    }

    public float getX() {
        return x;
    }

    public float getY() {
        return y;
    }

    public float getWidth() {
        return width;
    }

    public void setWidth(float width) {
        this.width = Math.max(40.0F, width);
    }

    public float getHeight() {
        return height;
    }

    public float getAppear() {
        return appear.get();
    }

    public boolean hasMoved() {
        return moved;
    }

    public void setDraggable(boolean draggable) {
        this.draggable = draggable;
        if (!draggable) {
            dragging = false;
        }
    }

    public boolean isDraggable() {
        return draggable;
    }

    public void setCollapsed(boolean collapsed) {
        if (this.collapsed == collapsed) {
            return;
        }

        this.collapsed = collapsed;

        if (collapsed) {
            this.scroll = 0.0F;
        }

        this.layoutDirty = true;
    }

    public boolean isCollapsed() {
        return collapsed;
    }

    public void stopDragging() {
        dragging = false;
    }

    public boolean consumeLayoutDirty() {
        boolean dirty = layoutDirty;
        layoutDirty = false;
        return dirty;
    }

    protected int outlineColor() {
        return dragging ? 0x59FFFFFF : MoonRender.PANEL_OUTLINE;
    }

    public void setPosition(float x, float y) {
        this.x = x;
        this.y = y;
    }

    public void resetPosition(float x, float y, boolean collapsed) {
        this.x = x;
        this.y = y;
        this.moved = false;
        this.layoutDirty = false;
        this.collapsed = collapsed;
        this.dragging = false;
        this.appear.snap(1.0F);
        this.collapseAnim.snap(collapsed ? 1.0F : 0.0F);
        this.scroll = 0.0F;
        this.scrollAnim = 0.0F;
        float header = headerHeight();
        this.height = collapsed ? header : targetHeight();
    }

    /** Restores persisted panel state; x/y only apply when the panel was actually moved. */
    public void restoreSaved(float savedX, float savedY, boolean savedCollapsed, boolean savedMoved) {
        this.collapsed = savedCollapsed;
        this.moved = savedMoved;
        this.dragging = false;
        this.layoutDirty = false;

        if (savedMoved) {
            this.x = savedX;
            this.y = savedY;
        }

        if (savedCollapsed) {
            this.scroll = 0.0F;
        }

        this.collapseAnim.snap(savedCollapsed ? 1.0F : 0.0F);
        this.height = savedCollapsed ? headerHeight() : targetHeight();
        clampToScreen();
    }

    private void clampToScreen() {
        float screenWidth = MoonScreen.width();
        float screenHeight = MoonScreen.height();
        float header = headerHeight();
        float minX = -width + 40.0F;
        float maxX = screenWidth - 40.0F;
        float maxY = Math.max(0.0F, screenHeight - header - MIN_BODY);
        x = Math.max(minX, Math.min(maxX, x));
        y = Math.max(0.0F, Math.min(maxY, y));
    }

    public void update() {
        appear.update();
        hover.update();
        collapseAnim.to(collapsed ? 1.0F : 0.0F);
        collapseAnim.update();
        updateContent();

        if (dragging && !Mouse.isButtonDown(0)) {
            dragging = false;
        }

        clampToScreen();

        float header = headerHeight();
        float expandedHeight = targetHeight();
        height = header + Math.max(0.0F, expandedHeight - header) * (1.0F - collapseAnim.get());

        float maxScroll = Math.max(0.0F, contentHeight() - viewport());
        scroll = Math.max(0.0F, Math.min(maxScroll, scroll));
        scrollAnim += (scroll - scrollAnim) * 0.4F;
        layout(contentTop());
    }

    private float targetHeight() {
        float screenHeight = MoonScreen.height();
        float header = headerHeight();
        float available = Math.max(header, screenHeight - y - 8.0F);
        return Math.min(available, Math.min(550.0F, contentHeight() + header + 4.0F));
    }

    protected float contentTop() {
        return y + headerHeight() + bodyPaddingTop() - scrollAnim;
    }

    public float viewport() {
        return Math.max(0.0F, height - headerHeight() - 4.0F);
    }

    public boolean hovered(int mouseX, int mouseY) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    public boolean bodyHovered(int mouseX, int mouseY) {
        return !collapsed && mouseX >= x && mouseX <= x + width
                && mouseY >= y + headerHeight() && mouseY <= y + height;
    }

    public void draw(LockedResolution resolution, int mouseX, int mouseY) {
        float alpha = appear.get();

        if (alpha <= 0.01F) {
            return;
        }

        float previous = MoonRender.getAlpha();
        MoonRender.setAlpha(previous * alpha);
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        float drawY = y + (1.0F - alpha) * 8.0F;
        float header = headerHeight();
        float radius = cornerRadius();

        boolean overHeader = mouseX >= x && mouseX <= x + width && mouseY >= drawY && mouseY <= drawY + header && !dragging;
        headerHovered = overHeader;
        hover.to(overHeader || dragging ? 1.0F : 0.0F);

        float expandProgress = 1.0F - collapseAnim.get();

        if (shadowed()) {
            MoonRender.softShadow(x, drawY, width, height, radius, 6.0F);
        }

        if (radius <= 0.0F) {
            MoonRender.rect(x, drawY, width, height, panelBackground());
        } else {
            MoonRender.rounded(x, drawY, width, height, radius, panelBackground());
        }

        drawHeader(drawY, mouseX, mouseY, expandProgress);

        if (expandProgress > 0.02F && height > header + 2.0F && appear.get() > 0.05F) {
            float bodyY = drawY + header;
            MoonRender.beginScissor(resolution, x, bodyY, width, Math.max(0.0F, height - header - 2.0F));
            drawContent(mouseX, mouseY);
            MoonRender.endScissor();
            drawScrollbar(drawY);
        }

        if (bordered()) {
            MoonRender.roundedOutline(x - 0.5F, drawY - 0.5F, width + 1.0F, height + 1.0F, radius + 0.5F, 0.75F,
                    outlineColor());
        }

        MoonRender.setAlpha(previous);
    }

    private void drawScrollbar(float drawY) {
        float viewport = viewport();
        float content = contentHeight();

        if (content <= viewport + 0.5F || viewport <= 8.0F) {
            return;
        }

        float maxScroll = content - viewport;
        float ratio = Math.max(0.0F, Math.min(1.0F, scroll / maxScroll));
        float trackY = drawY + headerHeight() + 2.0F;
        float trackHeight = Math.max(0.0F, viewport - 2.0F);

        if (trackHeight <= 6.0F) {
            return;
        }

        float thumbHeight = Math.min(trackHeight, Math.max(14.0F, trackHeight * (viewport / content)));
        float thumbY = trackY + (trackHeight - thumbHeight) * ratio;
        if (cornerRadius() <= 0.0F) {
            MoonRender.rect(x + width - 2.5F, thumbY, 1.5F, thumbHeight,
                    MoonRender.argb(MoonScreen.accent(), bodyHovered((int) lastMouseX, (int) lastMouseY) ? 0.72F : 0.36F));
        } else {
            MoonRender.rounded(x + width - 4.0F, thumbY, 2.0F, thumbHeight, 1.0F,
                    MoonRender.argb(0xFFFFFF, bodyHovered((int) lastMouseX, (int) lastMouseY) ? 0.48F : 0.24F));
        }
    }

    private void toggleCollapsed() {
        collapsed = !collapsed;

        if (collapsed) {
            scroll = 0.0F;
        }

        MoonSounds.play(collapsed ? MoonSounds.Kind.CLOSE : MoonSounds.Kind.EXPAND);
        layoutDirty = true;
    }

    public boolean mouseDown(int mouseX, int mouseY, int button) {
        if (!hovered(mouseX, mouseY)) {
            return false;
        }

        if (mouseY <= y + headerHeight()) {
            if (button == 0 && mouseX >= x + width - CHEVRON_ZONE) {
                toggleCollapsed();
                return true;
            }

            if (!draggable) {
                if (button == 0) {
                    toggleCollapsed();
                }
                return true;
            }

            if (button == 0) {
                dragging = true;
                dragOffsetX = mouseX - x;
                dragOffsetY = mouseY - y;
                dragStartX = x;
                dragStartY = y;
                dragMoved = false;
            } else if (button == 1) {
                toggleCollapsed();
            }

            return true;
        }

        if (!collapsed) {
            return mouseDownContent(mouseX, mouseY, button);
        }

        return false;
    }

    public void mouseDrag(int mouseX, int mouseY) {
        if (!dragging) {
            return;
        }

        x = mouseX - dragOffsetX;
        y = mouseY - dragOffsetY;
        clampToScreen();

        if (Math.abs(x - dragStartX) > 2.0F || Math.abs(y - dragStartY) > 2.0F) {
            if (!dragMoved) {
                dragMoved = true;
                moved = true;
                layoutDirty = true;
            }
        }
    }

    public boolean dragMoved() {
        return dragMoved;
    }

    public void mouseUp(int mouseX, int mouseY, int button) {
        dragging = false;
        mouseUpContent(mouseX, mouseY, button);
    }

    public void scroll(int amount) {
        if (collapsed) {
            return;
        }

        float maxScroll = Math.max(0.0F, contentHeight() - viewport());
        scroll = Math.max(0.0F, Math.min(maxScroll, scroll - amount * 23.0F));
    }

    public boolean key(char typedChar, int keyCode) {
        return keyContent(typedChar, keyCode);
    }

    public MoonTooltip hoverTooltip(int mouseX, int mouseY) {
        return tooltip(mouseX, mouseY);
    }

    public boolean isEditing() {
        return false;
    }

    public void stopEditing() {
    }

    protected float lastMouseX() {
        return lastMouseX;
    }

    protected float lastMouseY() {
        return lastMouseY;
    }
}
