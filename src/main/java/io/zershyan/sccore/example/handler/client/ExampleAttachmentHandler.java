package io.zershyan.sccore.example.handler.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.client.AttachmentPoint;
import io.zershyan.sccore.api.animation.client.RenderPlayerPoseEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.model.data.ModelData;

public final class ExampleAttachmentHandler {
    // 示例模型的 Head 到发顶约 10 像素，原版头部高 8 像素。
    private static final AttachmentPoint EARS = AttachmentPoint.bone("CatEars")
            .orElse(AttachmentPoint.bone("Head").offsetPixels(0, -10, 0))
            .orElse(AttachmentPoint.joint(Joint.HEAD).offsetPixels(0, -8, 0));

    public static void doRegister(IEventBus gameBus) {
        gameBus.addListener(ExampleAttachmentHandler::render);
    }

    private static void render(RenderPlayerPoseEvent event) {
        if (!event.player().getMainHandItem().is(Items.STRING)) return;
        event.render(EARS, stack -> {
            stack.scale(1 / 16f, 1 / 16f, 1 / 16f);
            for (int side = -1; side <= 1; side += 2) {
                box(event, stack, Blocks.BLACK_WOOL, side * 2.75f, -1.5f, 0, 2.5f, 2, 1.5f);
                box(event, stack, Blocks.BLACK_WOOL, side * 3.25f, -2.5f, 0, 1.5f, 1, 1.5f);
                box(event, stack, Blocks.PINK_WOOL, side * 2.75f, -1.25f, -0.76f, 1.5f, 1, 0.1f);
            }
        });
    }

    private static void box(RenderPlayerPoseEvent event, PoseStack stack, Block block, float x, float y, float z,
                            float width, float height, float depth) {
        stack.pushPose();
        try {
            stack.translate(x - width / 2, y, z - depth / 2);
            stack.scale(width, height, depth);
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(block.defaultBlockState(), stack, event.buffers(),
                    event.light(), OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
        } finally {
            stack.popPose();
        }
    }
}
