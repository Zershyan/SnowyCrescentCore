package io.zershyan.sccore.features.cinematics.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import static io.zershyan.sccore.features.cinematics.client.CinematicEditorClient.text;

final class CinematicPreviewScreen extends Screen {
    private final CinematicEditorScreen parent;
    private final CinematicLocalPreview preview;
    private @Nullable Scrubber scrubber;
    private @Nullable Button toggle;

    CinematicPreviewScreen(CinematicEditorScreen parent, CinematicLocalPreview preview) {
        super(text("preview.title"));
        this.parent = parent;
        this.preview = preview;
    }

    @Override
    protected void init() {
        int x = Math.max(6, (width - 340) / 2);
        int right = width - x;
        scrubber = addRenderableWidget(new Scrubber(x, 29, right - x, preview));
        toggle = addRenderableWidget(Button.builder(playLabel(), ignored -> preview.toggle()).bounds(x, 7, 68, 20).build());
        addRenderableWidget(Button.builder(Component.literal("-1"), ignored -> step(-1)).bounds(x + 72, 7, 28, 20).build());
        addRenderableWidget(Button.builder(Component.literal("+1"), ignored -> step(1)).bounds(x + 104, 7, 28, 20).build());
        addRenderableWidget(Button.builder(text("button.back"), ignored -> onClose()).bounds(right - 62, 7, 62, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        var control = toggle;
        if (control != null) control.setMessage(playLabel());
        var slider = scrubber;
        if (slider != null) slider.synchronize();
        super.render(graphics, mouseX, mouseY, partial);
    }

    private Component playLabel() { return text(preview.playing() ? "button.pause" : "button.play"); }
    private void step(int offset) { preview.seek(preview.position() + offset); }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        return switch (key) {
            case GLFW.GLFW_KEY_SPACE -> { preview.toggle(); yield true; }
            case GLFW.GLFW_KEY_LEFT -> { step(-1); yield true; }
            case GLFW.GLFW_KEY_RIGHT -> { step(1); yield true; }
            default -> super.keyPressed(key, scanCode, modifiers);
        };
    }

    @Override
    public void onClose() {
        parent.returnAt(preview.position());
        CinematicController.INSTANCE.stopPreview();
        if (parent.live() && !CinematicController.INSTANCE.hasPlayback()) parent.show(parent);
        else getMinecraft().setScreen(null);
    }

    @Override
    public void removed() {
        if (CinematicController.INSTANCE.preview() == preview) CinematicController.INSTANCE.stopPreview();
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partial) { }
    @Override public boolean isPauseScreen() { return false; }

    private static final class Scrubber extends AbstractSliderButton {
        private final CinematicLocalPreview preview;

        Scrubber(int x, int y, int width, CinematicLocalPreview preview) {
            super(x, y, width, 20, Component.empty(), 0);
            this.preview = preview;
            synchronize();
        }

        void synchronize() {
            value = (double) preview.position() / preview.duration();
            updateMessage();
        }

        @Override protected void updateMessage() { setMessage(text("preview.tick", preview.position(), preview.duration())); }
        @Override protected void applyValue() { preview.seek((int) Math.round(value * preview.duration())); }
    }
}
