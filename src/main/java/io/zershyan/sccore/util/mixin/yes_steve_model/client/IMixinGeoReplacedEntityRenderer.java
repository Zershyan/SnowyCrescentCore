package io.zershyan.sccore.util.mixin.yes_steve_model.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.LivingEntity;

public interface IMixinGeoReplacedEntityRenderer {
    void sccore$setupRotations(LivingEntity player, PoseStack stack, float age, float yaw, float partial, float scale);
}
