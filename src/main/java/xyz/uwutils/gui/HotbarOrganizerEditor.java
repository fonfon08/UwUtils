package xyz.uwutils.gui;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatAllowedCharacters;
import net.minecraft.util.EnumChatFormatting;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import xyz.uwutils.gui.moon.MoonFonts;
import xyz.uwutils.gui.moon.MoonRender;
import xyz.uwutils.gui.moon.MoonScreen;
import xyz.uwutils.module.player.HotbarOrganizerModule;
import xyz.uwutils.module.player.HotbarOrganizerModule.HotbarCategory;
import xyz.uwutils.module.player.HotbarOrganizerModule.Rule;
import xyz.uwutils.util.RenderUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Interactive hotbar rule editor: nine slot cells on top, the selected slot's
 * rules on the left, category buttons and a searchable item grid on the right.
 */
public class HotbarOrganizerEditor extends HudEditor {
    private static final float SLOT_SIZE = 44.0f;
    private static final float SLOT_GAP = 5.0f;
    private static final float RULE_ROW_H = 22.0f;
    private static final float RESET_W = 76.0f;
    private static final float GRID_CELL = 26.0f;
    private static final int GRID_COLS = 8;
    private static final int GRID_ROWS = 5;
    private static final int PER_PAGE = GRID_COLS * GRID_ROWS;
    private static final int SEARCH_MAX = 20;

    private static final List<Item> ALL_ITEMS = new ArrayList<Item>();
    private static boolean itemsBuilt;

    private final List<Item> filtered = new ArrayList<Item>();
    private boolean searchDirty = true;

    private int selectedSlot;
    private int tab;
    private int page;
    private int rulesScroll;
    private boolean searchFocused;
    private String search = "";
    private String tooltip;

    private float px, py, pw, ph;
    private float hotbarX, hotbarY;
    private float contentY, contentBottom;
    private float leftX, leftW, rulesTop;
    private float rightX, rightW, paneTop, catCellW, gridX, gridY;
    private int rulesRows = 1;

    @Override
    public void initGui() {
        super.initGui();
        Keyboard.enableRepeatEvents(true);
        this.buildItems();
        this.layout();
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        super.onGuiClosed();
    }

    private void buildItems() {
        if (!itemsBuilt) {
            itemsBuilt = true;
            try {
                Iterator<Item> iterator = Item.itemRegistry.iterator();
                while (iterator.hasNext()) {
                    Item item = iterator.next();
                    if (item == null) {
                        continue;
                    }
                    String name = HotbarOrganizerModule.registryName(item);
                    if (name == null || name.isEmpty()) {
                        continue;
                    }
                    ALL_ITEMS.add(item);
                }
                Collections.sort(ALL_ITEMS, new Comparator<Item>() {
                    @Override
                    public int compare(Item a, Item b) {
                        return HotbarOrganizerModule.displayName(a).compareToIgnoreCase(HotbarOrganizerModule.displayName(b));
                    }
                });
            } catch (Throwable ignored) {
                // Modded registries can be noisy; keep whatever was collected.
            }
        }
        this.searchDirty = true;
    }

    private void layout() {
        this.pw = Math.min(560.0f, this.width - 24.0f);
        this.ph = Math.min(372.0f, this.height - 24.0f);
        this.px = (this.width - this.pw) / 2.0f;
        this.py = (this.height - this.ph) / 2.0f;
        this.hotbarX = this.px + (this.pw - (SLOT_SIZE * 9.0f + SLOT_GAP * 8.0f)) / 2.0f;
        this.hotbarY = this.py + 44.0f;
        this.contentY = this.hotbarY + SLOT_SIZE + 20.0f;
        float pad = 14.0f;
        this.leftX = this.px + pad;
        this.leftW = (this.pw - pad * 2.0f) * 0.40f;
        this.rightX = this.leftX + this.leftW + 12.0f;
        this.rightW = this.px + this.pw - pad - this.rightX;
        this.contentBottom = this.py + this.ph - 26.0f;
        this.rulesTop = this.contentY + 16.0f;
        this.rulesRows = Math.max(1, (int) ((this.contentBottom - 22.0f - this.rulesTop) / RULE_ROW_H));
        this.paneTop = this.contentY + 24.0f;
        this.catCellW = (this.rightW - 4.0f) / 2.0f;
        this.gridX = this.rightX + (this.rightW - GRID_COLS * GRID_CELL) / 2.0f;
        this.gridY = this.paneTop + 24.0f;
    }

    private List<Item> filteredItems() {
        if (!this.searchDirty) {
            return this.filtered;
        }
        this.searchDirty = false;
        this.filtered.clear();
        String query = this.search.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < ALL_ITEMS.size(); i++) {
            Item item = ALL_ITEMS.get(i);
            if (query.isEmpty()) {
                this.filtered.add(item);
                continue;
            }
            String name = HotbarOrganizerModule.displayName(item).toLowerCase(Locale.ROOT);
            String registry = HotbarOrganizerModule.registryName(item);
            if (registry != null) {
                registry = registry.toLowerCase(Locale.ROOT);
            }
            if (name.contains(query) || (registry != null && registry.contains(query))) {
                this.filtered.add(item);
            }
        }
        return this.filtered;
    }

    private void clampPage(List<Item> items) {
        int maxPage = items.isEmpty() ? 0 : (items.size() - 1) / PER_PAGE;
        if (this.page > maxPage) {
            this.page = maxPage;
        }
        if (this.page < 0) {
            this.page = 0;
        }
    }

    private void clampScroll(HotbarOrganizerModule module) {
        int count = module.rules(this.selectedSlot).size();
        int max = Math.max(0, count - this.rulesRows);
        if (this.rulesScroll > max) {
            this.rulesScroll = max;
        }
        if (this.rulesScroll < 0) {
            this.rulesScroll = 0;
        }
    }

    private static boolean inside(float mx, float my, float x, float y, float w, float h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static void drawItemScaled(ItemStack stack, float x, float y, float scale) {
        if (stack == null || stack.getItem() == null) {
            return;
        }
        net.minecraft.client.renderer.GlStateManager.pushMatrix();
        net.minecraft.client.renderer.GlStateManager.translate(x, y, 0.0f);
        net.minecraft.client.renderer.GlStateManager.scale(scale, scale, 1.0f);
        RenderUtils.drawItem(stack, 0.0f, 0.0f);
        net.minecraft.client.renderer.GlStateManager.popMatrix();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        super.drawScreen(mouseX, mouseY, partialTicks);
        this.layout();
        HotbarOrganizerModule module = HotbarOrganizerModule.instance;
        List<Item> items = this.filteredItems();
        this.clampPage(items);
        this.tooltip = null;
        if (module == null) {
            return;
        }
        this.clampScroll(module);
        int accent = MoonScreen.accent();
        int accentRgb = accent & 0xFFFFFF;

        MoonRender.rect(this.px, this.py, this.pw, this.ph, MoonRender.PANEL_BG);
        MoonRender.outlineRect(this.px, this.py, this.pw, this.ph, 1.0f, MoonRender.PANEL_OUTLINE);
        MoonRender.string(MoonFonts.SMALL, "HOTBAR ORGANIZER", this.px + 14.0f, this.py + 13.0f, accent);

        float resetX = this.px + this.pw - 14.0f - RESET_W;
        float resetY = this.py + 11.0f;
        boolean resetHover = inside(mouseX, mouseY, resetX, resetY, RESET_W, 18.0f);
        MoonRender.rect(resetX, resetY, RESET_W, 18.0f, resetHover ? MoonRender.WHITE_12 : MoonRender.WELL);
        MoonRender.outlineRect(resetX, resetY, RESET_W, 18.0f, 1.0f, resetHover ? accent : MoonRender.WELL_BORDER);
        MoonRender.stringCenterX(MoonFonts.TINY, "RESET ALL", resetX + RESET_W / 2.0f, resetY + 9.0f,
                resetHover ? MoonRender.HEADER_TEXT : MoonRender.TEXT_DIM);

        this.drawHotbar(mouseX, mouseY, module, accent, accentRgb);
        this.drawRules(mouseX, mouseY, module, accent, accentRgb);
        this.drawRight(mouseX, mouseY, module, accent, accentRgb, items);

        String hint = "Left click a slot to select, right click to clear. Item rules outrank category rules.";
        MoonRender.string(MoonFonts.TINY, MoonRender.trim(MoonFonts.TINY, hint, this.pw - 28.0f),
                this.px + 14.0f, this.py + this.ph - 16.0f, MoonRender.TEXT_FAINT);

        if (this.tooltip != null) {
            this.drawHoveringText(Arrays.asList(this.tooltip), mouseX, mouseY);
        }
    }

    private void drawHotbar(int mouseX, int mouseY, HotbarOrganizerModule module, int accent, int accentRgb) {
        for (int i = 0; i < HotbarOrganizerModule.SLOTS; i++) {
            float sx = this.hotbarX + i * (SLOT_SIZE + SLOT_GAP);
            float sy = this.hotbarY;
            boolean selected = i == this.selectedSlot;
            boolean hover = inside(mouseX, mouseY, sx, sy, SLOT_SIZE, SLOT_SIZE);
            List<Rule> rules = module.rules(i);
            MoonRender.rect(sx, sy, SLOT_SIZE, SLOT_SIZE,
                    selected ? MoonRender.argb(accentRgb, 0.16f) : (hover ? MoonRender.WHITE_06 : MoonRender.WELL));
            MoonRender.outlineRect(sx, sy, SLOT_SIZE, SLOT_SIZE, 1.0f, selected ? accent : MoonRender.WELL_BORDER);
            MoonRender.string(MoonFonts.TINY, String.valueOf(i + 1), sx + 3.0f, sy + 3.0f,
                    selected ? MoonRender.HEADER_TEXT : MoonRender.TEXT_MUTED);

            ItemStack stack = null;
            if (this.mc.thePlayer != null && this.mc.thePlayer.inventory != null && i < this.mc.thePlayer.inventory.mainInventory.length) {
                stack = this.mc.thePlayer.inventory.mainInventory[i];
            }
            if (stack != null && stack.getItem() != null) {
                drawItemScaled(stack, sx + 6.0f, sy + 6.0f, 2.0f);
                if (stack.stackSize > 1) {
                    String count = String.valueOf(stack.stackSize);
                    this.mc.fontRendererObj.drawStringWithShadow(count,
                            sx + SLOT_SIZE - 3.0f - this.mc.fontRendererObj.getStringWidth(count),
                            sy + SLOT_SIZE - 11.0f, 0xFFFFFFFF);
                }
            } else if (!rules.isEmpty()) {
                ItemStack preview = rules.get(0).icon();
                if (preview != null) {
                    drawItemScaled(preview, sx + 10.0f, sy + 10.0f, 1.5f);
                }
            }
            if (!rules.isEmpty()) {
                MoonRender.rect(sx + 1.0f, sy + SLOT_SIZE - 3.0f, SLOT_SIZE - 2.0f, 2.0f, MoonRender.argb(accentRgb, 0.85f));
                String badge = String.valueOf(rules.size());
                float bw = MoonFonts.TINY.getWidth(badge);
                float bx = sx + SLOT_SIZE - bw - 5.0f;
                MoonRender.rect(bx - 3.0f, sy + 2.0f, bw + 6.0f, 12.0f, 0xCC000000);
                MoonRender.string(MoonFonts.TINY, badge, bx, sy + 2.5f, accent);
            }
        }
    }

    private void drawRules(int mouseX, int mouseY, HotbarOrganizerModule module, int accent, int accentRgb) {
        List<Rule> rules = module.rules(this.selectedSlot);
        MoonRender.string(MoonFonts.TINY, "SLOT " + (this.selectedSlot + 1) + " RULES (" + rules.size() + ")",
                this.leftX, this.contentY, accent);
        if (rules.isEmpty()) {
            MoonRender.string(MoonFonts.TINY, "No rules for this slot yet.", this.leftX, this.rulesTop + 4.0f, MoonRender.TEXT_MUTED);
            MoonRender.string(MoonFonts.TINY, "Pick a category or item on the right.", this.leftX, this.rulesTop + 18.0f, MoonRender.TEXT_FAINT);
        } else {
            int end = Math.min(rules.size(), this.rulesScroll + this.rulesRows);
            for (int idx = this.rulesScroll; idx < end; idx++) {
                int row = idx - this.rulesScroll;
                float ry = this.rulesTop + row * RULE_ROW_H;
                float rowH = RULE_ROW_H - 2.0f;
                Rule rule = rules.get(idx);
                boolean hover = inside(mouseX, mouseY, this.leftX, ry, this.leftW, rowH);
                boolean removeHover = inside(mouseX, mouseY, this.leftX + this.leftW - 20.0f, ry, 20.0f, rowH);
                MoonRender.rect(this.leftX, ry, this.leftW, rowH, hover ? MoonRender.WHITE_06 : MoonRender.WELL);
                MoonRender.outlineRect(this.leftX, ry, this.leftW, rowH, 1.0f, MoonRender.WELL_BORDER);
                ItemStack icon = rule.icon();
                if (icon != null) {
                    drawItemScaled(icon, this.leftX + 2.0f, ry + 2.0f, 1.0f);
                }
                String label = rule.itemRule ? rule.label() : "[" + rule.label() + "]";
                MoonRender.stringCenter(MoonFonts.TINY,
                        MoonRender.trim(MoonFonts.TINY, label, this.leftW - 26.0f - 22.0f),
                        this.leftX + 22.0f, ry + rowH / 2.0f,
                        rule.itemRule ? MoonRender.TEXT : MoonRender.TEXT_DIM);
                MoonRender.stringCenterX(MoonFonts.TINY, "x", this.leftX + this.leftW - 10.0f, ry + rowH / 2.0f,
                        removeHover ? MoonRender.DANGER_TEXT : MoonRender.TEXT_MUTED);
            }
            if (rules.size() > this.rulesRows) {
                String pos = (this.rulesScroll + 1) + "-" + Math.min(rules.size(), this.rulesScroll + this.rulesRows) + "/" + rules.size();
                float pw2 = MoonFonts.TINY.getWidth(pos);
                MoonRender.rect(this.leftX + this.leftW - pw2 - 6.0f, this.contentY - 1.0f, pw2 + 6.0f, 12.0f, MoonRender.PANEL_BG);
                MoonRender.string(MoonFonts.TINY, pos, this.leftX + this.leftW - pw2 - 3.0f, this.contentY, MoonRender.TEXT_FAINT);
            }
        }
        float clearY = this.contentBottom - 18.0f;
        boolean empty = rules.isEmpty();
        boolean clearHover = inside(mouseX, mouseY, this.leftX, clearY, this.leftW, 18.0f);
        MoonRender.rect(this.leftX, clearY, this.leftW, 18.0f,
                clearHover && !empty ? MoonRender.WHITE_12 : MoonRender.WELL);
        MoonRender.outlineRect(this.leftX, clearY, this.leftW, 18.0f, 1.0f,
                clearHover && !empty ? accent : MoonRender.WELL_BORDER);
        MoonRender.stringCenterX(MoonFonts.TINY, "CLEAR SLOT", this.leftX + this.leftW / 2.0f, clearY + 9.0f,
                empty ? MoonRender.TEXT_FAINT : (clearHover ? MoonRender.HEADER_TEXT : MoonRender.TEXT_DIM));
    }

    private void drawRight(int mouseX, int mouseY, HotbarOrganizerModule module, int accent, int accentRgb, List<Item> items) {
        float tabW = (this.rightW - 6.0f) / 2.0f;
        this.drawTab(0, this.rightX, this.contentY, tabW, "CATEGORIES", mouseX, mouseY, accent, accentRgb);
        this.drawTab(1, this.rightX + tabW + 6.0f, this.contentY, tabW, "ITEMS", mouseX, mouseY, accent, accentRgb);
        if (this.tab == 0) {
            this.drawCategories(mouseX, mouseY, module, accent, accentRgb);
        } else {
            this.drawItems(mouseX, mouseY, module, accent, accentRgb, items);
        }
    }

    private void drawTab(int id, float x, float y, float w, String label, int mouseX, int mouseY, int accent, int accentRgb) {
        boolean active = this.tab == id;
        boolean hover = inside(mouseX, mouseY, x, y, w, 18.0f);
        MoonRender.rect(x, y, w, 18.0f,
                active ? MoonRender.argb(accentRgb, 0.18f) : (hover ? MoonRender.WHITE_06 : MoonRender.WELL));
        MoonRender.outlineRect(x, y, w, 18.0f, 1.0f, active ? accent : MoonRender.WELL_BORDER);
        MoonRender.stringCenterX(MoonFonts.TINY, label, x + w / 2.0f, y + 9.0f,
                active ? MoonRender.HEADER_TEXT : MoonRender.TEXT_DIM);
    }

    private void drawCategories(int mouseX, int mouseY, HotbarOrganizerModule module, int accent, int accentRgb) {
        HotbarCategory[] categories = HotbarCategory.values();
        for (int i = 0; i < categories.length; i++) {
            int col = i % 2;
            int row = i / 2;
            float cx = this.rightX + col * (this.catCellW + 4.0f);
            float cy = this.paneTop + row * 28.0f;
            if (cy + 24.0f > this.contentBottom) {
                break;
            }
            HotbarCategory category = categories[i];
            Rule rule = Rule.category(category);
            boolean present = module.hasRule(this.selectedSlot, rule);
            boolean hover = inside(mouseX, mouseY, cx, cy, this.catCellW, 24.0f);
            MoonRender.rect(cx, cy, this.catCellW, 24.0f,
                    present ? MoonRender.argb(accentRgb, 0.14f) : (hover ? MoonRender.WHITE_06 : MoonRender.WELL));
            MoonRender.outlineRect(cx, cy, this.catCellW, 24.0f, 1.0f,
                    present ? accent : (hover ? MoonRender.WHITE_12 : MoonRender.WELL_BORDER));
            drawItemScaled(category.icon, cx + 4.0f, cy + 4.0f, 1.0f);
            MoonRender.stringCenter(MoonFonts.TINY,
                    MoonRender.trim(MoonFonts.TINY, category.label, this.catCellW - 26.0f),
                    cx + 23.0f, cy + 12.0f, present ? MoonRender.HEADER_TEXT : MoonRender.TEXT);
        }
    }

    private void drawItems(int mouseX, int mouseY, HotbarOrganizerModule module, int accent, int accentRgb, List<Item> items) {
        float fieldH = 18.0f;
        boolean fieldHover = inside(mouseX, mouseY, this.rightX, this.paneTop, this.rightW, fieldH);
        MoonRender.rect(this.rightX, this.paneTop, this.rightW, fieldH, MoonRender.SEARCH_BG);
        MoonRender.outlineRect(this.rightX, this.paneTop, this.rightW, fieldH, 1.0f,
                this.searchFocused ? accent : (fieldHover ? MoonRender.WHITE_12 : MoonRender.WELL_BORDER));
        String shown = this.search;
        if (shown.isEmpty() && !this.searchFocused) {
            shown = "Search items...";
        }
        if (this.searchFocused && (System.currentTimeMillis() / 500L) % 2L == 0L) {
            shown = shown + "_";
        }
        MoonRender.stringCenter(MoonFonts.TINY, shown, this.rightX + 6.0f, this.paneTop + 9.0f,
                this.search.isEmpty() && !this.searchFocused ? MoonRender.TEXT_FAINT : MoonRender.TEXT);

        int maxPage = items.isEmpty() ? 0 : (items.size() - 1) / PER_PAGE;
        int start = this.page * PER_PAGE;
        int end = Math.min(items.size(), start + PER_PAGE);
        for (int idx = start; idx < end; idx++) {
            int cellIndex = idx - start;
            int col = cellIndex % GRID_COLS;
            int row = cellIndex / GRID_COLS;
            float ix = this.gridX + col * GRID_CELL;
            float iy = this.gridY + row * GRID_CELL;
            float cellW = GRID_CELL - 2.0f;
            Item item = items.get(idx);
            Rule rule = Rule.item(item);
            boolean present = rule != null && module.hasRule(this.selectedSlot, rule);
            boolean hover = inside(mouseX, mouseY, ix, iy, cellW, cellW);
            MoonRender.rect(ix, iy, cellW, cellW,
                    present ? MoonRender.argb(accentRgb, 0.14f) : (hover ? MoonRender.WHITE_12 : MoonRender.WELL));
            MoonRender.outlineRect(ix, iy, cellW, cellW, 1.0f,
                    present ? accent : (hover ? accent : MoonRender.WELL_BORDER));
            drawItemScaled(new ItemStack(item), ix + 4.0f, iy + 4.0f, 1.0f);
            if (hover) {
                this.tooltip = HotbarOrganizerModule.displayName(item);
            }
        }
        if (items.isEmpty()) {
            MoonRender.stringCenterX(MoonFonts.TINY, "No items match your search.",
                    this.rightX + this.rightW / 2.0f, this.gridY + 30.0f, MoonRender.TEXT_MUTED);
        }

        float pageY = this.gridY + GRID_ROWS * GRID_CELL + 2.0f;
        float arrowW = 20.0f;
        float pagerW = 150.0f;
        float prevX = this.rightX + (this.rightW - pagerW) / 2.0f;
        float nextX = prevX + pagerW - arrowW;
        boolean prevHover = inside(mouseX, mouseY, prevX, pageY, arrowW, 16.0f);
        boolean nextHover = inside(mouseX, mouseY, nextX, pageY, arrowW, 16.0f);
        MoonRender.rect(prevX, pageY, arrowW, 16.0f,
                this.page > 0 ? (prevHover ? MoonRender.WHITE_12 : MoonRender.WELL) : MoonRender.WELL);
        MoonRender.outlineRect(prevX, pageY, arrowW, 16.0f, 1.0f, this.page > 0 && prevHover ? accent : MoonRender.WELL_BORDER);
        MoonRender.stringCenterX(MoonFonts.TINY, "<", prevX + arrowW / 2.0f, pageY + 8.0f,
                this.page > 0 ? (prevHover ? MoonRender.HEADER_TEXT : MoonRender.TEXT) : MoonRender.TEXT_FAINT);
        MoonRender.rect(nextX, pageY, arrowW, 16.0f,
                this.page < maxPage ? (nextHover ? MoonRender.WHITE_12 : MoonRender.WELL) : MoonRender.WELL);
        MoonRender.outlineRect(nextX, pageY, arrowW, 16.0f, 1.0f, this.page < maxPage && nextHover ? accent : MoonRender.WELL_BORDER);
        MoonRender.stringCenterX(MoonFonts.TINY, ">", nextX + arrowW / 2.0f, pageY + 8.0f,
                this.page < maxPage ? (nextHover ? MoonRender.HEADER_TEXT : MoonRender.TEXT) : MoonRender.TEXT_FAINT);
        String pageLabel = "PAGE " + (this.page + 1) + "/" + (maxPage + 1) + "  " + items.size() + " ITEMS";
        MoonRender.stringCenterX(MoonFonts.TINY, MoonRender.trim(MoonFonts.TINY, pageLabel, pagerW - arrowW * 2.0f - 8.0f),
                prevX + pagerW / 2.0f, pageY + 8.0f, MoonRender.TEXT_DIM);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        this.layout();
        HotbarOrganizerModule module = HotbarOrganizerModule.instance;
        if (module == null) {
            return;
        }
        float resetX = this.px + this.pw - 14.0f - RESET_W;
        float resetY = this.py + 11.0f;
        if (mouseButton == 0 && inside(mouseX, mouseY, resetX, resetY, RESET_W, 18.0f)) {
            module.clearAll();
            this.rulesScroll = 0;
            return;
        }
        for (int i = 0; i < HotbarOrganizerModule.SLOTS; i++) {
            float sx = this.hotbarX + i * (SLOT_SIZE + SLOT_GAP);
            if (inside(mouseX, mouseY, sx, this.hotbarY, SLOT_SIZE, SLOT_SIZE)) {
                if (mouseButton == 1) {
                    module.clearSlot(i);
                    this.clampScroll(module);
                } else if (mouseButton == 0) {
                    this.selectedSlot = i;
                    this.rulesScroll = 0;
                }
                return;
            }
        }
        List<Rule> rules = module.rules(this.selectedSlot);
        if (mouseButton == 0) {
            float clearY = this.contentBottom - 18.0f;
            if (inside(mouseX, mouseY, this.leftX, clearY, this.leftW, 18.0f)) {
                module.clearSlot(this.selectedSlot);
                this.rulesScroll = 0;
                return;
            }
            if (inside(mouseX, mouseY, this.leftX, this.rulesTop, this.leftW, this.rulesRows * RULE_ROW_H)) {
                int row = (int) ((mouseY - this.rulesTop) / RULE_ROW_H);
                int index = this.rulesScroll + row;
                if (row >= 0 && row < this.rulesRows && index >= 0 && index < rules.size()
                        && mouseX >= this.leftX + this.leftW - 20.0f) {
                    module.removeRule(this.selectedSlot, index);
                    this.clampScroll(module);
                }
                return;
            }
        }
        float tabW = (this.rightW - 6.0f) / 2.0f;
        if (mouseButton == 0 && mouseY >= this.contentY && mouseY < this.contentY + 18.0f) {
            if (mouseX >= this.rightX && mouseX < this.rightX + tabW) {
                this.tab = 0;
                this.searchFocused = false;
                return;
            }
            if (mouseX >= this.rightX + tabW + 6.0f && mouseX < this.rightX + this.rightW) {
                this.tab = 1;
                return;
            }
        }
        if (mouseButton == 0 && mouseX >= this.rightX && mouseX <= this.rightX + this.rightW
                && mouseY >= this.paneTop && mouseY <= this.contentBottom) {
            if (this.tab == 0) {
                HotbarCategory[] categories = HotbarCategory.values();
                for (int i = 0; i < categories.length; i++) {
                    int col = i % 2;
                    int row = i / 2;
                    float cx = this.rightX + col * (this.catCellW + 4.0f);
                    float cy = this.paneTop + row * 28.0f;
                    if (cy + 24.0f > this.contentBottom) {
                        break;
                    }
                    if (inside(mouseX, mouseY, cx, cy, this.catCellW, 24.0f)) {
                        module.addRule(this.selectedSlot, Rule.category(categories[i]));
                        return;
                    }
                }
                return;
            }
            float fieldH = 18.0f;
            if (inside(mouseX, mouseY, this.rightX, this.paneTop, this.rightW, fieldH)) {
                this.searchFocused = true;
                return;
            }
            this.searchFocused = false;
            List<Item> items = this.filteredItems();
            int maxPage = items.isEmpty() ? 0 : (items.size() - 1) / PER_PAGE;
            float pageY = this.gridY + GRID_ROWS * GRID_CELL + 2.0f;
            float arrowW = 20.0f;
            float pagerW = 150.0f;
            float prevX = this.rightX + (this.rightW - pagerW) / 2.0f;
            float nextX = prevX + pagerW - arrowW;
            if (mouseY >= pageY && mouseY < pageY + 16.0f) {
                if (inside(mouseX, mouseY, prevX, pageY, arrowW, 16.0f)) {
                    if (this.page > 0) {
                        this.page--;
                    }
                    return;
                }
                if (inside(mouseX, mouseY, nextX, pageY, arrowW, 16.0f)) {
                    if (this.page < maxPage) {
                        this.page++;
                    }
                    return;
                }
            }
            int start = this.page * PER_PAGE;
            int end = Math.min(items.size(), start + PER_PAGE);
            for (int idx = start; idx < end; idx++) {
                int cellIndex = idx - start;
                int col = cellIndex % GRID_COLS;
                int row = cellIndex / GRID_COLS;
                float ix = this.gridX + col * GRID_CELL;
                float iy = this.gridY + row * GRID_CELL;
                float cellW = GRID_CELL - 2.0f;
                if (inside(mouseX, mouseY, ix, iy, cellW, cellW)) {
                    module.addRule(this.selectedSlot, Rule.item(items.get(idx)));
                    return;
                }
            }
            return;
        }
        if (mouseButton == 0) {
            this.searchFocused = false;
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        if (this.searchFocused && this.tab == 1) {
            if (keyCode == Keyboard.KEY_ESCAPE) {
                this.searchFocused = false;
                return;
            }
            if (keyCode == Keyboard.KEY_BACK) {
                if (!this.search.isEmpty()) {
                    this.search = this.search.substring(0, this.search.length() - 1);
                    this.searchDirty = true;
                    this.page = 0;
                }
                return;
            }
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_TAB) {
                this.searchFocused = false;
                return;
            }
            if (ChatAllowedCharacters.isAllowedCharacter(typedChar) && this.search.length() < SEARCH_MAX) {
                this.search = this.search + typedChar;
                this.searchDirty = true;
                this.page = 0;
            }
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int dwheel = Mouse.getEventDWheel();
        if (dwheel == 0) {
            return;
        }
        int mouseX = Mouse.getEventX() * this.width / this.mc.displayWidth;
        int mouseY = this.height - Mouse.getEventY() * this.height / this.mc.displayHeight - 1;
        int dir = dwheel > 0 ? -1 : 1;
        HotbarOrganizerModule module = HotbarOrganizerModule.instance;
        if (module == null) {
            return;
        }
        if (this.tab == 1 && inside(mouseX, mouseY, this.gridX, this.gridY, GRID_COLS * GRID_CELL, GRID_ROWS * GRID_CELL)) {
            List<Item> items = this.filteredItems();
            int maxPage = items.isEmpty() ? 0 : (items.size() - 1) / PER_PAGE;
            this.page = Math.max(0, Math.min(maxPage, this.page + dir));
        } else if (inside(mouseX, mouseY, this.leftX, this.rulesTop, this.leftW, this.rulesRows * RULE_ROW_H)) {
            this.rulesScroll += dir;
            this.clampScroll(module);
        }
    }
}
