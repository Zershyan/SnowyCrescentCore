package io.zershyan.sccore.features.hitbox;

import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.features.animation.AnimationPose;
import io.zershyan.sccore.features.hitbox.VanillaBody.Part;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.List;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;
import static io.zershyan.sccore.features.animation.AnimationChecks.check;
import static io.zershyan.sccore.features.animation.AnimationChecks.near;

public final class HitboxChecks {
    public static void run() {
        var bar = OrientedBox.cube(0, 0, 0, 0.8, 0.08, 0.08).transform(new Matrix4f().rotateZ((float) Math.PI / 4));
        var corner = new Vec3(0.5, -0.5, 0);
        var along = new Vec3(0.5, 0.5, 0);
        check(bar.bounds().contains(corner) && !bar.contains(corner) && bar.contains(along), "斜臂空角误判");
        var ray = new Vec3(0, 0, 2);
        check(Double.isInfinite(bar.clip(corner.subtract(ray), ray)), "斜臂外接框不应命中");
        near((float) bar.clip(along.subtract(ray), ray), 0.96);
        near((float) bar.clip(along, ray), 0);
        check(!bar.intersects(bar, new Vec3(0, 0.3, 0)) && bar.intersects(bar, new Vec3(0, 0.1, 0)), "旋转盒分离轴错误");
        var sheared = bar.transform(new Matrix4f().scale(2, 1, 0.5f));
        check(sheared.contains(new Vec3(1, 0.5, 0)) && !sheared.contains(new Vec3(1, 0.15, 0)), "斜切盒局部轴错误");
        var shape = new BodyShape(List.of(bar));
        check(!shape.touches(AABB.ofSize(corner, 0.1, 0.1, 0.1)) && shape.touches(AABB.ofSize(along, 0.1, 0.1, 0.1)), "实体接触误用外接框");
        var obstacle = new AABB(1, -2, -2, 2, 2, 2);
        var body = OrientedBox.cube(0, 0, 0, 0.25, 0.25, 0.25);
        near((float) body.travel(obstacle, new Vec3(3, 0, 0)), 0.25);
        near((float) body.travel(obstacle.move(-0.75, 0, 0), new Vec3(1, 0, 0)), 0);
        near((float) body.travel(obstacle.move(-0.8, 0, 0), new Vec3(-1, 0, 0)), 1);
        check(shape.clip(new Vec3(200, 0, 0), along.subtract(ray), along) == null, "移动后仍命中原位");
        vanilla();
    }

    private static void vanilla() {
        var right = new Part(-5, 2, 0, 0, 0, 0);
        var left = new Part(5, 2, 0, 0, 0, 0);
        var upper = new Part(0, 0, 0, 0, 0, 0);
        var leg = new Part(1.9f, 12, 0, 0, 0, 0);
        var other = new Part(-1.9f, 12, 0, 0, 0, 0);
        var pose = new AnimationPose();
        pose.blend(AnimationClip.builder(10).key(RIGHT_FOREARM, PITCH, 0, -90).key(RIGHT_HAND, ROLL, 0, 45).build(), 0, 1);
        for (boolean slim : new boolean[]{true, false}) {
            var body = VanillaBody.model(slim).create(new Matrix4f(), pose, upper, upper, left, right, leg, other);
            near((float) body.bounds().maxX, (slim ? 7 : 8) / 16.0);
            var hand = body.boxes().get(13);
            near((float) hand.edge(0).length(), (slim ? 3 : 4) / 32.0);
            check(hand.center().z < -0.25 && hand.edge(0).z < 0, "肘腕组合未传到手部");
        }
    }
}
