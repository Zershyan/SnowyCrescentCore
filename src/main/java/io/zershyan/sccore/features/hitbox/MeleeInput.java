package io.zershyan.sccore.features.hitbox;

import io.zershyan.sccore.registry.SCCAttachments;
import io.zershyan.sccore.util.mixin.sccore.common.IMixinLivingEntity;
import io.zershyan.sccore.util.mixin.sccore.common.IMixinServerInteractionHandler;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket.Handler;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** 同次点击按主手、再副手依次尝试部位、普通交互、物品。缺少朝向时最多等一次移动。 */
public final class MeleeInput {
    private record Click(int entityId, UUID targetUuid, Vec3 eye, int tick, InteractionHand hand, ItemStack item) {
        Click(ServerPlayer player, Player target, InteractionHand hand) {
            this(target.getId(), target.getUUID(), player.getEyePosition(), player.server.getTickCount(), hand, player.getItemInHand(hand).copy());
        }

        boolean expired(ServerPlayer player) {
            return player.server.getTickCount() - tick > 1;
        }

        boolean matches(Player target) {
            return entityId == target.getId() && targetUuid.equals(target.getUUID());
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

    private enum Step { PART, NORMAL, ITEM }

    private interface Pending {
        boolean pass(ServerPlayer player);
    }

    private record EntityUse(Click click, Vec3 point, Handler handler, boolean part) implements Pending {
        @Override
        public boolean pass(ServerPlayer player) {
            var target = click.resolve(player);
            if (target == null || !PlayerContacts.canInteractAt(player, target, point)) return false;
            if (part) {
                handler.onInteraction(click.hand, point);
            } else {
                if (!PlayerContacts.canAim(player, target, click.eye)) return false;
                handler.onInteraction(click.hand);
            }
            return !consumed(handler);
        }
    }

    private record ItemUse(Click click, int originalSlot, Vec3 eye, float yaw, float pitch,
                           @Nullable InteractionRay projected, @Nullable InteractionRay.BucketTarget bucket) implements Pending {
        ItemUse(ServerPlayer player, Click click, int slot, @Nullable InteractionRay projected) {
            // 原版此时已应用物品包的转角，后到的移动包只负责复核实体交互。
            this(click, slot, player.getEyePosition(), player.getYRot(), player.getXRot(), projected,
                    InteractionRay.BucketTarget.capture(player, click.item, projected));
        }

        @Override
        public boolean pass(ServerPlayer player) {
            var ray = projected;
            // 移动后从点击眼位出发，再复核当前距离和遮挡。
            if (ray == null && !eye.equals(player.getEyePosition())) {
                ray = bucket != null ? bucket.ray() : new InteractionRay(eye, player.calculateViewVector(pitch, yaw).normalize());
            }
            if (click.resolve(player) == null || originalSlot != slot(player, click.hand) || ray != null && !ray.validFor(player)) {
                correctHand(player, originalSlot);
                return false;
            }
            var result = usePredictedItem(player, originalSlot, ray, bucket, () -> use(player));
            if (result.shouldSwing()) player.swing(click.hand, true);
            return !result.consumesAction();
        }

        private InteractionResult use(ServerPlayer player) {
            // 投掷物直接读取玩家转角，不经过物品拾取射线。
            var body = player.getExistingDataOrNull(SCCAttachments.BODY);
            float currentYaw = player.getYRot();
            float currentPitch = player.getXRot();
            player.setYRot(yaw);
            player.setXRot(pitch);
            try {
                return player.gameMode.useItem(player, player.serverLevel(), player.getItemInHand(click.hand), click.hand);
            } finally {
                // 物品本身可能传送玩家或改变朝向。
                if (player.getExistingDataOrNull(SCCAttachments.BODY) == body) {
                    if (player.getYRot() == yaw) player.setYRot(currentYaw);
                    if (player.getXRot() == pitch) player.setXRot(currentPitch);
                }
            }
        }
    }

    // 只允许向后续阶段推进，最多暂存主手普通交互起的五个操作。
    private static final class Sequence {
        private Click click;
        private Step step;
        private @Nullable Vec3 point;
        private @Nullable List<Pending> pending;
        private boolean stopped;

        Sequence(Click click, Step step) {
            this.click = click;
            this.step = step;
        }

        boolean advance(ServerPlayer player, InteractionHand hand, Step next) {
            if (click.expired(player)) return false;
            if (hand == click.hand) {
                if (next.compareTo(step) <= 0) return false;
            } else {
                if (hand == InteractionHand.MAIN_HAND) return false;
                click = new Click(click.entityId, click.targetUuid, player.getEyePosition(), click.tick, hand, player.getItemInHand(hand).copy());
                point = null;
            }
            step = next;
            return true;
        }

        void interact(ServerPlayer player, Player target, Handler handler, @Nullable Vec3 hit) {
            if (stopped) return;
            if (hit != null) {
                if (!PlayerContacts.canInteractAt(player, target, hit)) return;
                point = hit;
                if (pending != null) {
                    pending.add(new EntityUse(click, hit, handler, true));
                    return;
                }
                handler.onInteraction(click.hand, hit);
            } else if (pending == null && PlayerContacts.canAim(player, target, player.getEyePosition())) {
                handler.onInteraction(click.hand);
            } else {
                if (point != null && click.resolve(player) == target) {
                    if (pending == null) pending = new ArrayList<>(5);
                    pending.add(new EntityUse(click, point, handler, false));
                }
                return;
            }
            stopped = consumed(handler);
        }

        void finish(ServerPlayer player, boolean allow) {
            var actions = pending;
            pending = null;
            point = null;
            if (actions == null) return;
            for (var action : actions) {
                var body = player.getExistingDataOrNull(SCCAttachments.BODY);
                if (allow && !stopped && body != null && body.melee.sequence == this) {
                    stopped = !action.pass(player);
                } else if (action instanceof ItemUse item) {
                    correctHand(player, item.originalSlot);
                }
            }
        }
    }

    private static boolean consumed(Handler handler) {
        return handler instanceof IMixinServerInteractionHandler result && result.sccore$consumedAction();
    }

    private record Attack(Player target, InteractionRay ray) {}

    private @Nullable Click attack;
    private @Nullable Attack resolving;
    private @Nullable Sequence sequence;

    void cancelUse(ServerPlayer player) {
        if (sequence != null) sequence.finish(player, false);
        sequence = null;
    }

    public static Handler route(ServerPlayer player, Entity entity, Handler handler) {
        var input = player.getData(SCCAttachments.BODY).melee;
        input.attack = null;
        var ray = InteractionRay.take(player, false, entity.getId());
        if (input.resolving != null || !(entity instanceof Player target) || target == player
                || player.isSpectator() || !PlayerBody.active(target)) {
            input.cancelUse(player);
            return handler;
        }
        return new Handler() {
            private void interact(InteractionHand hand, @Nullable Vec3 point) {
                var step = point == null ? Step.NORMAL : Step.PART;
                var use = input.sequence;
                if (use == null || !use.click.matches(target) || !use.advance(player, hand, step)) {
                    input.cancelUse(player);
                    use = new Sequence(new Click(player, target, hand), step);
                    input.sequence = use;
                }
                use.interact(player, target, handler, point);
            }

            @Override
            public void onInteraction(InteractionHand hand) {
                interact(hand, null);
            }

            @Override
            public void onInteraction(InteractionHand hand, Vec3 point) {
                interact(hand, point);
            }

            @Override
            public void onAttack() {
                input.cancelUse(player);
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

    public static InteractionResult useItem(ServerPlayer player, InteractionHand hand, int key, boolean expected,
                                            Supplier<InteractionResult> original) {
        var ray = expected ? InteractionRay.take(player, true, key) : null;
        var body = player.getExistingDataOrNull(SCCAttachments.BODY);
        var sequence = body == null ? null : body.melee.itemSequence(player, hand);
        if (sequence == null && !expected) return original.get();
        int slot = slot(player, hand);
        if ((expected && ray == null) || (sequence != null && sequence.stopped)) {
            correctHand(player, slot);
            return InteractionResult.FAIL;
        }
        if (sequence != null && sequence.pending != null) {
            sequence.pending.add(new ItemUse(player, sequence.click, slot, ray));
            return InteractionResult.PASS;
        }
        var result = ray == null ? original.get() : usePredictedItem(player, slot, ray, null, original);
        if (sequence != null) sequence.stopped = result.consumesAction();
        return result;
    }

    private @Nullable Sequence itemSequence(ServerPlayer player, InteractionHand hand) {
        if (sequence != null && !sequence.advance(player, hand, Step.ITEM)) cancelUse(player);
        return sequence;
    }

    private static InteractionResult usePredictedItem(ServerPlayer player, int slot, @Nullable InteractionRay ray,
                                                      @Nullable InteractionRay.BucketTarget bucket, Supplier<InteractionResult> original) {
        var result = InteractionRay.useItem(player, ray, bucket, original, null);
        if (!result.consumesAction()) correctHand(player, slot);
        return result;
    }

    private static int slot(ServerPlayer player, InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : Inventory.SLOT_OFFHAND;
    }

    private static void correctHand(ServerPlayer player, int slot) {
        var stack = player.getInventory().getItem(slot);
        player.connection.send(new ClientboundContainerSetSlotPacket(ClientboundContainerSetSlotPacket.PLAYER_INVENTORY,
                0, slot, stack));
        // 盾牌等持续使用物品还会在客户端预测举手，单独同步槽位不会结束预测。
        if (stack.getUseDuration(player) > 0) {
            var flags = ((IMixinLivingEntity) player).sccore$useFlags();
            player.connection.send(new ClientboundSetEntityDataPacket(player.getId(), List.of(flags)));
        }
    }

    public static void releaseItem(ServerPlayer player) {
        var body = player.getExistingDataOrNull(SCCAttachments.BODY);
        var sequence = body == null ? null : body.melee.sequence;
        if (sequence != null && sequence.pending != null) {
            sequence.pending.removeIf(action -> action instanceof ItemUse item && item.click.item.getUseDuration(player) > 0);
        }
    }

    public static void expire(ServerPlayer player) {
        var body = player.getExistingDataOrNull(SCCAttachments.BODY);
        if (body == null) return;
        var input = body.melee;
        if (input.sequence != null && input.sequence.click.expired(player)) input.cancelUse(player);
        if (input.attack != null && input.attack.expired(player)) input.attack = null;
    }

    public static void afterMove(ServerPlayer player, ServerboundMovePlayerPacket movement) {
        var body = player.getExistingDataOrNull(SCCAttachments.BODY);
        if (body == null) return;
        var input = body.melee;
        var attack = input.attack;
        input.attack = null;
        var sequence = input.sequence;
        if (sequence != null) {
            if (sequence.click.expired(player) || (!movement.hasRotation() && sequence.pending != null)) {
                input.cancelUse(player);
            } else {
                sequence.finish(player, movement.hasRotation());
            }
        }
        if (!movement.hasRotation() || attack == null) return;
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
