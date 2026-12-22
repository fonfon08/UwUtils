package xyz.uwutils.gui.moon;

import net.minecraft.client.Minecraft;
import org.lwjgl.input.Keyboard;
import xyz.uwutils.backend.AuthManager;
import xyz.uwutils.backend.BackendApi;
import xyz.uwutils.client.Profile;
import xyz.uwutils.client.Profiles;

import java.util.ArrayList;
import java.util.List;

/** Gear-view panel: save, load and delete configs, minimalist Moon list. */
public final class MoonConfigPanel extends MoonPanel {

    private static final float ITEM = 11.5F;
    private static final float FIELD = 12.0F;
    private static final float BUTTON = 12.0F;

    private final List<Profile> configs = new ArrayList<>();
    private final MoonAnim fieldHover = new MoonAnim(0.0F, 0.35F);
    private final MoonAnim saveHover = new MoonAnim(0.0F, 0.35F);
    private final MoonAnim loadHover = new MoonAnim(0.0F, 0.35F);
    private final MoonAnim deleteHover = new MoonAnim(0.0F, 0.35F);
    private final MoonAnim shareHover = new MoonAnim(0.0F, 0.35F);
    private String nameBuffer = "";
    private String selected;
    private String status = "";
    private boolean editing;
    private boolean sharing;
    private float fieldX;
    private float fieldY;
    private float fieldWidth;
    private float saveX;
    private float loadX;
    private float deleteX;
    private float shareX;
    private float shareY;
    private float buttonY;
    private float listY;
    private int hoveredIndex = -1;

    public MoonConfigPanel(float x, float y) {
        super(x, y);
        reload();
    }

    @Override
    public void open(int index) {
        super.open(index);
        reload();
    }

    private void reload() {
        configs.clear();
        configs.addAll(Profiles.profiles.keySet());

        if (selected != null && findProfile(selected) == null) {
            selected = null;
        }
    }

    private Profile findProfile(String name) {
        if (name == null) {
            return null;
        }

        for (Profile profile : configs) {
            if (profile.name.equalsIgnoreCase(name)) {
                return profile;
            }
        }

        for (Profile profile : Profiles.profiles.keySet()) {
            if (profile.name.equalsIgnoreCase(name)) {
                return profile;
            }
        }

        return null;
    }

    @Override
    public String panelId() {
        return "settings.config";
    }

    @Override
    public int defaultSlot() {
        return 1;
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
        return configs.isEmpty() ? "Configs" : "Configs (" + configs.size() + ")";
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
        MoonRender.iconSliders(x, y, size, color);
    }

    @Override
    protected String badge() {
        return String.valueOf(configs.size());
    }

    @Override
    protected float contentHeight() {
        float statusHeight = status.isEmpty() ? 0.0F : 11.0F;
        return 2.0F + FIELD + 2.5F + BUTTON + 3.5F + Math.max(ITEM, configs.size() * ITEM) + statusHeight + 4.0F;
    }

    @Override
    protected void layout(float contentTop) {
        fieldX = x + 4.5F;
        fieldY = contentTop + 2.0F;
        fieldWidth = width - 9.0F;
        buttonY = fieldY + FIELD + 2.5F;
        float gap = 2.0F;
        float buttonWidth = buttonWidth();
        saveX = fieldX;
        loadX = fieldX + buttonWidth + gap;
        deleteX = loadX + buttonWidth + gap;
        shareX = deleteX + buttonWidth + gap;
        listY = buttonY + BUTTON + 3.5F;
    }

    private float buttonWidth() {
        return (fieldWidth - 6.0F) / 4.0F;
    }

    @Override
    protected void drawContent(int mouseX, int mouseY) {
        boolean fieldOver = hover(mouseX, mouseY, fieldX, fieldY, fieldWidth, FIELD);
        fieldHover.to(fieldOver ? 1.0F : 0.0F);
        int accent = MoonScreen.accent();

        MoonRender.rect(fieldX, fieldY, fieldWidth, FIELD, 0xB807050F);
        if (editing) {
            MoonRender.rect(fieldX, fieldY, 1.2F, FIELD, accent);
            MoonRender.rect(fieldX, fieldY + FIELD - 1.0F, fieldWidth, 1.0F, accent);
        } else {
            if (fieldHover.get() > 0.01F) {
                MoonRender.rect(fieldX, fieldY, fieldWidth, FIELD,
                        MoonRender.argb(0xFFFFFF, 0.05F * fieldHover.get()));
            }
            MoonRender.rect(fieldX, fieldY + FIELD - 0.5F, fieldWidth, 0.5F,
                    MoonRender.argb(0xFFFFFF, 0.10F));
        }

        String text = nameBuffer.isEmpty() && !editing ? "Config name" : nameBuffer;
        int color = nameBuffer.isEmpty() && !editing ? MoonRender.TEXT_FAINT : (editing ? 0xFFFFFFFF : 0xFFDCD5EE);
        String caret = editing && (System.currentTimeMillis() / 500L) % 2L == 0L ? "|" : "";
        MoonRender.stringCenter(MoonFonts.SMALL, MoonRender.trim(MoonFonts.SMALL, text + caret, fieldWidth - 6.0F),
                fieldX + 3.5F, fieldY + FIELD / 2.0F, color);

        float buttonWidth = buttonWidth();
        drawButton("Save", saveX, buttonY, buttonWidth, saveHover, accent, mouseX, mouseY);
        drawButton("Load", loadX, buttonY, buttonWidth, loadHover, accent, mouseX, mouseY);
        drawButton("Delete", deleteX, buttonY, buttonWidth, deleteHover, MoonRender.DANGER, mouseX, mouseY);
        drawButton(sharing ? "Wait..." : "Share", shareX, buttonY, buttonWidth, shareHover, accent, mouseX, mouseY);

        hoveredIndex = -1;

        if (configs.isEmpty()) {
            MoonRender.stringCenterX(MoonFonts.SMALL, "No configs", x + width / 2.0F, listY + ITEM / 2.0F,
                    MoonRender.TEXT_FAINT);
        } else {
            for (int i = 0; i < configs.size(); i++) {
                Profile config = configs.get(i);
                float itemY = listY + i * ITEM;
                boolean over = hover(mouseX, mouseY, x, itemY, width, ITEM);

                if (over) {
                    hoveredIndex = i;
                }

                boolean isSelected = config.name.equalsIgnoreCase(selected);
                if (isSelected) {
                    MoonRender.gradient(x, itemY, width, ITEM,
                            MoonRender.argb(accent, 0.80F),
                            MoonRender.argb(accent, 0.30F));
                    MoonRender.rect(x, itemY, 1.8F, ITEM, MoonRender.argb(accent, 0.98F));
                } else if (over) {
                    MoonRender.rect(x, itemY, width, ITEM, MoonRender.argb(0xFFFFFF, 0.06F));
                }
                MoonRender.stringCenter(MoonFonts.SMALL, MoonRender.trim(MoonFonts.SMALL, config.name, width - 14.0F),
                        x + 5.5F, itemY + ITEM / 2.0F,
                        isSelected ? 0xFFFFFFFF : (over ? 0xFFFFFFFF : 0xFFE9E5F4));
            }
        }

        if (!status.isEmpty()) {
            float statusY = listY + Math.max(ITEM, configs.size() * ITEM) + 6.0F;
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

        if (hover(mouseX, mouseY, fieldX, fieldY, fieldWidth, FIELD)) {
            editing = true;
            return true;
        }

        editing = false;

        float buttonWidth = buttonWidth();

        if (hover(mouseX, mouseY, saveX, buttonY, buttonWidth, BUTTON)) {
            save();
            return true;
        }

        if (hover(mouseX, mouseY, loadX, buttonY, buttonWidth, BUTTON)) {
            load();
            return true;
        }

        if (hover(mouseX, mouseY, deleteX, buttonY, buttonWidth, BUTTON)) {
            delete();
            return true;
        }

        if (hover(mouseX, mouseY, shareX, buttonY, buttonWidth, BUTTON)) {
            share();
            return true;
        }

        if (hoveredIndex >= 0 && hoveredIndex < configs.size()) {
            selected = configs.get(hoveredIndex).name;
            nameBuffer = selected;
            status = "Selected " + selected;
            return true;
        }

        return false;
    }

    @Override
    protected void mouseUpContent(int mouseX, int mouseY, int button) {
    }

    @Override
    protected boolean keyContent(char typedChar, int keyCode) {
        if (!editing) {
            return false;
        }

        if (keyCode == Keyboard.KEY_RETURN) {
            editing = false;
            return true;
        }

        if (keyCode == Keyboard.KEY_ESCAPE) {
            editing = false;
            return true;
        }

        if (keyCode == Keyboard.KEY_BACK) {
            if (!nameBuffer.isEmpty()) {
                nameBuffer = nameBuffer.substring(0, nameBuffer.length() - 1);
            }

            return true;
        }

        if (typedChar >= ' ' && typedChar < 127 && nameBuffer.length() < Profiles.MAX_NAME_LENGTH) {
            nameBuffer += typedChar;
        }

        return true;
    }

    private void save() {
        String name = nameBuffer.trim();
        if (name.isEmpty()) {
            status = "Name required";
            return;
        }
        if (!Profiles.validName(name)) {
            status = "Invalid name";
            return;
        }
        Profile existing = findProfile(name);
        boolean ok = existing != null ? existing.save() : Profiles.create(name);
        MoonSounds.play(MoonSounds.Kind.CLICK);
        status = ok ? "Saved " + name : "Save failed";
        selected = name;
        reload();
    }

    private void load() {
        String target = nameBuffer.trim().isEmpty() ? selected : nameBuffer.trim();

        if (target == null || target.isEmpty()) {
            status = "Pick a config";
            return;
        }

        Profile profile = findProfile(target);
        boolean ok = profile != null && profile.load();
        MoonSounds.play(MoonSounds.Kind.CLICK);
        status = ok ? "Loaded " + target : "Load failed";
        selected = target;
        reload();
    }

    private void delete() {
        String target = selected != null ? selected : nameBuffer.trim();

        if (target.isEmpty()) {
            status = "Pick a config";
            return;
        }

        Profile profile = findProfile(target);
        boolean ok = false;
        if (profile != null) {
            Profiles.remove(profile, true, true);
            if (Profiles.current == profile) {
                Profiles.current = null;
            }
            ok = true;
        }
        MoonSounds.play(MoonSounds.Kind.CLICK);
        status = ok ? "Deleted " + target : "Delete failed";

        if (ok) {
            selected = null;
            nameBuffer = "";
        }

        reload();
    }

    /** Uploads the profile JSON to the backend, then publishes it to the community list. */
    private void share() {
        if (sharing) {
            return;
        }

        if (!AuthManager.isLoggedIn()) {
            status = "Sign in first";
            return;
        }

        String target = selected != null ? selected : nameBuffer.trim();

        if (target.isEmpty()) {
            status = "Pick a config";
            return;
        }

        Profile profile = findProfile(target);

        if (profile == null) {
            status = "Pick a config";
            return;
        }

        String content = profile.serialize();

        if (content.isEmpty()) {
            status = "Serialize failed";
            return;
        }

        final String name = profile.name;
        final String token = AuthManager.token();
        sharing = true;
        status = "Sharing " + name + "...";
        MoonSounds.play(MoonSounds.Kind.CLICK);

        new Thread(() -> {
            String message;
            try {
                BackendApi.Response put = BackendApi.putConfig(token, name, content);
                if (!put.ok()) {
                    message = "Upload failed: " + detail(put);
                } else {
                    BackendApi.Response share = BackendApi.shareConfig(token, name);
                    message = share.ok() ? "Shared " + name : "Share failed: " + detail(share);
                }
            } catch (Throwable throwable) {
                message = "Share failed: " + throwable.getMessage();
            }

            final String result = message;
            Minecraft.getMinecraft().addScheduledTask(() -> {
                status = result;
                sharing = false;
            });
        }, "uwutils-share").start();
    }

    private static String detail(BackendApi.Response response) {
        String message = response.message();
        return message.isEmpty() ? response.error() : message;
    }

    private boolean hover(int mouseX, int mouseY, float bx, float by, float bw, float bh) {
        return mouseX >= bx && mouseX <= bx + bw && mouseY >= by && mouseY <= by + bh;
    }

    @Override
    protected MoonTooltip tooltip(int mouseX, int mouseY) {
        return null;
    }

    @Override
    public boolean isEditing() {
        return editing;
    }

    @Override
    public void stopEditing() {
        editing = false;
    }

    @Override
    protected void updateContent() {
        fieldHover.update();
        saveHover.update();
        loadHover.update();
        deleteHover.update();
        shareHover.update();
    }
}
