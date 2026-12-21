package io.zershyan.sccore.compat.yes_steve_model;

import com.elfmcys.ysm.proto.mixel.asset.model.data.BoneProto;
import com.elfmcys.ysm.proto.mixel.asset.model.data.CubeLegacyProto;
import com.elfmcys.ysm.proto.mixel.asset.model.data.CubesProto;
import com.elfmcys.ysm.proto.mixel.asset.model.data.GeoModelProto;
import com.elfmcys.ysm.proto.mixel.asset.model.data.GeoPropertiesProto;
import com.elfmcys.ysm.util.ProtoUtil;
import io.netty.buffer.Unpooled;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.features.animation.AnimationPose;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.PITCH;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;
import static io.zershyan.sccore.features.animation.AnimationChecks.check;
import static io.zershyan.sccore.features.animation.AnimationChecks.near;

public final class YsmGeometryChecks {
    private static void clothing(CubeLegacyProto decoration) throws IOException {
        var bare = skeleton(decoration, 0);
        var dressed = skeleton(decoration, 3);
        check(bare.signature() == dressed.signature() && dressed.parts().size() == 9, "共骨骼衣物改变了身体形状");
        var body = dressed.shape(dressed.sample(new Matrix4f(), new AnimationPose()));
        check(body.bounds().getZsize() < 0.5 && body.bounds().getXsize() < 0.7, "衣袖或裙摆扩大了身体");
        check(body.boxes().stream().anyMatch(box -> box.contains(new Vec3(0, 1.6, 0))), "空骨骼缺少胸部");
    }

    private static YsmGeometry skeleton(CubeLegacyProto decoration, int layers) throws IOException {
        var model = GeoModelProto.newBuilder().setProperties(GeoPropertiesProto.newBuilder()
                .setTextureWidth(64).setTextureHeight(64).build());
        var cubes = CubesProto.newBuilder();
        record Anchor(String name, float x, float y) {}
        for (var anchor : List.of(new Anchor("UpBody", 0, 19), new Anchor("UpperBody", 0, 24), new Anchor("Head", 0, 32),
                new Anchor("LeftArm", -3, 29), new Anchor("RightArm", 3, 29), new Anchor("LeftLeg", -2, 19),
                new Anchor("RightLeg", 2, 19), new Anchor("LeftLowerLeg", -2, 8), new Anchor("RightLowerLeg", 2, 8),
                new Anchor("jk", 0, 0), new Anchor("cloth", 0, 19), new Anchor("Body", 0, 10))) {
            int count = anchor.name.equals("Head") ? 0 : layers;
            model.addBones(BoneProto.newBuilder().setName(anchor.name).addPivot(anchor.x, anchor.y, 0)
                    .addRotate(0, 0, 0).setCubeCount(count).build());
            for (int i = 0; i < count; i++) cubes.addCubesLegacy(decoration);
        }
        return YsmGeometry.read(model.setCubes(ByteBuffer.wrap(ProtoUtil.serializeToArray(cubes.build()))).build());
    }

    private static void sharedShin() throws IOException {
        var sole = CubeLegacyProto.newBuilder().setFaceCount(2)
                .addPos(-0.22f, 0, -0.13f, -0.03f, 0, -0.13f, -0.03f, 0.06f, -0.13f, -0.22f, 0.06f, -0.13f,
                        -0.22f, 0, 0.13f, -0.03f, 0, 0.13f, -0.03f, 0.06f, 0.13f, -0.22f, 0.06f, 0.13f)
                .addPosIndices(0, 1, 2, 3, 4, 5, 6, 7).build();
        var model = skeleton(sole, 1);
        var parts = model.parts();
        var joints = parts.stream().map(YsmGeometry.Bone::joint).toList();
        int shin = joints.indexOf(LEFT_SHIN), foot = joints.indexOf(LEFT_FOOT);
        check(shin >= 0 && foot >= 0 && !joints.contains(RIGHT_FOOT), "鞋底应只补到穿过它的腿轴上");
        near((float) parts.get(shin).box().bounds().minY, (float) parts.get(foot).box().bounds().maxY);
        var pose = new AnimationPose();
        var rest = model.sample(new Matrix4f(), pose);
        pose.blend(AnimationClip.builder(1).key(LEFT_SHIN, PITCH, 0, 30).build(), 0, 1);
        var frames = model.sample(new Matrix4f(), pose);
        check(!frames[foot].equals(rest[foot]) && frames[foot].equals(frames[shin]) && model.accepts(frames, rest, 1),
                "鞋底未跟随小腿转动");
        frames[foot] = new Matrix4f(frames[foot]).translate(0, 0.1f, 0);
        check(!model.accepts(frames, rest, 1), "同骨骼的脚部不能单独移动");
    }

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
        clothing(cube);
        sharedShin();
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
