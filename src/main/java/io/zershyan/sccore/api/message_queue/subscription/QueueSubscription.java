package io.zershyan.sccore.api.message_queue.subscription;

/**
 * 队列消费者订阅句柄，可用于查询状态或取消订阅。
 */
public interface QueueSubscription extends AutoCloseable {
    /**
     * 当前订阅是否仍处于活跃状态。
     */
    boolean isActive();

    /**
     * 取消当前订阅；重复调用幂等且安全。
     */
    void unsubscribe();

    @Override
    default void close() {
        unsubscribe();
    }
}
