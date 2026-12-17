package io.zershyan.sccore.api.animation.client;

import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.Optional;

/** 可复用的挂点定义；每次绘制用当前玩家的快照解析。 */
@FunctionalInterface
public interface AttachmentPoint {
    Optional<BoneTransform> resolve(PlayerPose pose);

    static AttachmentPoint bone(String name) {
        return pose -> pose.bone(name);
    }

    static AttachmentPoint joint(Joint joint) {
        return pose -> pose.joint(joint);
    }

    default AttachmentPoint orElse(AttachmentPoint fallback) {
        return pose -> resolve(pose).or(() -> fallback.resolve(pose));
    }

    default AttachmentPoint offsetPixels(float left, float down, float back) {
        return transform(new Matrix4f().translation(left / 16, down / 16, back / 16));
    }

    /** 右乘挂点局部矩阵，位移用方块。 */
    default AttachmentPoint transform(Matrix4fc local) {
        var copy = new Matrix4f(local);
        return pose -> resolve(pose).flatMap(bone -> bone.transform(copy));
    }
}
