package io.zershyan.sccore.mixin.sccore.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.zershyan.sccore.features.animation.client.AnimationCamera;
import io.zershyan.sccore.features.animation.client.HeadLook;
import io.zershyan.sccore.handler.client.CinematicClientHandler;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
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
        if (!CinematicClientHandler.locked() && !AnimationCamera.active()) return;
        smoothTurnX.reset();
        smoothTurnY.reset();
        ci.cancel();
    }

    @WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void sccore$turn(LocalPlayer player, double dx, double dy, Operation<Void> original) {
        var look = HeadLook.turn(player, dx, dy);
        double x = look.turnYaw(player, dx);
        double y = look.turnPitch(player, dy);
        if (x != dx || look.yawLocked()) smoothTurnX.reset();
        if (y != dy || look.pitchLocked()) smoothTurnY.reset();
        if (!look.yawLocked() || !look.pitchLocked()) original.call(player, x, y);
    }
}
