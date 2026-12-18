package io.zershyan.sccore.features.cinematics.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.scene.CinematicFraming.Hud;
import io.zershyan.sccore.api.cinematics.scene.CinematicTransition.Effect;
import io.zershyan.sccore.features.cinematics.CinematicPresentation;
import io.zershyan.sccore.features.cinematics.CinematicSampler;
import io.zershyan.sccore.features.cinematics.CinematicVisuals;
import io.zershyan.sccore.handler.client.FirstPersonHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL30;

import java.io.IOException;

/** 在 HUD 之前合成世界画面。只复制颜色缓冲，不回读像素、不重复渲染世界。 */
public final class CinematicCompositor {
    public static final ResourceLocation LAYER = SCCore.id("cinematic");
    private static final Snapshot[] SHOTS = {new Snapshot(), new Snapshot()};
    private static final Snapshot BACKGROUND = new Snapshot();
    private static @Nullable ShaderInstance fxaa;
    private static double hidden;
    private static int bar;

    static void reset() {
        hidden = 0;
        bar = 0;
        for (var shot : SHOTS) shot.close();
        BACKGROUND.close();
    }

    public static void registerShaders(RegisterShadersEvent event) {
        try {
            var shader = new ShaderInstance(event.getResourceProvider(), CinematicVisuals.FXAA, DefaultVertexFormat.BLIT_SCREEN);
            event.registerShader(shader, loaded -> fxaa = loaded);
        } catch (IOException | RuntimeException e) {
            fxaa = null;
            SCCore.LOGGER.warn("过场抗锯齿着色器加载失败，保留原始画面", e);
        }
    }

    public static void primePreview(float partial, Runnable drawSource) {
        var controller = CinematicController.INSTANCE;
        var preview = controller.preview();
        if (preview == null || controller.returning()) return;
        double time = preview.time(partial);
        var camera = preview.presentation.camera();
        int index = CinematicSampler.shotIndex(camera, time);
        var shot = camera.shots().get(index);
        if (index == 0 || !shot.transition().effect().composite() || time >= shot.start() + shot.transition().ticks()) return;
        var main = Minecraft.getInstance().getMainRenderTarget();
        var source = SHOTS[(index - 1) & 1];
        if (source.image(main, index - 1) != null) return;

        controller.capturePreviewSource(Math.nextDown((double) shot.start()), partial, () -> {
            try {
                drawSource.run();
                source.capture(main, index - 1);
                SCCore.LOGGER.debug("私有预览 {} 已补采转场前镜 {}，定位 {}", preview.id, index - 1, time);
            } finally {
                FirstPersonHandler.clearFrame();
                main.clear(Minecraft.ON_OSX);
                main.bindWrite(true);
            }
        });
    }

    public static void antiAliasWorld(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        var shader = fxaa;
        var controller = CinematicController.INSTANCE;
        if (shader == null || !controller.controlsCamera()) return;
        var mc = Minecraft.getInstance();
        if (event.getCamera() != mc.gameRenderer.getMainCamera()) return;
        var main = mc.getMainRenderTarget();
        // 在手部和界面之前处理世界，下一阶段的 HUD 快照可复用这块颜色缓冲。
        boolean depth = GL30.glIsEnabled(GL30.GL_DEPTH_TEST);
        boolean blending = GL30.glIsEnabled(GL30.GL_BLEND);
        try {
            var source = BACKGROUND.sized(main);
            source.setFilterMode(GL30.GL_LINEAR);
            copy(main, source);
            main.bindWrite(false);
            RenderSystem.disableBlend();
            RenderSystem.disableDepthTest();
            shader.setSampler("DiffuseSampler", source.getColorTextureId());
            shader.apply();
            var quad = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLIT_SCREEN);
            quad.addVertex(0, 0, 0);
            quad.addVertex(1, 0, 0);
            quad.addVertex(1, 1, 0);
            quad.addVertex(0, 1, 0);
            BufferUploader.draw(quad.buildOrThrow());
            controller.noteVisual("世界抗锯齿 FXAA");
        } finally {
            shader.clear();
            if (depth) RenderSystem.enableDepthTest();
            if (blending) RenderSystem.enableBlend();
            main.bindWrite(false);
        }
    }

    public static void beforeHud(RenderGuiEvent.Pre event) {
        var controller = CinematicController.INSTANCE;
        var presentation = controller.presentation();
        if (presentation == null) return;
        var graphics = event.getGuiGraphics();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        double time = controller.returning() ? presentation.duration() : controller.visualTime(partial);
        double remaining = 1 - controller.returnProgress(partial);
        var framing = presentation.framing();
        double amount = framing.entrance(time) * remaining;
        hidden = switch (framing.hud()) {
            case KEEP -> 0;
            case HIDE -> controller.returning() ? 0 : 1;
            default -> amount;
        };
        var main = Minecraft.getInstance().getMainRenderTarget();
        graphics.flush();
        try {
            if (!controller.returning()) transition(graphics, main, presentation, time);
            bar = CinematicVisualRenderer.matte(graphics, presentation, time, remaining);
            if (hidden > 0 && hidden < 1) {
                graphics.flush();
                BACKGROUND.capture(main, -1);
            }
        } finally {
            main.bindWrite(false);
        }
    }

    public static void hideLayer(RenderGuiLayerEvent.Pre event) {
        if (hidden >= 1 && !LAYER.equals(event.getName())) event.setCanceled(true);
    }

    static int finishHud(GuiGraphics graphics, Hud hud) {
        var main = Minecraft.getInstance().getMainRenderTarget();
        var background = BACKGROUND.image(main, -1);
        if (hidden > 0 && hidden < 1 && background != null) {
            graphics.flush();
            try {
                if (hud == Hud.FADE) blend(graphics, background, (float) hidden);
                else wipe(background, main, hud == Hud.WIPE_UP ? Effect.WIPE_UP : Effect.WIPE_DOWN, hidden);
                CinematicController.INSTANCE.noteVisual("HUD " + hud.getSerializedName());
            } finally {
                main.bindWrite(false);
            }
        }
        return bar;
    }

    private static void transition(GuiGraphics graphics, RenderTarget main, CinematicPresentation presentation, double time) {
        var camera = presentation.camera();
        int index = CinematicSampler.shotIndex(camera, time);
        var shots = camera.shots();
        var shot = shots.get(index);
        var transition = shot.transition();
        var old = SHOTS[(index + 1) & 1].image(main, index - 1);
        var next = SHOTS[index & 1];
        // 连续两个转场可以首尾相接，下一镜不能缓存本镜已合成的残影。
        boolean capture = index + 1 < shots.size() && shots.get(index + 1).transition().effect().composite();
        if (capture) next.capture(main, index);
        if (!transition.effect().composite() || time >= shot.start() + transition.ticks()) return;
        var effect = transition.effect();
        double progress = transition.progress(time - shot.start());
        if (effect == Effect.FADE_BLACK || effect == Effect.FADE_WHITE) {
            if (progress < .5 && old != null) copy(old, main);
            int alpha = (int) Math.round(255 * (1 - Math.abs(progress * 2 - 1)));
            graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), -1, alpha << 24 | (effect == Effect.FADE_WHITE ? 0xffffff : 0));
            graphics.flush();
        } else if (old != null) {
            switch (effect) {
                case DISSOLVE -> blend(graphics, old, (float) (1 - progress));
                case WIPE_LEFT, WIPE_RIGHT, WIPE_UP, WIPE_DOWN -> wipe(old, main, opposite(effect), 1 - progress);
                case PUSH_LEFT, PUSH_RIGHT, PUSH_UP, PUSH_DOWN -> {
                    var live = capture ? next.image(main, index) : next.capture(main, index);
                    int dx = effect == Effect.PUSH_LEFT ? -main.width : effect == Effect.PUSH_RIGHT ? main.width : 0;
                    int dy = effect == Effect.PUSH_DOWN ? -main.height : effect == Effect.PUSH_UP ? main.height : 0;
                    int x = (int) Math.round(dx * progress), y = (int) Math.round(dy * progress);
                    shift(old, main, x, y);
                    shift(live, main, x - dx, y - dy);
                }
                default -> throw new IllegalStateException(effect.name());
            }
        } else return;
        CinematicController.INSTANCE.noteVisual("转场 " + effect.getSerializedName());
    }

    private static Effect opposite(Effect direction) {
        return switch (direction) {
            case WIPE_LEFT -> Effect.WIPE_RIGHT;
            case WIPE_RIGHT -> Effect.WIPE_LEFT;
            case WIPE_UP -> Effect.WIPE_DOWN;
            case WIPE_DOWN -> Effect.WIPE_UP;
            default -> throw new IllegalArgumentException(direction.name());
        };
    }

    private static void wipe(RenderTarget source, RenderTarget main, Effect direction, double amount) {
        int width = main.width, height = main.height;
        int w = (int) Math.round(width * amount), h = (int) Math.round(height * amount);
        blit(source, main, direction == Effect.WIPE_LEFT ? width - w : 0, direction == Effect.WIPE_DOWN ? height - h : 0,
                direction == Effect.WIPE_RIGHT ? w : width, direction == Effect.WIPE_UP ? h : height, 0, 0);
    }

    private static void shift(RenderTarget source, RenderTarget main, int x, int y) {
        blit(source, main, Math.max(0, -x), Math.max(0, -y), Math.min(main.width, main.width - x), Math.min(main.height, main.height - y), x, y);
    }

    private static void copy(RenderTarget source, RenderTarget target) {
        blit(source, target, 0, 0, source.width, source.height, 0, 0);
    }

    private static void blit(RenderTarget source, RenderTarget target, int x0, int y0, int x1, int y1, int dx, int dy) {
        if (x1 <= x0 || y1 <= y0) return;
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, source.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.frameBufferId);
        GlStateManager._glBlitFrameBuffer(x0, y0, x1, y1, x0 + dx, y0 + dy, x1 + dx, y1 + dy, GL30.GL_COLOR_BUFFER_BIT, GL30.GL_NEAREST);
    }

    private static void blend(GuiGraphics graphics, RenderTarget image, float alpha) {
        var window = Minecraft.getInstance().getWindow();
        float width = (float) (window.getWidth() / window.getGuiScale());
        float height = (float) (window.getHeight() / window.getGuiScale());
        int texture = RenderSystem.getShaderTexture(0);
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.setShaderTexture(0, image.getColorTextureId());
            RenderSystem.setShaderColor(1, 1, 1, alpha);
            var matrix = graphics.pose().last().pose();
            var quad = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            quad.addVertex(matrix, 0, 0, 0).setUv(0, 1);
            quad.addVertex(matrix, 0, height, 0).setUv(0, 0);
            quad.addVertex(matrix, width, height, 0).setUv(1, 0);
            quad.addVertex(matrix, width, 0, 0).setUv(1, 1);
            BufferUploader.drawWithShader(quad.buildOrThrow());
        } finally {
            RenderSystem.setShaderTexture(0, texture);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
        }
    }

    private static final class Snapshot {
        private @Nullable TextureTarget target;
        private int shot;

        @Nullable RenderTarget image(RenderTarget main, int index) {
            return target != null && shot == index && target.width == main.width && target.height == main.height ? target : null;
        }

        RenderTarget sized(RenderTarget main) {
            if (target == null) target = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
            else if (target.width != main.width || target.height != main.height) target.resize(main.width, main.height, Minecraft.ON_OSX);
            return target;
        }

        RenderTarget capture(RenderTarget main, int index) {
            var image = sized(main);
            copy(main, image);
            // 世界颜色缓冲的 alpha 可能由粒子或后处理写入，合成只使用场景设置的透明度。
            RenderSystem.colorMask(false, false, false, true);
            try {
                GL30.glClearBufferfv(GL30.GL_COLOR, 0, new float[]{0, 0, 0, 1});
            } finally {
                RenderSystem.colorMask(true, true, true, true);
                main.bindWrite(false);
            }
            shot = index;
            return image;
        }

        void close() {
            if (target == null) return;
            target.destroyBuffers();
            target = null;
            Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
        }
    }
}
