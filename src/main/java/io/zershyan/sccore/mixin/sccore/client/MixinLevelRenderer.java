package io.zershyan.sccore.mixin.sccore.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.features.animation.client.PlayerPoseFrames;
import net.minecraft.client.Camera;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
public abstract class MixinLevelRenderer {
    // 只围绕世界主循环的调用点，不接管其他通道单独调用的 renderEntity。
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderEntity(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
    private void sccore$worldPlayer(LevelRenderer renderer, Entity entity, double x, double y, double z, float partial,
                                    PoseStack stack, MultiBufferSource buffers, Operation<Void> original,
                                    @Local(argsOnly = true) Camera camera) {
        if (entity instanceof AbstractClientPlayer player) {
            PlayerPoseFrames.render(player, camera, stack, buffers, partial,
                    () -> original.call(renderer, entity, x, y, z, partial, stack, buffers));
        } else {
            original.call(renderer, entity, x, y, z, partial, stack, buffers);
        }
    }
}
