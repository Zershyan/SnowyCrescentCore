package io.zershyan.sccore.cinematics.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.zershyan.sccore.animation.client.AnimationCamera;
import io.zershyan.sccore.animation.client.AnimationClient;
import io.zershyan.sccore.cinematics.CinematicSampler.View;
import io.zershyan.sccore.cinematics.network.CinematicPackets;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

public final class CinematicClientHandler {
    private static final KeyMapping SKIP = new KeyMapping("key.sccore.cg.skip", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K, "key.categories.misc");

    private CinematicClientHandler() {
    }

    public static void doRegister(IEventBus modBus, IEventBus gameBus) {
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(SKIP));
        CinematicPackets.installClient(CinematicController.INSTANCE::receive);
        gameBus.addListener(CinematicController.INSTANCE::renderVirtual);
        gameBus.addListener(CinematicController.INSTANCE::hideVirtualName);
        gameBus.addListener(CinematicClientHandler::beforeTick);
        gameBus.addListener(CinematicClientHandler::afterTick);
        gameBus.addListener(CinematicClientHandler::move);
        gameBus.addListener(CinematicClientHandler::interact);
        gameBus.addListener(CinematicClientHandler::scroll);
        gameBus.addListener(CinematicClientHandler::fov);
        CinematicEffects.doRegister(gameBus);
        CinematicEditorClient.doRegister(modBus, gameBus);
        CinematicVisualRenderer.doRegister(modBus, gameBus);
        gameBus.addListener(CinematicClientHandler::hand);
        gameBus.addListener(CinematicClientHandler::disconnect);
        gameBus.addListener(CinematicClientHandler::respawn);
    }

    public static boolean locked() {
        return CinematicController.INSTANCE.locked();
    }

    public static boolean controlsCamera() {
        return CinematicController.INSTANCE.controlsCamera();
    }

    public static @Nullable View view(Camera camera, float partial) {
        return CinematicController.INSTANCE.view(camera, partial);
    }

    private static void beforeTick(ClientTickEvent.Pre event) {
        CinematicController.INSTANCE.advance();
    }

    private static void afterTick(ClientTickEvent.Post event) {
        CinematicController.INSTANCE.advanceActor();
        boolean skip = false;
        while (SKIP.consumeClick()) skip = true;
        if (skip && Minecraft.getInstance().screen == null) CinematicController.INSTANCE.skip();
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

    private static void scroll(InputEvent.MouseScrollingEvent event) {
        if (locked()) event.setCanceled(true);
    }

    private static void fov(ViewportEvent.ComputeFov event) {
        if (!event.usedConfiguredFov()) return;
        View view = view(event.getCamera(), (float) event.getPartialTick());
        if (view != null) event.setFOV(view.fov());
        else event.setFOV(AnimationCamera.fov(event.getCamera(), event.getFOV()));
    }

    private static void hand(RenderHandEvent event) {
        if (CinematicController.INSTANCE.hideHand() || AnimationCamera.active()) event.setCanceled(true);
    }

    private static void disconnect(ClientPlayerNetworkEvent.LoggingOut event) {
        CinematicController.INSTANCE.resetConnection();
    }

    private static void respawn(ClientPlayerNetworkEvent.Clone event) {
        CinematicController.INSTANCE.clear();
    }
}
