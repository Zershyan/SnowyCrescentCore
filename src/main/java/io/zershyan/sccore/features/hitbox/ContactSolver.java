package io.zershyan.sccore.features.hitbox;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

final class ContactSolver {
    private static final int MAX_ITERATIONS = 6;
    private final List<AABB> obstacles;
    private int remaining;

    ContactSolver(List<AABB> obstacles, int budget) {
        this.obstacles = obstacles;
        remaining = budget;
    }

    Vec3 slide(BodyShape body, Vec3 delta) {
        if (obstacles.isEmpty() || delta.lengthSqr() == 0) return delta;
        Vec3 moved = axis(body, Vec3.ZERO, new Vec3(0, delta.y, 0));
        var x = new Vec3(delta.x, 0, 0);
        var z = new Vec3(0, 0, delta.z);
        boolean xFirst = Math.abs(delta.x) >= Math.abs(delta.z);
        moved = axis(body, moved, xFirst ? x : z);
        return axis(body, moved, xFirst ? z : x);
    }

    private Vec3 axis(BodyShape body, Vec3 moved, Vec3 delta) {
        if (delta.lengthSqr() == 0) return moved;
        Vec3 from = body.offset().add(moved), to = from.add(delta);
        double time = 1;
        for (var box : body.boxes()) {
            var area = box.bounds().move(from).expandTowards(delta);
            for (var obstacle : obstacles) {
                if (!area.intersects(obstacle)) continue;
                if (--remaining < 0) return moved;
                var hit = box.sweep(from, box, to, obstacle);
                if (hit != null && !hit.leaving(delta)) {
                    time = Math.min(time, hit.time());
                    if (time == 0) return moved;
                }
            }
        }
        return moved.add(delta.scale(time));
    }

    @Nullable BodyShape fit(@Nullable BodyShape previous, BodyShape wanted, int subdivisions, double limit) {
        if (obstacles.isEmpty()) return wanted;
        if (previous == null || previous.boxes().size() != wanted.boxes().size()) return separate(null, wanted, limit);
        return rotate(previous, wanted, subdivisions, limit);
    }

    private @Nullable BodyShape rotate(BodyShape from, BodyShape to, int depth, double limit) {
        if (depth > 0 && turning(from, to)) {
            var middle = new ArrayList<OrientedBox>(to.boxes().size());
            for (int i = 0; i < to.boxes().size(); i++) {
                var start = from.boxes().get(i);
                var end = to.boxes().get(i);
                if (Math.signum(start.edge(0).cross(start.edge(1)).dot(start.edge(2)))
                        != Math.signum(end.edge(0).cross(end.edge(1)).dot(end.edge(2)))) return null;
                middle.add(start.middle(end));
            }
            var safe = rotate(from, new BodyShape(middle), depth - 1, limit);
            return safe == null ? null : rotate(safe, to, depth - 1, limit);
        }
        return separate(from, to, limit);
    }

    private static boolean turning(BodyShape a, BodyShape b) {
        for (int i = 0; i < a.boxes().size(); i++) {
            var from = a.boxes().get(i);
            var to = b.boxes().get(i);
            double cosine = from.turn(to);
            if (cosine < 0.966 || cosine < 0.999 && from.center().distanceToSqr(to.center()) > 0.01) return true;
        }
        return false;
    }

    private @Nullable BodyShape separate(@Nullable BodyShape previous, BodyShape wanted, double limit) {
        var shift = Vec3.ZERO;
        for (int pass = 0; pass < MAX_ITERATIONS; pass++) {
            Vec3 correction = Vec3.ZERO;
            for (int i = 0; i < wanted.boxes().size(); i++) {
                var end = wanted.boxes().get(i);
                var start = previous == null ? end : previous.boxes().get(i);
                var origin = previous == null ? shift : previous.offset();
                var area = end.bounds().move(shift);
                if (previous != null) area = area.minmax(start.bounds().move(origin));
                for (var obstacle : obstacles) {
                    if (!area.intersects(obstacle)) continue;
                    if (--remaining < 0) return null;
                    var contact = start.sweep(origin, end, shift, obstacle);
                    if (contact == null) continue;
                    var push = contact.push();
                    // 躺下时斜面擦过脚下方块的棱，应托起身体而不是向侧面挤出一个水平阻挡。
                    double lift = obstacle.maxY - end.bounds().minY - shift.y;
                    if (obstacle.maxY <= 1e-6 && push.y > 0 && lift > 0 && lift <= 0.125) push = new Vec3(0, lift + 1e-7, 0);
                    if (push.lengthSqr() > correction.lengthSqr()) correction = push;
                }
            }
            if (correction == Vec3.ZERO) return wanted.move(shift);
            shift = shift.add(correction);
            if (shift.lengthSqr() > limit * limit) return null;
        }
        return null;
    }
}
