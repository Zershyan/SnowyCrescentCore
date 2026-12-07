package io.zershyan.sccore.registry.message_queue;

/**
 * 单分区队列达到容量上限时的溢出处理策略。
 */
public enum OverflowPolicy {
    /**
     * 队满时拒绝新消息，{@code offer} 返回 {@code false}。
     */
    REJECT,
    /**
     * 队满时丢弃最旧的一条消息，再将新消息入队。
     */
    DROP_OLDEST
}
