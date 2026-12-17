package io.zershyan.sccore.api.animation.client;

import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;

import java.util.Optional;
import java.util.Set;

/** 当前世界画面中实际绘制的玩家姿态。快照不持有实体、模型或原生缓冲区。 */
public interface PlayerPose {
    enum Backend { VANILLA, YSM }

    Backend backend();

    Set<String> boneNames();

    /** 精确匹配，区分大小写；重名或缺失时为空。 */
    Optional<BoneTransform> bone(String name);

    Optional<BoneTransform> joint(Joint joint);
}
