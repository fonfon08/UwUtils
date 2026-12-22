package xyz.uwutils.gui.moon;

import xyz.uwutils.module.Module;

import java.util.ArrayList;
import java.util.List;

/**
 * MUSH-style category column: flat dark slab, centred title, tight rows.
 * Inherits drag, collapse, and wheel scrolling from {@link MoonPanel}.
 */
public final class MoonCategoryPanel extends MoonPanel {

    public static final float HEADER_H = 14.0F;
    public static final float ROW_GAP = 1.2F;
    public static final float PAD_TOP = 2.0F;
    private static final float PAD_BOTTOM = 2.0F;
    public static final int COLUMN_BG = 0xC2100F1C;

    private final ModuleCategory category;
    private final List<MoonModuleRow> rows = new ArrayList<>();
    private final List<MoonModuleRow> visible = new ArrayList<>();
    private String filter = "";
    private boolean selected;

    public MoonCategoryPanel(ModuleCategory category, float x, float y) {
        super(x, y);
        this.category = category;

        for (Module module : MoonBridge.modulesFor(category)) {
            rows.add(new MoonModuleRow(module));
        }

        applyFilter();
    }

    @Override
    public String panelId() {
        return "category." + category.name();
    }

    @Override
    public int defaultSlot() {
        return category.ordinal();
    }

    @Override
    protected float headerHeight() {
        return HEADER_H;
    }

    @Override
    protected float cornerRadius() {
        return 0.0F;
    }

    @Override
    protected int panelBackground() {
        return COLUMN_BG;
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
        return PAD_TOP;
    }

    public boolean isSelected() {
        return selected;
    }

    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    public ModuleCategory getCategory() {
        return category;
    }

    /** Rebuilds rows when modules were added or removed while the screen was closed. */
    public void refresh() {
        List<Module> current = MoonBridge.modulesFor(category);
        if (current.size() == rows.size()) {
            boolean same = true;
            for (int i = 0; i < current.size(); i++) {
                if (rows.get(i).getModule() != current.get(i)) {
                    same = false;
                    break;
                }
            }
            if (same) {
                return;
            }
        }
        stopListening();
        stopEditing();
        rows.clear();
        for (Module module : current) {
            rows.add(new MoonModuleRow(module));
        }
        applyFilter();
    }

    public void setFilter(String filter) {
        this.filter = filter == null ? "" : filter;
        applyFilter();
    }

    private void applyFilter() {
        visible.clear();

        for (MoonModuleRow row : rows) {
            if (row.matches(filter)) {
                visible.add(row);
            }
        }
    }

    @Override
    protected String title() {
        return MoonSettingRow.displayName(category);
    }

    @Override
    protected void drawIcon(float x, float y, float size, int color) {
        // MUSH columns are text-only.
    }

    @Override
    protected String badge() {
        return null;
    }

    @Override
    protected float contentHeight() {
        if (visible.isEmpty()) {
            return 16.0F;
        }

        float total = PAD_TOP;

        for (MoonModuleRow row : visible) {
            total += row.getHeight() + ROW_GAP;
        }

        return total - ROW_GAP + PAD_BOTTOM;
    }

    @Override
    protected void layout(float contentTop) {
        float top = contentTop;

        for (MoonModuleRow row : visible) {
            row.setBounds(x, top, width);
            row.layoutSettings();
            top += row.getHeight() + ROW_GAP;
        }
    }

    @Override
    protected void updateContent() {
        for (MoonModuleRow row : rows) {
            row.update();
        }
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
    }

    @Override
    protected void drawContent(int mouseX, int mouseY) {
        if (visible.isEmpty()) {
            MoonRender.stringCenterX(MoonFonts.SMALL, "No matches", x + width / 2.0F,
                    y + HEADER_H + 9.0F, MoonRender.TEXT_FAINT);
            return;
        }

        int index = 0;
        for (MoonModuleRow row : visible) {
            row.draw(mouseX, mouseY, MoonScreen.accent(), index++);
        }
    }

    @Override
    protected boolean mouseDownContent(int mouseX, int mouseY, int button) {
        for (int i = visible.size() - 1; i >= 0; i--) {
            MoonModuleRow row = visible.get(i);
            float bottom = row.getY() + row.getHeight();

            if (mouseY >= row.getY() && mouseY <= bottom
                    && mouseX >= row.getX() && mouseX <= row.getX() + row.getWidth()) {
                return row.mouseDown(mouseX, mouseY, button);
            }
        }

        return false;
    }

    @Override
    protected void mouseUpContent(int mouseX, int mouseY, int button) {
        for (MoonModuleRow row : visible) {
            row.mouseUp(mouseX, mouseY, button);
        }
    }

    @Override
    protected boolean keyContent(char typedChar, int keyCode) {
        for (MoonModuleRow row : visible) {
            if (row.key(typedChar, keyCode)) {
                return true;
            }
        }

        return false;
    }

    @Override
    protected MoonTooltip tooltip(int mouseX, int mouseY) {
        for (MoonModuleRow row : visible) {
            MoonTooltip tip = row.tooltip(mouseX, mouseY);

            if (tip != null) {
                return tip;
            }
        }

        return null;
    }

    /** Opens this panel on the row, expanding it and scrolling it into view. */
    public void reveal(MoonModuleRow row) {
        if (!visible.contains(row)) {
            filter = "";
            applyFilter();
        }

        for (MoonModuleRow other : rows) {
            other.setExpanded(other == row);
        }

        float offset = PAD_TOP;

        for (MoonModuleRow candidate : visible) {
            if (candidate == row) {
                break;
            }

            offset += candidate.getHeight() + ROW_GAP;
        }

        scroll = Math.max(0.0F, Math.min(Math.max(0.0F, contentHeight() - viewport()), offset - 12.0F));
        scrollAnim = scroll;
        layout(contentTop());
    }

    public boolean isListening() {
        for (MoonModuleRow row : visible) {
            if (row.isListening()) {
                return true;
            }
        }

        return false;
    }

    public boolean isEditing() {
        for (MoonModuleRow row : visible) {
            if (row.isEditing()) {
                return true;
            }
        }

        return false;
    }

    public void stopListening() {
        for (MoonModuleRow row : rows) {
            row.stopListening();
        }
    }

    public void stopEditing() {
        for (MoonModuleRow row : rows) {
            row.stopEditing();
        }
    }

    public List<MoonModuleRow> getRows() {
        return rows;
    }
}
