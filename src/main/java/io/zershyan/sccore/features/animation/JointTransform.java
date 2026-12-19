package io.zershyan.sccore.features.animation;

import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.pose.JointPose;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;

public final class JointTransform {
    public static final float HIP = 12, MIDDLE = 6, END = 10, EYE = 3.625f;

    public static Quaternionf rotation(JointPose pose, Joint joint, float weight) {
        var rotation = new Quaternionf().rotationZYX(pose.resolve(joint, ROLL, 0), pose.resolve(joint, YAW, 0), pose.resolve(joint, PITCH, 0));
        return weight == 1 ? rotation : new Quaternionf().slerp(rotation, weight);
    }

    public static void apply(Matrix4f matrix, JointPose pose, Joint joint, float x, float y, float weight) {
        if (!pose.has(joint)) return;
        float unit = weight / 16;
        matrix.translate(pose.resolve(joint, X, 0) * unit, pose.resolve(joint, Y, 0) * unit, pose.resolve(joint, Z, 0) * unit);
        matrix.rotateAround(rotation(pose, joint, weight), x / 16, y / 16, 0);
    }
}
