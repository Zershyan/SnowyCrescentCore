package io.zershyan.sccore.features.hitbox;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.features.cinematics.server.CinematicServer;
import io.zershyan.sccore.registry.SCCAttachments;
import io.zershyan.sccore.util.mixin.sccore.common.IMixinServerGamePacketListenerImpl;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/** 原版攻击包不含视线，物品包中的转角又会回写玩家。只为需要二次拾取的操作补送一次视线输入。 */
public record InteractionRay(Vec3 origin, Vec3 direction) {
    public record Input(boolean item, int key, InteractionRay ray) implements CustomPacketPayload {
        public static final Type<Input> TYPE = new Type<>(SCCore.id("hitbox/interaction_ray"));
        private static final StreamCodec<FriendlyByteBuf, Input> CODEC = StreamCodec.ofMember(Input::encode,
                buf -> new Input(buf.readBoolean(), buf.readVarInt(), new InteractionRay(buf.readVec3(), buf.readVec3())));

        private void encode(FriendlyByteBuf buf) {
            buf.writeBoolean(item);
            buf.writeVarInt(key);
            buf.writeVec3(ray.origin);
            buf.writeVec3(ray.direction);
        }

        private void handle(IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) remember(player);
        }

        void remember(ServerPlayer player) {
            // 传送会丢弃身体快照；拒收时也必须让连接记住下一包不能改用原版视线。
            if (item) ((IMixinServerGamePacketListenerImpl) player.connection).sccore$expectItemRay();
            var body = player.getData(SCCAttachments.BODY);
            body.aim = PlayerBody.active(player) && !CinematicServer.locked(player)
                    ? new Pending(this, player.server.getTickCount()) : null;
        }

        @Override public Type<Input> type() { return TYPE; }
    }

    record Pending(Input input, int tick) {}

    public static void doRegister(PayloadRegistrar registrar) {
        registrar.optional().versioned("1").playToServer(Input.TYPE, Input.CODEC, Input::handle);
    }

    public static @Nullable InteractionRay take(ServerPlayer player, boolean item, int key) {
        var body = player.getExistingDataOrNull(SCCAttachments.BODY);
        if (body == null || body.aim == null) return null;
        var pending = body.aim;
        body.aim = null;
        var input = pending.input;
        if (input.item != item || input.key != key || player.server.getTickCount() - pending.tick > 1) return null;
        var ray = input.ray;
        return ray.validFor(player) ? new InteractionRay(ray.origin, ray.direction.normalize()) : null;
    }

    boolean validFor(ServerPlayer player) {
        if (!PlayerBody.active(player) || CinematicServer.locked(player)) return false;
        var eye = player.getEyePosition();
        if (!(Math.abs(direction.lengthSqr() - 1) < 1e-5) || !origin.closerThan(eye, PlayerBody.REACH)) return false;
        // 允许头部插值和客户端姿态差异，但不能把射线起点直接指定到远处目标内部。
        var bodyBounds = player.getBoundingBox().minmax(PlayerContacts.searchBox(player));
        return bodyBounds.inflate(player.getScale()).contains(origin) && PlayerContacts.unobstructed(player, eye, origin);
    }

    public Vec3 end(double reach) { return origin.add(direction.scale(reach)); }

    record BucketTarget(InteractionRay ray, ClipContext.Fluid fluid, BlockHitResult hit, @Nullable BlockState state) {
        static @Nullable BucketTarget capture(Player player, ItemStack stack, @Nullable InteractionRay projected) {
            if (!(stack.getItem() instanceof BucketItem bucket)) return null;
            var fluid = bucket.content == Fluids.EMPTY ? ClipContext.Fluid.SOURCE_ONLY : ClipContext.Fluid.NONE;
            var ray = projected != null ? projected : new InteractionRay(player.getEyePosition(), player.getLookAngle());
            var hit = projected == null ? ray.clip(player, fluid) : ray.pick(player, fluid);
            var pos = hit.getBlockPos().immutable();
            // 未命中也要保留，不能在等待期间获得新的目标。
            var state = hit.getType() == HitResult.Type.BLOCK ? player.level().getBlockState(pos) : null;
            return new BucketTarget(ray, fluid, hit.withPosition(pos), state);
        }

        BlockHitResult recheck(Player player, ClipContext.Fluid mode, boolean verifyEye) {
            if (state != null && fluid == mode) {
                var current = verifyEye || !ray.origin.equals(player.getEyePosition()) ? ray.pick(player, fluid) : ray.clip(player, fluid);
                if (sameHit(hit, current) && player.level().getBlockState(hit.getBlockPos()) == state) return current;
            }
            return ray.miss(player.blockInteractionRange());
        }
    }

    private static final ThreadLocal<ItemUse> USE = new ThreadLocal<>();

    private static final class ItemUse {
        final Player player;
        final @Nullable InteractionRay ray;
        final @Nullable BucketTarget bucket;
        boolean picked;

        ItemUse(Player player, @Nullable InteractionRay ray, @Nullable BucketTarget bucket) {
            this.player = player;
            this.ray = ray;
            this.bucket = bucket;
        }
    }

    public <T> T useItem(Player player, Supplier<T> action, @Nullable Runnable afterPick) {
        return useItem(player, this, null, action, afterPick);
    }

    static <T> T useItem(Player player, @Nullable InteractionRay ray, @Nullable BucketTarget bucket,
                         Supplier<T> action, @Nullable Runnable afterPick) {
        if (ray == null && bucket == null) return action.get();
        var previous = USE.get();
        var use = new ItemUse(player, ray, bucket);
        USE.set(use);
        T result;
        try {
            result = action.get();
        } finally {
            if (previous == null) USE.remove();
            else USE.set(previous);
        }
        // 预测成功返回后、原版包发送前才补送，避免中断或嵌套预测串包。
        if (use.picked && afterPick != null) afterPick.run();
        return result;
    }

    public static @Nullable BlockHitResult itemHit(Player player, ClipContext.Fluid fluid) {
        var use = USE.get();
        if (use == null || use.player != player) return null;
        use.picked = true;
        var ray = use.ray;
        var bucket = use.bucket;
        // 在桶实际拾取时复核，实体交互或物品事件都可能已改变方块。
        if (bucket != null) return bucket.recheck(player, fluid, ray != null);
        return ray == null ? null : ray.pick(player, fluid);
    }

    private BlockHitResult clip(Player player, ClipContext.Fluid fluid) {
        return player.level().clip(new ClipContext(origin, end(player.blockInteractionRange()), ClipContext.Block.OUTLINE, fluid, player));
    }

    private BlockHitResult pick(Player player, ClipContext.Fluid fluid) {
        var hit = clip(player, fluid);
        if (hit.getType() == HitResult.Type.MISS) return hit;
        var eye = player.getEyePosition();
        var point = hit.getLocation();
        double reach = player.blockInteractionRange();
        if (point.closerThan(eye, reach)) {
            // 终点恰在表面时 clip 可能返回 MISS，沿同一方向复查到射程末端。
            var target = eye.add(point.subtract(eye).normalize().scale(reach));
            var check = player.level().clip(new ClipContext(eye, target, ClipContext.Block.OUTLINE, fluid, player));
            if (sameHit(hit, check)) return hit;
        }
        return miss(reach);
    }

    private static boolean sameHit(BlockHitResult hit, BlockHitResult check) {
        return check.getType() == HitResult.Type.BLOCK && check.getBlockPos().equals(hit.getBlockPos())
                && check.getDirection() == hit.getDirection() && check.isInside() == hit.isInside()
                && check.getLocation().closerThan(hit.getLocation(), 1e-6);
    }

    private BlockHitResult miss(double reach) {
        var end = end(reach);
        return BlockHitResult.miss(end, Direction.getNearest(direction.x, direction.y, direction.z), BlockPos.containing(end));
    }
}
