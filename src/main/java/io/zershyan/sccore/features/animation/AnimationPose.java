package io.zershyan.sccore.features.animation;

import io.zershyan.sccore.registry.attachment.AnimationLayers;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Channel;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.pose.JointPose;
import io.zershyan.sccore.api.animation.Playback;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.Map;

/** 稀疏通道保留原模型权重，直到后端拿到本帧基础姿态再合成。 */
public final class AnimationPose implements JointPose {
    private static final int STRIDE = Channel.values().length;
    private static final int SIZE = Joint.values().length * STRIDE;
    private final float[] values = new float[SIZE];
    private final float[] weights = new float[SIZE];
    private int mask;

    public boolean isEmpty() {
        return mask == 0;
    }

    @Override
    public boolean has(Joint joint) {
        return (mask & (1 << joint.ordinal())) != 0;
    }

    public boolean overrides(Joint joint, Channel channel) {
        return weights[joint.ordinal() * STRIDE + channel.ordinal()] >= 1;
    }

    @Override
    public float resolve(Joint joint, Channel channel, float base) {
        int index = joint.ordinal() * STRIDE + channel.ordinal();
        return values[index] + base * (1 - weights[index]);
    }

    // 分开平滑动画值和覆盖权重，玩家每帧输入的基础姿态不参与插值。
    public void approach(AnimationPose target, float amount) {
        if (amount <= 0 || !Float.isFinite(amount)) return;
        int pending = mask | target.mask;
        while (pending != 0) {
            int joint = Integer.numberOfTrailingZeros(pending);
            int bit = 1 << joint;
            pending &= ~bit;
            boolean active = (target.mask & bit) != 0;
            for (int channel = 0; channel < STRIDE; channel++) {
                int index = joint * STRIDE + channel;
                float delta = target.values[index] - values[index];
                if (channel >= Channel.PITCH.ordinal()) delta = (float) Math.IEEEremainder(delta, Math.TAU);
                float weight = target.weights[index];
                if (amount >= 1 || Math.abs(delta) < 1e-5f && Math.abs(weight - weights[index]) < 1e-5f) {
                    values[index] = target.values[index];
                    weights[index] = weight;
                } else {
                    values[index] += amount * delta;
                    weights[index] = Mth.lerp(amount, weights[index], weight);
                    active = true;
                }
            }
            if (active) mask |= bit;
            else mask &= ~bit;
        }
    }

    public void sampleLayers(Map<ResourceLocation, AnimationClip> clips, AnimationLayers synced, AnimationLayers local,
                             long now, float partial) {
        for (var entry : AnimationLayers.ordered(synced, local, now)) {
            Playback playback = entry.getValue();
            AnimationClip clip = clips.get(playback.animation());
            if (clip != null) blend(clip, playback.position(now, partial), playback.weight());
        }
    }

    public void blend(AnimationClip clip, double position, float weight) {
        if (!Double.isFinite(position) || position < 0 || !(weight > 0 && weight <= 1)) return;
        double tick = AnimationTimeline.tick(clip, position);
        for (var joint : clip.joints().entrySet()) {
            int ordinal = joint.getKey().ordinal();
            mask |= 1 << ordinal;
            for (var track : joint.getValue().entrySet()) {
                Channel channel = track.getKey();
                int index = ordinal * STRIDE + channel.ordinal();
                float value = AnimationTimeline.sample(track.getValue(), tick);
                if (channel.ordinal() >= Channel.PITCH.ordinal()) value *= Mth.DEG_TO_RAD;
                values[index] = Mth.lerp(weight, values[index], value);
                weights[index] = Mth.lerp(weight, weights[index], 1);
            }
        }
    }
}
