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
        var wall = new AABB(1, -2, -2, 2, 2, 2);
        var floor = new AABB(-4, -1, -4, 4, 0, 4);
        var solver = new ContactSolver(List.of(wall, floor), 2048);
        var player = cube(0, 0.25);
        var stopped = solver.slide(player, new Vec3(4, -0.1, 0.5));
        check(stopped.distanceTo(new Vec3(0.75, 0, 0.5)) < 1e-6, "应拦住高速穿墙并沿墙滑动");
        var embedded = solver.fit(null, cube(0, 0.1), 0, 1);
        check(embedded != null && !embedded.touches(floor) && embedded.offset().y > 0.149, "地板内部没有向上推出");
        var forced = solver.fit(player, cube(2.8, 0.25), 3, 4);
        check(forced != null && forced.bounds().maxX <= 1.00001, "强制动画跳过整墙后未退回原侧");
        check(solver.fit(player, cube(2.8, 0.25), 3, 1) == null, "超过解算预算不得放行");
        var thin = new ContactSolver(List.of(new AABB(-1, -1, -1, 1, 0.5, 1)), 128);
        near((float) thin.slide(cube(0, 1.5), new Vec3(0, -3, 0)).y, -0.75);
        var spin = new ContactSolver(List.of(new AABB(0.96, -0.2, -0.3, 1.5, 0.2, 0.3)), 2048);
        var arm = OrientedBox.cube(0.8, 0, 0, 0.25, 0.08, 0.08);
        var before = new BodyShape(List.of(arm.transform(new Matrix4f().rotateZ(-1))));
        var after = new BodyShape(List.of(arm.transform(new Matrix4f().rotateZ(1))));
        var middle = before.boxes().getFirst().middle(after.boxes().getFirst());
        near((float) middle.center().x, 0.8);
        check(spin.fit(before, after, 4, 0.04) == null, "两端都安全的旋转仍可能在中间穿墙");
        var cornerSolver = new ContactSolver(List.of(floor, wall, new AABB(-2, -1, 1, 2, 2, 2)), 256);
        var cornerStop = cornerSolver.slide(player, new Vec3(3, -1, 2));
        check(cornerStop.distanceTo(new Vec3(0.75, 0, 0.75)) < 1e-6, "墙角两个轴都应被拦住");
        check(new ContactSolver(List.of(wall), 0).slide(player, new Vec3(3, 0, 0)).equals(Vec3.ZERO), "预算耗尽时穿墙");
        check(solver.slide(cube(0.8, 0.25), new Vec3(3, 0, 0)).x == 0, "已嵌入后不能从另一侧冲出");
        near((float) solver.slide(cube(0.8, 0.25), new Vec3(-1, 0, 0)).x, -1);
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
            var wall = new AABB(0.7, -0.6, -0.6, 1.7, 1.6, 0.6);
            var solver = new ContactSolver(List.of(wall), 500_000);
            var delta = new Vec3(0.9, 0, 0);
            long start = System.nanoTime();
            double total = 0;
            for (int i = 0; i < 10_000; i++) total += solver.slide(body, delta).x;
            near((float) (total / 10_000), 0.7 - body.bounds().maxX);
            System.out.printf("24 部位单墙扫掠 10000 次（细臂=%s）：%.2f ms%n", slim, (System.nanoTime() - start) / 1e6);
        }
    }

    private static BodyShape cube(double x, double y) {
        return new BodyShape(List.of(OrientedBox.cube(x, y, 0, 0.25, 0.25, 0.25)));
    }
}
