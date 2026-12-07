package io.zershyan.sccore.example.message_queue;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.example.message_queue.handler.ClientExampleMessageQueueHandler;
import io.zershyan.sccore.example.message_queue.handler.ExampleMessageQueueHandler;
import io.zershyan.sccore.registry.SCCRegistries;
import io.zershyan.sccore.registry.message_queue.DeliveryMode;
import io.zershyan.sccore.registry.message_queue.MessageQueueType;
import io.zershyan.sccore.registry.message_queue.OverflowPolicy;
import io.zershyan.sccore.registry.message_queue.QueueScope;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 开发环境消息队列注册示例（演示纯内存双端队列与服务端持久化分区队列）。
 */
public final class ExampleMessageQueues {
    public static final DeferredRegister<MessageQueueType<?>> REGISTER =
            DeferredRegister.create(SCCRegistries.MESSAGE_QUEUE, SCCore.MODID);

    /**
     * 双端可用的纯内存队列，默认使用 Tick 投递。
     */
    public static final DeferredHolder<MessageQueueType<?>, MessageQueueType<String>> DEMO_BROADCAST =
            REGISTER.register("example_broadcast", () -> MessageQueueType.builder(String.class)
                    .maxCapacity(64)
                    .defaultDeliveryMode(DeliveryMode.TICK)
                    .maxConsumePerTick(16)
                    .build());

    /**
     * 仅服务端运行的持久化分区队列，按玩家 UUID 分区存储离线收件箱消息。
     */
    public static final DeferredHolder<MessageQueueType<?>, MessageQueueType<ExampleMessage>> DEMO_INBOX =
            REGISTER.register("example_inbox", () -> MessageQueueType.builder(ExampleMessage.class)
                    .maxCapacity(128)
                    .overflowPolicy(OverflowPolicy.DROP_OLDEST)
                    .scope(QueueScope.SERVER_ONLY)
                    .persistent(ExampleMessage.CODEC)
                    .build());

    public static void doRegister(IEventBus neoEventBus, IEventBus modEventBus) {
        REGISTER.register(modEventBus);
        neoEventBus.register(ExampleMessageQueueHandler.class);
    }

    public static void doRegisterClient(IEventBus neoEventBus) {
        neoEventBus.register(ClientExampleMessageQueueHandler.class);
    }
}
