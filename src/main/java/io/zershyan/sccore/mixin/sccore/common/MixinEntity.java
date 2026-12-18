package io.zershyan.sccore.mixin.sccore.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
public abstract class MixinEntity {
    @ModifyReturnValue(method = "collide", at = @At("RETURN"))
    private Vec3 sccore$bodyCollision(Vec3 permitted) {
        return (Object) this instanceof Player player && PlayerBody.active(player) ? PlayerBody.collide(player, permitted) : permitted;
    }
}
