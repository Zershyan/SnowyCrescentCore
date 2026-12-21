package io.zershyan.sccore.mixin.sccore.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.zershyan.sccore.features.animation.client.AnimationCamera;
import io.zershyan.sccore.features.animation.client.CameraTransition;
import io.zershyan.sccore.features.animation.client.FirstPersonAim;
import io.zershyan.sccore.features.cinematics.CinematicSampler.View;
import io.zershyan.sccore.features.cinematics.client.CinematicController;
import io.zershyan.sccore.handler.client.FirstPersonHandler;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class MixinCamera {
    @Shadow
    private boolean detached;

    @Shadow
    private float eyeHeight;

    @Shadow
    private float eyeHeightOld;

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

    @Inject(method = "reset", at = @At("TAIL"))
    private void sccore$resetView(CallbackInfo ci) {
        if ((Object) this == Minecraft.getInstance().gameRenderer.getMainCamera()) FirstPersonHandler.resetCamera();
    }

    @Inject(method = "setup", at = @At("TAIL"))
    private void sccore$applyView(BlockGetter level, Entity entity, boolean thirdPerson, boolean reverse, float partial, CallbackInfo ci) {
        var camera = (Camera) (Object) this;
        if (camera != Minecraft.getInstance().gameRenderer.getMainCamera()) return;
        var controller = CinematicController.INSTANCE;
        var view = controller.view(camera, partial, base -> {
            detached = false;
            setPosition(base.position());
            setRotation(base.yaw(), base.pitch(), base.roll());
            var eyes = FirstPersonHandler.setup(camera, partial, !controller.returning());
            return eyes == null ? base : new View(base.shotStart(), eyes.position(), eyes.yaw(), eyes.pitch(), eyes.roll(), base.fov(), base.eyeRole());
        });
        if (view != null) {
            if (!controller.capturingTransitionSource()) CameraTransition.reset();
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
        var firstPerson = detached ? null : FirstPersonHandler.setup(camera, partial, false);
        if (firstPerson != null) {
            setPosition(firstPerson.position());
            setRotation(firstPerson.yaw(), firstPerson.pitch(), firstPerson.roll());
        }
        var eyes = entity.getPosition(partial).add(0, Mth.lerp(partial, eyeHeightOld, eyeHeight), 0);
        var frame = CameraTransition.view(camera, eyes, shot, firstPerson != null, offset -> sccore$clip(eyes, offset));
        if (frame == null) return;
        boolean leavingEyes = detached && !frame.detached();
        detached = frame.detached();
        setPosition(eyes.add(frame.offset()));
        setRotation(frame.angles().yaw(), frame.angles().pitch(), frame.angles().roll());
        FirstPersonHandler.followCamera(camera, frame, leavingEyes);
    }

    @Unique
    private Vec3 sccore$clip(Vec3 eyes, Vec3 offset) {
        double distance = offset.length();
        if (distance < 1e-5) return offset;
        setPosition(eyes);
        setRotation((float) Math.toDegrees(Math.atan2(offset.x, -offset.z)),
                (float) Math.toDegrees(Math.atan2(offset.y, offset.horizontalDistance())), 0);
        float limit = getMaxZoom((float) distance);
        return limit < (float) distance ? offset.scale(limit / distance) : offset;
    }
}
