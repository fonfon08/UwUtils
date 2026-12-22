package xyz.uwutils.notification;

import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.util.MathHelper;
import org.lwjgl.opengl.GL11;
import xyz.uwutils.gui.font.FontManager;
import xyz.uwutils.gui.moon.MoonRender;
import net.minecraft.client.Minecraft;
import xyz.uwutils.util.render.LockedResolution;
import xyz.uwutils.util.render.OGLUtils;
import xyz.uwutils.util.render.RenderingUtils;
import xyz.uwutils.util.render.Translate;

public final class Notification {

    private final String title;
    private final String body;
    private final Translate translate;
    private final float width;
    private final float height;
    private final long duration;
    private final int color;
    private final long createdAt;
    private boolean dead;

    public Notification(String title, String body, long duration, NotificationType type) {
        FontManager.ensureInit();
        this.title = title;
        this.body = body;
        if (body != null)
            this.width = Math.max(FontManager.FR.getWidth(title), FontManager.SMALL_FR.getWidth(body)) + 22.0F;
        else
            this.width = FontManager.FR.getWidth(title) + 22.0F;

        this.height = 30.0F;
        if (Minecraft.getMinecraft().currentScreen == null) {
            LockedResolution lr = RenderingUtils.getLockedResolution();
            this.translate = new Translate(lr.getWidth(), lr.getHeight() - height - 2);
        } else {
            ScaledResolution sr = RenderingUtils.getScaledResolution();
            this.translate = new Translate(sr.getScaledWidth(), sr.getScaledHeight() - height - 2);
        }
        this.duration = duration;
        this.color = type.getColor();
        this.createdAt = System.currentTimeMillis();
    }

    public Notification(String title, String body, NotificationType type) {
        this(title, body, (title.length() + body.length()) * 40L, type);
    }

    public Notification(String title, NotificationType type) {
        this(title, null, title.length() * 40L, type);
    }

    public Notification(String title, long duration, NotificationType type) {
        this(title, null, duration, type);
    }

    public void render(LockedResolution lockedResolution, ScaledResolution scaledResolution, int index, int yOffset) {
        final int width;
        final int height;
        if (lockedResolution != null) {
            width = lockedResolution.getWidth();
            height = lockedResolution.getHeight();
        } else {
            width = scaledResolution.getScaledWidth();
            height = scaledResolution.getScaledHeight();
        }

        float notificationY = height - ((this.height + 2) * index) - yOffset;
        float notificationX = width - this.width;

        long now = System.currentTimeMillis();
        if (now - createdAt >= duration)
            translate.animate(width, notificationY);
        else
            translate.animate(notificationX, notificationY);

        float x = (float) translate.getX();
        float y = (float) translate.getY();

        if (x >= width) {
            this.dead = true;
            return;
        }

        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        if (lockedResolution != null) {
            OGLUtils.startScissorBox(lockedResolution, (int) x, (int) y,
                    MathHelper.ceiling_float_int(this.width), (int) this.height);
        } else {
            OGLUtils.startScissorBox(scaledResolution, (int) x, (int) y,
                    MathHelper.ceiling_float_int(this.width), (int) this.height);
        }

        float progress = Math.max(0.0F, Math.min(1.0F,
                (now - createdAt) / (float) Math.max(1L, duration)));
        float textX = notificationX + 10.0F;

        MoonRender.rounded(notificationX + 1.0F, y + 1.5F, this.width, this.height, 7.0F, 0x4A050310);
        MoonRender.roundedGradient(notificationX, y, this.width, this.height, 7.0F,
                0xF21A1330, 0xF2100A22);
        MoonRender.roundedOutline(notificationX - 0.5F, y - 0.5F,
                this.width + 1.0F, this.height + 1.0F, 7.5F, 0.75F,
                MoonRender.argb(color, 0.34F));

        MoonRender.rounded(notificationX + 4.0F, y + 7.0F, 2.2F, this.height - 15.0F,
                1.1F, color);

        if (body != null && body.length() > 0) {
            FontManager.MEDIUM_FR.drawStringWithShadow(title, textX, y + 4.0F, 0xFFF4EEFF);
            FontManager.SMALL_FR.drawStringWithShadow(body, textX, y + 15.5F, 0xFFB7A9CE);
        } else {
            float titleHeight = FontManager.MEDIUM_FR.getHeight(title);
            FontManager.MEDIUM_FR.drawStringWithShadow(title, textX,
                    y + (this.height - titleHeight) / 2.0F - 1.5F, 0xFFF4EEFF);
        }

        float trackX = notificationX + 10.0F;
        float trackW = Math.max(1.0F, this.width - 20.0F);
        float trackY = y + this.height - 4.75F;
        MoonRender.rounded(trackX, trackY, trackW, 1.7F, 0.85F, 0x38E6D9FF);

        if (progress > 0.005F) {
            MoonRender.rounded(trackX, trackY, Math.max(1.7F, trackW * progress), 1.7F, 0.85F,
                    MoonRender.mix(color, 0xFFFFFFFF, 0.18F));
        }

        GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }

    public boolean isDead() {
        return dead;
    }

}
