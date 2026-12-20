package io.zershyan.sccore.mixin.sccore.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.zershyan.sccore.features.hitbox.PlayerContacts;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Predicate;

@Mixin({Boat.class, AbstractMinecart.class})
public abstract class MixinVehicle {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private List<Entity> sccore$push(Level level, Entity vehicle, AABB area, Predicate<Entity> filter, Operation<List<Entity>> original) {
        Predicate<Entity> touching = entity -> PlayerContacts.touches(entity, area);
        return original.call(level, vehicle, PlayerContacts.pushArea(vehicle, area), touching.and(filter));
    }
}
