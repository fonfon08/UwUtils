package net.minecraftforge.common;

import net.minecraft.entity.EntityLivingBase;

/** Stub: onLivingJump is the only member this client calls. */
public class ForgeHooks {
    public ForgeHooks() {
    }

    public static void onLivingJump(EntityLivingBase entity) {
        // The real hook posts LivingJumpEvent; nothing in this client
        // subscribes to it, so the no-op preserves call-site descriptors.
    }
}
