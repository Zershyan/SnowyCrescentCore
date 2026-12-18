package io.zershyan.sccore.compat.yes_steve_model;

import com.elfmcys.ysm.proto.mixel.asset.model.data.BoneProto;
import com.elfmcys.ysm.proto.mixel.asset.model.data.CubeLegacyProto;
import com.elfmcys.ysm.proto.mixel.asset.model.data.CubesProto;
import com.elfmcys.ysm.proto.mixel.asset.model.data.GeoModelProto;
import com.elfmcys.ysm.proto.mixel.asset.model.data.GeoPropertiesProto;
import com.elfmcys.ysm.util.ProtoUtil;
import io.netty.buffer.Unpooled;
import io.zershyan.sccore.features.animation.AnimationPose;
import net.minecraft.network.FriendlyByteBuf;
import org.joml.Matrix4f;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;

import static io.zershyan.sccore.features.animation.AnimationChecks.check;
import static io.zershyan.sccore.features.animation.AnimationChecks.near;

public final class YsmGeometryChecks {
    public static void run() throws IOException {
        var body = GeoModelProto.newBuilder().setProperties(GeoPropertiesProto.newBuilder()
                .setTextureWidth(64).setTextureHeight(64).build());
        var cubes = CubesProto.newBuilder();
        var cube = CubeLegacyProto.newBuilder().setFaceCount(2)
                .addPos(0, 0, 0, 1, 1, 0, 0, 2, 0, -1, 1, 0, 0, 0, 1, 1, 1, 1, 0, 2, 1, -1, 1, 1)
                .addPosIndices(0, 1, 2, 3, 4, 5, 6, 7).build();
        for (String name : List.of("UpperBody", "Head", "Hair", "Left_ear", "Hat", "Tail", "LeftArm", "RightForeArm", "RightHand", "LeftFoot")) {
            var bone = BoneProto.newBuilder().setName(name).addPivot(0, 0, 0).addRotate(0, 0, 0).setCubeCount(1);
            if (!name.equals("UpperBody")) bone.setParent(name.equals("Head") ? "UpperBody" : "Head");
            body.addBones(bone.build());
            cubes.addCubesLegacy(cube);
        }
        var model = YsmGeometry.read(body.setCubes(ByteBuffer.wrap(ProtoUtil.serializeToArray(cubes.build()))).build());
        check(model.parts().size() == 6, "头发、耳朵、帽子或尾巴被计入人体");
        var frames = model.sample(new Matrix4f().translate(1, 2, 3).rotateY(0.7f), new AnimationPose());
        var box = model.shape(frames).boxes().getFirst();
        near((float) box.center().y, 3);
        near((float) box.edge(0).y, 0.5);
        var scaled = model.sample(new Matrix4f().scale(0.7f, 0.8f, 0.7f), new AnimationPose());
        var rotated = new Matrix4f[scaled.length];
        for (int i = 0; i < scaled.length; i++) rotated[i] = new Matrix4f(scaled[i]).rotateX(1);
        check(model.accepts(rotated, scaled, 1), "非均匀模型缩放下的正常旋转被拒绝");
        rotated[0].scale(0.5f);
        check(!model.accepts(rotated, scaled, 1), "客户端能在模型缩放基础上额外缩小碰撞体");
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            YsmFrame.CODEC.encode(buffer, new YsmFrame(model.signature(), frames));
            var decoded = YsmFrame.CODEC.decode(buffer);
            check(decoded.signature() == model.signature() && model.accepts(decoded.transforms(), frames, 1), "有效姿态被拒绝");
            decoded.transforms()[0].mul(new Matrix4f().m10(0.7f));
            check(!model.accepts(decoded.transforms(), frames, 1), "接受了严重斜切的躯干");
            decoded.transforms()[0].set(frames[0]).scale(0.01f);
            check(!model.accepts(decoded.transforms(), frames, 1), "接受了缩小的躯干");
            decoded.transforms()[0].set(frames[0]).translate(0, 3, 0);
            check(!model.accepts(decoded.transforms(), frames, 1), "接受了超出允许范围的躯干");
        } finally {
            buffer.release();
        }
    }
}
