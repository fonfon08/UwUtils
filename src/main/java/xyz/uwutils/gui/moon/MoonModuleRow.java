package xyz.uwutils.gui.moon;

import org.lwjgl.input.Keyboard;
import xyz.uwutils.module.Module;
import xyz.uwutils.property.Property;
import xyz.uwutils.util.render.RenderingUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * MUSH-style module row: flat strip, accent gradient when enabled, hard-clipped
 * label, right-hand filled triangle, and inline settings underneath.
 */
public final class MoonModuleRow {

    public static final float ROW = 10.0F;
    private static final float TRIANGLE_ZONE = 11.0F;
    private static final float SETTINGS_PAD_TOP = 1.5F;
    private static final float SETTINGS_PAD_BOTTOM = 2.0F;

    private final Module module;
    private final List<MoonSettingRow> settings = new ArrayList<>();
    private final MoonTimed toggle;
    private final MoonTimed expand;
    private final MoonAnim hover = new MoonAnim(0.0F, 0.35F);
    private float x;
    private float y;
    private float width;
    private boolean expanded;
    private boolean listening;
    private long hoverStart;

    public MoonModuleRow(Module module) {
        this.module = module;
        this.toggle = new MoonTimed(module.isEnabled() ? 1.0F : 0.0F, 180L, MoonTimed.Ease.IN_OUT_CUBIC);
        this.expand = new MoonTimed(0.0F, 180L, MoonTimed.Ease.IN_OUT_CUBIC);

        for (Property<?> property : module.getElements()) {
            MoonSettingRow row = MoonSettingRow.create(property);

            if (row != null) {
                settings.add(row);
            }
        }

        Property<Boolean> hidden = new Property<Boolean>("Hidden", module.isHidden());
        hidden.addValueChangeListener((oldValue, value) -> module.setHidden(value));
        MoonSettingRow hiddenRow = MoonSettingRow.create(hidden);

        if (hiddenRow != null) {
            settings.add(hiddenRow);
        }
    }

    public Module getModule() {
        return module;
    }

    public void setBounds(float x, float y, float width) {
        this.x = x;
        this.y = y;
        this.width = width;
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

    private float rawSettingsHeight() {
        float sum = 0.0F;

        for (MoonSettingRow row : settings) {
            if (row.getProperty().isAvailable()) {
                sum += row.getHeight();
            }
        }

        return sum > 0.0F ? sum + SETTINGS_PAD_TOP + SETTINGS_PAD_BOTTOM : 0.0F;
    }

    public float getHeight() {
        return ROW + rawSettingsHeight() * expand.get();
    }

    public float contentHeight() {
        return ROW + rawSettingsHeight();
    }

    public boolean hasSettings() {
        for (MoonSettingRow row : settings) {
            if (row.getProperty().isAvailable()) {
                return true;
            }
        }

        return false;
    }

    public boolean isExpanded() {
        return expanded;
    }

    public void setExpanded(boolean value) {
        this.expanded = value;
    }

    public void update() {
        toggle.to(module.isEnabled() ? 1.0F : 0.0F);
        toggle.update();
        expand.to(expanded ? 1.0F : 0.0F);
        expand.update();
        hover.update();

        for (MoonSettingRow row : settings) {
            row.update();
        }
    }

    public void layoutSettings() {
        float top = y + ROW + SETTINGS_PAD_TOP;

        for (MoonSettingRow row : settings) {
            if (!row.getProperty().isAvailable()) {
                continue;
            }

            row.setBounds(x, top, width);
            top += row.getHeight();
        }
    }

    public void draw(int mouseX, int mouseY, int accent, int index) {
        float progress = toggle.get();
        float expandProgress = expand.get();
        boolean over = isHovered(mouseX, mouseY);
        hover.to(over || listening ? 1.0F : 0.0F);
        float hoverValue = hover.get();
        String label = module.getLabel();
        boolean expandable = hasSettings();
        String bind = bindLabel();

        if (progress > 0.01F) {
            MoonRender.rect(x, y, width, ROW, MoonRender.argb(0x0C0A16, 0.6F * progress));
            MoonRender.gradient(x, y, width, ROW,
                    MoonRender.argb(accent, 0.86F * progress),
                    MoonRender.argb(accent, 0.34F * progress));
            MoonRender.rect(x, y, 1.8F, ROW, MoonRender.argb(accent, 0.98F * progress));
        } else {
            MoonRender.rect(x, y, width, ROW, MoonRender.argb(0xFFFFFF, 0.05F));
            if (expandProgress > 0.01F) {
                MoonRender.gradient(x, y, width, ROW,
                        MoonRender.argb(accent, 0.22F * expandProgress),
                        MoonRender.argb(accent, 0.04F * expandProgress));
                MoonRender.rect(x, y, 1.2F, ROW, MoonRender.argb(accent, 0.65F * expandProgress));
            }
        }

        if (hoverValue > 0.01F) {
            MoonRender.rect(x, y, width, ROW, MoonRender.argb(0xFFFFFF, 0.06F * hoverValue));
        }

        float right = TRIANGLE_ZONE;
        float bindWidth = 0.0F;

        if (!bind.isEmpty() && !"Press a key...".equals(bind)) {
            bindWidth = MoonFonts.TINY.getWidth(bind) + 6.0F;
        }

        int baseText = progress > 0.5F ? 0xFFFFFFFF : 0xFFE9E5F4;
        int textColor = MoonRender.mix(baseText, 0xFFFFFFFF, hoverValue * 0.5F);
        float labelWidth = Math.max(0.0F, width - 4.0F - right - (bindWidth > 0.0F ? bindWidth + 2.0F : 0.0F));
        MoonRender.beginScissor(RenderingUtils.getLockedResolution(),
                x + 4.0F, y, labelWidth, ROW);
        MoonRender.stringCenter(MoonFonts.SMALL, label, x + 5.5F, y + ROW / 2.0F, textColor);
        MoonRender.endScissor();

        long now = System.currentTimeMillis();

        if (listening) {
            bindWidth = MoonFonts.TINY.getWidth(bind);
            float bx = x + width - right - bindWidth;
            MoonRender.stringCenter(MoonFonts.TINY, bind, bx, y + ROW / 2.0F,
                    MoonRender.argb(accent, 0.65F + 0.35F * (float) Math.sin(now / 150.0)));
        } else if (bindWidth > 0.0F) {
            float bx = x + width - right - bindWidth;
            MoonRender.stringCenter(MoonFonts.TINY, bind, bx, y + ROW / 2.0F, 0xFFCFC6E4);
        }

        if (expandable) {
            int triColor = MoonRender.mix(0xA6FFFFFF, 0xFFFFFFFF,
                    Math.max(progress * 0.5F, hoverValue * 0.8F));
            MoonRender.chevron(x + width - 6.0F, y + ROW / 2.0F, 2.8F,
                    90.0F + 90.0F * expandProgress, triColor);
        }

        if (expandProgress > 0.01F) {
            float settingsHeight = getHeight() - ROW;
            if (settingsHeight > 0.5F) {
                float drawerY = y + ROW;
                MoonRender.rect(x, drawerY, width, settingsHeight, 0xD80A0814);
                MoonRender.rect(x, drawerY, 1.2F, settingsHeight,
                        MoonRender.argb(accent, (0.45F + 0.50F * progress) * expandProgress));
                MoonRender.rect(x + 1.2F, drawerY, width - 1.2F, 0.5F,
                        MoonRender.argb(accent, 0.30F * expandProgress));
                MoonRender.rect(x + 1.2F, drawerY + settingsHeight - 0.5F, width - 1.2F, 0.5F,
                        MoonRender.argb(0xFFFFFF, 0.08F * expandProgress));
                MoonRender.beginScissor(RenderingUtils.getLockedResolution(), x + 1.2F, drawerY, width - 1.2F, settingsHeight);

                for (MoonSettingRow row : settings) {
                    if (row.getProperty().isAvailable()) {
                        row.draw(mouseX, mouseY);
                    }
                }

                MoonRender.endScissor();
            }
        }

        if (over && !listening) {
            if (hoverStart == 0L) {
                hoverStart = now;
            }
        } else {
            hoverStart = 0L;
        }
    }

    public MoonTooltip tooltip(int mouseX, int mouseY) {
        if (!isHovered(mouseX, mouseY) || hoverStart == 0L) {
            return null;
        }

        long now = System.currentTimeMillis();

        if (now - hoverStart < 450L) {
            return null;
        }

        String description = module.getDescription();
        String hint = (hasSettings() ? "Right-click or chevron: settings   |   " : "") + "Middle-click: bind";
        return new MoonTooltip(module.getLabel(),
                (description == null || description.isEmpty() ? "" : description + "\n") + hint);
    }

    public boolean isHovered(int mouseX, int mouseY) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + ROW;
    }

    public boolean isListening() {
        return listening;
    }

    public void stopListening() {
        listening = false;
    }

    public boolean mouseDown(int mouseX, int mouseY, int button) {
        if (isHovered(mouseX, mouseY)) {
            if (listening) {
                if (button >= 3) {
                    module.setKey(-button);
                    listening = false;
                    return true;
                }
            }

            if (button == 0) {
                if (hasSettings() && mouseX >= x + width - TRIANGLE_ZONE) {
                    expanded = !expanded;
                    MoonSounds.play(MoonSounds.Kind.EXPAND);
                } else {
                    module.toggle();
                    MoonSounds.play(module.isEnabled() ? MoonSounds.Kind.TOGGLE_ON : MoonSounds.Kind.TOGGLE_OFF);
                }
            } else if (button == 1 && hasSettings()) {
                expanded = !expanded;
                MoonSounds.play(MoonSounds.Kind.EXPAND);
            } else if (button == 2) {
                listening = !listening;
                MoonSounds.play(MoonSounds.Kind.CLICK);
            }

            return true;
        }

        if (expanded && mouseY >= y + ROW && mouseY <= y + getHeight()) {
            for (MoonSettingRow row : settings) {
                if (row.getProperty().isAvailable()) {
                    row.mouseDown(mouseX, mouseY, button);
                }
            }
            return true;
        }

        return false;
    }

    public void mouseUp(int mouseX, int mouseY, int button) {
        for (MoonSettingRow row : settings) {
            row.mouseUp(mouseX, mouseY, button);
        }
    }

    public boolean key(char typedChar, int keyCode) {
        if (listening) {
            if (keyCode == Keyboard.KEY_ESCAPE || keyCode == Keyboard.KEY_DELETE || keyCode == Keyboard.KEY_BACK) {
                module.setKey(0);
            } else if (keyCode != Keyboard.KEY_RETURN) {
                module.setKey(keyCode);
            }

            listening = false;
            return true;
        }

        if (expanded) {
            for (MoonSettingRow row : settings) {
                if (row.getProperty().isAvailable() && row.key(typedChar, keyCode)) {
                    return true;
                }
            }
        }

        return false;
    }

    public boolean isEditing() {
        for (MoonSettingRow row : settings) {
            if (row.getProperty().isAvailable() && row.isEditing()) {
                return true;
            }
        }

        return false;
    }

    public void stopEditing() {
        for (MoonSettingRow row : settings) {
            row.stopEditing();
        }
    }

    public List<MoonSettingRow> getSettings() {
        return settings;
    }

    public boolean matches(String query) {
        if (query.isEmpty()) {
            return true;
        }

        String lower = query.toLowerCase();

        if (module.getLabel().toLowerCase().contains(lower)) {
            return true;
        }

        String description = module.getDescription();
        return description != null && description.toLowerCase().contains(lower);
    }

    private String bindLabel() {
        if (listening) {
            return "Press a key...";
        }

        int key = module.getKey();

        if (key == 0) {
            return "";
        }

        if (key < 0) {
            return "MB" + (-key);
        }

        String name = Keyboard.getKeyName(key);
        return name == null || name.equals("NONE") ? "" : name;
    }
}
