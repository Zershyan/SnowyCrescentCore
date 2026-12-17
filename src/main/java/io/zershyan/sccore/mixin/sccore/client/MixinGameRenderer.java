package io.zershyan.sccore.mixin.sccore.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.zershyan.sccore.features.animation.client.PlayerPoseFrames;
import io.zershyan.sccore.features.cinematics.client.CinematicWorldRender;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer {
    @WrapMethod(method = "renderLevel")
    private void sccore$sampleCinematicEnvironment(DeltaTracker tracker, Operation<Void> original) {
        CinematicWorldRender.render(tracker.getGameTimeDeltaPartialTick(true),
                () -> PlayerPoseFrames.world(() -> original.call(tracker)));
    }
}
