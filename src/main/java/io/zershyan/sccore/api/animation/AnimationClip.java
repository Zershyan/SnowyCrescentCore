package io.zershyan.sccore.api.animation;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 关键帧使用 tick、像素和角度。关节在父节点局部空间内运动，X 向左、Y 向下、Z 向后。 */
public record AnimationClip(int duration, int loopFrom, Map<Joint, Map<Channel, List<Key>>> joints) {
    public static final int MAX_TICKS = 72_000;
    public static final int MAX_KEYS = 8192;

    public enum Joint {
        ROOT, WAIST, CHEST, HEAD,
        LEFT_ARM, LEFT_FOREARM, LEFT_HAND, RIGHT_ARM, RIGHT_FOREARM, RIGHT_HAND,
        LEFT_LEG, LEFT_SHIN, LEFT_FOOT, RIGHT_LEG, RIGHT_SHIN, RIGHT_FOOT
    }

    public enum Channel { X, Y, Z, PITCH, YAW, ROLL }

    public enum Easing { LINEAR, STEP, QUAD_IN_OUT }

    /** easing 描述从上一个关键帧进入这一帧的方式。 */
    public record Key(float tick, float value, Easing easing) {
        public Key {
            Objects.requireNonNull(easing);
            if (!Float.isFinite(tick) || tick < 0 || !Float.isFinite(value) || Math.abs(value) > 36_000) {
                throw new IllegalArgumentException("关键帧时间或数值越界");
            }
        }
    }

    public AnimationClip {
        if (duration < 1 || duration > MAX_TICKS || loopFrom < -1 || loopFrom >= duration || joints.isEmpty()) {
            throw new IllegalArgumentException("无效的动画时长、循环起点或空动画");
        }
        int count = 0;
        var copy = new EnumMap<Joint, Map<Channel, List<Key>>>(Joint.class);
        for (var joint : joints.entrySet()) {
            var tracks = new EnumMap<Channel, List<Key>>(Channel.class);
            if (joint.getValue().isEmpty()) throw new IllegalArgumentException("关节没有轨道");
            for (var track : joint.getValue().entrySet()) {
                var keys = track.getValue();
                if (keys.isEmpty() || keys.size() > MAX_KEYS - count) throw new IllegalArgumentException("关键帧数量越界");
                count += keys.size();
                float previous = -1;
                for (var key : keys) {
                    if (key.tick <= previous || key.tick > duration) throw new IllegalArgumentException("关键帧必须按时间递增且不超过时长");
                    previous = key.tick;
                }
                tracks.put(track.getKey(), List.copyOf(keys));
            }
            copy.put(joint.getKey(), Map.copyOf(tracks));
        }
        joints = Map.copyOf(copy);
    }

    public static Builder builder(int duration) {
        return new Builder(duration);
    }

    public static final class Builder {
        private final int duration;
        private int loopFrom = -1;
        private final Map<Joint, Map<Channel, List<Key>>> joints = new EnumMap<>(Joint.class);

        private Builder(int duration) {
            this.duration = duration;
        }

        public Builder loopFrom(int tick) {
            loopFrom = tick;
            return this;
        }

        public Builder key(Joint joint, Channel channel, float tick, float value) {
            return key(joint, channel, tick, value, Easing.LINEAR);
        }

        public Builder key(Joint joint, Channel channel, float tick, float value, Easing easing) {
            joints.computeIfAbsent(joint, ignored -> new EnumMap<>(Channel.class))
                    .computeIfAbsent(channel, ignored -> new ArrayList<>()).add(new Key(tick, value, easing));
            return this;
        }

        public AnimationClip build() {
            return new AnimationClip(duration, loopFrom, joints);
        }
    }
}
