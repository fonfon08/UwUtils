package xyz.uwutils.gui.uw;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ChatAllowedCharacters;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import xyz.uwutils.backend.RemoteState;
import xyz.uwutils.gui.moon.MoonFonts;
import xyz.uwutils.gui.moon.MoonRender;
import xyz.uwutils.gui.moon.MoonSounds;
import xyz.uwutils.gui.moon.MoonTimed;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.GuiModule;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.property.Property;
import xyz.uwutils.property.impl.DoubleProperty;
import xyz.uwutils.property.impl.Representation;
import xyz.uwutils.property.impl.StringEnumProperty;
import xyz.uwutils.util.render.LockedResolution;
import xyz.uwutils.util.render.RenderingUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * UwUtils ClickGUI: one fixed square panel. Left rail lists the categories that
 * actually have modules, the right pane lists modules with inline (accordion)
 * settings so nothing ever floats or drops out of the panel.
 */
public final class UwUtilsScreen extends GuiScreen {

    // Melatonin palette: lavender accent over a purple-black slab.
    private static final int ACCENT = 0xFFB794F6;
    private static final int ACCENT_DEEP = 0xFF7C5CBF;

    private static final int COL_TEXT = 0xFFF2EEFB;
    private static final int COL_TEXT_SOFT = 0xFFDCD5EE;
    private static final int COL_TEXT_DIM = 0xFFB8AAD0;
    private static final int COL_TEXT_MUTED = 0xFF7A7194;

    private static final int COL_PANEL_TOP = 0xF6141024;
    private static final int COL_PANEL_BOTTOM = 0xF60C0916;
    private static final int COL_BORDER = 0xFF2E2742;
    private static final int COL_FIELD = 0xFF120E1E;
    private static final int COL_FIELD_BORDER = 0xFF352C4D;
    private static final int COL_ROW_HOVER = 0x14FFFFFF;
    private static final int COL_DIVIDER = 0x18FFFFFF;
    private static final int COL_TRACK = 0xFF231C36;
    private static final int COL_BOX = 0xFF120E1E;
    private static final int COL_BOX_BORDER = 0xFF40365A;
    private static final int COL_INK = 0xFF0B0814;

    private static final float PANEL_MAX = 432.0F;
    private static final float PANEL_MIN = 180.0F;
    private static final float HEADER_H = 46.0F;
    private static final float FOOTER_H = 24.0F;
    private static final float ROW_H = 24.0F;
    private static final float SEARCH_H = 20.0F;
    private static final float RAIL_ITEM_H = 22.0F;
    private static final float RAIL_ITEM_GAP = 1.0F;

    private static final int KIND_NONE = 0;
    private static final int KIND_BOOL = 1;
    private static final int KIND_SLIDER = 2;
    private static final int KIND_MODE = 3;

    private static UwUtilsScreen instance;
    private static int drawDebugFrames;

    private final MoonTimed openAnim = new MoonTimed(0.0F, 180L, MoonTimed.Ease.OUT_CUBIC);
    private final Set<String> expanded = new HashSet<String>();
    private final List<Row> rows = new ArrayList<Row>();
    private final List<Category> railCategories = new ArrayList<Category>();

    /** null = "All". */
    private Category selected;
    private String query = "";
    private boolean searchFocused;
    private DoubleProperty dragging;
    private float scroll;
    private float scrollTarget;
    private float contentHeight;
    private Module hoveredModule;

    private float sw;
    private float sh;
    private float size;
    private float px;
    private float py;
    private float railW;
    private float headerBottom;
    private float footerY;
    private float searchX;
    private float searchY;
    private float searchW;
    private float searchH;
    private float listX;
    private float listTop;
    private float listW;
    private float listH;
    private float closeX;
    private float closeY;

    private static final class Row {
        final Module module;
        final Property<?> property;
        final int kind;
        final float y;
        final float h;

        Row(Module module, Property<?> property, int kind, float y, float h) {
            this.module = module;
            this.property = property;
            this.kind = kind;
            this.y = y;
            this.h = h;
        }
    }

    private UwUtilsScreen() {
    }

    /* ------------------------------------------------------------------ statics */

    public static void openScreen() {
        if (instance == null) {
            instance = new UwUtilsScreen();
        }
        Minecraft.getMinecraft().displayGuiScreen(instance);
    }

    public static boolean isOpen() {
        return Minecraft.getMinecraft().currentScreen instanceof UwUtilsScreen;
    }

    /* ------------------------------------------------------------------ lifecycle */

    @Override
    public void initGui() {
        layout();
        rebuildCategories();
        rebuildRows();
        clampScroll();
        openAnim.snap(0.0F);
        openAnim.to(1.0F);
        Keyboard.enableRepeatEvents(true);
        drawDebugFrames = 0;
        xyz.uwutils.runtime.RuntimeLog.info("uw screen init sw=" + sw + " sh=" + sh + " size=" + size
                + " display=" + org.lwjgl.opengl.Display.getWidth() + "x" + org.lwjgl.opengl.Display.getHeight()
                + " guiScale=" + mc.gameSettings.guiScale + " scaled=" + this.width + "x" + this.height);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        dragging = null;
        searchFocused = false;
        hoveredModule = null;
        GuiModule.restoreScale();
        RemoteState.flushAsync();
        super.onGuiClosed();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    /* ------------------------------------------------------------------ geometry */

    private void layout() {
        LockedResolution res = RenderingUtils.getLockedResolution();
        sw = res.getWidth();
        sh = res.getHeight();
        size = Math.max(PANEL_MIN, Math.min(PANEL_MAX, Math.min(sw - 16.0F, sh - 16.0F)));
        px = (sw - size) / 2.0F;
        py = (sh - size) / 2.0F;
        railW = Math.min(108.0F, size * 0.30F);
        headerBottom = py + HEADER_H;
        footerY = py + size - FOOTER_H;

        float paneX = px + railW + 10.0F;
        float paneW = Math.max(40.0F, size - railW - 20.0F);
        searchX = paneX;
        searchY = headerBottom + 10.0F;
        searchW = paneW;
        searchH = SEARCH_H;
        listX = paneX;
        listW = paneW;
        listTop = searchY + searchH + 8.0F;
        listH = Math.max(16.0F, footerY - 6.0F - listTop);
        closeX = px + size - 12.0F - 18.0F;
        closeY = py + 13.0F;
    }

    private void rebuildCategories() {
        railCategories.clear();
        for (Category category : Category.values()) {
            for (Module module : ModuleManager.modules) {
                if (module != null && module.moduleCategory() == category) {
                    railCategories.add(category);
                    break;
                }
            }
        }
    }

    private void rebuildRows() {
        rows.clear();
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<Module> visible = new ArrayList<Module>();
        for (Module module : ModuleManager.modules) {
            if (module == null) {
                continue;
            }
            if (!q.isEmpty()) {
                if (!matches(module, q)) {
                    continue;
                }
            } else if (selected != null && module.moduleCategory() != selected) {
                continue;
            }
            visible.add(module);
        }
        Collections.sort(visible, new Comparator<Module>() {
            @Override
            public int compare(Module a, Module b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        float y = 0.0F;
        for (Module module : visible) {
            rows.add(new Row(module, null, KIND_NONE, y, ROW_H));
            y += ROW_H;
            if (!expanded.contains(module.getName())) {
                continue;
            }
            for (Property<?> property : module.getElements()) {
                int kind = kindOf(property);
                if (kind == KIND_NONE) {
                    continue;
                }
                float h = kind == KIND_SLIDER ? 30.0F : (kind == KIND_BOOL ? 20.0F : 22.0F);
                rows.add(new Row(module, property, kind, y, h));
                y += h;
            }
        }
        contentHeight = y;
    }

    private static boolean matches(Module module, String q) {
        String name = module.getName();
        if (name != null && name.toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        for (Property<?> property : module.getElements()) {
            if (property != null && property.getLabel() != null
                    && property.getLabel().toLowerCase(Locale.ROOT).contains(q)) {
                return true;
            }
        }
        return false;
    }

    private static int kindOf(Property<?> property) {
        if (property == null) {
            return KIND_NONE;
        }
        if (property instanceof DoubleProperty) {
            return KIND_SLIDER;
        }
        if (property instanceof StringEnumProperty) {
            return KIND_MODE;
        }
        try {
            if (property.getType() == Boolean.class) {
                return KIND_BOOL;
            }
        } catch (Throwable ignored) {
            // null-backed property values have no runtime type to inspect
        }
        return KIND_NONE;
    }

    private float maxScroll() {
        return Math.max(0.0F, contentHeight - listH);
    }

    private void clampScroll() {
        float max = maxScroll();
        scrollTarget = Math.max(0.0F, Math.min(max, scrollTarget));
        scroll = Math.max(0.0F, Math.min(max, scroll));
    }

    private static boolean inside(float mx, float my, float x, float y, float w, float h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static String categoryLabel(Category category) {
        return category.name().toUpperCase(Locale.ROOT);
    }

    /* ------------------------------------------------------------------ input */

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0 || mc.displayWidth <= 0 || mc.displayHeight <= 0) {
            return;
        }
        layout();
        int mx = Mouse.getEventX() * this.width / mc.displayWidth;
        int my = this.height - Mouse.getEventY() * this.height / mc.displayHeight - 1;
        if (!inside(mx, my, listX, listTop, listW, listH)) {
            return;
        }
        rebuildRows();
        float dir = wheel > 0 ? -1.0F : 1.0F;
        scrollTarget = Math.max(0.0F, Math.min(maxScroll(), scrollTarget + dir * 26.0F));
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        layout();
        rebuildCategories();
        rebuildRows();
        clampScroll();

        if (!inside(mouseX, mouseY, px, py, size, size)) {
            searchFocused = false;
            return;
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);

        if (inside(mouseX, mouseY, closeX, closeY, 18.0F, 18.0F)) {
            mc.displayGuiScreen(null);
            return;
        }

        float itemX = px + 8.0F;
        float itemW = railW - 16.0F;
        float itemY = headerBottom + 10.0F;
        for (int i = -1; i < railCategories.size(); i++) {
            if (inside(mouseX, mouseY, itemX, itemY, itemW, RAIL_ITEM_H)) {
                Category category = i < 0 ? null : railCategories.get(i);
                if (selected != category) {
                    selected = category;
                    scroll = 0.0F;
                    scrollTarget = 0.0F;
                    MoonSounds.play(MoonSounds.Kind.TAB);
                }
                searchFocused = false;
                return;
            }
            itemY += RAIL_ITEM_H + RAIL_ITEM_GAP;
        }

        if (inside(mouseX, mouseY, searchX, searchY, searchW, searchH)) {
            searchFocused = true;
            return;
        }
        searchFocused = false;

        if (!inside(mouseX, mouseY, listX, listTop, listW, listH)) {
            return;
        }
        float contentY = mouseY - listTop + scroll;
        for (Row row : rows) {
            if (contentY < row.y || contentY >= row.y + row.h) {
                continue;
            }
            if (row.property == null) {
                Module module = row.module;
                boolean hasProps = !module.getElements().isEmpty();
                boolean chevronHit = hasProps && mouseX >= listX + listW - 46.0F;
                if (mouseButton == 1) {
                    if (hasProps) {
                        toggleExpanded(module);
                    }
                    return;
                }
                if (mouseButton == 0) {
                    if (chevronHit || module.noToggle) {
                        if (hasProps) {
                            toggleExpanded(module);
                        }
                        return;
                    }
                    module.toggle();
                    MoonSounds.play(module.isEnabled() ? MoonSounds.Kind.TOGGLE_ON : MoonSounds.Kind.TOGGLE_OFF);
                }
                return;
            }
            Property<?> property = row.property;
            if (mouseButton == 0) {
                if (row.kind == KIND_SLIDER && property instanceof DoubleProperty) {
                    dragging = (DoubleProperty) property;
                    applySlider(mouseX);
                } else if (row.kind == KIND_BOOL) {
                    toggleBoolean(property);
                } else if (row.kind == KIND_MODE) {
                    cycleMode(property, 1);
                }
            } else if (mouseButton == 1 && row.kind == KIND_MODE) {
                cycleMode(property, -1);
            }
            return;
        }
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        dragging = null;
        super.mouseReleased(mouseX, mouseY, state);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(null);
            return;
        }
        if (searchFocused) {
            if (keyCode == Keyboard.KEY_RETURN) {
                searchFocused = false;
                return;
            }
            if (keyCode == Keyboard.KEY_BACK) {
                if (!query.isEmpty()) {
                    query = query.substring(0, query.length() - 1);
                    scroll = 0.0F;
                    scrollTarget = 0.0F;
                }
                return;
            }
            if (keyCode == Keyboard.KEY_DELETE) {
                query = "";
                scroll = 0.0F;
                scrollTarget = 0.0F;
                return;
            }
            if (typedChar >= 32 && typedChar != 127 && query.length() < 32
                    && ChatAllowedCharacters.isAllowedCharacter(typedChar)) {
                query += typedChar;
                scroll = 0.0F;
                scrollTarget = 0.0F;
            }
            return;
        }
        if (keyCode == Keyboard.KEY_F && isCtrlKeyDown()) {
            searchFocused = true;
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    private void toggleExpanded(Module module) {
        String name = module.getName();
        if (!expanded.remove(name)) {
            expanded.add(name);
        }
        MoonSounds.play(MoonSounds.Kind.CLICK);
    }

    @SuppressWarnings("unchecked")
    private void toggleBoolean(Property<?> property) {
        Property<Boolean> boolProperty = (Property<Boolean>) (Property<?>) property;
        boolean next = !Boolean.TRUE.equals(boolProperty.getValue());
        boolProperty.setValue(Boolean.valueOf(next));
        MoonSounds.play(next ? MoonSounds.Kind.TOGGLE_ON : MoonSounds.Kind.TOGGLE_OFF);
    }

    private void cycleMode(Property<?> property, int delta) {
        if (!(property instanceof StringEnumProperty)) {
            return;
        }
        StringEnumProperty mode = (StringEnumProperty) property;
        String[] values = mode.getValues();
        if (values == null || values.length == 0) {
            return;
        }
        int index = mode.indexOf(mode.getValue());
        if (index < 0) {
            index = 0;
        }
        index = (index + delta + values.length) % values.length;
        mode.setValue(index);
        MoonSounds.play(MoonSounds.Kind.CLICK);
    }

    private void applySlider(int mouseX) {
        DoubleProperty slider = dragging;
        if (slider == null) {
            return;
        }
        float trackX = listX + 16.0F;
        float trackW = Math.max(10.0F, listW - 28.0F);
        double frac = (mouseX - trackX) / (double) trackW;
        frac = Math.max(0.0, Math.min(1.0, frac));
        double raw = slider.getMin() + (slider.getMax() - slider.getMin()) * frac;
        double inc = slider.getIncrement();
        if (inc > 0.0) {
            raw = slider.getMin() + Math.round((raw - slider.getMin()) / inc) * inc;
        }
        raw = Math.max(slider.getMin(), Math.min(slider.getMax(), raw));
        Double current = slider.getValue();
        if (current != null && Math.abs(current.doubleValue() - raw) < 1.0E-9) {
            return;
        }
        slider.setValue(Double.valueOf(raw));
    }

    /* ------------------------------------------------------------------ draw */

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        layout();
        rebuildCategories();
        rebuildRows();
        clampScroll();
        scroll += (scrollTarget - scroll) * 0.35F;
        if (Math.abs(scrollTarget - scroll) < 0.05F) {
            scroll = scrollTarget;
        }
        if (dragging != null) {
            if (!Mouse.isButtonDown(0)) {
                dragging = null;
            } else {
                applySlider(mouseX);
            }
        }

        openAnim.update();
        float alpha = openAnim.get();
        hoveredModule = null;
        if (drawDebugFrames < 3) {
            ++drawDebugFrames;
            xyz.uwutils.runtime.RuntimeLog.info("uw screen draw#" + drawDebugFrames + " alpha=" + alpha
                    + " sw=" + sw + " sh=" + sh + " px=" + px + " py=" + py + " size=" + size
                    + " rows=" + rows.size() + " cats=" + railCategories.size()
                    + " mouse=" + mouseX + "," + mouseY + " this=" + this.width + "x" + this.height);
        }

        MoonRender.setAlpha(alpha);
        MoonRender.rect(0.0F, 0.0F, sw, sh, MoonRender.argb(0x0A0814, 0.62F));

        MoonRender.rect(px - 1.0F, py - 1.0F, size + 2.0F, size + 2.0F, 0x99000000);
        MoonRender.gradientV(px, py, size, size, COL_PANEL_TOP, COL_PANEL_BOTTOM);
        MoonRender.outlineRect(px, py, size, size, 1.0F, COL_BORDER);
        MoonRender.gradient(px, py, size, 2.0F, ACCENT, ACCENT_DEEP);

        drawHeader(mouseX, mouseY);
        drawRail(mouseX, mouseY);
        drawSearch(mouseX, mouseY);
        drawList(mouseX, mouseY);
        drawFooter();

        MoonRender.setAlpha(1.0F);
    }

    private void drawHeader(int mouseX, int mouseY) {
        MoonRender.rect(px + 14.0F, py + 11.0F, 3.0F, 19.0F, ACCENT);
        MoonRender.stringCenter(MoonFonts.TITLE, "UwUtils", px + 23.0F, py + 18.0F, COL_TEXT);
        MoonRender.stringCenter(MoonFonts.TINY, "made by fonfon", px + 23.5F, py + 33.0F,
                MoonRender.mix(COL_TEXT_DIM, ACCENT, 0.35F));

        boolean closeHover = inside(mouseX, mouseY, closeX, closeY, 18.0F, 18.0F);
        if (closeHover) {
            MoonRender.rect(closeX, closeY, 18.0F, 18.0F, COL_ROW_HOVER);
        }
        MoonRender.iconClose(closeX + 5.0F, closeY + 5.0F, 8.0F, closeHover ? COL_TEXT : COL_TEXT_DIM);
        MoonRender.rect(px, headerBottom, size, 1.0F, COL_DIVIDER);
    }

    private void drawRail(int mouseX, int mouseY) {
        float railH = footerY - headerBottom - 1.0F;
        if (railH > 0.0F) {
            MoonRender.rect(px, headerBottom + 1.0F, railW, railH, 0x38000000);
        }
        MoonRender.rect(px + railW, headerBottom, 1.0F, Math.max(0.0F, footerY - headerBottom), COL_DIVIDER);

        float itemX = px + 8.0F;
        float itemW = railW - 16.0F;
        float itemY = headerBottom + 10.0F;
        for (int i = -1; i < railCategories.size(); i++) {
            if (itemY + RAIL_ITEM_H > footerY) {
                break;
            }
            Category category = i < 0 ? null : railCategories.get(i);
            String label = category == null ? "ALL" : categoryLabel(category);
            boolean sel = selected == category;
            boolean hover = inside(mouseX, mouseY, itemX, itemY, itemW, RAIL_ITEM_H) && mouseY < footerY;
            if (sel) {
                MoonRender.rect(itemX, itemY, itemW, RAIL_ITEM_H, MoonRender.argb(ACCENT & 0xFFFFFF, 0.16F));
                MoonRender.rect(itemX, itemY, 2.0F, RAIL_ITEM_H, ACCENT);
            } else if (hover) {
                MoonRender.rect(itemX, itemY, itemW, RAIL_ITEM_H, COL_ROW_HOVER);
            }
            int color = sel ? COL_TEXT : (hover ? COL_TEXT_SOFT : COL_TEXT_DIM);
            MoonRender.stringCenter(MoonFonts.TINY, MoonRender.trim(MoonFonts.TINY, label, itemW - 14.0F),
                    itemX + 10.0F, itemY + RAIL_ITEM_H / 2.0F, color);
            itemY += RAIL_ITEM_H + RAIL_ITEM_GAP;
        }
    }

    private void drawSearch(int mouseX, int mouseY) {
        boolean searchHover = inside(mouseX, mouseY, searchX, searchY, searchW, searchH);
        MoonRender.rect(searchX, searchY, searchW, searchH, COL_FIELD);
        MoonRender.outlineRect(searchX, searchY, searchW, searchH, 1.0F,
                searchFocused ? ACCENT : (searchHover ? 0xFF5C4E80 : COL_FIELD_BORDER));
        MoonRender.iconSearch(searchX + 5.0F, searchY + 5.5F, 9.0F, searchFocused ? ACCENT : COL_TEXT_MUTED);

        float textX = searchX + 18.0F;
        String shown = query.isEmpty() ? (searchFocused ? "" : "Search...") : query;
        int shownColor = query.isEmpty() ? COL_TEXT_MUTED : COL_TEXT;
        MoonRender.stringCenter(MoonFonts.SMALL, MoonRender.trim(MoonFonts.SMALL, shown, searchW - 26.0F),
                textX, searchY + searchH / 2.0F, shownColor);
        if (searchFocused && (System.currentTimeMillis() / 500L) % 2L == 0L) {
            float caretX = Math.min(searchX + searchW - 8.0F, textX + MoonFonts.SMALL.getWidth(query) + 1.0F);
            MoonRender.rect(caretX, searchY + 4.0F, 1.0F, searchH - 8.0F, ACCENT);
        }
    }

    private void drawList(int mouseX, int mouseY) {
        if (rows.isEmpty()) {
            String empty = query.trim().isEmpty() ? "No modules here." : "No matches.";
            MoonRender.stringCenterX(MoonFonts.SMALL, empty, listX + listW / 2.0F, listTop + 40.0F, COL_TEXT_MUTED);
            return;
        }
        LockedResolution res = RenderingUtils.getLockedResolution();
        boolean inList = inside(mouseX, mouseY, listX, listTop, listW, listH);
        MoonRender.beginScissor(res, listX, listTop, listW, listH);
        for (Row row : rows) {
            float ry = listTop + row.y - scroll;
            if (ry + row.h < listTop || ry > listTop + listH) {
                continue;
            }
            if (row.property == null) {
                drawModuleRow(row, ry, mouseX, mouseY, inList);
            } else {
                drawSettingRow(row, ry, mouseX, mouseY, inList);
            }
        }
        MoonRender.endScissor();

        float max = maxScroll();
        if (max > 0.0F) {
            float thumbH = Math.max(12.0F, listH * (listH / contentHeight));
            float thumbY = listTop + (scroll / max) * (listH - thumbH);
            MoonRender.rect(listX + listW - 2.0F, thumbY, 2.0F, thumbH, 0x30FFFFFF);
        }
    }

    private void drawModuleRow(Row row, float ry, int mouseX, int mouseY, boolean inList) {
        Module module = row.module;
        boolean hover = inList && inside(mouseX, mouseY, listX, ry, listW, ROW_H - 1.0F);
        boolean enabled = module.isEnabled();
        if (hover) {
            MoonRender.rect(listX, ry, listW, ROW_H - 1.0F, COL_ROW_HOVER);
            hoveredModule = module;
        }
        if (enabled) {
            MoonRender.gradient(listX, ry, listW, ROW_H - 1.0F,
                    MoonRender.argb(ACCENT & 0xFFFFFF, 0.10F), MoonRender.argb(ACCENT & 0xFFFFFF, 0.0F));
            MoonRender.rect(listX, ry, 2.0F, ROW_H - 1.0F, ACCENT);
        }
        int nameColor = enabled ? COL_TEXT : (hover ? COL_TEXT_SOFT : COL_TEXT_DIM);
        MoonRender.stringCenter(MoonFonts.SMALL, MoonRender.trim(MoonFonts.SMALL, module.getLabel(), listW - 76.0F),
                listX + 12.0F, ry + ROW_H / 2.0F - 0.5F, nameColor);

        boolean hasProps = !module.getElements().isEmpty();
        if (hasProps) {
            float chevX = listX + listW - 38.0F;
            boolean open = expanded.contains(module.getName());
            int chevColor = open ? ACCENT : (hover ? COL_TEXT : COL_TEXT_MUTED);
            MoonRender.chevron(chevX, ry + ROW_H / 2.0F - 0.5F, 4.0F, open ? 180.0F : 90.0F, chevColor);
        }
        if (!module.noToggle) {
            float box = 10.0F;
            drawCheckbox(listX + listW - 12.0F - box, ry + (ROW_H - box) / 2.0F - 0.5F, box, enabled, hover);
        } else {
            MoonRender.rect(listX + listW - 18.0F, ry + ROW_H / 2.0F - 0.5F, 6.0F, 1.0F, COL_TEXT_MUTED);
        }
    }

    private void drawSettingRow(Row row, float ry, int mouseX, int mouseY, boolean inList) {
        Property<?> property = row.property;
        boolean hover = inList && inside(mouseX, mouseY, listX, ry, listW, row.h - 1.0F);
        if (hover) {
            MoonRender.rect(listX, ry, listW, row.h - 1.0F, 0x0CFFFFFF);
        }
        MoonRender.rect(listX + 5.0F, ry, 1.0F, row.h - 1.0F, 0x22FFFFFF);

        float labelX = listX + 16.0F;
        float right = listX + listW - 12.0F;

        if (row.kind == KIND_BOOL) {
            MoonRender.stringCenter(MoonFonts.TINY, MoonRender.trim(MoonFonts.TINY, property.getLabel(), listW - 64.0F),
                    labelX, ry + row.h / 2.0F, hover ? COL_TEXT : COL_TEXT_SOFT);
            float box = 8.0F;
            boolean on = Boolean.TRUE.equals(property.getValue());
            drawCheckbox(listX + listW - 17.0F - box / 2.0F, ry + (row.h - box) / 2.0F, box, on, hover);
        } else if (row.kind == KIND_SLIDER) {
            DoubleProperty slider = (DoubleProperty) property;
            double min = slider.getMin();
            double max = slider.getMax();
            Double valueObj = slider.getValue();
            double value = valueObj == null ? min : valueObj.doubleValue();
            float frac = max > min ? (float) ((value - min) / (max - min)) : 0.0F;
            frac = Math.max(0.0F, Math.min(1.0F, frac));
            boolean active = hover || dragging == slider;
            MoonRender.stringCenter(MoonFonts.TINY, MoonRender.trim(MoonFonts.TINY, property.getLabel(), listW - 88.0F),
                    labelX, ry + 9.0F, active ? COL_TEXT : COL_TEXT_SOFT);
            String text = formatNumber(value, slider.getRepresentation());
            float textW = MoonFonts.TINY.getWidth(text);
            MoonRender.stringCenter(MoonFonts.TINY, text, right - textW, ry + 9.0F, ACCENT);

            float trackX = listX + 16.0F;
            float trackW = Math.max(10.0F, listW - 28.0F);
            float trackY = ry + 21.0F;
            MoonRender.rect(trackX, trackY, trackW, 3.0F, COL_TRACK);
            float fillW = trackW * frac;
            if (fillW > 0.0F) {
                MoonRender.gradient(trackX, trackY, fillW, 3.0F, ACCENT_DEEP, ACCENT);
            }
            float knobX = trackX + fillW - 2.0F;
            knobX = Math.max(trackX - 2.0F, Math.min(trackX + trackW - 2.0F, knobX));
            MoonRender.rect(knobX, trackY - 3.0F, 4.0F, 9.0F, COL_TEXT);
        } else if (row.kind == KIND_MODE) {
            StringEnumProperty mode = (StringEnumProperty) property;
            String value = mode.getValue() == null ? "" : mode.getValue();
            MoonRender.stringCenter(MoonFonts.TINY, MoonRender.trim(MoonFonts.TINY, property.getLabel(), listW - 98.0F),
                    labelX, ry + row.h / 2.0F, hover ? COL_TEXT : COL_TEXT_SOFT);
            String text = MoonRender.trim(MoonFonts.TINY, value, listW * 0.45F);
            float textW = MoonFonts.TINY.getWidth(text);
            float rightChevX = right - 3.0F;
            float valueX = rightChevX - 8.0F - textW;
            float cy = ry + row.h / 2.0F;
            MoonRender.stringCenter(MoonFonts.TINY, text, valueX, cy, ACCENT);
            MoonRender.chevron(rightChevX, cy, 3.6F, 90.0F, hover ? COL_TEXT : COL_TEXT_MUTED);
            MoonRender.chevron(valueX - 6.0F, cy, 3.6F, 270.0F, hover ? COL_TEXT : COL_TEXT_MUTED);
        }
    }

    private static String formatNumber(double value, Representation representation) {
        if (representation == null) {
            representation = Representation.DOUBLE;
        }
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

    private static void drawCheckbox(float x, float y, float box, boolean on, boolean hover) {
        if (on) {
            MoonRender.gradient(x, y, box, box, ACCENT, ACCENT_DEEP);
            MoonRender.iconCheck(x + 1.0F, y + 1.0F, box - 2.0F, COL_INK);
        } else {
            MoonRender.rect(x, y, box, box, COL_BOX);
            MoonRender.outlineRect(x, y, box, box, 1.0F, hover ? 0xFF5C4E80 : COL_BOX_BORDER);
        }
    }

    private void drawFooter() {
        MoonRender.rect(px, footerY, size, 1.0F, COL_DIVIDER);
        String hint = "LMB toggle   RMB expand";
        if (hoveredModule != null) {
            String description = hoveredModule.getDescription();
            if (description != null && !description.isEmpty()) {
                hint = description;
            }
        }
        MoonRender.stringCenter(MoonFonts.TINY, MoonRender.trim(MoonFonts.TINY, hint, size - 90.0F),
                px + 14.0F, py + size - 12.0F, COL_TEXT_MUTED);
        String version = "v1.0.1";
        float vw = MoonFonts.TINY.getWidth(version);
        MoonRender.stringCenter(MoonFonts.TINY, version, px + size - 14.0F - vw, py + size - 12.0F, COL_TEXT_MUTED);
    }
}
