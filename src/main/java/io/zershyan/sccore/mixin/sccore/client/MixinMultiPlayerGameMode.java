package io.zershyan.sccore.mixin.sccore.client;

import com.llamalad7.mixinextras.sugar.Local;
import io.zershyan.sccore.features.animation.client.FirstPersonAim;
import io.zershyan.sccore.features.hitbox.InteractionRay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.prediction.PredictiveAction;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiPlayerGameMode.class)
public abstract class MixinMultiPlayerGameMode {
    @Inject(method = "attack", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private void sccore$attack(Player player, Entity target, CallbackInfo ci) {
        if (!(target instanceof Player) || target != Minecraft.getInstance().crosshairPickEntity) return;
        var ray = FirstPersonAim.current(player);
        if (ray != null && player instanceof LocalPlayer local && local.connection.hasChannel(InteractionRay.Input.TYPE)) {
            PacketDistributor.sendToServer(new InteractionRay.Input(false, target.getId(), ray));
        }
    }

    @ModifyArg(method = "useItem", index = 1, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;startPrediction(Lnet/minecraft/client/multiplayer/ClientLevel;Lnet/minecraft/client/multiplayer/prediction/PredictiveAction;)V"))
    private PredictiveAction sccore$use(PredictiveAction action, @Local(argsOnly = true) Player player) {
        var ray = FirstPersonAim.current(player);
        if (ray == null || !(player instanceof LocalPlayer local)) return action;
        return sequence -> FirstPersonAim.withVanillaEyes(() -> {
            if (!local.connection.hasChannel(InteractionRay.Input.TYPE)) return action.predict(sequence);
            return ray.useItem(player, () -> action.predict(sequence),
                    () -> PacketDistributor.sendToServer(new InteractionRay.Input(true, sequence, ray)));
        });
    }
}
