package io.zershyan.sccore.features.animation.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.api.animation.client.AttachmentPoint;
import io.zershyan.sccore.api.animation.client.BoneTransform;
import io.zershyan.sccore.api.animation.client.PlayerPose;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Objects;
import java.util.Set;

import static io.zershyan.sccore.features.animation.AnimationChecks.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

public final class PoseChecks {
    public static void run() {
        var camera = new Vec3(29_900_000.123, 74.5, -29_900_000.125);
        var base = new Matrix4f().translation(0.125f, 2, -0.25f).rotateZ(0.4f).scale(2, 0.5f, -1).rotateX(-0.6f);
        var builder = new PoseSnapshot.Builder(camera);
        var scratch = new Matrix4f(base);
        builder.add("Head", HEAD, scratch);
        scratch.identity();
        for (int i = 0; i < 3; i++) builder.add("duplicate", CHEST, scratch);
        builder.add("hidden", WAIST, scratch.scale(1, 0, 1));
        var pose = Objects.requireNonNull(builder.build(PlayerPose.Backend.YSM));
        check(pose.boneNames().equals(Set.of("Head")) && pose.bone("head").isEmpty() && pose.joint(CHEST).isEmpty(), "名称歧义未排除");
        check(pose.joint(WAIST).isEmpty() && pose.bone("Neck").isEmpty(), "不应生成无效挂点");
        var neck = AttachmentPoint.bone("Neck").orElse(AttachmentPoint.joint(HEAD));
        builder.add("Neck", null, new Matrix4f().translation(0, 1.6f, 0));
        var custom = Objects.requireNonNull(builder.build(PlayerPose.Backend.YSM));
        check(neck.resolve(custom).orElseThrow().position().equals(camera.add(0, 1.6f, 0)), "真实骨名没有优先于回退关节");
        check(pose.bone("Neck").isEmpty(), "切换模型污染了旧快照");
        var head = pose.joint(HEAD).orElseThrow();
        check(head == pose.bone("Head").orElseThrow(), "同一骨骼的名称与关节不一致");
        check(head.position().equals(camera.add(0.125, 2, -0.25)), "大坐标丢失精度");
        head.matrix().zero();
        head.relativeTo(camera).identity();
        check(head.relativeTo(camera).equals(base, 1e-6f), "外部修改影响已捕获姿态");
        var local = new Matrix4f().rotateY(0.3f).scale(1, 2, 3);
        var ears = AttachmentPoint.bone("Neck").orElse(AttachmentPoint.bone("neck"))
                .orElse(AttachmentPoint.joint(HEAD)).offsetPixels(0, -8, 0).transform(local);
        var expected = new Matrix4f(base).translate(0, -0.5f, 0).mul(local);
        local.zero();
        var point = ears.resolve(pose).orElseThrow();
        var up = new Vec3(0, -0.5, 0);
        check(point.position().distanceTo(head.point(up)) < 1e-7, "局部偏移错误");
        check(head.direction(up).distanceTo(point.position().subtract(head.position())) < 1e-7, "方向包含平移");
        check(point.relativeTo(camera).equals(expected, 1e-6f), "挂点局部矩阵顺序错误");
        check(point.transform(new Matrix4f().m00(Float.NaN)).isEmpty(), "接受非有限变换");
        check(BoneTransform.of(camera, new Matrix4f().m03(1)).isEmpty(), "接受透视变换");
        var origin = camera.add(-1, 2, 0.5);
        var stack = new PoseStack();
        stack.translate(-1, 2, 0.5);
        var before = stack.last();
        var error = new IllegalStateException("终止绘制");
        try {
            point.render(stack, origin, () -> {
                check(stack.last().pose().equals(expected, 1e-6f), "实体原点被重复叠加");
                var normal = new Matrix3f(expected).invert().transpose().transform(new Vector3f(1, 2, -3)).normalize();
                near(normal.distance(stack.last().transformNormal(1, 2, -3, new Vector3f())), 0);
                throw error;
            });
            throw new AssertionError("绘制异常丢失");
        } catch (IllegalStateException e) {
            check(e == error && stack.last() == before && stack.clear(), "异常后未还原位置和法线栈");
        }
    }
}
