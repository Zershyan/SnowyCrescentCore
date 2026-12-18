package io.zershyan.sccore.features.hitbox;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;
import org.joml.Matrix4fc;
import org.joml.Quaterniond;
import org.joml.Vector3d;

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

    double turn(OrientedBox next) {
        double cosine = 1;
        for (int i = 0; i < 3; i++) {
            var a = edges[i];
            var b = next.edges[i];
            cosine = Math.min(cosine, a.dot(b) / Math.sqrt(a.lengthSqr() * b.lengthSqr()));
        }
        return cosine;
    }

    private Quaterniond orientation() {
        var x = edges[0].scale(1 / edges[0].length());
        var z = normals[2].scale(1 / normals[2].length());
        var y = z.cross(x);
        return new Matrix3d(x.x, x.y, x.z, y.x, y.y, y.z, z.x, z.y, z.z).getNormalizedRotation(new Quaterniond());
    }

    // 弧中点比直接插值角点多出弓高；直接线性插值会让旋转中的肢体缩短。
    OrientedBox middle(OrientedBox other) {
        var rotation = other.orientation().div(orientation()).normalize();
        if (rotation.w < 0) rotation.mul(-1);
        var axis = new Vec3(rotation.x, rotation.y, rotation.z);
        var mid = center.lerp(other.center, 0.5).add(other.center.subtract(center).cross(axis).scale(0.5 / (1 + rotation.w)));
        var half = new Quaterniond().slerp(rotation, 0.5);
        var inverse = half.conjugate(new Quaterniond());
        var basis = new Vec3[3];
        for (int i = 0; i < 3; i++) {
            var a = edges[i];
            var b = other.edges[i];
            var mean = half.transform(new Vector3d(a.x, a.y, a.z)).add(inverse.transform(new Vector3d(b.x, b.y, b.z))).mul(0.5);
            basis[i] = new Vec3(mean.x, mean.y, mean.z);
        }
        return new OrientedBox(mid, basis[0], basis[1], basis[2]);
    }

    double radius(Vec3 axis) {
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

    /** 各分离轴上同时重叠的时间区间。已嵌入时记录最小推出方向；扫入时记录入口侧。 */
    @Nullable Contact sweep(Vec3 from, OrientedBox target, Vec3 to, AABB block) {
        var interval = new Contact(center.add(from).subtract(block.getCenter()), target.center.add(to).subtract(block.getCenter()), block);
        for (var axis : WORLD) if (!interval.test(axis, this, target)) return null;
        if (!interval.axes(this, this, target) || this != target && !interval.axes(target, this, target)) return null;
        return interval.overlap && interval.correction <= EPS ? null : interval;
    }

    static final class Contact {
        private final Vec3 start, end, half;
        private double enter = 0, exit = 1, shortest = Double.POSITIVE_INFINITY;
        private Vec3 normal = Vec3.ZERO;
        private double correction;
        private boolean overlap = true;

        private Contact(Vec3 start, Vec3 end, AABB block) {
            this.start = start;
            this.end = end;
            half = new Vec3(block.getXsize() / 2, block.getYsize() / 2, block.getZsize() / 2);
        }

        double time() { return enter; }
        Vec3 push() { return normal.scale(correction + EPS); }
        boolean leaving(Vec3 movement) { return overlap && movement.dot(normal) >= -EPS; }

        private boolean axes(OrientedBox frame, OrientedBox a, OrientedBox b) {
            for (int i = 0; i < 3; i++) {
                if (!test(frame.normals[i], a, b)) return false;
                for (var axis : WORLD) if (!test(frame.edges[i].cross(axis), a, b)) return false;
            }
            return true;
        }

        private boolean test(Vec3 axis, OrientedBox a, OrientedBox b) {
            double length = axis.length();
            if (length < 1e-12) return true;
            double wall = Math.abs(axis.x) * half.x + Math.abs(axis.y) * half.y + Math.abs(axis.z) * half.z;
            double ra = wall + a.radius(axis), rb = a == b ? ra : wall + b.radius(axis);
            double p = start.dot(axis), q = end.dot(axis);
            return side(axis, length, ra - p, rb - q) && side(axis, -length, ra + p, rb + q);
        }

        private boolean side(Vec3 axis, double length, double first, double last) {
            double tolerance = EPS * Math.abs(length);
            if (first <= tolerance) {
                if (last <= tolerance) return false;
                double time = Math.max(0, first / (first - last));
                if (overlap || time > enter) {
                    overlap = false;
                    enter = time;
                    normal = axis.scale(1 / length);
                    correction = last / Math.abs(length);
                }
            } else {
                if (last <= tolerance) exit = Math.min(exit, first / (first - last));
                if (overlap && first / Math.abs(length) < shortest) {
                    shortest = first / Math.abs(length);
                    normal = axis.scale(1 / length);
                    correction = last / Math.abs(length);
                }
            }
            return enter < exit;
        }
    }
}
