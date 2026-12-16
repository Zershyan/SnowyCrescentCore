package io.zershyan.sccore.registry;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.animation.AnimationLayers;
import net.minecraft.world.entity.player.Player;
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

    public static void doRegister(IEventBus modBus, IEventBus gameBus) {
        TYPES.register(modBus);
        gameBus.addListener(AnimationAttachments::expire);
    }

    public static AttachmentType<AnimationLayers> writable(Player player) {
        return player.level().isClientSide() ? LOCAL.get() : SYNCED.get();
    }

    private static void expire(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        var type = writable(player);
        if (!player.hasData(type)) return;
        var layers = player.getData(type);
        var active = layers.active(player.level().getGameTime());
        if (active == layers) return;
        if (active.entries().isEmpty()) player.removeData(type);
        else player.setData(type, active);
    }
}
