package io.zershyan.sccore.features.hitbox;

import io.zershyan.sccore.registry.SCCAttachments;
import io.zershyan.sccore.util.mixin.sccore.common.IMixinServerInteractionHandler;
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

        boolean expired(ServerPlayer player) {
            return player.server.getTickCount() - tick > 1;
        }

        boolean matches(ServerPlayer player, Player target) {
            return !expired(player) && entityId == target.getId() && targetUuid.equals(target.getUUID());
        }

        @Nullable Player resolve(ServerPlayer player) {
            if (expired(player) || !player.isAlive() || player.isSpectator()) return null;
            var level = player.serverLevel();
            var held = player.getItemInHand(hand);
            if (!ItemStack.matches(item, held) || !held.isItemEnabled(level.enabledFeatures())) return null;
            if (!(level.getEntity(entityId) instanceof Player target) || !target.getUUID().equals(targetUuid)
                    || !PlayerBody.active(target) || !level.getWorldBorder().isWithinBounds(target.blockPosition())
                    || !player.canInteractWithEntity(PlayerContacts.searchBox(target), 0)) return null;
            return target;
        }
    }

    private record Completion(Click click, boolean part) {
        boolean blocks(InteractionHand nextHand, boolean nextPart) {
            return nextHand == click.hand ? part && !nextPart : nextHand == InteractionHand.OFF_HAND;
        }
    }

    private record Use(Click click, Vec3 point, @Nullable Handler part, @Nullable Handler normal) {
        boolean retryAndPass(ServerPlayer player, PlayerBody body) {
            if (part == null && normal == null) return false;
            var target = click.resolve(player);
            if (target == null || !PlayerContacts.canInteractAt(player, target, point)) return false;
            if (part != null) {
                part.onInteraction(click.hand, point);
                if (consumed(part)) {
                    if (normal == null) body.melee.completed = new Completion(click, true);
                    return false;
                }
                if (player.getExistingDataOrNull(SCCAttachments.BODY) != body || click.resolve(player) != target) return false;
            }
            if (normal == null || !PlayerContacts.canAim(player, target, click.eye)) return false;
            normal.onInteraction(click.hand);
            if (!consumed(normal)) return true;
            if (click.hand == InteractionHand.MAIN_HAND) body.melee.completed = new Completion(click, false);
            return false;
        }
    }

    private static boolean consumed(Handler handler) {
        return handler instanceof IMixinServerInteractionHandler result && result.sccore$consumedAction();
    }

    private record Attack(Player target, InteractionRay ray) {}

    private @Nullable Click attack;
    private @Nullable Attack resolving;
    private @Nullable Completion completed;
    private @Nullable Use mainUse;
    private @Nullable Use offUse;

    private void clearPending() {
        attack = null;
        mainUse = null;
        offUse = null;
    }

    public static Handler route(ServerPlayer player, Entity entity, Handler handler) {
        var input = player.getData(SCCAttachments.BODY).melee;
        var completed = input.completed;
        var main = input.mainUse;
        var off = input.offUse;
        input.clearPending();
        input.completed = null;
        var ray = InteractionRay.take(player, false, entity.getId());
        if (input.resolving != null || !(entity instanceof Player target) || target == player
                || player.isSpectator() || !PlayerBody.active(target)) return handler;
        return new Handler() {
            private boolean canContinue(InteractionHand hand, boolean atPart) {
                if (completed != null && completed.click.matches(player, target) && completed.blocks(hand, atPart)) {
                    if (atPart || hand == InteractionHand.MAIN_HAND) input.completed = completed;
                    return false;
                }
                if (hand == InteractionHand.OFF_HAND && main != null && main.normal != null && main.click.matches(player, target)) {
                    input.mainUse = main;
                }
                return true;
            }

            private void remember(Use use) {
                if (use.click.hand == InteractionHand.MAIN_HAND) input.mainUse = use;
                else input.offUse = use;
            }

            @Override
            public void onInteraction(InteractionHand hand) {
                if (!canContinue(hand, false)) return;
                var use = hand == InteractionHand.MAIN_HAND ? main : off;
                if (input.mainUse == null && PlayerContacts.canAim(player, target, player.getEyePosition())) {
                    handler.onInteraction(hand);
                    if (hand == InteractionHand.MAIN_HAND && consumed(handler)) {
                        var click = use != null && use.click.matches(player, target) ? use.click : new Click(player, target, hand);
                        input.completed = new Completion(click, false);
                    }
                } else if (use != null && use.normal == null && use.click.resolve(player) == target) {
                    remember(new Use(use.click, use.point, use.part, handler));
                }
            }

            @Override
            public void onInteraction(InteractionHand hand, Vec3 point) {
                if (!canContinue(hand, true) || !PlayerContacts.canInteractAt(player, target, point)) return;
                var click = new Click(player, target, hand);
                // 主手普通交互还在等转向时，副手连部位事件也不能提前触发。
                if (input.mainUse != null) {
                    remember(new Use(click, point, handler, null));
                    return;
                }
                handler.onInteraction(hand, point);
                if (consumed(handler)) input.completed = new Completion(click, true);
                else remember(new Use(click, point, null, null));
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
        input.clearPending();
        // 转向可能夹在两手之间；只清空待执行操作，消费结果仍约束同次点击的回退包。
        if (input.completed != null && input.completed.click.expired(player)) input.completed = null;
        if (!movement.hasRotation()) return;
        // 不重放交互包，保留后到的潜行状态、原版交互事件和挥手结算。
        if (main != null && !main.retryAndPass(player, body)) {
            if (off != null && off.normal != null) input.completed = null;
            return;
        }
        if (off != null && player.getExistingDataOrNull(SCCAttachments.BODY) == body) off.retryAndPass(player, body);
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
