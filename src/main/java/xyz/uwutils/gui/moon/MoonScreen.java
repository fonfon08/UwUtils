package xyz.uwutils.gui.moon;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ChatAllowedCharacters;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;
import xyz.uwutils.backend.AuthManager;
import xyz.uwutils.client.MoonGlobals;
import xyz.uwutils.property.Property;
import xyz.uwutils.property.impl.DoubleProperty;
import xyz.uwutils.property.impl.EnumProperty;
import xyz.uwutils.property.impl.Representation;
import xyz.uwutils.util.render.Colors;
import xyz.uwutils.util.render.LockedResolution;
import xyz.uwutils.util.render.RenderingUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MUSH-layout ClickGUI in the uwutils skin: left category rail, MUSH top bar
 * with wordmark and gradient line, five fixed category columns, gear view for
 * appearance/configs. Accent stays uwutils purple via {@link #colorProperty}.
 */
public final class MoonScreen extends GuiScreen {

    public static final Property<Integer> colorProperty = new Property<>("GUI Color", Colors.PURPLE);
    public static final EnumProperty<MoonSounds.SoundTheme> soundThemeProperty =
            new EnumProperty<>("Menu Sounds", MoonSounds.SoundTheme.SWITCH);
    public static final DoubleProperty soundVolumeProperty =
            new DoubleProperty("Sound Volume", 70.0,
                    () -> soundThemeProperty.getValue() != MoonSounds.SoundTheme.OFF,
                    0.0, 100.0, 5.0, Representation.PERCENTAGE);

    private static final float RAIL_ENTRY = 11.0F;
    private static final float GEAR_SIZE = 24.0F;
    private static final float GEAR_Y = 5.0F;
    private static final float GEAR_MARGIN = 6.0F;
    private static final float SEARCH_W = 132.0F;
    private static final float SEARCH_H = 14.0F;
    private static final float SETTINGS_Y = 46.0F;
    private static final long TOOLTIP_DELAY_MS = 450L;

    private static MoonScreen instance;

    private final List<MoonCategoryPanel> categoryPanels = new ArrayList<>();
    private final List<MoonPanel> settingsPanels = new ArrayList<>();
    private final Map<ModuleCategory, MoonAnim> railHover = new EnumMap<>(ModuleCategory.class);
    private final MoonTimed screenAnim = new MoonTimed(0.0F, 220L, MoonTimed.Ease.OUT_CUBIC);
    private final MoonAnim gearHover = new MoonAnim(0.0F, 0.35F);

    private ModuleCategory selectedCategory = ModuleCategory.COMBAT;
    private boolean open;
    private boolean closing;
    private boolean settingsView;
    private boolean searchFocused;
    private String query = "";
    private float lastLayoutWidth = -1.0F;
    private float lastLayoutHeight = -1.0F;
    private MoonTooltip tooltip;
    private int tooltipX;
    private int tooltipY;
    private long gearHoverStart;

    private static final String[] TUTORIAL_TITLES = {
            "Categories",
            "Modules",
            "Search & settings",
            "Server configs"
    };
    private static final String[] TUTORIAL_BODIES = {
            "Switch combat, movement, visual and exploit panels from the rail on the left.",
            "Click a module to toggle it. Open its arrow to adjust settings and binds.",
            "Press Ctrl+F to search every module. The gear opens themes and layout.",
            "Save, load and share configs on the server. Nothing is written to your PC."
    };
    private boolean introActive;
    private long introStart;
    private boolean tutorialActive;
    private int tutorialStep;
    private long tutorialStepStart;
    private final MoonTimed tutorialAppear = new MoonTimed(0.0F, 200L, MoonTimed.Ease.OUT_CUBIC);
    private float tutorialButtonX;
    private float tutorialButtonY;
    private float tutorialButtonW;
    private float tutorialButtonH;
    private float tutorialSkipX;
    private float tutorialSkipY;

    public MoonScreen() {
        for (ModuleCategory category : ModuleCategory.values()) {
            railHover.put(category, new MoonAnim(0.0F, 0.35F));
            categoryPanels.add(new MoonCategoryPanel(category, 0.0F, 0.0F));
        }

        settingsPanels.add(new MoonAppearancePanel(0.0F, SETTINGS_Y));
        settingsPanels.add(new MoonConfigPanel(0.0F, SETTINGS_Y));
        settingsPanels.add(new MoonCommunityPanel(0.0F, SETTINGS_Y));
        syncSelection();
        applyPanelLayouts(MoonGlobals.panels());
    }

    private List<MoonPanel> allPanels() {
        List<MoonPanel> panels = new ArrayList<>(categoryPanels.size() + settingsPanels.size());
        panels.addAll(categoryPanels);
        panels.addAll(settingsPanels);
        return panels;
    }

    /** Applies stored positions/collapse flags, then lays out everything still at default. */
    public void applyPanelLayouts(Map<String, MoonGlobals.PanelState> states) {
        for (MoonPanel panel : allPanels()) {
            MoonGlobals.PanelState state = states.get(panel.panelId());
            if (state != null) {
                panel.restoreSaved(state.x, state.y, state.collapsed, state.moved);
            } else {
                panel.restoreSaved(panel.getX(), panel.getY(), false, false);
            }
        }

        layoutColumns(false);
        layoutSettingsPanels(false);
    }

    public void collectPanelLayouts(Map<String, MoonGlobals.PanelState> out) {
        for (MoonPanel panel : allPanels()) {
            MoonGlobals.PanelState state = new MoonGlobals.PanelState();
            state.x = panel.getX();
            state.y = panel.getY();
            state.collapsed = panel.isCollapsed();
            state.moved = panel.hasMoved();
            out.put(panel.panelId(), state);
        }
    }

    private void syncSelection() {
        for (MoonCategoryPanel panel : categoryPanels) {
            panel.setSelected(panel.getCategory() == selectedCategory);
        }
    }

    private void selectCategory(ModuleCategory category) {
        if (category == null) {
            return;
        }

        selectedCategory = category;
        syncSelection();
    }

    /* ------------------------------------------------------------------ layout */

    private float railX() {
        return Math.max(3.0F, width() * 0.006F);
    }

    private float railY() {
        return Math.max(8.0F, height() * 0.028F);
    }

    private float railWidth() {
        return Math.max(38.0F, width() * 0.062F);
    }

    private float railHeight() {
        return ModuleCategory.values().length * RAIL_ENTRY + 1.0F;
    }

    private float gearX() {
        return width() - GEAR_SIZE - GEAR_MARGIN;
    }

    private float gearY() {
        return GEAR_Y;
    }

    private float searchX() {
        return gearX() - 6.0F - SEARCH_W;
    }

    private float searchY() {
        return GEAR_Y + (GEAR_SIZE - SEARCH_H) / 2.0F;
    }

    private boolean searchActive() {
        return searchFocused || !query.isEmpty();
    }

    private void layoutColumns(boolean reset) {
        float start = width() * 0.26F;
        float end = width() * 0.72F;
        float gap = Math.max(1.5F, width() * 0.003F);
        int columns = Math.max(1, ModuleCategory.values().length);
        float panelWidth = Math.max(42.0F, (end - start - gap * (columns - 1)) / columns);
        float panelY = height() * 0.106F;

        for (MoonCategoryPanel panel : categoryPanels) {
            int column = Math.max(0, Math.min(columns - 1, panel.defaultSlot()));
            panel.setWidth(panelWidth);
            float px = start + column * (panelWidth + gap);

            if (reset) {
                panel.resetPosition(px, panelY, false);
            } else if (!panel.hasMoved()) {
                panel.setPosition(px, panelY);
            }
        }

        lastLayoutWidth = width();
        lastLayoutHeight = height();
    }

    private void layoutSettingsPanels(boolean reset) {
        float gap = 8.0F;
        int slots = Math.max(1, settingsPanels.size());
        float totalW = MoonPanel.WIDTH * slots + gap * (slots - 1);
        float startX = Math.max(5.0F, (width() - totalW) / 2.0F);
        float panelY = height() * 0.106F;

        for (MoonPanel panel : settingsPanels) {
            int slot = Math.max(0, Math.min(slots - 1, panel.defaultSlot()));
            panel.setWidth(MoonPanel.WIDTH);
            float px = startX + slot * (MoonPanel.WIDTH + gap);
            if (reset) {
                panel.resetPosition(px, panelY, false);
            } else if (!panel.hasMoved()) {
                panel.setPosition(px, panelY);
            }
        }
    }

    private boolean layoutChanged() {
        return width() != lastLayoutWidth || height() != lastLayoutHeight;
    }

    /* ------------------------------------------------------------------ statics */

    public static void init() {
        if (instance != null) {
            return;
        }

        instance = new MoonScreen();
    }

    public static MoonScreen getInstance() {
        return instance;
    }

    public static void openScreen() {
        xyz.uwutils.gui.uw.UwUtilsScreen.openScreen();
    }

    public static int getColor() {
        Integer value = colorProperty.getValue();
        return 0xFF000000 | (value == null ? 0xFFFFFF : value & 0xFFFFFF);
    }

    public static int accent() {
        return getColor();
    }

    public static int getColor(int color) {
        int alpha = (int) (screenAlpha() * 255.0F);
        return (alpha << 24) | (color & 0xFFFFFF);
    }

    public static float width() {
        return RenderingUtils.getLockedResolution().getWidth();
    }

    public static float height() {
        return RenderingUtils.getLockedResolution().getHeight();
    }

    private static float screenAlpha() {
        return instance == null ? 1.0F : instance.screenAnim.get();
    }

    public static void resetLayout() {
        if (instance == null) {
            return;
        }

        instance.layoutColumns(true);
        instance.layoutSettingsPanels(true);
        MoonGlobals.save();
    }

    /* ------------------------------------------------------------------- open */

    private void open() {
        if (open && !closing) {
            return;
        }

        for (MoonCategoryPanel panel : categoryPanels) {
            panel.refresh();
        }

        if (layoutChanged()) {
            layoutColumns(false);
            layoutSettingsPanels(false);
        }

        applyPanelLayouts(MoonGlobals.panels());

        Minecraft.getMinecraft().displayGuiScreen(this);
        Keyboard.enableRepeatEvents(true);
        MoonSounds.play(MoonSounds.Kind.OPEN);
        screenAnim.snap(0.0F);
        screenAnim.to(1.0F);
        open = true;
        closing = false;
        searchFocused = false;
        settingsView = false;
        query = "";
        introActive = false;
        tutorialActive = false;
        tutorialStep = 0;
        if (!AuthManager.tutorialSeen()) {
            introActive = true;
            introStart = System.currentTimeMillis();
        }
        applyQuery();

        int index = 0;

        for (MoonCategoryPanel panel : categoryPanels) {
            panel.open(index++);
        }

        for (MoonPanel panel : settingsPanels) {
            panel.open(index++);
        }
    }

    private void beginClose() {
        if (!open) {
            return;
        }

        closing = true;
        searchFocused = false;
        Keyboard.enableRepeatEvents(false);
        MoonSounds.play(MoonSounds.Kind.CLOSE);
        screenAnim.to(0.0F);

        for (MoonCategoryPanel panel : categoryPanels) {
            panel.close();
        }

        for (MoonPanel panel : settingsPanels) {
            panel.close();
        }
    }

    @Override
    public void onGuiClosed() {
        open = false;
        closing = false;
        searchFocused = false;
        introActive = false;
        tutorialActive = false;
        Keyboard.enableRepeatEvents(false);
        stopEditing();
        stopListening();
        for (MoonCategoryPanel panel : categoryPanels) {
            panel.stopDragging();
        }
        for (MoonPanel panel : settingsPanels) {
            panel.stopDragging();
        }
        xyz.uwutils.module.GuiModule.restoreScale();
        xyz.uwutils.client.MoonGlobals.save();
        xyz.uwutils.backend.RemoteState.flushAsync();
        super.onGuiClosed();
    }

    private boolean finishedClosing() {
        return closing && screenAnim.get() <= 0.01F;
    }

    private boolean onboardingActive() {
        return introActive || tutorialActive;
    }

    private boolean inputReady() {
        return !closing && !onboardingActive() && screenAnim.get() > 0.35F;
    }

    private List<MoonPanel> activePanels() {
        List<MoonPanel> panels = new ArrayList<>();

        if (settingsView) {
            panels.addAll(settingsPanels);
        } else {
            panels.addAll(categoryPanels);
        }

        return panels;
    }

    private void bringToFront(MoonPanel panel) {
        if (panel instanceof MoonCategoryPanel) {
            MoonCategoryPanel categoryPanel = (MoonCategoryPanel) panel;
            selectCategory(categoryPanel.getCategory());
            if (categoryPanels.remove(categoryPanel)) {
                categoryPanels.add(categoryPanel);
            }
            return;
        }

        if (settingsPanels.remove(panel)) {
            settingsPanels.add(panel);
        }
    }

    /* -------------------------------------------------------------------- draw */

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (finishedClosing()) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.thePlayer == null || mc.theWorld == null) {
                mc.displayGuiScreen(new xyz.uwutils.gui.UwUtilsMainMenu());
            } else {
                mc.displayGuiScreen(null);
                mc.setIngameFocus();
            }
            open = false;
            return;
        }

        if (layoutChanged()) {
            layoutColumns(false);
            layoutSettingsPanels(false);
        }

        screenAnim.update();

        if (!open) {
            return;
        }

        float alpha = screenAnim.get();
        MoonRender.setAlpha(1.0F);
        MoonRender.rect(0.0F, 0.0F, width(), height(), MoonRender.argb(0x07060C, 0.10F * alpha));

        tooltip = null;

        List<MoonPanel> panels = activePanels();
        for (MoonPanel panel : panels) {
            panel.update();
        }

        MoonRender.setAlpha(alpha);

        if (settingsView) {
            for (MoonPanel panel : panels) {
                panel.draw(RenderingUtils.getLockedResolution(), mouseX, mouseY);
            }
            drawTopBar();
        } else {
            drawRail(mouseX, mouseY);
            drawColumns(mouseX, mouseY);
            drawTopBar();
        }

        drawSearchOverlay(mouseX, mouseY);
        drawGearButton(mouseX, mouseY);

        for (int i = panels.size() - 1; i >= 0; i--) {
            MoonPanel panel = panels.get(i);
            if (tooltip == null && panel.hovered(mouseX, mouseY)) {
                MoonTooltip found = panel.hoverTooltip(mouseX, mouseY);
                if (found != null) {
                    tooltip = found;
                    tooltipX = mouseX;
                    tooltipY = mouseY;
                }
            }
        }

        if (tooltip != null) {
            drawTooltip(tooltip, tooltipX + 12, tooltipY + 10);
        }

        if (onboardingActive()) {
            drawOnboarding(mouseX, mouseY);
        }

        MoonRender.setAlpha(1.0F);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);

        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    private void drawRail(int mouseX, int mouseY) {
        float x = railX();
        float y = railY();
        float width = railWidth();
        int accent = accent();
        ModuleCategory[] categories = ModuleCategory.values();

        for (int i = 0; i < categories.length; i++) {
            ModuleCategory category = categories[i];
            float ey = y + i * RAIL_ENTRY;
            float eh = RAIL_ENTRY - 0.6F;
            boolean over = inside(mouseX, mouseY, x, ey, width, eh);
            boolean selected = category == selectedCategory;
            MoonAnim anim = railHover.get(category);

            if (anim != null) {
                anim.to(over ? 1.0F : 0.0F);
                anim.update();
            }

            float hoverValue = anim == null ? 0.0F : anim.get();

            if (selected) {
                MoonRender.gradient(x, ey, width, eh,
                        MoonRender.argb(accent, 0.92F), MoonRender.argb(accent, 0.52F));
            } else {
                MoonRender.rect(x, ey, width, eh, MoonRender.argb(0x0A0814, 0.72F));
                if (hoverValue > 0.01F) {
                    MoonRender.rect(x, ey, width, eh, MoonRender.argb(accent, 0.24F * hoverValue));
                }
            }

            int color = selected
                    ? 0xFFFFFFFF
                    : MoonRender.mix(MoonRender.mix(accent, 0xFFFFFFFF, 0.18F), 0xFFFFFFFF, hoverValue);
            MoonRender.stringCenter(MoonFonts.BODY, MoonSettingRow.displayName(category),
                    x + 6.0F, ey + eh / 2.0F, color);
        }
    }

    private void drawColumns(int mouseX, int mouseY) {
        LockedResolution resolution = RenderingUtils.getLockedResolution();

        for (MoonCategoryPanel panel : categoryPanels) {
            panel.draw(resolution, mouseX, mouseY);
        }
    }

    private void drawTopBar() {
        int accent = accent();
        int deep = 0xFF000000 | (Colors.DEEP_PURPLE & 0xFFFFFF);
        float cx = width() / 2.0F;
        drawWordmark("UwUtils", cx, height() * 0.036F, accent);

        float barWidth = width() * 0.281F;
        float barHeight = Math.max(2.6F, height() * 0.0083F);
        float barY = height() * 0.057F;
        float barX = cx - barWidth / 2.0F;
        MoonRender.gradient(barX, barY, barWidth / 2.0F, barHeight, deep, accent);
        MoonRender.gradient(barX + barWidth / 2.0F, barY, barWidth / 2.0F, barHeight, accent, deep);
    }

    private void drawWordmark(String text, float centerX, float centerY, int color) {
        float spacing = 1.5F;
        float total = 0.0F;

        for (int i = 0; i < text.length(); i++) {
            total += MoonFonts.TITLE.getWidth(String.valueOf(text.charAt(i))) + spacing;
        }

        total -= spacing;
        float cursor = centerX - total / 2.0F;

        for (int i = 0; i < text.length(); i++) {
            String ch = String.valueOf(text.charAt(i));
            MoonRender.stringBold(MoonFonts.TITLE, ch, cursor, centerY, color);
            cursor += MoonFonts.TITLE.getWidth(ch) + spacing;
        }
    }

    private void drawSearchOverlay(int mouseX, int mouseY) {
        if (!searchActive()) {
            return;
        }

        float x = searchX();
        float y = searchY();
        int accent = accent();
        MoonRender.rect(x, y, SEARCH_W, SEARCH_H, MoonRender.argb(0x0E0C18, 0.86F));
        if (searchFocused) {
            MoonRender.rect(x, y + SEARCH_H - 1.0F, SEARCH_W, 1.0F, accent);
        }

        String caret = searchFocused && (System.currentTimeMillis() / 500L) % 2L == 0L ? "|" : "";
        String shown = query.isEmpty() ? (searchFocused ? caret : "") : query + caret;
        int color = query.isEmpty() ? MoonRender.TEXT_MUTED : 0xFFFFFFFF;
        MoonRender.stringCenter(MoonFonts.SMALL, MoonRender.trim(MoonFonts.SMALL, shown, SEARCH_W - 8.0F),
                x + 4.0F, y + SEARCH_H / 2.0F, color);

        if (query.isEmpty()) {
            MoonRender.stringCenter(MoonFonts.SMALL, "Search", x + 4.0F, y + SEARCH_H / 2.0F, MoonRender.TEXT_MUTED);
        }
    }

    private void drawGearButton(int mouseX, int mouseY) {
        float x = gearX();
        float y = gearY();
        boolean hovered = inside(mouseX, mouseY, x, y, GEAR_SIZE, GEAR_SIZE);
        gearHover.to(hovered ? 1.0F : 0.0F);
        gearHover.update();

        int accent = accent();
        int base = settingsView ? accent : MoonRender.mix(0x66FFFFFF, 0xFFFFFFFF, gearHover.get());
        // Square slab so the control reads at a glance against the menu behind it.
        MoonRender.rect(x, y, GEAR_SIZE, GEAR_SIZE,
                MoonRender.mix(MoonRender.SETTINGS_BG, accent, settingsView ? 0.55F : 0.25F * gearHover.get()));
        MoonRender.outlineRect(x, y, GEAR_SIZE, GEAR_SIZE, 1.0F,
                MoonRender.mix(MoonRender.PANEL_OUTLINE, accent, settingsView ? 0.9F : 0.35F + 0.5F * gearHover.get()));
        float iconSize = 14.0F;
        MoonRender.iconSliders(x + (GEAR_SIZE - iconSize) / 2.0F, y + (GEAR_SIZE - iconSize) / 2.0F, iconSize, base);

        long now = System.currentTimeMillis();
        if (hovered) {
            if (gearHoverStart == 0L) {
                gearHoverStart = now;
            }
            if (now - gearHoverStart >= TOOLTIP_DELAY_MS && tooltip == null) {
                tooltip = new MoonTooltip(
                        settingsView ? "Back to Modules" : "Client Settings",
                        settingsView ? "Esc  |  Click to close" : "Theme, appearance, configs, community");
                tooltipX = mouseX;
                tooltipY = mouseY;
            }
        } else {
            gearHoverStart = 0L;
        }
    }

    private void drawTooltip(MoonTooltip tip, int x, int y) {
        float maxWidth = 190.0F;
        List<String> lines = new ArrayList<>();
        String description = tip.getDescription() == null ? "" : tip.getDescription();

        for (String paragraph : description.split("\n")) {
            if (paragraph.isEmpty()) {
                continue;
            }

            StringBuilder line = new StringBuilder();

            for (String word : paragraph.split(" ")) {
                String candidate = line.length() == 0 ? word : line + " " + word;

                if (MoonFonts.SMALL.getWidth(candidate) > maxWidth) {
                    if (line.length() > 0) {
                        lines.add(line.toString());
                    }

                    line = new StringBuilder(word);
                } else {
                    line = new StringBuilder(candidate);
                }
            }

            if (line.length() > 0) {
                lines.add(line.toString());
            }
        }

        float titleWidth = MoonFonts.BODY.getWidth(tip.getTitle());
        float bodyWidth = 0.0F;

        for (String line : lines) {
            bodyWidth = Math.max(bodyWidth, MoonFonts.SMALL.getWidth(line));
        }

        float tooltipWidth = Math.max(titleWidth, bodyWidth) + 14.0F;
        float tooltipHeight = 14.0F + lines.size() * 10.5F + (lines.isEmpty() ? 0.0F : 3.0F);
        float drawX = x;
        float drawY = y;

        if (drawX + tooltipWidth > width() - 4.0F) {
            drawX = x - tooltipWidth - 24.0F;
        }

        if (drawY + tooltipHeight > height() - 4.0F) {
            drawY = height() - tooltipHeight - 4.0F;
        }

        MoonRender.rect(drawX, drawY, tooltipWidth, tooltipHeight, 0xEB0A0814);
        MoonRender.rect(drawX, drawY, 1.5F, tooltipHeight, MoonScreen.accent());
        MoonRender.outlineRect(drawX, drawY, tooltipWidth, tooltipHeight, 0.5F, MoonRender.argb(0xFFFFFF, 0.10F));
        MoonRender.stringBold(MoonFonts.BODY, tip.getTitle(), drawX + 7.0F, drawY + 8.5F, 0xFFFFFFFF);

        float lineY = drawY + 16.0F;

        for (String line : lines) {
            MoonRender.string(MoonFonts.SMALL, line, drawX + 7.0F, lineY, MoonRender.TEXT_MUTED);
            lineY += 10.5F;
        }
    }

    /* -------------------------------------------------------------- onboarding */

    private void drawOnboarding(int mouseX, int mouseY) {
        float sw = width();
        float sh = height();
        int accent = accent();

        if (introActive) {
            long elapsed = System.currentTimeMillis() - introStart;
            final long total = 1700L;
            if (elapsed >= total) {
                introActive = false;
                beginTutorial();
                return;
            }
            float t = elapsed / (float) total;
            float fade = t < 0.72F ? 1.0F : Math.max(0.0F, 1.0F - (t - 0.72F) / 0.28F);
            float reveal = Math.min(1.0F, t / 0.45F);
            float eased = MoonTimed.Ease.OUT_CUBIC.apply(reveal);

            MoonRender.setAlpha(1.0F);
            MoonRender.rect(0.0F, 0.0F, sw, sh, MoonRender.argb(0x07060C, 0.94F * fade));
            MoonRender.gradientV(0.0F, 0.0F, sw, sh,
                    MoonRender.argb(0x1A1038, 0.55F * fade), MoonRender.argb(0x06040E, 0.85F * fade));

            float cx = sw / 2.0F;
            float cy = sh / 2.0F;
            float slide = (1.0F - eased) * 10.0F;
            int textColor = MoonRender.withAlpha(0xFFFFFFFF, fade);
            float spacing = 3.0F;
            String word = "UwUtils";
            float totalWidth = 0.0F;
            float[] widths = new float[word.length()];
            for (int i = 0; i < word.length(); i++) {
                widths[i] = MoonFonts.TOUR_TITLE.getWidth(String.valueOf(word.charAt(i))) + spacing;
                totalWidth += widths[i];
            }
            totalWidth -= spacing;
            float cursor = cx - totalWidth / 2.0F;
            float titleH = MoonFonts.TOUR_TITLE.getHeight("Ag");
            for (int i = 0; i < word.length(); i++) {
                String ch = String.valueOf(word.charAt(i));
                MoonRender.string(MoonFonts.TOUR_TITLE, ch, cursor, cy - titleH / 2.0F - 6.0F + slide + 4.0F, textColor);
                cursor += widths[i];
            }
            float barWidth = 150.0F * eased;
            MoonRender.rect(cx - barWidth / 2.0F, cy + 10.0F, barWidth, 2.0F,
                    MoonRender.argb(accent, 0.9F * fade));
            MoonRender.stringCenterX(MoonFonts.TOUR_SMALL, "OPENING MENU", cx, cy + 26.0F + 4.0F,
                    MoonRender.withAlpha(0xFFFFFF, 0.55F * fade));
            MoonRender.setAlpha(1.0F);
            return;
        }

        tutorialAppear.update();
        float appear = tutorialAppear.get();

        float[] hole = tutorialHighlight(tutorialStep);
        MoonRender.setAlpha(1.0F);
        float dim = 0.72F;
        if (hole == null) {
            MoonRender.rect(0.0F, 0.0F, sw, sh, MoonRender.argb(0x05040A, dim));
        } else {
            float hx = hole[0], hy = hole[1], hw = hole[2], hh = hole[3];
            MoonRender.rect(0.0F, 0.0F, sw, Math.max(0.0F, hy), MoonRender.argb(0x05040A, dim));
            MoonRender.rect(0.0F, hy + hh, sw, Math.max(0.0F, sh - hy - hh), MoonRender.argb(0x05040A, dim));
            MoonRender.rect(0.0F, hy, Math.max(0.0F, hx), hh, MoonRender.argb(0x05040A, dim));
            MoonRender.rect(hx + hw, hy, Math.max(0.0F, sw - hx - hw), hh, MoonRender.argb(0x05040A, dim));
            MoonRender.outlineRect(hx - 1.0F, hy - 1.0F, hw + 2.0F, hh + 2.0F, 1.0F, MoonRender.argb(accent, 0.95F));
            MoonRender.outlineRect(hx - 4.0F, hy - 4.0F, hw + 8.0F, hh + 8.0F, 1.0F, MoonRender.argb(accent, 0.30F));
        }

        // Square card: flat fill, 1px rim, accent edge. Metrics come from the
        // full-size tour fonts so nothing overlaps or clips.
        float pad = 14.0F;
        float cardW = 300.0F;
        float titleH = MoonFonts.TOUR_TITLE.getHeight("Ag");
        float bodyH = MoonFonts.TOUR_BODY.getHeight("Ag");
        float smallH = MoonFonts.TOUR_SMALL.getHeight("Ag");
        float lineStep = bodyH + 5.0F;
        List<String> lines = wrapBody(TUTORIAL_BODIES[tutorialStep], cardW - pad * 2.0F);

        float dividerY = pad + titleH + 9.0F;
        float bodyTop = dividerY + 10.0F;
        float buttonH = 28.0F;
        float footerTop = bodyTop + Math.max(1, lines.size()) * lineStep + 6.0F;
        float cardH = footerTop + buttonH + pad;

        float cardX = (sw - cardW) / 2.0F;
        float cardY = Math.max(8.0F, sh - cardH - 16.0F);

        MoonRender.setAlpha(appear);
        MoonRender.rect(cardX, cardY, cardW, cardH, 0xF7120D25);
        MoonRender.outlineRect(cardX, cardY, cardW, cardH, 1.0F,
                MoonRender.mix(MoonRender.PANEL_OUTLINE, accent, 0.6F));
        MoonRender.rect(cardX, cardY, cardW, 2.0F, accent);
        MoonRender.rect(cardX, cardY + 2.0F, 2.0F, cardH - 2.0F, MoonRender.argb(accent, 0.55F));

        float textX = cardX + pad;
        // TrueTypeFontRenderer anchors 4px below the given baseline at 1:1.
        float inkShift = 4.0F;
        MoonRender.string(MoonFonts.TOUR_TITLE, TUTORIAL_TITLES[tutorialStep], textX,
                cardY + pad + inkShift, 0xFFFFFFFF);

        String counter = (tutorialStep + 1) + " / " + TUTORIAL_TITLES.length;
        MoonRender.string(MoonFonts.TOUR_SMALL, counter,
                cardX + cardW - pad - MoonFonts.TOUR_SMALL.getWidth(counter),
                cardY + pad + (titleH - smallH) / 2.0F + inkShift, MoonRender.TEXT_MUTED);

        MoonRender.rect(textX, cardY + dividerY, cardW - pad * 2.0F, 1.0F,
                MoonRender.argb(0xFFFFFF, 0.08F));

        float lineY = cardY + bodyTop;
        for (String line : lines) {
            MoonRender.string(MoonFonts.TOUR_BODY, line, textX, lineY + inkShift, MoonRender.TEXT_DIM);
            lineY += lineStep;
        }

        float footerY = cardY + footerTop;
        boolean last = tutorialStep == TUTORIAL_TITLES.length - 1;
        String label = last ? "Finish" : "Next";
        tutorialButtonW = 92.0F;
        tutorialButtonH = buttonH;
        tutorialButtonX = cardX + cardW - pad - tutorialButtonW;
        tutorialButtonY = footerY;
        boolean hovered = inside(mouseX, mouseY, tutorialButtonX, tutorialButtonY, tutorialButtonW, tutorialButtonH);
        MoonRender.rect(tutorialButtonX, tutorialButtonY, tutorialButtonW, tutorialButtonH,
                MoonRender.mix(0xFF2B1D52, accent, hovered ? 0.9F : 0.5F));
        MoonRender.outlineRect(tutorialButtonX, tutorialButtonY, tutorialButtonW, tutorialButtonH, 1.0F,
                hovered ? 0xFFFFFFFF : MoonRender.mix(accent, 0xFFFFFFFF, 0.35F));
        MoonRender.stringCenterX(MoonFonts.TOUR_SMALL, label, tutorialButtonX + tutorialButtonW / 2.0F,
                tutorialButtonY + tutorialButtonH / 2.0F + inkShift, 0xFFFFFFFF);

        tutorialSkipX = textX;
        tutorialSkipY = footerY + (buttonH - smallH) / 2.0F;
        String skipLabel = "Skip tour";
        float skipW = MoonFonts.TOUR_SMALL.getWidth(skipLabel);
        boolean skipHover = inside(mouseX, mouseY, tutorialSkipX - 2.0F, tutorialSkipY - 2.0F,
                skipW + 4.0F, smallH + 4.0F);
        MoonRender.string(MoonFonts.TOUR_SMALL, skipLabel, tutorialSkipX, tutorialSkipY + inkShift,
                skipHover ? 0xFFFFFFFF : MoonRender.TEXT_MUTED);

        float dotsLeft = tutorialSkipX + skipW + 14.0F;
        float dotsRight = tutorialButtonX - 10.0F;
        float dotGap = 12.0F;
        float dotsW = (TUTORIAL_TITLES.length - 1) * dotGap;
        float dotX = dotsLeft + Math.max(0.0F, (dotsRight - dotsLeft - dotsW) / 2.0F);
        float dotY = footerY + buttonH / 2.0F;
        for (int i = 0; i < TUTORIAL_TITLES.length; i++) {
            int dotColor = i == tutorialStep ? accent : (i < tutorialStep ? 0xCCFFFFFF : 0x44FFFFFF);
            float size = i == tutorialStep ? 4.0F : 3.0F;
            MoonRender.rect(dotX - size / 2.0F, dotY - size / 2.0F, size, size, dotColor);
            dotX += dotGap;
        }
        MoonRender.setAlpha(1.0F);
    }

    private float[] tutorialHighlight(int step) {
        float sw = width();
        float sh = height();
        switch (step) {
            case 0:
                return new float[]{Math.max(1.0F, railX() - 3.0F), Math.max(4.0F, railY() - 3.0F),
                        railWidth() + 6.0F, railHeight() + 6.0F};
            case 1:
                return new float[]{sw * 0.26F - 4.0F, sh * 0.106F - 4.0F, sw * 0.46F + 8.0F,
                        Math.max(60.0F, sh * 0.62F)};
            case 2:
                return new float[]{Math.max(4.0F, searchX() - 4.0F), Math.max(0.0F, gearY() - 3.0F),
                        Math.max(60.0F, gearX() + GEAR_SIZE - searchX() + 8.0F), GEAR_SIZE + 6.0F};
            default: {
                for (MoonPanel panel : settingsPanels) {
                    if (panel instanceof MoonConfigPanel) {
                        return new float[]{panel.getX() - 3.0F, panel.getY() - 3.0F,
                                panel.getWidth() + 6.0F, panel.getHeight() + 6.0F};
                    }
                }
                return null;
            }
        }
    }

    private List<String> wrapBody(String text, float maxWidth) {
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = current.length() == 0 ? word : current + " " + word;
            if (MoonFonts.TOUR_BODY.getWidth(candidate) > maxWidth && current.length() > 0) {
                lines.add(current.toString());
                current = new StringBuilder(word);
            } else {
                current = new StringBuilder(candidate);
            }
        }
        if (current.length() > 0) {
            lines.add(current.toString());
        }
        return lines;
    }

    private void beginTutorial() {
        introActive = false;
        tutorialActive = true;
        tutorialStep = 0;
        tutorialStepStart = System.currentTimeMillis();
        tutorialAppear.snap(0.0F);
        tutorialAppear.to(1.0F);
        settingsView = false;
        MoonSounds.play(MoonSounds.Kind.NOTIFICATION);
    }

    private void setTutorialStep(int step) {
        tutorialStep = Math.max(0, Math.min(TUTORIAL_TITLES.length - 1, step));
        tutorialStepStart = System.currentTimeMillis();
        tutorialAppear.snap(0.0F);
        tutorialAppear.to(1.0F);
        settingsView = tutorialStep == TUTORIAL_TITLES.length - 1;
        MoonSounds.play(MoonSounds.Kind.TAB);
    }

    private void advanceTutorial() {
        if (tutorialStep >= TUTORIAL_TITLES.length - 1) {
            finishTutorial();
            return;
        }
        setTutorialStep(tutorialStep + 1);
    }

    private void finishTutorial() {
        tutorialActive = false;
        introActive = false;
        settingsView = false;
        AuthManager.markTutorialSeen();
        MoonSounds.play(MoonSounds.Kind.NOTIFICATION);
    }

    private boolean handleTutorialClick(int mouseX, int mouseY) {
        if (introActive) {
            return true;
        }
        if (!tutorialActive) {
            return false;
        }
        if (inside(mouseX, mouseY, tutorialButtonX, tutorialButtonY, tutorialButtonW, tutorialButtonH)) {
            advanceTutorial();
            return true;
        }
        if (inside(mouseX, mouseY, tutorialSkipX - 3.0F, tutorialSkipY - 3.0F,
                MoonFonts.TOUR_SMALL.getWidth("Skip tour") + 6.0F, MoonFonts.TOUR_SMALL.getHeight("Ag") + 6.0F)) {
            finishTutorial();
            return true;
        }
        return true;
    }

    /* ------------------------------------------------------------------- input */

    @Override
    public void updateScreen() {
        super.updateScreen();
    }

    private boolean handleRailClick(int mouseX, int mouseY) {
        float x = railX();
        float y = railY();
        float width = railWidth();
        ModuleCategory[] categories = ModuleCategory.values();

        for (int i = 0; i < categories.length; i++) {
            float ey = y + i * RAIL_ENTRY;
            float eh = RAIL_ENTRY - 0.6F;

            if (inside(mouseX, mouseY, x, ey, width, eh)) {
                if (categories[i] != selectedCategory) {
                    MoonSounds.play(MoonSounds.Kind.TAB);
                }
                selectCategory(categories[i]);
                return true;
            }
        }

        return false;
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (onboardingActive()) {
            handleTutorialClick(mouseX, mouseY);
            return;
        }
        if (!inputReady()) {
            return;
        }

        boolean handled = false;

        if (inside(mouseX, mouseY, gearX(), gearY(), GEAR_SIZE, GEAR_SIZE)) {
            MoonSounds.play(MoonSounds.Kind.TAB);
            settingsView = !settingsView;
            searchFocused = false;
            setQuery("");
            stopEditing();
            stopListening();
            handled = true;
        } else if (searchActive() && inside(mouseX, mouseY, searchX(), searchY(), SEARCH_W, SEARCH_H)) {
            if (!query.isEmpty() && mouseX >= searchX() + SEARCH_W - 12.0F) {
                setQuery("");
            } else {
                searchFocused = true;
            }
            stopEditing();
            stopListening();
            handled = true;
        } else {
            searchFocused = false;

            if (!settingsView && handleRailClick(mouseX, mouseY)) {
                stopEditing();
                stopListening();
                handled = true;
            } else {
                List<MoonPanel> panels = activePanels();

                for (int i = panels.size() - 1; i >= 0; i--) {
                    MoonPanel panel = panels.get(i);

                    if (panel.hovered(mouseX, mouseY) && panel.mouseDown(mouseX, mouseY, mouseButton)) {
                        stopEditingExcept(panel);
                        stopListeningExcept(panel);
                        bringToFront(panel);
                        if (panel.consumeLayoutDirty()) {
                            MoonGlobals.save();
                        }
                        handled = true;
                        break;
                    }
                }
            }
        }

        if (!handled) {
            searchFocused = false;
            stopEditing();
            stopListening();
        }
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        if (!inputReady()) {
            return;
        }

        boolean changed = false;

        for (MoonPanel panel : activePanels()) {
            panel.mouseUp(mouseX, mouseY, state);
            if (panel.consumeLayoutDirty()) {
                changed = true;
            }
        }

        if (changed) {
            MoonGlobals.save();
        }
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        if (!inputReady()) {
            return;
        }

        for (MoonPanel panel : activePanels()) {
            panel.mouseDrag(mouseX, mouseY);
        }
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();

        if (!inputReady()) {
            return;
        }

        int wheel = Mouse.getEventDWheel();

        if (wheel == 0) {
            return;
        }

        LockedResolution resolution = RenderingUtils.getLockedResolution();
        int mouseX = Mouse.getEventX() / LockedResolution.SCALE_FACTOR;
        int mouseY = resolution.getHeight() - Mouse.getEventY() / LockedResolution.SCALE_FACTOR - 1;
        List<MoonPanel> panels = activePanels();

        for (int i = panels.size() - 1; i >= 0; i--) {
            MoonPanel panel = panels.get(i);

            if (panel.hovered(mouseX, mouseY)) {
                panel.scroll(wheel > 0 ? 1 : -1);
                break;
            }
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (!open || closing) {
            return;
        }

        if (introActive) {
            return;
        }

        if (tutorialActive) {
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_SPACE || keyCode == Keyboard.KEY_RIGHT) {
                advanceTutorial();
            }
            return;
        }

        if (keyCode == Keyboard.KEY_ESCAPE) {
            escape();
            return;
        }

        if (keyCode == Keyboard.KEY_F && isCtrlKeyDown() && !anyListening()) {
            searchFocused = true;
            return;
        }

        for (MoonPanel panel : activePanels()) {
            if (panel.key(typedChar, keyCode)) {
                return;
            }
        }

        if (searchFocused) {
            if (keyCode == Keyboard.KEY_BACK) {
                if (isCtrlKeyDown()) {
                    setQuery("");
                } else if (!query.isEmpty()) {
                    setQuery(query.substring(0, query.length() - 1));
                }
            } else if (keyCode == Keyboard.KEY_RETURN) {
                MoonModuleRow match = findMatch();

                if (match != null) {
                    reveal(match);
                }
            } else if (ChatAllowedCharacters.isAllowedCharacter(typedChar) && query.length() < 32) {
                setQuery(query + typedChar);
            }

            return;
        }

        super.keyTyped(typedChar, keyCode);
    }

    private void escape() {
        if (anyEditing()) {
            stopEditing();
            return;
        }

        if (anyListening()) {
            stopListening();
            return;
        }

        if (query.isEmpty() && searchFocused) {
            searchFocused = false;
            return;
        }

        if (!query.isEmpty()) {
            setQuery("");
            return;
        }

        if (settingsView) {
            settingsView = false;
            return;
        }

        beginClose();
    }

    private boolean anyEditing() {
        for (MoonPanel panel : allPanels()) {
            if (panel.isEditing()) {
                return true;
            }
        }

        return false;
    }

    private boolean anyListening() {
        for (MoonCategoryPanel panel : categoryPanels) {
            if (panel.isListening()) {
                return true;
            }
        }

        return false;
    }

    private void stopEditing() {
        for (MoonPanel panel : allPanels()) {
            panel.stopEditing();
        }
    }

    private void stopEditingExcept(MoonPanel active) {
        for (MoonPanel panel : allPanels()) {
            if (panel != active) {
                panel.stopEditing();
            }
        }
    }

    private void stopListening() {
        for (MoonCategoryPanel panel : categoryPanels) {
            panel.stopListening();
        }
    }

    private void stopListeningExcept(MoonPanel active) {
        for (MoonCategoryPanel panel : categoryPanels) {
            if (panel != active) {
                panel.stopListening();
            }
        }
    }

    /* ------------------------------------------------------------------ search */

    private void setQuery(String newQuery) {
        this.query = newQuery;
        applyQuery();
    }

    private void applyQuery() {
        String normalized = query.trim().toLowerCase(Locale.ROOT);

        for (MoonCategoryPanel panel : categoryPanels) {
            panel.setFilter(normalized);
        }
    }

    private MoonModuleRow findMatch() {
        if (query.trim().length() < 2) {
            return null;
        }

        String normalized = query.trim().toLowerCase(Locale.ROOT);

        for (MoonCategoryPanel panel : categoryPanels) {
            for (MoonModuleRow row : panel.getRows()) {
                if (row.matches(normalized)) {
                    return row;
                }
            }
        }

        return null;
    }

    private void reveal(MoonModuleRow match) {
        settingsView = false;

        for (MoonCategoryPanel panel : categoryPanels) {
            if (panel.getRows().contains(match)) {
                selectCategory(panel.getCategory());
                panel.reveal(match);
                break;
            }
        }

        searchFocused = false;
        setQuery("");
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private static boolean inside(int mouseX, int mouseY, float x, float y, float width, float height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }
}
