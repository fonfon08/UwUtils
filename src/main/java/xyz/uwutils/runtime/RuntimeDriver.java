package xyz.uwutils.runtime;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Fires the forge event surface on a runtime without Forge. On a Forge
 * runtime the real event bus is already wired into the game classes, so this
 * driver is disabled; on the official-namespace runtime (Lunar) it injects
 * calls to RuntimeEvents at the vanilla equivalents of the Forge fire points.
 * Rules run on the SRG-normalised ClassNode, same as RuntimeTransformer.
 */
final class RuntimeDriver {
    private static final String EVENTS = "xyz/uwutils/runtime/RuntimeEvents";

    private RuntimeDriver() {
    }

    static boolean enabled() {
        return "false".equals(System.getProperty("uwutils.forge"));
    }

    static void apply(ClassNode node) {
        try {
            String name = node.name;
            if ("net/minecraft/client/Minecraft".equals(name)) {
                patchMinecraft(node);
            } else if ("net/minecraft/client/renderer/EntityRenderer".equals(name)) {
                patchEntityRenderer(node);
            } else if ("net/minecraft/client/renderer/RenderGlobal".equals(name)) {
                patchRenderGlobal(node);
            } else if ("net/minecraft/client/renderer/entity/RenderPlayer".equals(name)) {
                patchRenderPlayer(node);
            } else if ("net/minecraft/client/renderer/entity/RendererLivingEntity".equals(name)) {
                patchRendererLivingEntity(node);
            } else if ("net/minecraft/client/gui/GuiScreen".equals(name)) {
                patchGuiScreen(node);
            } else if ("net/minecraft/client/network/NetHandlerPlayClient".equals(name)) {
                patchNetHandler(node);
            } else if ("net/minecraft/world/World".equals(name)) {
                patchWorld(node);
            } else if ("net/minecraft/entity/player/EntityPlayer".equals(name)) {
                patchEntityPlayer(node);
            } else if ("net/minecraft/entity/EntityLivingBase".equals(name)) {
                patchEntityLivingBase(node);
            }
        } catch (Throwable throwable) {
            RuntimeLog.failure("driver " + node.name, throwable);
        }
    }

    private static void patchMinecraft(ClassNode node) {
        MethodNode runTick = method(node, "func_71407_l", "()V");
        if (runTick != null) {
            runTick.instructions.insert(invokeStatic(EVENTS, "onClientTickStart", "()V"));
            int ends = insertBeforeReturns(runTick, invokeStatic(EVENTS, "onClientTickEnd", "()V"));
            if (ends < 1) {
                RuntimeLog.info("driver Minecraft.runTick has no RETURN");
            }
            patchMouseLoop(runTick);
            patchKeyboardLoop(runTick);
        }

        MethodNode gameLoop = method(node, "func_71411_J", "()V");
        if (gameLoop != null) {
            int hooks = 0;
            for (AbstractInsnNode insn : gameLoop.instructions.toArray()) {
                if (insn instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) insn;
                    if (call.getOpcode() == Opcodes.INVOKEVIRTUAL
                            && call.owner.equals("net/minecraft/client/renderer/EntityRenderer")
                            && call.name.equals("func_181560_a")
                            && call.desc.equals("(FJ)V")) {
                        gameLoop.instructions.insertBefore(call, list(
                                new VarInsnNode(Opcodes.ALOAD, 0),
                                getField(Opcodes.GETFIELD, "net/minecraft/client/Minecraft",
                                        "field_71428_T", "Lnet/minecraft/util/Timer;"),
                                getField(Opcodes.GETFIELD, "net/minecraft/util/Timer",
                                        "field_74281_c", "F"),
                                invokeStatic(EVENTS, "onRenderTickStart", "(F)V")));
                        gameLoop.instructions.insert(call, list(
                                new VarInsnNode(Opcodes.ALOAD, 0),
                                getField(Opcodes.GETFIELD, "net/minecraft/client/Minecraft",
                                        "field_71428_T", "Lnet/minecraft/util/Timer;"),
                                getField(Opcodes.GETFIELD, "net/minecraft/util/Timer",
                                        "field_74281_c", "F"),
                                invokeStatic(EVENTS, "onRenderTickEnd", "(F)V")));
                        ++hooks;
                    }
                }
            }
            if (hooks != 1) {
                RuntimeLog.info("driver Minecraft.runGameLoop render tick anchors=" + hooks);
            }
        }

        MethodNode display = method(node, "func_147108_a",
                "(Lnet/minecraft/client/gui/GuiScreen;)V");
        if (display != null) {
            patchDisplayGuiScreen(display);
        }
    }

    /**
     * Vanilla closes the old screen before resolving default screens. Forge
     * resolves defaults, posts GuiOpenEvent, returns on cancel, then closes the
     * old screen if the target changed. Reorder the vanilla block to match:
     * save old = currentScreen at entry, fire the event before the GuiMainMenu
     * check, then conditionally call old.onGuiClosed().
     */
    private static void patchDisplayGuiScreen(MethodNode display) {
        int oldLocal = display.maxLocals;
        boolean moved = false;
        AbstractInsnNode[] insns = display.instructions.toArray();
        for (int i = 0; i < insns.length; i++) {
            AbstractInsnNode n0 = insns[i];
            if (!(n0 instanceof VarInsnNode) || n0.getOpcode() != Opcodes.ALOAD
                    || ((VarInsnNode) n0).var != 0) {
                continue;
            }
            AbstractInsnNode n1 = nextReal(n0);
            AbstractInsnNode n2 = n1 == null ? null : nextReal(n1);
            AbstractInsnNode n3 = n2 == null ? null : nextReal(n2);
            AbstractInsnNode n4 = n3 == null ? null : nextReal(n3);
            AbstractInsnNode n5 = n4 == null ? null : nextReal(n4);
            if (n1 instanceof FieldInsnNode && isCurrentScreen((FieldInsnNode) n1)
                    && n2 instanceof JumpInsnNode && n2.getOpcode() == Opcodes.IFNULL
                    && n3 instanceof VarInsnNode && n3.getOpcode() == Opcodes.ALOAD
                    && ((VarInsnNode) n3).var == 0
                    && n4 instanceof FieldInsnNode && isCurrentScreen((FieldInsnNode) n4)
                    && n5 instanceof MethodInsnNode
                    && n5.getOpcode() == Opcodes.INVOKEVIRTUAL
                    && ((MethodInsnNode) n5).owner.equals(
                            "net/minecraft/client/gui/GuiScreen")
                    && ((MethodInsnNode) n5).name.equals("func_146281_b")
                    && ((MethodInsnNode) n5).desc.equals("()V")) {
                display.instructions.insertBefore(n0, list(
                        new VarInsnNode(Opcodes.ALOAD, 0),
                        getField(Opcodes.GETFIELD, "net/minecraft/client/Minecraft",
                                "field_71462_r", "Lnet/minecraft/client/gui/GuiScreen;"),
                        new VarInsnNode(Opcodes.ASTORE, oldLocal)));
                display.instructions.remove(n0);
                display.instructions.remove(n1);
                display.instructions.remove(n2);
                display.instructions.remove(n3);
                display.instructions.remove(n4);
                display.instructions.remove(n5);
                moved = true;
                break;
            }
        }
        if (!moved) {
            // Lunar's baked displayGuiScreen wraps the vanilla close block with
            // its own mixin handlers, so that anchor is gone. Keep the vanilla
            // close order and fire the event before the default-screen branch.
            RuntimeLog.info("driver Minecraft.displayGuiScreen close block wrapped; hooking in place");
        } else {
            display.maxLocals = oldLocal + 1;
        }

        AbstractInsnNode mainMenu = null;
        for (AbstractInsnNode insn : display.instructions.toArray()) {
            if (insn instanceof TypeInsnNode && insn.getOpcode() == Opcodes.INSTANCEOF
                    && ((TypeInsnNode) insn).desc.equals(
                            "net/minecraft/client/gui/GuiMainMenu")) {
                mainMenu = insn;
                break;
            }
        }
        if (mainMenu == null) {
            RuntimeLog.info("driver Minecraft.displayGuiScreen GuiMainMenu check not found");
            return;
        }
        AbstractInsnNode anchor = previousReal(mainMenu);
        if (anchor != null && anchor.getOpcode() == Opcodes.ALOAD
                && ((VarInsnNode) anchor).var == 1) {
            mainMenu = anchor;
        }
        LabelNode proceed = new LabelNode();
        if (!moved) {
            display.instructions.insertBefore(mainMenu, list(
                    new VarInsnNode(Opcodes.ALOAD, 1),
                    invokeStatic(EVENTS, "onGuiOpen",
                            "(Lnet/minecraft/client/gui/GuiScreen;)"
                                    + "Lnet/minecraft/client/gui/GuiScreen;"),
                    new VarInsnNode(Opcodes.ASTORE, 1),
                    invokeStatic(EVENTS, "guiOpenCanceled", "()Z"),
                    new JumpInsnNode(Opcodes.IFEQ, proceed),
                    new InsnNode(Opcodes.RETURN),
                    proceed));
            return;
        }
        LabelNode skipClose = new LabelNode();
        display.instructions.insertBefore(mainMenu, list(
                new VarInsnNode(Opcodes.ALOAD, 1),
                invokeStatic(EVENTS, "onGuiOpen",
                        "(Lnet/minecraft/client/gui/GuiScreen;)"
                                + "Lnet/minecraft/client/gui/GuiScreen;"),
                new VarInsnNode(Opcodes.ASTORE, 1),
                invokeStatic(EVENTS, "guiOpenCanceled", "()Z"),
                new JumpInsnNode(Opcodes.IFEQ, proceed),
                new InsnNode(Opcodes.RETURN),
                proceed,
                new VarInsnNode(Opcodes.ALOAD, oldLocal),
                new JumpInsnNode(Opcodes.IFNULL, skipClose),
                new VarInsnNode(Opcodes.ALOAD, 1),
                new VarInsnNode(Opcodes.ALOAD, oldLocal),
                new JumpInsnNode(Opcodes.IF_ACMPEQ, skipClose),
                new VarInsnNode(Opcodes.ALOAD, oldLocal),
                new MethodInsnNode(Opcodes.INVOKEVIRTUAL,
                        "net/minecraft/client/gui/GuiScreen", "func_146281_b", "()V", false),
                skipClose));
    }

    private static boolean isCurrentScreen(FieldInsnNode field) {
        return field.getOpcode() == Opcodes.GETFIELD
                && field.owner.equals("net/minecraft/client/Minecraft")
                && field.name.equals("field_71462_r")
                && field.desc.equals("Lnet/minecraft/client/gui/GuiScreen;");
    }

    private static void patchMouseLoop(MethodNode runTick) {
        for (AbstractInsnNode insn : runTick.instructions.toArray()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKESTATIC
                        && call.owner.equals("org/lwjgl/input/Mouse")
                        && call.name.equals("next")
                        && call.desc.equals("()Z")) {
                    AbstractInsnNode branch = nextReal(call);
                    if (branch == null || branch.getOpcode() != Opcodes.IFEQ) {
                        RuntimeLog.info("driver Minecraft mouse loop anchor changed");
                        return;
                    }
                    LabelNode loopStart = new LabelNode();
                    LabelNode proceed = new LabelNode();
                    runTick.instructions.insertBefore(call, loopStart);
                    runTick.instructions.insert(branch, list(
                            invokeStatic(EVENTS, "onMouseEvent", "()Z"),
                            new JumpInsnNode(Opcodes.IFEQ, proceed),
                            new JumpInsnNode(Opcodes.GOTO, loopStart),
                            proceed));
                    return;
                }
            }
        }
        RuntimeLog.info("driver Minecraft mouse loop not found");
    }

    private static void patchKeyboardLoop(MethodNode runTick) {
        for (AbstractInsnNode insn : runTick.instructions.toArray()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKESTATIC
                        && call.owner.equals("org/lwjgl/input/Keyboard")
                        && call.name.equals("next")
                        && call.desc.equals("()Z")) {
                    AbstractInsnNode branch = nextReal(call);
                    if (branch == null || branch.getOpcode() != Opcodes.IFEQ) {
                        RuntimeLog.info("driver Minecraft keyboard loop anchor changed");
                        return;
                    }
                    runTick.instructions.insert(branch,
                            invokeStatic(EVENTS, "onKeyInput", "()V"));
                    return;
                }
            }
        }
        RuntimeLog.info("driver Minecraft keyboard loop not found");
    }

    private static void patchEntityRenderer(ClassNode node) {
        MethodNode renderPass = method(node, "func_175068_a", "(IFJ)V");
        if (renderPass == null) {
            RuntimeLog.info("driver EntityRenderer.renderWorldPass not found");
            return;
        }
        int returns = insertBeforeReturns(renderPass, list(
                new VarInsnNode(Opcodes.FLOAD, 2),
                invokeStatic(EVENTS, "onRenderWorld", "(F)V")).toArray());
        if (returns < 1) {
            RuntimeLog.info("driver EntityRenderer.renderWorldPass has no RETURN");
        }
    }

    private static void patchRenderGlobal(ClassNode node) {
        MethodNode highlight = method(node, "func_72731_b",
                "(Lnet/minecraft/entity/player/EntityPlayer;"
                        + "Lnet/minecraft/util/MovingObjectPosition;IF)V");
        if (highlight == null) {
            RuntimeLog.info("driver RenderGlobal.drawSelectionBox not found");
            return;
        }
        LabelNode proceed = new LabelNode();
        highlight.instructions.insert(list(
                new VarInsnNode(Opcodes.ALOAD, 1),
                new VarInsnNode(Opcodes.ALOAD, 2),
                new VarInsnNode(Opcodes.ILOAD, 3),
                new VarInsnNode(Opcodes.FLOAD, 4),
                invokeStatic(EVENTS, "onDrawBlockHighlight",
                        "(Lnet/minecraft/entity/player/EntityPlayer;"
                                + "Lnet/minecraft/util/MovingObjectPosition;IF)Z"),
                new JumpInsnNode(Opcodes.IFEQ, proceed),
                new InsnNode(Opcodes.RETURN),
                proceed));
    }

    private static void patchRenderPlayer(ClassNode node) {
        MethodNode render = method(node, "func_76986_a",
                "(Lnet/minecraft/client/entity/AbstractClientPlayer;DDDFF)V");
        if (render == null) {
            RuntimeLog.info("driver RenderPlayer.doRender not found");
            return;
        }
        LabelNode proceed = new LabelNode();
        render.instructions.insert(list(
                new VarInsnNode(Opcodes.ALOAD, 1),
                new VarInsnNode(Opcodes.ALOAD, 0),
                new VarInsnNode(Opcodes.FLOAD, 9),
                new VarInsnNode(Opcodes.DLOAD, 2),
                new VarInsnNode(Opcodes.DLOAD, 4),
                new VarInsnNode(Opcodes.DLOAD, 6),
                invokeStatic(EVENTS, "onRenderPlayerPre",
                        "(Lnet/minecraft/entity/player/EntityPlayer;"
                                + "Lnet/minecraft/client/renderer/entity/RenderPlayer;FDDD)Z"),
                new JumpInsnNode(Opcodes.IFEQ, proceed),
                new InsnNode(Opcodes.RETURN),
                proceed));
        int returns = insertBeforeReturns(render, list(
                new VarInsnNode(Opcodes.ALOAD, 1),
                new VarInsnNode(Opcodes.ALOAD, 0),
                new VarInsnNode(Opcodes.FLOAD, 9),
                new VarInsnNode(Opcodes.DLOAD, 2),
                new VarInsnNode(Opcodes.DLOAD, 4),
                new VarInsnNode(Opcodes.DLOAD, 6),
                invokeStatic(EVENTS, "onRenderPlayerPost",
                        "(Lnet/minecraft/entity/player/EntityPlayer;"
                                + "Lnet/minecraft/client/renderer/entity/RenderPlayer;FDDD)V"))
                .toArray());
        if (returns < 1) {
            RuntimeLog.info("driver RenderPlayer.doRender has no RETURN");
        }
    }

    private static void patchRendererLivingEntity(ClassNode node) {
        MethodNode renderName = method(node, "func_177067_a",
                "(Lnet/minecraft/entity/EntityLivingBase;DDD)V");
        if (renderName == null) {
            RuntimeLog.info("driver RendererLivingEntity.renderName not found");
            return;
        }
        LabelNode proceed = new LabelNode();
        renderName.instructions.insert(list(
                new VarInsnNode(Opcodes.ALOAD, 1),
                new VarInsnNode(Opcodes.ALOAD, 0),
                new VarInsnNode(Opcodes.DLOAD, 2),
                new VarInsnNode(Opcodes.DLOAD, 4),
                new VarInsnNode(Opcodes.DLOAD, 6),
                invokeStatic(EVENTS, "onSpecialsPre",
                        "(Lnet/minecraft/entity/EntityLivingBase;"
                                + "Lnet/minecraft/client/renderer/entity/RendererLivingEntity;DDD)Z"),
                new JumpInsnNode(Opcodes.IFEQ, proceed),
                new InsnNode(Opcodes.RETURN),
                proceed));
    }

    private static void patchGuiScreen(ClassNode node) {
        MethodNode handleInput = method(node, "func_146269_k", "()V");
        if (handleInput == null) {
            RuntimeLog.info("driver GuiScreen.handleInput not found");
            return;
        }
        int mouse = 0;
        int keyboard = 0;
        for (AbstractInsnNode insn : handleInput.instructions.toArray()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKEVIRTUAL
                        && call.owner.equals("net/minecraft/client/gui/GuiScreen")
                        && call.desc.equals("()V")) {
                    if (call.name.equals("func_146274_d")) {
                        handleInput.instructions.set(call, invokeStatic(EVENTS,
                                "dispatchMouseInput",
                                "(Lnet/minecraft/client/gui/GuiScreen;)V"));
                        ++mouse;
                    } else if (call.name.equals("func_146282_l")) {
                        handleInput.instructions.set(call, invokeStatic(EVENTS,
                                "dispatchKeyboardInput",
                                "(Lnet/minecraft/client/gui/GuiScreen;)V"));
                        ++keyboard;
                    }
                }
            }
        }
        if (mouse != 1 || keyboard != 1) {
            RuntimeLog.info("driver GuiScreen.handleInput anchors mouse=" + mouse
                    + " keyboard=" + keyboard);
        }
    }

    private static void patchNetHandler(ClassNode node) {
        MethodNode chat = method(node, "func_147251_a",
                "(Lnet/minecraft/network/play/server/S02PacketChat;)V");
        if (chat == null) {
            RuntimeLog.info("driver NetHandlerPlayClient.handleChat not found");
            return;
        }
        int local = chat.maxLocals;
        chat.maxLocals = local + 1;
        LabelNode proceed = new LabelNode();
        chat.instructions.insert(list(
                new VarInsnNode(Opcodes.ALOAD, 1),
                new MethodInsnNode(Opcodes.INVOKEVIRTUAL,
                        "net/minecraft/network/play/server/S02PacketChat",
                        "func_179841_c", "()B", false),
                new VarInsnNode(Opcodes.ALOAD, 1),
                new MethodInsnNode(Opcodes.INVOKEVIRTUAL,
                        "net/minecraft/network/play/server/S02PacketChat",
                        "func_148915_c",
                        "()Lnet/minecraft/util/IChatComponent;", false),
                invokeStatic(EVENTS, "onClientChat",
                        "(BLnet/minecraft/util/IChatComponent;)"
                                + "Lnet/minecraft/util/IChatComponent;"),
                new VarInsnNode(Opcodes.ASTORE, local),
                new VarInsnNode(Opcodes.ALOAD, local),
                new JumpInsnNode(Opcodes.IFNONNULL, proceed),
                new InsnNode(Opcodes.RETURN),
                proceed));
    }

    private static void patchWorld(ClassNode node) {
        MethodNode spawn = method(node, "func_72838_d",
                "(Lnet/minecraft/entity/Entity;)Z");
        if (spawn == null) {
            RuntimeLog.info("driver World.spawnEntityInWorld not found");
            return;
        }
        LabelNode proceed = new LabelNode();
        spawn.instructions.insert(list(
                new VarInsnNode(Opcodes.ALOAD, 0),
                new VarInsnNode(Opcodes.ALOAD, 1),
                invokeStatic(EVENTS, "onEntityJoin",
                        "(Lnet/minecraft/world/World;Lnet/minecraft/entity/Entity;)Z"),
                new JumpInsnNode(Opcodes.IFEQ, proceed),
                new InsnNode(Opcodes.ICONST_0),
                new InsnNode(Opcodes.IRETURN),
                proceed));
    }

    private static void patchEntityPlayer(ClassNode node) {
        MethodNode attack = method(node, "func_71059_n",
                "(Lnet/minecraft/entity/Entity;)V");
        if (attack != null) {
            LabelNode proceed = new LabelNode();
            attack.instructions.insert(list(
                    new VarInsnNode(Opcodes.ALOAD, 0),
                    new VarInsnNode(Opcodes.ALOAD, 1),
                    invokeStatic(EVENTS, "onAttack",
                            "(Lnet/minecraft/entity/player/EntityPlayer;"
                                    + "Lnet/minecraft/entity/Entity;)Z"),
                    new JumpInsnNode(Opcodes.IFEQ, proceed),
                    new InsnNode(Opcodes.RETURN),
                    proceed));
        } else {
            RuntimeLog.info("driver EntityPlayer.attackTargetEntityWithCurrentItem not found");
        }

        MethodNode finish = method(node, "func_71036_o", "()V");
        if (finish == null) {
            RuntimeLog.info("driver EntityPlayer.onItemUseFinish not found");
            return;
        }
        int hooks = 0;
        for (AbstractInsnNode insn : finish.instructions.toArray()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKEVIRTUAL
                        && call.owner.equals("net/minecraft/item/ItemStack")
                        && call.name.equals("func_77950_b")
                        && call.desc.equals("(Lnet/minecraft/world/World;"
                                + "Lnet/minecraft/entity/player/EntityPlayer;)"
                                + "Lnet/minecraft/item/ItemStack;")) {
                    AbstractInsnNode store = nextReal(call);
                    if (store == null || store.getOpcode() != Opcodes.ASTORE) {
                        continue;
                    }
                    int resultSlot = ((VarInsnNode) store).var;
                    finish.instructions.insert(store, list(
                            new VarInsnNode(Opcodes.ALOAD, 0),
                            new VarInsnNode(Opcodes.ALOAD, 0),
                            getField(Opcodes.GETFIELD,
                                    "net/minecraft/entity/player/EntityPlayer",
                                    "field_71074_e", "Lnet/minecraft/item/ItemStack;"),
                            new VarInsnNode(Opcodes.ALOAD, 0),
                            getField(Opcodes.GETFIELD,
                                    "net/minecraft/entity/player/EntityPlayer",
                                    "field_71072_f", "I"),
                            new VarInsnNode(Opcodes.ALOAD, resultSlot),
                            invokeStatic(EVENTS, "onUseFinish",
                                    "(Lnet/minecraft/entity/player/EntityPlayer;"
                                            + "Lnet/minecraft/item/ItemStack;I"
                                            + "Lnet/minecraft/item/ItemStack;)"
                                            + "Lnet/minecraft/item/ItemStack;"),
                            new VarInsnNode(Opcodes.ASTORE, resultSlot)));
                    ++hooks;
                }
            }
        }
        if (hooks != 1) {
            RuntimeLog.info("driver EntityPlayer.onItemUseFinish anchors=" + hooks);
        }
    }

    private static void patchEntityLivingBase(ClassNode node) {
        MethodNode update = method(node, "func_70071_h_", "()V");
        if (update == null) {
            RuntimeLog.info("driver EntityLivingBase.onUpdate not found");
            return;
        }
        LabelNode proceed = new LabelNode();
        update.instructions.insert(list(
                new VarInsnNode(Opcodes.ALOAD, 0),
                invokeStatic(EVENTS, "onLivingUpdate",
                        "(Lnet/minecraft/entity/EntityLivingBase;)Z"),
                new JumpInsnNode(Opcodes.IFEQ, proceed),
                new InsnNode(Opcodes.RETURN),
                proceed));
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) {
                return method;
            }
        }
        return null;
    }

    private static AbstractInsnNode nextReal(AbstractInsnNode node) {
        AbstractInsnNode probe = node.getNext();
        while (probe != null && probe.getOpcode() < 0) {
            probe = probe.getNext();
        }
        return probe;
    }

    private static AbstractInsnNode previousReal(AbstractInsnNode node) {
        AbstractInsnNode probe = node.getPrevious();
        while (probe != null && probe.getOpcode() < 0) {
            probe = probe.getPrevious();
        }
        return probe;
    }

    private static int insertBeforeReturns(MethodNode method, AbstractInsnNode... nodes) {
        int count = 0;
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn.getOpcode() == Opcodes.RETURN) {
                InsnList copies = new InsnList();
                for (int i = 0; i < nodes.length; i++) {
                    copies.add(nodes[i].clone(null));
                }
                method.instructions.insertBefore(insn, copies);
                ++count;
            }
        }
        return count;
    }

    private static MethodInsnNode invokeStatic(String owner, String name, String desc) {
        return new MethodInsnNode(Opcodes.INVOKESTATIC, owner, name, desc, false);
    }

    private static FieldInsnNode getField(int opcode, String owner, String name, String desc) {
        return new FieldInsnNode(opcode, owner, name, desc);
    }

    private static InsnList list(AbstractInsnNode... nodes) {
        InsnList list = new InsnList();
        for (int i = 0; i < nodes.length; i++) {
            list.add(nodes[i]);
        }
        return list;
    }
}
