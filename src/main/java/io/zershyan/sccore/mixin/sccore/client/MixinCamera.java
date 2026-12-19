package io.zershyan.sccore.mixin.sccore.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.zershyan.sccore.features.animation.client.AnimationCamera;
import io.zershyan.sccore.features.animation.client.FirstPersonAim;
import io.zershyan.sccore.features.cinematics.CinematicSampler.View;
import io.zershyan.sccore.features.cinematics.client.CinematicController;
import io.zershyan.sccore.handler.client.FirstPersonHandler;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class MixinCamera {
    @Shadow
    private boolean detached;

    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Shadow
    protected abstract void setRotation(float yaw, float pitch, float roll);

    @Shadow
    protected abstract float getMaxZoom(float distance);

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getEyeHeight()F"))
    private float sccore$vanillaEye(Entity entity, Operation<Float> original) {
        // 保留原版眼高插值，不把上一帧头骨位移再次叠加到第三人称和防穿墙起点。
        return FirstPersonAim.offset(entity) == null ? original.call(entity) : entity.getEyeHeight(entity.getPose());
    }

    @Inject(method = "setup", at = @At("TAIL"))
    private void sccore$applyView(BlockGetter level, Entity entity, boolean thirdPerson, boolean reverse, float partial, CallbackInfo ci) {
        var camera = (Camera) (Object) this;
        var controller = CinematicController.INSTANCE;
        var view = controller.view(camera, partial, base -> {
            detached = false;
            setPosition(base.position());
            setRotation(base.yaw(), base.pitch(), base.roll());
            var eyes = FirstPersonHandler.setup(camera, partial, !controller.returning());
            return eyes == null ? base : new View(base.shotStart(), eyes.position(), eyes.yaw(), eyes.pitch(), eyes.roll(), base.fov(), base.eyeRole());
        });
        if (view != null) {
            detached = !controller.localEyes();
            setPosition(view.position());
            setRotation(view.yaw(), view.pitch(), view.roll());
            return;
        }
        var shot = AnimationCamera.view(camera, partial);
        if (shot != null) {
            detached = true;
            setPosition(shot.focus());
            setRotation(shot.aimYaw(), shot.aimPitch(), 0);
            setPosition(shot.position(getMaxZoom((float) shot.offset().length())));
            setRotation(shot.yaw(), shot.pitch(), shot.roll());
        }
        var firstPerson = FirstPersonHandler.setup(camera, partial, false);
        if (firstPerson != null) {
            setPosition(firstPerson.position());
            setRotation(firstPerson.yaw(), firstPerson.pitch(), firstPerson.roll());
        }
    }
}
