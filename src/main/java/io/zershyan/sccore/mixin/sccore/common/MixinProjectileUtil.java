package io.zershyan.sccore.mixin.sccore.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.zershyan.sccore.features.hitbox.PlayerContacts;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Predicate;

@Mixin(ProjectileUtil.class)
public abstract class MixinProjectileUtil {
    private static final String PICK = "getEntityHitResult(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;D)Lnet/minecraft/world/phys/EntityHitResult;";
    private static final String PROJECTILE = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;";

    @WrapOperation(method = {PICK, PROJECTILE}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> sccore$ordinary(Level level, Entity source, AABB area, Predicate<Entity> filter, Operation<List<Entity>> original) {
        Predicate<Entity> ordinary = entity -> !PlayerContacts.replaces(entity) && filter.test(entity);
        return original.call(level, source, area, ordinary);
    }

    @ModifyReturnValue(method = PICK, at = @At("RETURN"))
    private static @Nullable EntityHitResult sccore$pick(@Nullable EntityHitResult result, Entity source, Vec3 start, Vec3 end,
                                                         AABB area, Predicate<Entity> filter, double distance) {
        return PlayerContacts.nearest(result, source, area, filter, start, end, distance, 0, true);
    }

    @ModifyReturnValue(method = PROJECTILE, at = @At("RETURN"))
    private static @Nullable EntityHitResult sccore$projectile(@Nullable EntityHitResult result, Level level, Entity source, Vec3 start, Vec3 end,
                                                               AABB area, Predicate<Entity> filter, float margin) {
        return PlayerContacts.nearest(result, source, area, filter, start, end, Double.MAX_VALUE, margin, false);
    }
}
