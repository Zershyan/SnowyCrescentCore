package io.zershyan.sccore.mixin.yes_steve_model.client;

import com.elfmcys.ysm.capability.PlayerAnimatableCapability;
import io.zershyan.sccore.compat.yes_steve_model.client.YsmRig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(value = PlayerAnimatableCapability.class, remap = false)
public abstract class MixinPlayerAnimatableCapability {
    @Inject(method = "prepareStateInputs", at = @At("TAIL"))
    private void sccore$prepare(CallbackInfo ci) {
        YsmRig.prepare((PlayerAnimatableCapability) (Object) this);
    }
}
