package io.zershyan.sccore.handler.client;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.features.message_queue.MessageQueueManager;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * 客户端消息队列生命周期与 Tick 驱动处理器。
 */
@EventBusSubscriber(modid = SCCore.MODID, value = Dist.CLIENT)
public final class ClientMessageQueueHandler {
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        MessageQueueManager.onClientTick();
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        MessageQueueManager.onClientLogout();
    }
}
