package io.zershyan.sccore.mixin.sccore.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import io.zershyan.sccore.features.animation.client.FirstPersonAim;
import io.zershyan.sccore.features.animation.client.PlayerPoseFrames;
import io.zershyan.sccore.features.cinematics.client.CinematicCompositor;
import io.zershyan.sccore.features.cinematics.client.CinematicWorldRender;
import io.zershyan.sccore.handler.client.CinematicClientHandler;
import io.zershyan.sccore.handler.client.FirstPersonHandler;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer {
    private static final String PICK = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;";

    @Shadow protected abstract boolean shouldRenderBlockOutline();

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;pick(F)V"))
    private void sccore$deferPick(GameRenderer renderer, float partial, Operation<Void> original, @Share("deferred") LocalBooleanRef deferred) {
        deferred.set(FirstPersonAim.deferPick());
        if (!deferred.get()) original.call(renderer, partial);
    }

    @ModifyArg(method = "renderLevel", index = 1, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V"))
    private boolean sccore$projectedPick(DeltaTracker tracker, boolean outline, Camera camera, GameRenderer renderer,
                                         LightTexture light, Matrix4f view, Matrix4f projection, @Share("deferred") LocalBooleanRef deferred) {
        if (!deferred.get()) return outline;
        FirstPersonHandler.captureAim(camera, projection, view);
        renderer.pick(tracker.getGameTimeDeltaPartialTick(true));
        return shouldRenderBlockOutline();
    }

    @WrapMethod(method = PICK)
    private HitResult sccore$pick(Entity entity, double blocks, double entities, float partial, Operation<HitResult> original) {
        return FirstPersonAim.pick(entity, () -> original.call(entity, blocks, entities, partial));
    }

    @WrapOperation(method = PICK,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private AABB sccore$searchFromEyes(Entity entity, Operation<AABB> original) {
        var bounds = original.call(entity);
        var ray = FirstPersonAim.picking(entity);
        return ray == null ? bounds : bounds.minmax(new AABB(ray.origin(), ray.origin()));
    }

    @WrapOperation(method = "renderItemInHand", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/CameraType;isFirstPerson()Z"))
    private boolean sccore$firstPersonView(CameraType type, Operation<Boolean> original) {
        if (CinematicClientHandler.controlsCamera()) return CinematicClientHandler.localEyes();
        return FirstPersonHandler.firstPerson(original.call(type));
    }

    @WrapMethod(method = "renderLevel")
    private void sccore$sampleCinematicEnvironment(DeltaTracker tracker, Operation<Void> original) {
        float partial = tracker.getGameTimeDeltaPartialTick(true);
        CinematicCompositor.primePreview(partial, () -> CinematicWorldRender.render(partial, () -> original.call(tracker)));
        CinematicWorldRender.render(partial, () -> PlayerPoseFrames.world(() -> original.call(tracker)));
    }
}
