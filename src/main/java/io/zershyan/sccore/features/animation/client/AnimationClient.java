package io.zershyan.sccore.features.animation.client;

import io.zershyan.sccore.features.animation.AnimationPose;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.handler.client.CinematicMotionHandler;
import io.zershyan.sccore.registry.SCCAttachments;
import io.zershyan.sccore.registry.attachment.AnimationLayers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

public final class AnimationClient {
    private static Map<ResourceLocation, AnimationClip> clips = Map.of();

    public static @Nullable AnimationClip clip(ResourceLocation id) {
        return clips.get(id);
    }

    static Map<ResourceLocation, AnimationClip> clips() { return clips; }

    public static void reload(Map<ResourceLocation, AnimationClip> replacement) { clips = replacement; }

    public static boolean controlsMovement() {
        var player = Minecraft.getInstance().player;
        return player != null && player.isAlive() && player.hasData(SCCAttachments.MOVEMENT);
    }

    public static @Nullable AnimationPose sample(AbstractClientPlayer player, float partial) {
        var synced = player.getExistingData(SCCAttachments.SYNCED).orElse(AnimationLayers.EMPTY);
        var local = player.getExistingData(SCCAttachments.LOCAL).orElse(AnimationLayers.EMPTY);
        boolean cinematic = CinematicMotionHandler.hasMotion(player);
        if (synced.entries().isEmpty() && local.entries().isEmpty() && !cinematic) return null;
        var pose = new AnimationPose();
        pose.sampleLayers(clips, synced, local, player.level().getGameTime(), partial);
        if (cinematic) CinematicMotionHandler.blend(player, partial, pose);
        pose.look(player, partial);
        return pose.isEmpty() ? null : pose;
    }
}
