package io.zershyan.sccore.api.message_queue.partition;

import io.zershyan.sccore.api.message_queue.MessageQueue;
import io.zershyan.sccore.api.message_queue.subscription.QueueSubscription;
import io.zershyan.sccore.registry.message_queue.DeliveryMode;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 绑定到 {@link MessageQueue} 单个分区的轻量操作视图，便于将玩家收件箱或频道队列作为句柄传递。
 *
 * @param queue        所属消息队列
 * @param partitionKey 分区键
 * @param <T>          消息类型
 */
public record QueuePartition<T>(MessageQueue<T> queue, String partitionKey) {
    public QueuePartition {
        Objects.requireNonNull(queue, "queue");
        Objects.requireNonNull(partitionKey, "partitionKey");
    }

    public boolean offer(T message) {
        return queue.offer(partitionKey, message);
    }

    public @Nullable T poll() {
        return queue.poll(partitionKey);
    }

    public @Nullable T peek() {
        return queue.peek(partitionKey);
    }

    public List<T> drain() {
        return queue.drain(partitionKey);
    }

    public List<T> drain(int maxElements) {
        return queue.drain(partitionKey, maxElements);
    }

    public int size() {
        return queue.size(partitionKey);
    }

    public boolean isEmpty() {
        return queue.isEmpty(partitionKey);
    }

    public void clear() {
        queue.clear(partitionKey);
    }

    public QueueSubscription subscribe(Consumer<T> consumer) {
        return queue.subscribe(partitionKey, consumer);
    }

    public QueueSubscription subscribe(DeliveryMode mode, Consumer<T> consumer) {
        return queue.subscribe(partitionKey, mode, consumer);
    }

    public void dispatchPending() {
        queue.dispatchPending(partitionKey);
    }
}
