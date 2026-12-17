package io.zershyan.sccore.handler.common;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.features.message_queue.MessageQueueManager;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * 服务端消息队列生命周期与 Tick 驱动处理器。
 */
@EventBusSubscriber(modid = SCCore.MODID)
public final class MessageQueueHandler {
    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MessageQueueManager.onServerStarted(event.getServer());
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MessageQueueManager.onServerTick(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        MessageQueueManager.onServerStopped(event.getServer());
    }
}
