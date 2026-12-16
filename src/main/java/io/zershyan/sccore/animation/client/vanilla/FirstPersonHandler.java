package io.zershyan.sccore.animation.client.vanilla;

import com.mojang.blaze3d.platform.InputConstants;
import io.zershyan.sccore.animation.client.PlayerPoseFrames;
import io.zershyan.sccore.cinematics.client.CinematicClientHandler;
import io.zershyan.sccore.datagen.lang.SCCConfigLang;
import io.zershyan.sccore.registry.config.ClientConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

public final class FirstPersonHandler {
    public record View(Vec3 position, float yaw, float pitch, float roll) {}

    private static final KeyMapping TOGGLE = new KeyMapping("key.sccore.toggle_first_person",
            InputConstants.UNKNOWN.getValue(), "key.categories.misc");
    private static @Nullable FirstPersonRenderer wide;
    private static @Nullable FirstPersonRenderer slim;
    private static @Nullable FirstPersonRenderer renderer;
    private static @Nullable View pending;
    private static boolean handsDrawn;

    public static void doRegister(IEventBus modBus, IEventBus gameBus) {
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(TOGGLE));
        modBus.addListener((EntityRenderersEvent.AddLayers event) -> {
            reset();
            wide = new FirstPersonRenderer(event.getContext(), false);
            slim = new FirstPersonRenderer(event.getContext(), true);
        });
        gameBus.addListener(FirstPersonHandler::toggle);
        gameBus.addListener((RenderFrameEvent.Pre event) -> clearFrame());
        gameBus.addListener(EventPriority.HIGHEST, (RenderHandEvent event) -> {
            if (handsDrawn) event.setCanceled(true);
        });
        gameBus.addListener(FirstPersonHandler::render);
        gameBus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> reset());
        gameBus.addListener((ClientPlayerNetworkEvent.Clone event) -> reset());
    }

    private static void toggle(ClientTickEvent.Post event) {
        boolean pressed = false;
        while (TOGGLE.consumeClick()) pressed = true;
        if (!pressed) return;
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (player == null || minecraft.screen != null || CinematicClientHandler.locked()) return;
        boolean enabled = !ClientConfig.realFirstPerson.get();
        ClientConfig.realFirstPerson.set(enabled);
        ClientConfig.SPEC.save();
        reset();
        var name = Component.translatable(SCCConfigLang.RealFirstPerson.key());
        player.displayClientMessage(CommonComponents.optionStatus(name, enabled), true);
    }

    private static void clearFrame() {
        pending = null;
        handsDrawn = false;
    }

    private static void reset() {
        clearFrame();
        if (renderer != null) renderer.reset();
        renderer = null;
    }

    private static boolean active(Minecraft minecraft, Camera camera, LocalPlayer player) {
        return camera.getEntity() == player && minecraft.getCameraEntity() == player
                && minecraft.level == player.level() && !camera.isDetached() && minecraft.options.getCameraType().isFirstPerson()
                && player.isAlive() && !player.isSleeping() && !player.isSpectator()
                && !CinematicClientHandler.controlsCamera() && ClientConfig.SPEC.isLoaded() && ClientConfig.realFirstPerson.get();
    }

    public static @Nullable View setup(Camera camera, float partial) {
        var minecraft = Minecraft.getInstance();
        if (camera != minecraft.gameRenderer.getMainCamera()) return null;
        var player = minecraft.player;
        if (player == null || !active(minecraft, camera, player)) {
            reset();
            return null;
        }
        var selected = player.getSkin().model() == PlayerSkin.Model.SLIM ? slim : wide;
        if (renderer != selected) {
            reset();
            renderer = selected;
        }
        if (renderer == null) return null;
        float frameTicks = minecraft.isPaused() ? 0 : minecraft.getTimer().getRealtimeDeltaTicks();
        pending = renderer.prepare(player, camera, partial, frameTicks);
        return pending;
    }

    private static void render(RenderLevelStageEvent event) {
        var body = renderer;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || body == null) return;
        var minecraft = Minecraft.getInstance();
        var camera = event.getCamera();
        var player = minecraft.player;
        if (camera != minecraft.gameRenderer.getMainCamera()) return;
        // 自由相机可能中止 Camera.setup；只消费当前帧仍属于本模组的镜头。
        var view = pending;
        pending = null;
        if (view == null || player == null || !view.position().equals(camera.getPosition()) || !active(minecraft, camera, player)) {
            reset();
            return;
        }
        if (player.isInvisible() || player.isScoping()) return;
        var buffers = minecraft.renderBuffers().bufferSource();
        var stack = event.getPoseStack();
        PlayerPoseFrames.render(player, camera, stack, buffers, camera.getPartialTickTime(),
                () -> handsDrawn = body.drawBody(player, camera, stack, buffers));
    }
}
