package io.zershyan.sccore.mixin.sccore.common;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.zershyan.sccore.features.cinematics.server.CinematicServer;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.features.hitbox.PlayerContacts;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
public abstract class MixinMob {
    @WrapOperation(method = "isWithinMeleeAttackRange", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/AABB;intersects(Lnet/minecraft/world/phys/AABB;)Z"))
    private boolean sccore$attackRange(AABB range, AABB hitbox, Operation<Boolean> original, LivingEntity target) {
        return target instanceof Player player && PlayerBody.active(player) ? PlayerContacts.touches(player, range) : original.call(range, hitbox);
    }

    @Inject(method = "isEffectiveAi", at = @At("RETURN"), cancellable = true)
    private void sccore$freezeCinematicAi(CallbackInfoReturnable<Boolean> callback) {
        if (callback.getReturnValueZ() && CinematicServer.freezesNpc((Mob) (Object) this)) callback.setReturnValue(false);
    }
}
