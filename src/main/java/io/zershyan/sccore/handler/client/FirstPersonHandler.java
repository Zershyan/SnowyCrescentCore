package io.zershyan.sccore.handler.client;

import io.zershyan.sccore.features.animation.client.CameraTransition;
import io.zershyan.sccore.features.animation.client.FirstPersonAim;
import io.zershyan.sccore.features.animation.client.HeadLook;
import io.zershyan.sccore.features.animation.client.PlayerPoseFrames;
import io.zershyan.sccore.features.animation.client.vanilla.FirstPersonRenderer;
import io.zershyan.sccore.features.cinematics.client.CinematicController;
import io.zershyan.sccore.datagen.lang.SCCConfigLang;
import io.zershyan.sccore.registry.SCCKeyMappings;
import io.zershyan.sccore.registry.config.ClientConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;

public final class FirstPersonHandler {
    public record View(Vec3 position, float yaw, float pitch, float roll) {}

    private static @Nullable FirstPersonRenderer wide;
    private static @Nullable FirstPersonRenderer slim;
    private static @Nullable FirstPersonRenderer renderer;
    private static @Nullable Vec3 pending;
    private static @Nullable CameraTransition.Frame transition;
    private static boolean hideHands;

    public static void rebuildRenderers(EntityRendererProvider.Context context) {
        reset();
        wide = new FirstPersonRenderer(context, false);
        slim = new FirstPersonRenderer(context, true);
    }

    public static void doRegister(IEventBus gameBus) {
        gameBus.addListener(FirstPersonHandler::toggle);
        gameBus.addListener(EventPriority.HIGHEST, HeadLook::camera);
        gameBus.addListener((RenderFrameEvent.Pre event) -> clearFrame());
        gameBus.addListener(EventPriority.HIGHEST, (RenderHandEvent event) -> {
            if (hideHands) event.setCanceled(true);
        });
        gameBus.addListener(FirstPersonHandler::render);
        gameBus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> resetCamera());
        gameBus.addListener((ClientPlayerNetworkEvent.Clone event) -> resetCamera());
    }

    private static void toggle(ClientTickEvent.Post event) {
        boolean pressed = false;
        while (SCCKeyMappings.FIRST_PERSON.consumeClick()) pressed = true;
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

    public static void clearFrame() {
        FirstPersonAim.clear();
        pending = null;
        transition = null;
        hideHands = false;
    }

    public static void resetCamera() {
        HeadLook.reset();
        CameraTransition.reset();
        reset();
    }

    private static void reset() {
        clearFrame();
        if (renderer != null) renderer.reset();
        renderer = null;
    }

    private static boolean active(Minecraft minecraft, Camera camera, LocalPlayer player, boolean cinematic) {
        return camera.getEntity() == player && minecraft.getCameraEntity() == player
                && minecraft.level == player.level() && !camera.isDetached()
                && player.isAlive() && !player.isSleeping() && !player.isSpectator()
                && (cinematic || ClientConfig.SPEC.isLoaded() && ClientConfig.realFirstPerson.get());
    }

    private static float frameTicks(Minecraft minecraft) {
        return minecraft.isPaused() ? 0 : minecraft.getTimer().getRealtimeDeltaTicks();
    }

    public static @Nullable View setup(Camera camera, float partial, boolean cinematic) {
        var minecraft = Minecraft.getInstance();
        if (camera != minecraft.gameRenderer.getMainCamera()) return null;
        var player = minecraft.player;
        if (player == null || !active(minecraft, camera, player, cinematic)) {
            reset();
            return null;
        }
        var selected = player.getSkin().model() == PlayerSkin.Model.SLIM ? slim : wide;
        if (renderer != selected) {
            reset();
            renderer = selected;
        }
        if (renderer == null) return null;
        boolean sourcePass = CinematicController.INSTANCE.capturingTransitionSource();
        var view = renderer.prepare(player, camera, partial, sourcePass ? 0 : frameTicks(minecraft), sourcePass);
        pending = view == null ? null : view.position();
        return view;
    }

    public static boolean firstPerson(boolean configured) {
        return transition == null ? configured : !transition.detached();
    }

    public static void followCamera(Camera camera, CameraTransition.Frame frame, boolean leavingEyes) {
        // 离开眼位前仍要准备身体和持物，但不再用头骨覆盖已混合的画面。
        if (leavingEyes && renderer != null && camera.getEntity() instanceof LocalPlayer player) {
            renderer.prepareBody(player, camera.getPartialTickTime(), frameTicks(Minecraft.getInstance()), false);
        }
        transition = frame;
        pending = camera.getPosition();
    }

    public static void captureAim(Camera camera, Matrix4fc projection, Matrix4fc view) {
        if (camera.getPosition().equals(pending) && !CinematicClientHandler.controlsCamera()) {
            FirstPersonAim.capture(camera, projection, view);
        }
    }

    private static void render(RenderLevelStageEvent event) {
        var body = renderer;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || body == null) return;
        var minecraft = Minecraft.getInstance();
        var camera = event.getCamera();
        var player = minecraft.player;
        if (camera != minecraft.gameRenderer.getMainCamera()) return;
        // 自由相机可能中止 Camera.setup；只消费当前帧仍属于本模组的镜头。
        var position = pending;
        pending = null;
        if (position != null && camera.isDetached()
                && (CinematicClientHandler.controlsCamera() || position.equals(camera.getPosition()))) return;
        boolean cinematic = CinematicClientHandler.localEyes();
        if (position == null || player == null || !cinematic && !position.equals(camera.getPosition())
                || !active(minecraft, camera, player, cinematic)) {
            reset();
            return;
        }
        if (player.isInvisible() || player.isScoping()) return;
        var buffers = minecraft.renderBuffers().bufferSource();
        var stack = event.getPoseStack();
        PlayerPoseFrames.render(player, camera, stack, buffers, camera.getPartialTickTime(),
                () -> hideHands = body.drawBody(player, camera, stack, buffers));
    }
}
