package xyz.uwutils.gui.moon;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ChatAllowedCharacters;
import org.lwjgl.input.Keyboard;
import xyz.uwutils.backend.AuthManager;
import xyz.uwutils.module.GuiModule;

import java.io.IOException;

/**
 * Sign-in gate in the client's own MUSH language: square slab, flat well
 * fields, one accent button, Inter throughout. No rounded corners, no
 * gradients on the card, no shadows.
 */
public final class MoonLoginScreen extends GuiScreen {
    private static final float PANEL_W = 220.0F;
    private static final float LOGIN_PANEL_H = 166.0F;
    private static final float REGISTER_PANEL_H = 198.0F;
    private static final float FIELD_W = 196.0F;
    private static final float FIELD_H = 22.0F;
    private static final float FIELD_GAP = 10.0F;
    private static final float BUTTON_H = 24.0F;
    private static final float FIELD_PAD = (PANEL_W - FIELD_W) / 2.0F;
    private static final int USERNAME_MAX = 24;
    private static final int PASSWORD_MAX = 128;

    private final MoonAnim buttonHover = new MoonAnim(0.0F, 0.35F);
    private final MoonAnim linkHover = new MoonAnim(0.0F, 0.35F);
    private final MoonTimed appear = new MoonTimed(0.0F, 260L, MoonTimed.Ease.OUT_CUBIC);
    private final MoonTimed errorShake = new MoonTimed(0.0F, 320L, MoonTimed.Ease.OUT_CUBIC);

    private String username = "";
    private String password = "";
    private String confirm = "";
    private boolean registerMode;
    private int focus = 0;
    private volatile boolean loggingIn;
    private volatile String status = "";
    private boolean error;
    private boolean replacing;
    private boolean restoring;
    private float panelX;
    private float panelY;
    private float userX;
    private float userY;
    private float passX;
    private float passY;
    private float confirmX;
    private float confirmY;
    private float buttonX;
    private float buttonY;
    private float buttonW;
    private float buttonH;
    private float linkY;

    public static void open() {
        Minecraft mc = Minecraft.getMinecraft();
        GuiModule.applyScale();
        mc.displayGuiScreen(new MoonLoginScreen());
    }

    private float panelHeight() {
        return registerMode ? REGISTER_PANEL_H : LOGIN_PANEL_H;
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        restoring = AuthManager.restorePending();
        String pendingNotice = AuthManager.consumeNotice();
        if (pendingNotice != null && !pendingNotice.isEmpty()) {
            status = pendingNotice;
            error = true;
        }
        appear.snap(0.0F);
        appear.to(1.0F);
        float sw = MoonScreen.width();
        float sh = MoonScreen.height();
        panelX = (sw - PANEL_W) / 2.0F;
        panelY = (sh - panelHeight()) / 2.0F;
        layout(panelX, panelY);
    }

    private void layout(float px, float py) {
        userX = px + FIELD_PAD;
        userY = py + 43.0F;
        passX = userX;
        passY = userY + FIELD_H + FIELD_GAP;
        confirmX = userX;
        confirmY = passY + FIELD_H + FIELD_GAP;
        buttonW = FIELD_W;
        buttonH = BUTTON_H;
        buttonX = userX;
        if (registerMode) {
            buttonY = confirmY + FIELD_H + 14.0F;
        } else {
            buttonY = passY + FIELD_H + 14.0F;
        }
        linkY = buttonY + 44.0F;
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        if (!replacing) {
            GuiModule.restoreScale();
        }
        super.onGuiClosed();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (restoring) {
            if (AuthManager.isLoggedIn()) {
                restoring = false;
                password = "";
                confirm = "";
                replacing = true;
                MoonScreen.openScreen();
                return;
            }
            if (!AuthManager.restorePending()) {
                restoring = false;
                String lateNotice = AuthManager.consumeNotice();
                if (lateNotice != null && !lateNotice.isEmpty()) {
                    fail(lateNotice);
                }
            }
        }
        appear.update();
        errorShake.update();
        buttonHover.update();
        linkHover.update();

        float alpha = appear.get();
        float sw = MoonScreen.width();
        float sh = MoonScreen.height();
        float panelH = panelHeight();

        MoonRender.setAlpha(1.0F);
        MoonRender.rect(0.0F, 0.0F, sw, sh, MoonRender.argb(0x07060C, 0.94F));
        MoonRender.gradientV(0.0F, 0.0F, sw, sh,
                MoonRender.argb(0x1A1038, 0.55F), MoonRender.argb(0x06040E, 0.85F));

        float shake = 0.0F;
        if (error && !errorShake.finished()) {
            float t = 1.0F - errorShake.get();
            shake = (float) Math.sin(t * Math.PI * 6.0F) * 4.0F * (1.0F - t);
        }
        float px = panelX + shake;
        float py = panelY + (1.0F - alpha) * 8.0F;

        // Square slab, same surface and rim as the category columns.
        MoonRender.setAlpha(alpha);
        MoonRender.rect(px, py, PANEL_W, panelH, MoonCategoryPanel.COLUMN_BG);
        MoonRender.outlineRect(px - 0.5F, py - 0.5F, PANEL_W + 1.0F, panelH + 1.0F,
                0.75F, MoonRender.PANEL_OUTLINE);

        MoonRender.stringBoldCenterX(MoonFonts.TITLE, "UwUtils",
                px + PANEL_W / 2.0F, py + 17.0F, 0xFFFFFFFF);
        MoonRender.rect(px + 8.0F, py + 31.0F, PANEL_W - 16.0F, 0.5F, MoonRender.WHITE_06);

        // Layout tracks the appear offset so hitboxes never drift from pixels.
        layout(px, py);

        drawField(userX, userY, "Username", username, focus == 0, false);
        drawField(passX, passY, "Password", password, focus == 1, true);
        if (registerMode) {
            drawField(confirmX, confirmY, "Confirm password", confirm, focus == 2, true);
        }

        boolean over = mouseX >= buttonX && mouseX <= buttonX + buttonW
                && mouseY >= buttonY && mouseY <= buttonY + buttonH;
        buttonHover.to(over && !loggingIn ? 1.0F : 0.0F);
        float hover = buttonHover.get();
        if (loggingIn || restoring) {
            MoonRender.rect(buttonX, buttonY, buttonW, buttonH, MoonRender.WELL_STRONG);
            MoonRender.outlineRect(buttonX - 0.5F, buttonY - 0.5F, buttonW + 1.0F, buttonH + 1.0F,
                    0.75F, MoonRender.WELL_BORDER);
            String busy = restoring ? "Restoring session..."
                    : (registerMode ? "Creating account..." : "Signing in...");
            MoonRender.stringCenterX(MoonFonts.SMALL, busy,
                    buttonX + buttonW / 2.0F, buttonY + buttonH / 2.0F, MoonRender.TEXT_MUTED);
        } else {
            MoonRender.rect(buttonX, buttonY, buttonW, buttonH, MoonScreen.accent());
            if (hover > 0.01F) {
                MoonRender.rect(buttonX, buttonY, buttonW, buttonH,
                        MoonRender.argb(0xFFFFFF, 0.12F * hover));
            }
            MoonRender.stringBoldCenterX(MoonFonts.BODY,
                    registerMode ? "Create account" : "Sign in",
                    buttonX + buttonW / 2.0F, buttonY + buttonH / 2.0F, 0xFFFFFFFF);
        }

        String line = status;
        int statusColor = error ? MoonRender.DANGER_TEXT : MoonRender.TEXT_MUTED;
        if (line == null || line.isEmpty()) {
            line = registerMode ? "Password: 10+ characters" : "";
            statusColor = MoonRender.TEXT_FAINT;
        }
        if (!line.isEmpty()) {
            MoonRender.stringCenterX(MoonFonts.TINY, MoonRender.trim(MoonFonts.TINY, line, FIELD_W - 8.0F),
                    px + PANEL_W / 2.0F, buttonY + 30.0F, statusColor);
        }

        boolean overLink = mouseX >= px + 8.0F && mouseX <= px + PANEL_W - 8.0F
                && mouseY >= linkY - 6.0F && mouseY <= linkY + 6.0F;
        linkHover.to(overLink && !loggingIn && !restoring ? 1.0F : 0.0F);
        int linkColor = loggingIn || restoring ? MoonRender.TEXT_FAINT
                : (linkHover.get() > 0.5F ? 0xFFFFFFFF : MoonRender.TEXT_MUTED);
        String link = registerMode ? "Have an account? Sign in" : "No account? Register";
        MoonRender.stringCenterX(MoonFonts.TINY, link,
                px + PANEL_W / 2.0F, linkY, linkColor);

        MoonRender.setAlpha(1.0F);
    }

    private void drawField(float fx, float fy, String label, String value, boolean focused, boolean masked) {
        MoonRender.rect(fx, fy, FIELD_W, FIELD_H, MoonRender.WELL);
        MoonRender.outlineRect(fx - 0.5F, fy - 0.5F, FIELD_W + 1.0F, FIELD_H + 1.0F,
                0.75F, focused ? MoonScreen.accent() : MoonRender.WELL_BORDER);
        String shown;
        if (value == null || value.isEmpty()) {
            shown = label;
        } else if (masked) {
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < value.length(); i++) {
                builder.append('*');
            }
            shown = builder.toString();
        } else {
            shown = value;
        }
        String caret = focused && (System.currentTimeMillis() / 500L) % 2L == 0L ? "|" : "";
        int color = value == null || value.isEmpty() ? MoonRender.TEXT_FAINT : 0xFFFFFFFF;
        MoonRender.stringCenter(MoonFonts.SMALL, MoonRender.trim(MoonFonts.SMALL, shown + caret, FIELD_W - 12.0F),
                fx + 6.0F, fy + FIELD_H / 2.0F, color);
    }

    private int focusCount() {
        return registerMode ? 3 : 2;
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (loggingIn || restoring) {
            return;
        }
        if (inside(mouseX, mouseY, userX, userY, FIELD_W, FIELD_H)) {
            focus = 0;
            return;
        }
        if (inside(mouseX, mouseY, passX, passY, FIELD_W, FIELD_H)) {
            focus = 1;
            return;
        }
        if (registerMode && inside(mouseX, mouseY, confirmX, confirmY, FIELD_W, FIELD_H)) {
            focus = 2;
            return;
        }
        if (inside(mouseX, mouseY, buttonX, buttonY, buttonW, buttonH)) {
            submit();
            return;
        }
        float panelH = panelHeight();
        float px = panelX;
        float py = panelY;
        if (mouseX >= px + 8.0F && mouseX <= px + PANEL_W - 8.0F
                && mouseY >= linkY - 6.0F && mouseY <= linkY + 6.0F) {
            toggleMode();
        }
    }

    private void toggleMode() {
        registerMode = !registerMode;
        if (focus >= focusCount()) {
            focus = 0;
        }
        status = "";
        error = false;
        confirm = "";
        float sw = MoonScreen.width();
        float sh = MoonScreen.height();
        panelY = (sh - panelHeight()) / 2.0F;
        layout(panelX, panelY);
        MoonSounds.play(MoonSounds.Kind.CLICK);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (loggingIn || restoring) {
            return;
        }
        if (keyCode == Keyboard.KEY_ESCAPE) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.thePlayer == null || mc.theWorld == null) {
                mc.displayGuiScreen(new xyz.uwutils.gui.UwUtilsMainMenu());
            } else {
                mc.displayGuiScreen(null);
            }
            return;
        }
        if (keyCode == Keyboard.KEY_TAB) {
            focus = (focus + 1) % focusCount();
            return;
        }
        if (keyCode == Keyboard.KEY_RETURN) {
            submit();
            return;
        }
        if (keyCode == Keyboard.KEY_BACK) {
            if (focus == 0) {
                if (!username.isEmpty()) {
                    username = username.substring(0, username.length() - 1);
                }
            } else if (focus == 1) {
                if (!password.isEmpty()) {
                    password = password.substring(0, password.length() - 1);
                }
            } else if (!confirm.isEmpty()) {
                confirm = confirm.substring(0, confirm.length() - 1);
            }
            return;
        }
        if (keyCode == Keyboard.KEY_V && (Keyboard.isKeyDown(Keyboard.KEY_LCONTROL)
                || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL))) {
            paste();
            return;
        }
        if (!ChatAllowedCharacters.isAllowedCharacter(typedChar)) {
            return;
        }
        if (focus == 0) {
            if (username.length() < USERNAME_MAX) {
                char c = Character.toLowerCase(typedChar);
                if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_') {
                    username += c;
                }
            }
        } else if (focus == 1) {
            if (password.length() < PASSWORD_MAX) {
                password += typedChar;
            }
        } else if (confirm.length() < PASSWORD_MAX) {
            confirm += typedChar;
        }
    }

    /** Fills the focused field from the OS clipboard, filtered to that field's rules. */
    private void paste() {
        String clip = GuiScreen.getClipboardString();
        if (clip == null || clip.isEmpty()) {
            return;
        }
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < clip.length(); i++) {
            char c = clip.charAt(i);
            if (c == '\r' || c == '\n' || c == '\t') {
                continue;
            }
            if (focus == 0) {
                char lower = Character.toLowerCase(c);
                if ((lower >= 'a' && lower <= 'z') || (lower >= '0' && lower <= '9') || lower == '_') {
                    clean.append(lower);
                }
            } else if (c >= ' ' && c < 127) {
                clean.append(c);
            }
        }
        if (clean.length() == 0) {
            return;
        }
        if (focus == 0) {
            int room = USERNAME_MAX - username.length();
            if (room > 0) {
                username += clean.substring(0, Math.min(clean.length(), room));
            }
        } else if (focus == 1) {
            int room = PASSWORD_MAX - password.length();
            if (room > 0) {
                password += clean.substring(0, Math.min(clean.length(), room));
            }
        } else {
            int room = PASSWORD_MAX - confirm.length();
            if (room > 0) {
                confirm += clean.substring(0, Math.min(clean.length(), room));
            }
        }
    }

    private void submit() {
        if (loggingIn) {
            return;
        }
        if (username.isEmpty() || password.isEmpty()) {
            fail("Enter username and password");
            return;
        }
        if (registerMode) {
            if (password.length() < 10) {
                fail("Password must be 10-128 characters");
                return;
            }
            if (!password.equals(confirm)) {
                fail("Passwords do not match");
                return;
            }
        }
        status = registerMode ? "Creating account..." : "Signing in...";
        error = false;
        loggingIn = true;
        final String user = username;
        final String pass = password;
        final boolean registering = registerMode;
        Thread worker = new Thread(() -> {
            final AuthManager.LoginResult result = registering
                    ? AuthManager.register(user, pass)
                    : AuthManager.login(user, pass);
            Minecraft.getMinecraft().addScheduledTask(() -> finishLogin(result));
        }, registering ? "UwUtils register" : "UwUtils login");
        worker.setDaemon(true);
        worker.start();
    }

    private void finishLogin(AuthManager.LoginResult result) {
        loggingIn = false;
        if (result.ok) {
            password = "";
            confirm = "";
            replacing = true;
            MoonScreen.openScreen();
            return;
        }
        fail(result.message);
    }

    private void fail(String message) {
        status = message == null ? "Login failed" : message;
        error = true;
        errorShake.snap(0.0F);
        errorShake.to(1.0F);
    }

    private static boolean inside(int mouseX, int mouseY, float x, float y, float width, float height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }
}
