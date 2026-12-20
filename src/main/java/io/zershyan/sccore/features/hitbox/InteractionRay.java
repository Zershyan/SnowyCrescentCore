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
import net.minecraft.world.level.ClipContext;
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

    private static final ThreadLocal<ItemUse> USE = new ThreadLocal<>();

    private static final class ItemUse {
        final Player player;
        final InteractionRay ray;
        boolean picked;

        ItemUse(Player player, InteractionRay ray) {
            this.player = player;
            this.ray = ray;
        }
    }

    public <T> T useItem(Player player, Supplier<T> action, @Nullable Runnable afterPick) {
        var previous = USE.get();
        var use = new ItemUse(player, this);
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
        var ray = use.ray;
        use.picked = true;
        double reach = player.blockInteractionRange();
        var end = ray.end(reach);
        var hit = player.level().clip(new ClipContext(ray.origin, end, ClipContext.Block.OUTLINE, fluid, player));
        if (hit.getType() == HitResult.Type.MISS) return hit;
        var eye = player.getEyePosition();
        var point = hit.getLocation();
        if (point.closerThan(eye, reach)) {
            // 终点恰在表面时 clip 可能返回 MISS，沿同一方向复查到射程末端。
            var target = eye.add(point.subtract(eye).normalize().scale(reach));
            var check = player.level().clip(new ClipContext(eye, target, ClipContext.Block.OUTLINE, fluid, player));
            if (check.getType() == HitResult.Type.BLOCK && check.getBlockPos().equals(hit.getBlockPos())
                    && check.getDirection() == hit.getDirection() && check.isInside() == hit.isInside()
                    && check.getLocation().closerThan(point, 1e-6)) return hit;
        }
        return BlockHitResult.miss(end, Direction.getNearest(ray.direction.x, ray.direction.y, ray.direction.z), BlockPos.containing(end));
    }
}
