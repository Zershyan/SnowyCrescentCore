package io.zershyan.sccore.mixin.sccore.common;

import io.zershyan.sccore.cinematics.server.CinematicServer;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
public abstract class MixinCinematicMob {
    @Inject(method = "isEffectiveAi", at = @At("RETURN"), cancellable = true)
    private void sccore$freezeCinematicAi(CallbackInfoReturnable<Boolean> callback) {
        if (callback.getReturnValueZ() && CinematicServer.freezesNpc((Mob) (Object) this)) callback.setReturnValue(false);
    }
}
