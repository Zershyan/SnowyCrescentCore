package io.zershyan.sccore.mixin.sccore.client;

import io.zershyan.sccore.features.cinematics.client.CinematicWorldRender;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientLevel.ClientLevelData.class)
public abstract class MixinClientLevelData {
    @Inject(method = "getDayTime", at = @At("HEAD"), cancellable = true)
    private void sccore$skyTime(CallbackInfoReturnable<Long> callback) {
        Integer time = CinematicWorldRender.dayTime(this);
        if (time != null) callback.setReturnValue(time.longValue());
    }
}
