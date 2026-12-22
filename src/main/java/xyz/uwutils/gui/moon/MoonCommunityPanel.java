package xyz.uwutils.gui.moon;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import xyz.uwutils.backend.AuthManager;
import xyz.uwutils.backend.BackendApi;
import xyz.uwutils.backend.RemoteState;
import xyz.uwutils.client.Profiles;

import java.util.ArrayList;
import java.util.List;

/**
 * Gear-view panel: browse configs other users shared to the community,
 * download one, and import it as a local profile.
 */
public final class MoonCommunityPanel extends MoonPanel {

    private static final float ITEM = 16.0F;
    private static final float BUTTON = 12.0F;
    private static final int MAX_CONTENT_CHARS = 256 * 1024;

    private static final class Entry {
        final String id;
        final String name;
        final String author;

        Entry(String id, String name, String author) {
            this.id = id;
            this.name = name;
            this.author = author;
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    private final MoonAnim refreshHover = new MoonAnim(0.0F, 0.35F);
    private final MoonAnim importHover = new MoonAnim(0.0F, 0.35F);
    private String status = "";
    private boolean busy;
    private boolean loaded;
    private String selectedId;
    private float refreshX;
    private float importX;
    private float buttonY;
    private float listY;
    private float buttonWidth;
    private int hoveredIndex = -1;

    public MoonCommunityPanel(float x, float y) {
        super(x, y);
    }

    @Override
    public void open(int index) {
        super.open(index);

        if (!loaded && !busy) {
            refreshList();
        }
    }

    @Override
    public String panelId() {
        return "settings.community";
    }

    @Override
    public int defaultSlot() {
        return 2;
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
    protected String title() {
        return entries.isEmpty() ? "Community" : "Community (" + entries.size() + ")";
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
    protected void drawIcon(float x, float y, float size, int color) {
        MoonRender.iconCloud(x, y, size, color);
    }

    @Override
    protected String badge() {
        return String.valueOf(entries.size());
    }

    @Override
    protected float contentHeight() {
        float statusHeight = status.isEmpty() ? 0.0F : 11.0F;
        return 2.0F + BUTTON + 3.5F + Math.max(ITEM, entries.size() * ITEM) + statusHeight + 4.0F;
    }

    @Override
    protected void layout(float contentTop) {
        float innerX = x + 4.5F;
        float innerWidth = width - 9.0F;
        float gap = 2.0F;
        buttonWidth = (innerWidth - gap) / 2.0F;
        refreshX = innerX;
        importX = innerX + buttonWidth + gap;
        buttonY = contentTop + 2.0F;
        listY = buttonY + BUTTON + 3.5F;
    }

    @Override
    protected void drawContent(int mouseX, int mouseY) {
        int accent = MoonScreen.accent();
        drawButton(busy ? "Wait..." : "Refresh", refreshX, buttonY, buttonWidth, refreshHover, accent, mouseX, mouseY);
        drawButton("Import", importX, buttonY, buttonWidth, importHover, accent, mouseX, mouseY);

        hoveredIndex = -1;

        if (entries.isEmpty()) {
            MoonRender.stringCenterX(MoonFonts.SMALL, busy ? "Loading..." : "Nothing shared yet",
                    x + width / 2.0F, listY + ITEM / 2.0F, MoonRender.TEXT_FAINT);
        } else {
            for (int i = 0; i < entries.size(); i++) {
                Entry entry = entries.get(i);
                float itemY = listY + i * ITEM;
                boolean over = hover(mouseX, mouseY, x, itemY, width, ITEM);

                if (over) {
                    hoveredIndex = i;
                }

                boolean isSelected = entry.id.equals(selectedId);
                if (isSelected) {
                    MoonRender.gradient(x, itemY, width, ITEM,
                            MoonRender.argb(accent, 0.80F),
                            MoonRender.argb(accent, 0.30F));
                    MoonRender.rect(x, itemY, 1.8F, ITEM, MoonRender.argb(accent, 0.98F));
                } else if (over) {
                    MoonRender.rect(x, itemY, width, ITEM, MoonRender.argb(0xFFFFFF, 0.06F));
                }

                int nameColor = isSelected || over ? 0xFFFFFFFF : 0xFFE9E5F4;
                MoonRender.stringCenter(MoonFonts.SMALL,
                        MoonRender.trim(MoonFonts.SMALL, entry.name, width - 14.0F),
                        x + 5.5F, itemY + 5.0F, nameColor);
                MoonRender.stringCenter(MoonFonts.TINY,
                        MoonRender.trim(MoonFonts.TINY, "by " + entry.author, width - 14.0F),
                        x + 5.5F, itemY + 12.5F,
                        isSelected ? MoonRender.WHITE_12 : MoonRender.TEXT_FAINT);
            }
        }

        if (!status.isEmpty()) {
            float statusY = listY + Math.max(ITEM, entries.size() * ITEM) + 6.0F;
            MoonRender.stringCenterX(MoonFonts.TINY, status, x + width / 2.0F, statusY, MoonRender.TEXT_FAINT);
        }
    }

    private void drawButton(String label, float bx, float by, float bw, MoonAnim anim, int hoverColor, int mouseX, int mouseY) {
        boolean over = hover(mouseX, mouseY, bx, by, bw, BUTTON);
        anim.to(over ? 1.0F : 0.0F);
        float hoverVal = anim.get();
        MoonRender.rect(bx, by, bw, BUTTON, MoonRender.argb(0xFFFFFF, 0.06F));
        if (hoverVal > 0.01F) {
            MoonRender.gradient(bx, by, bw, BUTTON,
                    MoonRender.argb(hoverColor, 0.76F * hoverVal),
                    MoonRender.argb(hoverColor, 0.26F * hoverVal));
            MoonRender.rect(bx, by, 1.2F, BUTTON, MoonRender.argb(hoverColor, hoverVal));
        }
        MoonRender.stringCenterX(MoonFonts.TINY, label, bx + bw / 2.0F, by + BUTTON / 2.0F,
                MoonRender.mix(0xFFDCD5EE, 0xFFFFFFFF, hoverVal));
    }

    @Override
    protected boolean mouseDownContent(int mouseX, int mouseY, int button) {
        if (button != 0) {
            return false;
        }

        if (hover(mouseX, mouseY, refreshX, buttonY, buttonWidth, BUTTON)) {
            refreshList();
            return true;
        }

        if (hover(mouseX, mouseY, importX, buttonY, buttonWidth, BUTTON)) {
            importSelected();
            return true;
        }

        if (hoveredIndex >= 0 && hoveredIndex < entries.size()) {
            Entry entry = entries.get(hoveredIndex);
            selectedId = entry.id;
            status = "Selected " + entry.name;
            MoonSounds.play(MoonSounds.Kind.CLICK);
            return true;
        }

        return false;
    }

    @Override
    protected void mouseUpContent(int mouseX, int mouseY, int button) {
    }

    @Override
    protected boolean keyContent(char typedChar, int keyCode) {
        return false;
    }

    @Override
    protected MoonTooltip tooltip(int mouseX, int mouseY) {
        return null;
    }

    @Override
    protected void updateContent() {
        refreshHover.update();
        importHover.update();
    }

    /** Pulls the shared-config list from the backend off-thread. */
    private void refreshList() {
        if (busy) {
            return;
        }

        if (!AuthManager.isLoggedIn()) {
            status = "Sign in first";
            return;
        }

        busy = true;
        status = "Loading...";
        final String token = AuthManager.token();

        new Thread(() -> {
            String message;
            List<Entry> fresh = null;
            try {
                BackendApi.Response response = BackendApi.listCommunity(token);
                if (!response.ok()) {
                    message = "Load failed: " + detail(response);
                } else {
                    fresh = parseEntries(response.json);
                    message = fresh.isEmpty() ? "Nothing shared yet" : fresh.size() + " configs";
                }
            } catch (Throwable throwable) {
                message = "Load failed: " + throwable.getMessage();
            }

            final List<Entry> result = fresh;
            final String text = message;
            Minecraft.getMinecraft().addScheduledTask(() -> {
                if (result != null) {
                    entries.clear();
                    entries.addAll(result);

                    if (selectedId != null && findEntry(selectedId) == null) {
                        selectedId = null;
                    }

                    loaded = true;
                }

                status = text;
                busy = false;
            });
        }, "uwutils-community-list").start();
    }

    /** Downloads the selected shared config and stores it as a local profile. */
    private void importSelected() {
        if (busy) {
            return;
        }

        if (!AuthManager.isLoggedIn()) {
            status = "Sign in first";
            return;
        }

        Entry entry = findEntry(selectedId);

        if (entry == null) {
            status = "Pick a config";
            return;
        }

        busy = true;
        status = "Downloading " + entry.name + "...";
        final String token = AuthManager.token();

        new Thread(() -> {
            String message;
            JsonObject content = null;
            try {
                BackendApi.Response response = BackendApi.getCommunity(token, entry.id);
                if (!response.ok()) {
                    message = "Download failed: " + detail(response);
                } else if (response.json == null || !response.json.has("content")
                        || !response.json.get("content").isJsonObject()) {
                    message = "Bad config payload";
                } else {
                    content = response.json.getAsJsonObject("content");
                    message = null;
                }
            } catch (Throwable throwable) {
                message = "Download failed: " + throwable.getMessage();
            }

            if (message == null && content.toString().length() > MAX_CONTENT_CHARS) {
                content = null;
                message = "Config too large";
            }

            final JsonObject imported = content;
            final String text = message != null ? message : "Importing...";
            Minecraft.getMinecraft().addScheduledTask(() -> {
                if (imported != null) {
                    String name = importProfile(entry.name, imported);
                    status = name != null ? "Imported " + name : "Import failed";
                } else {
                    status = text;
                }
                busy = false;
            });
        }, "uwutils-community-get").start();
    }

    /** Writes the downloaded JSON into the profiles store and reloads; returns the final name. */
    private static String importProfile(String baseName, JsonObject content) {
        try {
            String name = freeName(baseName);
            if (name == null) {
                return null;
            }

            JsonObject root = RemoteState.getObject("profiles");
            if (root == null) {
                root = new JsonObject();
                RemoteState.root().add("profiles", root);
            }

            root.add(name, content);
            RemoteState.save();
            Profiles.loadAll();
            return name;
        } catch (Throwable throwable) {
            return null;
        }
    }

    /** Case-insensitively free variant of the shared name, 32 chars max like any profile. */
    private static String freeName(String baseName) {
        String base = baseName == null ? "" : baseName.trim();

        if (!Profiles.validName(base)) {
            StringBuilder cleaned = new StringBuilder();
            for (char c : base.toCharArray()) {
                if ((Character.isLetterOrDigit(c) || c == ' ' || c == '_' || c == '-')
                        && cleaned.length() < Profiles.MAX_NAME_LENGTH) {
                    cleaned.append(c);
                }
            }
            base = cleaned.toString().trim();
        }

        if (base.isEmpty()) {
            base = "Imported";
        }

        if (base.length() > 29) {
            base = base.substring(0, 29).trim();
        }

        String candidate = base;

        for (int suffix = 2; nameTaken(candidate); suffix++) {
            candidate = base + " " + suffix;
        }

        return candidate;
    }

    private static boolean nameTaken(String name) {
        JsonObject root = RemoteState.getObject("profiles");

        if (root != null && root.has(name)) {
            return true;
        }

        for (xyz.uwutils.client.Profile profile : Profiles.profiles.keySet()) {
            if (profile.name.equalsIgnoreCase(name)) {
                return true;
            }
        }

        return false;
    }

    private Entry findEntry(String id) {
        if (id == null) {
            return null;
        }

        for (Entry entry : entries) {
            if (entry.id.equals(id)) {
                return entry;
            }
        }

        return null;
    }

    private static List<Entry> parseEntries(JsonObject json) {
        List<Entry> result = new ArrayList<>();

        if (json == null || !json.has("configs") || !json.get("configs").isJsonArray()) {
            return result;
        }

        JsonArray array = json.getAsJsonArray("configs");

        for (int i = 0; i < array.size() && i < 60; i++) {
            JsonElement element = array.get(i);

            if (!element.isJsonObject()) {
                continue;
            }

            JsonObject object = element.getAsJsonObject();
            String id = string(object, "id");
            String name = string(object, "name");

            if (id.isEmpty() || name.isEmpty()) {
                continue;
            }

            String author = string(object, "author");
            result.add(new Entry(id, name, author.isEmpty() ? "unknown" : author));
        }

        return result;
    }

    private static String string(JsonObject object, String key) {
        try {
            return object.has(key) && !object.get(key).isJsonNull()
                    ? object.get(key).getAsString() : "";
        } catch (Exception e) {
            return "";
        }
    }

    private static String detail(BackendApi.Response response) {
        String message = response.message();
        return message.isEmpty() ? response.error() : message;
    }

    private boolean hover(int mouseX, int mouseY, float bx, float by, float bw, float bh) {
        return mouseX >= bx && mouseX <= bx + bw && mouseY >= by && mouseY <= by + bh;
    }
}
