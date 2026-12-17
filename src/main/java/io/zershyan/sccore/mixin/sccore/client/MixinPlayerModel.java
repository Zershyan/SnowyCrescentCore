package io.zershyan.sccore.mixin.sccore.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.features.animation.client.vanilla.VanillaAnimation;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerModel.class)
public abstract class MixinPlayerModel {
    @Shadow @Final private boolean slim;

    @Inject(method = "translateToHand", at = @At("HEAD"), cancellable = true)
    private void sccore$hand(HumanoidArm side, PoseStack stack, CallbackInfo ci) {
        var frame = VanillaAnimation.current();
        if (frame != null && frame.hand((PlayerModel<?>) (Object) this, side, stack, slim)) ci.cancel();
    }
}
