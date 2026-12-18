package io.zershyan.sccore.mixin.sccore.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.zershyan.sccore.features.animation.client.PlayerPoseFrames;
import io.zershyan.sccore.features.cinematics.client.CinematicCompositor;
import io.zershyan.sccore.features.cinematics.client.CinematicWorldRender;
import io.zershyan.sccore.handler.client.CinematicClientHandler;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer {
    @WrapOperation(method = "renderItemInHand", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/CameraType;isFirstPerson()Z"))
    private boolean sccore$cinematicHands(CameraType type, Operation<Boolean> original) {
        return CinematicClientHandler.controlsCamera() ? CinematicClientHandler.localEyes() : original.call(type);
    }

    @WrapMethod(method = "renderLevel")
    private void sccore$sampleCinematicEnvironment(DeltaTracker tracker, Operation<Void> original) {
        float partial = tracker.getGameTimeDeltaPartialTick(true);
        CinematicCompositor.primePreview(partial, () -> CinematicWorldRender.render(partial, () -> original.call(tracker)));
        CinematicWorldRender.render(partial, () -> PlayerPoseFrames.world(() -> original.call(tracker)));
    }
}
