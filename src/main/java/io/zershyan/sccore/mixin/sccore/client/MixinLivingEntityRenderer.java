package io.zershyan.sccore.mixin.sccore.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.features.animation.client.vanilla.VanillaAnimation;
import io.zershyan.sccore.features.animation.client.vanilla.VanillaPose;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.features.hitbox.client.ClientBody;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
public abstract class MixinLivingEntityRenderer {
    private static final String RENDER = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
    @Shadow protected EntityModel<?> model;

    @WrapMethod(method = RENDER)
    private void sccore$render(LivingEntity entity, float yaw, float partial, PoseStack stack, MultiBufferSource buffers,
                               int light, Operation<Void> original) {
        if (entity instanceof AbstractClientPlayer player && model instanceof PlayerModel<?> humanoid) {
            VanillaAnimation.render(player, humanoid, partial, () -> original.call(entity, yaw, partial, stack, buffers, light));
        } else if (VanillaAnimation.current() != null) {
            VanillaAnimation.render(null, null, partial, () -> original.call(entity, yaw, partial, stack, buffers, light));
        } else {
            original.call(entity, yaw, partial, stack, buffers, light);
        }
    }

    @Inject(method = RENDER, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V", shift = At.Shift.AFTER))
    private void sccore$root(LivingEntity entity, float yaw, float partial, PoseStack stack, MultiBufferSource buffers,
                             int light, CallbackInfo ci) {
        var frame = VanillaAnimation.current();
        if (entity instanceof AbstractClientPlayer player && model instanceof PlayerModel<?> body && !body.young) {
            ClientBody.prepare(player, body, stack, frame == null ? PlayerBody.REST : frame.pose(), partial);
        }
        if (frame != null) frame.root(stack);
    }

    @Inject(method = RENDER, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/EntityModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"))
    private void sccore$playerPose(LivingEntity entity, float yaw, float partial, PoseStack stack, MultiBufferSource buffers,
                                  int light, CallbackInfo ci) {
        if (entity instanceof AbstractClientPlayer player && model instanceof PlayerModel<?> body && !body.young) {
            VanillaPose.capture(player, body, stack, light, VanillaAnimation.current());
        }
    }
}
