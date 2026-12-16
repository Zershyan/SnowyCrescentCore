package io.zershyan.sccore.mixin.yes_steve_model.client;

import com.elfmcys.ysm.geckolib3.geo.animated.GeoModelState;
import com.elfmcys.ysm.geckolib3.model.AnimatedGeoModel;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.zershyan.sccore.compat.yes_steve_model.client.YsmRig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(value = GeoModelState.class, remap = false)
public abstract class MixinGeoModelState {
    @WrapMethod(method = "extract")
    private boolean sccore$extract(AnimatedGeoModel model, Operation<Boolean> original) {
        return YsmRig.extract(model, () -> original.call(model));
    }
}
