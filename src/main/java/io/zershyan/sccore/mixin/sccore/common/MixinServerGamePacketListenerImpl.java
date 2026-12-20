package io.zershyan.sccore.mixin.sccore.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import io.zershyan.sccore.features.cinematics.server.CinematicServer;
import io.zershyan.sccore.features.hitbox.MeleeInput;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.features.hitbox.PlayerContacts;
import io.zershyan.sccore.handler.common.AnimationMovementHandler;
import io.zershyan.sccore.registry.SCCAttachments;
import io.zershyan.sccore.util.mixin.sccore.common.IMixinServerGamePacketListenerImpl;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class MixinServerGamePacketListenerImpl implements IMixinServerGamePacketListenerImpl {
    @Shadow
    public ServerPlayer player;

    @Shadow
    private boolean clientIsFloating;

    @Shadow
    public abstract void ackBlockChangesUpTo(int sequence);

    @Unique
    private boolean sccore$itemRayExpected;

    @Unique
    private boolean sccore$syncingEntityContact;

    @WrapOperation(method = "isPlayerCollidingWithAnythingNew", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/LevelReader;getCollisions(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/lang/Iterable;"))
    private Iterable<VoxelShape> sccore$blockCollisions(LevelReader level, Entity entity, AABB bounds, Operation<Iterable<VoxelShape>> original) {
        return PlayerBody.active(player) ? level.getBlockCollisions(entity, bounds) : original.call(level, entity, bounds);
    }

    @ModifyReturnValue(method = "isPlayerCollidingWithAnythingNew", at = @At("RETURN"))
    private boolean sccore$entityCollisions(boolean blocked, LevelReader level, AABB before, double x, double y, double z) {
        return blocked || PlayerBody.active(player) && !PlayerContacts.overlaps(player, new Vec3(x, y, z), before).isEmpty();
    }

    @WrapOperation(method = "handleMovePlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"))
    private void sccore$trackMove(ServerPlayer actor, MoverType type, Vec3 delta, Operation<Void> original,
                                  @Share("entityContact") LocalBooleanRef contact) {
        if (delta.lengthSqr() == 0 || !PlayerBody.active(actor)) {
            original.call(actor, type, delta);
            return;
        }
        contact.set(PlayerContacts.trackMove(actor, () -> original.call(actor, type, delta)));
    }

    @WrapOperation(method = "handleMovePlayer", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/server/level/ServerPlayer;absMoveTo(DDDFF)V"))
    private void sccore$applyAcceptedMove(ServerPlayer actor, double x, double y, double z, float yaw, float pitch,
                                          Operation<Void> original, @Share("entityContact") LocalBooleanRef contact) {
        if (!contact.get() || actor.distanceToSqr(x, y, z) == 0) {
            original.call(actor, x, y, z, yaw, pitch);
            return;
        }
        // 仅同步已经通过原版复核的实体接触点，后续移动统计与 lastGood 使用同一落点。
        sccore$syncingEntityContact = true;
        try {
            actor.connection.teleport(actor.getX(), actor.getY(), actor.getZ(), yaw, pitch);
        } finally {
            sccore$syncingEntityContact = false;
        }
    }

    @WrapOperation(method = "handleInteract", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private AABB sccore$interactionBounds(Entity target, Operation<AABB> original) {
        return target instanceof Player other && PlayerBody.active(other) ? PlayerContacts.searchBox(other) : original.call(target);
    }

    @WrapOperation(method = "handleInteract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/game/ServerboundInteractPacket;dispatch(Lnet/minecraft/network/protocol/game/ServerboundInteractPacket$Handler;)V"))
    private void sccore$matchAttack(ServerboundInteractPacket packet, ServerboundInteractPacket.Handler handler,
                                    Operation<Void> original, @Local Entity target) {
        original.call(packet, MeleeInput.route(player, target, handler));
    }

    // 骑乘分支只更新朝向，不写入步行分支的 lastGoodZ。
    @Inject(method = "handleMovePlayer", require = 2, at = {
            @At(value = "INVOKE", ordinal = 0, shift = At.Shift.AFTER,
                    target = "Lnet/minecraft/server/level/ServerChunkCache;move(Lnet/minecraft/server/level/ServerPlayer;)V"),
            @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
                    target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;lastGoodZ:D")
    })
    private void sccore$acceptedMovement(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        MeleeInput.afterMove(player, packet);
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
        if (player.server.isSameThread() && packet.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM) {
            MeleeInput.releaseItem(player);
        }
        sccore$acknowledgeLocked(packet.getSequence(), ci);
    }

    @Override
    public void sccore$expectItemRay() {
        sccore$itemRayExpected = true;
    }

    @Inject(method = "handleUseItem", at = @At("HEAD"), cancellable = true)
    private void sccore$beginItemUse(ServerboundUseItemPacket packet, CallbackInfo ci,
                                     @Share("itemRay") LocalBooleanRef expected) {
        if (!player.server.isSameThread()) return;
        expected.set(sccore$itemRayExpected);
        sccore$itemRayExpected = false;
        sccore$acknowledgeLocked(packet.getSequence(), ci);
    }

    @WrapOperation(method = "handleUseItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayerGameMode;useItem(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult sccore$useItem(ServerPlayerGameMode mode, ServerPlayer actor, Level level, ItemStack stack,
                                             InteractionHand hand, Operation<InteractionResult> original,
                                             @Local(argsOnly = true) ServerboundUseItemPacket packet,
                                             @Share("itemRay") LocalBooleanRef expected) {
        return MeleeInput.useItem(actor, hand, packet.getSequence(), expected.get(),
                () -> original.call(mode, actor, level, stack, hand));
    }

    @Inject(method = "handleUseItemOn", at = @At("HEAD"), cancellable = true)
    private void sccore$blockBlockUse(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        sccore$acknowledgeLocked(packet.getSequence(), ci);
    }

    @Inject(method = "teleport(DDDFFLjava/util/Set;)V", at = @At("HEAD"))
    private void sccore$unlockForExternalTeleport(double x, double y, double z, float yaw, float pitch,
                                                  Set<RelativeMovement> relative, CallbackInfo ci) {
        if (sccore$syncingEntityContact) return;
        PlayerBody.onTeleport(player);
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
