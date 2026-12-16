package io.zershyan.sccore.mixin.sccore.client;

import io.zershyan.sccore.animation.client.AnimationCamera;
import io.zershyan.sccore.animation.client.vanilla.FirstPersonHandler;
import io.zershyan.sccore.cinematics.client.CinematicClientHandler;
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
public abstract class MixinCinematicCamera {
    @Shadow
    private boolean detached;

    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Shadow
    protected abstract void setRotation(float yaw, float pitch, float roll);

    @Shadow
    protected abstract float getMaxZoom(float distance);

    @Inject(method = "setup", at = @At("TAIL"))
    private void sccore$applyView(BlockGetter level, Entity entity, boolean thirdPerson, boolean reverse, float partial, CallbackInfo ci) {
        var camera = (Camera) (Object) this;
        var view = CinematicClientHandler.view(camera, partial);
        if (view != null) {
            detached = true;
            setPosition(view.position());
            setRotation(view.yaw(), view.pitch(), view.roll());
        } else {
            var shot = AnimationCamera.view(camera, partial);
            if (shot != null) {
                detached = true;
                setPosition(shot.focus());
                setRotation(shot.aimYaw(), shot.aimPitch(), 0);
                setPosition(shot.position(getMaxZoom((float) shot.offset().length())));
                setRotation(shot.yaw(), shot.pitch(), shot.roll());
            }
        }
        var firstPerson = FirstPersonHandler.setup(camera, partial);
        if (firstPerson != null) {
            setPosition(firstPerson.position());
            setRotation(firstPerson.yaw(), firstPerson.pitch(), firstPerson.roll());
        }
    }
}
