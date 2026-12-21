package io.zershyan.sccore.features.animation.client.vanilla;

import io.zershyan.sccore.features.animation.JointTransform;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

public record HeadCameraTransform(float yaw, float pitch, float roll) {
    static final class Crouch {
        private @Nullable Vec3 last;
        private Vec3 correction = Vec3.ZERO;
        private boolean crouching;
        private float transition;

        void reset() {
            last = null;
            correction = Vec3.ZERO;
            transition = 0;
        }

        Vec3 apply(Vec3 eye, boolean down, float ticks) {
            // YSM 的蹲姿可能晚于按键数帧，短暂跟踪目标后仅衰减残差，不持续平滑转头。
            if (last != null && down != crouching) transition = 4;
            crouching = down;
            float elapsed = Math.clamp(ticks, 0, 1);
            if (transition > 0 && last != null) {
                correction = last.subtract(eye);
                transition -= elapsed;
            }
            if (correction.lengthSqr() > 1e-10) {
                double amount = Math.min(-Math.expm1(-elapsed / 1.5), 0.17 * elapsed / correction.length());
                correction = correction.scale(1 - amount);
            } else correction = Vec3.ZERO;
            last = eye.add(correction);
            return last;
        }
    }

    static Vector3f eye(Matrix4fc head) {
        // 原版头骨支点在颈根。只沿骨骼局部上轴到眼睛，不再沿视线前推。
        return head.transformPosition(0, -JointTransform.EYE / 16, 0, new Vector3f());
    }

    static Quaternionf rotation(Matrix4fc reference, Matrix4fc animated, Quaternionfc camera, float bodyTurn) {
        var inverse = new Quaternionf().setFromUnnormalized(reference).conjugate();
        var delta = new Quaternionf().setFromUnnormalized(animated).mul(inverse);
        // 躺卧时身体会追随鼠标转向。将动画增量还原到起始朝向，避免把水平输入绕成滚转。
        return delta.rotateLocalY(bodyTurn).rotateY(-bodyTurn).mul(camera).normalize();
    }

    public Quaternionf rotation() {
        return new Quaternionf().rotationYXZ(Mth.PI - yaw * Mth.DEG_TO_RAD, -pitch * Mth.DEG_TO_RAD, -roll * Mth.DEG_TO_RAD);
    }

    public Vec3 behind(double distance) {
        return new Vec3(rotation().transform(new Vector3f(0, 0, (float) distance)));
    }

    public static HeadCameraTransform from(Quaternionfc view, HeadCameraTransform previous) {
        var matrix = new Matrix3f().rotation(view);
        double cosPitch = Math.hypot(matrix.m20(), matrix.m22());
        double x = Math.atan2(-matrix.m21(), cosPitch);
        if (cosPitch < 1e-5) {
            double z = Math.toRadians(-previous.roll);
            double y = Math.atan2(-matrix.m02(), matrix.m00()) + Math.copySign(1, x) * z;
            return previous.nearest(x, y, z);
        }
        double y = Math.atan2(matrix.m20(), matrix.m22());
        double z = Math.atan2(matrix.m01(), matrix.m11());
        var a = previous.nearest(x, y, z);
        var b = previous.nearest(Math.PI - x, y + Math.PI, z + Math.PI);
        return a.distanceSquared(previous) <= b.distanceSquared(previous) ? a : b;
    }

    private HeadCameraTransform nearest(double x, double y, double z) {
        // 与 Camera#setRotation 的 YXZ(π − yaw, −pitch, −roll) 互逆。
        return new HeadCameraTransform(near(180 - Math.toDegrees(y), yaw), near(-Math.toDegrees(x), pitch), near(-Math.toDegrees(z), roll));
    }

    private static float near(double value, float reference) {
        return reference + (float) Math.IEEEremainder(value - reference, 360);
    }

    private float distanceSquared(HeadCameraTransform other) {
        float dy = yaw - other.yaw, dp = pitch - other.pitch, dr = roll - other.roll;
        return dy * dy + dp * dp + dr * dr;
    }
}
