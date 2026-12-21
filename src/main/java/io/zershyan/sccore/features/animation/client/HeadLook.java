package io.zershyan.sccore.features.animation.client;

import io.zershyan.sccore.api.animation.clip.AnimationClip.Channel;
import io.zershyan.sccore.features.animation.AnimationPose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.Nullable;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.HEAD;

/** 第一人称只把允许的输入交给原版，第三人称环绕角不回写玩家。 */
public record HeadLook(Axis horizontal, Axis vertical) {
    private static final float DEGREES_PER_UNIT = 0.15f;
    private static final Axis FREE_AXIS = new Axis(Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY);
    private static final Axis FIXED_AXIS = new Axis(0, 0);
    private static final HeadLook FREE = new HeadLook(FREE_AXIS, FREE_AXIS);
    private static final HeadLook FIXED = new HeadLook(FIXED_AXIS, FIXED_AXIS);
    private static @Nullable LocalPlayer owner;
    private static float yaw, pitch;

    public record Axis(float min, float max) {
        boolean locked() { return min == max; }

        public double turn(float current, double input) {
            if (input == 0 || this == FREE_AXIS) return input;
            if (locked()) return 0;
            // 限位收紧后从可见边界反向转动，不要求鼠标先走完被裁掉的角度。
            float start = Math.clamp(current, min, max);
            float target = start + (float) input * DEGREES_PER_UNIT;
            if (current == start && target >= min && target <= max) return input;
            float end = Math.clamp(target, min, max);
            return start == end ? 0 : (end - current) / DEGREES_PER_UNIT;
        }
    }

    public boolean yawLocked() { return horizontal.locked(); }
    public boolean pitchLocked() { return vertical.locked(); }

    public double turnYaw(LocalPlayer player, double input) {
        return turnYaw(player.getYRot() - player.yBodyRot, input);
    }

    double turnYaw(float relative, double input) {
        return horizontal.turn(AnimationPose.relativeYaw(relative, horizontal.min, horizontal.max), input);
    }

    public double turnPitch(LocalPlayer player, double input) {
        return vertical.turn(player.getXRot(), input);
    }

    static HeadLook of(@Nullable AnimationPose pose) {
        if (pose == null || !pose.has(HEAD)) return FREE;
        return new HeadLook(axis(pose, YAW, YAW_MIN, YAW_MAX), axis(pose, PITCH, PITCH_MIN, PITCH_MAX));
    }

    private static Axis axis(AnimationPose pose, Channel rotation, Channel min, Channel max) {
        if (!pose.overrides(HEAD, rotation)) return FREE_AXIS;
        float lower = pose.resolve(HEAD, min, 0) * Mth.RAD_TO_DEG;
        float upper = pose.resolve(HEAD, max, 0) * Mth.RAD_TO_DEG;
        return lower == upper ? FIXED_AXIS : new Axis(lower, upper);
    }

    private static HeadLook locks(LocalPlayer player) {
        if (AnimationClient.controlsMovement()) return FIXED;
        if (!FirstPersonAim.enabled(player)) return FREE;
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        return of(AnimationClient.sample(player, partial));
    }

    public static void reset() { owner = null; }

    static boolean orbiting(LocalPlayer player) { return owner == player; }

    private boolean orbit(LocalPlayer player) {
        var type = Minecraft.getInstance().options.getCameraType();
        if ((horizontal == FREE_AXIS && vertical == FREE_AXIS) || type.isFirstPerson()) {
            reset();
            return false;
        }
        if (owner != player) {
            owner = player;
            var current = CameraTransition.orbitAngles(player, type);
            yaw = current == null ? player.getYRot() : current.yaw() - (type.isMirrored() ? 180 : 0);
            pitch = current == null ? player.getXRot() : current.pitch() * (type.isMirrored() ? -1 : 1);
        }
        return true;
    }

    public static void camera(ViewportEvent.ComputeCameraAngles event) {
        var camera = event.getCamera();
        var mc = Minecraft.getInstance();
        if (camera != mc.gameRenderer.getMainCamera()) return;
        if (!camera.isDetached() || !(camera.getEntity() instanceof LocalPlayer player) || !FirstPersonAim.enabled(player)) {
            reset();
            return;
        }
        if (locks(player).orbit(player)) {
            event.setYaw(yaw);
            event.setPitch(pitch);
        }
    }

    public static HeadLook turn(LocalPlayer player, double dx, double dy) {
        var locks = locks(player);
        if (!locks.orbit(player)) return locks;
        yaw = Mth.wrapDegrees(yaw + (float) dx * DEGREES_PER_UNIT);
        pitch = Math.clamp(pitch + (float) dy * DEGREES_PER_UNIT, -90, 90);
        return FIXED;
    }
}
