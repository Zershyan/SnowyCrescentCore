package io.zershyan.sccore.registry.attachment;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** 只发给本人，其他玩家由原版实体追踪同步。 */
public record MovementFrame(Vec3 position, float yaw, float pitch, boolean onGround) {
    public static final StreamCodec<FriendlyByteBuf, MovementFrame> CODEC = StreamCodec.ofMember(MovementFrame::encode,
            buffer -> new MovementFrame(buffer.readVec3(), buffer.readFloat(), buffer.readFloat(), buffer.readBoolean()));

    public MovementFrame {
        if (!Double.isFinite(position.lengthSqr()) || !Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            throw new IllegalArgumentException("动画位置或朝向无效");
        }
    }

    private void encode(FriendlyByteBuf buffer) {
        buffer.writeVec3(position);
        buffer.writeFloat(yaw);
        buffer.writeFloat(pitch);
        buffer.writeBoolean(onGround);
    }

    public void apply(Player player) {
        if (!position.equals(player.position())) player.setPos(position);
        player.setYRot(yaw);
        player.setYHeadRot(yaw);
        player.setYBodyRot(yaw);
        player.setXRot(pitch);
        player.setOnGround(onGround);
        player.setDeltaMovement(Vec3.ZERO);
    }
}
