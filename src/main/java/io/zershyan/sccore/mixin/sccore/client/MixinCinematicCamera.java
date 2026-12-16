package io.zershyan.sccore.mixin.sccore.client;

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

    @Inject(method = "setup", at = @At("TAIL"))
    private void sccore$applyView(BlockGetter level, Entity entity, boolean thirdPerson, boolean reverse, float partial, CallbackInfo ci) {
        var camera = (Camera) (Object) this;
        var view = CinematicClientHandler.view(camera, partial);
        if (view != null) {
            detached = true;
            setPosition(view.position());
            setRotation(view.yaw(), view.pitch(), view.roll());
        }
        var firstPerson = FirstPersonHandler.setup(camera, partial);
        if (firstPerson != null) {
            setPosition(firstPerson.position());
            setRotation(firstPerson.yaw(), firstPerson.pitch(), firstPerson.roll());
        }
    }
}
