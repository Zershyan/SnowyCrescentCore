package io.zershyan.sccore.features.animation.client;

import io.zershyan.sccore.features.animation.AnimationTimeline;
import io.zershyan.sccore.handler.client.CinematicClientHandler;
import io.zershyan.sccore.registry.SCCAttachments;
import io.zershyan.sccore.registry.attachment.AnimationLayers;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import static io.zershyan.sccore.features.animation.AnimationTimeline.sample;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.CameraChannel.*;

/** 遮挡检测从人物向镜头位置发射，不受自定义取景角度影响。 */
public record AnimationCamera(Vec3 focus, Vec3 offset, float aimYaw, float aimPitch, float yaw, float pitch, float roll,
                              AnimationTimeline timeline, double tick) {
    static boolean localView(LocalPlayer player) {
        var mc = Minecraft.getInstance();
        return mc.player == player && mc.getCameraEntity() == player && mc.level == player.level()
                && player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && !CinematicClientHandler.controlsCamera();
    }

    private static @Nullable AnimationTimeline current(@Nullable LocalPlayer player) {
        if (player == null || !localView(player) || CinematicClientHandler.locked()) return null;
        var synced = player.getExistingData(SCCAttachments.SYNCED).orElse(AnimationLayers.EMPTY);
        var local = player.getExistingData(SCCAttachments.LOCAL).orElse(AnimationLayers.EMPTY);
        return synced.select(local, player.level().getGameTime(), AnimationClient.clips(), clip -> !clip.camera().isEmpty());
    }

    public static boolean active() {
        return current(Minecraft.getInstance().player) != null;
    }

    public static @Nullable AnimationCamera view(Camera camera, float partial) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (camera != mc.gameRenderer.getMainCamera() || player == null || camera.getEntity() != player) return null;
        var timeline = current(player);
        if (timeline == null) return null;
        return at(timeline, timeline.tick(player.level().getGameTime(), partial), player.getPosition(partial),
                Mth.rotLerp(partial, player.yRotO, player.getYRot()), player.getEyeHeight());
    }

    public static double fov(Camera camera, double original) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (camera != mc.gameRenderer.getMainCamera() || player == null || camera.getEntity() != player) return original;
        return CameraTransition.fov(player, original);
    }

    double fieldOfView(double fallback) {
        var keys = timeline.clip().camera().get(FOV);
        return keys == null ? fallback : sample(keys, tick, 0);
    }

    boolean cutAfter(AnimationCamera previous) {
        return !timeline.equals(previous.timeline) || timeline.crossedCut(timeline.clip().camera().values(), previous.tick, tick);
    }

    public static AnimationCamera at(AnimationTimeline timeline, double tick, Vec3 feet, float facing, float eyeHeight) {
        var tracks = timeline.clip().camera();
        double height = eyeHeight * 0.7;
        var offset = new Vec3(sample(tracks.get(X), tick, 0), sample(tracks.get(Y), tick, eyeHeight) - height,
                sample(tracks.get(Z), tick, -4)).yRot(-facing * Mth.DEG_TO_RAD);
        double horizontal = offset.horizontalDistance();
        float aimYaw = horizontal < 1e-6 ? facing : (float) Math.toDegrees(Math.atan2(offset.x, -offset.z));
        float aimPitch = (float) Math.toDegrees(Math.atan2(offset.y, horizontal));
        float yaw = tracks.containsKey(YAW) ? facing + sample(tracks.get(YAW), tick, 0) : aimYaw;
        return new AnimationCamera(feet.add(0, height, 0), offset, aimYaw, aimPitch,
                yaw, sample(tracks.get(PITCH), tick, aimPitch), sample(tracks.get(ROLL), tick, 0), timeline, tick);
    }

    public Vec3 position(float maxDistance) {
        double length = offset.length();
        return focus.add(length > maxDistance ? offset.scale(maxDistance / length) : offset);
    }
}
