package io.zershyan.sccore.mixin.sccore.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.zershyan.sccore.features.hitbox.PlayerContacts;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;

@Mixin(LivingEntity.class)
public abstract class MixinLivingEntity {
    @ModifyExpressionValue(method = "pushEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private AABB sccore$contactBounds(AABB vanilla) {
        return PlayerContacts.pushArea((LivingEntity) (Object) this, vanilla);
    }

    @ModifyExpressionValue(method = "pushEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntitySelector;pushableBy(Lnet/minecraft/world/entity/Entity;)Ljava/util/function/Predicate;"))
    private Predicate<Entity> sccore$touching(Predicate<Entity> original) {
        var self = (LivingEntity) (Object) this;
        return original.and(other -> PlayerContacts.touching(self, other));
    }
}
