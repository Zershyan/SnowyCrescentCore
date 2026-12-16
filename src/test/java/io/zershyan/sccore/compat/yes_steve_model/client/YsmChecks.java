package io.zershyan.sccore.compat.yes_steve_model.client;

import com.elfmcys.ysm.geckolib3.geo.render.built.GeoBone;
import com.elfmcys.ysm.geckolib3.model.AnimatedGeoBone;
import com.elfmcys.ysm.geckolib3.model.AnimatedGeoModel;
import com.elfmcys.ysm.proto.mixel.asset.model.data.BoneProto;
import io.zershyan.sccore.animation.AnimationPose;
import io.zershyan.sccore.api.animation.AnimationClip;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

import static io.zershyan.sccore.animation.AnimationChecks.*;
import static io.zershyan.sccore.api.animation.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.AnimationClip.Joint.*;

public final class YsmChecks {
    public static void run() {
        var base = new Matrix4f().translation(3, -2, 5).rotateY(0.8f).scale(1, 0.6f, 1);
        var parent = new Matrix4f().translate(0.125f, 0.25f, 0).rotateX(0.3f);
        var bonePose = new Matrix4f(parent).rotateZ(0.6f);
        var expected = new Matrix4f(base).mul(parent).rotateZ(0.6f).translate(0.25f, 1.5f, -0.5f).scale(-1, -1, 1);
        YsmPose.toPivot(base, bonePose, new Vector3f(4, 24, -8));
        check(bonePose.equals(expected, 1e-6f), "YSM 父链、支点或局部轴错误");
        check(YsmRig.joint(YsmRig.normalized("Neck")) == null, "不应把任意骨名当作标准关节");
        var clip = AnimationClip.builder(5).key(LEFT_FOREARM, PITCH, 0, -90).key(LEFT_FOREARM, Y, 0, 3)
                .key(LEFT_FOREARM, X, 0, 2).key(LEFT_FOREARM, ROLL, 0, 30).key(LEFT_HAND, X, 0, 1).build();
        var pose = new AnimationPose();
        pose.blend(clip, 0, 1);
        var proto = BoneProto.newBuilder().setName("LeftForeArm").addPivot(0, 0, 0).addRotate(0.1f, 0, 0).build();
        var attributes = new float[AnimatedGeoModel.BONE_ATTRIBUTE_COUNT];
        var bone = new AnimatedGeoBone(new GeoBone(proto, null), attributes, 0);
        bone.setRotation(0.2f, 0.4f, 0.6f);
        var rig = new YsmRig(List.of(bone));
        var before = attributes.clone();
        check(rig.extract(pose, () -> {
            near(bone.getRotationX(), 0.1 + Math.PI / 2);
            near(bone.getRotationY(), 0.4f);
            near(bone.getRotationZ(), Math.PI / 6);
            near(bone.getPositionX(), 2);
            near(bone.getPositionY(), -3);
            return true;
        }), "未提取姿态");
        check(java.util.Arrays.equals(before, attributes), "快照后仍留有姿态");
        var error = new IllegalStateException("提取中断");
        try {
            rig.extract(pose, () -> { throw error; });
            throw new AssertionError("提取异常丢失");
        } catch (IllegalStateException e) {
            check(e == error && java.util.Arrays.equals(before, attributes), "异常后未恢复骨骼");
        }
        check(new YsmRig(List.of()).extract(pose, () -> true), "缺骨模型不能丢失绘制");
        var leg = new AnimationPose();
        leg.blend(AnimationClip.builder(5).key(RIGHT_SHIN, PITCH, 0, 90).key(RIGHT_FOOT, X, 0, 4).build(), 0, 0.5f);
        for (String name : List.of("RightLowerLeg", "right_shin")) {
            var lower = BoneProto.newBuilder().setName(name).addPivot(0, 0, 0).addRotate(0, 0, 0).build();
            var shin = new AnimatedGeoBone(new GeoBone(lower, null), new float[AnimatedGeoModel.BONE_ATTRIBUTE_COUNT], 0);
            shin.setRotation(0.5f, 0, 0);
            var partial = new YsmRig(List.of(shin));
            check(!partial.extract(leg, () -> {
                near(shin.getRotationX(), 0.25 - Math.PI / 4);
                return false;
            }), "应保留提取器的失败结果");
            near(shin.getRotationX(), 0.5);
        }
    }
}
