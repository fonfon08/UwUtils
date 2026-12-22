package xyz.uwutils.gui.alt;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.util.Session;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import xyz.uwutils.client.ClientConfig;
import xyz.uwutils.gui.moon.MoonRender;
import xyz.uwutils.util.render.RenderingUtils;

import java.awt.Desktop;
import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Alt manager ported from Kuro.
 *
 * <p>Microsoft login is the OAuth2 device-code flow with the public
 * In-Game Account Switcher client id: device code -> MSA token -> Xbox Live ->
 * XSTS -> Minecraft services -> profile. No external libraries, plain
 * HttpURLConnection, the poll and the exchanges run off the render thread and
 * the UI is mutated through a pending queue.
 *
 * <p>Offline and legacy Mojang logins sit beside it. Accounts persist to
 * {@code uwutils/accounts.txt} as {@code type|name|uuid|mcToken|refreshToken|password}.
 */
public final class GuiKuroAltManager extends GuiScreen {

    private static final String CLIENT_ID = "54fd49e4-2103-4044-9603-2b028c814ec3";
    private static final String SCOPE = "XboxLive.signin XboxLive.offline_access";
    private static final String DEVICE_CODE_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode";
    private static final String TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
    private static final String XBL_URL = "https://user.auth.xboxlive.com/user/authenticate";
    private static final String XSTS_URL = "https://xsts.auth.xboxlive.com/xsts/authorize";
    private static final String MC_LOGIN_URL = "https://api.minecraftservices.com/authentication/login_with_xbox";
    private static final String MC_PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile";

    private static final int PANEL_WIDTH = 460;
    private static final int PANEL_HEIGHT = 300;
    private static final int ROW_HEIGHT = 16;
    private static final int VISIBLE_ROWS = 8;

    private static final int LIST_X = 18;
    private static final int LIST_Y = 84;
    private static final int LIST_WIDTH = 220;
    private static final int BUTTON_X = 268;
    private static final int BUTTON_Y = 84;
    private static final int BUTTON_WIDTH = 174;
    private static final int BUTTON_HEIGHT = 20;

    private final GuiScreen parent;
    private final List<AltEntry> alts = new ArrayList<>();
    private final ConcurrentLinkedQueue<Runnable> pending = new ConcurrentLinkedQueue<>();

    private int panelX;
    private int panelY;

    private GuiTextField nameField;
    private GuiTextField passwordField;
    private int selected = -1;
    private int scroll;
    private boolean loading;
    private volatile String status = "";
    private volatile int statusKind;
    private volatile String userCode = "";
    private volatile String verificationUri = "";
    private long lastClickTime;
    private int lastClickIndex = -1;

    public GuiKuroAltManager(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);

        String name = this.nameField != null ? this.nameField.getText() : "";
        String password = this.passwordField != null ? this.passwordField.getText() : "";
        boolean passwordFocused = this.passwordField != null && this.passwordField.isFocused();

        this.panelX = this.width / 2 - PANEL_WIDTH / 2;
        this.panelY = this.height / 2 - PANEL_HEIGHT / 2;

        this.nameField = new GuiTextField(0, this.fontRendererObj, panelX + 16, panelY + 58, 200, 20);
        this.nameField.setMaxStringLength(32);
        this.nameField.setText(name);
        this.nameField.setFocused(passwordFocused ? false : true);

        this.passwordField = new GuiTextField(1, this.fontRendererObj, panelX + 228, panelY + 58, 216, 20);
        this.passwordField.setMaxStringLength(128);
        this.passwordField.setText(password);
        this.passwordField.setFocused(passwordFocused);

        this.loadAlts();
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        super.onGuiClosed();
    }

    @Override
    public void updateScreen() {
        this.nameField.updateCursorCounter();
        this.passwordField.updateCursorCounter();

        Runnable action;

        while ((action = this.pending.poll()) != null) {
            action.run();
        }
    }

    @Override
    public void handleMouseInput() throws java.io.IOException {
        super.handleMouseInput();

        int wheel = Mouse.getEventDWheel();

        if (wheel == 0) {
            return;
        }

        this.scroll -= Integer.signum(wheel);
        int max = Math.max(0, this.alts.size() - VISIBLE_ROWS);
        this.scroll = Math.max(0, Math.min(max, this.scroll));
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws java.io.IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            this.mc.displayGuiScreen(this.parent);
            return;
        }

        if (keyCode == Keyboard.KEY_TAB) {
            boolean nameFocused = this.nameField.isFocused();
            this.nameField.setFocused(!nameFocused);
            this.passwordField.setFocused(nameFocused);
            return;
        }

        if (keyCode == Keyboard.KEY_RETURN) {
            this.useSelected();
            return;
        }

        this.nameField.textboxKeyTyped(typedChar, keyCode);
        this.passwordField.textboxKeyTyped(typedChar, keyCode);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws java.io.IOException {
        if (mouseButton != 0) {
            return;
        }

        this.nameField.mouseClicked(mouseX, mouseY, mouseButton);
        this.passwordField.mouseClicked(mouseX, mouseY, mouseButton);

        int listX = panelX + LIST_X;
        int listY = panelY + LIST_Y;

        if (inside(mouseX, mouseY, listX, listY, LIST_WIDTH, VISIBLE_ROWS * ROW_HEIGHT)) {
            int index = this.scroll + (mouseY - listY) / ROW_HEIGHT;

            if (index >= 0 && index < this.alts.size()) {
                long now = System.currentTimeMillis();

                if (index == this.lastClickIndex && now - this.lastClickTime < 350L) {
                    this.useSelected();
                } else {
                    this.selected = index;
                    AltEntry alt = this.alts.get(index);
                    this.nameField.setText(alt.name);

                    if (alt.type.equals("Mojang")) {
                        this.passwordField.setText(alt.password);
                    }
                }

                this.lastClickIndex = index;
                this.lastClickTime = now;
            }

            return;
        }

        int buttonX = panelX + BUTTON_X;
        int buttonY = panelY + BUTTON_Y;

        if (inside(mouseX, mouseY, buttonX, buttonY, BUTTON_WIDTH, BUTTON_HEIGHT)) {
            this.loginMicrosoft();
        } else if (inside(mouseX, mouseY, buttonX, buttonY + 26, BUTTON_WIDTH, BUTTON_HEIGHT)) {
            this.loginOffline();
        } else if (inside(mouseX, mouseY, buttonX, buttonY + 52, BUTTON_WIDTH, BUTTON_HEIGHT)) {
            this.loginMojang();
        } else if (inside(mouseX, mouseY, buttonX, buttonY + 78, BUTTON_WIDTH, BUTTON_HEIGHT)) {
            this.useSelected();
        } else if (inside(mouseX, mouseY, buttonX, buttonY + 104, BUTTON_WIDTH, BUTTON_HEIGHT)) {
            this.removeSelected();
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        RenderingUtils.drawGuiBackground(width, height);
        MoonRender.setAlpha(1.0F);

        int px = this.panelX;
        int py = this.panelY;

        MoonRender.rounded(px, py, PANEL_WIDTH, PANEL_HEIGHT, 8.0F, 0xE6150E2A);
        MoonRender.roundedOutline(px, py, PANEL_WIDTH, PANEL_HEIGHT, 8.0F, 1.0F, 0x22FFFFFF);

        text("alt manager", px + 16, py + 12, 0xFFF4EEFF);
        text("microsoft device code", px + 16, py + 30, 0xFF8F80AC);

        text("nome", px + 18, py + 46, 0xFF8D7FA8);
        text("password (mojang)", px + 228, py + 46, 0xFF8D7FA8);
        this.nameField.drawTextBox();
        this.passwordField.drawTextBox();

        int listX = px + LIST_X;
        int listY = py + LIST_Y;
        MoonRender.rounded(listX, listY, LIST_WIDTH, VISIBLE_ROWS * ROW_HEIGHT, 5.0F, 0x12000000);

        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int index = this.scroll + row;

            if (index >= this.alts.size()) {
                break;
            }

            AltEntry alt = this.alts.get(index);
            float rowY = listY + row * ROW_HEIGHT;

            if (index == this.selected) {
                MoonRender.rounded(listX + 2, rowY + 1.0F, LIST_WIDTH - 4, ROW_HEIGHT - 2, 3.0F, 0x33FFFFFF);
            }

            int color = index == this.selected ? 0xFFFFFFFF : 0xFFB7A9CE;
            String label = alt.name + "  " + alt.type;
            label = this.fontRendererObj.trimStringToWidth(label, LIST_WIDTH - 14);
            text(label, listX + 7, rowY + 4, color);
        }

        if (this.alts.isEmpty()) {
            text("no saved accounts", listX + 7, listY + 5, 0xFF6F6288);
        }

        int buttonX = px + BUTTON_X;
        int buttonY = py + BUTTON_Y;
        button(buttonX, buttonY, "Microsoft (device code)", 0x1AFFFFFF, mouseX, mouseY);
        button(buttonX, buttonY + 26, "Offline", 0x0DFFFFFF, mouseX, mouseY);
        button(buttonX, buttonY + 52, "Mojang", 0x0DFFFFFF, mouseX, mouseY);
        button(buttonX, buttonY + 78, "Use selected", 0x1AFFFFFF, mouseX, mouseY);
        button(buttonX, buttonY + 104, "Remove", 0x0DFFFFFF, mouseX, mouseY);

        if (!this.userCode.isEmpty()) {
            float pillY = py + PANEL_HEIGHT - 74;
            MoonRender.rounded(px + 18, pillY, PANEL_WIDTH - 36, 24, 5.0F, 0x22FFFFFF);
            text("code: " + this.userCode, px + 26, pillY + 7, 0xFFFFFFFF);
            String hint = "copied. open " + this.verificationUri;
            text(this.fontRendererObj.trimStringToWidth(hint, PANEL_WIDTH - 200), px + 150, pillY + 8, 0xFFB7A9CE);
        }

        String message = this.status;

        if (this.loading) {
            message = this.status.isEmpty() ? "waiting..." : this.status;
        }

        if (!message.isEmpty()) {
            int color = this.statusKind == 1 ? 0xFF8FD6B4 : this.statusKind == 2 ? 0xFFF08CA5 : 0xFFB7A9CE;
            text(this.fontRendererObj.trimStringToWidth(message, PANEL_WIDTH - 36),
                    px + 18, py + PANEL_HEIGHT - 38, color);
        }

        text("double-click or Use to log in   |   esc to close", px + 18, py + PANEL_HEIGHT - 24, 0xFF6F6288);

        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    private void button(int x, int y, String label, int fill, int mouseX, int mouseY) {
        boolean over = inside(mouseX, mouseY, x, y, BUTTON_WIDTH, BUTTON_HEIGHT);
        MoonRender.rounded(x, y, BUTTON_WIDTH, BUTTON_HEIGHT, 4.0F,
                over ? (fill | 0x1A000000) : fill);
        MoonRender.roundedOutline(x, y, BUTTON_WIDTH, BUTTON_HEIGHT, 4.0F, 1.0F,
                over ? 0x40FFFFFF : 0x26FFFFFF);
        textCentered(label, x + BUTTON_WIDTH / 2.0F, y + 6, over ? 0xFFFFFFFF : 0xFFEDE5FA);
    }

    private void text(String value, float x, float y, int color) {
        this.fontRendererObj.drawString(value, (int) x, (int) y, color, false);
    }

    private void textCentered(String value, float centerX, float y, int color) {
        float width = this.fontRendererObj.getStringWidth(value);
        this.fontRendererObj.drawString(value, (int) (centerX - width / 2.0F), (int) y, color, false);
    }

    private static boolean inside(int mouseX, int mouseY, float x, float y, float width, float height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    /* ------------------------------------------------------- microsoft device code */

    private void loginMicrosoft() {
        if (this.loading) {
            return;
        }

        this.loading = true;
        this.status = "requesting code...";
        this.statusKind = 0;
        this.userCode = "";
        this.verificationUri = "";

        new Thread(() -> {
            try {
                final DeviceAuth auth = requestDeviceCode();

                if (auth == null) {
                    fail("could not get a device code");
                    return;
                }

                GuiKuroAltManager.this.userCode = auth.userCode;
                GuiKuroAltManager.this.verificationUri = auth.verificationUri;
                GuiScreen.setClipboardString(auth.userCode);
                openBrowser(auth.verificationUri);
                info("code " + auth.userCode + " copied. open " + auth.verificationUri);

                MSTokens tokens = pollForTokens(auth);

                if (tokens == null) {
                    fail("code not approved or expired");
                    return;
                }

                info("microsoft token ok. authenticating with xbox...");
                Profile profile = authenticateMinecraft(tokens.accessToken);

                if (profile == null) {
                    fail("xbox/minecraft exchange failed");
                    return;
                }

                final AltEntry entry = new AltEntry("Microsoft", profile.name, profile.id,
                        profile.minecraftToken, tokens.refreshToken, "");

                GuiKuroAltManager.this.pending.add(() -> {
                    GuiKuroAltManager.this.alts.add(entry);
                    GuiKuroAltManager.this.saveAlts();
                    GuiKuroAltManager.this.applySession(entry);
                    GuiKuroAltManager.this.selected = GuiKuroAltManager.this.alts.size() - 1;
                    GuiKuroAltManager.this.scroll = Math.max(0, GuiKuroAltManager.this.alts.size() - VISIBLE_ROWS);
                    GuiKuroAltManager.this.userCode = "";
                    GuiKuroAltManager.this.verificationUri = "";
                    GuiKuroAltManager.this.done("ok: " + entry.name);
                });
            } catch (Throwable throwable) {
                fail("error: " + throwable.getMessage());
            }
        }, "UwUtils-MSA").start();
    }

    private DeviceAuth requestDeviceCode() throws Exception {
        String body = "client_id=" + URLEncoder.encode(CLIENT_ID, "UTF-8")
                + "&scope=" + URLEncoder.encode(SCOPE, "UTF-8");
        String response = postForm(DEVICE_CODE_URL, body);

        if (response == null) {
            return null;
        }

        String deviceCode = extractValue(response, "device_code");
        String userCode = extractValue(response, "user_code");
        String uri = extractValue(response, "verification_uri");

        if (uri == null) {
            uri = "https://microsoft.com/link";
        }

        int interval = parseInt(extractValue(response, "interval"), 5);
        int expires = parseInt(extractValue(response, "expires_in"), 900);

        if (deviceCode == null || userCode == null) {
            return null;
        }

        return new DeviceAuth(deviceCode, userCode, uri, Math.max(1, interval), Math.max(60, expires));
    }

    private MSTokens pollForTokens(DeviceAuth auth) throws Exception {
        long deadline = System.currentTimeMillis() + (long) auth.expiresIn * 1000L;
        String body = "grant_type=urn:ietf:params:oauth:grant-type:device_code"
                + "&client_id=" + URLEncoder.encode(CLIENT_ID, "UTF-8")
                + "&device_code=" + URLEncoder.encode(auth.deviceCode, "UTF-8");

        while (System.currentTimeMillis() < deadline) {
            Thread.sleep((long) auth.interval * 1000L);
            String response = postForm(TOKEN_URL, body);

            if (response == null) {
                continue;
            }

            String error = extractValue(response, "error");

            if (error != null) {
                if (error.equals("authorization_pending") || error.equals("slow_down")) {
                    continue;
                }

                if (error.equals("authorization_declined") || error.equals("expired_token")) {
                    return null;
                }

                continue;
            }

            String access = extractValue(response, "access_token");

            if (access != null) {
                String refresh = extractValue(response, "refresh_token");
                return new MSTokens(access, refresh == null ? "" : refresh);
            }
        }

        return null;
    }

    private Profile authenticateMinecraft(String msaToken) throws Exception {
        String xblBody = "{\"Properties\":{\"AuthMethod\":\"RPS\",\"SiteName\":\"user.auth.xboxlive.com\","
                + "\"RpsTicket\":\"d=" + escapeJson(msaToken) + "\"},"
                + "\"RelyingParty\":\"http://auth.xboxlive.com\",\"TokenType\":\"JWT\"}";
        String xblResponse = postJson(XBL_URL, xblBody);
        String xblToken = extractValue(xblResponse, "Token");
        String uhs = extractValue(xblResponse, "uhs");

        if (xblToken == null || uhs == null) {
            return null;
        }

        String xstsBody = "{\"Properties\":{\"SandboxId\":\"RETAIL\",\"UserTokens\":[\"" + escapeJson(xblToken) + "\"]},"
                + "\"RelyingParty\":\"rp://api.minecraftservices.com/\",\"TokenType\":\"JWT\"}";
        String xstsResponse = postJson(XSTS_URL, xstsBody);
        String xstsToken = extractValue(xstsResponse, "Token");

        if (xstsToken == null) {
            return null;
        }

        String mcBody = "{\"identityToken\":\"XBL3.0 x=" + escapeJson(uhs) + ";" + escapeJson(xstsToken) + "\"}";
        String mcResponse = postJson(MC_LOGIN_URL, mcBody);
        String mcToken = extractValue(mcResponse, "access_token");

        if (mcToken == null) {
            return null;
        }

        String profileResponse = get(MC_PROFILE_URL, mcToken);

        if (profileResponse == null) {
            return null;
        }

        String id = extractValue(profileResponse, "id");
        String name = extractValue(profileResponse, "name");

        if (id == null || name == null) {
            return null;
        }

        return new Profile(name, id.replace("-", ""), mcToken);
    }

    private MSTokens refreshMicrosoft(String refreshToken) throws Exception {
        String body = "client_id=" + URLEncoder.encode(CLIENT_ID, "UTF-8")
                + "&refresh_token=" + URLEncoder.encode(refreshToken, "UTF-8")
                + "&grant_type=refresh_token"
                + "&scope=" + URLEncoder.encode(SCOPE, "UTF-8");
        String response = postForm(TOKEN_URL, body);

        if (response == null) {
            return null;
        }

        String access = extractValue(response, "access_token");

        if (access == null) {
            return null;
        }

        String refresh = extractValue(response, "refresh_token");
        return new MSTokens(access, refresh == null ? refreshToken : refresh);
    }

    /* -------------------------------------------------------------- offline / mojang */

    private void loginOffline() {
        String name = this.nameField.getText().trim();

        if (name.isEmpty()) {
            this.fail("enter a name");
            return;
        }

        String uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8))
                .toString().replace("-", "");
        AltEntry entry = new AltEntry("Offline", name, uuid, "0", "", "");
        this.alts.add(entry);
        this.saveAlts();
        this.applySession(entry);
        this.selected = this.alts.size() - 1;
        this.scroll = Math.max(0, this.alts.size() - VISIBLE_ROWS);
        this.done("ok: " + name + " (offline)");
    }

    private void loginMojang() {
        if (this.loading) {
            return;
        }

        final String name = this.nameField.getText().trim();
        final String password = this.passwordField.getText().trim();

        if (name.isEmpty() || password.isEmpty()) {
            this.fail("enter username and password");
            return;
        }

        this.loading = true;
        this.status = "authenticating mojang...";
        this.statusKind = 0;

        new Thread(() -> {
            try {
                String body = "{\"agent\":{\"name\":\"Minecraft\",\"version\":1},"
                        + "\"username\":\"" + escapeJson(name) + "\","
                        + "\"password\":\"" + escapeJson(password) + "\"}";
                String response = postJson("https://authserver.mojang.com/authenticate", body);
                String access = extractValue(response, "accessToken");
                String uuid = extractValue(response, "id");
                String profileName = extractValue(response, "name");

                if (access == null || uuid == null || profileName == null) {
                    fail("mojang authentication failed");
                    return;
                }

                final AltEntry entry = new AltEntry("Mojang", profileName, uuid.replace("-", ""), access, "", password);

                GuiKuroAltManager.this.pending.add(() -> {
                    GuiKuroAltManager.this.alts.add(entry);
                    GuiKuroAltManager.this.saveAlts();
                    GuiKuroAltManager.this.applySession(entry);
                    GuiKuroAltManager.this.selected = GuiKuroAltManager.this.alts.size() - 1;
                    GuiKuroAltManager.this.scroll = Math.max(0, GuiKuroAltManager.this.alts.size() - VISIBLE_ROWS);
                    GuiKuroAltManager.this.done("ok: " + entry.name);
                });
            } catch (Throwable throwable) {
                fail("error: " + throwable.getMessage());
            }
        }, "UwUtils-Mojang").start();
    }

    private void useSelected() {
        if (this.selected < 0 || this.selected >= this.alts.size()) {
            this.fail("select an account");
            return;
        }

        final AltEntry entry = this.alts.get(this.selected);

        if (!entry.type.equals("Microsoft")) {
            this.applySession(entry);
            this.done("ok: " + entry.name);
            return;
        }

        if (entry.refreshToken.isEmpty()) {
            this.fail("microsoft account has no refresh token. sign in again");
            return;
        }

        if (this.loading) {
            return;
        }

        this.loading = true;
        this.info("refreshing token for " + entry.name + "...");

        new Thread(() -> {
            try {
                MSTokens tokens = refreshMicrosoft(entry.refreshToken);

                if (tokens == null) {
                    fail("refresh failed. sign in again");
                    return;
                }

                Profile profile = authenticateMinecraft(tokens.accessToken);

                if (profile == null) {
                    fail("could not refresh the minecraft session");
                    return;
                }

                entry.mcToken = profile.minecraftToken;
                entry.refreshToken = tokens.refreshToken;
                entry.name = profile.name;
                entry.uuid = profile.id;

                GuiKuroAltManager.this.pending.add(() -> {
                    GuiKuroAltManager.this.saveAlts();
                    GuiKuroAltManager.this.applySession(entry);
                    GuiKuroAltManager.this.done("ok: " + entry.name);
                });
            } catch (Throwable throwable) {
                fail("error: " + throwable.getMessage());
            }
        }, "UwUtils-MSA-Refresh").start();
    }

    private void removeSelected() {
        if (this.selected < 0 || this.selected >= this.alts.size()) {
            return;
        }

        this.alts.remove(this.selected);
        this.saveAlts();

        if (this.selected >= this.alts.size()) {
            this.selected = this.alts.size() - 1;
        }

        int max = Math.max(0, this.alts.size() - VISIBLE_ROWS);
        this.scroll = Math.min(this.scroll, max);
        this.nameField.setText("");
        this.passwordField.setText("");
    }

    private void applySession(AltEntry entry) {
        Session session = new Session(entry.name, entry.uuid, entry.mcToken == null ? "0" : entry.mcToken, "mojang");
        net.minecraftforge.fml.relauncher.ReflectionHelper.setPrivateValue(
                Minecraft.class, Minecraft.getMinecraft(), session, "session", "field_71449_j");
    }

    /* ---------------------------------------------------------------- persistence */

    private void loadAlts() {
        this.alts.clear();
        if (!xyz.uwutils.backend.RemoteState.isLoaded()) {
            return;
        }
        com.google.gson.JsonObject root = xyz.uwutils.backend.RemoteState.getObject("alts");
        if (root == null || !root.has("accounts") || !root.get("accounts").isJsonArray()) {
            return;
        }
        for (com.google.gson.JsonElement element : root.getAsJsonArray("accounts")) {
            if (!element.isJsonObject()) {
                continue;
            }
            com.google.gson.JsonObject object = element.getAsJsonObject();
            try {
                String type = stringOf(object, "type");
                if (!isType(type)) {
                    continue;
                }
                this.alts.add(new AltEntry(type, stringOf(object, "name"), stringOf(object, "uuid"),
                        stringOf(object, "mcToken"), stringOf(object, "refreshToken"), stringOf(object, "password")));
            } catch (Exception ignored) {
            }
        }
        if (this.selected >= this.alts.size()) {
            this.selected = this.alts.size() - 1;
        }
    }

    private static String stringOf(com.google.gson.JsonObject object, String key) {
        try {
            if (object.has(key) && object.get(key).isJsonPrimitive()) {
                return object.get(key).getAsString();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private void saveAlts() {
        if (!xyz.uwutils.backend.RemoteState.isLoaded()) {
            return;
        }
        com.google.gson.JsonObject root = new com.google.gson.JsonObject();
        com.google.gson.JsonArray accounts = new com.google.gson.JsonArray();
        for (AltEntry alt : this.alts) {
            com.google.gson.JsonObject object = new com.google.gson.JsonObject();
            object.addProperty("type", alt.type);
            object.addProperty("name", alt.name);
            object.addProperty("uuid", alt.uuid);
            object.addProperty("mcToken", alt.mcToken);
            object.addProperty("refreshToken", alt.refreshToken);
            object.addProperty("password", alt.password);
            accounts.add(object);
        }
        root.add("accounts", accounts);
        xyz.uwutils.backend.RemoteState.set("alts", root);
        xyz.uwutils.backend.RemoteState.save();
    }

    private static boolean isType(String value) {
        return value.equals("Microsoft") || value.equals("Offline") || value.equals("Mojang");
    }

    /* --------------------------------------------------------------------- http */

    private String postForm(String urlStr, String formBody) throws Exception {
        HttpURLConnection connection = open(urlStr, "POST");
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        write(connection, formBody);
        return read(connection);
    }

    private String postJson(String urlStr, String jsonBody) throws Exception {
        HttpURLConnection connection = open(urlStr, "POST");
        connection.setRequestProperty("Content-Type", "application/json");
        write(connection, jsonBody);
        return read(connection);
    }

    private String get(String urlStr, String bearer) throws Exception {
        HttpURLConnection connection = open(urlStr, "GET");
        connection.setRequestProperty("Authorization", "Bearer " + bearer);
        return read(connection);
    }

    private HttpURLConnection open(String urlStr, String method) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(urlStr).openConnection();
        connection.setRequestMethod(method);
        connection.setDoOutput("POST".equals(method));
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "UwUtils/1.0.0");
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(15000);
        return connection;
    }

    private void write(HttpURLConnection connection, String body) throws Exception {
        DataOutputStream output = new DataOutputStream(connection.getOutputStream());
        output.writeBytes(body);
        output.flush();
        output.close();
    }

    private String read(HttpURLConnection connection) throws Exception {
        int code = connection.getResponseCode();
        BufferedReader reader;

        if (code >= 400) {
            if (connection.getErrorStream() == null) {
                connection.disconnect();
                return null;
            }

            reader = new BufferedReader(new InputStreamReader(connection.getErrorStream(), StandardCharsets.UTF_8));
        } else {
            reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8));
        }

        StringBuilder builder = new StringBuilder();
        String line;

        while ((line = reader.readLine()) != null) {
            builder.append(line);
        }

        reader.close();
        connection.disconnect();
        return builder.toString();
    }

    private static void openBrowser(String uri) {
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(URI.create(uri));
            }
        } catch (Throwable ignored) {
        }
    }

    /* --------------------------------------------------------------------- json */

    private static String extractValue(String json, String key) {
        if (json == null) {
            return null;
        }

        String search = "\"" + key + "\"";
        int index = json.indexOf(search);

        if (index < 0) {
            return null;
        }

        index = json.indexOf(':', index + search.length());

        if (index < 0) {
            return null;
        }

        int start = index + 1;

        while (start < json.length() && Character.isWhitespace(json.charAt(start))) {
            start++;
        }

        if (start >= json.length()) {
            return null;
        }

        if (json.charAt(start) == '"') {
            StringBuilder builder = new StringBuilder();
            boolean escaped = false;

            for (int i = start + 1; i < json.length(); i++) {
                char c = json.charAt(i);

                if (escaped) {
                    builder.append(c);
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    return builder.toString();
                } else {
                    builder.append(c);
                }
            }

            return null;
        }

        int end = start;

        while (end < json.length() && json.charAt(end) != ',' && json.charAt(end) != '}'
                && json.charAt(end) != ']' && !Character.isWhitespace(json.charAt(end))) {
            end++;
        }

        return json.substring(start, end);
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception exception) {
            return fallback;
        }
    }

    private static String escapeJson(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /* ------------------------------------------------------------------- status */

    private void info(String message) {
        this.status = message;
        this.statusKind = 0;
    }

    private void done(String message) {
        this.loading = false;
        this.status = message;
        this.statusKind = 1;
    }

    private void fail(String message) {
        this.loading = false;
        this.status = message;
        this.statusKind = 2;
    }

    private static final class DeviceAuth {
        final String deviceCode;
        final String userCode;
        final String verificationUri;
        final int interval;
        final int expiresIn;

        DeviceAuth(String deviceCode, String userCode, String verificationUri, int interval, int expiresIn) {
            this.deviceCode = deviceCode;
            this.userCode = userCode;
            this.verificationUri = verificationUri;
            this.interval = interval;
            this.expiresIn = expiresIn;
        }
    }

    private static final class MSTokens {
        final String accessToken;
        final String refreshToken;

        MSTokens(String accessToken, String refreshToken) {
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
        }
    }

    private static final class Profile {
        final String name;
        final String id;
        final String minecraftToken;

        Profile(String name, String id, String minecraftToken) {
            this.name = name;
            this.id = id;
            this.minecraftToken = minecraftToken;
        }
    }

    private static final class AltEntry {
        String type;
        String name;
        String uuid;
        String mcToken;
        String refreshToken;
        String password;

        AltEntry(String type, String name, String uuid, String mcToken, String refreshToken, String password) {
            this.type = type;
            this.name = name;
            this.uuid = uuid;
            this.mcToken = mcToken;
            this.refreshToken = refreshToken;
            this.password = password;
        }
    }
}
