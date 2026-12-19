package io.zershyan.sccore.mixin.sccore.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.features.hitbox.client.BodyDebug;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
public abstract class MixinEntityRenderDispatcher {
    @Inject(method = "renderHitbox", at = @At("TAIL"))
    private static void sccore$body(PoseStack stack, VertexConsumer buffer, Entity entity, float partial,
                                    float red, float green, float blue, CallbackInfo ci) {
        if (entity instanceof Player player && player.level().isClientSide && PlayerBody.active(player)) {
            BodyDebug.draw(player, stack, buffer);
        }
    }
}
