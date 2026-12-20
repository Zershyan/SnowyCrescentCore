package io.zershyan.sccore.mixin.yes_steve_model.client;

import com.elfmcys.ysm.capability.PlayerAnimatableCapability;
import com.elfmcys.ysm.client.renderer.CustomPlayerRenderer;
import com.elfmcys.ysm.geckolib3.geo.GeoRenderData;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.zershyan.sccore.compat.yes_steve_model.client.YsmFirstPerson;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(value = CustomPlayerRenderer.class, remap = false)
public abstract class MixinCustomPlayerRenderer {
    @WrapOperation(method = "renderReplacement", at = @At(value = "INVOKE", target = "Lcom/elfmcys/ysm/capability/PlayerAnimatableCapability;update(F)Lcom/elfmcys/ysm/geckolib3/geo/GeoRenderData;"))
    private @Nullable GeoRenderData sccore$preparedBody(PlayerAnimatableCapability owner, float partial, Operation<GeoRenderData> original) {
        var prepared = YsmFirstPerson.preparedBody(owner, partial);
        return prepared != null ? prepared : original.call(owner, partial);
    }
}
