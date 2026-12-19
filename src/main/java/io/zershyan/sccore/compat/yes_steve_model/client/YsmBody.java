package io.zershyan.sccore.compat.yes_steve_model.client;

import com.elfmcys.ysm.capability.PlayerAnimatableCapability;
import com.elfmcys.ysm.capability.YsmClientAttachments;
import com.elfmcys.ysm.geckolib3.geo.GeoRenderData;
import com.elfmcys.ysm.geckolib3.geo.render.built.GeoModel;
import com.elfmcys.ysm.proto.mixel.asset.model.data.GeoModelProto;
import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.animation.pose.JointPose;
import io.zershyan.sccore.compat.yes_steve_model.YsmBones;
import io.zershyan.sccore.compat.yes_steve_model.YsmFrame;
import io.zershyan.sccore.compat.yes_steve_model.YsmGeometry;
import io.zershyan.sccore.features.animation.client.PlayerPoseFrames;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.features.hitbox.client.ClientBody;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

public final class YsmBody {
    private record Layout(YsmGeometry geometry, int[] indices) {}
    private static final Map<GeoModel, Layout> MODELS = Collections.synchronizedMap(new WeakHashMap<>());
    private static int sent = -1;

    public static void bake(GeoModel model, GeoModelProto proto) {
        if (proto.bones().stream().noneMatch(bone -> YsmBones.normalized(bone.name()).equals("head"))) return;
        try {
            var geometry = YsmGeometry.read(proto);
            var indices = new HashMap<String, Integer>();
            for (int i = 0; i < model.sortedBones().size(); i++) indices.put(model.sortedBones().get(i).name(), i);
            int[] sorted = geometry.parts().stream().mapToInt(part -> indices.get(part.name())).toArray();
            MODELS.put(model, new Layout(geometry, sorted));
        } catch (IOException | RuntimeException e) {
            SCCore.LOGGER.debug("跳过无有效人体碰撞几何的 YSM 模型 {}：{}", model.identity(), e.getMessage());
        }
    }

    private static @Nullable Layout layout(@Nullable PlayerAnimatableCapability owner) {
        if (owner == null || !owner.isPresentationAllowed() || owner.getInstalledModelId() == null) return null;
        var model = owner.getLoadedGeoModel();
        return model == null ? null : MODELS.get(model.getModel());
    }

    public static @Nullable PlayerBody.Sample sample(AbstractClientPlayer player, JointPose pose) {
        var owner = YsmClientAttachments.playerAnimatable(player).orElse(null);
        if (owner == null) return null;
        var layout = layout(owner);
        if (layout == null) return null;
        var geometry = layout.geometry;
        var base = YsmGeometry.base(player, owner.getWidthScale(), owner.getHeightScale());
        return new PlayerBody.Sample(geometry, geometry.shape(geometry.sample(base, pose)));
    }

    public static void prepare(AbstractClientPlayer player, GeoRenderData data, PoseStack stack) {
        if (!PlayerPoseFrames.drawing(player, stack) || !PlayerBody.active(player)) return;
        var ctx = data.ctx;
        if (ctx.irisShadow() || ctx.inventory() || ctx.paperDoll() || ctx.offScreen()) return;
        if (!ctx.level() || ctx.firstPersonMod()) return;
        var position = player.getPosition(Minecraft.getInstance().gameRenderer.getMainCamera().getPartialTickTime());
        ClientBody.translate(stack, fit(player, data, position, ClientBody.local(stack, position)));
    }

    static Vec3 fit(AbstractClientPlayer player, GeoRenderData data, Vec3 position, Matrix4f base) {
        var state = data.modelState;
        if (!state.isValid()) return Vec3.ZERO;
        var model = state.getModel();
        var layout = MODELS.get(model);
        if (layout == null) return Vec3.ZERO;
        var bones = state.getNativeState().getBonePoses();
        if (bones.getBoneCount() != model.sortedBones().size()) return Vec3.ZERO;
        var cached = ClientBody.cachedOffset(player, layout.geometry, position);
        if (cached != null) return cached;
        var matrices = new Matrix4f[layout.indices.length];
        for (int i = 0; i < matrices.length; i++) {
            var transform = bones.getPose(layout.indices[i], new Matrix4f());
            base.mulAffine(transform, transform);
            if (!transform.isFinite() || Math.abs(transform.determinant3x3()) < 1e-6f) return Vec3.ZERO;
            matrices[i] = transform;
        }
        var geometry = layout.geometry;
        PlayerBody.Sample sample;
        try {
            sample = new PlayerBody.Sample(geometry, geometry.shape(matrices));
        } catch (IllegalArgumentException invalidPose) {
            return Vec3.ZERO;
        }
        var offset = PlayerBody.render(player, sample, position);
        if (player instanceof LocalPlayer local && player.tickCount != sent && local.connection.hasChannel(YsmFrame.TYPE)) {
            sent = player.tickCount;
            PacketDistributor.sendToServer(new YsmFrame(geometry.signature(), matrices));
        }
        return offset;
    }
}
