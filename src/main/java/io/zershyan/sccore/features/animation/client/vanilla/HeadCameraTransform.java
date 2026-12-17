package io.zershyan.sccore.features.animation.client.vanilla;

import org.joml.Matrix3f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

record HeadCameraTransform(float yaw, float pitch, float roll) {
    static Vector3f eye(Matrix4fc head, float pitch) {
        // 抵消绕颈部的俯仰位移；低头时最多前探一个模型像素，避开领口和肩甲。
        float down = Math.max(0, (float) Math.sin(pitch));
        var offset = new Vector3f(0, -3.625f / 16, -(4 + down * down) / 16).rotateX(-pitch);
        return head.transformPosition(offset);
    }

    static Quaternionf rotation(Matrix4fc reference, Matrix4fc animated, Quaternionfc camera) {
        // 同帧两次头部变换的差值只包含动画，不重复施加鼠标输入或其他相机事件。
        var inverse = new Quaternionf().setFromUnnormalized(reference).conjugate();
        return new Quaternionf().setFromUnnormalized(animated).mul(inverse).mul(camera).normalize();
    }

    static HeadCameraTransform from(Quaternionfc view, HeadCameraTransform previous) {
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
