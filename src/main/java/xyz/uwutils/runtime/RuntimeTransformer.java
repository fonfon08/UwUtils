package xyz.uwutils.runtime;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.NetworkManager;
import net.minecraft.util.MovementInputFromOptions;
import net.minecraft.world.World;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Runtime equivalent of the twelve behavior mixins. Applied after the game
 * has started through JVMTI redefine, so every hook mirrors the mixin's
 * injection point against the SRG-remapped 1.8.9 classes.
 */
final class RuntimeTransformer {
    private static final String HOOKS = "xyz/uwutils/hook/Hooks";
    private static final String STATE = "xyz/uwutils/runtime/RuntimeHooks";

    private interface Rule {
        void apply(ClassNode node);
    }

    private static final class Target {
        final String srgName;
        final Rule rule;

        Target(String srgName, Rule rule) {
            this.srgName = srgName;
            this.rule = rule;
        }
    }

    /** Targets not yet loaded when injection ran; transformed on class load. */
    private static final Map<String, Rule> PENDING = new ConcurrentHashMap<String, Rule>();

    private RuntimeTransformer() {
    }

    static void applyAll() {
        List<Target> targets = new ArrayList<Target>();
        targets.add(new Target("net/minecraft/entity/Entity", new Rule() {
            @Override
            public void apply(ClassNode node) {
                transformEntity(node);
            }
        }));
        targets.add(new Target("net/minecraft/entity/EntityLivingBase", new Rule() {
            @Override
            public void apply(ClassNode node) {
                transformEntityLivingBase(node);
            }
        }));
        targets.add(new Target("net/minecraft/entity/player/EntityPlayer", new Rule() {
            @Override
            public void apply(ClassNode node) {
                transformEntityPlayer(node);
            }
        }));
        targets.add(new Target("net/minecraft/client/entity/EntityPlayerSP", new Rule() {
            @Override
            public void apply(ClassNode node) {
                transformEntityPlayerSP(node);
            }
        }));
        targets.add(new Target("net/minecraft/client/renderer/EntityRenderer", new Rule() {
            @Override
            public void apply(ClassNode node) {
                transformEntityRenderer(node);
            }
        }));
        targets.add(new Target("net/minecraft/client/gui/FontRenderer", new Rule() {
            @Override
            public void apply(ClassNode node) {
                transformFontRenderer(node);
            }
        }));
        targets.add(new Target("net/minecraft/client/renderer/ItemRenderer", new Rule() {
            @Override
            public void apply(ClassNode node) {
                transformItemRenderer(node);
            }
        }));
        targets.add(new Target("net/minecraft/client/Minecraft", new Rule() {
            @Override
            public void apply(ClassNode node) {
                transformMinecraft(node);
            }
        }));
        targets.add(new Target("net/minecraft/util/MovementInputFromOptions", new Rule() {
            @Override
            public void apply(ClassNode node) {
                transformMovementInput(node);
            }
        }));
        targets.add(new Target("net/minecraft/network/NetworkManager", new Rule() {
            @Override
            public void apply(ClassNode node) {
                transformNetworkManager(node);
            }
        }));
        targets.add(new Target("net/minecraft/client/renderer/entity/RendererLivingEntity",
                new Rule() {
            @Override
            public void apply(ClassNode node) {
                transformRendererLivingEntity(node);
            }
        }));
        targets.add(new Target("net/minecraft/client/renderer/entity/RenderPlayer",
                new Rule() {
            @Override
            public void apply(ClassNode node) {
                transformRenderPlayer(node);
            }
        }));
        if ("cmpack".equals(Mappings.namespace())) {
            // CMPack moves scoreboard drawing into its HUD element aH.w(FF)V
            // and has no GuiIngame.renderScoreboard(ScoreObjective, ScaledResolution).
            targets.add(new Target("aH", new Rule() {
                @Override
                public void apply(ClassNode node) {
                    transformCmpackScoreboard(node);
                }
            }));
        } else {
            targets.add(new Target("net/minecraft/client/gui/GuiIngame", new Rule() {
                @Override
                public void apply(ClassNode node) {
                    transformGuiIngame(node);
                }
            }));
        }
        if (RuntimeDriver.enabled()) {
            Rule driverOnly = new Rule() {
                @Override
                public void apply(ClassNode node) {
                }
            };
            targets.add(new Target("net/minecraft/client/gui/GuiScreen", driverOnly));
            targets.add(new Target("net/minecraft/client/renderer/RenderGlobal", driverOnly));
            targets.add(new Target("net/minecraft/client/network/NetHandlerPlayClient", driverOnly));
            targets.add(new Target("net/minecraft/world/World", driverOnly));
        }

        ClassLoader gameLoader = Minecraft.class.getClassLoader();
        Mappings table = Mappings.get();
        for (int i = 0; i < targets.size(); i++) {
            Target target = targets.get(i);
            applyOrDefer(target, table, gameLoader);
        }
        if (!PENDING.isEmpty()) {
            if (NativeBridge.enableLoadHookSafe(gameLoader, RuntimeTransformer.class)) {
                RuntimeLog.info("deferred " + PENDING.size()
                        + " class(es) to the persistent ClassFileLoadHook");
            } else {
                RuntimeLog.info("could not enable the ClassFileLoadHook for "
                        + PENDING.size() + " deferred class(es)");
            }
        }
    }

    private static void applyOrDefer(Target target, Mappings table,
            ClassLoader gameLoader) {
        String runtimeName = table != null ? table.runtimeClass(target.srgName)
                : target.srgName;
        // JVMTI lookup reaches classes already defined by Lunar's Genesis
        // loader, whose loadClass() refuses named lookups for game classes.
        // The forName fallback covers the Forge/vanilla loaders.
        Class<?> resolved = NativeBridge.findLoadedClassSafe(runtimeName);
        if (resolved == null) {
            try {
                resolved = Class.forName(runtimeName.replace('/', '.'), false,
                        gameLoader);
            } catch (Throwable throwable) {
                resolved = null;
            }
        }
        if (resolved == null) {
            PENDING.put(target.srgName, target.rule);
            RuntimeLog.info("deferred " + runtimeName
                    + " until class load (" + NativeBridge.lastNativeError() + ")");
            return;
        }
        apply(resolved, target.rule);
    }

    /**
     * Entry point for the native ClassFileLoadHook. Called on the loading
     * thread with runtime-namespace bytes for a game class. Returns null when
     * the class is not a pending target (hook leaves it untouched).
     */
    public static synchronized byte[] transformOnLoad(String runtimeName,
            byte[] original) {
        if (runtimeName == null || original == null) {
            return null;
        }
        try {
            Mappings table = Mappings.get();
            String srgName = table != null ? table.srgClass(runtimeName) : runtimeName;
            if (!PENDING.containsKey(srgName)) {
                return null;
            }
            ClassNode node = new ClassNode();
            new ClassReader(original).accept(node, ClassReader.SKIP_FRAMES);
            if (table != null) {
                table.toSrg(node);
            }
            Rule rule = PENDING.remove(node.name);
            if (rule == null) {
                return null;
            }
            if (table != null && RuntimeDriver.enabled()) {
                RuntimeDriver.apply(node);
            }
            rule.apply(node);
            if (table != null) {
                table.toRuntime(node);
            }
            byte[] transformed = write(node);
            RuntimeLog.info("transformed " + runtimeName
                    + " on class load (" + transformed.length + " bytes)");
            return transformed;
        } catch (Throwable throwable) {
            RuntimeLog.failure("transform on load " + runtimeName, throwable);
            return null;
        }
    }

    private static void apply(Class<?> target, Rule rule) {
        String name = target.getName();
        try {
            byte[] original = NativeBridge.gcb(target);
            if (original == null) {
                RuntimeLog.info("gcb returned no bytes for " + name
                        + " (" + NativeBridge.lastNativeError() + ")");
                return;
            }
            ClassNode node = new ClassNode();
            new ClassReader(original).accept(node, ClassReader.SKIP_FRAMES);
            Mappings table = Mappings.get();
            if (table != null) {
                table.toSrg(node);
            }
            if (table != null && RuntimeDriver.enabled()) {
                RuntimeDriver.apply(node);
            }
            rule.apply(node);
            if (table != null) {
                table.toRuntime(node);
            }
            byte[] transformed = write(node);
            int result = NativeBridge.scb(target, transformed);
            if (result == 0) {
                RuntimeLog.info("redefined " + name + " (" + transformed.length + " bytes)");
            } else {
                RuntimeLog.info("scb failed for " + name + " error=" + result
                        + " (" + NativeBridge.lastNativeError() + ")");
            }
        } catch (Throwable throwable) {
            RuntimeLog.failure("transform " + name, throwable);
        }
    }

    private static byte[] write(final ClassNode node) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected String getCommonSuperClass(String type1, String type2) {
                return commonSuperClass(type1, type2, node);
            }
        };
        node.accept(writer);
        return writer.toByteArray();
    }

    /** Class header facts resolved without defining the class. */
    private static final class TypeInfo {
        final String name;
        final String superName;
        final List<String> interfaces;
        final boolean isInterface;

        TypeInfo(String name, String superName, List<String> interfaces,
                boolean isInterface) {
            this.name = name;
            this.superName = superName;
            this.interfaces = interfaces;
            this.isInterface = isInterface;
        }
    }

    private static final Map<String, TypeInfo> TYPE_CACHE =
            new ConcurrentHashMap<String, TypeInfo>();

    /**
     * Header lookup for frame merging. The class being transformed is never
     * passed to Class.forName: during a ClassFileLoadHook it is still being
     * defined, so asking the loader for it would re-enter defineClass.
     */
    private static TypeInfo typeInfo(String internalName, ClassNode self) {
        if (internalName == null) {
            return null;
        }
        if (self != null && internalName.equals(self.name)) {
            List<String> interfaces = new ArrayList<String>();
            if (self.interfaces != null) {
                interfaces.addAll(self.interfaces);
            }
            return new TypeInfo(self.name, self.superName, interfaces,
                    (self.access & Opcodes.ACC_INTERFACE) != 0);
        }
        String key = Mappings.namespace() + '|' + internalName;
        TypeInfo cached = TYPE_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        TypeInfo info = readTypeInfo(internalName);
        if (info != null) {
            TYPE_CACHE.put(key, info);
        }
        return info;
    }

    private static TypeInfo readTypeInfo(String internalName) {
        ClassLoader loader = Minecraft.class.getClassLoader();
        // Resource bytes first: parsing a header never defines a class, so
        // frame computation cannot trigger class loading through the hook.
        InputStream stream = null;
        try {
            stream = loader != null
                    ? loader.getResourceAsStream(internalName + ".class") : null;
            if (stream == null) {
                stream = ClassLoader.getSystemResourceAsStream(
                        internalName + ".class");
            }
            if (stream != null) {
                ClassReader reader = new ClassReader(stream);
                List<String> interfaces = new ArrayList<String>();
                String[] raw = reader.getInterfaces();
                if (raw != null) {
                    for (int i = 0; i < raw.length; ++i) {
                        interfaces.add(raw[i]);
                    }
                }
                // Lunar's loader can serve official-namespace bytes for a
                // named resource path; their class header carries notch names
                // (Entity -> pk, TileEntity -> akw) that the live loader
                // cannot resolve, so a frame merge built from them fails
                // redefine verification. Fall through to live reflection
                // for those, which reports the named hierarchy.
                if (internalName.equals(reader.getClassName())) {
                    return new TypeInfo(reader.getClassName(),
                            reader.getSuperName(), interfaces,
                            (reader.getAccess() & Opcodes.ACC_INTERFACE) != 0);
                }
            }
        } catch (Throwable ignored) {
            // Fall through to reflection for loaders that hide resources.
        } finally {
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException ignored) {
                    // best effort
                }
            }
        }
        try {
            Class<?> loaded = Class.forName(internalName.replace('/', '.'),
                    false, loader);
            Class<?> superClass = loaded.getSuperclass();
            Class<?>[] raw = loaded.getInterfaces();
            List<String> interfaces = new ArrayList<String>();
            for (int i = 0; i < raw.length; ++i) {
                interfaces.add(raw[i].getName().replace('.', '/'));
            }
            return new TypeInfo(loaded.getName().replace('.', '/'),
                    superClass == null ? null
                            : superClass.getName().replace('.', '/'),
                    interfaces, loaded.isInterface());
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String commonSuperClass(String type1, String type2,
            ClassNode self) {
        if (type1.equals(type2)) {
            return type1;
        }
        TypeInfo first = typeInfo(type1, self);
        TypeInfo second = typeInfo(type2, self);
        if (first == null || second == null) {
            return "java/lang/Object";
        }
        if (first.isInterface || second.isInterface) {
            if (isSubtype(second, type1, self)) {
                return type1;
            }
            if (isSubtype(first, type2, self)) {
                return type2;
            }
            return "java/lang/Object";
        }
        TypeInfo current = first;
        int guard = 0;
        while (current != null && !isSubtype(second, current.name, self)) {
            if (current.superName == null || ++guard > 64) {
                return "java/lang/Object";
            }
            current = typeInfo(current.superName, self);
        }
        return current == null ? "java/lang/Object" : current.name;
    }

    private static boolean isSubtype(TypeInfo info, String target,
            ClassNode self) {
        return isSubtype(info, target, self, 0,
                new java.util.HashSet<String>());
    }

    private static boolean isSubtype(TypeInfo info, String target,
            ClassNode self, int depth, java.util.Set<String> visited) {
        if (info == null || depth > 64 || !visited.add(info.name)) {
            return false;
        }
        if (info.name.equals(target)) {
            return true;
        }
        if (info.superName != null) {
            if (info.superName.equals(target)) {
                return true;
            }
            if (isSubtype(typeInfo(info.superName, self), target, self,
                    depth + 1, visited)) {
                return true;
            }
        }
        for (int i = 0; i < info.interfaces.size(); ++i) {
            String iface = info.interfaces.get(i);
            if (iface.equals(target)) {
                return true;
            }
            if (isSubtype(typeInfo(iface, self), target, self, depth + 1,
                    visited)) {
                return true;
            }
        }
        return false;
    }

    private static void transformEntity(ClassNode node) {
        MethodNode moveEntity = method(node, "func_70091_d", "(DDD)V");
        moveEntity.instructions.insert(list(
                new VarInsnNode(Opcodes.ALOAD, 0),
                new VarInsnNode(Opcodes.DLOAD, 1),
                invokeStatic(HOOKS, "mushDisplacement", "(Lnet/minecraft/entity/Entity;D)D"),
                new VarInsnNode(Opcodes.DSTORE, 1),
                new VarInsnNode(Opcodes.ALOAD, 0),
                new VarInsnNode(Opcodes.DLOAD, 5),
                invokeStatic(HOOKS, "mushDisplacement", "(Lnet/minecraft/entity/Entity;D)D"),
                new VarInsnNode(Opcodes.DSTORE, 5)));
        VarInsnNode edgeStore = null;
        for (AbstractInsnNode insn : moveEntity.instructions.toArray()) {
            if (insn.getOpcode() == Opcodes.ISTORE && ((VarInsnNode) insn).var == 19) {
                edgeStore = (VarInsnNode) insn;
                break;
            }
        }
        require(edgeStore != null, "Entity.moveEntity istore 19 not found");
        moveEntity.instructions.insert(edgeStore, list(
                new VarInsnNode(Opcodes.ALOAD, 0),
                invokeStatic(HOOKS, "stopOnEdge", "(Lnet/minecraft/entity/Entity;)Z"),
                new VarInsnNode(Opcodes.ISTORE, 19)));

        MethodNode moveFlying = method(node, "func_70060_a", "(FFF)V");
        int yawRedirects = 0;
        for (AbstractInsnNode insn : moveFlying.instructions.toArray()) {
            if (insn instanceof FieldInsnNode) {
                FieldInsnNode field = (FieldInsnNode) insn;
                if (field.getOpcode() == Opcodes.GETFIELD
                        && field.owner.equals("net/minecraft/entity/Entity")
                        && field.name.equals("field_70177_z")
                        && field.desc.equals("F")) {
                    replace(moveFlying.instructions, field,
                            invokeStatic(HOOKS, "getMovementYaw", "(Lnet/minecraft/entity/Entity;)F"));
                    ++yawRedirects;
                }
            }
        }
        require(yawRedirects == 2, "Entity.moveFlying yaw redirects=" + yawRedirects);
    }

    private static void transformEntityLivingBase(ClassNode node) {
        MethodNode jump = method(node, "func_70664_aZ", "()V");
        LabelNode proceed = new LabelNode();
        jump.instructions.insert(list(
                new VarInsnNode(Opcodes.ALOAD, 0),
                invokeStatic(HOOKS, "onJump", "(Lnet/minecraft/entity/EntityLivingBase;)Z"),
                new JumpInsnNode(Opcodes.IFEQ, proceed),
                new InsnNode(Opcodes.RETURN),
                proceed));
    }

    private static void transformEntityPlayer(ClassNode node) {
        replaceBody(method(node, "func_70632_aY", "()Z"), list(
                new VarInsnNode(Opcodes.ALOAD, 0),
                invokeStatic(HOOKS, "isBlocking", "(Lnet/minecraft/entity/player/EntityPlayer;)Z"),
                new InsnNode(Opcodes.IRETURN)));

        replaceBody(method(node, "func_71052_bv", "()I"), list(
                new VarInsnNode(Opcodes.ALOAD, 0),
                new VarInsnNode(Opcodes.ALOAD, 0),
                getField(Opcodes.GETFIELD, "net/minecraft/entity/player/EntityPlayer", "field_71072_f", "I"),
                invokeStatic(HOOKS, "getItemInUseCount", "(Lnet/minecraft/entity/player/EntityPlayer;I)I"),
                new InsnNode(Opcodes.IRETURN)));

        MethodNode attack = method(node, "func_71059_n", "(Lnet/minecraft/entity/Entity;)V");
        attack.instructions.insert(list(
                new VarInsnNode(Opcodes.ALOAD, 1),
                getField(Opcodes.PUTSTATIC, STATE, "attackTarget", "Lnet/minecraft/entity/Entity;")));
        int motionX = 0;
        int motionZ = 0;
        int sprint = 0;
        for (AbstractInsnNode insn : attack.instructions.toArray()) {
            if (insn instanceof FieldInsnNode) {
                FieldInsnNode field = (FieldInsnNode) insn;
                if (field.getOpcode() == Opcodes.PUTFIELD
                        && field.owner.equals("net/minecraft/entity/player/EntityPlayer")
                        && field.desc.equals("D")) {
                    if (field.name.equals("field_70159_w") && motionX == 0) {
                        replace(attack.instructions, field,
                                new InsnNode(Opcodes.POP2),
                                new InsnNode(Opcodes.POP));
                        ++motionX;
                    } else if (field.name.equals("field_70179_y") && motionZ == 0) {
                        replace(attack.instructions, field,
                                new InsnNode(Opcodes.POP2),
                                new InsnNode(Opcodes.POP));
                        ++motionZ;
                    }
                }
            } else if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKEVIRTUAL
                        && call.owner.equals("net/minecraft/entity/player/EntityPlayer")
                        && call.name.equals("func_70031_b")
                        && call.desc.equals("(Z)V")) {
                    replace(attack.instructions, call,
                            new InsnNode(Opcodes.POP2),
                            getField(Opcodes.GETSTATIC, STATE, "attackTarget", "Lnet/minecraft/entity/Entity;"),
                            invokeStatic(HOOKS, "onAttackSlowdown", "(Lnet/minecraft/entity/Entity;)V"));
                    ++sprint;
                }
            }
        }
        require(motionX == 1 && motionZ == 1 && sprint == 1,
                "EntityPlayer.attack redirects=" + motionX + "/" + motionZ + "/" + sprint);
    }

    private static void transformEntityPlayerSP(ClassNode node) {
        MethodNode onUpdate = method(node, "func_70071_h_", "()V");
        int onUpdateHooks = 0;
        for (AbstractInsnNode insn : onUpdate.instructions.toArray()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if ((call.getOpcode() == Opcodes.INVOKEVIRTUAL
                        || call.getOpcode() == Opcodes.INVOKESPECIAL)
                        && call.owner.equals("net/minecraft/client/entity/AbstractClientPlayer")
                        && call.name.equals("func_70071_h_")
                        && call.desc.equals("()V")) {
                    onUpdate.instructions.insertBefore(call, invokeStatic(HOOKS, "onUpdate", "()V"));
                    ++onUpdateHooks;
                }
            }
        }
        require(onUpdateHooks == 1, "EntityPlayerSP.onUpdate invoke hooks=" + onUpdateHooks);

        replaceBody(method(node, "func_175161_p", "()V"), list(
                invokeStatic(HOOKS, "onUpdateWalkingPlayer", "()V"),
                new InsnNode(Opcodes.RETURN)));

        MethodNode onLivingUpdate = method(node, "func_70636_d", "()V");
        int strafe = 0;
        int forward = 0;
        for (AbstractInsnNode insn : onLivingUpdate.instructions.toArray()) {
            if (insn instanceof FieldInsnNode) {
                FieldInsnNode field = (FieldInsnNode) insn;
                if (field.getOpcode() == Opcodes.PUTFIELD
                        && field.owner.equals("net/minecraft/util/MovementInput")
                        && field.desc.equals("F")) {
                    if (field.name.equals("field_78902_a") && strafe == 0) {
                        replace(onLivingUpdate.instructions, field, new InsnNode(Opcodes.POP2));
                        ++strafe;
                    } else if (field.name.equals("field_78900_b") && forward == 0) {
                        replace(onLivingUpdate.instructions, field,
                                new InsnNode(Opcodes.POP2),
                                invokeStatic(HOOKS, "onPlayerSlowdown", "()V"));
                        ++forward;
                    }
                }
            }
        }
        require(strafe == 1 && forward == 1,
                "EntityPlayerSP.onLivingUpdate redirects=" + strafe + "/" + forward);

        MethodNode actionState = method(node, "func_70626_be", "()V");
        int returns = insertBeforeReturns(actionState,
                invokeStatic(HOOKS, "onUpdateEntityActionState", "()V"));
        require(returns >= 1, "EntityPlayerSP.updateEntityActionState returns=" + returns);
    }

    private static void transformEntityRenderer(ClassNode node) {
        MethodNode hurtCam = method(node, "func_78482_e", "(F)V");
        int constants = 0;
        for (AbstractInsnNode insn : hurtCam.instructions.toArray()) {
            if (insn instanceof LdcInsnNode) {
                Object value = ((LdcInsnNode) insn).cst;
                if (value instanceof Float && ((Float) value).floatValue() == 14.0f) {
                    replace(hurtCam.instructions, insn, invokeStatic(HOOKS, "getHurtCam", "()F"));
                    ++constants;
                }
            }
        }
        require(constants == 1, "EntityRenderer.hurtCameraEffect 14.0f constants=" + constants);

        MethodNode orient = method(node, "func_78467_g", "(F)V");
        int clips = 0;
        int lunarClips = 0;
        for (AbstractInsnNode insn : orient.instructions.toArray()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKEVIRTUAL
                        && call.owner.equals("net/minecraft/client/multiplayer/WorldClient")
                        && call.name.equals("func_72933_a")
                        && call.desc.equals("(Lnet/minecraft/util/Vec3;Lnet/minecraft/util/Vec3;)Lnet/minecraft/util/MovingObjectPosition;")) {
                    replace(orient.instructions, call,
                            invokeStatic(HOOKS, "cameraClip",
                                    "(Lnet/minecraft/client/multiplayer/WorldClient;Lnet/minecraft/util/Vec3;Lnet/minecraft/util/Vec3;)Lnet/minecraft/util/MovingObjectPosition;"));
                    ++clips;
                } else if (call.getOpcode() == Opcodes.INVOKEVIRTUAL
                        && call.owner.equals(node.name)
                        && call.name.startsWith("redirect$")
                        && call.desc.equals("(Lnet/minecraft/client/multiplayer/WorldClient;Lnet/minecraft/util/Vec3;Lnet/minecraft/util/Vec3;)Lnet/minecraft/util/MovingObjectPosition;")) {
                    // Lunar bakes this call site behind its own @Redirect handler
                    // (instance method: world, from, to). Swap the handler call for
                    // the hook and drop the receiver load that fed the virtual call.
                    AbstractInsnNode arg2 = previousReal(call);
                    AbstractInsnNode arg1 = arg2 == null ? null : previousReal(arg2);
                    AbstractInsnNode arg0 = arg1 == null ? null : previousReal(arg1);
                    AbstractInsnNode receiver = arg0 == null ? null : previousReal(arg0);
                    require(receiver instanceof VarInsnNode
                                    && receiver.getOpcode() == Opcodes.ALOAD
                                    && ((VarInsnNode) receiver).var == 0,
                            "EntityRenderer.orientCamera lunar redirect receiver load changed");
                    orient.instructions.remove(receiver);
                    replace(orient.instructions, call,
                            invokeStatic(HOOKS, "cameraClipLunar",
                                    "(Lnet/minecraft/client/multiplayer/WorldClient;Lnet/minecraft/util/Vec3;Lnet/minecraft/util/Vec3;)Lnet/minecraft/util/MovingObjectPosition;"));
                    ++lunarClips;
                }
            }
        }
        require(clips + lunarClips >= 1,
                "EntityRenderer.orientCamera clip redirects=" + clips + "/" + lunarClips);
    }

    private static void transformFontRenderer(ClassNode node) {
        prepend(method(node, "func_78255_a", "(Ljava/lang/String;Z)V"),
                new VarInsnNode(Opcodes.ALOAD, 1),
                invokeStatic(HOOKS, "renderString", "(Ljava/lang/String;)Ljava/lang/String;"),
                new VarInsnNode(Opcodes.ASTORE, 1));
        prepend(method(node, "func_78256_a", "(Ljava/lang/String;)I"),
                new VarInsnNode(Opcodes.ALOAD, 1),
                invokeStatic(HOOKS, "renderString", "(Ljava/lang/String;)Ljava/lang/String;"),
                new VarInsnNode(Opcodes.ASTORE, 1));
    }

    private static void transformItemRenderer(ClassNode node) {
        MethodNode render = method(node, "func_78440_a", "(F)V");
        FieldInsnNode itemRead = null;
        for (AbstractInsnNode insn : render.instructions.toArray()) {
            if (insn instanceof FieldInsnNode) {
                FieldInsnNode field = (FieldInsnNode) insn;
                if (field.getOpcode() == Opcodes.GETFIELD
                        && field.owner.equals("net/minecraft/client/renderer/ItemRenderer")
                        && field.name.equals("field_78453_b")
                        && field.desc.equals("Lnet/minecraft/item/ItemStack;")) {
                    itemRead = field;
                    break;
                }
            }
        }
        require(itemRead != null, "ItemRenderer.field_78453_b getfield not found");
        render.instructions.insertBefore(itemRead, list(
                new VarInsnNode(Opcodes.ALOAD, 0),
                new VarInsnNode(Opcodes.ALOAD, 0),
                getField(Opcodes.GETFIELD, "net/minecraft/client/renderer/ItemRenderer", "field_78453_b",
                        "Lnet/minecraft/item/ItemStack;"),
                invokeStatic(HOOKS, "getItemToRender",
                        "(Lnet/minecraft/item/ItemStack;)Lnet/minecraft/item/ItemStack;"),
                getField(Opcodes.PUTFIELD, "net/minecraft/client/renderer/ItemRenderer", "field_78453_b",
                        "Lnet/minecraft/item/ItemStack;")));

        VarInsnNode animationStore = null;
        for (AbstractInsnNode insn : render.instructions.toArray()) {
            if (insn.getOpcode() == Opcodes.FSTORE && ((VarInsnNode) insn).var == 2) {
                animationStore = (VarInsnNode) insn;
                break;
            }
        }
        require(animationStore != null, "ItemRenderer animation fstore 2 not found");
        render.instructions.insert(animationStore, list(
                new VarInsnNode(Opcodes.FLOAD, 2),
                invokeStatic(HOOKS, "setAnimationProgress", "(F)F"),
                new VarInsnNode(Opcodes.FSTORE, 2)));
    }

    private static void transformMinecraft(ClassNode node) {
        MethodNode runTick = method(node, "func_71407_l", "()V");
        int redirects = 0;
        for (AbstractInsnNode insn : runTick.instructions.toArray()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKEVIRTUAL
                        && call.owner.equals("net/minecraft/client/renderer/EntityRenderer")
                        && call.name.equals("func_78473_a")
                        && call.desc.equals("(F)V")) {
                    replace(runTick.instructions, call,
                            new InsnNode(Opcodes.POP2),
                            invokeStatic(HOOKS, "getMouseOver", "()V"));
                    ++redirects;
                }
            }
        }
        if (redirects != 1) {
            StringBuilder calls = new StringBuilder();
            int shown = 0;
            for (AbstractInsnNode insn : runTick.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode)) {
                    continue;
                }
                MethodInsnNode call = (MethodInsnNode) insn;
                boolean interesting = call.desc.equals("(F)V")
                        || call.name.indexOf("78473") >= 0
                        || call.name.toLowerCase().contains("mouseover")
                        || call.owner.indexOf("EntityRenderer") >= 0;
                if (interesting && shown < 48) {
                    if (shown > 0) {
                        calls.append(", ");
                    }
                    calls.append(call.getOpcode()).append(' ')
                            .append(call.owner).append('.').append(call.name)
                            .append(call.desc);
                    if (call.name.indexOf("78473") >= 0) {
                        calls.append("{op=")
                                .append(call.getOpcode() == Opcodes.INVOKEVIRTUAL)
                                .append(",own=")
                                .append(call.owner.equals("net/minecraft/client/renderer/EntityRenderer"))
                                .append(",name=").append(call.name.equals("func_78473_a"))
                                .append(",desc=").append(call.desc.equals("(F)V"))
                                .append(",ownLen=").append(call.owner.length())
                                .append(",nameLen=").append(call.name.length())
                                .append(",descLen=").append(call.desc.length())
                                .append('}');
                    }
                    shown++;
                }
            }
            throw new IllegalStateException("Minecraft.runTick mouseOver redirects="
                    + redirects + " in " + node.name + " runTick calls=[" + calls + "]");
        }
    }

    private static void transformMovementInput(ClassNode node) {
        MethodNode update = method(node, "func_78898_a", "()V");
        int returns = insertBeforeReturns(update, invokeStatic(HOOKS, "postPlayerInput", "()V"));
        require(returns >= 1, "MovementInput update returns=" + returns);
    }

    private static void transformNetworkManager(ClassNode node) {
        MethodNode read = method(node, "channelRead0",
                "(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/Packet;)V");
        int receives = 0;
        for (AbstractInsnNode insn : read.instructions.toArray()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKEINTERFACE
                        && call.owner.equals("net/minecraft/network/Packet")
                        && call.name.equals("func_148833_a")
                        && call.desc.equals("(Lnet/minecraft/network/INetHandler;)V")) {
                    replace(read.instructions, call,
                            invokeStatic(HOOKS, "onReceive",
                                    "(Lnet/minecraft/network/Packet;Lnet/minecraft/network/INetHandler;)V"));
                    ++receives;
                }
            }
        }
        require(receives == 1, "NetworkManager.channelRead0 process redirects=" + receives);

        MethodNode send = method(node, "func_179290_a", "(Lnet/minecraft/network/Packet;)V");
        LabelNode proceed = new LabelNode();
        send.instructions.insert(list(
                new VarInsnNode(Opcodes.ALOAD, 1),
                invokeStatic(HOOKS, "onSend", "(Lnet/minecraft/network/Packet;)Z"),
                new JumpInsnNode(Opcodes.IFNE, proceed),
                new InsnNode(Opcodes.RETURN),
                proceed));
    }

    private static void transformRendererLivingEntity(ClassNode node) {
        MethodNode doRender = method(node, "func_76986_a",
                "(Lnet/minecraft/entity/EntityLivingBase;DDDFF)V");
        doRender.instructions.insert(list(
                new VarInsnNode(Opcodes.FLOAD, 9),
                getField(Opcodes.PUTSTATIC, STATE, "partialTicks", "F")));
        int pitchRedirects = 0;
        for (AbstractInsnNode insn : doRender.instructions.toArray()) {
            if (insn instanceof FieldInsnNode) {
                FieldInsnNode field = (FieldInsnNode) insn;
                if (field.getOpcode() == Opcodes.GETFIELD
                        && field.owner.equals("net/minecraft/entity/EntityLivingBase")
                        && field.desc.equals("F")
                        && (field.name.equals("field_70127_C") || field.name.equals("field_70125_A"))) {
                    replace(doRender.instructions, field,
                            getField(Opcodes.GETSTATIC, STATE, "partialTicks", "F"),
                            invokeStatic(HOOKS, "getRotationPitchHead",
                                    "(Lnet/minecraft/entity/EntityLivingBase;F)F"));
                    ++pitchRedirects;
                }
            }
        }
        require(pitchRedirects >= 2, "RendererLivingEntity pitch redirects=" + pitchRedirects);

        MethodNode layers = method(node, "func_177093_a",
                "(Lnet/minecraft/entity/EntityLivingBase;FFFFFFF)V");
        int layerRedirects = 0;
        for (AbstractInsnNode insn : layers.instructions.toArray()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKEINTERFACE
                        && call.owner.equals("net/minecraft/client/renderer/entity/layers/LayerRenderer")
                        && call.name.equals("func_177141_a")
                        && call.desc.equals("(Lnet/minecraft/entity/EntityLivingBase;FFFFFFF)V")) {
                    AbstractInsnNode layerLoad = null;
                    for (AbstractInsnNode probe = previousReal(call); probe != null;
                            probe = previousReal(probe)) {
                        if (probe instanceof VarInsnNode
                                && probe.getOpcode() == Opcodes.ALOAD
                                && ((VarInsnNode) probe).var == 10) {
                            layerLoad = probe;
                            break;
                        }
                    }
                    require(layerLoad != null,
                            "RendererLivingEntity.renderLayers layer argument load changed");
                    layers.instructions.insertBefore(layerLoad, new VarInsnNode(Opcodes.ALOAD, 0));
                    replace(layers.instructions, call,
                            invokeStatic(HOOKS, "doRenderLayer",
                                    "(Lnet/minecraft/client/renderer/entity/RendererLivingEntity;"
                                            + "Lnet/minecraft/client/renderer/entity/layers/LayerRenderer;"
                                            + "Lnet/minecraft/entity/EntityLivingBase;FFFFFFF)V"));
                    ++layerRedirects;
                }
            }
        }
        // OptiFine-based runtimes (Lunar bakes OptiFine) call each layer twice:
        // the normal pass and, when the layer has emissive textures, a second
        // emissive pass. Both go through the hook.
        require(layerRedirects >= 1, "RendererLivingEntity.renderLayers redirects=" + layerRedirects);
    }

    private static void transformRenderPlayer(ClassNode node) {
        MethodNode visibilities = method(node, "func_177137_d",
                "(Lnet/minecraft/client/entity/AbstractClientPlayer;)V");
        int returns = 0;
        for (AbstractInsnNode insn : visibilities.instructions.toArray()) {
            if (insn.getOpcode() == Opcodes.RETURN) {
                visibilities.instructions.insertBefore(insn, list(
                        new VarInsnNode(Opcodes.ALOAD, 1),
                        new VarInsnNode(Opcodes.ALOAD, 0),
                        new MethodInsnNode(Opcodes.INVOKEVIRTUAL,
                                "net/minecraft/client/renderer/entity/RenderPlayer",
                                "func_177087_b",
                                "()Lnet/minecraft/client/model/ModelPlayer;",
                                false),
                        invokeStatic(HOOKS, "updateModelVisibilities",
                                "(Lnet/minecraft/client/entity/AbstractClientPlayer;"
                                        + "Lnet/minecraft/client/model/ModelPlayer;)V")));
                ++returns;
            }
        }
        require(returns >= 1, "RenderPlayer.setModelVisibilities returns=" + returns);
    }

    private static void transformGuiIngame(ClassNode node) {
        MethodNode scoreboard = method(node, "func_180475_a",
                "(Lnet/minecraft/scoreboard/ScoreObjective;Lnet/minecraft/client/gui/ScaledResolution;)V");
        hideScoreboardAtHead(scoreboard);
    }

    private static void transformCmpackScoreboard(ClassNode node) {
        MethodNode scoreboard = method(node, "w", "(FF)V");
        hideScoreboardAtHead(scoreboard);
    }

    private static void hideScoreboardAtHead(MethodNode scoreboard) {
        LabelNode draw = new LabelNode();
        scoreboard.instructions.insert(list(
                invokeStatic(HOOKS, "hideScoreboard", "()Z"),
                new JumpInsnNode(Opcodes.IFEQ, draw),
                new InsnNode(Opcodes.RETURN),
                draw));
    }

    private static int insertBeforeReturns(MethodNode method, AbstractInsnNode... inserted) {
        int count = 0;
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn.getOpcode() == Opcodes.RETURN) {
                ++count;
            }
        }
        require(count >= 1, "Missing RETURN in " + method.name);
        if (count == 1) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn.getOpcode() == Opcodes.RETURN) {
                    method.instructions.insertBefore(insn, list(inserted));
                }
            }
            return count;
        }
        // Multiple exits each need distinct instruction nodes; clone per return.
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn.getOpcode() == Opcodes.RETURN) {
                InsnList copies = new InsnList();
                for (AbstractInsnNode node : inserted) {
                    copies.add(node.clone(null));
                }
                method.instructions.insertBefore(insn, copies);
            }
        }
        return count;
    }

    private static AbstractInsnNode previousReal(AbstractInsnNode node) {
        AbstractInsnNode probe = node.getPrevious();
        while (probe != null && probe.getOpcode() < 0) {
            probe = probe.getPrevious();
        }
        return probe;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) {
                return method;
            }
        }
        throw new IllegalStateException("Missing method " + name + desc + " in " + node.name);
    }

    private static void replaceBody(MethodNode method, InsnList body) {
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        method.localVariables = null;
        method.visibleLocalVariableAnnotations = null;
        method.invisibleLocalVariableAnnotations = null;
        method.instructions.add(body);
    }

    private static void prepend(MethodNode method, AbstractInsnNode... instructions) {
        method.instructions.insert(list(instructions));
    }

    private static void replace(InsnList target, AbstractInsnNode old, AbstractInsnNode... replacements) {
        target.insert(old, list(replacements));
        target.remove(old);
    }

    private static InsnList list(AbstractInsnNode... instructions) {
        InsnList list = new InsnList();
        for (AbstractInsnNode instruction : instructions) {
            list.add(instruction);
        }
        return list;
    }

    private static MethodInsnNode invokeStatic(String owner, String name, String desc) {
        return new MethodInsnNode(Opcodes.INVOKESTATIC, owner, name, desc, false);
    }

    private static FieldInsnNode getField(int opcode, String owner, String name, String desc) {
        return new FieldInsnNode(opcode, owner, name, desc);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
