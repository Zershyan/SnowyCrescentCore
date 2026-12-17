package io.zershyan.sccore.handler.client;

import io.zershyan.sccore.features.animation.client.AnimationCamera;
import io.zershyan.sccore.features.animation.client.AnimationClient;
import io.zershyan.sccore.features.cinematics.CinematicSampler.View;
import io.zershyan.sccore.features.cinematics.client.CinematicController;
import io.zershyan.sccore.features.cinematics.client.CinematicEditorClient;
import io.zershyan.sccore.features.cinematics.client.CinematicEffects;
import io.zershyan.sccore.registry.SCCKeyMappings;
import io.zershyan.sccore.registry.packet.cinematics.CinematicEditorPackets;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.material.FogType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent;
import org.jetbrains.annotations.Nullable;

public final class CinematicClientHandler {
    private static final CinematicController CONTROLLER = CinematicController.INSTANCE;

    public static void doRegister(IEventBus gameBus) {
        CinematicPackets.installClient(CONTROLLER::receive);
        CinematicEditorPackets.installClient(CinematicEditorClient::receive);
        gameBus.addListener(CONTROLLER::renderVirtual);
        gameBus.addListener(CONTROLLER::hideVirtualName);
        gameBus.addListener((ClientTickEvent.Pre event) -> CONTROLLER.advance());
        gameBus.addListener(CinematicClientHandler::afterTick);
        gameBus.addListener(CinematicClientHandler::move);
        gameBus.addListener(CinematicClientHandler::interact);
        gameBus.addListener((InputEvent.MouseScrollingEvent event) -> {
            if (locked()) event.setCanceled(true);
        });
        gameBus.addListener(CinematicClientHandler::fov);
        gameBus.addListener((PlaySoundSourceEvent event) -> CinematicEffects.notePlaying(event.getSound()));
        gameBus.addListener((PlayStreamingSourceEvent event) -> CinematicEffects.notePlaying(event.getSound()));
        gameBus.addListener(CinematicClientHandler::hideVanillaHud);
        gameBus.addListener(CinematicClientHandler::fogColor);
        gameBus.addListener(CinematicClientHandler::fogDistance);
        gameBus.addListener((RenderHandEvent event) -> {
            if (CONTROLLER.hideHand() || AnimationCamera.active()) event.setCanceled(true);
        });
        gameBus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            CinematicEditorClient.disconnect();
            CONTROLLER.resetConnection();
        });
        gameBus.addListener((ClientPlayerNetworkEvent.Clone event) -> {
            CinematicEditorClient.disconnect();
            CONTROLLER.clear();
        });
    }

    public static boolean locked() { return CONTROLLER.locked(); }

    public static boolean controlsCamera() { return CONTROLLER.controlsCamera(); }

    public static @Nullable View view(Camera camera, float partial) { return CONTROLLER.view(camera, partial); }

    private static void afterTick(ClientTickEvent.Post event) {
        CONTROLLER.advanceActor();
        boolean skip = false;
        while (SCCKeyMappings.CINEMATIC_SKIP.consumeClick()) skip = true;
        if (skip && Minecraft.getInstance().screen == null) CONTROLLER.skip();
        CinematicEditorClient.tick();
    }

    private static void move(MovementInputUpdateEvent event) {
        if (event.getEntity() != Minecraft.getInstance().player || !(locked() || AnimationClient.controlsMovement())) return;
        var input = event.getInput();
        input.leftImpulse = 0;
        input.forwardImpulse = 0;
        input.up = input.down = input.left = input.right = input.jumping = input.shiftKeyDown = false;
    }

    private static void interact(InputEvent.InteractionKeyMappingTriggered event) {
        if (!locked()) return;
        event.setSwingHand(false);
        event.setCanceled(true);
    }

    private static void fov(ViewportEvent.ComputeFov event) {
        if (!event.usedConfiguredFov()) return;
        View view = view(event.getCamera(), (float) event.getPartialTick());
        if (view != null) event.setFOV(view.fov());
        else event.setFOV(AnimationCamera.fov(event.getCamera(), event.getFOV()));
    }

    private static void hideVanillaHud(RenderGuiLayerEvent.Pre event) {
        if (event.getName().getNamespace().equals("minecraft") && CONTROLLER.hideHud()) event.setCanceled(true);
    }

    private static void fogColor(ViewportEvent.ComputeFogColor event) {
        var level = Minecraft.getInstance().level;
        if (level == null || event.getCamera().getFluidInCamera() != FogType.NONE) return;
        var environment = CONTROLLER.environment(level, (float) event.getPartialTick());
        if (environment == null || environment.fogColor() == null) return;
        int rgb = environment.fogColor();
        event.setRed(((rgb >>> 16) & 255) / 255f);
        event.setGreen(((rgb >>> 8) & 255) / 255f);
        event.setBlue((rgb & 255) / 255f);
        CONTROLLER.noteVisual("雾色");
    }

    private static void fogDistance(ViewportEvent.RenderFog event) {
        var level = Minecraft.getInstance().level;
        if (level == null || event.getType() != FogType.NONE) return;
        var environment = CONTROLLER.environment(level, (float) event.getPartialTick());
        if (environment == null || environment.fogDistance() == null) return;
        float end = Math.min(event.getFarPlaneDistance(), environment.fogDistance());
        event.setNearPlaneDistance(Math.min(event.getNearPlaneDistance(), end * .75f));
        event.setFarPlaneDistance(end);
        event.setCanceled(true);
        CONTROLLER.noteVisual("雾距");
    }
}
