package io.zershyan.sccore.mixin.sccore.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.features.hitbox.PlayerContacts;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(Player.class)
public abstract class MixinPlayer {
    @WrapOperation(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<Entity> sccore$touch(Level level, Entity entity, AABB area, Operation<List<Entity>> original) {
        if (!(entity instanceof Player player) || !PlayerBody.active(player) || player.isPassenger()) {
            return original.call(level, entity, area);
        }
        var search = PlayerContacts.searchBox(player).inflate(1, 0.5, 1);
        var candidates = original.call(level, entity, search);
        if (candidates.isEmpty()) return candidates;
        return candidates.stream().filter(other -> PlayerContacts.touches(player, other.getBoundingBox().inflate(1, 0.5, 1))).toList();
    }

    @WrapOperation(method = "attack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<LivingEntity> sccore$sweep(Level level, Class<LivingEntity> type, AABB area, Operation<List<LivingEntity>> original) {
        var player = (Player) (Object) this;
        if (!PlayerContacts.nearbyPlayer(player, area)) return original.call(level, type, area);
        var candidates = original.call(level, type, PlayerContacts.withPlayerReach(area));
        return candidates.stream().filter(other -> PlayerContacts.touches(other, area)).toList();
    }
}
