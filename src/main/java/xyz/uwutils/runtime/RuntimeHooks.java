package xyz.uwutils.runtime;

import net.minecraft.entity.Entity;

/**
 * Static state shared between the injected bytecode and the hook layer.
 * Runtime redefinition cannot add fields to game classes, so the per-tick
 * values the mixins kept in their own static fields live here instead.
 */
public final class RuntimeHooks {
    public static Entity attackTarget;
    public static float partialTicks;

    private RuntimeHooks() {
    }
}
