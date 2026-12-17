package io.zershyan.sccore.api.message_queue.subscription;

import io.zershyan.sccore.api.message_queue.MessageQueue;

/**
 * 消息队列全局消费者回调。
 *
 * @param <T> 消息类型
 */
@FunctionalInterface
public interface QueueConsumer<T> {
    /**
     * 消费一条消息。
     *
     * @param partitionKey 消息所属分区键，默认通道为 {@link MessageQueue#DEFAULT_PARTITION}
     * @param message      消息内容
     */
    void accept(String partitionKey, T message);
}
