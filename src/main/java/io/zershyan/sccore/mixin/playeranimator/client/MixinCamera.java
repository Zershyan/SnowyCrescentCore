package io.zershyan.sccore.mixin.playeranimator.client;

import io.zershyan.sccore.cinematics.client.CinematicClientHandler;
import io.zershyan.sccore.compat.animation.client.FirstPersonCamera;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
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
    @Unique
    private final FirstPersonCamera sccore$firstPersonCamera = new FirstPersonCamera();

    @Shadow
    protected abstract void setRotation(float yaw, float pitch, float roll);

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Inject(method = "setup", at = @At("TAIL"))
    private void sccore$followAnimatedHead(BlockGetter level, Entity entity, boolean detached, boolean reverse,
                                          float partialTick, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        Camera camera = Camera.class.cast(this);
        if (camera != minecraft.gameRenderer.getMainCamera()) return;

        LocalPlayer player = minecraft.player;
        if (CinematicClientHandler.controlsCamera() || player == null || entity != player || detached || reverse
                || !minecraft.options.getCameraType().isFirstPerson() || !player.isAlive() || player.isSleeping()
                || player.isSpectator()) {
            sccore$firstPersonCamera.reset();
            return;
        }

        float frameTicks = minecraft.isPaused() ? 0f : minecraft.getTimer().getRealtimeDeltaTicks();
        FirstPersonCamera.View view = sccore$firstPersonCamera.update(camera, player, partialTick, frameTicks);
        if (view == null) return;

        Vec3 position = view.position();
        setPosition(position.x, position.y, position.z);
        setRotation(view.yaw(), view.pitch(), view.roll());
    }

    @Inject(method = "reset", at = @At("TAIL"))
    private void sccore$resetHeadCamera(CallbackInfo ci) {
        sccore$firstPersonCamera.reset();
    }
}
