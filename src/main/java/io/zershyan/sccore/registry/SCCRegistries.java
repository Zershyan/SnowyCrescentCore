package io.zershyan.sccore.registry;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.registry.message_queue.MessageQueueType;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import net.neoforged.neoforge.registries.RegistryBuilder;

/**
 * 自定义注册表声明入口。
 */
public class SCCRegistries {
    public static final ResourceKey<Registry<MessageQueueType<?>>> MESSAGE_QUEUE_KEY =
            ResourceKey.createRegistryKey(SCCore.id("message_queue"));

    /**
     * 消息队列类型注册表（不强制双端同步，允许纯服务端或纯客户端模组注册各自私有队列）。
     */
    public static final Registry<MessageQueueType<?>> MESSAGE_QUEUE =
            new RegistryBuilder<>(MESSAGE_QUEUE_KEY).create();

    private static void createRegistry(NewRegistryEvent event) {
        event.register(MESSAGE_QUEUE);
    }

    public static void doRegister(IEventBus modEventBus) {
        modEventBus.addListener(SCCRegistries::createRegistry);
    }
}
