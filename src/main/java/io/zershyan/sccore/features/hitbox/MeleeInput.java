package io.zershyan.sccore.features.hitbox;

import io.zershyan.sccore.registry.SCCAttachments;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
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
    private record Swing(ServerboundInteractPacket packet, UUID target, Vec3 eye, int tick, ItemStack weapon) {}
    private @Nullable Swing pending;
    private @Nullable Swing resolving;

    public static Handler route(ServerPlayer player, Entity entity, ServerboundInteractPacket packet, Handler handler) {
        var input = player.getData(SCCAttachments.BODY).melee;
        input.pending = null;
        if (input.resolving != null || !(entity instanceof Player target) || target == player
                || player.isSpectator() || !PlayerBody.active(target)) return handler;
        return new Handler() {
            @Override
            public void onInteraction(InteractionHand hand) { handler.onInteraction(hand); }

            @Override
            public void onInteraction(InteractionHand hand, Vec3 point) { handler.onInteraction(hand, point); }

            @Override
            public void onAttack() {
                var eye = player.getEyePosition();
                if (PlayerContacts.aimedPoint(player, target, eye) != null) {
                    handler.onAttack();
                } else if (player.canInteractWithEntity(PlayerContacts.searchBox(target), 0)) {
                    input.pending = new Swing(packet, target.getUUID(), eye, player.server.getTickCount(), player.getMainHandItem().copy());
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
        if (!movement.hasRotation() || player.server.getTickCount() - swing.tick > 1 || !player.isAlive() || player.isSpectator()
                || !ItemStack.matches(swing.weapon, player.getMainHandItem())) return;
        var entity = swing.packet.getTarget(player.serverLevel());
        if (!(entity instanceof Player target) || !target.getUUID().equals(swing.target) || !PlayerBody.active(target)) return;
        // 重新经过原版交互校验和攻击事件，不直接造成伤害，也不允许再次排队。
        input.resolving = swing;
        try {
            swing.packet.handle(player.connection);
        } finally {
            input.resolving = null;
        }
    }

    static Vec3 attackOrigin(ServerPlayer player, Player target, Vec3 current) {
        var body = player.getExistingDataOrNull(SCCAttachments.BODY);
        var swing = body == null ? null : body.melee.resolving;
        return swing != null && target.getUUID().equals(swing.target) ? swing.eye : current;
    }
}
