package io.zershyan.sccore.mixin.yes_steve_model.client;

import com.elfmcys.ysm.geckolib3.geo.RenderContext;
import com.elfmcys.ysm.util.RenderUtil;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.zershyan.sccore.compat.yes_steve_model.client.YsmFirstPerson;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(value = RenderUtil.class, remap = false)
public abstract class MixinRenderUtil {
    @ModifyReturnValue(method = "extractRenderContext", at = @At("RETURN"))
    private static RenderContext sccore$firstPerson(RenderContext context) {
        return YsmFirstPerson.context(context);
    }
}
