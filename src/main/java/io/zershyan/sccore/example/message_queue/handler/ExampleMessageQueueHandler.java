package io.zershyan.sccore.example.message_queue.handler;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.SCCoreApi;
import io.zershyan.sccore.api.message_queue.MessageQueue;
import io.zershyan.sccore.api.message_queue.QueuePartition;
import io.zershyan.sccore.example.message_queue.ExampleMessage;
import io.zershyan.sccore.example.message_queue.ExampleMessageQueues;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.List;

/**
 * 服务端消息队列使用示例：演示 Tick 消费者订阅与按玩家 UUID 分区的持久化收件箱拉取。
 */
public final class ExampleMessageQueueHandler {
    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MessageQueue<String> broadcastQueue = SCCoreApi.serverQueue(event.getServer(), ExampleMessageQueues.DEMO_BROADCAST);
        broadcastQueue.subscribe((partition, message) ->
                SCCore.LOGGER.debug("[ExampleQueue/Server] partition='{}', message='{}'", partition, message));
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MessageQueue<String> broadcastQueue = SCCoreApi.queue(player.level(), ExampleMessageQueues.DEMO_BROADCAST);
        broadcastQueue.offer("Player joined: " + player.getScoreboardName());

        QueuePartition<ExampleMessage> inbox = SCCoreApi.serverQueue(player.server, ExampleMessageQueues.DEMO_INBOX)
                .partition(player.getStringUUID());
        List<ExampleMessage> pending = inbox.drain();
        if (!pending.isEmpty()) {
            SCCore.LOGGER.debug("[ExampleQueue/Inbox] player={} drained {} persisted messages",
                    player.getScoreboardName(), pending.size());
        }
        inbox.offer(new ExampleMessage("system", "Welcome back, " + player.getScoreboardName(), System.currentTimeMillis()));
    }
}
