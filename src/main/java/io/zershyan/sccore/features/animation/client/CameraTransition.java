package io.zershyan.sccore.features.animation.client;

import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.features.animation.AnimationTimeline;
import io.zershyan.sccore.features.animation.client.vanilla.FirstPersonRenderer;
import io.zershyan.sccore.features.animation.client.vanilla.HeadCameraTransform;
import io.zershyan.sccore.handler.client.CinematicClientHandler;
import io.zershyan.sccore.registry.SCCAttachments;
import io.zershyan.sccore.registry.attachment.AnimationLayers;
import io.zershyan.sccore.registry.config.ClientConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.UnaryOperator;

/** 只在镜头交接时混合。位置相对玩家眼位，避免把行走和传送也变成运镜。 */
public final class CameraTransition {
    private static final CameraTransition MAIN = new CameraTransition();
    private static final float DURATION = 6;
    private static final double HEAD_CLEARANCE = 0.55;
    private static @Nullable LocalPlayer owner;
    private static @Nullable Source source;

    private record Source(CameraType type, boolean enabled, boolean orbit, @Nullable AnimationCamera shot, List<HeadLayer> poses) {
        boolean changedFrom(Source previous) {
            if (shot != null) return previous.shot == null || shot.cutAfter(previous.shot);
            if (previous.shot != null || enabled != previous.enabled) return true;
            if (!enabled) return false;
            if (type != previous.type || orbit != previous.orbit || poses.size() != previous.poses.size()) return true;
            for (int i = 0; i < poses.size(); i++) {
                if (poses.get(i).cutAfter(previous.poses.get(i))) return true;
            }
            return false;
        }
    }

    record HeadLayer(AnimationTimeline timeline, double tick) {
        private static final List<Joint> CHAIN = List.of(Joint.ROOT, Joint.WAIST, Joint.CHEST, Joint.HEAD);

        boolean cutAfter(HeadLayer previous) {
            if (!timeline.equals(previous.timeline)) return true;
            for (var joint : CHAIN) {
                var tracks = timeline.clip().joints().get(joint);
                if (tracks != null && timeline.crossedCut(tracks.values(), previous.tick, tick)) return true;
            }
            return false;
        }

        static List<HeadLayer> active(LocalPlayer player, float partial) {
            var synced = player.getExistingData(SCCAttachments.SYNCED).orElse(AnimationLayers.EMPTY);
            var local = player.getExistingData(SCCAttachments.LOCAL).orElse(AnimationLayers.EMPTY);
            if (synced.entries().isEmpty() && local.entries().isEmpty()) return List.of();
            var poses = new ArrayList<HeadLayer>();
            long now = player.level().getGameTime();
            for (var entry : AnimationLayers.ordered(synced, local, now)) {
                var playback = entry.getValue();
                var clip = AnimationClient.clip(playback.animation());
                if (clip == null || playback.weight() == 0 || Collections.disjoint(clip.joints().keySet(), CHAIN)) continue;
                var timeline = new AnimationTimeline(clip, playback);
                poses.add(new HeadLayer(timeline, timeline.tick(now, partial)));
            }
            return poses;
        }
    }

    public record Frame(Vec3 offset, HeadCameraTransform angles, double radius, boolean detached) {
        private Vec3 pivot() {
            return radius == 0 ? offset : offset.subtract(angles.behind(radius));
        }
    }

    private @Nullable Frame last;
    private Vec3 startOffset = Vec3.ZERO;
    private float elapsed = DURATION;
    private float progress = 1;
    private float yawOffset, pitchOffset;
    private boolean orbit;
    private double lastFov = Double.NaN, startFov = Double.NaN;

    static boolean needsPick(LocalPlayer player) {
        var frame = MAIN.last;
        if (owner != player || source == null || frame == null) return false;
        // 拾取早于相机更新。离开时保留眼位射线，回程也要覆盖刚贴近头部的那一帧。
        if (!frame.detached) return source.enabled || MAIN.progress < 1;
        return MAIN.progress < 1 && source.type.isFirstPerson() && source.shot == null;
    }

    static @Nullable HeadCameraTransform orbitAngles(LocalPlayer player, CameraType type) {
        var frame = MAIN.last;
        if (player != owner || source == null || source.type != type || frame == null || !frame.detached || frame.radius <= 0) return null;
        return frame.angles;
    }

    public static void reset() {
        owner = null;
        source = null;
        MAIN.clear();
    }

    void clear() {
        last = null;
        elapsed = DURATION;
        progress = 1;
        startFov = lastFov = Double.NaN;
    }

    public static @Nullable Frame view(Camera camera, Vec3 eyes, @Nullable AnimationCamera shot, boolean head,
                                       UnaryOperator<Vec3> clip) {
        var mc = Minecraft.getInstance();
        if (camera != mc.gameRenderer.getMainCamera()) return null;
        var player = mc.player;
        if (player == null || camera.getEntity() != player || !AnimationCamera.localView(player)) {
            reset();
            return null;
        }
        if (owner != player) reset();
        owner = player;
        var next = new Source(mc.options.getCameraType(), ClientConfig.SPEC.isLoaded() && ClientConfig.realFirstPerson.get(),
                HeadLook.orbiting(player), shot, head ? HeadLayer.active(player, camera.getPartialTickTime()) : List.of());
        boolean changed = source != null && next.changedFrom(source);
        source = next;
        var offset = camera.getPosition().subtract(eyes);
        var angles = new HeadCameraTransform(camera.getYRot(), camera.getXRot(), camera.getRoll());
        var target = new Frame(offset, angles, shot == null && camera.isDetached() ? offset.length() : 0, camera.isDetached());
        float ticks = mc.isPaused() ? 0 : mc.getTimer().getRealtimeDeltaTicks();
        var frame = MAIN.advance(target, changed, ticks, proposed -> {
            // 原版八角采样可能让镜头中心越过墙面，先按眼位到中心的射线限距。
            var end = eyes.add(proposed);
            var center = FirstPersonRenderer.clip(player, eyes, end);
            return clip.apply(center == end ? proposed : center.subtract(eyes));
        });
        return frame == target ? null : frame;
    }

    static double fov(LocalPlayer player, double original) {
        if (player != owner || source == null || CinematicClientHandler.controlsCamera()) return original;
        return MAIN.fieldOfView(source.shot == null ? original : source.shot.fieldOfView(original));
    }

    double fieldOfView(double target) {
        lastFov = progress < 1 && Double.isFinite(startFov) ? Mth.lerp(progress, startFov, target) : target;
        return lastFov;
    }

    Frame advance(Frame target, boolean changed, float ticks, UnaryOperator<Vec3> clip) {
        var from = last;
        if (from == null || !changed && progress >= 1) {
            last = target;
            return target;
        }
        if (changed) {
            elapsed = progress = 0;
            startFov = lastFov;
            orbit = from.radius > 0 && target.radius > 0 && from.angles.roll() == 0 && target.angles.roll() == 0;
            yawOffset = Mth.wrapDegrees(from.angles.yaw() - target.angles.yaw());
            pitchOffset = from.angles.pitch() - target.angles.pitch();
        }
        if (changed || !(ticks > 0)) {
            // 画面可以停留，玩家与遮挡物却可能已移动。
            last = constrain(from, target, clip);
            return last;
        }
        elapsed += Math.min(ticks, 0.75f);
        if (elapsed >= DURATION) {
            progress = 1;
            last = target;
            return target;
        }
        float t = elapsed / DURATION;
        float previous = progress;
        progress = t * t * (3 - 2 * t);
        // 用剩余区间的比例追踪动态目标，打断时自然从上一帧实际落点重新开始。
        float amount = (progress - previous) / (1 - previous);
        var angles = blend(from.angles, target.angles, amount);
        double radius = Mth.lerp(amount, from.radius, target.radius);
        var offset = from.pivot().lerp(target.pivot(), amount);
        if (radius > 0) offset = offset.add(angles.behind(radius));
        last = constrain(new Frame(offset, angles, radius, from.detached), target, clip);
        return last;
    }

    private Frame constrain(Frame frame, Frame target, UnaryOperator<Vec3> clip) {
        var offset = clip.apply(frame.offset);
        if (progress == 0) startOffset = offset;
        boolean detached = target.detached ? frame.detached || !offset.closerThan(startOffset, HEAD_CLEARANCE)
                : frame.detached && !offset.closerThan(target.offset, HEAD_CLEARANCE);
        if (offset == frame.offset && detached == frame.detached) return frame;
        double radius = frame.radius;
        if (offset != frame.offset && radius > 0 && frame.offset.lengthSqr() > 1e-10) {
            radius *= offset.length() / frame.offset.length();
        }
        return new Frame(offset, frame.angles, radius, detached);
    }

    private HeadCameraTransform blend(HeadCameraTransform from, HeadCameraTransform to, float amount) {
        if (orbit) {
            // 原版先计算转角再沿视线后退。只消退环绕角差，鼠标仍即时改变镜头。
            return new HeadCameraTransform(to.yaw() + yawOffset * (1 - progress),
                    Math.clamp(to.pitch() + pitchOffset * (1 - progress), -90, 90), to.roll());
        }
        return HeadCameraTransform.from(from.rotation().slerp(to.rotation(), amount), from);
    }
}
