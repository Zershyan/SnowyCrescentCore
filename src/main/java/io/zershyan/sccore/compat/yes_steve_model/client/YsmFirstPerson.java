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
import io.zershyan.sccore.api.animation.pose.JointPose;
import io.zershyan.sccore.features.animation.client.vanilla.FirstPersonRenderer;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.util.mixin.yes_steve_model.client.IMixinGeoReplacedEntityRenderer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.function.BooleanSupplier;

public final class YsmFirstPerson implements FirstPersonRenderer.ModelFrame {
    private static final RenderContext BODY = new RenderContext(false, false, true, false, false, false, false);
    private static @Nullable YsmFirstPerson current;
    private final PlayerAnimatableCapability owner;
    private final boolean drawHands;
    private final JointPose pose;
    private @Nullable AnimatedGeoModel prepared;
    private @Nullable GeoRenderData data;
    private @Nullable Vec3 eye;
    private Vec3 shift = Vec3.ZERO;
    private boolean drawn;

    private YsmFirstPerson(PlayerAnimatableCapability owner, boolean drawHands, JointPose pose) {
        this.owner = owner;
        this.drawHands = drawHands;
        this.pose = pose;
    }

    public static @Nullable YsmFirstPerson prepare(LocalPlayer player, float partial, boolean drawHands, JointPose pose, boolean sourcePass) {
        if (!YesSteveModel.isAvailable() || ClientConfig.DISABLE_SELF_MODEL.get()) return null;
        var owner = YsmClientAttachments.playerAnimatable(player).orElse(null);
        if (owner == null || !owner.isPresentationAllowed() || owner.getInstalledModelId() == null || owner.isSetupDeferred()) return null;
        var frame = new YsmFirstPerson(owner, drawHands, pose);
        var previous = current;
        current = frame;
        try {
            // 由 YSM 等待并行任务。只在借用范围内读取原生姿态，不跨帧持有骨骼缓冲区。
            owner.noteDrawRequested();
            frame.data = owner.update(partial);
            return owner.consumePrepared(frame.data, data -> frame.locate(player, partial, data, sourcePass)) ? frame : null;
        } finally {
            current = previous;
        }
    }

    private boolean locate(LocalPlayer player, float partial, GeoRenderData data, boolean sourcePass) {
        if (data.ctx != BODY || data.animationData == null || !data.modelState.isValid()) return false;
        var stack = new PoseStack();
        var animation = data.animationData;
        var renderer = (IMixinGeoReplacedEntityRenderer) RegisterEntityRenderersEvent.getPlayerRenderer();
        renderer.sccore$setupRotations(player, stack, animation.lerpedAge, animation.lerpBodyRot, partial, player.getScale());
        var vehicle = player.getVehicle();
        if (vehicle != null) YsmClientAttachments.vehicleAnimatable(vehicle).ifPresent(mount -> {
            mount.waitForRenderUpdate();
            var rotation = mount.getRotation();
            if (rotation != null) stack.mulPose(new Quaternionf().rotateZYX(rotation.z, 0, rotation.x).invert());
        });
        var base = stack.last().pose().translate(0, 0.01f, 0).scale(data.widthScale, data.heightScale, data.widthScale);
        if (!sourcePass && PlayerBody.active(player)) shift = YsmBody.fit(player, data, player.getPosition(partial), base);
        var state = data.modelState;
        var model = state.getModel();
        var bones = state.getNativeState().getBonePoses();
        var layout = YsmPose.layout(model);
        int index = layout.eye();
        if (index >= 0 && bones.getBoneCount() == model.sortedBones().size()) {
            var matrix = bones.getPose(index, new Matrix4f());
            var bone = model.sortedBones().get(index);
            YsmPose.toPivot(base, matrix, bone.pivot());
            matrix.translate(0, -layout.eyeHeight() / 16, 0);
            if (matrix.isFinite()) eye = shift.add(matrix.m30(), matrix.m31(), matrix.m32());
        }
        return true;
    }

    @Override public @Nullable Vec3 eye() { return eye; }

    @Override
    public boolean draw(LocalPlayer player, float partial, PoseStack stack, MultiBufferSource buffers, int light) {
        if (owner.getEntity() != player || data == null || ClientConfig.DISABLE_SELF_MODEL.get()) return false;
        var previous = current;
        current = this;
        try {
            stack.translate(shift.x, shift.y, shift.z);
            RegisterEntityRenderersEvent.getPlayerRenderer().render(player, player.getYRot(), partial, stack, buffers, light);
            return drawn && drawHands;
        } finally {
            current = previous;
        }
    }

    // 仍由原渲染器派发取消事件、校验模型安装代及执行 consumePrepared，避免同帧二次求值。
    public static @Nullable GeoRenderData preparedBody(PlayerAnimatableCapability owner, float partial) {
        var frame = current;
        if (frame == null || frame.owner != owner || frame.data == null || frame.data.partialTicks != partial) return null;
        var data = frame.data;
        frame.data = null;
        return data;
    }

    public static RenderContext context(RenderContext original) {
        return current != null && current.prepared == null && !original.inventory() && !original.paperDoll()
                && !original.irisShadow() && !original.offScreen() ? BODY : original;
    }

    static @Nullable JointPose prepared(PlayerAnimatableCapability owner, AnimatedGeoModel model) {
        if (!RenderSystem.isOnRenderThread() || current == null || current.owner != owner) return null;
        current.prepared = model;
        return current.pose;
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

    boolean drawsHands() { return drawHands; }
}
