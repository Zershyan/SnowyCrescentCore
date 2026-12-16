package io.zershyan.sccore.registry;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.animation.AnimationLayers;
import io.zershyan.sccore.animation.AnimationMovementHandler;
import io.zershyan.sccore.animation.MovementFrame;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Supplier;

public final class AnimationAttachments {
    private static final DeferredRegister<AttachmentType<?>> TYPES = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, SCCore.MODID);
    public static final Supplier<AttachmentType<AnimationLayers>> SYNCED = TYPES.register("animation_layers",
            () -> AttachmentType.builder(() -> AnimationLayers.EMPTY).sync(AnimationLayers.CODEC).build());
    public static final Supplier<AttachmentType<AnimationLayers>> LOCAL = TYPES.register("local_animation_layers",
            () -> AttachmentType.builder(() -> AnimationLayers.EMPTY).build());

    public static final Supplier<AttachmentType<MovementFrame>> MOVEMENT = TYPES.register("animation_movement",
            () -> AttachmentType.builder(() -> new MovementFrame(Vec3.ZERO, 0, 0, false))
                    .sync((holder, recipient) -> holder == recipient, MovementFrame.CODEC).build());

    public static void doRegister(IEventBus modBus, IEventBus gameBus) {
        TYPES.register(modBus);
        AnimationMovementHandler.doRegister(gameBus);
        gameBus.addListener(AnimationAttachments::tick);
    }

    public static AttachmentType<AnimationLayers> writable(Player player) {
        return player.level().isClientSide() ? LOCAL.get() : SYNCED.get();
    }

    public static void replace(Player player, AnimationLayers layers) {
        var type = writable(player);
        if (layers.entries().isEmpty()) player.removeData(type);
        else player.setData(type, layers);
        if (player instanceof ServerPlayer server) AnimationMovementHandler.changed(server, layers);
    }

    private static void tick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player instanceof ServerPlayer server && player.hasData(MOVEMENT)) AnimationMovementHandler.advance(server);
        var layers = player.getExistingDataOrNull(writable(player));
        if (layers == null) return;
        var active = layers.active(player.level().getGameTime());
        if (active != layers) replace(player, active);
    }
}
