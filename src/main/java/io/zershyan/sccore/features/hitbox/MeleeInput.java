package io.zershyan.sccore.features.hitbox;

import io.zershyan.sccore.registry.SCCAttachments;
import net.minecraft.network.protocol.game.ServerboundInteractPacket.Handler;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** 攻击包不带角度，原版可能在同一 tick 稍后才发送转向。每人至多等待一次移动输入。 */
public final class MeleeInput {
    private record Swing(int entityId, UUID targetUuid, Vec3 eye, int tick, ItemStack weapon) {}
    private @Nullable Swing pending;
    private @Nullable Swing resolving;

    public static Handler route(ServerPlayer player, Entity entity, Handler handler) {
        var input = player.getData(SCCAttachments.BODY).melee;
        input.pending = null;
        if (input.resolving != null || !(entity instanceof Player target) || target == player
                || player.isSpectator() || !PlayerBody.active(target)) return handler;
        return new Handler() {
            @Override
            public void onInteraction(InteractionHand hand) {
                if (PlayerContacts.canInteract(player, target, null)) handler.onInteraction(hand);
            }

            @Override
            public void onInteraction(InteractionHand hand, Vec3 point) {
                if (PlayerContacts.canInteract(player, target, point)) handler.onInteraction(hand, point);
            }

            @Override
            public void onAttack() {
                if (PlayerContacts.canAttack(player, target)) {
                    handler.onAttack();
                } else if (player.canInteractWithEntity(PlayerContacts.searchBox(target), 0)) {
                    input.pending = new Swing(target.getId(), target.getUUID(), player.getEyePosition(),
                            player.server.getTickCount(), player.getMainHandItem().copy());
                }
            }
        };
    }

    public static void afterMove(ServerPlayer player, ServerboundMovePlayerPacket movement) {
        var body = player.getExistingDataOrNull(SCCAttachments.BODY);
        if (body == null) return;
        var input = body.melee;
        var swing = input.pending;
        if (swing == null) return;
        input.pending = null;
        if (!movement.hasRotation() || player.server.getTickCount() - swing.tick > 1 || !player.isAlive() || player.isSpectator()) return;
        var level = player.serverLevel();
        var weapon = player.getMainHandItem();
        if (!ItemStack.matches(swing.weapon, weapon) || !weapon.isItemEnabled(level.enabledFeatures())) return;
        if (!(level.getEntity(swing.entityId) instanceof Player target) || !target.getUUID().equals(swing.targetUuid)
                || !PlayerBody.active(target) || !level.getWorldBorder().isWithinBounds(target.blockPosition())
                || !player.canInteractWithEntity(PlayerContacts.searchBox(target), 0)) return;
        // 只结算攻击，让攻击事件复核射线；重放交互包会覆盖后到的潜行输入。
        input.resolving = swing;
        try {
            player.attack(target);
        } finally {
            input.resolving = null;
        }
    }

    static Vec3 attackOrigin(ServerPlayer player, Player target, Vec3 current) {
        var body = player.getExistingDataOrNull(SCCAttachments.BODY);
        var swing = body == null ? null : body.melee.resolving;
        return swing != null && target.getUUID().equals(swing.targetUuid) ? swing.eye : current;
    }
}
