package io.zershyan.sccore.api.animation;

import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

/** lifetime 为播放占用的游戏 tick 数，-1 表示持续到主动停止，速率仅影响采样时间。 */
public record Playback(ResourceLocation animation, long start, int priority, int lifetime, float speed, float weight) {
    public Playback {
        Objects.requireNonNull(animation);
        if (start < 0 || lifetime == 0 || lifetime < -1 || !Float.isFinite(speed) || speed < 0 || speed > 64
                || !Float.isFinite(weight) || weight < 0 || weight > 1) {
            throw new IllegalArgumentException("播放时间、速率或权重无效");
        }
    }

    public boolean expired(long now) {
        return lifetime != -1 && now - start >= lifetime;
    }

    public double position(long now, float partial) {
        return Math.max(0, (double) (now - start) + partial) * speed;
    }
}
