package io.zershyan.sccore.mixin.sccore.client;

import io.zershyan.sccore.features.animation.client.AnimationCamera;
import io.zershyan.sccore.features.animation.client.AnimationClient;
import io.zershyan.sccore.handler.client.CinematicClientHandler;
import net.minecraft.client.MouseHandler;
import net.minecraft.util.SmoothDouble;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MixinMouseHandler {
    @Shadow
    @Final
    private SmoothDouble smoothTurnX;

    @Shadow
    @Final
    private SmoothDouble smoothTurnY;

    @Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
    private void sccore$lockTurn(double elapsed, CallbackInfo ci) {
        if (!CinematicClientHandler.locked() && !AnimationClient.controlsMovement() && !AnimationCamera.active()) return;
        smoothTurnX.reset();
        smoothTurnY.reset();
        ci.cancel();
    }
}
