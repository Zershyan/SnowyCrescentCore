package io.zershyan.sccore.registry;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.handler.common.AnimationMovementHandler;
import io.zershyan.sccore.registry.attachment.AnimationLayers;
import io.zershyan.sccore.registry.attachment.MovementFrame;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Supplier;

public final class SCCAttachments {
    private static final DeferredRegister<AttachmentType<?>> TYPES = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, SCCore.MODID);
    public static final Supplier<AttachmentType<PlayerBody>> BODY = TYPES.register("player_body",
            () -> AttachmentType.builder(PlayerBody::new).build());
    public static final Supplier<AttachmentType<AnimationLayers>> SYNCED = TYPES.register("animation_layers",
            () -> AttachmentType.builder(() -> AnimationLayers.EMPTY).sync(AnimationLayers.CODEC).build());
    public static final Supplier<AttachmentType<AnimationLayers>> LOCAL = TYPES.register("local_animation_layers",
            () -> AttachmentType.builder(() -> AnimationLayers.EMPTY).build());
    public static final Supplier<AttachmentType<MovementFrame>> MOVEMENT = TYPES.register("animation_movement",
            () -> AttachmentType.builder(() -> new MovementFrame(Vec3.ZERO, 0, 0, false))
                    .sync((holder, recipient) -> holder == recipient, MovementFrame.CODEC).build());

    public static void doRegister(IEventBus modBus) {
        TYPES.register(modBus);
    }

    public static AttachmentType<AnimationLayers> writable(Player player) {
        return player.level().isClientSide() ? LOCAL.get() : SYNCED.get();
    }

    public static void replace(Player player, AnimationLayers layers) {
        var type = writable(player);
        // 首帧也可能直接把关节移过整堵墙，写入轨道前保留扫掠起点。
        if (!layers.entries().isEmpty() && !player.hasData(type) && PlayerBody.active(player)) PlayerBody.shape(player);
        if (layers.entries().isEmpty()) player.removeData(type);
        else player.setData(type, layers);
        if (player instanceof ServerPlayer server) AnimationMovementHandler.changed(server, layers);
    }
}
