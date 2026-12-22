package xyz.uwutils.module.render;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.opengl.GL11;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.module.setting.ButtonSetting;
import xyz.uwutils.module.setting.SliderSetting;
import xyz.uwutils.util.Theme;

import java.awt.Color;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Ribbon trails: records a point trail behind the player (and optionally other
 * players) and draws it as camera-facing quads that fade with age.
 */
public class TrailsModule extends Module {

    public static SliderSetting width, lifetime, minDistance;
    public static ButtonSetting otherPlayers, rainbow;

    private static final int MAX_POINTS = 512;
    private static final int MAX_TRACKS = 64;
    private static final double TELEPORT_RESET = 32.0;

    private static final class TrailPoint {
        final double x, y, z;
        final long time;

        TrailPoint(double x, double y, double z, long time) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.time = time;
        }
    }

    private static final class Track {
        final ArrayDeque<TrailPoint> points = new ArrayDeque<TrailPoint>();
        double lastX, lastY, lastZ;
        boolean hasLast;
    }

    private final Track own = new Track();
    private final Map<Integer, Track> others = new HashMap<Integer, Track>();
    private Object lastWorld;

    public TrailsModule(int key) {
        super("Trails", Category.render, key);
    }

    public void link() {
        width = (SliderSetting) ModuleManager.setting(this, "Width");
        lifetime = (SliderSetting) ModuleManager.setting(this, "Lifetime");
        minDistance = (SliderSetting) ModuleManager.setting(this, "Min distance");
        otherPlayers = (ButtonSetting) ModuleManager.setting(this, "Other players");
        rainbow = (ButtonSetting) ModuleManager.setting(this, "Rainbow");
    }

    @Override
    public void onDisable() {
        own.points.clear();
        own.hasLast = false;
        others.clear();
        lastWorld = null;
    }

    @Override
    public void onUpdate() {
        if (mc.thePlayer == null || mc.theWorld == null) {
            return;
        }
        if (lastWorld != mc.theWorld) {
            lastWorld = mc.theWorld;
            own.points.clear();
            own.hasLast = false;
            others.clear();
        }
        long now = System.currentTimeMillis();
        long life = (long) (lifetime.getInput() * 1000.0);
        double minDist = Math.max(0.02, minDistance.getInput());
        record(own, mc.thePlayer, now, life, minDist);
        trim(own, now, life);

        if (otherPlayers.isToggled()) {
            Set<Integer> alive = new HashSet<Integer>();
            for (EntityPlayer p : mc.theWorld.playerEntities) {
                if (p == mc.thePlayer || p == null) {
                    continue;
                }
                int id = p.getEntityId();
                alive.add(id);
                Track t = others.get(id);
                if (t == null) {
                    if (others.size() >= MAX_TRACKS) {
                        continue;
                    }
                    t = new Track();
                    others.put(id, t);
                }
                record(t, p, now, life, minDist);
                trim(t, now, life);
            }
            Iterator<Map.Entry<Integer, Track>> it = others.entrySet().iterator();
            while (it.hasNext()) {
                if (!alive.contains(it.next().getKey())) {
                    it.remove();
                }
            }
        } else if (!others.isEmpty()) {
            others.clear();
        }
    }

    private static void record(Track t, EntityPlayer p, long now, long life, double minDist) {
        if (t.hasLast) {
            double dx = p.posX - t.lastX, dy = p.posY - t.lastY, dz = p.posZ - t.lastZ;
            double moved = dx * dx + dy * dy + dz * dz;
            if (moved > TELEPORT_RESET * TELEPORT_RESET) {
                t.points.clear();
            } else if (moved < minDist * minDist) {
                return;
            }
        }
        t.lastX = p.posX;
        t.lastY = p.posY;
        t.lastZ = p.posZ;
        t.hasLast = true;
        t.points.addLast(new TrailPoint(p.posX, p.posY + 0.08, p.posZ, now));
        while (t.points.size() > MAX_POINTS) {
            t.points.removeFirst();
        }
    }

    private static void trim(Track t, long now, long life) {
        while (t.points.size() > 2) {
            Iterator<TrailPoint> it = t.points.iterator();
            TrailPoint first = it.next();
            TrailPoint second = it.next();
            if (now - first.time > life && now - second.time > life) {
                t.points.removeFirst();
            } else {
                break;
            }
        }
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent e) {
        if (mc.thePlayer == null || mc.theWorld == null) {
            return;
        }
        long now = System.currentTimeMillis();
        long life = Math.max(100L, (long) (lifetime.getInput() * 1000.0));
        float halfWidth = (float) Math.max(0.005, width.getInput() * 0.5);
        boolean rb = rainbow.isToggled();
        float partial = e.partialTicks;
        double cx = mc.getRenderManager().viewerPosX;
        double cy = mc.getRenderManager().viewerPosY;
        double cz = mc.getRenderManager().viewerPosZ;

        List<Track> tracks = new ArrayList<Track>();
        if (own.points.size() >= 2) {
            tracks.add(own);
        }
        for (Track t : others.values()) {
            if (t.points.size() >= 2) {
                tracks.add(t);
            }
        }
        if (tracks.isEmpty()) {
            return;
        }

        boolean textured = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GlStateManager.depthMask(false);

        Tessellator tess = Tessellator.getInstance();
        WorldRenderer wr = tess.getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);

        for (Track t : tracks) {
            TrailPoint prev = null;
            for (TrailPoint cur : t.points) {
                if (prev != null) {
                    long ageA = now - prev.time;
                    long ageB = now - cur.time;
                    if (ageA <= life && ageB <= life && ageA >= 0L && ageB >= 0L) {
                        double ax = prev.x - cx, ay = prev.y - cy, az = prev.z - cz;
                        double bx = cur.x - cx, by = cur.y - cy, bz = cur.z - cz;
                        double sx = bx - ax, sy = by - ay, sz = bz - az;
                        double mx = (ax + bx) * 0.5, my = (ay + by) * 0.5, mz = (az + bz) * 0.5;
                        // side = segment x (camera - midpoint); camera sits at the origin.
                        double nx = sy * (-mz) - sz * (-my);
                        double ny = sz * (-mx) - sx * (-mz);
                        double nz = sx * (-my) - sy * (-mx);
                        double nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
                        if (nl > 1.0e-6) {
                            double k = halfWidth / nl;
                            nx *= k;
                            ny *= k;
                            nz *= k;
                        } else {
                            nx = halfWidth;
                            ny = 0.0;
                            nz = 0.0;
                        }
                        float aA = (float) Math.max(0.0, Math.min(1.0, 1.0 - (double) ageA / (double) life));
                        float aB = (float) Math.max(0.0, Math.min(1.0, 1.0 - (double) ageB / (double) life));
                        aA *= 0.85f;
                        aB *= 0.85f;
                        int cA = rb ? rainbowColor(prev, now) : solidColor();
                        int cB = rb ? rainbowColor(cur, now) : solidColor();
                        float rA = ((cA >> 16) & 0xFF) / 255.0f, gA = ((cA >> 8) & 0xFF) / 255.0f, bA = (cA & 0xFF) / 255.0f;
                        float rB = ((cB >> 16) & 0xFF) / 255.0f, gB = ((cB >> 8) & 0xFF) / 255.0f, bB = (cB & 0xFF) / 255.0f;
                        // +side at prev, -side at prev, -side at cur, +side at cur
                        wr.pos(ax + nx, ay + ny, az + nz).color(rA, gA, bA, aA).endVertex();
                        wr.pos(ax - nx, ay - ny, az - nz).color(rA, gA, bA, aA).endVertex();
                        wr.pos(bx - nx, by - ny, bz - nz).color(rB, gB, bB, aB).endVertex();
                        wr.pos(bx + nx, by + ny, bz + nz).color(rB, gB, bB, aB).endVertex();
                    }
                }
                prev = cur;
            }
        }

        tess.draw();

        GlStateManager.depthMask(true);
        if (textured) GL11.glEnable(GL11.GL_TEXTURE_2D);
        if (!blend) GL11.glDisable(GL11.GL_BLEND);
        if (cull) GL11.glEnable(GL11.GL_CULL_FACE);
        if (!depth) GL11.glDisable(GL11.GL_DEPTH_TEST);
        GlStateManager.resetColor();
    }

    private static int solidColor() {
        return Theme.getRGB(0.0) & 0xFFFFFF;
    }

    private static int rainbowColor(TrailPoint p, long now) {
        double phase = p.x * 0.08 + p.z * 0.08 + p.y * 0.05 + now * 0.0006;
        float hue = (float) (phase - Math.floor(phase));
        return Color.HSBtoRGB(hue, 0.72f, 1.0f) & 0xFFFFFF;
    }
}
