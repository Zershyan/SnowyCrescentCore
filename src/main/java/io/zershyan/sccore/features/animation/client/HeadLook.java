package io.zershyan.sccore.features.animation.client;

import io.zershyan.sccore.features.animation.AnimationPose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.Nullable;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.PITCH;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.YAW;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.HEAD;

/** 只拦截被动作全权控制的轴。第三人称环绕角不回写玩家，也不发送给服务端。 */
public record HeadLook(boolean yawLocked, boolean pitchLocked) {
    private static final HeadLook FREE = new HeadLook(false, false);
    private static final HeadLook FIXED = new HeadLook(true, true);
    private static @Nullable LocalPlayer owner;
    private static float yaw, pitch;

    static HeadLook of(@Nullable AnimationPose pose) {
        if (pose == null || !pose.has(HEAD)) return FREE;
        return new HeadLook(pose.overrides(HEAD, YAW), pose.overrides(HEAD, PITCH));
    }

    private static HeadLook locks(LocalPlayer player) {
        if (AnimationClient.controlsMovement()) return FIXED;
        return FirstPersonAim.enabled(player) ? of(AnimationClient.sample(player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true))) : FREE;
    }

    public static void reset() { owner = null; }

    private boolean orbit(LocalPlayer player) {
        if ((!yawLocked && !pitchLocked) || Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
            reset();
            return false;
        }
        if (owner != player) {
            owner = player;
            yaw = player.getYRot();
            pitch = player.getXRot();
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
        yaw = Mth.wrapDegrees(yaw + (float) dx * 0.15f);
        pitch = Math.clamp(pitch + (float) dy * 0.15f, -90, 90);
        return FIXED;
    }
}
