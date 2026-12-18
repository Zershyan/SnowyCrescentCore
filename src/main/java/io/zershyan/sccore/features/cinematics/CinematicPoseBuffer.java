package io.zershyan.sccore.features.cinematics;

import io.zershyan.sccore.features.cinematics.CinematicSampler.Pose;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets.ActorPose;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/** 为连续位姿预留一刻余量，按服务端步长播放，不把收包间隔当作运动速度。 */
public final class CinematicPoseBuffer {
    private Pose from;
    private ActorPose target;
    private @Nullable ActorPose queued;
    private int step;

    public CinematicPoseBuffer(Pose from, ActorPose target) {
        this.from = from;
        this.target = target;
        step = target.interpolationTicks() > 1 ? -1 : 0;
    }

    public void receive(Pose current, ActorPose update) {
        int remaining = target.interpolationTicks() - step;
        if (update.interpolationTicks() > 0 && queued == null && remaining <= 2) {
            queued = update;
            return;
        }
        // 定位或积压时丢弃旧段，禁止回放已经过时的位置。
        from = current;
        target = update;
        queued = null;
        step = 0;
    }

    public Pose advance() {
        if (step >= target.interpolationTicks() && queued != null) {
            from = target.pose();
            target = queued;
            queued = null;
            step = 0;
        }
        int duration = target.interpolationTicks();
        if (step >= duration) return target.pose();
        double t = (double) ++step / duration;
        var to = target.pose();
        return new Pose(from.position().lerp(to.position(), t), Mth.rotLerp((float) t, from.yaw(), to.yaw()),
                (float) Mth.lerp(t, from.pitch(), to.pitch()));
    }

    public boolean onGround() { return target.onGround(); }
}
