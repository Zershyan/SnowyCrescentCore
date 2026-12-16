package io.zershyan.sccore.example.handler.client;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.SCCoreApi;
import io.zershyan.sccore.api.message_queue.MessageQueue;
import io.zershyan.sccore.example.registry.message_queue.ExampleMessageQueues;
import io.zershyan.sccore.registry.message_queue.DeliveryMode;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/**
 * 客户端消息队列使用示例：演示与服务端完全隔离的客户端即时消费通道。
 */
public final class ClientExampleMessageQueueHandler {
    public static void doRegister(IEventBus gameBus) {
        gameBus.addListener(ClientExampleMessageQueueHandler::onClientLogin);
    }

    private static void onClientLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        MessageQueue<String> clientQueue = SCCoreApi.clientQueue(ExampleMessageQueues.DEMO_BROADCAST);
        clientQueue.subscribe(DeliveryMode.IMMEDIATE, (partition, message) ->
                SCCore.LOGGER.debug("[ExampleQueue/Client] partition='{}', message='{}'", partition, message));
        clientQueue.offer("client", "Client message queue initialized");
    }
}
