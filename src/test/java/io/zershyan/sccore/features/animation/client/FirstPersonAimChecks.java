package io.zershyan.sccore.features.animation.client;

import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.features.animation.AnimationPose;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;
import static io.zershyan.sccore.features.animation.AnimationChecks.*;

public final class FirstPersonAimChecks {
    public static void run() {
        var camera = new Vec3(23_000_000.25, 64.5, -12_000_000.75);
        for (int pitch : new int[]{-130, -90, -65, 0, 45, 90, 170}) {
            var view = new Matrix4f().rotateZYX(1.4f, (float) Math.toRadians(pitch), 0.73f);
            for (float shift : new float[]{0, 0.05f, -0.17f}) {
                var projection = new Matrix4f().perspective(1.1f, 16f / 9, 0.05f, 2048)
                        .translate(shift, -shift, 0).rotateX(shift).rotateY(-shift).scale(0.95f, 1, 1);
                var ray = FirstPersonAim.unproject(camera, projection, view);
                check(ray != null, "缺失屏幕中心射线");
                near((float) ray.direction().length(), 1);
                var matrix = new Matrix4f(projection).mul(view);
                for (double distance : new double[]{0.1, 1.5, 4.5}) {
                    var hit = ray.origin().add(ray.direction().scale(distance));
                    var screen = matrix.transformProject(hit.subtract(camera).toVector3f());
                    near(screen.x, 0);
                    near(screen.y, 0);
                }
                if (shift == 0) check(ray.origin().distanceTo(camera) < 1e-6, "普通投影从近裁面拾取");
            }
        }
        check(FirstPersonAim.unproject(camera, new Matrix4f().zero(), new Matrix4f()) == null, "退化投影没有回退");
        var pose = new AnimationPose();
        pose.blend(AnimationClip.builder(1).key(ROOT, PITCH, 0, 90).key(HEAD, ROLL, 0, 30).build(), 0, 1);
        check(!HeadLook.of(pose).pitchLocked() && !HeadLook.of(pose).yawLocked(), "躺卧或滚转误锁头部");
        var fixed = AnimationClip.builder(1).key(HEAD, PITCH, 0, 0).build();
        pose.blend(fixed, 0, 0.5f);
        check(!HeadLook.of(pose).pitchLocked(), "部分混合不应锁头");
        pose.blend(fixed, 0, 1);
        check(HeadLook.of(pose).pitchLocked() && !HeadLook.of(pose).yawLocked(), "零角度关键帧或单轴约束失效");
        pose.blend(AnimationClip.builder(1).key(HEAD, YAW, 0, 90).build(), 0, 1);
        check(HeadLook.of(pose).pitchLocked() && HeadLook.of(pose).yawLocked(), "完整头部约束失效");
    }
}
