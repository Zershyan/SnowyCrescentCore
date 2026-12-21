package io.zershyan.sccore.features.animation;

import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Key;
import io.zershyan.sccore.api.animation.clip.AnimationClip.MovementChannel;
import io.zershyan.sccore.api.animation.Playback;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public record AnimationTimeline(AnimationClip clip, Playback playback) {
    public double tick(long now, float partial) {
        return tick(clip, playback.position(now, partial));
    }

    static double tick(AnimationClip clip, double position) {
        int loop = clip.loopFrom();
        if (loop < 0 || position < clip.duration()) return Math.min(position, clip.duration());
        return loop + (position - loop) % (clip.duration() - loop);
    }

    /** 关节和镜头在循环处回到起点，真实位移则保留每圈的净变化。 */
    private double accumulated(MovementChannel channel, double position) {
        var keys = clip.movement().get(channel);
        if (keys == null) return 0;
        double value = sample(keys, tick(clip, position));
        int loop = clip.loopFrom();
        if (loop < 0 || position < clip.duration()) return value;
        double cycles = Math.floor((position - loop) / (clip.duration() - loop));
        return value + cycles * ((double) keys.getLast().value() - sample(keys, loop));
    }

    private Vec3 offset(double position) {
        return new Vec3(accumulated(MovementChannel.X, position), accumulated(MovementChannel.Y, position),
                accumulated(MovementChannel.Z, position));
    }

    public Vec3 displacement(long from, long to, float startYaw) {
        return offset(movementTime(to)).subtract(offset(movementTime(from))).yRot(-startYaw * Mth.DEG_TO_RAD);
    }

    public float yaw(long now, float startYaw) {
        return (float) Mth.wrapDegrees(startYaw + accumulated(MovementChannel.YAW, movementTime(now)));
    }

    private double movementTime(long now) {
        return playback.expired(now) ? (double) playback.lifetime() * playback.speed() : playback.position(now, 0);
    }

    public static float sample(@Nullable List<Key> keys, double tick, float fallback) {
        return keys == null ? fallback : sample(keys, tick);
    }

    private static int nextKey(List<Key> keys, double tick) {
        int low = 0, high = keys.size();
        while (low + 1 < high) {
            int mid = (low + high) >>> 1;
            if (keys.get(mid).tick() <= tick) low = mid;
            else high = mid;
        }
        return high;
    }

    public boolean crossedCut(Iterable<List<Key>> tracks, double from, double to) {
        if (from == to) return false;
        int loop = clip.loopFrom();
        if (to < from && loop < 0) return true;
        for (var keys : tracks) {
            if (keys.size() < 2) continue;
            if (to < from && (keys.getLast().value() != sample(keys, loop) || crossedStep(keys, from, clip.duration()))) return true;
            if (crossedStep(keys, to < from ? loop : from, to)) return true;
        }
        return false;
    }

    private static boolean crossedStep(List<Key> keys, double from, double to) {
        if (keys.getLast().tick() <= from) return false;
        for (int i = nextKey(keys, from); i < keys.size() && keys.get(i).tick() <= to; i++) {
            var key = keys.get(i);
            if (key.easing() == AnimationClip.Easing.STEP && key.value() != keys.get(i - 1).value()) return true;
        }
        return false;
    }

    static float sample(List<Key> keys, double tick) {
        if (tick <= keys.getFirst().tick()) return keys.getFirst().value();
        if (tick >= keys.getLast().tick()) return keys.getLast().value();
        int high = nextKey(keys, tick);
        Key a = keys.get(high - 1), b = keys.get(high);
        float t = (float) ((tick - a.tick()) / (b.tick() - a.tick()));
        float progress = switch (b.easing()) {
            case LINEAR -> t;
            case STEP -> 0;
            case QUAD_IN_OUT -> t < 0.5f ? 2 * t * t : 1 - 2 * (1 - t) * (1 - t);
        };
        return Mth.lerp(progress, a.value(), b.value());
    }
}
