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

/** 攻击和普通交互不带角度，至多等待下一次已接受的移动输入。 */
public final class MeleeInput {
    private record Click(int entityId, UUID targetUuid, Vec3 eye, int tick, InteractionHand hand, ItemStack item) {
        Click(ServerPlayer player, Player target, InteractionHand hand) {
            this(target.getId(), target.getUUID(), player.getEyePosition(), player.server.getTickCount(), hand, player.getItemInHand(hand).copy());
        }

        @Nullable Player resolve(ServerPlayer player) {
            if (player.server.getTickCount() - tick > 1 || !player.isAlive() || player.isSpectator()) return null;
            var level = player.serverLevel();
            var held = player.getItemInHand(hand);
            if (!ItemStack.matches(item, held) || !held.isItemEnabled(level.enabledFeatures())) return null;
            if (!(level.getEntity(entityId) instanceof Player target) || !target.getUUID().equals(targetUuid)
                    || !PlayerBody.active(target) || !level.getWorldBorder().isWithinBounds(target.blockPosition())
                    || !player.canInteractWithEntity(PlayerContacts.searchBox(target), 0)) return null;
            return target;
        }
    }

    private record Part(Click click, Vec3 point) {}

    private record Use(Part part, Handler handler) {
        void retry(ServerPlayer player) {
            var click = part.click;
            var target = click.resolve(player);
            if (target == null || !PlayerContacts.canInteractAt(player, target, part.point)) return;
            if (PlayerContacts.canAim(player, target, click.eye)) handler.onInteraction(click.hand);
        }
    }

    private record Attack(Player target, InteractionRay ray) {}

    private @Nullable Click attack;
    private @Nullable Attack resolving;
    private @Nullable Part lastPart;
    private @Nullable Use mainUse;
    private @Nullable Use offUse;

    private void clear() {
        attack = null;
        lastPart = null;
        mainUse = null;
        offUse = null;
    }

    public static Handler route(ServerPlayer player, Entity entity, Handler handler) {
        var input = player.getData(SCCAttachments.BODY).melee;
        var part = input.lastPart;
        var main = input.mainUse;
        input.clear();
        var ray = InteractionRay.take(player, false, entity.getId());
        if (input.resolving != null || !(entity instanceof Player target) || target == player
                || player.isSpectator() || !PlayerBody.active(target)) return handler;
        return new Handler() {
            // 客户端可能在同一转向包前依次尝试主手和副手。
            private void keepMainHand(InteractionHand hand) {
                if (hand == InteractionHand.OFF_HAND && main != null && main.part.click.resolve(player) == target) {
                    input.mainUse = main;
                }
            }

            @Override
            public void onInteraction(InteractionHand hand) {
                keepMainHand(hand);
                if (PlayerContacts.canAim(player, target, player.getEyePosition())) {
                    handler.onInteraction(hand);
                } else if (part != null && part.click.hand == hand && part.click.resolve(player) == target) {
                    var use = new Use(part, handler);
                    if (hand == InteractionHand.MAIN_HAND) input.mainUse = use;
                    else input.offUse = use;
                }
            }

            @Override
            public void onInteraction(InteractionHand hand, Vec3 point) {
                keepMainHand(hand);
                if (!PlayerContacts.canInteractAt(player, target, point)) return;
                input.lastPart = new Part(new Click(player, target, hand), point);
                handler.onInteraction(hand, point);
            }

            @Override
            public void onAttack() {
                if (ray != null) {
                    if (PlayerContacts.picks(player, target, ray)) input.resolve(target, ray, handler::onAttack);
                } else if (PlayerContacts.canAttack(player, target)) {
                    handler.onAttack();
                } else if (player.canInteractWithEntity(PlayerContacts.searchBox(target), 0)) {
                    input.attack = new Click(player, target, InteractionHand.MAIN_HAND);
                }
            }
        };
    }

    public static void afterMove(ServerPlayer player, ServerboundMovePlayerPacket movement) {
        var body = player.getExistingDataOrNull(SCCAttachments.BODY);
        if (body == null) return;
        var input = body.melee;
        var attack = input.attack;
        var main = input.mainUse;
        var off = input.offUse;
        input.clear();
        if (!movement.hasRotation()) return;
        // 不重放交互包，保留后到的潜行状态、原版交互事件和挥手结算。
        if (main != null) main.retry(player);
        if (off != null && player.getExistingDataOrNull(SCCAttachments.BODY) == body) off.retry(player);
        if (attack == null) return;
        var target = attack.resolve(player);
        if (target == null) return;
        input.resolve(target, new InteractionRay(attack.eye, player.getLookAngle()), () -> player.attack(target));
    }

    private void resolve(Player target, InteractionRay ray, Runnable attack) {
        resolving = new Attack(target, ray);
        try {
            attack.run();
        } finally {
            resolving = null;
        }
    }

    static InteractionRay attackRay(ServerPlayer player, Player target, Vec3 current) {
        var body = player.getExistingDataOrNull(SCCAttachments.BODY);
        var attack = body == null ? null : body.melee.resolving;
        return attack != null && attack.target == target ? attack.ray : new InteractionRay(current, player.getLookAngle());
    }
}
