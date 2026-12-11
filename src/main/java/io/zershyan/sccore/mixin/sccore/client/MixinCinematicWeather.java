package io.zershyan.sccore.mixin.sccore.client;

import io.zershyan.sccore.cinematics.client.CinematicWorldRender;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
public abstract class MixinCinematicWeather {
    @Inject(method = "getRainLevel", at = @At("HEAD"), cancellable = true)
    private void sccore$rain(float partial, CallbackInfoReturnable<Float> callback) {
        Float value = CinematicWorldRender.precipitation((Level) (Object) this, false);
        if (value != null) callback.setReturnValue(value);
    }

    @Inject(method = "getThunderLevel", at = @At("HEAD"), cancellable = true)
    private void sccore$thunder(float partial, CallbackInfoReturnable<Float> callback) {
        Float value = CinematicWorldRender.precipitation((Level) (Object) this, true);
        if (value != null) callback.setReturnValue(value);
    }
}
