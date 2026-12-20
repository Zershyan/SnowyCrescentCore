package io.zershyan.sccore.compat.yes_steve_model;

import com.elfmcys.ysm.capability.YsmAttachments;
import com.elfmcys.ysm.model.service.ServerModelService;
import com.elfmcys.ysm.model.storage.ManagedContainer;
import com.elfmcys.ysm.proto.mixel.asset.model.data.GeoModelProto;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.animation.pose.JointPose;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import net.minecraft.Util;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.io.IOException;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;

final class YsmServer {
    private record Model(YsmGeometry geometry, float width, float height) {}
    private record Pose(Model model, Matrix4f[] transforms, int tick) {}
    private static final Map<ManagedContainer, CompletableFuture<Model>> MODELS = new WeakHashMap<>();
    private static final Map<ServerPlayer, Pose> POSES = new WeakHashMap<>();
    private static final Semaphore LOADS = new Semaphore(2);

    static void doRegister(IEventBus gameBus) {
        gameBus.addListener((EntityLeaveLevelEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) POSES.remove(player);
        });
        gameBus.addListener((ServerStoppingEvent event) -> {
            MODELS.clear();
            POSES.clear();
        });
    }

    private static @Nullable Model model(ServerPlayer player) {
        var info = YsmAttachments.modelInfo(player).orElse(null);
        if (info == null || info.isDisabled() || info.getModelId() == null) return null;
        var catalog = ServerModelService.current().flatMap(ServerModelService::catalog).orElse(null);
        if (catalog == null) return null;
        var id = info.getModelId();
        var source = (id.isIntrinsicDefault() ? catalog.defaultModel() : catalog.find(id)).orElse(null);
        if (source == null) return null;
        var result = MODELS.get(source);
        if (result != null) return result.getNow(null);
        if (LOADS.tryAcquire()) {
            MODELS.put(source, CompletableFuture.supplyAsync(() -> read(source), Util.backgroundExecutor()));
        }
        return null;
    }

    private static @Nullable Model read(ManagedContainer source) {
        try {
            var definition = source.view().getPlayer().readDefinition(() -> false, source.chunks());
            var models = definition.geoModels();
            var main = models.get("main");
            if (main == null && models.size() == 1) main = models.values().iterator().next();
            if (main == null) throw new IOException("缺少主模型");
            var settings = source.view().getMetadata().getPlayerSettings();
            float width = settings.widthScale(), height = settings.heightScale();
            if (!(width > 0 && height > 0 && Float.isFinite(width + height))) throw new IOException("模型倍率异常");
            var geometry = YsmGeometry.read(GeoModelProto.parseFrom(YsmGeometry.bytes(main)));
            return new Model(geometry, width, height);
        } catch (IOException | RuntimeException e) {
            SCCore.LOGGER.warn("YSM 模型 {} 碰撞几何不可用：{}", source.modelId(), e.getMessage());
            return null;
        } finally {
            LOADS.release();
        }
    }

    static void receive(ServerPlayer player, int signature, Matrix4f[] transforms) {
        if (!player.isAlive() || player.isRemoved() || player.isSpectator()) return;
        var last = POSES.get(player);
        if (last != null && last.tick == player.tickCount) return;
        var model = model(player);
        if (model == null || model.geometry.signature() != signature || transforms.length != model.geometry.parts().size()) return;
        POSES.put(player, new Pose(model, transforms, player.tickCount));
        // 移动查询可能先于同刻的姿态包；下次查询仍由 sample 校验新矩阵。
        PlayerBody.invalidateShape(player);
    }

    static @Nullable PlayerBody.Sample sample(ServerPlayer player, JointPose pose) {
        var model = model(player);
        if (model == null) {
            POSES.remove(player);
            return null;
        }
        var geometry = model.geometry;
        var frames = geometry.sample(YsmGeometry.base(player, model.width, model.height), pose);
        var last = POSES.get(player);
        if (last != null && last.model == model && player.tickCount - last.tick <= 4
                && geometry.accepts(last.transforms, frames, player.getScale())) frames = last.transforms;
        return new PlayerBody.Sample(geometry, geometry.shape(frames));
    }
}
