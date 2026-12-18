package io.zershyan.sccore.mixin.sccore.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.zershyan.sccore.features.cinematics.server.CinematicServer;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.features.hitbox.PlayerContacts;
import io.zershyan.sccore.handler.common.AnimationMovementHandler;
import io.zershyan.sccore.registry.SCCAttachments;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class MixinServerGamePacketListenerImpl {
    @Shadow
    public ServerPlayer player;

    @Shadow
    private boolean clientIsFloating;

    @Shadow
    public abstract void ackBlockChangesUpTo(int sequence);

    @ModifyReturnValue(method = "isPlayerCollidingWithAnythingNew", at = @At("RETURN"))
    private boolean sccore$preventMovementOverride(boolean vanilla, LevelReader level, AABB before, double x, double y, double z) {
        // 原版可能将已经被墙或地板截断的位移用包内终点覆盖；忽略 move 自身丢弃的微小位移。
        return vanilla || PlayerBody.active(player) && player.distanceToSqr(x, y, z) > 1e-7;
    }

    @WrapOperation(method = "handleInteract", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private AABB sccore$interactionBounds(Entity target, Operation<AABB> original) {
        return target instanceof Player other && PlayerBody.active(other) ? PlayerContacts.searchBox(other) : original.call(target);
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"), cancellable = true)
    private void sccore$animationMovement(CallbackInfo ci) {
        if (!player.server.isSameThread() || !player.hasData(SCCAttachments.MOVEMENT)) return;
        clientIsFloating = false;
        ci.cancel();
    }

    @Inject(method = {"handleMovePlayer", "handleMoveVehicle", "handlePlayerInput", "handlePlayerCommand", "handleInteract",
            "handleAnimate", "handlePickItem", "handleSetCarriedItem", "handleContainerClick", "handleSetCreativeModeSlot",
            "handlePlaceRecipe", "handleContainerButtonClick", "handleContainerSlotStateChanged", "handleTeleportToEntityPacket"},
            at = @At("HEAD"), cancellable = true)
    private void sccore$blockGameplay(CallbackInfo ci) {
        if (player.server.isSameThread() && CinematicServer.locked(player)) ci.cancel();
    }

    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void sccore$blockActions(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        sccore$acknowledgeLocked(packet.getSequence(), ci);
    }

    @Inject(method = "handleUseItem", at = @At("HEAD"), cancellable = true)
    private void sccore$blockItemUse(ServerboundUseItemPacket packet, CallbackInfo ci) {
        sccore$acknowledgeLocked(packet.getSequence(), ci);
    }

    @Inject(method = "handleUseItemOn", at = @At("HEAD"), cancellable = true)
    private void sccore$blockBlockUse(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        sccore$acknowledgeLocked(packet.getSequence(), ci);
    }

    @Inject(method = "teleport(DDDFFLjava/util/Set;)V", at = @At("HEAD"))
    private void sccore$unlockForExternalTeleport(double x, double y, double z, float yaw, float pitch,
                                                  Set<RelativeMovement> relative, CallbackInfo ci) {
        player.removeData(SCCAttachments.BODY);
        AnimationMovementHandler.interrupt(player);
        CinematicServer.externalTeleport(player);
    }

    @Unique
    private void sccore$acknowledgeLocked(int sequence, CallbackInfo ci) {
        if (!player.server.isSameThread() || !CinematicServer.locked(player)) return;
        ackBlockChangesUpTo(sequence);
        ci.cancel();
    }
}
