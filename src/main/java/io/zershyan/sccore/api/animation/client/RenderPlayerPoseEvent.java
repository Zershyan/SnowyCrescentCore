package io.zershyan.sccore.api.animation.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;

import java.util.function.Consumer;

/** 客户端游戏总线，玩家本体绘制后触发。缓冲区仅限当前回调使用。 */
public final class RenderPlayerPoseEvent extends Event {
    private final AbstractClientPlayer player;
    private final PlayerPose pose;
    private final Vec3 cameraPosition;
    private final MultiBufferSource buffers;
    private final int light;
    private final float partialTick;

    public RenderPlayerPoseEvent(AbstractClientPlayer player, PlayerPose pose, Vec3 cameraPosition,
                                 MultiBufferSource buffers, int light, float partialTick) {
        this.player = player;
        this.pose = pose;
        this.cameraPosition = cameraPosition;
        this.buffers = buffers;
        this.light = light;
        this.partialTick = partialTick;
    }

    public AbstractClientPlayer player() { return player; }
    public PlayerPose pose() { return pose; }
    public Vec3 cameraPosition() { return cameraPosition; }
    public MultiBufferSource buffers() { return buffers; }
    public int light() { return light; }
    public float partialTick() { return partialTick; }

    /** 每个挂饰独享一个相机相对栈；缺失时不调用绘制器。 */
    public void render(AttachmentPoint point, Consumer<PoseStack> draw) {
        point.resolve(pose).ifPresent(transform -> {
            var stack = new PoseStack();
            transform.apply(stack, cameraPosition);
            draw.accept(stack);
        });
    }
}
