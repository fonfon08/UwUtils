package xyz.uwutils.module.network;

import xyz.uwutils.client.BotCheck;
import xyz.uwutils.client.Chat;
import xyz.uwutils.client.Hypixel;
import xyz.uwutils.client.Overlay;
import xyz.uwutils.hook.Hooks;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.module.SettingsModule;
import xyz.uwutils.module.combat.AimAssistModule;
import xyz.uwutils.module.combat.AntiKnockbackModule;
import xyz.uwutils.module.combat.KillAuraModule;
import xyz.uwutils.module.setting.ButtonSetting;
import xyz.uwutils.module.setting.SliderSetting;
import xyz.uwutils.module.world.AntiBotModule;
import xyz.uwutils.util.MathUtils;
import xyz.uwutils.util.PacketUtils;
import xyz.uwutils.util.PlayerUtils;
import xyz.uwutils.util.Render3D;
import xyz.uwutils.util.RenderUtils;
import xyz.uwutils.util.RotationManager;
import xyz.uwutils.util.RotationUtils;
import xyz.uwutils.util.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.INetHandler;
import net.minecraft.network.Packet;
import net.minecraft.network.play.INetHandlerPlayClient;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.network.play.server.S06PacketUpdateHealth;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.network.play.server.S14PacketEntity;
import net.minecraft.network.play.server.S18PacketEntityTeleport;
import net.minecraft.network.play.server.S19PacketEntityStatus;
import net.minecraft.network.play.server.S22PacketMultiBlockChange;
import net.minecraft.network.play.server.S23PacketBlockChange;
import net.minecraft.network.play.server.S29PacketSoundEffect;
import net.minecraft.network.play.server.S2APacketParticles;
import net.minecraft.network.play.server.S3BPacketScoreboardObjective;
import net.minecraft.network.play.server.S3CPacketUpdateScore;
import net.minecraft.network.play.server.S3DPacketDisplayScoreboard;
import net.minecraft.network.play.server.S3EPacketTeams;
import net.minecraft.network.play.server.S40PacketDisconnect;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.opengl.GL11;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class BacktrackModule extends Module {
    public static BacktrackModule instance;
    public static SliderSetting mode, delay, distanceMin, distanceMax, cooldown, fov;
    public static SliderSetting mushMode, mushDelay, comboThreshold, lerpDivisor;
    public static ButtonSetting disableAdventure, disableWhileChasing, flushOnDamage, ignoreTeammates, showServerPosition, onlyHittable, onlyMovement,
            weaponOnly, stopOnLocalDamage;

    private static final TreeMap<Integer, List<Packet<?>>> held = new TreeMap<Integer, List<Packet<?>>>();
    private static final Object LOCK = new Object();
    private static int tick;
    private static volatile int delayTicks;
    public static volatile boolean holding;
    private static volatile boolean ready;
    public static volatile EntityLivingBase target;
    private static volatile Vec3 serverPos;
    public static volatile EntityLivingBase ghost;
    private static volatile Packet<?> processing;
    private static volatile long lastFlush;
    private static double minRange, maxRange, maxRangeSq, scanRangeSq;

    private static final int MUSH_NORMAL = 0;
    private static final int MUSH_EXPERIMENTAL = 1;
    private static final long MUSH_STALE_MS = 1500L;
    private static final long MUSH_REBIND_MS = 50L;
    private static final int MUSH_MAX_HELD = 1024;
    private static final double MUSH_FIXED = 1.0D / 32.0D;
    private static final float MUSH_FADE_IN = 0.25F;
    private static final float MUSH_FADE_OUT = 0.18F;
    private static final float MUSH_FILL_ALPHA = 0.22F;
    private static final float MUSH_LINE_ALPHA = 0.4902F;

    private static final Object MUSH_LOCK = new Object();
    private static final Deque<MushHeld> mushHeld = new ArrayDeque<MushHeld>();
    private static volatile EntityLivingBase mushTarget;
    private static int mushTargetId = Integer.MIN_VALUE;
    private static boolean mushBound;
    private static int mushLastStyle = -1;
    private static int mushComboId = Integer.MIN_VALUE;
    private static int mushHits;
    private static long mushLastAttack;
    private static long mushWindowBind;
    private static long mushLastRelease;
    private static double mushSrvX, mushSrvY, mushSrvZ;
    private static double mushLerpX, mushLerpY, mushLerpZ;
    private static double mushHalfW = 0.3D;
    private static double mushHeight = 1.8D;
    private static float mushFade;
    private static boolean mushHasPos;

    private static final class MushHeld {
        final Packet<?> packet;
        final long at;

        MushHeld(Packet<?> packet, long at) {
            this.packet = packet;
            this.at = at;
        }
    }

    public BacktrackModule(int key) {
        super("Backtrack", Category.network, key);
        instance = this;
        this.lite = true;
    }

    private static Minecraft mc() {
        return Minecraft.getMinecraft();
    }

    public void link() {
        mode = (SliderSetting) ModuleManager.setting(this, "Mode");
        delay = (SliderSetting) ModuleManager.setting(this, "Delay");
        mushMode = (SliderSetting) ModuleManager.setting(this, "Mush mode");
        mushDelay = (SliderSetting) ModuleManager.setting(this, "Mush delay");
        comboThreshold = (SliderSetting) ModuleManager.setting(this, "Combo threshold");
        lerpDivisor = (SliderSetting) ModuleManager.setting(this, "Lerp divisor");
        stopOnLocalDamage = (ButtonSetting) ModuleManager.setting(this, "Stop on local damage");
        distanceMin = (SliderSetting) ModuleManager.setting(this, "Distance (min)");
        distanceMax = (SliderSetting) ModuleManager.setting(this, "Distance (max)");
        cooldown = (SliderSetting) ModuleManager.setting(this, "Cooldown");
        fov = (SliderSetting) ModuleManager.setting(this, "FOV");
        disableAdventure = (ButtonSetting) ModuleManager.setting(this, "Disable adventure");
        disableWhileChasing = (ButtonSetting) ModuleManager.setting(this, "Disable while chasing");
        flushOnDamage = (ButtonSetting) ModuleManager.setting(this, "Flush on damage");
        ignoreTeammates = (ButtonSetting) ModuleManager.setting(this, "Ignore teammates");
        showServerPosition = (ButtonSetting) ModuleManager.setting(this, "Show server position");
        onlyHittable = (ButtonSetting) ModuleManager.setting(this, "Only hittable");
        onlyMovement = (ButtonSetting) ModuleManager.setting(this, "Only movement");
        weaponOnly = (ButtonSetting) ModuleManager.setting(this, "Weapon only");
        guiUpdate();
    }

    @Override
    public Entity getTarget() {
        return target;
    }

    private static boolean canStart() {
        if (FreezeModule.frozen || AntiKnockbackModule.delayUntil.get() != 0L) {
            return false;
        }
        return !cooldown.isNotDefault() || (double) Math.abs(System.currentTimeMillis() - lastFlush) > cooldown.getInput() * 1000.0 - 20.0;
    }

    private static boolean mushMode() {
        return mode != null && (int) mode.getInput() == 1;
    }

    private static void start() {
        if (mushMode()) {
            return;
        }
        delayTicks = Math.max(1, (int) delay.getInput() / 50);
        updateServerPos();
        holding = true;
        if (showServerPosition.isToggled()) {
            makeGhost(target);
        }
    }

    @Override
    public void onDisable() {
        flush();
    }

    @Override
    public String getInfo() {
        if (mushMode()) {
            return mushMode != null && (int) mushMode.getInput() == MUSH_EXPERIMENTAL ? "Mush A" : "Mush";
        }
        return delay.getDisplay(false);
    }

    private static boolean passesThrough(Packet<?> packet) {
        return packet instanceof S02PacketChat || packet instanceof S06PacketUpdateHealth || packet instanceof S14PacketEntity.S16PacketEntityLook
                || packet instanceof S19PacketEntityStatus || packet instanceof S22PacketMultiBlockChange || packet instanceof S23PacketBlockChange
                || packet instanceof S29PacketSoundEffect || packet instanceof S2APacketParticles || packet instanceof S3BPacketScoreboardObjective
                || packet instanceof S3CPacketUpdateScore || packet instanceof S3DPacketDisplayScoreboard || packet instanceof S3EPacketTeams;
    }

    public static void flush() {
        ArrayList<Packet<?>> list = null;
        synchronized (LOCK) {
            if (!held.isEmpty()) {
                int n = held.size();
                for (List<Packet<?>> packets : held.values()) {
                    if (packets.isEmpty()) continue;
                    if (list == null) {
                        list = new ArrayList<Packet<?>>();
                    }
                    list.addAll(packets);
                    packets.clear();
                }
                held.clear();
            }
            reset();
        }
        if (list != null) {
            process(list);
        }
        flushMush(true);
    }

    private static boolean valid(EntityLivingBase e) {
        if (onlyHittable.isToggled() && (double) e.hurtTime > SettingsModule.hittableHurtTime.getInput()) {
            return false;
        }
        return !disableWhileChasing.isToggled() || !PlayerUtils.awayFromPlayer(e);
    }

    @Override
    public void guiUpdate() {
        if (mode != null) {
            if (mushMode()) {
                // Flush a Delay-mode window that was still holding when the mode flipped.
                if (holding && !mushBound) {
                    flush();
                }
            } else {
                flushMush(true);
            }
        }
        SliderSetting.order(distanceMin, distanceMax);
        minRange = distanceMin.getInput();
        maxRange = distanceMax.getInput();
        double d = maxRange + 1.2;
        double d2 = maxRange + 2.5;
        maxRangeSq = d * d;
        scanRangeSq = d2 * d2;
    }

    private static void reset() {
        ready = false;
        holding = false;
        ghost = null;
        target = null;
        tick = 0;
        lastFlush = System.currentTimeMillis();
    }

    private static boolean targetValid() {
        Minecraft mc = mc();
        if (!Chat.inWorld() || mc.isSingleplayer()) {
            return false;
        }
        if (!(target != null && mc.theWorld.getEntityByID(target.getEntityId()) != null) || target.deathTime != 0) {
            return false;
        }
        if (mc.currentScreen != null && !Overlay.ownScreen()) {
            return false;
        }
        if (mc.thePlayer.capabilities.allowFlying || disableAdventure.isToggled() && PlayerUtils.isAdventure()) {
            return false;
        }
        return !weaponOnly.isToggled() || PlayerUtils.holdingWeapon();
    }

    private static void updateServerPos() {
        serverPos = new Vec3((double) target.serverPosX / 32.0, (double) target.serverPosY / 32.0, (double) target.serverPosZ / 32.0);
    }

    @Override
    public boolean onReceivePacket(Packet packet, INetHandler handler) {
        Minecraft mc = mc();
        try {
            if (packet == processing || packet == PacketUtils.reprocessing) {
                return true;
            }
            if (mushMode()) {
                return mushReceive(packet);
            }
            if (!(handler instanceof INetHandlerPlayClient) || !Chat.inWorld()) {
                if (holding) {
                    synchronized (LOCK) {
                        held.clear();
                        reset();
                    }
                }
                return true;
            }
            check:
            {
                if (holding) {
                    boolean flush = packet instanceof S08PacketPlayerPosLook || packet instanceof S40PacketDisconnect;
                    if (!flush && flushOnDamage.isToggled() && packet instanceof S12PacketEntityVelocity
                            && ((S12PacketEntityVelocity) packet).getEntityID() == mc.thePlayer.getEntityId()) {
                        flush = true;
                    }
                    if (!flush) break check;
                    flush();
                    return true;
                }
                if (!ready) {
                    return true;
                }
            }
            Vec3 pos = serverPos;
            double x = pos.xCoord;
            double y = pos.yCoord;
            double z = pos.zCoord;
            boolean moves = false;
            boolean teleport = false;
            if (packet instanceof S14PacketEntity.S15PacketEntityRelMove || packet instanceof S14PacketEntity.S17PacketEntityLookMove) {
                S14PacketEntity p = (S14PacketEntity) packet;
                Entity entity = p.getEntity(mc.theWorld);
                if (entity != null && target != null && entity.getEntityId() == target.getEntityId()) {
                    moves = true;
                    x += (double) p.func_149062_c() / 32.0;
                    y += (double) p.func_149061_d() / 32.0;
                    z += (double) p.func_149064_e() / 32.0;
                }
            } else if (packet instanceof S18PacketEntityTeleport) {
                S18PacketEntityTeleport p = (S18PacketEntityTeleport) packet;
                if (target != null && p.getEntityId() == target.getEntityId()) {
                    teleport = true;
                    moves = true;
                    x = (double) p.getX() / 32.0;
                    y = (double) p.getY() / 32.0;
                    z = (double) p.getZ() / 32.0;
                }
            }
            if (moves) {
                boolean flush = true;
                double distSq = mc.thePlayer.getDistanceSq(x, y, z);
                AxisAlignedBB box;
                AxisAlignedBB newBox;
                float[] rot;
                if (distSq <= maxRangeSq && !PlayerUtils.rayHits(target, newBox = (box = target.getEntityBoundingBox()).offset(x - target.posX, y - target.posY, z - target.posZ),
                        (rot = RotationUtils.toBox(target, newBox))[0], rot[1], minRange)) {
                    boolean inRange = PlayerUtils.rayHits(target, newBox, rot[0], rot[1], maxRange);
                    if (inRange) {
                        AxisAlignedBB oldBox = box.offset(pos.xCoord - target.posX, pos.yCoord - target.posY, pos.zCoord - target.posZ);
                        float[] oldRot = RotationUtils.toBox(target, oldBox);
                        double newDist = PlayerUtils.rayDistanceSq(target, newBox, rot[0], rot[1], maxRange);
                        double oldDist = PlayerUtils.rayDistanceSq(target, oldBox, oldRot[0], oldRot[1], maxRange + 2.0);
                        if (oldDist >= 0.0 && newDist > oldDist && (!teleport || newDist - oldDist < 64.0)) {
                            if (!holding && canStart()) {
                                start();
                            }
                            serverPos = new Vec3(x, y, z);
                            EntityLivingBase g = ghost;
                            if (g instanceof EntityOtherPlayerMP) {
                                g.setPositionAndRotation2(x, y, z, 0.0f, 0.0f, 3, teleport);
                            }
                            flush = false;
                        }
                    }
                }
                if (holding && flush) {
                    flush();
                    return true;
                }
            }
            if (holding && !(onlyMovement.isToggled() ? !moves : passesThrough(packet))) {
                hold(packet);
                return false;
            }
            return true;
        } catch (Throwable throwable) {
            return true;
        }
    }

    private static void hold(Packet<?> packet) {
        synchronized (LOCK) {
            int n = tick + delayTicks;
            List<Packet<?>> list = held.computeIfAbsent(n, k -> new ArrayList<Packet<?>>());
            list.add(packet);
        }
    }

    private static void process(List<Packet<?>> list) {
        if (list.isEmpty()) {
            return;
        }
        for (Packet<?> packet : list) {
            try {
                processing = packet;
                PacketUtils.reprocessing = processing;
                Hooks.onReceive(packet, mc().getNetHandler().getNetworkManager().getNetHandler());
            } catch (Throwable throwable) {
                // Packet reprocessing is best-effort; one malformed queued packet must not drop the rest.
            } finally {
                processing = null;
                PacketUtils.reprocessing = null;
            }
        }
    }

    private static void releaseDue() {
        ArrayList<Packet<?>> list = null;
        synchronized (LOCK) {
            if (!held.isEmpty()) {
                Map.Entry<Integer, List<Packet<?>>> entry;
                Iterator<Map.Entry<Integer, List<Packet<?>>>> it = held.entrySet().iterator();
                while (it.hasNext() && tick >= (entry = it.next()).getKey()) {
                    List<Packet<?>> packets = entry.getValue();
                    if (!packets.isEmpty()) {
                        if (list == null) {
                            list = new ArrayList<Packet<?>>();
                        }
                        list.addAll(packets);
                        packets.clear();
                    }
                    it.remove();
                }
            }
            ++tick;
        }
        if (list != null) {
            process(list);
        }
    }

    @Override
    public void guiButtonToggled(ButtonSetting b) {
        if (b == onlyMovement) {
            flush();
        } else if (b == showServerPosition) {
            if (!b.isToggled()) {
                ghost = null;
            } else if (holding) {
                makeGhost(target);
            }
        }
    }

    private static void renderGhost(EntityLivingBase e, float partialTicks) {
        RenderManager rm = mc().getRenderManager();
        double lx = e.lastTickPosX;
        double ly = e.lastTickPosY;
        double lz = e.lastTickPosZ;
        double x = lx + (e.posX - lx) * (double) partialTicks - rm.viewerPosX;
        double y = ly + (e.posY - ly) * (double) partialTicks - rm.viewerPosY;
        double z = lz + (e.posZ - lz) * (double) partialTicks - rm.viewerPosZ;
        AxisAlignedBB bb = e.getEntityBoundingBox().expand(0.1, 0.1, 0.1);
        AxisAlignedBB box = new AxisAlignedBB(bb.minX - e.posX + x, bb.minY - e.posY + y, bb.minZ - e.posZ + z, bb.maxX - e.posX + x, bb.maxY - e.posY + y, bb.maxZ - e.posZ + z);
        GL11.glBlendFunc(770, 771);
        GL11.glEnable(3042);
        GL11.glDisable(3553);
        int n = Theme.getRGB(0.0);
        float r = (float) (n >> 16 & 0xFF) / 255.0f;
        float g = (float) (n >> 8 & 0xFF) / 255.0f;
        float b = (float) (n & 0xFF) / 255.0f;
        Render3D.filledBox(box, r, g, b, 0.37f);
        RenderUtils.resetColor();
        GL11.glEnable(3553);
        GL11.glDisable(3042);
    }

    private static EntityLivingBase findTarget() {
        Minecraft mc = mc();
        if (KillAuraModule.hasTarget() && KillAuraModule.target.living && valid((EntityLivingBase) KillAuraModule.target.entity)) {
            return (EntityLivingBase) KillAuraModule.target.entity;
        }
        if (AimAssistModule.target != null && valid(AimAssistModule.target)) {
            return AimAssistModule.target;
        }
        double half = fov.getInput() / 2.0;
        double best = 999.0;
        EntityPlayer found = null;
        for (EntityPlayer p : mc.theWorld.playerEntities) {
            if (p == mc.thePlayer || p.deathTime != 0) continue;
            if (!valid(p)) continue;
            if (AntiBotModule.ignored(p)) continue;
            double d = mc.thePlayer.getDistanceSqToEntity(p);
            if (d > scanRangeSq) continue;
            double yaw = RotationUtils.absYawDifference(p, false);
            if (yaw > half) continue;
            if (PlayerUtils.isFriend(p)) continue;
            if (BotCheck.isBot(p)) continue;
            if (ignoreTeammates.isToggled() && Hypixel.sameTeam(p)) continue;
            if (best != 999.0 && !(yaw < best)) continue;
            best = yaw;
            found = p;
        }
        return found;
    }

    private static void makeGhost(EntityLivingBase e) {
        Minecraft mc = mc();
        EntityOtherPlayerMP copy = new EntityOtherPlayerMP(mc.theWorld, mc.thePlayer.getGameProfile());
        copy.copyLocationAndAnglesFrom(e);
        Vec3 pos = serverPos;
        copy.setPosition(pos.xCoord, pos.yCoord, pos.zCoord);
        copy.setPositionAndRotation2(pos.xCoord, pos.yCoord, pos.zCoord, e.rotationYaw, e.rotationPitch, 0, false);
        ghost = copy;
    }

    @Override
    public void onUpdate() {
        if (mushMode()) {
            mushTick();
            return;
        }
        EntityLivingBase e = findTarget();
        if (holding) {
            if (e != target || !targetValid()) {
                flush();
                return;
            }
            EntityLivingBase g = ghost;
            if (g instanceof EntityOtherPlayerMP) {
                g.prevPosX = g.lastTickPosX = g.posX;
                g.prevPosY = g.lastTickPosY = g.posY;
                g.prevPosZ = g.lastTickPosZ = g.posZ;
                g.onLivingUpdate();
            }
            releaseDue();
        } else {
            if (e != null) {
                target = e;
                updateServerPos();
            }
            ready = target != null && targetValid();
        }
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent e) {
        if (!Chat.inWorld()) {
            return;
        }
        if (mushMode()) {
            renderMushRecord();
            return;
        }
        EntityLivingBase g = ghost;
        if (g == null) {
            return;
        }
        renderGhost(g, e.partialTicks);
    }

    @Override
    public boolean onSendPacket(Packet<?> packet) {
        if (!mushMode() || !Chat.inWorld()) {
            return true;
        }
        if (!(packet instanceof C02PacketUseEntity)) {
            return true;
        }
        C02PacketUseEntity use = (C02PacketUseEntity) packet;
        if (use.getAction() != C02PacketUseEntity.Action.ATTACK) {
            return true;
        }
        Entity attacked = use.getEntityFromWorld(mc().theWorld);
        if (!(attacked instanceof EntityLivingBase) || attacked == mc().thePlayer
                || !attacked.isEntityAlive() || mc().thePlayer.isDead) {
            return true;
        }
        EntityLivingBase living = (EntityLivingBase) attacked;
        if (living instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer) living;
            if (PlayerUtils.isFriend(player) || ignoreTeammates.isToggled() && Hypixel.sameTeam(player)
                    || AntiBotModule.ignored(player) || BotCheck.isBot(player)) {
                return true;
            }
        }
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            int id = living.getEntityId();
            if (id == mushComboId) {
                ++mushHits;
            } else {
                mushComboId = id;
                mushHits = 1;
            }
            mushLastAttack = now;
            int threshold = Math.max(1, (int) Math.round(comboThreshold.getInput()));
            if (mushStyle() == MUSH_NORMAL && mushHits < threshold) {
                return true;
            }
            if (now - mushLastRelease < MUSH_REBIND_MS) {
                return true;
            }
            if (!mushBound || mushTargetId != id) {
                bindMush(living, now);
            }
        }
        return true;
    }

    @Override
    public void onPacketSent(Packet<?> packet) {
        if (mushMode() && Chat.inWorld() && packet instanceof C03PacketPlayer) {
            releaseAgedMush(System.currentTimeMillis());
        }
    }

    private static int mushStyle() {
        return mushMode == null ? MUSH_NORMAL : (int) mushMode.getInput();
    }

    private static long mushDelayMs() {
        double value = mushDelay == null ? 150.0D : mushDelay.getInput();
        return Math.max(10L, Math.min(1500L, Math.round(value)));
    }

    private static float mushLerpFactor() {
        double value = lerpDivisor == null ? 0.01D : lerpDivisor.getInput();
        return (float) Math.max(0.01D, Math.min(1.0D, value));
    }

    private static Vec3 mushServerPosition(Entity entity) {
        if (entity instanceof EntityOtherPlayerMP
                && (entity.serverPosX != 0 || entity.serverPosY != 0 || entity.serverPosZ != 0)) {
            return new Vec3(entity.serverPosX * MUSH_FIXED, entity.serverPosY * MUSH_FIXED,
                    entity.serverPosZ * MUSH_FIXED);
        }
        return new Vec3(entity.posX, entity.posY, entity.posZ);
    }

    private static void bindMush(EntityLivingBase entity, long now) {
        mushTarget = entity;
        mushTargetId = entity.getEntityId();
        mushBound = true;
        holding = true;
        target = entity;
        mushWindowBind = now;
        Vec3 pos = mushServerPosition(entity);
        mushSrvX = pos.xCoord;
        mushSrvY = pos.yCoord;
        mushSrvZ = pos.zCoord;
        mushLerpX = mushSrvX;
        mushLerpY = mushSrvY;
        mushLerpZ = mushSrvZ;
        AxisAlignedBB box = entity.getEntityBoundingBox();
        if (box != null) {
            mushHalfW = Math.max(0.1D, (box.maxX - box.minX) * 0.5D);
            mushHeight = Math.max(0.2D, box.maxY - box.minY);
        } else {
            mushHalfW = 0.3D;
            mushHeight = 1.8D;
        }
        mushHasPos = true;
    }

    private static ArrayList<Packet<?>> releaseMushLocked(boolean cooldown) {
        ArrayList<Packet<?>> list = null;
        if (!mushHeld.isEmpty()) {
            list = new ArrayList<Packet<?>>(mushHeld.size());
            for (MushHeld entry : mushHeld) {
                list.add(entry.packet);
            }
            mushHeld.clear();
        }
        if (mushBound) {
            mushBound = false;
            mushTarget = null;
            mushTargetId = Integer.MIN_VALUE;
            holding = false;
            target = null;
        }
        if (cooldown) {
            mushLastRelease = System.currentTimeMillis();
        }
        return list;
    }

    private static void flushMush(boolean cooldown) {
        ArrayList<Packet<?>> list;
        synchronized (LOCK) {
            list = releaseMushLocked(cooldown);
        }
        if (list != null) {
            process(list);
        }
    }

    private static void releaseAgedMush(long now) {
        ArrayList<Packet<?>> list = null;
        synchronized (LOCK) {
            if (!mushBound || mushStyle() != MUSH_EXPERIMENTAL) {
                return;
            }
            long delayMs = mushDelayMs();
            while (!mushHeld.isEmpty() && now - mushHeld.peekFirst().at >= delayMs) {
                if (list == null) {
                    list = new ArrayList<Packet<?>>();
                }
                list.add(mushHeld.removeFirst().packet);
            }
        }
        if (list != null) {
            process(list);
        }
    }

    private static boolean mushReset(Packet<?> packet) {
        if (packet instanceof S08PacketPlayerPosLook || packet instanceof S40PacketDisconnect) {
            return true;
        }
        return packet instanceof S06PacketUpdateHealth
                && ((S06PacketUpdateHealth) packet).getHealth() <= 0.0F;
    }

    private static boolean mushReceive(Packet<?> packet) {
        Minecraft mc = mc();
        if (!Chat.inWorld() || mc.thePlayer == null || mc.theWorld == null) {
            flushMush(false);
            return true;
        }
        // Teams drive the scoreboard; delaying them desyncs the tab list.
        if (packet instanceof S3EPacketTeams) {
            return true;
        }
        if (mushReset(packet)) {
            flushMush(false);
            return true;
        }
        long now = System.currentTimeMillis();
        releaseAgedMush(now);

        int style = mushStyle();
        boolean styleChanged;
        synchronized (LOCK) {
            styleChanged = mushLastStyle != -1 && mushLastStyle != style;
            mushLastStyle = style;
        }
        if (styleChanged) {
            flushMush(true);
            return true;
        }

        boolean hold = false;
        boolean flush = false;
        synchronized (LOCK) {
            if (!mushBound) {
                return true;
            }
            EntityLivingBase tracked = mushTarget;
            if (tracked == null || tracked.isDead || !tracked.isEntityAlive()
                    || tracked.worldObj != mc.theWorld
                    || now - mushLastAttack > MUSH_STALE_MS) {
                flush = true;
            } else if (packet instanceof S19PacketEntityStatus) {
                S19PacketEntityStatus status = (S19PacketEntityStatus) packet;
                Entity damaged = status.getEntity(mc.theWorld);
                int damagedId = damaged == null ? Integer.MIN_VALUE : damaged.getEntityId();
                if (status.getOpCode() == 2) {
                    if (style == MUSH_NORMAL && stopOnLocalDamage != null
                            && stopOnLocalDamage.isToggled()
                            && damagedId == mc.thePlayer.getEntityId()) {
                        flush = true;
                    } else if (damagedId == mushTargetId) {
                        // Damage confirmation is delivered immediately.
                        return true;
                    } else {
                        mushHeld.addLast(new MushHeld(packet, now));
                        hold = true;
                    }
                } else {
                    mushHeld.addLast(new MushHeld(packet, now));
                    hold = true;
                }
            } else {
                if (packet instanceof S18PacketEntityTeleport) {
                    S18PacketEntityTeleport teleport = (S18PacketEntityTeleport) packet;
                    if (teleport.getEntityId() == mushTargetId) {
                        mushSrvX = teleport.getX() * MUSH_FIXED;
                        mushSrvY = teleport.getY() * MUSH_FIXED;
                        mushSrvZ = teleport.getZ() * MUSH_FIXED;
                        stepMushLerpLocked();
                    }
                } else if (packet instanceof S14PacketEntity) {
                    S14PacketEntity relative = (S14PacketEntity) packet;
                    Entity entity = relative.getEntity(mc.theWorld);
                    if (entity != null && entity.getEntityId() == mushTargetId) {
                        mushSrvX += relative.func_149062_c() * MUSH_FIXED;
                        mushSrvY += relative.func_149061_d() * MUSH_FIXED;
                        mushSrvZ += relative.func_149064_e() * MUSH_FIXED;
                        stepMushLerpLocked();
                    }
                }
                long delayMs = mushDelayMs();
                boolean expired = style == MUSH_NORMAL && now - mushWindowBind > delayMs;
                if (expired || mushHeld.size() >= MUSH_MAX_HELD) {
                    flush = true;
                } else {
                    mushHeld.addLast(new MushHeld(packet, now));
                    hold = true;
                }
            }
        }
        if (flush) {
            flushMush(true);
            return true;
        }
        return !hold;
    }

    private static void mushTick() {
        Minecraft mc = mc();
        if (!Chat.inWorld() || mc.thePlayer == null || mc.theWorld == null) {
            flushMush(false);
            return;
        }
        long now = System.currentTimeMillis();
        releaseAgedMush(now);
        int style = mushStyle();
        boolean styleChanged;
        synchronized (LOCK) {
            styleChanged = mushLastStyle != -1 && mushLastStyle != style;
            mushLastStyle = style;
        }
        if (styleChanged) {
            flushMush(true);
            return;
        }
        ArrayList<Packet<?>> list = null;
        synchronized (LOCK) {
            if (mushComboId != Integer.MIN_VALUE && now - mushLastAttack > MUSH_STALE_MS) {
                mushComboId = Integer.MIN_VALUE;
                mushHits = 0;
                list = releaseMushLocked(true);
            } else if (mushBound) {
                EntityLivingBase tracked = mushTarget;
                boolean valid = tracked != null && !tracked.isDead && tracked.isEntityAlive()
                        && tracked.worldObj == mc.theWorld
                        && mc.theWorld.getEntityByID(mushTargetId) == tracked;
                if (!valid) {
                    list = releaseMushLocked(true);
                } else if (style == MUSH_NORMAL && now - mushWindowBind > mushDelayMs()) {
                    list = releaseMushLocked(true);
                }
            }
        }
        if (list != null) {
            process(list);
        }
    }

    private static void stepMushLerpLocked() {
        float factor = mushLerpFactor();
        mushLerpX += (mushSrvX - mushLerpX) * factor;
        mushLerpY += (mushSrvY - mushLerpY) * factor;
        mushLerpZ += (mushSrvZ - mushLerpZ) * factor;
    }

    private static void renderMushRecord() {
        double lx;
        double ly;
        double lz;
        double halfWidth;
        double height;
        float alpha;
        synchronized (LOCK) {
            float targetAlpha = mushBound ? 1.0F : 0.0F;
            mushFade += (targetAlpha - mushFade) * (mushBound ? MUSH_FADE_IN : MUSH_FADE_OUT);
            if (showServerPosition == null || !showServerPosition.isToggled()) {
                mushFade = 0.0F;
                return;
            }
            if (!mushHasPos || mushFade <= 0.005F) {
                if (!mushBound) {
                    mushFade = 0.0F;
                }
                return;
            }
            if (mushBound) {
                stepMushLerpLocked();
            }
            lx = mushLerpX;
            ly = mushLerpY;
            lz = mushLerpZ;
            halfWidth = mushHalfW;
            height = mushHeight;
            alpha = Math.max(0.0F, Math.min(1.0F, mushFade));
        }
        RenderManager rm = mc().getRenderManager();
        AxisAlignedBB box = new AxisAlignedBB(
                lx - halfWidth - rm.viewerPosX, ly - rm.viewerPosY, lz - halfWidth - rm.viewerPosZ,
                lx + halfWidth - rm.viewerPosX, ly + height - rm.viewerPosY, lz + halfWidth - rm.viewerPosZ);
        int rgb = Theme.getRGB(0.0);
        float r = (float) (rgb >> 16 & 0xFF) / 255.0F;
        float g = (float) (rgb >> 8 & 0xFF) / 255.0F;
        float b = (float) (rgb & 0xFF) / 255.0F;
        GL11.glBlendFunc(770, 771);
        GL11.glEnable(3042);
        GL11.glDisable(3553);
        GL11.glEnable(2929);
        GL11.glDepthMask(false);
        Render3D.filledBox(box, r, g, b, MUSH_FILL_ALPHA * alpha);
        GL11.glColor4f(r, g, b, MUSH_LINE_ALPHA * alpha);
        GL11.glEnable(2848);
        GL11.glLineWidth(1.5F);
        RenderGlobal.drawSelectionBoundingBox(box);
        GL11.glDisable(2848);
        RenderUtils.resetColor();
        GL11.glDepthMask(true);
        GL11.glEnable(3553);
        GL11.glDisable(3042);
    }
}
