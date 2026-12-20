package io.zershyan.sccore.mixin.sccore.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.features.hitbox.PlayerContacts;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(Entity.class)
public abstract class MixinEntity {
    @WrapOperation(method = "collide", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntityCollisions(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<VoxelShape> sccore$entityObstacles(Level level, Entity entity, AABB area, Operation<List<VoxelShape>> original, Vec3 delta) {
        if (entity instanceof VehicleEntity && PlayerContacts.nearbyPlayer(entity, area)) {
            return PlayerContacts.vehicleObstacles(entity, area);
        }
        if (!(entity instanceof Player player) || !PlayerBody.active(player) || player.isPassenger()) {
            return original.call(level, entity, area);
        }
        var body = PlayerBody.shape(player);
        var search = body.bounds().move(player.position()).expandTowards(delta).expandTowards(0, player.maxUpStep(), 0);
        return PlayerContacts.obstacles(player, body, original.call(level, player, search));
    }

    @ModifyReturnValue(method = "collideWithShapes", at = @At("RETURN"))
    private static Vec3 sccore$finishMove(Vec3 allowed, Vec3 delta, AABB before, List<VoxelShape> shapes) {
        PlayerContacts.finishMove(shapes, allowed);
        return allowed;
    }
}
