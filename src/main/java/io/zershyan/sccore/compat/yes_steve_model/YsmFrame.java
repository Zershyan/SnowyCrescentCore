package io.zershyan.sccore.compat.yes_steve_model;

import io.netty.handler.codec.DecoderException;
import io.zershyan.sccore.SCCore;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.joml.Matrix4f;
import org.joml.Matrix4x3f;

public record YsmFrame(int signature, Matrix4f[] transforms) implements CustomPacketPayload {
    public static final Type<YsmFrame> TYPE = new Type<>(SCCore.id("hitbox/ysm_pose"));
    static final StreamCodec<FriendlyByteBuf, YsmFrame> CODEC = StreamCodec.ofMember(YsmFrame::encode, YsmFrame::decode);

    static void doRegister(PayloadRegistrar registrar) {
        registrar.optional().versioned("1").playToServer(TYPE, CODEC, YsmFrame::handle);
    }

    private void encode(FriendlyByteBuf buffer) {
        buffer.writeInt(signature);
        buffer.writeByte(transforms.length);
        float[] values = new float[12];
        var affine = new Matrix4x3f();
        for (var matrix : transforms) {
            matrix.get4x3(affine).get(values);
            for (float value : values) buffer.writeFloat(value);
        }
    }

    private static YsmFrame decode(FriendlyByteBuf buffer) {
        int id = buffer.readInt(), count = buffer.readUnsignedByte();
        if (count == 0 || count > YsmGeometry.MAX_BONES) throw new DecoderException("YSM 姿态骨骼数量异常");
        var matrices = new Matrix4f[count];
        var affine = new Matrix4x3f();
        float[] values = new float[12];
        for (int i = 0; i < count; i++) {
            for (int j = 0; j < values.length; j++) {
                float value = buffer.readFloat();
                if (!Float.isFinite(value)) throw new DecoderException("YSM 姿态矩阵异常");
                values[j] = value;
            }
            matrices[i] = new Matrix4f(affine.set(values));
        }
        return new YsmFrame(id, matrices);
    }

    public void handle(IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) YsmServer.receive(player, signature, transforms);
    }

    @Override public Type<YsmFrame> type() { return TYPE; }
}
