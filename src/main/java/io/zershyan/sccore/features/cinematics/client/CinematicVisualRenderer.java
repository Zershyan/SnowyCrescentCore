package io.zershyan.sccore.features.cinematics.client;

import io.zershyan.sccore.features.cinematics.CinematicVisuals;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

public final class CinematicVisualRenderer {
    private static final int BLACK = 0xff000000;

    public static void render(GuiGraphics graphics, DeltaTracker tracker) {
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

}
