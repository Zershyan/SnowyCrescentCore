package io.zershyan.sccore.animation.client;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.animation.AnimationLayers;
import io.zershyan.sccore.animation.AnimationPose;
import io.zershyan.sccore.animation.client.vanilla.FirstPersonHandler;
import io.zershyan.sccore.registry.AnimationAttachments;
import net.minecraft.client.player.AbstractClientPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

@Mod(value = SCCore.MODID, dist = Dist.CLIENT)
public final class AnimationClient {
    public AnimationClient(IEventBus modBus) {
        doRegister(modBus, NeoForge.EVENT_BUS);
    }

    private static void doRegister(IEventBus modBus, IEventBus gameBus) {
        modBus.addListener((RegisterClientReloadListenersEvent event) -> event.registerReloadListener(new AnimationLibrary()));
        CinematicMotion.doRegister(gameBus);
        FirstPersonHandler.doRegister(modBus, gameBus);
    }

    public static @Nullable AnimationPose sample(AbstractClientPlayer player, float partial) {
        var synced = player.getExistingData(AnimationAttachments.SYNCED).orElse(AnimationLayers.EMPTY);
        var local = player.getExistingData(AnimationAttachments.LOCAL).orElse(AnimationLayers.EMPTY);
        boolean cinematic = CinematicMotion.hasMotion(player);
        if (synced.entries().isEmpty() && local.entries().isEmpty() && !cinematic) return null;
        var pose = new AnimationPose();
        pose.sampleLayers(AnimationLibrary.clips(), synced, local, player.level().getGameTime(), partial);
        if (cinematic) CinematicMotion.blend(player, partial, pose);
        return pose.isEmpty() ? null : pose;
    }
}
