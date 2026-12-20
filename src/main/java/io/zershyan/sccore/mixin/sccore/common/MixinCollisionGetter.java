package io.zershyan.sccore.mixin.sccore.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.features.hitbox.PlayerContacts;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(CollisionGetter.class)
public interface MixinCollisionGetter {
    @WrapOperation(method = "noCollision(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Z", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/CollisionGetter;getEntityCollisions(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<VoxelShape> sccore$overlap(CollisionGetter level, @Nullable Entity entity, AABB area, Operation<List<VoxelShape>> original) {
        if (entity == null || entity.level() != level) return original.call(level, entity, area);
        if (entity instanceof VehicleEntity && PlayerContacts.nearbyPlayer(entity, area)) {
            return PlayerContacts.vehicleObstacles(entity, area);
        }
        // 只替换玩家本体的位置复核，保留蹲起、寻路等自定义探测区域。
        if (entity instanceof Player player && PlayerBody.active(player) && !player.isPassenger()) {
            var box = player.getBoundingBox();
            if (Math.abs(box.getXsize() - area.getXsize()) < 1e-7 && Math.abs(box.getYsize() - area.getYsize()) < 1e-7
                    && Math.abs(box.getZsize() - area.getZsize()) < 1e-7) {
                return PlayerContacts.overlaps(player, area.getBottomCenter(), null);
            }
        }
        return original.call(level, entity, area);
    }
}
