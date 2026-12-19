package io.zershyan.sccore.features.hitbox;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;

/** 三条半边保留父骨非均匀缩放造成的斜切，面法线不一定平行于半边。 */
public final class OrientedBox {
    private static final Vec3[] WORLD = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};
    private static final double EPS = 1e-8;
    private final Vec3 center;
    private final Vec3[] edges;
    private final Vec3[] normals;
    private final AABB bounds;

    public OrientedBox(Vec3 center, Vec3 x, Vec3 y, Vec3 z) {
        this.center = center;
        edges = new Vec3[]{x, y, z};
        normals = new Vec3[]{y.cross(z), z.cross(x), x.cross(y)};
        double volume = Math.abs(normals[0].dot(x));
        if (!(volume > 1e-14) || !Double.isFinite(volume + center.lengthSqr())) {
            throw new IllegalArgumentException("无效的碰撞体");
        }
        double dx = radius(WORLD[0]), dy = radius(WORLD[1]), dz = radius(WORLD[2]);
        bounds = new AABB(center.x - dx, center.y - dy, center.z - dz, center.x + dx, center.y + dy, center.z + dz);
    }

    public static OrientedBox cube(double x, double y, double z, double dx, double dy, double dz) {
        return new OrientedBox(new Vec3(x, y, z), WORLD[0].scale(dx), WORLD[1].scale(dy), WORLD[2].scale(dz));
    }

    public OrientedBox transform(Matrix4fc matrix) {
        return new OrientedBox(vector(matrix, center).add(matrix.m30(), matrix.m31(), matrix.m32()),
                vector(matrix, edges[0]), vector(matrix, edges[1]), vector(matrix, edges[2]));
    }

    private static Vec3 vector(Matrix4fc m, Vec3 v) {
        return new Vec3(m.m00() * v.x + m.m10() * v.y + m.m20() * v.z,
                m.m01() * v.x + m.m11() * v.y + m.m21() * v.z,
                m.m02() * v.x + m.m12() * v.y + m.m22() * v.z);
    }

    public AABB bounds() { return bounds; }
    public Vec3 center() { return center; }
    public Vec3 edge(int axis) { return edges[axis]; }

    public Vec3 corner(int index) {
        var point = center;
        for (int i = 0; i < 3; i++) point = (index & 1 << i) == 0 ? point.subtract(edges[i]) : point.add(edges[i]);
        return point;
    }

    private double radius(Vec3 axis) {
        return Math.abs(axis.dot(edges[0])) + Math.abs(axis.dot(edges[1])) + Math.abs(axis.dot(edges[2]));
    }

    public boolean contains(Vec3 point) {
        var offset = point.subtract(center);
        for (Vec3 normal : normals) if (Math.abs(normal.dot(offset)) > radius(normal)) return false;
        return true;
    }

    public double clip(Vec3 start, Vec3 delta) {
        var offset = start.subtract(center);
        double near = 0, far = 1;
        for (Vec3 normal : normals) {
            double position = offset.dot(normal), speed = delta.dot(normal), r = radius(normal);
            if (Math.abs(speed) <= 1e-14) {
                if (Math.abs(position) > r) return Double.POSITIVE_INFINITY;
                continue;
            }
            double a = (-r - position) / speed, b = (r - position) / speed;
            near = Math.max(near, Math.min(a, b));
            far = Math.min(far, Math.max(a, b));
            if (near > far) return Double.POSITIVE_INFINITY;
        }
        return near;
    }

    public boolean intersects(OrientedBox other, Vec3 otherOrigin) {
        var difference = other.center.add(otherOrigin).subtract(center);
        for (int i = 0; i < 3; i++) {
            if (separated(normals[i], other, difference) || separated(other.normals[i], other, difference)) return false;
            for (var axis : other.edges) if (separated(edges[i].cross(axis), other, difference)) return false;
        }
        return true;
    }

    private boolean separated(Vec3 axis, OrientedBox other, Vec3 difference) {
        return axis.lengthSqr() > 1e-24 && Math.abs(axis.dot(difference)) >= radius(axis) + other.radius(axis);
    }

    boolean intersects(AABB target) {
        return new Sweep(target, Vec3.ZERO).test();
    }

    // 只裁剪本次平移。起点已经相交时允许脱离，绝不反向平移模型。
    double travel(AABB target, Vec3 delta) {
        var sweep = new Sweep(target, delta);
        return sweep.test() && sweep.enter >= 0 ? sweep.enter : 1;
    }

    private final class Sweep {
        private final Vec3 separation, half, movement;
        private double enter = Double.NEGATIVE_INFINITY, exit = 1;

        private Sweep(AABB target, Vec3 movement) {
            separation = target.getCenter().subtract(center);
            half = new Vec3(target.getXsize(), target.getYsize(), target.getZsize()).scale(0.5);
            this.movement = movement;
        }

        private boolean test() {
            for (int i = 0; i < 3; i++) {
                if (!axis(WORLD[i]) || !axis(normals[i])) return false;
                for (var world : WORLD) if (!axis(edges[i].cross(world))) return false;
            }
            return true;
        }

        private boolean axis(Vec3 axis) {
            double length = axis.length();
            if (length < 1e-12) return true;
            double reach = radius(axis) + Math.abs(axis.x) * half.x + Math.abs(axis.y) * half.y + Math.abs(axis.z) * half.z;
            double distance = separation.dot(axis), speed = movement.dot(axis);
            double tolerance = EPS * length;
            if (Math.abs(speed) < tolerance) return Math.abs(distance) < reach - tolerance;
            if (speed < 0) distance = -distance;
            double gap = distance - reach;
            enter = Math.max(enter, Math.abs(gap) < tolerance ? 0 : gap / Math.abs(speed));
            exit = Math.min(exit, (distance + reach) / Math.abs(speed));
            return exit > Math.max(0, enter);
        }
    }
}
