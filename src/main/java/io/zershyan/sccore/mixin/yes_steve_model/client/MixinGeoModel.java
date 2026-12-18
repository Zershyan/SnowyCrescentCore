package io.zershyan.sccore.mixin.yes_steve_model.client;

import com.elfmcys.ysm.geckolib3.geo.render.built.GeoLocatorType;
import com.elfmcys.ysm.geckolib3.geo.render.built.GeoModel;
import com.elfmcys.ysm.natives.render.NativeBakedModel;
import com.elfmcys.ysm.proto.mixel.asset.model.data.GeoModelProto;
import io.zershyan.sccore.compat.yes_steve_model.client.YsmBody;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(value = GeoModel.class, remap = false)
public abstract class MixinGeoModel {
    @Inject(method = "<init>(Ljava/lang/String;Lcom/elfmcys/ysm/proto/mixel/asset/model/data/GeoModelProto;Lcom/elfmcys/ysm/geckolib3/geo/render/built/GeoLocatorType;Lcom/elfmcys/ysm/natives/render/NativeBakedModel$ModelResult;)V", at = @At("RETURN"))
    private void sccore$geometry(String id, GeoModelProto proto, GeoLocatorType type, NativeBakedModel.ModelResult result, CallbackInfo ci) {
        YsmBody.bake((GeoModel) (Object) this, proto);
    }
}
