package io.zershyan.sccore.features.animation.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.api.animation.client.PlayerPose;
import io.zershyan.sccore.api.animation.client.PlayerPoseApi.BoneSink;
import io.zershyan.sccore.api.animation.client.RenderPlayerPoseEvent;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

public final class PlayerPoseFrames {

    private static @Nullable PlayerPoseFrames current;
    private final Map<Player, PlayerPose> poses = new IdentityHashMap<>();
    private @Nullable AbstractClientPlayer actor;
    private @Nullable PoseStack stack;
    private @Nullable PlayerPose captured;
    private int light;

    public static boolean drawing(Player player, PoseStack stack) {
        var frame = current;
        return frame != null && frame.actor == player && frame.stack == stack && frame.captured == null;
    }

    public static Optional<PlayerPose> current(Player player) {
        if (!RenderSystem.isOnRenderThread()) return Optional.empty();
        var frame = current;
        return frame != null && visible(player) ? Optional.ofNullable(frame.poses.get(player)) : Optional.empty();
    }

    private static boolean visible(Player player) {
        return !player.isRemoved() && !player.isInvisible() && !player.isSpectator() && player.level() == Minecraft.getInstance().level;
    }

    public static void world(Runnable draw) {
        var previous = current;
        current = new PlayerPoseFrames();
        try {
            draw.run();
        } finally {
            current = previous;
        }
    }

    public static void render(AbstractClientPlayer player, Camera camera, PoseStack stack, MultiBufferSource buffers,
                              float partial, Runnable draw) {
        var frame = current;
        if (frame == null || frame.actor != null || camera != Minecraft.getInstance().gameRenderer.getMainCamera()
                || !visible(player) || frame.poses.containsKey(player)) {
            draw.run();
            return;
        }
        frame.actor = player;
        frame.stack = stack;
        try {
            draw.run();
            var pose = frame.captured;
            if (pose != null && visible(player)) {
                frame.poses.put(player, pose);
                NeoForge.EVENT_BUS.post(new RenderPlayerPoseEvent(player, pose, camera.getPosition(), buffers, frame.light, partial));
            }
        } finally {
            frame.captured = null;
            frame.actor = null;
            frame.stack = null;
        }
    }

    public static void capture(AbstractClientPlayer player, PoseStack stack, int light, PlayerPose.Backend backend, Consumer<BoneSink> read) {
        if (!RenderSystem.isOnRenderThread()) return;
        var frame = current;
        if (frame == null || frame.actor != player || frame.stack != stack || frame.captured != null) return;
        var builder = new PoseSnapshot.Builder(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
        read.accept(builder::add);
        frame.captured = builder.build(backend);
        frame.light = light;
    }
}
