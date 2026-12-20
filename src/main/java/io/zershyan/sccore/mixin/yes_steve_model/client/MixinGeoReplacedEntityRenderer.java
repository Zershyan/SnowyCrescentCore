package io.zershyan.sccore.mixin.yes_steve_model.client;

import com.elfmcys.ysm.client.entity.AnimatableEntity;
import com.elfmcys.ysm.client.renderer.CustomPlayerRenderer;
import com.elfmcys.ysm.geckolib3.core.util.Color;
import com.elfmcys.ysm.geckolib3.geo.GeoLayerRenderer;
import com.elfmcys.ysm.geckolib3.geo.GeoRenderData;
import com.elfmcys.ysm.geckolib3.geo.GeoReplacedEntityRenderer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.compat.yes_steve_model.client.YsmBody;
import io.zershyan.sccore.compat.yes_steve_model.client.YsmFirstPerson;
import io.zershyan.sccore.compat.yes_steve_model.client.YsmPose;
import io.zershyan.sccore.util.mixin.yes_steve_model.client.IMixinGeoReplacedEntityRenderer;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(value = GeoReplacedEntityRenderer.class, remap = false)
public abstract class MixinGeoReplacedEntityRenderer implements IMixinGeoReplacedEntityRenderer {
    @Override
    @Invoker("setupRotations")
    public abstract void sccore$setupRotations(LivingEntity player, PoseStack stack, float age, float yaw, float partial, float scale);

    @WrapWithCondition(method = "renderLayer", at = @At(value = "INVOKE", target = "Lcom/elfmcys/ysm/geckolib3/geo/GeoLayerRenderer;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lcom/elfmcys/ysm/client/entity/AnimatableEntity;Lcom/elfmcys/ysm/geckolib3/geo/GeoRenderData;II)V"))
    private boolean sccore$layer(GeoLayerRenderer<?> layer, PoseStack stack, MultiBufferSource buffers, AnimatableEntity<?> actor,
                                 GeoRenderData data, int light, int overlay) {
        return YsmFirstPerson.allowLayer(layer, data);
    }

    @WrapOperation(method = "renderPrepared", at = @At(value = "INVOKE", target = "Lcom/elfmcys/ysm/geckolib3/geo/GeoReplacedEntityRenderer;render(Lcom/elfmcys/ysm/geckolib3/geo/GeoRenderData;Lcom/elfmcys/ysm/client/entity/AnimatableEntity;Lnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILcom/elfmcys/ysm/geckolib3/core/util/Color;)Z"))
    private boolean sccore$body(GeoReplacedEntityRenderer<?, ?> renderer, GeoRenderData data, AnimatableEntity<?> actor,
                                RenderType type, PoseStack stack, MultiBufferSource buffers, int light, int overlay,
                                Color color, Operation<Boolean> original) {
        if (renderer instanceof CustomPlayerRenderer && actor.getEntity() instanceof AbstractClientPlayer player) {
            YsmBody.prepare(player, data, stack);
        }
        boolean drawn = original.call(renderer, data, actor, type, stack, buffers, light, overlay, color);
        if (drawn && renderer instanceof CustomPlayerRenderer && actor.getEntity() instanceof AbstractClientPlayer player) {
            YsmPose.capture(player, data, stack, light);
        }
        return drawn;
    }
}
