package io.zershyan.sccore.compat.yes_steve_model.client;

import com.elfmcys.ysm.geckolib3.geo.render.built.GeoBone;
import com.elfmcys.ysm.geckolib3.model.AnimatedGeoBone;
import com.elfmcys.ysm.geckolib3.model.AnimatedGeoModel;
import com.elfmcys.ysm.proto.mixel.asset.model.data.BoneProto;
import io.zershyan.sccore.compat.yes_steve_model.YsmBones;
import io.zershyan.sccore.features.animation.AnimationPose;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

import static io.zershyan.sccore.features.animation.AnimationChecks.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

public final class YsmChecks {
    public static void run() {
        firstPerson();
        limitedHead();
        var base = new Matrix4f().translation(3, -2, 5).rotateY(0.8f).scale(1, 0.6f, 1);
        var parent = new Matrix4f().translate(0.125f, 0.25f, 0).rotateX(0.3f);
        var bonePose = new Matrix4f(parent).rotateZ(0.6f);
        var expected = new Matrix4f(base).mul(parent).rotateZ(0.6f).translate(0.25f, 1.5f, -0.5f).scale(-1, -1, 1);
        YsmPose.toPivot(base, bonePose, new Vector3f(4, 24, -8));
        check(bonePose.equals(expected, 1e-6f), "YSM 父链、支点或局部轴错误");
        check(YsmBones.joint(YsmBones.normalized("Neck")) == null, "不应把任意骨名当作标准关节");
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

    private static void limitedHead() {
        var proto = BoneProto.newBuilder().setName("Head").addPivot(0, 0, 0).addRotate(0.1f, 0.2f, 0).build();
        var bone = new AnimatedGeoBone(new GeoBone(proto, null), new float[AnimatedGeoModel.BONE_ATTRIBUTE_COUNT], 0);
        bone.setRotation(-0.7f, 1, 0.4f);
        var pose = new AnimationPose();
        pose.blend(AnimationClip.builder(1).key(HEAD, PITCH, 0, 5).key(HEAD, PITCH_MAX, 0, 20)
                .key(HEAD, YAW, 0, 15).key(HEAD, YAW_MIN, 0, -30).build(), 0, 1);
        var rig = new YsmRig(List.of(bone));
        rig.extract(pose, () -> {
            near(bone.getRotationX(), 0.1 - Math.toRadians(25));
            near(bone.getRotationY(), 0.2 + Math.toRadians(15));
            near(bone.getRotationZ(), 0.4);
            return true;
        });
        near(bone.getRotationX(), -0.7);
        near(bone.getRotationY(), 1);
        for (int sign : new int[]{1, -1}) {
            bone.setRotation(0, 0.2f + sign * (float) Math.PI, 0);
            rig.extract(halfTurnPose(sign), () -> {
                near(bone.getRotationY(), 0.2 - Math.toRadians(10 + sign * 180));
                return true;
            });
        }
    }

    private static void firstPerson() {
        var bones = List.of(bone("Root", ""), bone("AllBody", "Root"), bone("UpperBody", "AllBody"),
                bone("AllHead", "UpperBody"), bone("Head", "AllHead"), bone("Hair", "Head"),
                bone("LeftArm", "UpperBody"), bone("LeftForeArm", "LeftArm"), bone("Sleeve", "LeftForeArm"),
                bone("RightArm", "UpperBody"), bone("RightHandLocator", "RightArm"), bone("RightLeg", "AllBody"));
        var layout = YsmPose.layout(bones);
        check(layout.eye() == 4 && !layout.visible(layout.eye(), true), "必须在隐藏前取到 Head 支点");
        near(layout.eyeHeight(), 3.625);
        var locator = bone("ViewLocator", "Head");
        locator.pivot().set(1, 7, -14);
        var tall = YsmPose.layout(List.of(bone("Head", ""), locator));
        check(tall.eye() == 0 && tall.eyeHeight() == 7, "定位器只能调整眼高，镜头应留在真实头骨上");
        check(YsmPose.layout(List.of(bone("ViewLocator", ""))).eye() == 0, "无头骨时应保留定位器回退");
        check(YsmPose.layout(List.of(bone("AllHead", ""))).eye() == 0, "只有 AllHead 时应使用其支点");
        check(YsmPose.layout(List.of(bone("Root", ""))).eye() == -1, "缺头模型不能绑定到脚底");
        check(layout.joints()[0] == null && layout.joints()[1] == ROOT && layout.joints()[4] == HEAD,
                "YSM 第一人称不能改变全身关节映射");
        for (int i = 0; i < bones.size(); i++) {
            check(layout.visible(i, true) == (i < 3 || i > 5), "第一人称误过滤：" + bones.get(i).name());
            check(layout.visible(i, false) == (i < 3 || i > 10), "读图时误过滤：" + bones.get(i).name());
        }
        var animated = bones.stream().map(bone -> new AnimatedGeoBone(bone, new float[AnimatedGeoModel.BONE_ATTRIBUTE_COUNT], 0)).toList();
        animated.get(6).setHidden(false, true);
        animated.get(8).setHidden(true, false);
        var error = new IllegalStateException("中止读图");
        try {
            layout.withoutArms(animated, () -> {
                check(animated.subList(6, 11).stream().allMatch(AnimatedGeoBone::areCubesHidden), "地图手臂重复");
                check(!animated.get(2).areCubesHidden() && !animated.get(11).areCubesHidden(), "读图时身体丢失");
                throw error;
            });
            throw new AssertionError("读图异常丢失");
        } catch (IllegalStateException e) {
            check(e == error, "读图异常被替换");
        }
        for (int i = 0; i < animated.size(); i++) {
            var bone = animated.get(i);
            check(bone.areCubesHidden() == (i == 8) && bone.areChildrenHidden() == (i == 6), "读图后可见性泄漏：" + bone.getName());
        }
    }

    private static GeoBone bone(String name, String parent) {
        return new GeoBone(BoneProto.newBuilder().setName(name).setParent(parent).addPivot(0, 0, 0).addRotate(0, 0, 0).build(), null);
    }
}
