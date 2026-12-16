package io.zershyan.sccore.animation.client;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.animation.AnimationLayers;
import io.zershyan.sccore.animation.AnimationLibrary;
import io.zershyan.sccore.animation.AnimationPose;
import io.zershyan.sccore.animation.client.vanilla.FirstPersonHandler;
import io.zershyan.sccore.api.animation.AnimationClip;
import io.zershyan.sccore.api.animation.RegisterAnimationsEvent;
import io.zershyan.sccore.cinematics.client.CinematicClientHandler;
import io.zershyan.sccore.registry.AnimationAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModLoader;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

@Mod(value = SCCore.MODID, dist = Dist.CLIENT)
public final class AnimationClient {
    private static Map<ResourceLocation, AnimationClip> clips = Map.of();

    static Map<ResourceLocation, AnimationClip> clips() {
        return clips;
    }

    public AnimationClient(IEventBus modBus) {
        doRegister(modBus, NeoForge.EVENT_BUS);
    }

    private static void doRegister(IEventBus modBus, IEventBus gameBus) {
        modBus.addListener((RegisterClientReloadListenersEvent event) -> event.registerReloadListener(new AnimationLibrary((manager, resources) -> {
            var registration = new RegisterAnimationsEvent();
            ModLoader.postEvent(registration);
            clips = AnimationLibrary.merge(registration.entries(), resources);
        })));
        CinematicMotion.doRegister(gameBus);
        FirstPersonHandler.doRegister(modBus, gameBus);
        gameBus.addListener(AnimationClient::applyMovement);
    }

    private static void applyMovement(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof LocalPlayer player) || player != Minecraft.getInstance().player) return;
        var frame = player.getExistingDataOrNull(AnimationAttachments.MOVEMENT);
        if (frame == null || !player.isAlive() || CinematicClientHandler.locked()) return;
        frame.apply(player);
        if (player.getX() != player.xo || player.getZ() != player.zo) player.calculateEntityAnimation(false);
    }

    public static boolean controlsMovement() {
        var player = Minecraft.getInstance().player;
        return player != null && player.isAlive() && player.hasData(AnimationAttachments.MOVEMENT);
    }

    public static @Nullable AnimationPose sample(AbstractClientPlayer player, float partial) {
        var synced = player.getExistingData(AnimationAttachments.SYNCED).orElse(AnimationLayers.EMPTY);
        var local = player.getExistingData(AnimationAttachments.LOCAL).orElse(AnimationLayers.EMPTY);
        boolean cinematic = CinematicMotion.hasMotion(player);
        if (synced.entries().isEmpty() && local.entries().isEmpty() && !cinematic) return null;
        var pose = new AnimationPose();
        pose.sampleLayers(clips, synced, local, player.level().getGameTime(), partial);
        if (cinematic) CinematicMotion.blend(player, partial, pose);
        return pose.isEmpty() ? null : pose;
    }
}
