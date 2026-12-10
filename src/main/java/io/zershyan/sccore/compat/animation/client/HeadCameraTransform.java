package io.zershyan.sccore.compat.animation.client;

import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * 动画相对于原版姿态的第一人称头部相机变换状态，所有分量均与玩家实时鼠标转头解耦以便平滑插值。
 */
record HeadCameraTransform(
        Vector3fc bodyOffset,
        Quaternionfc bodyRotation,
        Vector3fc headRotationOffset,
        Vector3fc headMouseWeight
) {
    private static final Vector3fc ZERO_VEC = new Vector3f();
    private static final Vector3fc UNIT_WEIGHT = new Vector3f(1f, 1f, 1f);
    private static final Quaternionfc IDENTITY_ROT = new Quaternionf();
    static final HeadCameraTransform IDENTITY = new HeadCameraTransform(ZERO_VEC, IDENTITY_ROT, ZERO_VEC, UNIT_WEIGHT);

    private static final float EPSILON = 1.0e-5f;
    private static final float RESPONSE_TICKS = 1.5f;

    HeadCameraTransform stepToward(HeadCameraTransform target, float frameTicks) {
        if (this == target || !Float.isFinite(frameTicks) || frameTicks <= 0f) return this;

        float alpha = (float) -Math.expm1(-frameTicks / RESPONSE_TICKS);
        return new HeadCameraTransform(
                bodyOffset.lerp(target.bodyOffset, alpha, new Vector3f()),
                bodyRotation.slerp(target.bodyRotation, alpha, new Quaternionf()).normalize(),
                new Vector3f(
                        lerpAngleRad(headRotationOffset.x(), target.headRotationOffset.x(), alpha),
                        lerpAngleRad(headRotationOffset.y(), target.headRotationOffset.y(), alpha),
                        lerpAngleRad(headRotationOffset.z(), target.headRotationOffset.z(), alpha)
                ),
                headMouseWeight.lerp(target.headMouseWeight, alpha, new Vector3f())
        );
    }

    boolean isNeutral() {
        float epsSq = EPSILON * EPSILON;
        float rx = bodyRotation.x();
        float ry = bodyRotation.y();
        float rz = bodyRotation.z();
        float wx = headMouseWeight.x() - 1f;
        float wy = headMouseWeight.y() - 1f;
        float wz = headMouseWeight.z() - 1f;
        return bodyOffset.lengthSquared() < epsSq
                && rx * rx + ry * ry + rz * rz < epsSq
                && headRotationOffset.lengthSquared() < epsSq
                && wx * wx + wy * wy + wz * wz < epsSq;
    }

    static @Nullable Quaternionf headRotation(Matrix4fc pose) {
        Vector3f forward = pose.transformDirection(0f, 0f, -1f, new Vector3f());
        Vector3f up = pose.transformDirection(0f, -1f, 0f, new Vector3f());
        if (forward.lengthSquared() < EPSILON * EPSILON) return null;

        // 模型的 -Y 为上、-Z 为前；正交化可去掉缩放与父级剪切影响。
        forward.normalize();
        Vector3f right = forward.cross(up, new Vector3f());
        if (right.lengthSquared() < EPSILON * EPSILON) return null;

        right.normalize().cross(forward, up);
        Matrix3f basis = new Matrix3f().setColumn(0, right).setColumn(1, up).setColumn(2, forward.negate());
        return new Quaternionf().setFromNormalized(basis).normalize();
    }

    /**
     * 将模型局部空间（+Y 向下、+X 向左）的 ZYX 欧拉角映射到 Camera 局部基（+Y 向上、+X 向右）。
     * 基变换 diag(-1, -1, 1) 保持 Z 旋转同号、翻转 X/Y 旋转符号。
     */
    static Quaternionf headLocalToCamera(float xRot, float yRot, float zRot) {
        return new Quaternionf().rotationZYX(zRot, -yRot, -xRot);
    }

    static float wrapRadians(float radians) {
        return (float) Math.IEEEremainder(radians, Math.PI * 2.0);
    }

    private static float lerpAngleRad(float current, float target, float alpha) {
        return wrapRadians(current + wrapRadians(target - current) * alpha);
    }

    static boolean isFinite(Vector3fc v) {
        return Float.isFinite(v.x()) && Float.isFinite(v.y()) && Float.isFinite(v.z());
    }

    static boolean isFinite(Quaternionfc q) {
        return Float.isFinite(q.x()) && Float.isFinite(q.y()) && Float.isFinite(q.z()) && Float.isFinite(q.w());
    }

    static float clampUnit(float value) {
        return Mth.clamp(value, 0f, 1f);
    }

    record Angles(float yaw, float pitch, float roll) {
        static Angles from(Quaternionfc view, Angles previous) {
            Matrix3f matrix = new Matrix3f().rotation(view);
            double cosPitch = Math.hypot(matrix.m20(), matrix.m22());
            double x = Math.atan2(-matrix.m21(), cosPitch);
            if (cosPitch < EPSILON) {
                double z = Math.toRadians(-previous.roll);
                double y = Math.atan2(-matrix.m02(), matrix.m00()) + Math.copySign(1.0, x) * z;
                return fromYXZ(x, y, z).near(previous);
            }

            double y = Math.atan2(matrix.m20(), matrix.m22());
            double z = Math.atan2(matrix.m01(), matrix.m11());
            Angles a = fromYXZ(x, y, z).near(previous);
            Angles b = fromYXZ(Math.PI - x, y + Math.PI, z + Math.PI).near(previous);
            return a.distanceSquared(previous) <= b.distanceSquared(previous) ? a : b;
        }

        private static Angles fromYXZ(double x, double y, double z) {
            // 与 Camera#setRotation 的 YXZ(π − yaw, −pitch, −roll) 互逆。
            return new Angles(180f - (float) Math.toDegrees(y), -(float) Math.toDegrees(x), -(float) Math.toDegrees(z));
        }

        private Angles near(Angles previous) {
            return new Angles(near(yaw, previous.yaw), near(pitch, previous.pitch), near(roll, previous.roll));
        }

        private static float near(float angle, float reference) {
            return reference + (float) Math.IEEEremainder(angle - reference, 360.0);
        }

        private float distanceSquared(Angles other) {
            float dy = yaw - other.yaw;
            float dp = pitch - other.pitch;
            float dr = roll - other.roll;
            return dy * dy + dp * dp + dr * dr;
        }
    }
}
