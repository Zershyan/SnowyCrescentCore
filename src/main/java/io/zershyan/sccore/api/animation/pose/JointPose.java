package io.zershyan.sccore.api.animation.pose;

import io.zershyan.sccore.api.animation.clip.AnimationClip.Channel;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;

/** 采样后的局部姿态。位移以像素表示，旋转已经转为弧度，未覆盖的通道沿用 base。 */
public interface JointPose {
    boolean has(Joint joint);

    float resolve(Joint joint, Channel channel, float base);
}
