package io.zershyan.sccore.api.animation.clip;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 关节位移用像素（左、下、后），移动和镜头用方块（左、上、前）。时间用 tick，旋转用度。 */
public record AnimationClip(int duration, int loopFrom, Map<Joint, Map<Channel, List<Key>>> joints,
                            Map<MovementChannel, List<Key>> movement, Map<CameraChannel, List<Key>> camera) {
    public static final int MAX_TICKS = 72_000;
    public static final int MAX_KEYS = 8192;

    public enum Joint {
        ROOT, WAIST, CHEST, HEAD,
        LEFT_ARM, LEFT_FOREARM, LEFT_HAND, RIGHT_ARM, RIGHT_FOREARM, RIGHT_HAND,
        LEFT_LEG, LEFT_SHIN, LEFT_FOOT, RIGHT_LEG, RIGHT_SHIN, RIGHT_FOOT
    }

    /** MIN / MAX 仅供 HEAD 使用，表示相对同轴旋转关键帧的额外转角范围，省略的一侧为零。 */
    public enum Channel { X, Y, Z, PITCH, YAW, ROLL, PITCH_MIN, PITCH_MAX, YAW_MIN, YAW_MAX }
    public enum MovementChannel { X, Y, Z, YAW }
    public enum CameraChannel { X, Y, Z, PITCH, YAW, ROLL, FOV }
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

    public AnimationClip(int duration, int loopFrom, Map<Joint, Map<Channel, List<Key>>> joints) {
        this(duration, loopFrom, joints, Map.of(), Map.of());
    }

    public AnimationClip {
        if (duration < 1 || duration > MAX_TICKS || loopFrom < -1 || loopFrom >= duration
                || joints.isEmpty() && movement.isEmpty() && camera.isEmpty()) {
            throw new IllegalArgumentException("无效的动画时长、循环起点或空动画");
        }
        var validator = new TrackValidator(duration);
        var copy = new EnumMap<Joint, Map<Channel, List<Key>>>(Joint.class);
        for (var joint : joints.entrySet()) {
            if (joint.getValue().isEmpty()) throw new IllegalArgumentException("关节没有轨道");
            var tracks = validator.copy(joint.getValue());
            validateLimit(joint.getKey(), tracks, Channel.PITCH, Channel.PITCH_MIN, -90);
            validateLimit(joint.getKey(), tracks, Channel.PITCH, Channel.PITCH_MAX, 90);
            validateLimit(joint.getKey(), tracks, Channel.YAW, Channel.YAW_MIN, -180);
            validateLimit(joint.getKey(), tracks, Channel.YAW, Channel.YAW_MAX, 180);
            copy.put(joint.getKey(), tracks);
        }
        joints = Map.copyOf(copy);
        movement = validator.copy(movement);
        camera = validator.copy(camera);
        movement.forEach((channel, keys) -> {
            if (channel != MovementChannel.YAW && (keys.getFirst().tick != 0 || keys.getFirst().value != 0)) {
                throw new IllegalArgumentException("位移通道必须从 [0, 0] 开始：" + channel);
            }
        });
        camera.forEach((channel, keys) -> {
            for (Key key : keys) {
                boolean invalid = switch (channel) {
                    case X, Y, Z -> Math.abs(key.value) > 32;
                    case PITCH -> Math.abs(key.value) > 90;
                    case FOV -> key.value < 1 || key.value > 170;
                    default -> false;
                };
                if (invalid) throw new IllegalArgumentException("镜头通道数值越界：" + channel);
            }
        });
    }

    private static void validateLimit(Joint joint, Map<Channel, List<Key>> tracks, Channel axis, Channel limit, int end) {
        var keys = tracks.get(limit);
        if (keys == null) return;
        if (joint != Joint.HEAD || !tracks.containsKey(axis)) {
            throw new IllegalArgumentException(limit + " 需要同一动画的 HEAD." + axis + " 轨道");
        }
        for (var key : keys) {
            if (key.value < Math.min(0, end) || key.value > Math.max(0, end)) {
                throw new IllegalArgumentException("头部转角范围越界：" + limit);
            }
        }
    }

    private static final class TrackValidator {
        private final int duration;
        private int remaining = MAX_KEYS;

        TrackValidator(int duration) {
            this.duration = duration;
        }

        <C extends Enum<C>> Map<C, List<Key>> copy(Map<C, List<Key>> source) {
            if (source.isEmpty()) return Map.of();
            var result = new EnumMap<>(source);
            result.replaceAll((channel, keys) -> {
                if (keys.isEmpty() || keys.size() > remaining) throw new IllegalArgumentException("关键帧数量越界");
                remaining -= keys.size();
                var snapshot = List.copyOf(keys);
                float previous = -1;
                for (var key : snapshot) {
                    if (key.tick <= previous || key.tick > duration) throw new IllegalArgumentException("关键帧必须按时间递增且不超过时长");
                    previous = key.tick;
                }
                return snapshot;
            });
            return Map.copyOf(result);
        }
    }

    public static Builder builder(int duration) {
        return new Builder(duration);
    }

    public static final class Builder {
        private final int duration;
        private int loopFrom = -1;
        private final Map<Joint, Map<Channel, List<Key>>> joints = new EnumMap<>(Joint.class);
        private final Map<MovementChannel, List<Key>> movement = new EnumMap<>(MovementChannel.class);
        private final Map<CameraChannel, List<Key>> camera = new EnumMap<>(CameraChannel.class);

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
            return add(joints.computeIfAbsent(joint, ignored -> new EnumMap<>(Channel.class)), channel, tick, value, easing);
        }

        public Builder movement(MovementChannel channel, float tick, float value) {
            return movement(channel, tick, value, Easing.LINEAR);
        }

        public Builder movement(MovementChannel channel, float tick, float value, Easing easing) {
            return add(movement, channel, tick, value, easing);
        }

        public Builder camera(CameraChannel channel, float tick, float value) {
            return camera(channel, tick, value, Easing.LINEAR);
        }

        public Builder camera(CameraChannel channel, float tick, float value, Easing easing) {
            return add(camera, channel, tick, value, easing);
        }

        private <C> Builder add(Map<C, List<Key>> tracks, C channel, float tick, float value, Easing easing) {
            tracks.computeIfAbsent(channel, ignored -> new ArrayList<>()).add(new Key(tick, value, easing));
            return this;
        }

        public AnimationClip build() {
            return new AnimationClip(duration, loopFrom, joints, movement, camera);
        }
    }
}
