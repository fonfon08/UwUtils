package xyz.uwutils.gui.moon;

import xyz.uwutils.property.Property;
import xyz.uwutils.util.Theme;

/** Gear-view panel: accent colour, global theme colour or gradient, menu sound theme/volume, and layout reset. */
public final class MoonAppearancePanel extends MoonPanel {

    private final MoonSettingRow colorRow;
    private final MoonSettingRow themeColorRow;
    private final MoonSettingRow gradientRow;
    private final MoonSettingRow gradientColorRow;
    private final MoonSettingRow soundThemeRow;
    private final MoonSettingRow soundVolumeRow;
    private final MoonAnim buttonHover = new MoonAnim(0.0F, 0.35F);
    private float buttonX;
    private float buttonY;
    private float buttonWidth;
    private float buttonHeight;

    public MoonAppearancePanel(float x, float y) {
        super(x, y);
        Property<Integer> accentProperty = MoonScreen.colorProperty;
        this.colorRow = MoonSettingRow.create(accentProperty);
        this.themeColorRow = MoonSettingRow.create(Theme.COLOR);
        this.gradientRow = MoonSettingRow.create(Theme.GRADIENT);
        this.gradientColorRow = MoonSettingRow.create(Theme.COLOR_2);
        this.soundThemeRow = MoonSettingRow.create(MoonScreen.soundThemeProperty);
        this.soundVolumeRow = MoonSettingRow.create(MoonScreen.soundVolumeProperty);
    }

    @Override
    public String panelId() {
        return "settings.appearance";
    }

    @Override
    protected String title() {
        return "Appearance";
    }

    @Override
    protected void drawIcon(float x, float y, float size, int color) {
        MoonRender.categoryIcon(xyz.uwutils.gui.moon.ModuleCategory.VISUAL, x, y, size, color);
    }

    @Override
    protected String badge() {
        return null;
    }

    @Override
    protected float headerHeight() {
        return MoonCategoryPanel.HEADER_H;
    }

    @Override
    protected float cornerRadius() {
        return 0.0F;
    }

    @Override
    protected int panelBackground() {
        return MoonCategoryPanel.COLUMN_BG;
    }

    @Override
    protected boolean shadowed() {
        return false;
    }

    @Override
    protected boolean bordered() {
        return false;
    }

    @Override
    protected float bodyPaddingTop() {
        return MoonCategoryPanel.PAD_TOP;
    }

    @Override
    protected void drawHeader(float drawY, int mouseX, int mouseY, float expandProgress) {
        float header = headerHeight();

        if (hoverValue() > 0.01F) {
            MoonRender.rect(x, drawY, width, header, MoonRender.argb(0xFFFFFF, 0.04F * hoverValue()));
        }

        float centerY = drawY + header / 2.0F;
        MoonRender.stringBoldCenterX(MoonFonts.TITLE, title(), x + width / 2.0F - 2.0F, centerY, 0xFFFFFFFF);
        float angle = 180.0F * collapseProgress();
        MoonRender.chevron(x + width - 5.5F, centerY, 3.2F, angle,
                MoonRender.mix(0xA6FFFFFF, 0xFFFFFFFF, hoverValue()));

        if (expandProgress > 0.05F) {
            MoonRender.rect(x, drawY + header - 0.5F, width, 0.5F,
                    MoonRender.argb(MoonScreen.accent(), 0.35F * expandProgress));
        }
    }

    @Override
    protected float contentHeight() {
        float h = colorRow.getHeight() + themeColorRow.getHeight() + gradientRow.getHeight();
        if (Theme.isGradient()) {
            h += gradientColorRow.getHeight();
        }
        h += soundThemeRow.getHeight();
        if (MoonScreen.soundVolumeProperty.isAvailable()) {
            h += soundVolumeRow.getHeight();
        }
        return h + 21.0F;
    }

    @Override
    protected void layout(float contentTop) {
        float cur = contentTop;
        colorRow.setBounds(x, cur, width);
        cur += colorRow.getHeight();
        themeColorRow.setBounds(x, cur, width);
        cur += themeColorRow.getHeight();
        if (Theme.isGradient()) {
            gradientColorRow.setBounds(x, cur, width);
            cur += gradientColorRow.getHeight();
        }
        gradientRow.setBounds(x, cur, width);
        cur += gradientRow.getHeight();
        soundThemeRow.setBounds(x, cur, width);
        cur += soundThemeRow.getHeight();
        if (MoonScreen.soundVolumeProperty.isAvailable()) {
            soundVolumeRow.setBounds(x, cur, width);
            cur += soundVolumeRow.getHeight();
        }
        buttonX = x + 4.5F;
        buttonY = cur + 4.0F;
        buttonWidth = width - 9.0F;
        buttonHeight = 13.0F;
    }

    @Override
    protected void drawContent(int mouseX, int mouseY) {
        colorRow.draw(mouseX, mouseY);
        themeColorRow.draw(mouseX, mouseY);
        gradientRow.draw(mouseX, mouseY);
        if (Theme.isGradient()) {
            gradientColorRow.draw(mouseX, mouseY);
        }
        soundThemeRow.draw(mouseX, mouseY);
        if (MoonScreen.soundVolumeProperty.isAvailable()) {
            soundVolumeRow.draw(mouseX, mouseY);
        }
        boolean over = mouseX >= buttonX && mouseX <= buttonX + buttonWidth
                && mouseY >= buttonY && mouseY <= buttonY + buttonHeight;
        buttonHover.to(over ? 1.0F : 0.0F);
        float hoverVal = buttonHover.get();
        int accent = MoonScreen.accent();
        MoonRender.rect(buttonX, buttonY, buttonWidth, buttonHeight, MoonRender.argb(0xFFFFFF, 0.06F));
        if (hoverVal > 0.01F) {
            MoonRender.gradient(buttonX, buttonY, buttonWidth, buttonHeight,
                    MoonRender.argb(accent, 0.78F * hoverVal),
                    MoonRender.argb(accent, 0.28F * hoverVal));
            MoonRender.rect(buttonX, buttonY, 1.5F, buttonHeight, MoonRender.argb(accent, hoverVal));
        }
        MoonRender.stringCenterX(MoonFonts.SMALL, "Reset panel layout", buttonX + buttonWidth / 2.0F,
                buttonY + buttonHeight / 2.0F, MoonRender.mix(0xFFDCD5EE, 0xFFFFFFFF, hoverVal));
    }

    @Override
    protected boolean mouseDownContent(int mouseX, int mouseY, int button) {
        if (mouseY >= y + headerHeight() && mouseY <= buttonY - 2.0F) {
            colorRow.mouseDown(mouseX, mouseY, button);
            themeColorRow.mouseDown(mouseX, mouseY, button);
            gradientRow.mouseDown(mouseX, mouseY, button);
            if (Theme.isGradient()) {
                gradientColorRow.mouseDown(mouseX, mouseY, button);
            }
            soundThemeRow.mouseDown(mouseX, mouseY, button);
            if (MoonScreen.soundVolumeProperty.isAvailable()) {
                soundVolumeRow.mouseDown(mouseX, mouseY, button);
            }
            return true;
        }

        if (button == 0 && mouseX >= buttonX && mouseX <= buttonX + buttonWidth
                && mouseY >= buttonY && mouseY <= buttonY + buttonHeight) {
            MoonSounds.play(MoonSounds.Kind.CLICK);
            MoonScreen.resetLayout();
            return true;
        }

        return false;
    }

    @Override
    protected void mouseUpContent(int mouseX, int mouseY, int button) {
        colorRow.mouseUp(mouseX, mouseY, button);
        themeColorRow.mouseUp(mouseX, mouseY, button);
        gradientRow.mouseUp(mouseX, mouseY, button);
        gradientColorRow.mouseUp(mouseX, mouseY, button);
        soundThemeRow.mouseUp(mouseX, mouseY, button);
        soundVolumeRow.mouseUp(mouseX, mouseY, button);
    }

    @Override
    protected boolean keyContent(char typedChar, int keyCode) {
        return colorRow.key(typedChar, keyCode)
                || themeColorRow.key(typedChar, keyCode)
                || gradientRow.key(typedChar, keyCode)
                || gradientColorRow.key(typedChar, keyCode)
                || soundThemeRow.key(typedChar, keyCode)
                || soundVolumeRow.key(typedChar, keyCode);
    }

    @Override
    protected MoonTooltip tooltip(int mouseX, int mouseY) {
        return null;
    }

    @Override
    public boolean isEditing() {
        return colorRow.isEditing() || themeColorRow.isEditing() || gradientRow.isEditing()
                || gradientColorRow.isEditing() || soundThemeRow.isEditing() || soundVolumeRow.isEditing();
    }

    @Override
    public void stopEditing() {
        colorRow.stopEditing();
        themeColorRow.stopEditing();
        gradientRow.stopEditing();
        gradientColorRow.stopEditing();
        soundThemeRow.stopEditing();
        soundVolumeRow.stopEditing();
    }

    @Override
    protected void updateContent() {
        colorRow.update();
        themeColorRow.update();
        gradientRow.update();
        gradientColorRow.update();
        soundThemeRow.update();
        soundVolumeRow.update();
        buttonHover.update();
    }
}
