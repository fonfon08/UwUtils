package xyz.uwutils.mixin;

import xyz.uwutils.hook.Hooks;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Entity.class)
public abstract class MixinEntity {
    @ModifyVariable(method = "moveEntity", at = @At("STORE"), index = 19)
    private boolean uwutils$stopOnEdge(boolean flag) {
        return Hooks.stopOnEdge((Entity) (Object) this);
    }

    @ModifyVariable(method = "moveEntity", at = @At("HEAD"), index = 1, argsOnly = true)
    private double uwutils$mushX(double x) {
        return Hooks.mushDisplacement((Entity) (Object) this, x);
    }

    @ModifyVariable(method = "moveEntity", at = @At("HEAD"), index = 5, argsOnly = true)
    private double uwutils$mushZ(double z) {
        return Hooks.mushDisplacement((Entity) (Object) this, z);
    }

    @Redirect(method = "moveFlying", at = @At(value = "FIELD", target = "Lnet/minecraft/entity/Entity;rotationYaw:F", opcode = 180))
    private float uwutils$movementYaw(Entity entity) {
        return Hooks.getMovementYaw(entity);
    }
}
