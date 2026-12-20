package io.zershyan.sccore.features.animation.client.vanilla;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.zershyan.sccore.features.animation.AnimationPose;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import static io.zershyan.sccore.features.animation.AnimationChecks.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

final class FirstPersonChecks {
    static void run() {
        headPose();
        bodyParts();
        smooth();
        crouching();
        lyingTurn();
        angles();
    }

    private static void headPose() {
        var root = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, false), 64, 64).bakeRoot();
        var model = new PlayerModel<>(root, false);
        var pose = new AnimationPose();
        var animation = new VanillaAnimation(model, pose, VanillaAnimation.Parts.NO_HEAD);
        var stack = new PoseStack();
        stack.mulPose(new Quaternionf().rotationY(Mth.PI));
        stack.scale(-0.9375f, -0.9375f, 0.9375f);
        stack.translate(0, -1.501f, 0);
        var base = new Matrix4f(stack.last().pose());
        var eye = HeadCameraTransform.eye(base);
        near(eye.y, 1.61959);
        near(eye.z, 0);
        for (int degrees : new int[]{-90, -45, 0, 45, 70, 86, 90}) {
            float pitch = degrees * Mth.DEG_TO_RAD;
            var pitched = new Matrix4f(base).rotateX(pitch);
            var looking = HeadCameraTransform.eye(pitched);
            near(looking.y, base.m31() + Math.cos(pitch) * (eye.y - base.m31()));
            near(looking.x, eye.x);
            near(looking.z, Math.sin(pitch) * (eye.y - base.m31()));
        }
        var mouse = new Quaternionf().rotationYXZ(Mth.PI - 0.4f, -0.2f, -0.1f);
        near(Math.abs(HeadCameraTransform.rotation(base, base, mouse, 0).dot(mouse)), 1);
        for (int sign : new int[]{1, -1}) {
            var half = halfTurnPose(sign);
            model.head.yRot = -sign * Mth.PI;
            stack.pushPose();
            new VanillaAnimation(model, half, VanillaAnimation.Parts.NO_HEAD).head(stack);
            var expected = new Matrix4f(base).rotateY((10 + sign * 180) * Mth.DEG_TO_RAD);
            check(stack.last().pose().equals(expected, 1e-5f), "原版头骨未按单侧半圈限位旋转");
            stack.popPose();
        }

        model.head.setRotation(0.2f, 0.4f, 0);
        model.head.visible = false;
        var reference = new Matrix4f(base).rotateY(0.4f).rotateX(0.2f);
        pose.blend(AnimationClip.builder(10).key(ROOT, ROLL, 0, 30).key(WAIST, PITCH, 0, 45)
                .key(CHEST, YAW, 0, -25).key(HEAD, X, 0, 2).key(HEAD, PITCH, 0, 0).build(), 0, 1);
        animation.root(stack);
        animation.head(stack);
        var actual = stack.last().pose();
        var expected = new Matrix4f(base).translate(0, 0.75f, 0).rotateZ(30 * Mth.DEG_TO_RAD)
                .rotateX(45 * Mth.DEG_TO_RAD).translate(0, -0.375f, 0).rotateY(-25 * Mth.DEG_TO_RAD)
                .translate(0.125f, -0.375f, 0).rotateY(0.4f);
        check(actual.equals(expected, 1e-5f), "头部没有复用根、腰、胸与稀疏头部通道");
        near(HeadCameraTransform.eye(actual).distance(HeadCameraTransform.eye(expected)), 0);
        near(model.head.xRot, 0.2);
        check(!model.head.visible && VanillaAnimation.current() == null, "相机采样污染了渲染状态");
        var rotation = HeadCameraTransform.rotation(reference, actual, mouse, 0);
        var forward = expected.transformDirection(0, 0, -1, new Vector3f()).normalize();
        near(rotation.transform(new Vector3f(0, 0, -1)).distance(forward), 0);

        pose.blend(AnimationClip.builder(1).key(HEAD, PITCH, 0, 3).key(HEAD, PITCH_MAX, 0, 7)
                .key(HEAD, YAW, 0, -5).key(HEAD, YAW_MAX, 0, 20).build(), 0, 1);
        stack.setIdentity();
        stack.mulPose(base);
        animation.root(stack);
        animation.head(stack);
        expected.rotateY(15 * Mth.DEG_TO_RAD - 0.4f).rotateX(10 * Mth.DEG_TO_RAD);
        check(stack.last().pose().equals(expected, 1e-5f), "复合姿势的转角范围必须在头骨局部计算");
        near(model.head.xRot, 0.2);
        near(model.head.yRot, 0.4);
    }

    private static void bodyParts() {
        var root = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, true), 64, 64).bakeRoot();
        var model = new PlayerModel<>(root, true);
        var armorRoot = LayerDefinition.create(HumanoidArmorModel.createBodyLayer(new CubeDeformation(1)), 64, 32).bakeRoot();
        var armor = new HumanoidArmorModel<>(armorRoot);
        var pose = new AnimationPose();
        var first = new VanillaAnimation(model, pose, VanillaAnimation.Parts.NO_HEAD);
        var third = new VanillaAnimation(model, pose, VanillaAnimation.Parts.FULL);
        var map = new VanillaAnimation(model, pose, VanillaAnimation.Parts.TORSO_AND_LEGS);
        check(vertices(map, model) == 6 * 24 && vertices(map, armor) == 3 * 24, "读地图时不能重复绘制双臂和护臂");
        check(vertices(first, model) == 10 * 24, "第一人称应绘出双臂、躯干、双腿和皮肤外层");
        check(vertices(first, armor) == 5 * 24, "第一人称护甲应含护臂，不含头盔");
        model.leftSleeve.visible = false;
        check(vertices(first, model) == 9 * 24, "未遵循左袖皮肤设置");
        check(vertices(third, model) == 11 * 24 && vertices(third, armor) == 7 * 24, "第一人称污染第三人称");
        pose.blend(AnimationClip.builder(4).key(LEFT_FOREARM, PITCH, 0, -60).key(RIGHT_HAND, ROLL, 0, 20).build(), 0, 1);
        check(vertices(first, model) == 6 * 24 + 3 * 120, "双手动画应同步切分双臂和可见袖子");
        check(vertices(first, armor) == 3 * 24 + 2 * 120, "护臂未随前臂和手腕变形");
        VanillaAnimation.withFrame(first, () -> {
            VanillaAnimation.withFrame(null, () -> check(VanillaAnimation.current() == null, "嵌套绘制继承了错误的姿态"));
            check(VanillaAnimation.current() == first, "嵌套绘制未恢复姿态");
        });
        check(VanillaAnimation.current() == null, "护甲帧泄漏");
    }

    private static int vertices(VanillaAnimation animation, HumanoidModel<?> model) {
        var buffer = new VertexCounter();
        var stack = new PoseStack();
        check(animation.draw(model, stack, buffer, 0, 0, -1) && stack.clear(), "模型绘制未正确释放姿态栈");
        return buffer.count;
    }

    private static final class VertexCounter implements VertexConsumer {
        int count;

        @Override public VertexConsumer addVertex(float x, float y, float z) { count++; return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }

    private static void smooth() {
        var target = new AnimationPose();
        target.blend(AnimationClip.builder(10).key(HEAD, YAW, 0, 60).key(ROOT, X, 0, 4).build(), 0, 0.5f);
        var single = new AnimationPose();
        var split = new AnimationPose();
        single.approach(target, 0.75f);
        split.approach(target, 0.5f);
        split.approach(target, 0.5f);
        near(single.resolve(ROOT, X, 0), 1.5);
        near(single.resolve(HEAD, YAW, 0.8f), split.resolve(HEAD, YAW, 0.8f));
        near(single.resolve(HEAD, YAW, 1) - single.resolve(HEAD, YAW, 0), 0.625);
        near(single.resolve(HEAD, PITCH, 0.6f), 0.6);
        var rest = new AnimationPose();
        single.approach(rest, 0);
        near(single.resolve(ROOT, X, 0), 1.5);
        for (int i = 0; i < 25; i++) single.approach(rest, 0.5f);
        check(single.isEmpty(), "动画停止后没有交还原版姿态");
        var a = new AnimationPose();
        var b = new AnimationPose();
        a.blend(AnimationClip.builder(1).key(HEAD, ROLL, 0, 179).build(), 0, 1);
        b.blend(AnimationClip.builder(1).key(HEAD, ROLL, 0, -179).build(), 0, 1);
        a.approach(b, 0.5f);
        near(Math.abs(a.resolve(HEAD, ROLL, 0)), Math.PI);
        a.approach(rest, 1);
        check(a.isEmpty(), "切换视角后仍有残留");
    }

    private static void crouching() {
        var crouch = new HeadCameraTransform.Crouch();
        var standing = new Vec3(0, 1.62, 0);
        var down = new Vec3(0, 1.25, 0);
        check(crouch.apply(standing, false, 0).equals(standing), "初始眼位不应从零爬升");
        var first = crouch.apply(down, true, 0.25f);
        check(first.y > 1.55 && first.y < standing.y, "潜行首帧跳变");
        var up = crouch.apply(standing, false, 0.25f);
        check(up.y > first.y && up.y < standing.y, "快速松开潜行不应跳到目标");
        for (int i = 0; i < 25; i++) crouch.apply(down, true, 1);
        check(crouch.apply(down, true, 1).equals(down), "潜行没有收敛");
        var tilted = down.add(0.3, -0.1, 0.2);
        check(crouch.apply(tilted, true, 0.1f).equals(tilted), "非潜行变化不应延迟");
        crouch.reset();
        check(crouch.apply(standing, false, 0).equals(standing), "换角色残留潜行过渡");
        crouch.apply(standing, true, 0.5f);
        var delayed = crouch.apply(down.add(0, -0.2, 0.3), true, 1);
        check(delayed.distanceTo(standing) < 0.2 && delayed.y < standing.y, "模型晚一帧下蹲时眼位跳变");
        crouch.apply(delayed, false, 0.5f);
        check(crouch.apply(standing, false, 0).distanceTo(delayed) < 1e-6, "暂停期间起身不应提前移动");
    }

    private static void lyingTurn() {
        var pose = new Quaternionf().rotationZYX(-Mth.HALF_PI, 0, Mth.HALF_PI);
        for (int degrees = -180; degrees <= 180; degrees += 15) {
            float yaw = degrees * Mth.DEG_TO_RAD;
            var reference = new Matrix4f().rotateY(-yaw);
            var animated = new Matrix4f(reference).rotate(pose);
            var input = new Quaternionf().rotationYXZ(-yaw, -0.3f, 0);
            var actual = HeadCameraTransform.rotation(reference, animated, input, yaw);
            near(Math.abs(actual.dot(new Quaternionf(pose).mul(input))), 1);
        }
    }

    private static void angles() {
        var previous = new HeadCameraTransform(30, -95, 20);
        for (int pitch = -95; pitch <= 95; pitch++) {
            var view = new Quaternionf().rotationYXZ(150 * Mth.DEG_TO_RAD, -pitch * Mth.DEG_TO_RAD, -20 * Mth.DEG_TO_RAD);
            previous = HeadCameraTransform.from(view, previous);
            check(Math.abs(previous.pitch() - pitch) < 0.002 && Math.abs(previous.yaw() - 30) < 0.002
                    && Math.abs(previous.roll() - 20) < 0.002, "垂直姿态附近相机翻转：" + previous);
        }
    }
}
