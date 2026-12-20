package io.zershyan.sccore.features.animation;

import io.zershyan.sccore.registry.attachment.AnimationLayers;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Channel;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Key;
import io.zershyan.sccore.api.animation.pose.JointPose;
import io.zershyan.sccore.api.animation.Playback;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

import java.util.List;
import java.util.Map;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.HEAD;

/** 稀疏通道保留原模型权重，直到后端拿到本帧基础姿态再合成。 */
public final class AnimationPose implements JointPose {
    private static final int STRIDE = ROLL.ordinal() + 1;
    private static final int HEAD_STRIDE = Channel.values().length;
    private static final int SIZE = (Joint.values().length - 1) * STRIDE + HEAD_STRIDE;
    private static final int HEAD_INDEX = HEAD.ordinal() * STRIDE;
    private final float[] values = new float[SIZE];
    private final float[] weights = new float[SIZE];
    private int mask;
    private float lookPitch = Float.NaN, lookYaw = Float.NaN;

    public boolean isEmpty() {
        return mask == 0;
    }

    @Override
    public boolean has(Joint joint) {
        return (mask & (1 << joint.ordinal())) != 0;
    }

    // 只有头部需要额外四条限位轨，避免每帧给所有关节扩容。
    private static int offset(int joint) {
        return joint * STRIDE + (joint > HEAD.ordinal() ? HEAD_STRIDE - STRIDE : 0);
    }

    public boolean overrides(Joint joint, Channel channel) {
        return (joint == HEAD || channel.ordinal() < STRIDE) && weights[offset(joint.ordinal()) + channel.ordinal()] >= 1;
    }

    // 两套模型的头骨初姿不同，限位使用同一帧的玩家俯仰和相对身体的偏航。
    public void look(Player player, float partial) {
        if (!has(HEAD)) return;
        lookPitch = player.getViewXRot(partial);
        float body = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
        lookYaw = player.getViewYRot(partial) - body;
    }

    @Override
    public float resolve(Joint joint, Channel channel, float base) {
        if (joint != HEAD && channel.ordinal() >= STRIDE) return base;
        int index = offset(joint.ordinal()) + channel.ordinal();
        float value = values[index] + base * (1 - weights[index]);
        if (joint != HEAD) return value;
        if (channel == PITCH) return value + limited(lookPitch, base, weights[index], PITCH_MIN, PITCH_MAX);
        if (channel == YAW) return value + limited(lookYaw, base, weights[index], YAW_MIN, YAW_MAX);
        return value;
    }

    public static float relativeYaw(float degrees, float min, float max) {
        float wrapped = Mth.wrapDegrees(degrees);
        // 半圈的两个符号指向同一方向，按限位较宽的一侧解释，容纳浮点转向误差。
        if (Math.abs(wrapped) < 180 - 1e-4f) return wrapped;
        if (-min == max) return Math.copySign(180f, degrees);
        return max > -min ? 180 : -180;
    }

    private float limited(float degrees, float base, float weight, Channel min, Channel max) {
        float lower = values[HEAD_INDEX + min.ordinal()];
        float upper = values[HEAD_INDEX + max.ordinal()];
        if (lower == upper) return lower;
        float input = Float.isNaN(degrees) ? base * Mth.RAD_TO_DEG : degrees;
        if (min == YAW_MIN) input = relativeYaw(input, lower * Mth.RAD_TO_DEG, upper * Mth.RAD_TO_DEG);
        return Math.clamp(input * Mth.DEG_TO_RAD * weight, lower, upper);
    }

    // 分开平滑动画值和覆盖权重，玩家每帧输入的基础姿态不参与插值。
    public void approach(AnimationPose target, float amount) {
        if (amount <= 0 || !Float.isFinite(amount)) return;
        lookPitch = target.lookPitch;
        lookYaw = target.lookYaw;
        int pending = mask | target.mask;
        while (pending != 0) {
            int joint = Integer.numberOfTrailingZeros(pending);
            int bit = 1 << joint;
            pending &= ~bit;
            boolean active = (target.mask & bit) != 0;
            int start = offset(joint);
            int count = joint == HEAD.ordinal() ? HEAD_STRIDE : STRIDE;
            for (int channel = 0; channel < count; channel++) {
                int index = start + channel;
                float delta = target.values[index] - values[index];
                if (channel >= PITCH.ordinal() && channel <= ROLL.ordinal()) delta = (float) Math.IEEEremainder(delta, Math.TAU);
                float weight = target.weights[index];
                if (amount >= 1 || Math.abs(delta) < 1e-5f && Math.abs(weight - weights[index]) < 1e-5f) {
                    values[index] = target.values[index];
                    weights[index] = weight;
                } else {
                    weights[index] = Mth.lerp(amount, weights[index], weight);
                    // 已接管的轴只平滑入场权重，边界随本帧关键帧生效。
                    if (channel >= STRIDE && weight == 1) values[index] = target.values[index] * weights[index];
                    else values[index] += amount * delta;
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
            int start = offset(ordinal);
            var tracks = joint.getValue();
            for (var track : tracks.entrySet()) {
                Channel channel = track.getKey();
                if (channel.ordinal() >= STRIDE) continue;
                float value = AnimationTimeline.sample(track.getValue(), tick);
                if (channel.ordinal() >= PITCH.ordinal()) value *= Mth.DEG_TO_RAD;
                mix(start + channel.ordinal(), value, weight);
            }
            if (joint.getKey() == HEAD) {
                if (tracks.containsKey(PITCH)) mixLimits(tracks, PITCH_MIN, PITCH_MAX, tick, weight);
                if (tracks.containsKey(YAW)) mixLimits(tracks, YAW_MIN, YAW_MAX, tick, weight);
            }
        }
    }

    // 上层覆盖某个轴时，没写的边界按零混合，不继承下层的转动范围。
    private void mixLimits(Map<Channel, List<Key>> tracks, Channel min, Channel max, double tick, float weight) {
        mix(HEAD_INDEX + min.ordinal(), AnimationTimeline.sample(tracks.get(min), tick, 0) * Mth.DEG_TO_RAD, weight);
        mix(HEAD_INDEX + max.ordinal(), AnimationTimeline.sample(tracks.get(max), tick, 0) * Mth.DEG_TO_RAD, weight);
    }

    private void mix(int index, float value, float weight) {
        values[index] = Mth.lerp(weight, values[index], value);
        weights[index] = Mth.lerp(weight, weights[index], 1);
    }
}
