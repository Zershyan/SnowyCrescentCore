package io.zershyan.sccore.mixin.sccore.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.zershyan.sccore.features.animation.client.FirstPersonAim;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
public abstract class MixinEntity {
    @ModifyReturnValue(method = "getEyeHeight()F", at = @At("RETURN"))
    private float sccore$eyeHeight(float original) {
        var offset = FirstPersonAim.offset((Entity) (Object) this);
        return offset == null ? original : (float) offset.y;
    }

    @ModifyReturnValue(method = "getEyeY", at = @At("RETURN"))
    private double sccore$eyeY(double original) {
        var entity = (Entity) (Object) this;
        var offset = FirstPersonAim.offset(entity);
        return offset == null ? original : entity.getY() + offset.y;
    }

    @ModifyReturnValue(method = {"getEyePosition()Lnet/minecraft/world/phys/Vec3;", "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;"}, at = @At("RETURN"))
    private Vec3 sccore$eye(Vec3 original) {
        var entity = (Entity) (Object) this;
        var ray = FirstPersonAim.picking(entity);
        if (ray != null) return ray.origin();
        var offset = FirstPersonAim.offset(entity);
        return offset == null ? original : original.add(offset.x, 0, offset.z);
    }

    @WrapMethod(method = "pick")
    private HitResult sccore$pick(double distance, float partial, boolean fluids, Operation<HitResult> original) {
        return FirstPersonAim.pick((Entity) (Object) this, () -> original.call(distance, partial, fluids));
    }

    @ModifyReturnValue(method = "getViewVector", at = @At("RETURN"))
    private Vec3 sccore$pickDirection(Vec3 original) {
        var ray = FirstPersonAim.picking((Entity) (Object) this);
        return ray == null ? original : ray.direction();
    }
}
