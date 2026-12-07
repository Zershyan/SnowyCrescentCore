package io.zershyan.sccore.registry.message_queue;

/**
 * 队列消费者的消息投递模式。
 */
public enum DeliveryMode {
    /**
     * 消息入队后立即按分区串行排空并投递给匹配的即时消费者。
     */
    IMMEDIATE,
    /**
     * 消息暂存在队列中，在对应逻辑端主线程的 Tick 阶段按限流轮询投递。
     */
    TICK
}
