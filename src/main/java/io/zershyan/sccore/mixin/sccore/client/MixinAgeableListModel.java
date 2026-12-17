package io.zershyan.sccore.mixin.sccore.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.zershyan.sccore.features.animation.client.vanilla.VanillaAnimation;
import net.minecraft.client.model.AgeableListModel;
import net.minecraft.client.model.HumanoidModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AgeableListModel.class)
public abstract class MixinAgeableListModel {
    @Inject(method = "renderToBuffer", at = @At("HEAD"), cancellable = true)
    private void sccore$segments(PoseStack stack, VertexConsumer out, int light, int overlay, int color, CallbackInfo ci) {
        var frame = VanillaAnimation.current();
        if (frame != null && (Object) this instanceof HumanoidModel<?> model && !model.young
                && frame.draw(model, stack, out, light, overlay, color)) ci.cancel();
    }
}
