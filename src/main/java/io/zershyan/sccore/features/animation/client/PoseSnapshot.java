package io.zershyan.sccore.features.animation.client;

import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.client.BoneTransform;
import io.zershyan.sccore.api.animation.client.PlayerPose;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

record PoseSnapshot(Backend backend, Map<String, BoneTransform> bones, Map<Joint, BoneTransform> joints) implements PlayerPose {
    @Override public Set<String> boneNames() { return bones.keySet(); }
    @Override public Optional<BoneTransform> bone(String name) { return Optional.ofNullable(bones.get(name)); }
    @Override public Optional<BoneTransform> joint(Joint joint) { return Optional.ofNullable(joints.get(joint)); }

    static final class Builder {
        private final Vec3 origin;
        private final Map<String, BoneTransform> bones = new HashMap<>();
        private final Map<Joint, BoneTransform> joints = new EnumMap<>(Joint.class);

        Builder(Vec3 origin) {
            this.origin = origin;
        }

        void add(@Nullable String name, @Nullable Joint joint, Matrix4fc matrix) {
            var transform = BoneTransform.of(origin, matrix).orElse(null);
            // 保留歧义标记直到整棵树结束，第三次出现也不能重新变得可用。
            if (name != null && !name.isBlank()) bones.put(name, bones.containsKey(name) ? null : transform);
            if (joint != null) joints.put(joint, joints.containsKey(joint) ? null : transform);
        }

        @Nullable PlayerPose build(Backend backend) {
            bones.values().removeIf(java.util.Objects::isNull);
            joints.values().removeIf(java.util.Objects::isNull);
            if (bones.isEmpty() && joints.isEmpty()) return null;
            return new PoseSnapshot(backend, Map.copyOf(bones), Map.copyOf(joints));
        }
    }
}
