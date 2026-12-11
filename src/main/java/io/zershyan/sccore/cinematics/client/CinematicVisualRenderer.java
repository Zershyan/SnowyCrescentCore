package io.zershyan.sccore.cinematics.client;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.cinematics.CinematicVisuals;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.material.FogType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

final class CinematicVisualRenderer {
    private static final int BLACK = 0xff000000;

    static void doRegister(IEventBus modBus, IEventBus gameBus) {
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerAboveAll(SCCore.id("cinematic"), CinematicVisualRenderer::overlay));
        gameBus.addListener(CinematicVisualRenderer::hideVanillaHud);
        gameBus.addListener(CinematicVisualRenderer::fogColor);
        gameBus.addListener(CinematicVisualRenderer::fogDistance);
    }

    private static void hideVanillaHud(RenderGuiLayerEvent.Pre event) {
        if (event.getName().getNamespace().equals("minecraft") && CinematicController.INSTANCE.hideHud()) event.setCanceled(true);
    }

    private static void overlay(GuiGraphics graphics, DeltaTracker tracker) {
        var controller = CinematicController.INSTANCE;
        var track = controller.visuals();
        if (track == null) return;
        double time = controller.visualTime(tracker.getGameTimeDeltaPartialTick(true));
        var overlay = CinematicVisuals.overlay(track, time);
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        int bar = overlay == null ? 0 : Math.round(overlay.letterbox() * height);
        if (bar > 0) {
            graphics.fill(0, 0, width, bar, BLACK);
            graphics.fill(0, height - bar, width, height, BLACK);
            controller.noteVisual("黑边");
        }
        if (overlay != null && overlay.fade() > 0) {
            graphics.fill(0, 0, width, height, Math.round(255 * overlay.fade()) << 24);
            controller.noteVisual("淡入淡出");
        }
        var subtitle = CinematicVisuals.subtitle(track, time);
        if (subtitle != null) {
            var font = Minecraft.getInstance().font;
            Component text = subtitle.translate() ? Component.translatable(subtitle.text()) : Component.literal(subtitle.text());
            var lines = font.split(text, Math.max(1, width - 24));
            int visible = Math.min(4, lines.size());
            int y = height - Math.max(12, bar + 8) - font.lineHeight * visible;
            for (int i = 0; i < visible; i++) {
                var line = lines.get(i);
                graphics.drawString(font, line, (width - font.width(line)) / 2, y + i * font.lineHeight, 0xffffffff, true);
            }
            controller.noteVisual("字幕");
        }
        var votes = controller.votes();
        if (votes != null) {
            var font = Minecraft.getInstance().font;
            var text = Component.translatable("command.sccore.cg.skip.votes", votes.votes(), votes.required());
            graphics.drawCenteredString(font, text, width / 2, Math.max(6, bar + 6), 0xffffffff);
            controller.noteVisual("跳过投票");
        }
    }

    private static void fogColor(ViewportEvent.ComputeFogColor event) {
        var level = Minecraft.getInstance().level;
        if (level == null || event.getCamera().getFluidInCamera() != FogType.NONE) return;
        var controller = CinematicController.INSTANCE;
        var environment = controller.environment(level, (float) event.getPartialTick());
        if (environment == null || environment.fogColor() == null) return;
        int rgb = environment.fogColor();
        event.setRed(((rgb >>> 16) & 255) / 255f);
        event.setGreen(((rgb >>> 8) & 255) / 255f);
        event.setBlue((rgb & 255) / 255f);
        controller.noteVisual("雾色");
    }

    private static void fogDistance(ViewportEvent.RenderFog event) {
        var level = Minecraft.getInstance().level;
        if (level == null || event.getType() != FogType.NONE) return;
        var controller = CinematicController.INSTANCE;
        var environment = controller.environment(level, (float) event.getPartialTick());
        if (environment == null || environment.fogDistance() == null) return;
        float end = Math.min(event.getFarPlaneDistance(), environment.fogDistance());
        event.setNearPlaneDistance(Math.min(event.getNearPlaneDistance(), end * .75f));
        event.setFarPlaneDistance(end);
        event.setCanceled(true);
        controller.noteVisual("雾距");
    }
}
