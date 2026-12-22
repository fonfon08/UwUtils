package xyz.uwutils.gui.moon;

import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import xyz.uwutils.property.Property;
import xyz.uwutils.property.impl.DoubleProperty;
import xyz.uwutils.property.impl.EnumProperty;
import xyz.uwutils.property.impl.MultiSelectEnumProperty;
import xyz.uwutils.property.impl.Representation;
import xyz.uwutils.property.impl.StringEnumProperty;
import xyz.uwutils.util.render.RenderingUtils;

import java.awt.Color;
import java.util.Locale;

/**
 * Minimalist OpenMoon-style setting rows: pill toggles, clean thin accent sliders,
 * smooth inline dropdowns, and a 2D HSB colour picker with hex copy/paste.
 */
public abstract class MoonSettingRow {

    protected static final float PAD_LEFT = 4.5F;
    protected static final float PAD_RIGHT = 3.5F;
    protected static final float BASE = 22.5F;

    protected final Property<?> property;
    protected float x;
    protected float y;
    protected float width;
    protected float height;
    protected final MoonTimed expand;
    protected boolean open;
    protected boolean editing;

    protected MoonSettingRow(Property<?> property, float base, float extra) {
        this.property = property;
        this.height = base;
        this.expand = new MoonTimed(0.0F, 150L, MoonTimed.Ease.IN_OUT_CUBIC);
        this.open = false;
    }

    public Property<?> getProperty() {
        return property;
    }

    public void setBounds(float x, float y, float width) {
        this.x = x;
        this.y = y;
        this.width = width;
    }

    public float getHeight() {
        return height;
    }

    public boolean isEditing() {
        return editing;
    }

    public void stopEditing() {
        editing = false;
    }

    public abstract void update();

    public abstract void draw(int mouseX, int mouseY);

    public abstract void mouseDown(int mouseX, int mouseY, int button);

    public abstract void mouseUp(int mouseX, int mouseY, int button);

    public boolean key(char typedChar, int keyCode) {
        return false;
    }

    protected boolean hovered(int mouseX, int mouseY, float bx, float by, float bw, float bh) {
        return mouseX >= bx && mouseX <= bx + bw && mouseY >= by && mouseY <= by + bh;
    }

    protected float contentX() {
        return x + PAD_LEFT;
    }

    protected float contentWidth() {
        return Math.max(16.0F, width - PAD_LEFT - PAD_RIGHT);
    }

    protected void animate(MoonTimed timed, boolean target) {
        timed.to(target ? 1.0F : 0.0F);
        timed.update();
    }

    /* ------------------------------------------------------------------ factory */

    @SuppressWarnings("unchecked")
    public static MoonSettingRow create(Property<?> property) {
        if (property instanceof DoubleProperty) {
            return new SliderRow((DoubleProperty) property);
        }

        if (property instanceof EnumProperty) {
            return new EnumRow((EnumProperty<?>) property);
        }

        if (property instanceof MultiSelectEnumProperty) {
            return new MultiSelectRow((MultiSelectEnumProperty<?>) property);
        }

        if (property instanceof StringEnumProperty) {
            return new StringEnumRow((StringEnumProperty) property);
        }

        if (property.getType() == Boolean.class) {
            return new BooleanRow((Property<Boolean>) property);
        }

        if (property.getType() == Integer.class) {
            return new ColorRow((Property<Integer>) property);
        }

        if (property.getType() == String.class) {
            return new TextRow((Property<String>) property);
        }

        return null;
    }

    public static String displayName(Object value) {
        String name = value instanceof Enum ? ((Enum<?>) value).name() : String.valueOf(value);
        StringBuilder builder = new StringBuilder();

        for (String part : name.split("_")) {
            if (part.isEmpty()) {
                continue;
            }

            if (builder.length() > 0) {
                builder.append(' ');
            }

            builder.append(Character.toUpperCase(part.charAt(0)));
            builder.append(part.substring(1).toLowerCase(Locale.ROOT));
        }

        return builder.toString();
    }

    protected static String number(double value, Representation representation) {
        switch (representation) {
            case INT:
                return String.valueOf((int) value);
            case PERCENTAGE:
                return String.format(Locale.ROOT, "%.0f%%", value);
            case MILLISECONDS:
                return String.format(Locale.ROOT, "%.0fms", value);
            case DISTANCE:
                return String.format(Locale.ROOT, "%.1fm", value);
            default:
                String text = String.format(Locale.ROOT, "%.2f", value);
                text = text.replaceAll("0+$", "");
                return text.endsWith(".") ? text.substring(0, text.length() - 1) : text;
        }
    }

    /* ----------------------------------------------------------------- boolean */

    static final class BooleanRow extends MoonSettingRow {
        private static final float ROW_H = 11.5F;
        private final Property<Boolean> booleanProperty;
        private final MoonTimed toggle = new MoonTimed(0.0F, 180L, MoonTimed.Ease.IN_OUT_CUBIC);
        private final MoonAnim hover = new MoonAnim(0.0F, 0.35F);

        BooleanRow(Property<Boolean> property) {
            super(property, ROW_H, 0.0F);
            this.booleanProperty = property;
            this.toggle.snap(property.getValue() ? 1.0F : 0.0F);
        }

        @Override
        public void update() {
            toggle.to(booleanProperty.getValue() ? 1.0F : 0.0F);
            toggle.update();
            hover.update();
        }

        @Override
        public void draw(int mouseX, int mouseY) {
            float cx = contentX();
            float cw = contentWidth();
            boolean over = hovered(mouseX, mouseY, x, y, width, ROW_H) && property.isAvailable();
            hover.to(over ? 1.0F : 0.0F);
            float progress = toggle.get();
            float hoverValue = hover.get();
            int accent = MoonScreen.accent();

            if (progress > 0.01F) {
                MoonRender.gradient(x + 1.2F, y, width - 1.2F, ROW_H,
                        MoonRender.argb(accent, 0.22F * progress),
                        MoonRender.argb(accent, 0.03F * progress));
            }
            if (hoverValue > 0.01F) {
                MoonRender.rect(x + 1.2F, y, width - 1.2F, ROW_H,
                        MoonRender.argb(0xFFFFFF, 0.05F * hoverValue));
            }

            float boxSize = 7.0F;
            float boxX = cx + cw - boxSize;
            float boxY = y + (ROW_H - boxSize) / 2.0F;

            MoonRender.rect(boxX, boxY, boxSize, boxSize, 0xB807050F);
            MoonRender.outlineRect(boxX, boxY, boxSize, boxSize, 0.6F,
                    MoonRender.mix(MoonRender.argb(0xFFFFFF, 0.24F + 0.16F * hoverValue), accent, progress));
            if (progress > 0.01F) {
                MoonRender.gradient(boxX, boxY, boxSize, boxSize,
                        MoonRender.argb(accent, 0.95F * progress),
                        MoonRender.argb(accent, 0.60F * progress));
                MoonRender.iconCheck(boxX + 0.75F, boxY + 0.75F, 5.5F, MoonRender.argb(0xFFFFFF, progress));
            }

            String label = MoonRender.trim(MoonFonts.SMALL, property.getLabel(), Math.max(12.0F, cw - 10.5F));
            MoonRender.stringCenter(MoonFonts.SMALL, label, cx, y + ROW_H / 2.0F,
                    MoonRender.mix(0xFFDCD5EE, 0xFFFFFFFF, Math.max(progress * 0.75F, hoverValue * 0.5F)));
        }

        @Override
        public void mouseDown(int mouseX, int mouseY, int button) {
            if (button == 0 && hovered(mouseX, mouseY, x, y, width, ROW_H)) {
                boolean next = !booleanProperty.getValue();
                booleanProperty.setValue(next);
                MoonSounds.play(next ? MoonSounds.Kind.TOGGLE_ON : MoonSounds.Kind.TOGGLE_OFF);
            }
        }

        @Override
        public void mouseUp(int mouseX, int mouseY, int button) {
        }
    }

    /* ------------------------------------------------------------------ slider */

    static final class SliderRow extends MoonSettingRow {
        static final float BASE_HEIGHT = 16.0F;
        private final DoubleProperty doubleProperty;
        private boolean dragging;
        private String editBuffer;
        private final MoonAnim hover = new MoonAnim(0.0F, 0.35F);

        SliderRow(DoubleProperty property) {
            super(property, BASE_HEIGHT, 0.0F);
            this.doubleProperty = property;
        }

        @Override
        public void update() {
            hover.update();
            if (dragging && !Mouse.isButtonDown(0)) {
                dragging = false;
            }
        }

        private void applyFromMouse(int mouseX, float cx, float cw) {
            double min = doubleProperty.getMin();
            double max = doubleProperty.getMax();
            double span = max - min;
            if (span <= 0.0) {
                return;
            }
            double newValue = min + (mouseX - cx) / (double) cw * span;
            newValue = Math.max(min, Math.min(max, newValue));
            double increment = doubleProperty.getIncrement();
            if (increment > 0.0) {
                newValue = Math.round(newValue / increment) * increment;
            }
            doubleProperty.setValue(newValue);
        }

        @Override
        public void draw(int mouseX, int mouseY) {
            float cx = contentX();
            float cw = contentWidth();
            String label = property.getLabel();
            double value = doubleProperty.getValue();
            double min = doubleProperty.getMin();
            double max = doubleProperty.getMax();
            double span = max - min;
            float fraction = span > 0.0 ? (float) Math.max(0.0, Math.min(1.0, (value - min) / span)) : 0.0F;
            int accent = MoonScreen.accent();
            boolean over = hovered(mouseX, mouseY, x, y, width, BASE_HEIGHT);
            hover.to(over ? 1.0F : 0.0F);
            float hoverValue = hover.get();

            if (dragging || hoverValue > 0.01F) {
                MoonRender.rect(x + 1.2F, y, width - 1.2F, BASE_HEIGHT,
                        MoonRender.argb(0xFFFFFF, 0.04F * (dragging ? 1.0F : hoverValue)));
            }

            float textCenterY = y + 5.0F;
            String valueText = editing && editBuffer != null
                    ? editBuffer + ((System.currentTimeMillis() / 500L) % 2L == 0L ? "|" : "")
                    : number(value, doubleProperty.getRepresentation());
            float valueWidth = MoonFonts.TINY.getWidth(valueText) + 4.0F;
            float boxX = cx + cw - valueWidth;
            boolean valueHovered = hovered(mouseX, mouseY, boxX, y + 0.5F, valueWidth, 9.5F);

            if (editing) {
                MoonRender.rect(boxX, y + 1.0F, valueWidth, 8.5F, 0xD806040D);
                MoonRender.rect(boxX, y + 8.5F, valueWidth, 1.0F, accent);
            } else if (valueHovered) {
                MoonRender.rect(boxX, y + 1.0F, valueWidth, 8.5F, MoonRender.argb(0xFFFFFF, 0.08F));
            }

            MoonRender.stringCenter(MoonFonts.TINY, valueText, boxX + 2.0F, textCenterY,
                    editing || dragging ? 0xFFFFFFFF : 0xFFCFC6E4);
            MoonRender.stringCenter(MoonFonts.SMALL,
                    MoonRender.trim(MoonFonts.SMALL, label, Math.max(12.0F, cw - valueWidth - 3.0F)),
                    cx, textCenterY,
                    MoonRender.mix(0xFFDCD5EE, 0xFFFFFFFF, dragging ? 1.0F : hoverValue * 0.6F));

            float trackY = y + 11.5F;
            float trackH = 2.6F;
            MoonRender.rect(cx, trackY, cw, trackH, MoonRender.argb(0xFFFFFF, 0.10F));
            float fillW = cw * fraction;
            if (fillW > 0.2F) {
                MoonRender.gradient(cx, trackY, fillW, trackH,
                        MoonRender.argb(accent, 0.95F),
                        MoonRender.argb(accent, 0.52F));
            }

            float thumbW = 1.6F;
            float thumbH = 4.6F;
            float thumbX = Math.max(cx, Math.min(cx + cw - thumbW, cx + fillW - thumbW / 2.0F));
            float thumbY = trackY - 1.0F;
            MoonRender.rect(thumbX, thumbY, thumbW, thumbH,
                    MoonRender.mix(0xFFE9E5F4, 0xFFFFFFFF, dragging ? 1.0F : hoverValue));

            if (dragging) {
                applyFromMouse(mouseX, cx, cw);
            }
        }

        @Override
        public void mouseDown(int mouseX, int mouseY, int button) {
            float cx = contentX();
            float cw = contentWidth();
            float valueWidth = MoonFonts.TINY.getWidth(number(doubleProperty.getValue(),
                    doubleProperty.getRepresentation())) + 4.0F;

            if (button == 0 && hovered(mouseX, mouseY, cx + cw - valueWidth, y + 0.5F, valueWidth, 9.5F)) {
                editing = true;
                editBuffer = number(doubleProperty.getValue(), doubleProperty.getRepresentation());
                return;
            }

            if (editing) {
                commit();
            }

            if (button == 0 && hovered(mouseX, mouseY, x, y, width, BASE_HEIGHT)) {
                dragging = true;
                applyFromMouse(mouseX, cx, cw);
            }
        }

        @Override
        public void mouseUp(int mouseX, int mouseY, int button) {
            dragging = false;
        }

        @Override
        public boolean key(char typedChar, int keyCode) {
            if (!editing) {
                return false;
            }

            if (keyCode == Keyboard.KEY_RETURN) {
                commit();
                return true;
            }

            if (keyCode == Keyboard.KEY_ESCAPE) {
                editing = false;
                editBuffer = null;
                return true;
            }

            if (keyCode == Keyboard.KEY_BACK) {
                if (editBuffer != null && editBuffer.length() > 0) {
                    editBuffer = editBuffer.substring(0, editBuffer.length() - 1);
                }
                return true;
            }

            if ((typedChar >= '0' && typedChar <= '9') || typedChar == '.' || typedChar == '-') {
                editBuffer = (editBuffer == null ? "" : editBuffer) + typedChar;
                return true;
            }

            return true;
        }

        private void commit() {
            if (editBuffer != null && !editBuffer.isEmpty()) {
                try {
                    double parsed = Double.parseDouble(editBuffer);
                    parsed = Math.max(doubleProperty.getMin(), Math.min(doubleProperty.getMax(), parsed));
                    doubleProperty.setValue(parsed);
                } catch (NumberFormatException ignored) {
                }
            }

            editing = false;
            editBuffer = null;
        }
    }

    /* -------------------------------------------------------------- enum / list */

    /** Shared dropdown row: enum picks one, multi-select toggles many. */
    static abstract class DropdownRow extends MoonSettingRow {
        private static final float BOX_Y_OFF = 9.5F;
        private static final float BOX_H = 11.0F;
        private static final float LIST_GAP = 0.5F;
        private static final float OPTION_H = 10.5F;
        private final MoonAnim hover = new MoonAnim(0.0F, 0.35F);

        DropdownRow(Property<?> property) {
            super(property, BASE, 0.0F);
        }

        abstract Object[] options();

        abstract String summary();

        abstract boolean selected(Object option);

        abstract void toggle(Object option);

        abstract boolean multi();

        @Override
        public void update() {
            animate(expand, open);
            hover.update();
            height = BASE + (options().length * OPTION_H + 1.5F) * expand.get();
        }

        @Override
        public void draw(int mouseX, int mouseY) {
            float cx = contentX();
            float cw = contentWidth();
            float progress = expand.get();
            boolean over = hovered(mouseX, mouseY, x, y, width, BOX_Y_OFF + BOX_H)
                    || (open && hoveredDropdown(mouseX, mouseY));
            hover.to(over ? 1.0F : 0.0F);
            float hoverValue = hover.get();

            MoonRender.stringCenter(MoonFonts.SMALL, MoonRender.trim(MoonFonts.SMALL, property.getLabel(), cw),
                    cx, y + 4.5F, MoonRender.mix(0xFFC8BFE0, 0xFFE9E5F4, Math.max(progress, hoverValue * 0.5F)));

            float boxY = y + BOX_Y_OFF;
            int accent = MoonScreen.accent();
            MoonRender.rect(cx, boxY, cw, BOX_H, 0xB807050F);
            if (progress > 0.01F) {
                MoonRender.gradient(cx, boxY, cw, BOX_H,
                        MoonRender.argb(accent, 0.26F * progress),
                        MoonRender.argb(accent, 0.06F * progress));
                MoonRender.rect(cx, boxY, 1.2F, BOX_H, MoonRender.argb(accent, 0.90F * progress));
            }
            if (hoverValue > 0.01F) {
                MoonRender.rect(cx, boxY, cw, BOX_H, MoonRender.argb(0xFFFFFF, 0.06F * hoverValue));
            }
            MoonRender.rect(cx, boxY + BOX_H - 0.5F, cw, 0.5F,
                    MoonRender.mix(MoonRender.argb(0xFFFFFF, 0.10F), accent, progress));

            String summary = MoonRender.trim(MoonFonts.SMALL, summary(), Math.max(10.0F, cw - 12.0F));
            MoonRender.stringCenter(MoonFonts.SMALL, summary, cx + 3.5F, boxY + BOX_H / 2.0F,
                    MoonRender.mix(0xFFDCD5EE, 0xFFFFFFFF, Math.max(progress, hoverValue * 0.6F)));
            MoonRender.chevron(cx + cw - 5.0F, boxY + BOX_H / 2.0F, 2.6F, 90.0F + 90.0F * progress,
                    MoonRender.mix(0xA6FFFFFF, 0xFFFFFFFF, Math.max(progress, hoverValue)));

            if (progress > 0.01F) {
                drawOptions(mouseX, mouseY, boxY + BOX_H + LIST_GAP, cw, progress);
            }
        }

        private void drawOptions(int mouseX, int mouseY, float top, float cw, float progress) {
            Object[] values = options();
            float fullHeight = values.length * OPTION_H;
            float visible = fullHeight * progress;
            if (visible <= 1.0F) {
                return;
            }

            float cx = contentX();
            int accent = MoonScreen.accent();
            MoonRender.beginScissor(RenderingUtils.getLockedResolution(), cx, top, cw, visible);
            MoonRender.rect(cx, top, cw, visible, 0xDC06040D);

            for (int i = 0; i < values.length; i++) {
                float optionY = top + i * OPTION_H;
                boolean isSelected = selected(values[i]);
                boolean optionHover = hovered(mouseX, mouseY, cx, optionY, cw, OPTION_H)
                        && mouseY <= top + visible;
                if (isSelected) {
                    MoonRender.gradient(cx, optionY, cw, OPTION_H,
                            MoonRender.argb(accent, 0.72F),
                            MoonRender.argb(accent, 0.24F));
                    MoonRender.rect(cx, optionY, 1.5F, OPTION_H, MoonRender.argb(accent, 0.96F));
                } else if (optionHover) {
                    MoonRender.rect(cx, optionY, cw, OPTION_H, MoonRender.argb(0xFFFFFF, 0.07F));
                }
                MoonRender.stringCenter(MoonFonts.SMALL,
                        MoonRender.trim(MoonFonts.SMALL, displayName(values[i]),
                                Math.max(10.0F, cw - (multi() ? 12.0F : 6.0F))),
                        cx + 3.5F, optionY + OPTION_H / 2.0F,
                        isSelected ? 0xFFFFFFFF : (optionHover ? 0xFFE9E5F4 : 0xFFB8AAD0));

                if (multi() && isSelected) {
                    MoonRender.iconCheck(cx + cw - 8.5F, optionY + 2.5F, 5.5F, 0xFFFFFFFF);
                }
            }

            MoonRender.rect(cx, top, 1.0F, visible, MoonRender.argb(accent, 0.45F));
            MoonRender.endScissor();
        }

        @Override
        public void mouseDown(int mouseX, int mouseY, int button) {
            if (button != 0) {
                return;
            }

            if (hovered(mouseX, mouseY, x, y, width, BOX_Y_OFF + BOX_H)) {
                open = !open;
                MoonSounds.play(MoonSounds.Kind.EXPAND);
                return;
            }

            if (!open) {
                return;
            }

            Object[] values = options();
            float top = y + BOX_Y_OFF + BOX_H + LIST_GAP;

            for (int i = 0; i < values.length; i++) {
                float optionY = top + i * OPTION_H;

                if (hovered(mouseX, mouseY, contentX(), optionY, contentWidth(), OPTION_H)) {
                    toggle(values[i]);
                    MoonSounds.play(MoonSounds.Kind.CLICK);

                    if (!multi()) {
                        open = false;
                    }

                    return;
                }
            }
        }

        @Override
        public void mouseUp(int mouseX, int mouseY, int button) {
        }

        boolean hoveredDropdown(int mouseX, int mouseY) {
            float top = y + BOX_Y_OFF + BOX_H + LIST_GAP;
            return mouseX >= contentX() && mouseX <= contentX() + contentWidth()
                    && mouseY >= top && mouseY <= top + options().length * OPTION_H * expand.get();
        }
    }

    static final class EnumRow extends DropdownRow {
        private final EnumProperty<?> enumProperty;

        EnumRow(EnumProperty<?> property) {
            super(property);
            this.enumProperty = property;
        }

        @Override
        Object[] options() {
            return enumProperty.getValues();
        }

        @Override
        String summary() {
            return displayName(enumProperty.getValue());
        }

        @Override
        boolean selected(Object option) {
            return enumProperty.getValue() == option;
        }

        @Override
        boolean multi() {
            return false;
        }

        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        void toggle(Object option) {
            ((EnumProperty) enumProperty).setValue((Enum) option);
        }
    }

    /** Dropdown backed by OpenB4 mode sliders (indexed string choices). */
    static final class StringEnumRow extends DropdownRow {
        private final StringEnumProperty stringProperty;

        StringEnumRow(StringEnumProperty property) {
            super(property);
            this.stringProperty = property;
        }

        @Override
        Object[] options() {
            return stringProperty.getValues();
        }

        @Override
        String summary() {
            String value = stringProperty.getValue();
            return value == null || value.isEmpty() ? "None" : value;
        }

        @Override
        boolean selected(Object option) {
            return option != null && option.equals(stringProperty.getValue());
        }

        @Override
        boolean multi() {
            return false;
        }

        @Override
        void toggle(Object option) {
            if (option != null) {
                stringProperty.setValue(String.valueOf(option));
            }
        }
    }

    static final class MultiSelectRow extends DropdownRow {
        private final MultiSelectEnumProperty<?> multiProperty;

        MultiSelectRow(MultiSelectEnumProperty<?> property) {
            super(property);
            this.multiProperty = property;
        }

        @Override
        Object[] options() {
            return multiProperty.getValues();
        }

        @Override
        String summary() {
            StringBuilder builder = new StringBuilder();

            for (Object value : multiProperty.getValue()) {
                if (builder.length() > 0) {
                    builder.append(", ");
                }

                builder.append(displayName(value));
            }

            return builder.length() == 0 ? "None selected" : builder.toString();
        }

        @Override
        boolean selected(Object option) {
            return multiProperty.getValue().contains(option);
        }

        @Override
        boolean multi() {
            return true;
        }

        @Override
        void toggle(Object option) {
            Object[] values = options();

            for (int i = 0; i < values.length; i++) {
                if (values[i] == option) {
                    multiProperty.setValue(i);
                    return;
                }
            }
        }
    }

    /* ------------------------------------------------------------------- color */

    static final class ColorRow extends MoonSettingRow {
        private static final float COLLAPSED_H = 13.0F;
        private static final float HEADER_H = 11.0F;
        private static final float PICKER_H = 78.0F;
        private final Property<Integer> colorProperty;
        private final MoonAnim hover = new MoonAnim(0.0F, 0.35F);
        private float hue;
        private float saturation;
        private float brightness;
        private int alpha = 255;
        private boolean draggingSv;
        private boolean draggingHue;
        private boolean draggingAlpha;
        private long copiedAt;

        ColorRow(Property<Integer> property) {
            super(property, COLLAPSED_H, PICKER_H);
            this.colorProperty = property;
            syncFromValue();
        }

        private void syncFromValue() {
            int value = colorProperty.getValue();
            float[] hsb = Color.RGBtoHSB((value >> 16) & 0xFF, (value >> 8) & 0xFF, value & 0xFF, null);
            this.hue = hsb[0];
            this.saturation = hsb[1];
            this.brightness = hsb[2];
            this.alpha = (value >>> 24) & 0xFF;
        }

        @Override
        public void update() {
            animate(expand, open);
            hover.update();
            height = COLLAPSED_H + PICKER_H * expand.get();
            if (!Mouse.isButtonDown(0)) {
                draggingSv = false;
                draggingHue = false;
                draggingAlpha = false;
            }
        }

        @Override
        public void draw(int mouseX, int mouseY) {
            float cx = contentX();
            float cy = y + 1.0F;
            float cw = contentWidth();
            float progress = expand.get();
            int value = colorProperty.getValue();
            String hex = String.format("#%06X", value & 0xFFFFFF);
            int accent = MoonScreen.accent();
            boolean overHeader = hovered(mouseX, mouseY, cx, cy, cw, HEADER_H);
            hover.to(overHeader ? 1.0F : 0.0F);
            float hoverValue = hover.get();

            MoonRender.rect(cx, cy, cw, HEADER_H, 0xB807050F);
            if (progress > 0.01F) {
                MoonRender.gradient(cx, cy, cw, HEADER_H,
                        MoonRender.argb(accent, 0.24F * progress),
                        MoonRender.argb(accent, 0.06F * progress));
                MoonRender.rect(cx, cy, 1.2F, HEADER_H, MoonRender.argb(accent, 0.90F * progress));
            }
            if (hoverValue > 0.01F) {
                MoonRender.rect(cx, cy, cw, HEADER_H, MoonRender.argb(0xFFFFFF, 0.06F * hoverValue));
            }

            float swatchW = 12.0F;
            float swatchH = 7.0F;
            float swatchX = cx + cw - 14.0F;
            float swatchY = cy + 2.0F;
            MoonRender.rect(swatchX, swatchY, swatchW, swatchH, 0xFF000000 | (value & 0xFFFFFF));
            MoonRender.outlineRect(swatchX, swatchY, swatchW, swatchH, 0.5F, 0x55FFFFFF);

            float labelRight = swatchX - 3.0F;
            if (cw >= 95.0F) {
                float hexW = MoonFonts.TINY.getWidth(hex);
                float hexX = swatchX - 4.0F - hexW;
                MoonRender.stringCenter(MoonFonts.TINY, hex, hexX, cy + HEADER_H / 2.0F,
                        MoonRender.mix(MoonRender.TEXT_MUTED, MoonRender.TEXT_DIM, Math.max(progress, hoverValue)));
                labelRight = hexX - 3.0F;
            }

            float labelMax = Math.max(12.0F, labelRight - (cx + 3.5F));
            MoonRender.stringCenter(MoonFonts.SMALL, MoonRender.trim(MoonFonts.SMALL, property.getLabel(), labelMax),
                    cx + 3.5F, cy + HEADER_H / 2.0F,
                    MoonRender.mix(0xFFDCD5EE, 0xFFFFFFFF, Math.max(progress, hoverValue * 0.7F)));

            if (progress <= 0.01F) {
                return;
            }

            float bodyTop = cy + HEADER_H + 1.0F;
            float bodyH = (PICKER_H - 2.0F) * progress;
            MoonRender.beginScissor(RenderingUtils.getLockedResolution(), cx, bodyTop, cw, bodyH);
            MoonRender.rect(cx, bodyTop, cw, bodyH, 0xDC06040D);
            MoonRender.rect(cx, bodyTop, 1.0F, bodyH, MoonRender.argb(accent, 0.50F));

            float svX = cx + 3.0F;
            float svY = bodyTop + 3.0F;
            float svW = Math.max(10.0F, cw - 6.0F);
            float svH = 42.0F;
            float hueY = svY + svH + 4.0F;
            float alphaY = hueY + 7.5F;
            float hexRowY = alphaY + 7.0F;

            int pure = Color.HSBtoRGB(hue, 1.0F, 1.0F) | 0xFF000000;
            // True 2D SV square: horizontal white -> hue, then vertical transparent -> black
            MoonRender.gradient(svX, svY, svW, svH, 0xFFFFFFFF, pure);
            MoonRender.gradientV(svX, svY, svW, svH, 0x00000000, 0xFF000000);
            MoonRender.outlineRect(svX - 0.5F, svY - 0.5F, svW + 1.0F, svH + 1.0F, 0.5F, 0x33FFFFFF);

            float cursorX = svX + saturation * svW;
            float cursorY = svY + (1.0F - brightness) * svH;
            MoonRender.rect(cursorX - 2.5F, cursorY - 2.5F, 5.0F, 5.0F, 0xFFFFFFFF);
            MoonRender.rect(cursorX - 1.5F, cursorY - 1.5F, 3.0F, 3.0F, 0xFF000000 | (value & 0xFFFFFF));

            for (int i = 0; i < 6; i++) {
                int c1 = Color.HSBtoRGB(i / 6.0F, 1.0F, 1.0F);
                int c2 = Color.HSBtoRGB((i + 1) / 6.0F, 1.0F, 1.0F);
                MoonRender.gradient(svX + svW * i / 6.0F, hueY, svW / 6.0F + 0.5F, 4.5F, c1, c2);
            }
            float hueCursorX = Math.max(svX, Math.min(svX + svW - 1.8F, svX + svW * hue - 0.9F));
            MoonRender.rect(hueCursorX, hueY - 1.0F, 1.8F, 6.5F, 0xFFFFFFFF);

            for (int i = 0; i < 8; i++) {
                for (int j = 0; j < 2; j++) {
                    MoonRender.rect(svX + svW * i / 8.0F, alphaY + j * 2.0F, svW / 8.0F, 2.0F,
                            ((i + j) % 2 == 0) ? 0xFF4A4060 : 0xFF282038);
                }
            }
            MoonRender.gradient(svX, alphaY, svW, 4.0F, pure & 0x00FFFFFF, pure);
            float alphaCursorX = Math.max(svX, Math.min(svX + svW - 1.8F, svX + svW * (alpha / 255.0F) - 0.9F));
            MoonRender.rect(alphaCursorX, alphaY - 1.0F, 1.8F, 6.0F, 0xFFFFFFFF);

            float btnSize = 10.5F;
            float pasteX = svX + svW - btnSize;
            float copyX = pasteX - 1.5F - btnSize;
            float hexBoxW = Math.max(10.0F, copyX - 2.0F - svX);

            MoonRender.rect(svX, hexRowY, hexBoxW, btnSize, 0xB8080612);
            MoonRender.stringCenter(MoonFonts.TINY, MoonRender.trim(MoonFonts.TINY, hex, Math.max(6.0F, hexBoxW - 4.0F)),
                    svX + 2.5F, hexRowY + btnSize / 2.0F, MoonRender.TEXT);

            boolean copiedRecently = System.currentTimeMillis() - copiedAt < 1200L;
            boolean overCopy = hovered(mouseX, mouseY, copyX, hexRowY, btnSize, btnSize);
            MoonRender.rect(copyX, hexRowY, btnSize, btnSize, 0xB8080612);
            if (overCopy) {
                MoonRender.gradient(copyX, hexRowY, btnSize, btnSize,
                        MoonRender.argb(accent, 0.72F), MoonRender.argb(accent, 0.28F));
            }
            MoonRender.stringCenterX(MoonFonts.TINY, copiedRecently ? "OK" : "C",
                    copyX + btnSize / 2.0F, hexRowY + btnSize / 2.0F,
                    copiedRecently ? accent : (overCopy ? 0xFFFFFFFF : MoonRender.TEXT_DIM));

            boolean overPaste = hovered(mouseX, mouseY, pasteX, hexRowY, btnSize, btnSize);
            MoonRender.rect(pasteX, hexRowY, btnSize, btnSize, 0xB8080612);
            if (overPaste) {
                MoonRender.gradient(pasteX, hexRowY, btnSize, btnSize,
                        MoonRender.argb(accent, 0.72F), MoonRender.argb(accent, 0.28F));
            }
            MoonRender.stringCenterX(MoonFonts.TINY, "P",
                    pasteX + btnSize / 2.0F, hexRowY + btnSize / 2.0F,
                    overPaste ? 0xFFFFFFFF : MoonRender.TEXT_DIM);

            MoonRender.endScissor();

            if (draggingSv) {
                saturation = clamp((mouseX - svX) / svW);
                brightness = 1.0F - clamp((mouseY - svY) / svH);
                apply();
            } else if (draggingHue) {
                hue = clamp((mouseX - svX) / svW);
                apply();
            } else if (draggingAlpha) {
                alpha = Math.round(clamp((mouseX - svX) / svW) * 255.0F);
                apply();
            }
        }

        private float clamp(float value) {
            return Math.max(0.0F, Math.min(1.0F, value));
        }

        private void apply() {
            int rgb = Color.HSBtoRGB(hue, saturation, brightness) & 0xFFFFFF;
            colorProperty.setValue((alpha << 24) | rgb);
        }

        @Override
        public void mouseDown(int mouseX, int mouseY, int button) {
            if (button != 0) {
                return;
            }

            float cx = contentX();
            float cy = y + 1.0F;
            float cw = contentWidth();

            if (hovered(mouseX, mouseY, cx, cy, cw, HEADER_H)) {
                open = !open;
                syncFromValue();
                return;
            }

            if (!open) {
                return;
            }

            float bodyTop = cy + HEADER_H + 1.0F;
            float svX = cx + 3.0F;
            float svY = bodyTop + 3.0F;
            float svW = Math.max(10.0F, cw - 6.0F);
            float svH = 42.0F;
            float hueY = svY + svH + 4.0F;
            float alphaY = hueY + 7.5F;
            float hexRowY = alphaY + 7.0F;
            float btnSize = 10.5F;
            float pasteX = svX + svW - btnSize;
            float copyX = pasteX - 1.5F - btnSize;

            if (hovered(mouseX, mouseY, svX, svY, svW, svH)) {
                draggingSv = true;
                saturation = clamp((mouseX - svX) / svW);
                brightness = 1.0F - clamp((mouseY - svY) / svH);
                apply();
            } else if (hovered(mouseX, mouseY, svX, hueY - 1.5F, svW, 7.5F)) {
                draggingHue = true;
                hue = clamp((mouseX - svX) / svW);
                apply();
            } else if (hovered(mouseX, mouseY, svX, alphaY - 1.5F, svW, 7.0F)) {
                draggingAlpha = true;
                alpha = Math.round(clamp((mouseX - svX) / svW) * 255.0F);
                apply();
            } else if (hovered(mouseX, mouseY, copyX, hexRowY, btnSize, btnSize)) {
                GuiScreen.setClipboardString(String.format("#%06X", colorProperty.getValue() & 0xFFFFFF));
                copiedAt = System.currentTimeMillis();
            } else if (hovered(mouseX, mouseY, pasteX, hexRowY, btnSize, btnSize)) {
                pasteHex();
            }
        }

        private void pasteHex() {
            try {
                String raw = GuiScreen.getClipboardString();
                if (raw == null) {
                    return;
                }
                String hex = raw.trim();
                if (hex.startsWith("#")) {
                    hex = hex.substring(1);
                }
                if (hex.length() == 6) {
                    colorProperty.setValue(0xFF000000 | Integer.parseInt(hex, 16));
                    syncFromValue();
                } else if (hex.length() == 8) {
                    colorProperty.setValue((int) Long.parseLong(hex, 16));
                    syncFromValue();
                }
            } catch (Exception ignored) {
            }
        }

        @Override
        public void mouseUp(int mouseX, int mouseY, int button) {
            draggingSv = false;
            draggingHue = false;
            draggingAlpha = false;
        }
    }

    /* -------------------------------------------------------------------- text */

    static final class TextRow extends MoonSettingRow {
        private static final float BOX_Y_OFF = 9.5F;
        private static final float BOX_H = 11.0F;
        private final Property<String> textProperty;
        private String buffer;

        TextRow(Property<String> property) {
            super(property, BASE, 0.0F);
            this.textProperty = property;
        }

        @Override
        public void update() {
        }

        @Override
        public void draw(int mouseX, int mouseY) {
            float cx = contentX();
            float cw = contentWidth();
            float boxY = y + BOX_Y_OFF;
            boolean over = hovered(mouseX, mouseY, cx, boxY, cw, BOX_H);
            int accent = MoonScreen.accent();
            MoonRender.stringCenter(MoonFonts.SMALL, MoonRender.trim(MoonFonts.SMALL, property.getLabel(), cw),
                    cx, y + 4.5F, MoonRender.mix(0xFFC8BFE0, 0xFFE9E5F4, editing ? 1.0F : (over ? 0.5F : 0.0F)));
            MoonRender.rect(cx, boxY, cw, BOX_H, 0xB807050F);
            if (editing) {
                MoonRender.rect(cx, boxY, 1.2F, BOX_H, accent);
                MoonRender.rect(cx, boxY + BOX_H - 1.0F, cw, 1.0F, accent);
            } else {
                if (over) {
                    MoonRender.rect(cx, boxY, cw, BOX_H, MoonRender.argb(0xFFFFFF, 0.05F));
                }
                MoonRender.rect(cx, boxY + BOX_H - 0.5F, cw, 0.5F, MoonRender.argb(0xFFFFFF, 0.10F));
            }
            String text = editing && buffer != null
                    ? buffer + ((System.currentTimeMillis() / 500L) % 2L == 0L ? "|" : "")
                    : String.valueOf(textProperty.getValue());
            MoonRender.stringCenter(MoonFonts.SMALL, MoonRender.trim(MoonFonts.SMALL, text, Math.max(8.0F, cw - 6.0F)),
                    cx + 3.5F, boxY + BOX_H / 2.0F, editing ? 0xFFFFFFFF : 0xFFDCD5EE);
        }

        @Override
        public void mouseDown(int mouseX, int mouseY, int button) {
            if (button == 0 && hovered(mouseX, mouseY, contentX(), y + BOX_Y_OFF, contentWidth(), BOX_H)) {
                editing = true;
                buffer = String.valueOf(textProperty.getValue());
            } else if (editing) {
                commit();
            }
        }

        @Override
        public void mouseUp(int mouseX, int mouseY, int button) {
        }

        @Override
        public boolean key(char typedChar, int keyCode) {
            if (!editing) {
                return false;
            }

            if (keyCode == Keyboard.KEY_RETURN) {
                commit();
                return true;
            }

            if (keyCode == Keyboard.KEY_ESCAPE) {
                editing = false;
                buffer = null;
                return true;
            }

            if (keyCode == Keyboard.KEY_BACK) {
                if (buffer != null && buffer.length() > 0) {
                    buffer = buffer.substring(0, buffer.length() - 1);
                }
                return true;
            }

            if (typedChar >= ' ' && typedChar < 127 && buffer != null && buffer.length() < 64) {
                buffer += typedChar;
            }

            return true;
        }

        private void commit() {
            if (buffer != null) {
                textProperty.setValue(buffer);
            }

            editing = false;
            buffer = null;
        }
    }
}
