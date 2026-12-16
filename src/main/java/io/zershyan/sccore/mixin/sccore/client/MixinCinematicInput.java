package io.zershyan.sccore.mixin.sccore.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.zershyan.sccore.animation.client.AnimationCamera;
import io.zershyan.sccore.cinematics.client.CinematicClientHandler;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Minecraft.class)
public abstract class MixinCinematicInput {
    @Shadow
    @Final
    public Options options;

    @WrapOperation(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;consumeClick()Z"))
    private boolean sccore$blockGameplayKeys(KeyMapping key, Operation<Boolean> original) {
        boolean clicked = original.call(key);
        if (!clicked) return false;
        if (key == options.keyTogglePerspective) return !CinematicClientHandler.controlsCamera() && !AnimationCamera.active();
        if (!CinematicClientHandler.locked()) return true;
        return key == options.keyChat || key == options.keyCommand || key == options.keySocialInteractions || key == options.keyAdvancements;
    }
}
