package io.zershyan.sccore.compat.yes_steve_model.client;

import com.elfmcys.ysm.YesSteveModel;
import com.elfmcys.ysm.capability.PlayerAnimatableCapability;
import com.elfmcys.ysm.capability.YsmClientAttachments;
import com.elfmcys.ysm.client.event.RegisterEntityRenderersEvent;
import com.elfmcys.ysm.client.renderer.layer.CustomPlayerHeadLayer;
import com.elfmcys.ysm.client.renderer.layer.CustomPlayerItemInHandLayer;
import com.elfmcys.ysm.config.ClientConfig;
import com.elfmcys.ysm.geckolib3.geo.GeoLayerRenderer;
import com.elfmcys.ysm.geckolib3.geo.GeoRenderData;
import com.elfmcys.ysm.geckolib3.geo.RenderContext;
import com.elfmcys.ysm.geckolib3.model.AnimatedGeoModel;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;

import java.util.function.BooleanSupplier;

public final class YsmFirstPerson {
    private static final RenderContext BODY = new RenderContext(false, false, true, false, false, false, false);
    private static @Nullable YsmFirstPerson current;
    private final PlayerAnimatableCapability owner;
    private final boolean drawHands;
    private @Nullable AnimatedGeoModel prepared;
    private boolean drawn;

    private YsmFirstPerson(PlayerAnimatableCapability owner, boolean drawHands) {
        this.owner = owner;
        this.drawHands = drawHands;
    }

    public static @Nullable Boolean drawIfPresent(LocalPlayer player, boolean drawHands, float partial,
                                                   PoseStack stack, MultiBufferSource buffers, int light) {
        var frame = forPlayer(player, drawHands);
        return frame == null ? null : frame.draw(player, partial, stack, buffers, light);
    }

    private static @Nullable YsmFirstPerson forPlayer(LocalPlayer player, boolean drawHands) {
        if (!YesSteveModel.isAvailable() || ClientConfig.DISABLE_SELF_MODEL.get()) return null;
        var owner = YsmClientAttachments.playerAnimatable(player).orElse(null);
        // 模型可能仍由 YSM 工作线程持有，等待与取帧均交给其渲染器。
        if (owner == null || !owner.isPresentationAllowed() || owner.getInstalledModelId() == null) return null;
        return new YsmFirstPerson(owner, drawHands);
    }

    public boolean draw(LocalPlayer player, float partial, PoseStack stack, MultiBufferSource buffers, int light) {
        var previous = current;
        current = this;
        try {
            var renderer = RegisterEntityRenderersEvent.getPlayerRenderer();
            renderer.render(player, player.getYRot(), partial, stack, buffers, light);
            return drawn && drawHands;
        } finally {
            current = previous;
        }
    }

    public static RenderContext context(RenderContext original) {
        // 独立的第一人称快照由 YSM 隐藏头部，不能复用世界预取的全身快照。
        return current != null && current.prepared == null && original.level() && !original.inventory() && !original.paperDoll()
                && !original.irisShadow() && !original.offScreen() ? BODY : original;
    }

    static void prepared(PlayerAnimatableCapability owner, AnimatedGeoModel model) {
        // 取帧后不再改写上下文，避免影响持物层内嵌套绘制的其他实体。
        if (RenderSystem.isOnRenderThread() && current != null && current.owner == owner) current.prepared = model;
    }

    private static @Nullable YsmFirstPerson frame(GeoRenderData data) {
        var frame = current;
        return frame != null && frame.owner == data.owner && data.ctx == BODY ? frame : null;
    }

    public static boolean allowLayer(GeoLayerRenderer<?> layer, GeoRenderData data) {
        var frame = frame(data);
        if (frame == null) return true;
        return !(layer instanceof CustomPlayerHeadLayer) && (frame.drawHands || !(layer instanceof CustomPlayerItemInHandLayer));
    }

    static boolean extract(AnimatedGeoModel model, BooleanSupplier extract) {
        if (!RenderSystem.isOnRenderThread() || current == null || current.drawHands || current.prepared != model) {
            return extract.getAsBoolean();
        }
        return YsmPose.layout(model.getModel()).withoutArms(model.getSortedBones(), extract);
    }

    static @Nullable YsmFirstPerson onDrawn(GeoRenderData data) {
        var frame = frame(data);
        if (frame != null) frame.drawn = true;
        return frame;
    }

    boolean drawsHands() {
        return drawHands;
    }
}
