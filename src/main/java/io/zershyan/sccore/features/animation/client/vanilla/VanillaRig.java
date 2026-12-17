package io.zershyan.sccore.features.animation.client.vanilla;

import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.pose.JointPose;
import org.joml.Quaternionf;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

final class VanillaRig {
    static final float HIP = 12, MIDDLE = 6, END = 10;

    enum Limb {
        BODY(WAIST, CHEST, CHEST),
        ARM_L(LEFT_ARM, LEFT_FOREARM, LEFT_HAND), ARM_R(RIGHT_ARM, RIGHT_FOREARM, RIGHT_HAND),
        LEG_L(LEFT_LEG, LEFT_SHIN, LEFT_FOOT), LEG_R(RIGHT_LEG, RIGHT_SHIN, RIGHT_FOOT);

        final Joint base, middle, end;

        Limb(Joint base, Joint middle, Joint end) {
            this.base = base;
            this.middle = middle;
            this.end = end;
        }
    }

    static void upperBody(PoseStack stack, JointPose pose, boolean chest) {
        rotate(stack, pose, WAIST, 0, HIP, 1);
        if (chest) rotate(stack, pose, CHEST, 0, MIDDLE, 1);
    }

    static void rotate(PoseStack stack, JointPose pose, Joint joint, float x, float y, float weight) {
        if (!pose.has(joint)) return;
        float pitch = pose.resolve(joint, PITCH, 0);
        float scale = weight / 16;
        stack.translate(pose.resolve(joint, X, 0) * scale, pose.resolve(joint, Y, 0) * scale, pose.resolve(joint, Z, 0) * scale);
        var rotation = new Quaternionf().rotationZYX(pose.resolve(joint, ROLL, 0), pose.resolve(joint, YAW, 0), pitch);
        if (weight != 1) rotation = new Quaternionf().slerp(rotation, weight);
        stack.rotateAround(rotation, x / 16, y / 16, 0);
    }

    // 两段共用同一圈半角顶点，避免外弧开裂，也不在肘膝内部绘制封口。
    static PoseStack.Pose[] segments(PoseStack stack, JointPose pose, Limb limb, float x, float top) {
        var base = stack.last().copy();
        var hinge = half(stack, pose, limb.middle, x, top + MIDDLE);
        rotate(stack, pose, limb.middle, x, top + MIDDLE, 1);
        var middle = stack.last().copy();
        if (limb == Limb.BODY) return new PoseStack.Pose[]{middle, hinge, base};
        var distal = half(stack, pose, limb.end, x, top + END);
        rotate(stack, pose, limb.end, x, top + END, 1);
        return new PoseStack.Pose[]{base, hinge, middle, distal, stack.last()};
    }

    private static PoseStack.Pose half(PoseStack stack, JointPose pose, Joint joint, float x, float y) {
        stack.pushPose();
        rotate(stack, pose, joint, x, y, 0.5f);
        var result = stack.last();
        stack.popPose();
        return result;
    }
}
